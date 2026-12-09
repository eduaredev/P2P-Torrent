package peer;

import common.Sha256;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Descarga desde la línea de comandos, sin multicast: se le dan los peers a mano.
 * Con varios peers reparte los bloques entre ellos ({@link ParallelDownloader}).
 */
public class PeerClient {

    public static void main(String[] args) {
        if (args.length < 2) {
            System.err.println("Uso: PeerClient <fileId> <host:puerto> [host:puerto ...] [-o carpetaDescargas]");
            System.exit(1);
        }
        String fileId = args[0];
        Path dir = Path.of("descargas");
        List<ParallelDownloader.Source> sources = new ArrayList<>();
        try {
            for (int i = 1; i < args.length; i++) {
                if (args[i].equals("-o") && i + 1 < args.length) {
                    dir = Path.of(args[++i]);
                    continue;
                }
                int colon = args[i].lastIndexOf(':');
                if (colon < 0) throw new IllegalArgumentException("Falta el puerto en " + args[i]);
                sources.add(new ParallelDownloader.Source(args[i].substring(0, colon),
                        Integer.parseInt(args[i].substring(colon + 1))));
            }
            Path result = new ParallelDownloader(fileId, sources, dir).download();
            System.out.println("[CLIENTE] Descarga completa: " + result.toAbsolutePath());
            System.out.println("[CLIENTE] SHA-256 del archivo: " + Sha256.hex(Files.readAllBytes(result)));
        } catch (IllegalArgumentException e) {
            System.err.println("[ERROR] " + e.getMessage());
            System.exit(1);
        } catch (IOException e) {
            System.err.println("[ERROR] " + e.getMessage());
            System.exit(2);
        }
    }
}
