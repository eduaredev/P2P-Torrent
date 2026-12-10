package tracker;

import common.Heartbeat;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/*
Lado del tracker del heartbeat:
 - un hilo recibe los datagramas HB/BYE, actualiza el PeerRegistry y contesta ACK
 - otro revisa cada 5 s y marca caído a quien lleve más de 30 s sin latir.
*/
public final class HeartbeatServer implements AutoCloseable {

    private static final long CHECK_INTERVAL_MS = 5_000;
    private static final int RECEIVE_TIMEOUT_MS = 1_000;

    private final int port;
    private final PeerRegistry registry;
    private final Consumer<String> events;
    private final ScheduledExecutorService reaper = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "detector-caidos");
        t.setDaemon(true);
        return t;
    });
    private DatagramSocket socket;
    private volatile boolean running;

    public HeartbeatServer(int port, PeerRegistry registry, Consumer<String> events) {
        this.port = port;
        this.registry = registry;
        this.events = events;
    }

    public void start() throws IOException {
        socket = new DatagramSocket(port);
        socket.setSoTimeout(RECEIVE_TIMEOUT_MS);
        running = true;
        Thread receiver = new Thread(this::receiveLoop, "heartbeat-udp");
        receiver.setDaemon(true);
        receiver.start();
        reaper.scheduleAtFixedRate(this::checkTimeouts, CHECK_INTERVAL_MS, CHECK_INTERVAL_MS, TimeUnit.MILLISECONDS);
        events.accept("Heartbeat UDP escuchando en el puerto " + port
                + " (caido tras " + Heartbeat.TIMEOUT_MS / 1000 + " s sin latido)");
    }

    private void receiveLoop() {
        byte[] buf = new byte[Heartbeat.MAX_DATAGRAM];
        DatagramPacket p = new DatagramPacket(buf, buf.length);
        while (running) {
            p.setLength(buf.length);
            try {
                socket.receive(p);
            } catch (SocketTimeoutException e) {
                continue;
            } catch (IOException e) {
                if (!running) return;
                events.accept("Error al recibir: " + e.getMessage());
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ie) {
                    return;
                }
                continue;
            }
            String ip = p.getAddress().getHostAddress();
            Heartbeat.Message m;
            try {
                m = Heartbeat.Message.decode(p.getData(), p.getOffset(), p.getLength());
            } catch (IllegalArgumentException e) {
                events.accept("Datagrama invalido de " + ip + ": " + e.getMessage());
                continue;
            }
            long now = System.currentTimeMillis();
            switch (m.type()) {
                case HB -> {
                    PeerRegistry.Change c = registry.heartbeat(m.peerId(), ip, m.tcpPort(), now);
                    String who = "Peer " + shortId(m.peerId()) + " (" + ip + ":" + m.tcpPort() + ")";
                    switch (c) {
                        case NEW -> events.accept(who + " ACTIVO (nuevo)");
                        case BACK_ONLINE -> events.accept(who + " ACTIVO de nuevo");
                        case MOVED -> events.accept(who + " cambio de dirección");
                        case NONE -> { }
                    }
                    sendAck(m.peerId(), p);
                }
                case BYE -> {
                    if (registry.goodbye(m.peerId(), now))
                        events.accept("Peer " + shortId(m.peerId()) + " se desconecto (BYE)");
                }
                case ACK -> { } // el tracker no recibe ACK
            }
        }
    }

    private void sendAck(String peerId, DatagramPacket from) {
        byte[] data = Heartbeat.ack(peerId).encode();
        try {
            socket.send(new DatagramPacket(data, data.length, from.getAddress(), from.getPort()));
        } catch (IOException e) {
            events.accept("No se pudo responder a " + from.getAddress().getHostAddress() + ": " + e.getMessage());
        }
    }

    private void checkTimeouts() {
        long now = System.currentTimeMillis();
        List<PeerRegistry.PeerStatus> dropped = registry.expire(Heartbeat.TIMEOUT_MS, now);
        for (PeerRegistry.PeerStatus p : dropped) {
            events.accept("Peer " + shortId(p.peerId()) + " (" + p.endpoint() + ") CAIDO: "
                    + (now - p.lastSeen()) / 1000 + " s sin latido");
        }
    }

    static String shortId(String id) {
        return id.length() <= 8 ? id : id.substring(0, 8);
    }

    @Override
    public void close() {
        running = false;
        reaper.shutdownNow();
        if (socket != null) socket.close();
    }
}
