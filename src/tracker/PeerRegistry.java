package tracker;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/*
Estado de los peers conocidos por el tracker
    quien esta activo
    cuando latio por ultima vez

de momento todo es en la propia memoria del tracker, 
no hay base de datos. si se cierra el tracker, 
ya no habra registro previo (hay que evitar que muera entonces)
*/
public final class PeerRegistry {

    public static final class PeerStatus {
        private final String peerId;
        private String ip;
        private int tcpPort;
        private long lastSeen;
        private boolean online;
        private long statusSince;

        private PeerStatus(String peerId) {
            this.peerId = peerId;
        }

        public String peerId()               { return peerId; }
        public synchronized String ip()      { return ip; }
        public synchronized int tcpPort()    { return tcpPort; }
        public synchronized long lastSeen()  { return lastSeen; }
        public synchronized boolean online() { return online; }
        public synchronized long statusSince() { return statusSince; }
        public synchronized String endpoint() { return ip + ":" + tcpPort; }
    }

    // Lo que paso al recibir un latido, para que el tracker lo registre.
    public enum Change { NONE, NEW, BACK_ONLINE, MOVED }

    private final ConcurrentHashMap<String, PeerStatus> peers = new ConcurrentHashMap<>();

    // Registra un latido y obtiene la informacion del peer desde el propio datagrama
    public Change heartbeat(String peerId, String ip, int tcpPort, long now) {
        boolean[] created = {false};
        PeerStatus p = peers.computeIfAbsent(peerId, id -> {
            created[0] = true;
            return new PeerStatus(id);
        });
        synchronized (p) {
            Change change;
            if (created[0]) change = Change.NEW;
            else if (!p.online) change = Change.BACK_ONLINE;
            else if (!ip.equals(p.ip) || tcpPort != p.tcpPort) change = Change.MOVED;
            else change = Change.NONE;

            p.ip = ip;
            p.tcpPort = tcpPort;
            p.lastSeen = now;
            if (!p.online) p.statusSince = now;
            p.online = true;
            return change;
        }
    }

    // El peer aviso que se va, devuelve true si estaba activo
    public boolean goodbye(String peerId, long now) {
        PeerStatus p = peers.get(peerId);
        if (p == null) return false;
        return markOffline(p, now);
    }

    // Marca caidos a los que llevan mas de timeoutMs sin latir
    // Devuelve los que cambiaron
    public List<PeerStatus> expire(long timeoutMs, long now) {
        List<PeerStatus> dropped = new ArrayList<>();
        for (PeerStatus p : peers.values()) {
            boolean stale;
            synchronized (p) {
                stale = p.online && now - p.lastSeen > timeoutMs;
            }
            if (stale && markOffline(p, now)) dropped.add(p);
        }
        return dropped;
    }

    private static boolean markOffline(PeerStatus p, long now) {
        synchronized (p) {
            if (!p.online) return false;
            p.online = false;
            p.statusSince = now;
            return true;
        }
    }

    // Activos primero, luego por direccion
    public List<PeerStatus> all() {
        List<PeerStatus> list = new ArrayList<>(peers.values());
        list.sort(Comparator.comparing(PeerStatus::online).reversed().thenComparing(PeerStatus::endpoint));
        return list;
    }

    public long onlineCount() {
        return peers.values().stream().filter(PeerStatus::online).count();
    }
}
