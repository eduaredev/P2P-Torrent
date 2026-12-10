package gui;

import common.FileChunker;
import peer.PeerNode;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.net.BindException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

public class SetupPanel extends JPanel {

    private static final Path SETTINGS = Path.of("config", "peer.properties");

    private final JTextField folderField = new JTextField();
    private final JSpinner portSpinner;
    private final Widgets.HintField trackerField = new Widgets.HintField("Ej. 192.168.1.10   o   192.168.1.10:5000", 20);
    private final JLabel error = new JLabel(" ");
    private final RoundedButton startButton = new RoundedButton("Iniciar mi peer", RoundedButton.Kind.PRIMARY);
    private final Consumer<PeerNode> onStarted;
    private boolean folderChosenByUser;

    public SetupPanel(Consumer<PeerNode> onStarted) {
        super(new GridBagLayout());
        this.onStarted = onStarted;
        setBackground(Theme.BG);

        Properties saved = loadSettings();
        int savedPort = parsePort(saved.getProperty("puerto"));
        boolean useSaved = savedPort > 0 && isFree(savedPort) && saved.getProperty("carpeta") != null;
        int port = useSaved ? savedPort : firstFreePort(6001);
        portSpinner = new JSpinner(new SpinnerNumberModel(port, 1024, 65535, 1));
        portSpinner.setEditor(new JSpinner.NumberEditor(portSpinner, "#"));
        portSpinner.setBorder(Theme.fieldBorder());
        portSpinner.setFont(Theme.font(Font.PLAIN, 13));
        ((JSpinner.DefaultEditor) portSpinner.getEditor()).getTextField().setHorizontalAlignment(JTextField.LEFT);
        portSpinner.addChangeListener(e -> {
            if (!folderChosenByUser) folderField.setText(defaultFolder((Integer) portSpinner.getValue()).toString());
        });

        folderField.setEditable(false);
        folderField.setBackground(Color.WHITE);
        Theme.styleField(folderField);
        folderField.setText(useSaved ? saved.getProperty("carpeta") : defaultFolder(port).toString());
        folderChosenByUser = useSaved;
        trackerField.setText(saved.getProperty("tracker", ""));

        error.setForeground(Theme.DANGER);
        error.setFont(Theme.font(Font.BOLD, 12));

        add(buildCard());
        startButton.addActionListener(e -> start());
    }

    private JComponent buildCard() {
        JPanel card = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                g2.setColor(Color.WHITE);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 22, 22);
                g2.setColor(Theme.BORDER);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 22, 22);
                g2.dispose();
            }
        };
        card.setOpaque(false);
        card.setPreferredSize(new Dimension(560, 548));

        JPanel banner = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                g2.setPaint(new GradientPaint(0, 0, Theme.ACCENT, getWidth(), 0, Theme.VIOLET));
                g2.fillRoundRect(0, 0, getWidth(), getHeight() + 22, 22, 22);
                g2.dispose();
            }
        };
        banner.setOpaque(false);
        banner.setBorder(BorderFactory.createEmptyBorder(22, 28, 20, 28));
        JPanel brand = new JPanel();
        brand.setOpaque(false);
        brand.setLayout(new BoxLayout(brand, BoxLayout.Y_AXIS));
        JLabel title = new JLabel("Bienvenido a P2P Torrent");
        title.setFont(Theme.font(Font.BOLD, 22));
        title.setForeground(Color.WHITE);
        JLabel subtitle = new JLabel("Comparte archivos con las computadoras de tu red, sin un servidor central.");
        subtitle.setFont(Theme.font(Font.PLAIN, 12));
        subtitle.setForeground(new Color(255, 255, 255, 210));
        brand.add(title);
        brand.add(Box.createVerticalStrut(4));
        brand.add(subtitle);
        banner.add(brand, BorderLayout.CENTER);

        JPanel form = new JPanel();
        form.setOpaque(false);
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setBorder(BorderFactory.createEmptyBorder(20, 28, 24, 28));

        RoundedButton change = new RoundedButton("Cambiar...", RoundedButton.Kind.SECONDARY);
        change.addActionListener(e -> chooseFolder());
        JPanel folderRow = new JPanel(new BorderLayout(8, 0));
        folderRow.setOpaque(false);
        folderRow.add(folderField, BorderLayout.CENTER);
        folderRow.add(change, BorderLayout.EAST);

        section(form, "1.  Tu carpeta compartida", folderRow,
                "Todo lo que pongas en esta carpeta lo podrán descargar los demás. "
                        + "Lo que tú descargues también se guardará aquí.");
        section(form, "2.  Puerto", fixedWidth(portSpinner, 130),
                "Por aquí te piden los bloques otros peers. Déjalo así, salvo que te diga que está ocupado.");
        section(form, "3.  Tracker  (opcional)", trackerField,
                "Si tu equipo tiene un tracker encendido, escribe su IP. Si no, déjalo vacío: "
                        + "los peers se encuentran solos en la misma red.");

        form.add(Box.createVerticalStrut(6));
        form.add(left(error));
        form.add(Box.createVerticalStrut(10));
        startButton.setFont(Theme.font(Font.BOLD, 14));
        form.add(left(fixedHeight(startButton, 44)));

        card.add(banner, BorderLayout.NORTH);
        card.add(form, BorderLayout.CENTER);
        return card;
    }

    private static void section(JPanel form, String label, JComponent field, String help) {
        form.add(left(Widgets.fieldLabel(label)));
        form.add(Box.createVerticalStrut(6));
        form.add(left(fixedHeight(field, 36)));
        form.add(Box.createVerticalStrut(5));
        form.add(left(Widgets.help(help)));
        form.add(Box.createVerticalStrut(16));
    }

    private static JComponent left(JComponent c) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        return c;
    }

    private static JComponent fixedHeight(JComponent c, int h) {
        c.setMaximumSize(new Dimension(Integer.MAX_VALUE, h));
        c.setPreferredSize(new Dimension(c.getPreferredSize().width, h));
        return c;
    }

    private static JComponent fixedWidth(JComponent c, int w) {
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setOpaque(false);
        c.setPreferredSize(new Dimension(w, 36));
        wrap.add(c, BorderLayout.WEST);
        return wrap;
    }

    private void chooseFolder() {
        JFileChooser chooser = new JFileChooser(Path.of(folderField.getText()).toFile());
        chooser.setDialogTitle("Elige la carpeta que quieres compartir");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            folderField.setText(chooser.getSelectedFile().getAbsolutePath());
            folderChosenByUser = true;
        }
    }

    private void start() {
        error.setText(" ");
        Path folder = Path.of(folderField.getText());
        int port = (Integer) portSpinner.getValue();
        String tracker = trackerField.getText().trim();
        startButton.setEnabled(false);
        startButton.setText("Iniciando...");

        new SwingWorker<PeerNode, Void>() {
            @Override
            protected PeerNode doInBackground() throws Exception {
                PeerNode node = new PeerNode(folder, port, FileChunker.DEFAULT_BLOCK_SIZE, tracker);
                node.start();
                return node;
            }

            @Override
            protected void done() {
                try {
                    PeerNode node = get();
                    saveSettings(folder, port, tracker);
                    onStarted.accept(node);
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    if (cause instanceof BindException) {
                        error.setText("El puerto " + port + " ya está en uso. Cámbialo por otro e intenta de nuevo.");
                    } else if (cause instanceof NumberFormatException) {
                        error.setText("La dirección del tracker no es válida. Usa el formato 192.168.1.10:5000");
                    } else {
                        error.setText("No se pudo iniciar: " + cause.getMessage());
                    }
                    startButton.setEnabled(true);
                    startButton.setText("Iniciar mi peer");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private static Properties loadSettings() {
        Properties p = new Properties();
        if (Files.isRegularFile(SETTINGS)) {
            try (Reader r = Files.newBufferedReader(SETTINGS, StandardCharsets.UTF_8)) {
                p.load(r);
            } catch (IOException | IllegalArgumentException e) {
                System.out.println("[APP] No se pudo leer " + SETTINGS + ": " + e.getMessage());
            }
        }
        return p;
    }

    private static void saveSettings(Path folder, int port, String tracker) {
        Properties p = new Properties();
        p.setProperty("carpeta", folder.toAbsolutePath().toString());
        p.setProperty("puerto", String.valueOf(port));
        p.setProperty("tracker", tracker);
        try {
            Files.createDirectories(SETTINGS.getParent());
            try (Writer w = Files.newBufferedWriter(SETTINGS, StandardCharsets.UTF_8)) {
                p.store(w, null);
            }
        } catch (IOException e) {
            System.out.println("[APP] No se pudo guardar " + SETTINGS + ": " + e.getMessage());
        }
    }

    private static int parsePort(String value) {
        try {
            int p = Integer.parseInt(value == null ? "" : value.trim());
            return p >= 1024 && p <= 65535 ? p : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean isFree(int port) {
        try (ServerSocket s = new ServerSocket(port)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static Path defaultFolder(int port) {
        return Path.of("compartidos", "peer-" + port).toAbsolutePath();
    }

    private static int firstFreePort(int from) {
        for (int p = from; p < from + 100; p++) {
            if (isFree(p)) return p;
        }
        return from;
    }
}
