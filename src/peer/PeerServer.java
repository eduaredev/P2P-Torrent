package peer;

import common.FileChunker;
import common.Manifest;
import common.Protocol;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

public class PeerServer {

    private static final int MAX_CLIENTS = 8;
    private static final int CLIENT_TIMEOUT_MS = 30_000;
    private static final double CORRUPT_RATE = Double.parseDouble(System.getProperty("corrupt", "0"));

    private final Path file;
    private final Manifest manifest;
    private final int port;
    private final ExecutorService pool = Executors.newFixedThreadPool(MAX_CLIENTS);
    private volatile boolean running = true;
    private ServerSocket serverSocket;

    public PeerServer(Path file, Manifest manifest, int port) {
        this.file = file;
        this.manifest = manifest;
        this.port = port;
    }

    public void start() throws IOException {
        serverSocket = new ServerSocket(port);
        log("Escuchando en el puerto " + port + " | " + manifest);
        if (CORRUPT_RATE > 0)
            log("MODO PRUEBA: se dañarán bloques con probabilidad " + CORRUPT_RATE);
        while (running) {
            try {
                Socket client = serverSocket.accept();
                pool.submit(() -> handleClient(client));
            } catch (SocketException e) {
                if (running)
                    log("Error en accept: " + e.getMessage());
            }
        }
    }

    private void handleClient(Socket socket) {
        String who = socket.getRemoteSocketAddress().toString();
        log("Conectado: " + who);
        int served = 0;
        try (socket;
                DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()))) {

            socket.setSoTimeout(CLIENT_TIMEOUT_MS);
            boolean open = true;
            while (open) {
                byte type = in.readByte();
                switch (type) {
                    case Protocol.GET_MANIFEST -> Protocol.sendText(out, Protocol.MANIFEST, manifest.toText());
                    case Protocol.GET_BLOCK -> {
                        int index = in.readInt();
                        if (index < 0 || index >= manifest.blockCount()) {
                            Protocol.sendText(out, Protocol.ERROR, "Bloque inexistente: " + index);
                        } else {
                            byte[] data = FileChunker.readBlock(file, manifest, index);
                            if (data.length > 0 && ThreadLocalRandom.current().nextDouble() < CORRUPT_RATE) {
                                data[0] ^= 0x01;
                                log("Modo prueba: bloque " + index + " enviado dañado a " + who);
                            }
                            Protocol.sendBlock(out, index, data);
                            served++;
                        }
                    }
                    case Protocol.BYE -> open = false;
                    default -> {
                        Protocol.sendText(out, Protocol.ERROR, "Mensaje desconocido: " + type);
                        open = false;
                    }
                }
            }
        } catch (EOFException e) {
            log("El cliente cerró la conexión: " + who);
        } catch (SocketTimeoutException e) {
            log("Tiempo de espera agotado: " + who);
        } catch (IOException e) {
            log("Error con " + who + ": " + e.getMessage());
        }
        log("Desconectado: " + who + " (" + served + " bloques enviados)");
    }

    public void stop() {
        running = false;
        try {
            if (serverSocket != null)
                serverSocket.close();
        } catch (IOException ignored) {
        }
        pool.shutdown();
        try {
            if (!pool.awaitTermination(5, TimeUnit.SECONDS))
                pool.shutdownNow();
        } catch (InterruptedException e) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
        log("Servidor detenido");
    }

    private static void log(String msg) {
        System.out.println("[SERVIDOR " + Thread.currentThread().getName() + "] " + msg);
    }

    public static void main(String[] args) {
        if (args.length < 2) {
            System.err.println("Uso: PeerServer <archivo> <puerto> [tamañoBloque]");
            System.exit(1);
        }
        Path file = Path.of(args[0]);
        if (!Files.isRegularFile(file)) {
            System.err.println("No es un archivo válido: " + file);
            System.exit(1);
        }
        try {
            int port = Integer.parseInt(args[1]);
            int blockSize = args.length > 2 ? Integer.parseInt(args[2]) : FileChunker.DEFAULT_BLOCK_SIZE;
            Manifest manifest = FileChunker.createManifest(file, blockSize);
            PeerServer server = new PeerServer(file, manifest, port);
            Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
            server.start();
        } catch (NumberFormatException e) {
            System.err.println("Puerto o tamaño de bloque inválido");
            System.exit(1);
        } catch (IOException e) {
            System.err.println("No se pudo iniciar el servidor: " + e.getMessage());
            System.exit(2);
        }
    }
}