package peer;

import common.FileChunker;
import common.Manifest;
import common.Protocol;
import common.Sha256;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public class PeerClient {

    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int READ_TIMEOUT_MS = 15_000;
    private static final int MAX_RETRIES = 3;

    private final String host;
    private final int port;
    private final Path downloadDir;

    public PeerClient(String host, int port, Path downloadDir) {
        this.host = host;
        this.port = port;
        this.downloadDir = downloadDir;
    }

    public Path download() throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);
            log("Conectado a " + host + ":" + port);

            try (DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                 DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()))) {

                Manifest manifest = requestManifest(in, out);
                log("Manifiesto recibido: " + manifest);

                Files.createDirectories(downloadDir);
                Path target = downloadDir.resolve(manifest.fileName());
                FileChunker.preallocate(target, manifest.fileSize());

                try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE)) {
                    for (int i = 0; i < manifest.blockCount(); i++) {
                        byte[] data = requestVerifiedBlock(in, out, manifest, i);
                        FileChunker.writeBlock(channel, manifest, i, data);
                        log(String.format("Bloque %d/%d OK (%d%%)",
                                i + 1, manifest.blockCount(), (i + 1) * 100 / manifest.blockCount()));
                    }
                }

                Protocol.sendBye(out);
                return target;
            }
        }
    }

    private Manifest requestManifest(DataInputStream in, DataOutputStream out) throws IOException {
        Protocol.sendGetManifest(out);
        byte type = in.readByte();
        if (type == Protocol.ERROR) throw new IOException("El servidor respondió: " + Protocol.readText(in));
        if (type != Protocol.MANIFEST) throw new IOException("Respuesta inesperada: " + type);
        return Manifest.fromText(Protocol.readText(in));
    }

    private byte[] requestVerifiedBlock(DataInputStream in, DataOutputStream out, Manifest m, int index)
            throws IOException {
        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
            Protocol.sendGetBlock(out, index);
            byte type = in.readByte();
            if (type == Protocol.ERROR) throw new IOException("El servidor respondió: " + Protocol.readText(in));
            if (type != Protocol.BLOCK) throw new IOException("Respuesta inesperada: " + type);

            Protocol.Block block = Protocol.readBlock(in);
            if (block.index() != index) {
                throw new IOException("Se pidió el bloque " + index + " y llegó el " + block.index());
            }
            if (FileChunker.verifyBlock(m, index, block.data())) {
                return block.data();
            }
            log("Bloque " + index + " RECHAZADO (hash no coincide), intento " + attempt + "/" + MAX_RETRIES);
        }
        throw new IOException("El bloque " + index + " llegó corrupto " + MAX_RETRIES + " veces");
    }

    private static void log(String msg) {
        System.out.println("[CLIENTE] " + msg);
    }

    public static void main(String[] args) {
        if (args.length < 2) {
            System.err.println("Uso: PeerClient <host> <puerto> [carpetaDescargas]");
            System.exit(1);
        }
        String host = args[0];
        Path dir = Path.of(args.length > 2 ? args[2] : "descargas");
        try {
            int port = Integer.parseInt(args[1]);
            long start = System.currentTimeMillis();
            Path result = new PeerClient(host, port, dir).download();
            long ms = System.currentTimeMillis() - start;
            log("Descarga completa en " + ms + " ms: " + result.toAbsolutePath());
            log("SHA-256 del archivo: " + Sha256.hex(Files.readAllBytes(result)));
        } catch (NumberFormatException e) {
            System.err.println("Puerto inválido: " + args[1]);
            System.exit(1);
        } catch (ConnectException e) {
            System.err.println("[ERROR] No se pudo conectar a " + host + ":" + args[1] + ". ¿Está corriendo el servidor?");
            System.exit(2);
        } catch (SocketTimeoutException e) {
            System.err.println("[ERROR] El servidor tardó demasiado en responder");
            System.exit(2);
        } catch (EOFException e) {
            System.err.println("[ERROR] El servidor cerró la conexión inesperadamente");
            System.exit(2);
        } catch (IOException e) {
            System.err.println("[ERROR] " + e.getMessage());
            System.exit(2);
        }
    }
}
