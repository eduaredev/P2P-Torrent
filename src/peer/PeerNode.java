package peer;

import common.FileChunker;
import discovery.Announcement.FileEntry;
import discovery.MulticastService;
import discovery.PeerDirectory;
import discovery.PeerDirectory.RemotePeer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/*
PeerNode comparte los archivos de una carpeta por TCP, anuncia por multicast lo que tiene,
descubre a los demas peers de la red y permite descargar lo que ellos anuncian
*/
public class PeerNode {

    private static final long RESCAN_INTERVAL_MS = 15_000;
    private static final long PURGE_INTERVAL_MS = 5_000;

    private final String peerId = UUID.randomUUID().toString();
    private final int tcpPort;
    private final SharedLibrary library;
    private final PeerServer server;
    private final PeerDirectory directory = new PeerDirectory(MulticastService.PEER_TIMEOUT_MS);
    private final MulticastService multicast;

    // latidos UDP al tracker; null si no se indico tracker (-Dtracker=host[:puerto])
    private final HeartbeatSender heartbeat;
    private final ScheduledExecutorService maintenance = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "mantenimiento");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService downloads = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "descargas");
        t.setDaemon(true);
        return t;
    });
    // ultima lista mostrada con "archivos", para poder elegir por numero.
    private volatile List<FileEntry> lastListing = List.of();

    public PeerNode(Path sharedFolder, int tcpPort, int blockSize) throws IOException {
        this(sharedFolder, tcpPort, blockSize, System.getProperty("tracker"));
    }

    public PeerNode(Path sharedFolder, int tcpPort, int blockSize, String trackerSpec) throws IOException {
        this.tcpPort = tcpPort;
        this.library = new SharedLibrary(sharedFolder, blockSize);
        this.server = new PeerServer(library, tcpPort);
        this.multicast = MulticastService.active(peerId, tcpPort, library::announcedFiles, directory);
        this.heartbeat = trackerSpec == null || trackerSpec.isBlank()
                ? null : HeartbeatSender.fromSpec(trackerSpec.trim(), peerId, tcpPort);
        directory.onEvent(msg -> log(msg));
    }

    // iniciar el servicio del peer
    public void start() throws IOException {
        library.scan();
        server.bind();
        Thread serverThread = new Thread(server::serve, "servidor-tcp");
        serverThread.setDaemon(true);
        serverThread.start();

        multicast.start();
        if (heartbeat != null) heartbeat.start();
        else log("Sin tracker (usa -Dtracker=host[:puerto] para mandar latidos UDP)");
        log("Peer " + PeerDirectory.shortId(peerId) + " listo. Escribe 'ayuda' para ver los comandos.");

        maintenance.scheduleAtFixedRate(this::rescan, RESCAN_INTERVAL_MS, RESCAN_INTERVAL_MS, TimeUnit.MILLISECONDS);
        maintenance.scheduleAtFixedRate(directory::purgeExpired, PURGE_INTERVAL_MS, PURGE_INTERVAL_MS,
                TimeUnit.MILLISECONDS);
    }

    // re escanear
    private void rescan() {
        try {
            if (library.scan()) multicast.announceNow();
        } catch (IOException e) {
            log("No se pudo releer la carpeta: " + e.getMessage());
        }
    }

    public void refreshNow() throws IOException {
        if (library.scan()) multicast.announceNow();
    }

    public Path download(String fileId, ParallelDownloader.ProgressListener listener) throws IOException {
        List<ParallelDownloader.Source> sources = new ArrayList<>();
        for (RemotePeer p : directory.peersWith(fileId))
            sources.add(new ParallelDownloader.Source(p.address().getHostAddress(), p.tcpPort()));
        if (sources.isEmpty()) throw new IOException("Ningún peer activo tiene ese archivo ahora mismo");
        Path result = new ParallelDownloader(fileId, sources, library.folder()).onProgress(listener).download();
        library.scan();
        multicast.announceNow();
        return result;
    }

    public String peerId() {
        return peerId;
    }

    public int tcpPort() {
        return tcpPort;
    }

    public SharedLibrary library() {
        return library;
    }

    public PeerDirectory directory() {
        return directory;
    }

    public String trackerTarget() {
        return heartbeat == null ? null : heartbeat.target();
    }

    public boolean trackerReachable() {
        return heartbeat != null && heartbeat.trackerReachable();
    }

    public long trackerLastAck() {
        return heartbeat == null ? 0 : heartbeat.lastAckMillis();
    }

    // detener todo 
    public void stop() {
        maintenance.shutdownNow();
        downloads.shutdownNow();
        if (heartbeat != null) heartbeat.close(); // manda BYE al tracker
        multicast.close();
        server.stop();
    }

    // funcion para los comandos de ayuda de la consola de los Peers
    private boolean console() throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line;
        while ((line = in.readLine()) != null) {
            String[] parts = line.replace("﻿", "").trim().split("\\s+", 2);
            String cmd = parts[0].toLowerCase();
            String arg = parts.length > 1 ? parts[1].trim() : "";
            switch (cmd) {
                case "" -> { }
                case "ayuda", "help", "?" -> printHelp();
                case "archivos", "ls" -> listNetworkFiles();
                case "peers" -> listPeers();
                case "mios" -> listMine();
                case "descargar", "get" -> download(arg);
                case "anunciar" -> { multicast.announceNow(); log("Anuncio enviado"); }
                case "tracker" -> trackerStatus();
                case "esperar" -> sleepSeconds(arg);
                case "salir", "exit", "quit" -> { return true; }
                default -> log("Comando desconocido: " + cmd + " (escribe 'ayuda')");
            }
        }
        return false;
    }

    // comando ayuda
    private static void printHelp() {
        System.out.println("""
                Comandos:
                  archivos            archivos anunciados en la red y cuántos peers tienen cada uno
                  peers               peers descubiertos por multicast
                  mios                archivos de mi carpeta compartida
                  descargar <n|id>    descarga el archivo n de la última lista (o por prefijo de fileId)
                  anunciar            manda ahora mismo el anuncio multicast
                  tracker             estado de los latidos UDP al tracker
                  salir""");
    }

    // comando tracker
    private void trackerStatus() {
        if (heartbeat == null) {
            log("Sin tracker configurado (arranca con -Dtracker=host[:puerto])");
            return;
        }
        long ack = heartbeat.lastAckMillis();
        log("Tracker " + heartbeat.target() + ": "
                + (heartbeat.trackerReachable() ? "recibe los latidos" : "no responde")
                + (ack > 0 ? ", última confirmación hace " + (System.currentTimeMillis() - ack) / 1000 + " s" : ""));
    }

    // comando listar archivos de la red
    private void listNetworkFiles() {
        List<FileEntry> files = directory.knownFiles();
        lastListing = files;
        if (files.isEmpty()) {
            log("Aún no se conoce ningún archivo en la red");
            return;
        }
        System.out.printf("  %-3s %-36s %12s %7s %6s  %s%n", "#", "nombre", "tamaño", "bloques", "peers", "fileId");
        for (int i = 0; i < files.size(); i++) {
            FileEntry f = files.get(i);
            String mine = library.has(f.fileId()) ? " (ya lo tengo)" : "";
            System.out.printf("  %-3d %-36s %,12d %7d %6d  %s...%s%n", i + 1, truncate(f.name(), 36), f.size(),
                    f.blockCount(), directory.peersWith(f.fileId()).size(), f.fileId().substring(0, 12), mine);
        }
    }

    // comando listar nodos
    private void listPeers() {
        List<RemotePeer> peers = directory.peers();
        if (peers.isEmpty()) {
            log("No se ha descubierto ningún peer");
            return;
        }
        long now = System.currentTimeMillis();
        for (RemotePeer p : peers) {
            System.out.printf("  %s  %-21s  %d archivo(s), último anuncio hace %d s%n",
                    PeerDirectory.shortId(p.peerId()), p.endpoint(), p.files().size(), (now - p.lastSeen()) / 1000);
        }
    }

    // listar mis archivos
    private void listMine() {
        if (library.entries().isEmpty()) {
            log("La carpeta " + library.folder() + " está vacía");
            return;
        }
        for (SharedLibrary.Entry e : library.entries())
            System.out.println("  " + e.manifest());
    }

    // solicitar un archivo de la red, si no lo tengo se solicita, y si no pus no
    private void download(String arg) {
        FileEntry f = resolve(arg);
        if (f == null) return;
        if (library.has(f.fileId())) {
            log("Ya tienes " + f.name());
            return;
        }
        List<ParallelDownloader.Source> sources = new ArrayList<>();
        for (RemotePeer p : directory.peersWith(f.fileId()))
            sources.add(new ParallelDownloader.Source(p.address().getHostAddress(), p.tcpPort()));
        if (sources.isEmpty()) {
            log("Ningún peer activo anuncia " + f.name());
            return;
        }
        log("Descargando " + f.name() + " en paralelo desde " + sources.size() + " peer(s)");
        downloads.submit(() -> {
            try {
                Path result = new ParallelDownloader(f.fileId(), sources, library.folder()).download();
                log("Descarga completa: " + result);
                library.scan();
                multicast.announceNow(); // ahora yo también lo comparto
            } catch (IOException e) {
                log("No se pudo descargar " + f.name() + ": " + e.getMessage());
            }
        });
    }

    // funcion que retorna si se encontro un archivo o nop
    private FileEntry resolve(String arg) {
        if (arg.isEmpty()) {
            log("Uso: descargar <número|prefijo de fileId>");
            return null;
        }
        if (arg.matches("\\d{1,4}")) {
            int n = Integer.parseInt(arg);
            List<FileEntry> listing = lastListing;
            if (n < 1 || n > listing.size()) {
                log("Número fuera de rango; usa 'archivos' para ver la lista");
                return null;
            }
            return listing.get(n - 1);
        }
        List<FileEntry> matches = new ArrayList<>();
        for (FileEntry f : directory.knownFiles())
            if (f.fileId().startsWith(arg.toLowerCase())) matches.add(f);
        if (matches.size() == 1) return matches.get(0);
        log(matches.isEmpty() ? "Ningún archivo con ese fileId" : "El prefijo es ambiguo, escribe más caracteres");
        return null;
    }

    // simplemente se toma un tiempo, util por si quiero esperar a que otro peer descargue algo para luego yo hacerlo
    private static void sleepSeconds(String arg) {
        try {
            Thread.sleep((long) (Double.parseDouble(arg.isEmpty() ? "1" : arg) * 1000));
        } catch (NumberFormatException | InterruptedException ignored) {
        }
    }

    // que se vea el uuid del archivo estilo commit de github
    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }

    // log estandar de terminal de los peer
    private static void log(String msg) {
        System.out.println("[PEER] " + msg);
    }

    // ciclo de los peers
    public static void main(String[] args) throws Exception {
        // Evita que Java use IPv6 para el multicast en Windows (el grupo es IPv4).
        System.setProperty("java.net.preferIPv4Stack", "true");
        if (args.length < 2) {
            System.err.println("Uso: PeerNode <carpetaCompartida> <puertoTCP> [tamañoBloque]");
            System.exit(1);
        }
        int port;
        int blockSize;
        try {
            port = Integer.parseInt(args[1]);
            blockSize = args.length > 2 ? Integer.parseInt(args[2]) : FileChunker.DEFAULT_BLOCK_SIZE;
        } catch (NumberFormatException e) {
            System.err.println("Puerto o tamaño de bloque inválido");
            System.exit(1);
            return;
        }

        PeerNode node = new PeerNode(Path.of(args[0]), port, blockSize);
        try {
            node.start();
        } catch (IOException e) {
            System.err.println("[ERROR] No se pudo iniciar el peer: " + e.getMessage());
            System.exit(2);
        }
        CountDownLatch stopped = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            node.stop();
            stopped.countDown();
        }));

        boolean quit = node.console();
        // si la entrada estandar se cierra (PE el peer corre en segundo plano) se sigue compartiendo
        // hasta que se detenga el proceso en terminal. con "salir" si termina el proceso.
        if (!quit && !Boolean.getBoolean("p2p.exitOnEof")) {
            stopped.await();
        }
        System.exit(0); // el shutdown hook manda el BYE por multicast
    }
}
