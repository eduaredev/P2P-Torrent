package discovery;

import discovery.Announcement.FileEntry;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/*
    Lista de peers descubiertos por multicast y de los archivos que tiene cada uno

    Es la informacion que necesita la descarga paralela
    para un fileId, que peers lo sirven
*/
public final class PeerDirectory implements MulticastService.Listener {

    public static final class RemotePeer {
        private final String peerId;
        private InetAddress address;
        private int tcpPort;
        private long lastSeen;
        private long round = -1;
        private final Map<String, FileEntry> files = new LinkedHashMap<>();

        private RemotePeer(String peerId) {
            this.peerId = peerId;
        }

        // Devuelve true si cambia la lista de archivos
        private synchronized boolean apply(Announcement a, InetAddress from, long now) {
            address = from;
            if (a.tcpPort() > 0) tcpPort = a.tcpPort();
            lastSeen = now;
            if (a.type() != Announcement.Type.ANNOUNCE) return false;

            Map<String, FileEntry> before = new LinkedHashMap<>(files);
            if (a.round() != round) {
                // Nuevo loop: la lista se reemplaza (asi se notan los archivos que ya no tiene)
                files.clear();
                round = a.round();
            }
            for (FileEntry f : a.files()) files.put(f.fileId(), f);
            return !before.keySet().equals(files.keySet());
        }

        public String peerId()          { return peerId; }
        public synchronized InetAddress address() { return address; }
        public synchronized int tcpPort()         { return tcpPort; }
        public synchronized long lastSeen()       { return lastSeen; }
        public synchronized boolean has(String fileId) { return files.containsKey(fileId); }
        public synchronized List<FileEntry> files()    { return new ArrayList<>(files.values()); }

        public synchronized String endpoint() {
            return address.getHostAddress() + ":" + tcpPort;
        }
    }

    private final ConcurrentHashMap<String, RemotePeer> peers = new ConcurrentHashMap<>();
    private final long timeoutMs;
    private volatile Consumer<String> events = msg -> { };

    public PeerDirectory(long timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    // Recibe avisos legibles (peer nuevo, peer ca\ido, cambios de archivos)
    public void onEvent(Consumer<String> events) {
        this.events = events;
    }

    @Override
    public void onAnnouncement(Announcement a, InetAddress from) {
        if (a.type() == Announcement.Type.BYE) {
            RemotePeer gone = peers.remove(a.peerId());
            if (gone != null) events.accept("Peer " + shortId(a.peerId()) + " (" + gone.endpoint() + ") se desconectó");
            return;
        }
        boolean[] isNew = {false};
        RemotePeer p = peers.computeIfAbsent(a.peerId(), id -> {
            isNew[0] = true;
            return new RemotePeer(id);
        });
        boolean changed = p.apply(a, from, System.currentTimeMillis());
        if (isNew[0]) {
            events.accept("Peer nuevo " + shortId(a.peerId()) + " en " + p.endpoint());
        } else if (changed) {
            events.accept("Peer " + shortId(a.peerId()) + " ahora comparte " + p.files().size() + " archivo(s)");
        }
    }

    // Quita los peers de los que no se sabe nada desde hace mas de timeoutMs
    public List<RemotePeer> purgeExpired() {
        long limit = System.currentTimeMillis() - timeoutMs;
        List<RemotePeer> removed = new ArrayList<>();
        peers.values().removeIf(p -> {
            if (p.lastSeen() < limit) {
                removed.add(p);
                return true;
            }
            return false;
        });
        for (RemotePeer p : removed)
            events.accept("Peer " + shortId(p.peerId()) + " (" + p.endpoint() + ") sin anuncios: se da por caído");
        return removed;
    }

    public List<RemotePeer> peers() {
        List<RemotePeer> list = new ArrayList<>(peers.values());
        list.sort(Comparator.comparing(RemotePeer::endpoint));
        return list;
    }

    // Peers que anuncian tener el archivo completo
    public List<RemotePeer> peersWith(String fileId) {
        List<RemotePeer> list = new ArrayList<>();
        for (RemotePeer p : peers.values()) if (p.has(fileId)) list.add(p);
        return list;
    }

    // Todos los archivos conocidos en la red, sin repetir, ordenados por nombre
    public List<FileEntry> knownFiles() {
        Map<String, FileEntry> all = new LinkedHashMap<>();
        for (RemotePeer p : peers.values())
            for (FileEntry f : p.files()) all.putIfAbsent(f.fileId(), f);
        List<FileEntry> list = new ArrayList<>(all.values());
        list.sort(Comparator.comparing(FileEntry::name, String.CASE_INSENSITIVE_ORDER));
        return list;
    }

    public static String shortId(String id) {
        return id.length() <= 8 ? id : id.substring(0, 8);
    }
}
