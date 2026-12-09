package common;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class Manifest {
    private final String fileId;
    private final String fileName;
    private final long fileSize;
    private final int blockSize;
    private final List<String> blockHashes;

    public Manifest(String fileName, long fileSize, int blockSize, List<String> blockHashes) {
        if (blockSize <= 0)
            throw new IllegalArgumentException("blockSize debe ser > 0");
        if (fileSize < 0)
            throw new IllegalArgumentException("fileSize no puede ser negativo");
        int expected = expectedBlockCount(fileSize, blockSize);
        if (blockHashes.size() != expected) {
            throw new IllegalArgumentException(
                    "Se esperaban " + expected + " hashes y llegaron " + blockHashes.size());
        }
        this.fileName = fileName;
        this.fileSize = fileSize;
        this.blockSize = blockSize;
        this.blockHashes = Collections.unmodifiableList(new ArrayList<>(blockHashes));
        this.fileId = Sha256.hex(String.join("", blockHashes).getBytes(StandardCharsets.UTF_8));
    }

    public static int expectedBlockCount(long fileSize, int blockSize) {
        return (int) ((fileSize + blockSize - 1) / blockSize);
    }

    public int blockCount() {
        return blockHashes.size();
    }

    public int blockLength(int index) {
        checkIndex(index);
        long start = (long) index * blockSize;
        return (int) Math.min(blockSize, fileSize - start);
    }

    public long blockOffset(int index) {
        checkIndex(index);
        return (long) index * blockSize;
    }

    public String blockHash(int index) {
        checkIndex(index);
        return blockHashes.get(index);
    }

    private void checkIndex(int index) {
        if (index < 0 || index >= blockHashes.size()) {
            throw new IndexOutOfBoundsException("Bloque inexistente: " + index);
        }
    }

    public void save(Path path) throws IOException {
        try (BufferedWriter w = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            w.write("fileName=" + fileName);
            w.newLine();
            w.write("fileSize=" + fileSize);
            w.newLine();
            w.write("blockSize=" + blockSize);
            w.newLine();
            for (int i = 0; i < blockHashes.size(); i++) {
                w.write("block." + i + "=" + blockHashes.get(i));
                w.newLine();
            }
        }
    }

    public static Manifest load(Path path) throws IOException {
        String name = null;
        long size = -1;
        int bsize = -1;
        List<String> hashes = new ArrayList<>();
        try (BufferedReader r = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isBlank())
                    continue;
                int eq = line.indexOf('=');
                if (eq < 0)
                    throw new IOException("Línea inválida en manifiesto: " + line);
                String key = line.substring(0, eq);
                String value = line.substring(eq + 1);
                switch (key) {
                    case "fileName" -> name = value;
                    case "fileSize" -> size = Long.parseLong(value);
                    case "blockSize" -> bsize = Integer.parseInt(value);
                    default -> {
                        if (key.startsWith("block."))
                            hashes.add(value);
                        else
                            throw new IOException("Clave desconocida: " + key);
                    }
                }
            }
        } catch (NumberFormatException e) {
            throw new IOException("Manifiesto corrupto: " + e.getMessage(), e);
        }
        if (name == null || size < 0 || bsize <= 0) {
            throw new IOException("Manifiesto incompleto: " + path);
        }
        return new Manifest(name, size, bsize, hashes);
    }

    public String fileId() {
        return fileId;
    }

    public String fileName() {
        return fileName;
    }

    public long fileSize() {
        return fileSize;
    }

    public int blockSize() {
        return blockSize;
    }

    @Override
    public String toString() {
        return String.format("Manifest[%s, %,d bytes, %d bloques de %,d B, id=%s...]",
                fileName, fileSize, blockCount(), blockSize, fileId.substring(0, 12));
    }
}
