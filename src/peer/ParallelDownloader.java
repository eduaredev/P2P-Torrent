package peer;

import common.FileChunker;
import common.Manifest;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
Gestor de descargas paralelas en caso de que mas de un Peer cuente con un archivo
 */
public final class ParallelDownloader {

    /** Mientras se descarga, el archivo lleva este sufijo para que no se comparta a medias. */
    public static final String TEMP_SUFFIX = ".downloading";
    public static final int MAX_BAD_BLOCKS = 3;

    public record Source(String host, int port) {
        @Override
        public String toString() {
            return host + ":" + port;
        }
    }

    private final String fileId;
    private final List<Source> sources;
    private final Path downloadDir;

    // estado compartido, protegido por "lock"
    private final Object lock = new Object();
    private Manifest manifest;
    private BitSet done;
    private BitSet inFlight;
    // Bloque -> workers que lo mandaron dañado (mejor que lo bajen de otros)
    private final Map<Integer, Set<Worker>> failedBy = new HashMap<>();
    private final List<Worker> workers = new ArrayList<>();
    private int aliveWorkers;

    private FileChannel channel;

    public interface ProgressListener {
        void onProgress(int done, int total);
    }

    private volatile ProgressListener progress = (done, total) -> { };

    public ParallelDownloader onProgress(ProgressListener listener) {
        if (listener != null) this.progress = listener;
        return this;
    }

    public ParallelDownloader(String fileId, List<Source> sources, Path downloadDir) {
        if (sources.isEmpty()) throw new IllegalArgumentException("No hay peers de donde descargar");
        this.fileId = fileId;
        this.sources = List.copyOf(sources);
        this.downloadDir = downloadDir;
    }

    // Gestiona las descargas
    public Path download() throws IOException {
        long start = System.currentTimeMillis();
        manifest = fetchManifest();
        int n = manifest.blockCount();
        log("Manifiesto: " + manifest + " | " + sources.size() + " peer(s): " + sources);

        Files.createDirectories(downloadDir);
        String name = safeFileName(manifest.fileName(), manifest.fileId());
        Path temp = downloadDir.resolve(name + "." + manifest.fileId().substring(0, 8) + TEMP_SUFFIX);

        done = new BitSet(n);
        inFlight = new BitSet(n);
        int resumed = resume(temp);
        FileChunker.preallocate(temp, manifest.fileSize());
        if (resumed > 0) {
            log("Retomando descarga: " + resumed + " de " + n + " bloques ya estaban verificados");
            progress.onProgress(resumed, n);
        }
        try (FileChannel ch = FileChannel.open(temp, StandardOpenOption.WRITE)) {
            channel = ch;
            synchronized (lock) {
                for (Source s : sources) workers.add(new Worker(s));
                aliveWorkers = workers.size();
            }
            for (Worker w : workers) w.start();

            synchronized (lock) {
                while (done.cardinality() < n && aliveWorkers > 0) {
                    try {
                        lock.wait();
                    } catch (InterruptedException e) {
                        for (Worker w : workers) w.interrupt();
                        Thread.currentThread().interrupt();
                        throw new IOException("Descarga interrumpida");
                    }
                }
            }
            for (Worker w : workers) {
                try {
                    w.join(PeerConnection.READ_TIMEOUT_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            ch.force(false);
        }

        int missing;
        synchronized (lock) {
            missing = n - done.cardinality();
        }
        printSummary(System.currentTimeMillis() - start);
        if (missing > 0) {
            throw new IOException("Faltan " + missing + " de " + n
                    + " bloques: ningún peer disponible pudo entregarlos (se conserva " + temp.getFileName() + ")");
        }
        Path target = uniqueTarget(downloadDir, name);
        moveIntoPlace(temp, target);
        return target;
    }

    private int resume(Path temp) {
        try {
            if (!Files.isRegularFile(temp) || Files.size(temp) != manifest.fileSize()) return 0;
            int count = 0;
            for (int i = 0; i < manifest.blockCount(); i++) {
                if (FileChunker.verifyBlock(manifest, i, FileChunker.readBlock(temp, manifest, i))) {
                    done.set(i);
                    count++;
                }
            }
            return count;
        } catch (IOException e) {
            log("No se pudo revisar la descarga anterior: " + e.getMessage());
            done.clear();
            return 0;
        }
    }

    static String safeFileName(String name, String fileId) {
        String base = name.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1);
        base = base.replaceAll("[<>:\"|?*\\x00-\\x1F]", "_").strip();
        while (base.endsWith(".")) base = base.substring(0, base.length() - 1);
        if (base.isEmpty()) base = "archivo-" + fileId.substring(0, 8);
        return base;
    }

    static Path uniqueTarget(Path dir, String name) {
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        Path candidate = dir.resolve(name);
        for (int i = 1; Files.exists(candidate); i++) candidate = dir.resolve(stem + " (" + i + ")" + ext);
        return candidate;
    }

    // es una breve respuesta para obtener el manifiesto de los archivos para que 
    // se compruebe que multiples peer lo tengan y poder ser en paralelo
    private Manifest fetchManifest() throws IOException {
        IOException last = null;
        for (Source s : sources) {
            try (PeerConnection c = new PeerConnection(s.host(), s.port())) {
                return c.getManifest(fileId);
            } catch (IOException e) {
                log("No se obtuvo el manifiesto de " + s + ": " + e.getMessage());
                last = e;
            }
        }
        throw new IOException("Ningun peer entrego el manifiesto", last);
    }

    // elige los bloques por orden de rareza (la cantidad de peers que tienen el bloque) 
    // se prefiere los que sean mas raros que aun no han sido enviados (pendiente) 
    // retorna -1 cuando ese Worker ya no tenga nada que hacer
    private int take(Worker w) throws InterruptedException {
        synchronized (lock) {
            int n = manifest.blockCount();
            while (true) {
                if (done.cardinality() == n) return -1;

                int best = -1;
                int bestRarity = Integer.MAX_VALUE;
                boolean couldGetLater = false;
                for (int i = w.have.nextSetBit(0); i >= 0 && i < n; i = w.have.nextSetBit(i + 1)) {
                    if (done.get(i)) continue;
                    couldGetLater = true;
                    if (inFlight.get(i)) continue;
                    if (failedBy.getOrDefault(i, Set.of()).contains(w) && anotherWorkerCanTake(i, w)) continue;
                    int rarity = rarity(i);
                    if (rarity < bestRarity) {
                        best = i;
                        bestRarity = rarity;
                    }
                }
                if (best >= 0) {
                    inFlight.set(best);
                    return best;
                }
                if (!couldGetLater) return -1;
                lock.wait();
            }
        }
    }

    // Cuantos peers tienen ese bloque?
    private int rarity(int i) {
        int count = 0;
        for (Worker w : workers) if (w.alive && w.have != null && w.have.get(i)) count++;
        return count;
    }

    // retorna si el Worker puede gestionar o no ese bloque
    private boolean anotherWorkerCanTake(int i, Worker except) {
        Set<Worker> failed = failedBy.getOrDefault(i, Set.of());
        for (Worker w : workers) {
            if (w != except && w.alive && w.have != null && w.have.get(i) && !failed.contains(w)) return true;
        }
        return false;
    }

    // ya se completo el envio de bloque?
    private void completed(int index, Worker w) {
        synchronized (lock) {
            inFlight.clear(index);
            done.set(index);
            failedBy.remove(index);
            w.blocksOk++;
            int count = done.cardinality();
            int n = manifest.blockCount();
            log(String.format("Bloque %d <- %s (%d/%d, %d%%)", index, w.source, count, n, count * 100 / n));
            progress.onProgress(count, n);
            lock.notifyAll();
        }
    }

    // si todo lo demas falla y no se pudo enviar, se retorna el bloque (que habia sido enviado corrupto) 
    // a la colade pendientes
    private void giveBack(int index, Worker w, boolean corrupt) {
        synchronized (lock) {
            inFlight.clear(index);
            if (corrupt) failedBy.computeIfAbsent(index, k -> new HashSet<>()).add(w);
            lock.notifyAll();
        }
    }

    // el worker ya acabo? -> entonces libera y avisa
    private void workerFinished(Worker w) {
        synchronized (lock) {
            w.alive = false;
            aliveWorkers--;
            lock.notifyAll();
        }
    }

    // avisa que un Worker tiene un bloque 
    private void registerHave(Worker w, BitSet have) {
        synchronized (lock) {
            w.have = have;
            lock.notifyAll();
        }
    }


    // Worker: clase que se encarga de gestionar los envios 
    private final class Worker extends Thread {
        final Source source;
        /** Bloques que anuncia este peer; null hasta recibir su HAVE. Protegido por 'lock'. */
        BitSet have;
        boolean alive = true;
        int blocksOk;
        int blocksBad;
        String exitReason = "termino";

        Worker(Source source) {
            super("worker-" + source);
            this.source = source;
            setDaemon(true);
        }

        @Override
        public void run() {
            try (PeerConnection c = new PeerConnection(source.host(), source.port())) {
                registerHave(this, c.getHave(fileId, manifest.blockCount()));
                while (true) {
                    int index = take(this);
                    if (index < 0) break;

                    byte[] data;
                    try {
                        data = c.getBlock(fileId, index);
                    } catch (IOException e) {
                        giveBack(index, this, false);
                        throw e;
                    }
                    if (!FileChunker.verifyBlock(manifest, index, data)) {
                        blocksBad++;
                        giveBack(index, this, true);
                        log("Bloque " + index + " DAÑADO desde " + source + " (" + blocksBad + "/"
                                + MAX_BAD_BLOCKS + "); vuelve a la cola");
                        if (blocksBad >= MAX_BAD_BLOCKS) {
                            exitReason = "vetado por mandar " + blocksBad + " bloques dañados";
                            log("Peer " + source + " " + exitReason);
                            break;
                        }
                        continue;
                    }
                    try {
                        FileChunker.writeBlock(channel, manifest, index, data);
                    } catch (IOException e) {
                        giveBack(index, this, false);
                        throw e;
                    }
                    completed(index, this);
                }
            } catch (InterruptedException e) {
                exitReason = "interrumpido";
            } catch (IOException e) {
                exitReason = "se cayo: " + e.getMessage();
                log("Peer " + source + " " + exitReason + "; sus bloques pasan a los demas");
            } finally {
                workerFinished(this);
            }
        }
    }

    private void printSummary(long ms) {
        synchronized (lock) {
            log("Resumen (" + ms + " ms):");
            for (Worker w : workers) {
                log(String.format("  %-21s %5d bloques OK, %d dañados, %s",
                        w.source, w.blocksOk, w.blocksBad, w.exitReason));
            }
        }
    }

    private static void moveIntoPlace(Path temp, Path target) throws IOException {
        try {
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target);
        }
    }

    private static void log(String msg) {
        System.out.println("[DESCARGA] " + msg);
    }
}
