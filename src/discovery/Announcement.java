package discovery;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
    Mensaje que viaja por multicast
    Es texto UTF-8, una clave por línea:
        <pre>
        P2PT/1
        type=ANNOUNCE
        peerId=3f1c...
        tcpPort=6001
        round=7
        f=&lt;fileId&gt;;&lt;tamaño&gt;;&lt;bloques&gt;;&lt;nombre&gt;
        f=...
        </pre>
*/
public record Announcement(Type type, String peerId, int tcpPort, long round, List<FileEntry> files) {

    public static final String MAGIC = "P2PT/1";
    // tamanio maximo por datagrama 
    public static final int MAX_DATAGRAM = 1024;

    public enum Type {
        // "Estos son los archivos que tengo"
        ANNOUNCE,
        // "Acabo de llegar"
        HELLO,
        // "Me voy"
        BYE
    }

    public record FileEntry(String fileId, long size, int blockCount, String name) {
        public FileEntry {
            if (fileId == null || !fileId.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("fileId invalido: " + fileId);
            if (size < 0 || blockCount < 0)
                throw new IllegalArgumentException("Tamanioo o namero de bloques negativo");
            if (name == null || name.isBlank() || name.contains("\n") || name.contains("\r"))
                throw new IllegalArgumentException("Nombre de archivo invalido");
        }

        String toLine() {
            return "f=" + fileId + ";" + size + ";" + blockCount + ";" + name;
        }

        static FileEntry fromValue(String value) {
            String[] parts = value.split(";", 4);
            if (parts.length != 4)
                throw new IllegalArgumentException("Entrada de archivo invalida: " + value);
            return new FileEntry(parts[0], Long.parseLong(parts[1]), Integer.parseInt(parts[2]), parts[3]);
        }
    }

    public Announcement {
        if (type == null) throw new IllegalArgumentException("Falta el tipo");
        if (peerId == null || peerId.isBlank() || peerId.contains("\n"))
            throw new IllegalArgumentException("peerId invalido");
        if (type != Type.BYE && (tcpPort < 1 || tcpPort > 65535))
            throw new IllegalArgumentException("Puerto TCP invalido: " + tcpPort);
        files = files == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(files));
    }

    public static Announcement hello(String peerId, int tcpPort) {
        return new Announcement(Type.HELLO, peerId, tcpPort, 0, List.of());
    }

    public static Announcement bye(String peerId) {
        return new Announcement(Type.BYE, peerId, 0, 0, List.of());
    }

    // Convierte el anuncio en uno o mas datagramas de como mucho 1024 bytes
    public List<byte[]> encode(int maxBytes) {
        String header = MAGIC + "\n"
                + "type=" + type + "\n"
                + "peerId=" + peerId + "\n"
                + "tcpPort=" + tcpPort + "\n"
                + "round=" + round + "\n";
        int headerBytes = utf8Length(header);

        List<byte[]> datagrams = new ArrayList<>();
        StringBuilder body = new StringBuilder();
        int bodyBytes = 0;
        for (FileEntry f : files) {
            String line = f.toLine() + "\n";
            int lineBytes = utf8Length(line);
            if (bodyBytes > 0 && headerBytes + bodyBytes + lineBytes > maxBytes) {
                datagrams.add((header + body).getBytes(StandardCharsets.UTF_8));
                body.setLength(0);
                bodyBytes = 0;
            }
            body.append(line);
            bodyBytes += lineBytes;
        }
        datagrams.add((header + body).getBytes(StandardCharsets.UTF_8));
        return datagrams;
    }

    // Interpreta un datagrama
    // arroja IllegalArgumentException si no es un mensaje valido
    public static Announcement decode(byte[] data, int offset, int length) {
        String text = new String(data, offset, length, StandardCharsets.UTF_8);
        String[] lines = text.split("\n");
        if (lines.length == 0 || !lines[0].equals(MAGIC))
            throw new IllegalArgumentException("No es un mensaje " + MAGIC);

        Type type = null;
        String peerId = null;
        int tcpPort = 0;
        long round = 0;
        List<FileEntry> files = new ArrayList<>();
        try {
            for (int i = 1; i < lines.length; i++) {
                String line = lines[i];
                if (line.isEmpty()) continue;
                int eq = line.indexOf('=');
                if (eq < 0) throw new IllegalArgumentException("Linea invalida: " + line);
                String key = line.substring(0, eq);
                String value = line.substring(eq + 1);
                switch (key) {
                    case "type" -> type = Type.valueOf(value);
                    case "peerId" -> peerId = value;
                    case "tcpPort" -> tcpPort = Integer.parseInt(value);
                    case "round" -> round = Long.parseLong(value);
                    case "f" -> files.add(FileEntry.fromValue(value));
                    default -> {/* @Eduardo, si quieres meter mas etiquetas, aqui se pueden meter */ }
                }
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Namero invalido: " + e.getMessage(), e);
        }
        return new Announcement(type, peerId, tcpPort, round, files);
    }

    private static int utf8Length(String s) {
        return s.getBytes(StandardCharsets.UTF_8).length;
    }
}
