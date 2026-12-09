package tools;

import common.FileChunker;
import common.Manifest;
import common.Sha256;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ChunkDemo {
    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("Uso: ChunkDemo <archivo> [tamañoBloqueEnBytes]");
            System.exit(1);
        }
        Path original = Path.of(args[0]);
        int blockSize = args.length > 1 ? Integer.parseInt(args[1]) : FileChunker.DEFAULT_BLOCK_SIZE;

        try {
            run(original, blockSize);
        } catch (IOException e) {
            System.err.println("[ERROR] E/S: " + e.getMessage());
            System.exit(2);
        }
    }

    private static void run(Path original, int blockSize) throws IOException {
        Manifest created = FileChunker.createManifest(original, blockSize);
        Path manifestPath = Path.of(original.getFileName() + ".manifest");
        created.save(manifestPath);
        System.out.println("[1] Manifiesto creado: " + created);
        System.out.println("    Guardado en " + manifestPath.toAbsolutePath());

        Manifest m = Manifest.load(manifestPath);
        System.out.println("[2] Manifiesto cargado, mismo fileId: " + m.fileId().equals(created.fileId()));

        Path target = Path.of("descargado_" + m.fileName());
        FileChunker.preallocate(target, m.fileSize());

        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < m.blockCount(); i++)
            order.add(i);
        Collections.shuffle(order);
        int corruptIndex = order.get(0);

        try (FileChannel out = FileChannel.open(target, StandardOpenOption.WRITE)) {
            for (int idx : order) {
                byte[] data = FileChunker.readBlock(original, m, idx);
                if (idx == corruptIndex) {
                    data[0] ^= 0x01;
                }
                if (!FileChunker.verifyBlock(m, idx, data)) {
                    System.out.println("    Bloque " + idx + " RECHAZADO (hash no coincide) -> se vuelve a pedir");
                    data = FileChunker.readBlock(original, m, idx);
                    if (!FileChunker.verifyBlock(m, idx, data)) {
                        throw new IOException("El bloque " + idx + " sigue corrupto");
                    }
                }
                FileChunker.writeBlock(out, m, idx, data);
            }
        }
        System.out.println("[3] " + m.blockCount() + " bloques escritos en orden aleatorio en " + target);

        String h1 = Sha256.hex(Files.readAllBytes(original));
        String h2 = Sha256.hex(Files.readAllBytes(target));
        System.out.println("[4] SHA-256 original:      " + h1);
        System.out.println("    SHA-256 reconstruido:  " + h2);
        System.out.println(h1.equals(h2) ? "    OK: archivos idénticos" : "    FALLO: los archivos difieren");
    }
}
