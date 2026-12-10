package gui;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

public final class ConsoleTee extends OutputStream {

    private final PrintStream original;
    private final ByteArrayOutputStream line = new ByteArrayOutputStream();
    private volatile Consumer<String> sink = text -> { };

    private ConsoleTee(PrintStream original) {
        this.original = original;
    }

    public static ConsoleTee install() {
        ConsoleTee tee = new ConsoleTee(System.out);
        System.setOut(new PrintStream(tee, true, StandardCharsets.UTF_8));
        return tee;
    }

    public void onLine(Consumer<String> sink) {
        this.sink = sink;
    }

    @Override
    public synchronized void write(int b) {
        if (b == '\n') {
            String text = line.toString(StandardCharsets.UTF_8);
            line.reset();
            original.println(text);
            if (!text.isBlank()) sink.accept(text);
        } else if (b != '\r') {
            line.write(b);
        }
    }

    @Override
    public synchronized void write(byte[] bytes, int offset, int length) {
        for (int i = offset; i < offset + length; i++) write(bytes[i]);
    }

    @Override
    public void flush() {
        original.flush();
    }
}
