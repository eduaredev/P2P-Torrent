package peer;

import common.FileChunker;
import common.Manifest;
import discovery.Announcement.FileEntry;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/*
    Archivos de la carpeta compartida de un peer, indexados por fileId
    Cada archivo se trocea una sola vez
        solo se vuelve a calcular si cambia su tamanio o fecha
*/
public final class SharedLibrary {

    public record Entry(Path path, Manifest manifest) { }

    private record Cached(long size, long modified, Entry entry) { }

    private final Path folder;
    private final int blockSize;
    private final Map<Path, Cached> cache = new HashMap<>();
    private final ConcurrentHashMap<String, Entry> byId = new ConcurrentHashMap<>();

    public SharedLibrary(Path folder, int blockSize) {
        this.folder = folder.toAbsolutePath().normalize();
        this.blockSize = blockSize;
    }

    // Relee la carpeta
    // Devuelve true si cambio el conjunto de archivos compartidos
    public synchronized boolean scan() throws IOException {
        Files.createDirectories(folder);
        Set<String> before = new HashSet<>(byId.keySet());
        Set<Path> seen = new HashSet<>();

        try (DirectoryStream<Path> ds = Files.newDirectoryStream(folder)) {
            for (Path p : ds) {
                if (!Files.isRegularFile(p) || isIgnored(p.getFileName().toString())) continue;
                seen.add(p);
                long size = Files.size(p);
                long modified = Files.getLastModifiedTime(p).toMillis();
                Cached c = cache.get(p);
                if (c != null && c.size() == size && c.modified() == modified) continue;
                try {
                    Manifest m = FileChunker.createManifest(p, blockSize);
                    cache.put(p, new Cached(size, modified, new Entry(p, m)));
                    log("Indexado " + m);
                } catch (IOException e) {
                    log("No se pudo indexar " + p.getFileName() + ": " + e.getMessage());
                }
            }
        }
        cache.keySet().retainAll(seen);

        byId.clear();
        for (Cached c : cache.values()) byId.put(c.entry().manifest().fileId(), c.entry());
        return !before.equals(byId.keySet());
    }

    // Archivos que no se comparten: ocultos, descargas en curso y metadatos
    static boolean isIgnored(String name) {
        return name.startsWith(".")
                || name.endsWith(ParallelDownloader.TEMP_SUFFIX)
                || name.endsWith(".part")
                || name.endsWith(".manifest");
    }

    public Entry get(String fileId) {
        return byId.get(fileId);
    }

    public boolean has(String fileId) {
        return byId.containsKey(fileId);
    }

    public Collection<Entry> entries() {
        return new ArrayList<>(byId.values());
    }

    // Lo que se anuncia por multicast
    public List<FileEntry> announcedFiles() {
        List<FileEntry> list = new ArrayList<>();
        for (Entry e : byId.values()) {
            Manifest m = e.manifest();
            list.add(new FileEntry(m.fileId(), m.fileSize(), m.blockCount(), m.fileName()));
        }
        return list;
    }

    public Path folder() {
        return folder;
    }

    private static void log(String msg) {
        System.out.println("[CARPETA] " + msg);
    }
}
