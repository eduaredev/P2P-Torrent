package discovery;

import discovery.Announcement.FileEntry;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.StandardSocketOptions;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/*
Descubrimiento de peers en la red local con UDP multicast.

En modo activo (un peer) anuncia cada ANNOUNCE_INTERVAL_MS los archivos que
comparte y escucha los anuncios de los demas
En modo pasivo (por ejemplo el tracker) solo escucha

Configuracion por propiedades del sistema:
    mcast group=239.255.42.99, 
    mcast port=4446,
    mcast iface=<nombre o IP de la interfaz>,
    mcast.ttl=1
*/
public final class MulticastService implements AutoCloseable {

    public static final String DEFAULT_GROUP = "239.255.42.99";
    public static final int DEFAULT_PORT = 4446;
    public static final long ANNOUNCE_INTERVAL_MS = 10_000;
    // Si no llega nada de un peer en este tiempo se considera desaparecido.
    public static final long PEER_TIMEOUT_MS = 3 * ANNOUNCE_INTERVAL_MS;
    private static final int RECEIVE_TIMEOUT_MS = 1_000;

    public interface Listener {
        // Se llama desde el hilo receptor
        void onAnnouncement(Announcement announcement, InetAddress from);
    }

    private final InetAddress group;
    private final int port;
    private final NetworkInterface iface;
    private final int ttl;
    private final String peerId;
    private final int tcpPort;
    private final Supplier<List<FileEntry>> files;
    private final Listener listener;

    private final AtomicLong round = new AtomicLong();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "mcast-anuncios");
        t.setDaemon(true);
        return t;
    });
    private MulticastSocket socket;
    private Thread receiver;
    private volatile boolean running;

    private MulticastService(String peerId, int tcpPort, Supplier<List<FileEntry>> files, Listener listener)
            throws IOException {
        this.group = InetAddress.getByName(System.getProperty("p2p.mcast.group", DEFAULT_GROUP));
        if (!group.isMulticastAddress())
            throw new IllegalArgumentException(group + " no es una direccion multicast");
        this.port = Integer.getInteger("p2p.mcast.port", DEFAULT_PORT);
        this.ttl = Integer.getInteger("p2p.mcast.ttl", 1);
        this.iface = chooseInterface(System.getProperty("p2p.mcast.iface"));
        this.peerId = peerId;
        this.tcpPort = tcpPort;
        this.files = files;
        this.listener = listener;
    }

    // Peer que anuncia sus archivos y escucha a los demas
    public static MulticastService active(String peerId, int tcpPort, Supplier<List<FileEntry>> files,
                                          Listener listener) throws IOException {
        return new MulticastService(peerId, tcpPort, files, listener);
    }

    // Solo escucha (util para el tracker o el panel de administracion)
    public static MulticastService passive(String peerId, Listener listener) throws IOException {
        return new MulticastService(peerId, 0, null, listener);
    }

    public void start() throws IOException {
        socket = new MulticastSocket(port); // activa SO_REUSEADDR: varios peers en la misma maquina
        socket.setSoTimeout(RECEIVE_TIMEOUT_MS);
        socket.setTimeToLive(ttl);
        socket.setOption(StandardSocketOptions.IP_MULTICAST_LOOP, true); // para probar en una sola PC
        if (iface != null) socket.setNetworkInterface(iface);
        socket.joinGroup(new InetSocketAddress(group, port), iface);
        running = true;

        receiver = new Thread(this::receiveLoop, "mcast-receptor");
        receiver.setDaemon(true);
        receiver.start();

        log("Unido a " + group.getHostAddress() + ":" + port
                + " por " + (iface == null ? "la interfaz por defecto" : iface.getDisplayName())
                + (isActive() ? "" : " (solo escucha)"));

        if (isActive()) {
            send(Announcement.hello(peerId, tcpPort));
            scheduler.scheduleAtFixedRate(this::announceSafely, 0, ANNOUNCE_INTERVAL_MS, TimeUnit.MILLISECONDS);
        }
    }

    // Fuerza un anuncio inmediato
    // util al terminar una descarga
    public void announceNow() {
        if (isActive() && running) scheduler.execute(this::announceSafely);
    }

    private boolean isActive() {
        return files != null;
    }

    private void announceSafely() {
        try {
            List<FileEntry> current = files.get();
            send(new Announcement(Announcement.Type.ANNOUNCE, peerId, tcpPort, round.incrementAndGet(),
                    current == null ? Collections.emptyList() : current));
        } catch (Exception e) {
            if (running) log("No se pudo anunciar: " + e.getMessage());
        }
    }

    // Envia un paquete a la red
    private void send(Announcement a) throws IOException {
        for (byte[] data : a.encode(Announcement.MAX_DATAGRAM)) {
            socket.send(new DatagramPacket(data, data.length, group, port));
        }
    }

    // ciclo completo de recepcion y envio
    private void receiveLoop() {
        byte[] buffer = new byte[65_507];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        while (running) {
            packet.setLength(buffer.length);
            try {
                socket.receive(packet);
            } catch (SocketTimeoutException e) {
                continue;
            } catch (IOException e) {
                if (!running) return;
                log("Error al recibir: " + e.getMessage());
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ie) {
                    return;
                }
                continue;
            }
            Announcement a;
            try {
                a = Announcement.decode(packet.getData(), packet.getOffset(), packet.getLength());
            } catch (IllegalArgumentException e) {
                log("Datagrama ignorado de " + packet.getAddress().getHostAddress() + ": " + e.getMessage());
                continue;
            }
            if (a.peerId().equals(peerId)) continue; // nuestro propio eco

            if (a.type() == Announcement.Type.HELLO && isActive()) {
                // Responder pronto, con algo de azar para que no contesten todos a la vez
                long delay = ThreadLocalRandom.current().nextLong(50, 500);
                scheduler.schedule(this::announceSafely, delay, TimeUnit.MILLISECONDS);
            }
            try {
                listener.onAnnouncement(a, packet.getAddress());
            } catch (RuntimeException e) {
                log("Error procesando anuncio: " + e);
            }
        }
    }

    @Override
    public void close() {
        if (!running) return;
        try {
            if (isActive()) send(Announcement.bye(peerId));
        } catch (IOException ignored) {
        }
        running = false;
        scheduler.shutdownNow();
        try {
            socket.leaveGroup(new InetSocketAddress(group, port), iface);
        } catch (IOException ignored) {
        }
        socket.close();
        log("Multicast detenido");
    }

    /**
     * En Windows la interfaz por defecto suele ser una virtual (Hyper-V, VPN, VirtualBox) y los
     * datagramas no salen a la LAN. Si no se indica una, se busca una interfaz física con IPv4.
     */
    private static NetworkInterface chooseInterface(String wanted) throws SocketException {
        if (wanted != null && !wanted.isBlank()) {
            NetworkInterface ni = NetworkInterface.getByName(wanted);
            if (ni == null) {
                try {
                    ni = NetworkInterface.getByInetAddress(InetAddress.getByName(wanted));
                } catch (IOException ignored) {
                }
            }
            if (ni == null) throw new SocketException("No existe la interfaz " + wanted);
            return ni;
        }
        NetworkInterface fallback = null;
        for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!ni.isUp() || ni.isLoopback() || !ni.supportsMulticast() || ni.isPointToPoint()) continue;
            boolean hasIpv4 = ni.inetAddresses().anyMatch(a -> a instanceof Inet4Address);
            if (!hasIpv4) continue;
            String name = (ni.getDisplayName() + " " + ni.getName()).toLowerCase();
            boolean looksVirtual = ni.isVirtual() || name.contains("virtual") || name.contains("hyper-v")
                    || name.contains("vmware") || name.contains("vbox") || name.contains("vpn")
                    || name.contains("tap") || name.contains("wsl") || name.contains("docker");
            if (!looksVirtual) return ni;
            if (fallback == null) fallback = ni;
        }
        return fallback;
    }

    private static void log(String msg) {
        System.out.println("[MULTICAST] " + msg);
    }
}
