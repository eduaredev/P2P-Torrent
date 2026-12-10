package common;

import java.nio.charset.StandardCharsets;

/*
Mensajes del heartbeat UDP entre peer y tracker
un datagrama = una linea de texto:

  peer -> tracker   HB  <peerId> <puertoTCP>   "sigo vivo" (cada INTERVAL_MS)
  peer -> tracker   BYE <peerId>               "me voy" (al cerrar bien)
  tracker -> peer   ACK <peerId>               confirmacion, para que el peer sepa si el tracker lo oye

*/
public final class Heartbeat {

    public static final int DEFAULT_PORT = 5000;
    public static final long INTERVAL_MS = 10_000;
    // Sin latido en este tiempo (3 latidos perdidos) el tracker da al peer por perdido
    public static final long TIMEOUT_MS = 30_000;
    public static final int MAX_DATAGRAM = 512;

    public enum Type { HB, BYE, ACK }

    public record Message(Type type, String peerId, int tcpPort) {

        public byte[] encode() {
            String text = type == Type.HB ? type + " " + peerId + " " + tcpPort : type + " " + peerId;
            return text.getBytes(StandardCharsets.UTF_8);
        }

        // Lanza IllegalArgumentException si el datagrama no es valido
        public static Message decode(byte[] data, int offset, int length) {
            String[] parts = new String(data, offset, length, StandardCharsets.UTF_8).trim().split(" ");
            Type type;
            try {
                type = Type.valueOf(parts[0]);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Tipo desconocido: " + parts[0]);
            }
            if (parts.length < 2 || parts[1].isBlank())
                throw new IllegalArgumentException("Falta el peerId");
            int port = 0;
            if (type == Type.HB) {
                if (parts.length < 3) throw new IllegalArgumentException("HB sin puerto");
                try {
                    port = Integer.parseInt(parts[2]);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Puerto invalido: " + parts[2]);
                }
                if (port < 1 || port > 65535) throw new IllegalArgumentException("Puerto invalido: " + port);
            }
            return new Message(type, parts[1], port);
        }
    }

    public static Message hb(String peerId, int tcpPort) { return new Message(Type.HB, peerId, tcpPort); }
    public static Message bye(String peerId)             { return new Message(Type.BYE, peerId, 0); }
    public static Message ack(String peerId)             { return new Message(Type.ACK, peerId, 0); }

    private Heartbeat() { }
}
