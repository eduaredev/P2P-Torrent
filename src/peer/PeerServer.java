package peer;

import common.FileChunker;
import common.Protocol;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

// Sirve por TCP los bloques de todos los archivos de una SharedLibrary
public class PeerServer {

    private static final int CORE_CLIENTS = 8;
    private static final int MAX_CLIENTS = 32;
    private static final int CLIENT_TIMEOUT_MS = 30_000;
    private static final double CORRUPT_RATE = Double.parseDouble(System.getProperty("corrupt", "0"));
    // @Eduardo, si quieres debuggear, puedes meterle el delay
    private static final long DELAY_MS = Long.getLong("delay", 0);

    private final SharedLibrary library;
    private final int port;
    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(CORE_CLIENTS, MAX_CLIENTS,
            60, TimeUnit.SECONDS, new SynchronousQueue<>());
    private volatile boolean running = true;
    private ServerSocket serverSocket;

    public PeerServer(SharedLibrary library, int port) {
        this.library = library;
        this.port = port;
    }

    // Abre un puerto
    // esto esta separado de serve() para detectar "puerto ocupado" antes de anunciarse
    public void bind() throws IOException {
        serverSocket = new ServerSocket(port);
        log("Escuchando en el puerto " + port + " | " + library.entries().size()
                + " archivo(s) en " + library.folder());
        if (CORRUPT_RATE > 0)
            log("MODO PRUEBA: se dañarán bloques con probabilidad " + CORRUPT_RATE);
        if (DELAY_MS > 0)
            log("MODO PRUEBA: cada bloque se retrasa " + DELAY_MS + " ms");
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // Acepta clientes hasta que se llame a stop()
    public void serve() {
        while (running) {
            try {
                Socket client = serverSocket.accept();
                try {
                    pool.execute(() -> handleClient(client));
                } catch (RejectedExecutionException e) {
                    rejectBusy(client);
                }
            } catch (IOException e) {
                if (running) log("Error en accept: " + e.getMessage());
            }
        }
    }

    public void start() throws IOException {
        bind();
        serve();
    }

    private void rejectBusy(Socket client) {
        try (client;
                DataOutputStream out = new DataOutputStream(new BufferedOutputStream(client.getOutputStream()))) {
            Protocol.sendText(out, Protocol.ERROR, "Peer ocupado (" + MAX_CLIENTS + " conexiones), intenta con otro");
        } catch (IOException ignored) {
        }
        log("Conexión rechazada por estar lleno: " + client.getRemoteSocketAddress());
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
                    case Protocol.GET_MANIFEST -> {
                        String fileId = in.readUTF();
                        SharedLibrary.Entry e = library.get(fileId);
                        if (e == null) Protocol.sendText(out, Protocol.ERROR, "No comparto el archivo " + fileId);
                        else Protocol.sendText(out, Protocol.MANIFEST, e.manifest().toText());
                    }
                    case Protocol.GET_HAVE -> {
                        String fileId = in.readUTF();
                        SharedLibrary.Entry e = library.get(fileId);
                        if (e == null) {
                            Protocol.sendText(out, Protocol.ERROR, "No comparto el archivo " + fileId);
                        } else {
                            int n = e.manifest().blockCount();
                            BitSet all = new BitSet(n);
                            all.set(0, n);
                            Protocol.sendHave(out, fileId, n, all);
                        }
                    }
                    case Protocol.GET_BLOCK -> {
                        String fileId = in.readUTF();
                        int index = in.readInt();
                        SharedLibrary.Entry e = library.get(fileId);
                        if (e == null) {
                            Protocol.sendText(out, Protocol.ERROR, "No comparto el archivo " + fileId);
                        } else if (index < 0 || index >= e.manifest().blockCount()) {
                            Protocol.sendText(out, Protocol.ERROR, "Bloque inexistente: " + index);
                        } else {
                            if (DELAY_MS > 0) sleepQuietly(DELAY_MS);
                            byte[] data = FileChunker.readBlock(e.path(), e.manifest(), index);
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

    // Servidor sin descubrimiento, solo comparte la carpeta
    public static void main(String[] args) {
        if (args.length < 2) {
            System.err.println("Uso: PeerServer <carpetaCompartida> <puerto>");
            System.exit(1);
        }
        try {
            int port = Integer.parseInt(args[1]);
            SharedLibrary library = new SharedLibrary(Path.of(args[0]), FileChunker.DEFAULT_BLOCK_SIZE);
            library.scan();
            for (SharedLibrary.Entry e : library.entries())
                log("  " + e.manifest().fileId() + "  " + e.manifest().fileName());
            PeerServer server = new PeerServer(library, port);
            Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
            server.start();
        } catch (NumberFormatException e) {
            System.err.println("Puerto inválido: " + args[1]);
            System.exit(1);
        } catch (IOException e) {
            System.err.println("No se pudo iniciar el servidor: " + e.getMessage());
            System.exit(2);
        }
    }
}