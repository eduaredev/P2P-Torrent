package common;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

public final class FileChunker {
    public static final int DEFAULT_BLOCK_SIZE = 256 * 1024;

    private FileChunker() {
    }

    public static Manifest createManifest(Path file, int blockSize) throws IOException {
        long size = Files.size(file);
        int count = Manifest.expectedBlockCount(size, blockSize);
        List<String> hashes = new ArrayList<>(count);

        byte[] buffer = new byte[blockSize];
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            for (int i = 0; i < count; i++) {
                int len = (int) Math.min(blockSize, size - (long) i * blockSize);
                raf.readFully(buffer, 0, len);
                hashes.add(Sha256.hex(buffer, 0, len));
            }
        }
        return new Manifest(file.getFileName().toString(), size, blockSize, hashes);
    }

    public static byte[] readBlock(Path file, Manifest m, int index) throws IOException {
        byte[] data = new byte[m.blockLength(index)];
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ)) {
            ByteBuffer buf = ByteBuffer.wrap(data);
            long pos = m.blockOffset(index);
            while (buf.hasRemaining()) {
                int n = ch.read(buf, pos + buf.position());
                if (n < 0)
                    throw new IOException("Fin de archivo inesperado en bloque " + index);
            }
        }
        return data;
    }

    public static boolean verifyBlock(Manifest m, int index, byte[] data) {
        return data.length == m.blockLength(index)
                && Sha256.hex(data).equals(m.blockHash(index));
    }

    public static void preallocate(Path target, long size) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(target.toFile(), "rw")) {
            raf.setLength(size);
        }
    }

    public static void writeBlock(FileChannel ch, Manifest m, int index, byte[] data) throws IOException {
        ByteBuffer buf = ByteBuffer.wrap(data);
        long pos = m.blockOffset(index);
        while (buf.hasRemaining()) {
            ch.write(buf, pos + buf.position());
        }
    }
}
