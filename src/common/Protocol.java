package common;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.BitSet;

public final class Protocol {

    public static final byte GET_MANIFEST = 1;
    public static final byte GET_BLOCK = 2;
    public static final byte BYE = 3;
    public static final byte GET_HAVE = 4;

    public static final byte MANIFEST = 10;
    public static final byte BLOCK = 11;
    public static final byte ERROR = 12;
    public static final byte HAVE = 13;

    public static final int MAX_TEXT = 1024 * 1024;
    public static final int MAX_BLOCK = 4 * 1024 * 1024;

    private Protocol() { }

    public static void sendGetManifest(DataOutputStream out, String fileId) throws IOException {
        out.writeByte(GET_MANIFEST);
        out.writeUTF(fileId);
        out.flush();
    }

    public static void sendGetBlock(DataOutputStream out, String fileId, int index) throws IOException {
        out.writeByte(GET_BLOCK);
        out.writeUTF(fileId);
        out.writeInt(index);
        out.flush();
    }

    // que bloques de este archivo tienes?
    public static void sendGetHave(DataOutputStream out, String fileId) throws IOException {
        out.writeByte(GET_HAVE);
        out.writeUTF(fileId);
        out.flush();
    }

    // bit i encendido = tengo el bloque i
    public static void sendHave(DataOutputStream out, String fileId, int blockCount, BitSet have)
            throws IOException {
        byte[] bits = have.toByteArray();
        out.writeByte(HAVE);
        out.writeUTF(fileId);
        out.writeInt(blockCount);
        out.writeInt(bits.length);
        out.write(bits);
        out.flush();
    }

    // lee el cuerpo del HAVE
    public static Have readHave(DataInputStream in) throws IOException {
        String fileId = in.readUTF();
        int blockCount = in.readInt();
        int length = in.readInt();
        if (blockCount < 0 || length < 0 || length > (blockCount + 7) / 8) {
            throw new IOException("Mapa de bloques inválido");
        }
        byte[] bits = new byte[length];
        in.readFully(bits);
        return new Have(fileId, blockCount, BitSet.valueOf(bits));
    }

    public record Have(String fileId, int blockCount, BitSet blocks) { }

    public static void sendBye(DataOutputStream out) throws IOException {
        out.writeByte(BYE);
        out.flush();
    }

    public static void sendText(DataOutputStream out, byte type, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.writeByte(type);
        out.writeInt(bytes.length);
        out.write(bytes);
        out.flush();
    }

    public static String readText(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > MAX_TEXT) {
            throw new IOException("Longitud de texto inválida: " + length);
        }
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public static void sendBlock(DataOutputStream out, int index, byte[] data) throws IOException {
        out.writeByte(BLOCK);
        out.writeInt(index);
        out.writeInt(data.length);
        out.write(data);
        out.flush();
    }

    public static Block readBlock(DataInputStream in) throws IOException {
        int index = in.readInt();
        int length = in.readInt();
        if (length < 0 || length > MAX_BLOCK) {
            throw new IOException("Longitud de bloque inválida: " + length);
        }
        byte[] data = new byte[length];
        in.readFully(data);
        return new Block(index, data);
    }

    public record Block(int index, byte[] data) { }
}
