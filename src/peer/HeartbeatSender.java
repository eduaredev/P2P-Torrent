package peer;

import common.Heartbeat;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/*
Lado del peer del heartbeat: manda un datagrama UDP al tracker cada 10 s y escucha sus ACK
para avisar si el tracker deja de oírnos (por ejemplo, firewall o tracker apagado).
*/
public final class HeartbeatSender implements AutoCloseable {

    private static final int RECEIVE_TIMEOUT_MS = 1_000;

    private final String peerId;
    private final int tcpPort;
    private final InetAddress tracker;
    private final int trackerPort;
    private final DatagramSocket socket;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "heartbeat");
        t.setDaemon(true);
        return t;
    });
    private volatile boolean running;
    private volatile long lastAck;      // 0 = nunca
    private volatile boolean reachable; // último estado avisado
    private final long startedAt = System.currentTimeMillis();
    private boolean warnedNoAnswer; // solo lo usa el hilo "heartbeat"

    public HeartbeatSender(String trackerHost, int trackerPort, String peerId, int tcpPort) throws IOException {
        this.tracker = InetAddress.getByName(trackerHost);
        this.trackerPort = trackerPort;
        this.peerId = peerId;
        this.tcpPort = tcpPort;
        this.socket = new DatagramSocket(); // puerto local cualquiera; el tracker responde a este
        this.socket.setSoTimeout(RECEIVE_TIMEOUT_MS);
    }

    /** Acepta "host" o "host:puerto". */
    public static HeartbeatSender fromSpec(String spec, String peerId, int tcpPort) throws IOException {
        int colon = spec.lastIndexOf(':');
        String host = colon < 0 ? spec : spec.substring(0, colon);
        int port = colon < 0 ? Heartbeat.DEFAULT_PORT : Integer.parseInt(spec.substring(colon + 1));
        return new HeartbeatSender(host, port, peerId, tcpPort);
    }

    public void start() {
        running = true;
        Thread receiver = new Thread(this::receiveAcks, "heartbeat-ack");
        receiver.setDaemon(true);
        receiver.start();
        scheduler.scheduleAtFixedRate(this::beat, 0, Heartbeat.INTERVAL_MS, TimeUnit.MILLISECONDS);
        log("Enviando latidos a " + target() + " cada " + Heartbeat.INTERVAL_MS / 1000 + " s");
    }

    private void beat() {
        try {
            send(Heartbeat.hb(peerId, tcpPort));
        } catch (IOException e) {
            log("No se pudo enviar el latido: " + e.getMessage());
        }
        // ¿El tracker contestó a alguno de los últimos latidos?
        long now = System.currentTimeMillis();
        if (reachable && now - lastAck > Heartbeat.TIMEOUT_MS) {
            reachable = false;
            log("El tracker " + target() + " dejó de responder a los latidos");
        } else if (lastAck == 0 && !warnedNoAnswer && now - startedAt > Heartbeat.INTERVAL_MS) {
            warnedNoAnswer = true;
            log("Aún no hay respuesta del tracker " + target() + " (¿está encendido? ¿firewall?)");
        }
    }

    private void receiveAcks() {
        byte[] buf = new byte[Heartbeat.MAX_DATAGRAM];
        DatagramPacket p = new DatagramPacket(buf, buf.length);
        while (running) {
            p.setLength(buf.length);
            try {
                socket.receive(p);
            } catch (SocketTimeoutException e) {
                continue;
            } catch (IOException e) {
                // En Windows, si el tracker está apagado llega un ICMP "puerto inalcanzable" y
                // receive() lanza PortUnreachableException: no es grave, se sigue intentando.
                if (!running) return;
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ie) {
                    return;
                }
                continue;
            }
            try {
                Heartbeat.Message m = Heartbeat.Message.decode(p.getData(), p.getOffset(), p.getLength());
                if (m.type() == Heartbeat.Type.ACK && m.peerId().equals(peerId)) {
                    lastAck = System.currentTimeMillis();
                    if (!reachable) {
                        reachable = true;
                        log("El tracker " + target() + " recibe los latidos");
                    }
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void send(Heartbeat.Message m) throws IOException {
        byte[] data = m.encode();
        socket.send(new DatagramPacket(data, data.length, tracker, trackerPort));
    }

    public boolean trackerReachable() {
        return reachable;
    }

    public long lastAckMillis() {
        return lastAck;
    }

    public String target() {
        return tracker.getHostAddress() + ":" + trackerPort;
    }

    @Override
    public void close() {
        if (!running) return;
        running = false;
        scheduler.shutdownNow();
        try {
            send(Heartbeat.bye(peerId)); // el tracker lo marca caído sin esperar los 30 s
        } catch (IOException ignored) {
        }
        socket.close();
    }

    private static void log(String msg) {
        System.out.println("[HEARTBEAT] " + msg);
    }
}
