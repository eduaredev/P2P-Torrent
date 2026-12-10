package gui;

import peer.PeerNode;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;

public class PeerApp {

    private final JFrame frame = new JFrame("P2P Torrent");
    private final CardLayout screens = new CardLayout();
    private final JPanel root = new JPanel(screens);
    private final List<String> earlyLog = new ArrayList<>();
    private PeerWindow window;
    private PeerNode node;

    private PeerApp(ConsoleTee tee) {
        tee.onLine(this::onConsoleLine);
        root.add(new SetupPanel(this::onStarted), "setup");
        frame.setContentPane(root);
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdown();
            }
        });
        frame.setSize(1180, 760);
        frame.setMinimumSize(new Dimension(980, 660));
        frame.setLocationRelativeTo(null);
    }

    private synchronized void onConsoleLine(String line) {
        if (window == null) earlyLog.add(line);
        else window.appendLog(line);
    }

    private void onStarted(PeerNode started) {
        node = started;
        PeerWindow created = new PeerWindow(started, frame);
        synchronized (this) {
            for (String line : earlyLog) created.appendLog(line);
            earlyLog.clear();
            window = created;
        }
        root.add(created, "main");
        screens.show(root, "main");
        frame.setTitle("P2P Torrent  ·  puerto " + started.tcpPort());
    }

    private void shutdown() {
        frame.setTitle("P2P Torrent  ·  cerrando...");
        Thread closer = new Thread(() -> {
            if (node != null) node.stop();
            System.exit(0);
        });
        closer.start();
    }

    public static void main(String[] args) {
        System.setProperty("java.net.preferIPv4Stack", "true");
        ConsoleTee tee = ConsoleTee.install();
        Theme.install();
        SwingUtilities.invokeLater(() -> new PeerApp(tee).frame.setVisible(true));
    }
}
