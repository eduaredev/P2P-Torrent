package tracker;

import common.Heartbeat;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/*
Tracker
(aunque por ahora solo recibe el heartbeat UDP y lleva la lista de peers activos/caidos)
*/
public class Tracker {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final PeerRegistry registry = new PeerRegistry();
    private final HeartbeatServer heartbeat;

    public Tracker(int udpPort) {
        this.heartbeat = new HeartbeatServer(udpPort, registry, Tracker::log);
    }

    public void start() throws IOException {
        heartbeat.start();
        log("Tracker listo. Escribe 'ayuda' para ver los comandos.");
    }

    public void stop() {
        heartbeat.close();
    }

    private boolean console() throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line;
        while ((line = in.readLine()) != null) {
            String cmd = line.replace("﻿", "").trim().toLowerCase();
            switch (cmd) {
                case "" -> { }
                case "peers" -> listPeers();
                case "ayuda", "help", "?" -> System.out.println("""
                        Comandos:
                          peers   peers registrados y su estado (activo / caido)
                          salir""");
                case "salir", "exit", "quit" -> { return true; }
                default -> log("Comando desconocido: " + cmd);
            }
        }
        return false;
    }

    private void listPeers() {
        List<PeerRegistry.PeerStatus> all = registry.all();
        if (all.isEmpty()) {
            log("Ningun peer ha mandado latidos todavia");
            return;
        }
        long now = System.currentTimeMillis();
        System.out.printf("  %-8s  %-21s  %-7s  %s%n", "peer", "direccion", "estado", "ultimo latido");
        for (PeerRegistry.PeerStatus p : all) {
            System.out.printf("  %-8s  %-21s  %-7s  hace %d s%n", HeartbeatServer.shortId(p.peerId()),
                    p.endpoint(), p.online() ? "ACTIVO" : "CAIDO", (now - p.lastSeen()) / 1000);
        }
        System.out.println("  " + registry.onlineCount() + " activo(s) de " + all.size());
    }

    private static void log(String msg) {
        System.out.println("[TRACKER " + LocalTime.now().format(TIME) + "] " + msg);
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.net.preferIPv4Stack", "true");
        int udpPort = Heartbeat.DEFAULT_PORT;
        if (args.length > 0) {
            try {
                udpPort = Integer.parseInt(args[0]);
            } catch (NumberFormatException e) {
                System.err.println("Uso: Tracker [puertoUDP]   (por defecto " + Heartbeat.DEFAULT_PORT + ")");
                System.exit(1);
            }
        }
        Tracker tracker = new Tracker(udpPort);
        try {
            tracker.start();
        } catch (IOException e) {
            System.err.println("[ERROR] No se pudo iniciar el tracker: " + e.getMessage());
            System.exit(2);
        }
        CountDownLatch stopped = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            tracker.stop();
            stopped.countDown();
        }));
        boolean quit = tracker.console();
        if (!quit && !Boolean.getBoolean("p2p.exitOnEof")) stopped.await();
        System.exit(0);
    }
}
