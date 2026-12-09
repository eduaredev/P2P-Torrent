package peer;

import common.Manifest;
import common.Protocol;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.BitSet;

/*
conexiones TCP con otros peer
*/
final class PeerConnection implements AutoCloseable {

    static final int CONNECT_TIMEOUT_MS = 5_000;
    static final int READ_TIMEOUT_MS = 15_000;

    private final String endpoint;
    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;

    PeerConnection(String host, int port) throws IOException {
        this.endpoint = host + ":" + port;
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            s.setSoTimeout(READ_TIMEOUT_MS);
            in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
            out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
        } catch (IOException e) {
            s.close();
            throw e;
        }
        this.socket = s;
    }

    String endpoint() {
        return endpoint;
    }

    // retorna el contenido de los paquetes
    Manifest getManifest(String fileId) throws IOException {
        Protocol.sendGetManifest(out, fileId);
        expect(Protocol.MANIFEST);
        Manifest m = Manifest.fromText(Protocol.readText(in));
        if (!m.fileId().equals(fileId))
            throw new IOException("Se pidio el archivo " + fileId + " y llego el manifiesto de " + m.fileId());
        return m;
    }

    BitSet getHave(String fileId, int blockCount) throws IOException {
        Protocol.sendGetHave(out, fileId);
        expect(Protocol.HAVE);
        Protocol.Have have = Protocol.readHave(in);
        if (!have.fileId().equals(fileId) || have.blockCount() != blockCount)
            throw new IOException("HAVE no corresponde al archivo pedido");
        return have.blocks();
    }

    byte[] getBlock(String fileId, int index) throws IOException {
        Protocol.sendGetBlock(out, fileId, index);
        expect(Protocol.BLOCK);
        Protocol.Block block = Protocol.readBlock(in);
        if (block.index() != index)
            throw new IOException("Se pidio el bloque " + index + " y llego el " + block.index());
        return block.data();
    }

    private void expect(byte wanted) throws IOException {
        byte type = in.readByte();
        if (type == Protocol.ERROR) throw new IOException("El peer respondio: " + Protocol.readText(in));
        if (type != wanted) throw new IOException("Respuesta inesperada: " + type);
    }

    @Override
    public void close() {
        try {
            Protocol.sendBye(out);
        } catch (IOException ignored) {
        }
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
