package gui;

import discovery.Announcement.FileEntry;
import discovery.PeerDirectory;
import discovery.PeerDirectory.RemotePeer;
import peer.PeerNode;
import peer.SharedLibrary;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextPane;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableColumnModel;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FileDialog;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Frame;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;

public class PeerWindow extends JPanel {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int MAX_LOG_CHARS = 300_000;

    private final PeerNode node;
    private final JFrame frame;

    private final Widgets.Chip onlineChip = new Widgets.Chip();
    private final Widgets.Chip trackerChip = new Widgets.Chip();
    private final Widgets.Chip peersChip = new Widgets.Chip();

    private final CardLayout pages = new CardLayout();
    private final JPanel pageHolder = new JPanel(pages);
    private final List<NavButton> navButtons = new ArrayList<>();

    private final NetworkModel networkModel = new NetworkModel();
    private final JTable networkTable = new EmptyTable(networkModel,
            "Buscando archivos en tu red...",
            "Abre otro peer en esta u otra computadora de la misma red. Aparecerán aquí solos.");
    private final RoundedButton downloadButton = new RoundedButton("Descargar", RoundedButton.Kind.PRIMARY);
    private final JPanel downloadsList = new JPanel();
    private final JLabel downloadsEmpty = Widgets.help("Aún no has descargado nada. Elige un archivo de la lista y pulsa <b>Descargar</b>.");
    private final Set<String> downloading = new HashSet<>();

    private final MineModel mineModel = new MineModel();
    private final JTable mineTable = new EmptyTable(mineModel,
            "Tu carpeta está vacía",
            "Pulsa \"Agregar archivo\" o copia archivos a tu carpeta compartida.");

    private final PeersModel peersModel = new PeersModel();
    private final JTable peersTable = new EmptyTable(peersModel,
            "Todavía no hay otros peers",
            "Los peers de tu red se descubren solos por multicast en unos segundos.");
    private final JLabel trackerDetail = Widgets.help("");

    private final JTextPane logPane = new JTextPane();
    private final JLabel footer = Theme.muted("Listo", Theme.MUTED);

    public PeerWindow(PeerNode node, JFrame frame) {
        super(new BorderLayout());
        this.node = node;
        this.frame = frame;
        setBackground(Theme.BG);

        add(buildHeader(), BorderLayout.NORTH);
        JPanel center = new JPanel(new BorderLayout());
        center.setBackground(Theme.BG);
        center.add(buildNav(), BorderLayout.NORTH);
        pageHolder.setBackground(Theme.BG);
        pageHolder.add(buildExplorePage(), "explorar");
        pageHolder.add(buildMinePage(), "mios");
        pageHolder.add(buildPeersPage(), "peers");
        pageHolder.add(buildLogPage(), "actividad");
        center.add(pageHolder, BorderLayout.CENTER);
        add(center, BorderLayout.CENTER);
        add(buildFooter(), BorderLayout.SOUTH);

        downloadButton.addActionListener(e -> downloadSelected());
        networkTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && networkTable.getSelectedRow() >= 0) downloadSelected();
            }
        });

        new Timer(1000, e -> refresh()).start();
        refresh();
    }

    public void appendLog(String line) {
        String time = LocalTime.now().format(TIME);
        SwingUtilities.invokeLater(() -> {
            StyledDocument doc = logPane.getStyledDocument();
            try {
                if (doc.getLength() > MAX_LOG_CHARS) doc.remove(0, doc.getLength() / 2);
                doc.insertString(doc.getLength(), time + "  ", style(new Color(0x64748B)));
                doc.insertString(doc.getLength(), line + "\n", style(logColor(line)));
            } catch (BadLocationException ignored) {
            }
        });
    }

    private JComponent buildHeader() {
        JPanel header = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setPaint(new GradientPaint(0, 0, Theme.ACCENT, getWidth(), 0, Theme.VIOLET));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.dispose();
            }
        };
        header.setBorder(BorderFactory.createEmptyBorder(16, 24, 16, 24));

        JPanel brand = new JPanel();
        brand.setOpaque(false);
        brand.setLayout(new BoxLayout(brand, BoxLayout.Y_AXIS));
        JLabel title = new JLabel("P2P Torrent");
        title.setFont(Theme.font(Font.BOLD, 22));
        title.setForeground(Color.WHITE);
        JLabel subtitle = new JLabel("Compartiendo: " + node.library().folder());
        subtitle.setFont(Theme.font(Font.PLAIN, 12));
        subtitle.setForeground(new Color(255, 255, 255, 210));
        brand.add(title);
        brand.add(subtitle);

        JPanel chips = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        chips.setOpaque(false);
        chips.add(onlineChip);
        chips.add(trackerChip);
        chips.add(peersChip);
        JPanel chipsWrap = new JPanel(new GridBagLayout());
        chipsWrap.setOpaque(false);
        chipsWrap.add(chips);

        header.add(brand, BorderLayout.WEST);
        header.add(chipsWrap, BorderLayout.EAST);
        return header;
    }

    private JComponent buildNav() {
        JPanel nav = new JPanel(new BorderLayout());
        nav.setBackground(Theme.BG);
        nav.setBorder(BorderFactory.createEmptyBorder(14, 22, 0, 22));

        JPanel tabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        tabs.setOpaque(false);
        ButtonGroup group = new ButtonGroup();
        String[][] items = {
                {"explorar", "Explorar la red"},
                {"mios", "Mis archivos"},
                {"peers", "Peers conectados"},
                {"actividad", "Actividad"}};
        for (String[] item : items) {
            NavButton b = new NavButton(item[1], item[0]);
            group.add(b);
            tabs.add(b);
            navButtons.add(b);
            b.addActionListener(e -> pages.show(pageHolder, b.page));
        }
        navButtons.get(0).setSelected(true);

        RoundedButton help = new RoundedButton("¿Cómo funciona?", RoundedButton.Kind.SECONDARY);
        help.addActionListener(e -> showHelp());

        nav.add(tabs, BorderLayout.WEST);
        nav.add(help, BorderLayout.EAST);
        return nav;
    }

    private JComponent page(JComponent... cards) {
        JPanel page = new JPanel(new GridBagLayout());
        page.setBackground(Theme.BG);
        page.setBorder(BorderFactory.createEmptyBorder(6, 14, 6, 14));
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.BOTH;
        c.insets = new Insets(8, 8, 8, 8);
        c.weighty = 1;
        double[] weights = cards.length == 2 ? new double[]{0.64, 0.36} : new double[]{1};
        for (int i = 0; i < cards.length; i++) {
            c.gridx = i;
            c.weightx = weights[i];
            page.add(cards[i], c);
        }
        return page;
    }

    private JComponent buildExplorePage() {
        Card files = new Card("Archivos disponibles en la red",
                "Elige uno y pulsa Descargar. Se baja por partes desde todos los peers que lo tienen.");
        styleTable(networkTable);
        TableColumnModel cols = networkTable.getColumnModel();
        cols.getColumn(0).setCellRenderer(new Widgets.FileBadge(24));
        cols.getColumn(0).setMinWidth(70);
        cols.getColumn(0).setMaxWidth(70);
        cols.getColumn(1).setCellRenderer(new Widgets.TextCell(true));
        cols.getColumn(1).setPreferredWidth(300);
        cols.getColumn(2).setCellRenderer(new Widgets.TextCell(false));
        cols.getColumn(2).setPreferredWidth(90);
        cols.getColumn(3).setCellRenderer(new Widgets.Tag());
        cols.getColumn(3).setPreferredWidth(110);
        cols.getColumn(4).setCellRenderer(new Widgets.Tag());
        cols.getColumn(4).setPreferredWidth(130);
        files.setBody(Theme.scroll(networkTable, Color.WHITE));

        JPanel actions = new JPanel(new BorderLayout(12, 0));
        actions.setOpaque(false);
        actions.add(Widgets.help("Consejo: también puedes hacer doble clic sobre un archivo."), BorderLayout.CENTER);
        downloadButton.setPreferredSize(new Dimension(170, 42));
        actions.add(downloadButton, BorderLayout.EAST);
        files.setFooter(actions);

        Card downloads = new Card("Mis descargas", "El progreso de lo que estás bajando");
        downloadsList.setLayout(new BoxLayout(downloadsList, BoxLayout.Y_AXIS));
        downloadsList.setBackground(Color.WHITE);
        downloadsList.add(downloadsEmpty);
        JPanel holder = new JPanel(new BorderLayout());
        holder.setBackground(Color.WHITE);
        holder.add(downloadsList, BorderLayout.NORTH);
        downloads.setBody(Theme.scroll(holder, Color.WHITE));
        return page(files, downloads);
    }

    private JComponent buildMinePage() {
        Card mine = new Card("Mis archivos compartidos",
                "Todo lo que está en tu carpeta se comparte automáticamente con la red.");
        styleTable(mineTable);
        TableColumnModel cols = mineTable.getColumnModel();
        cols.getColumn(0).setCellRenderer(new Widgets.FileBadge(24));
        cols.getColumn(0).setMinWidth(70);
        cols.getColumn(0).setMaxWidth(70);
        cols.getColumn(1).setCellRenderer(new Widgets.TextCell(true));
        cols.getColumn(1).setPreferredWidth(340);
        cols.getColumn(2).setCellRenderer(new Widgets.TextCell(false));
        cols.getColumn(3).setCellRenderer(new Widgets.TextCell(false));
        cols.getColumn(4).setCellRenderer(new Widgets.Tag());
        mine.setBody(Theme.scroll(mineTable, Color.WHITE));

        RoundedButton add = new RoundedButton("Agregar archivo", RoundedButton.Kind.PRIMARY);
        RoundedButton open = new RoundedButton("Abrir carpeta", RoundedButton.Kind.SECONDARY);
        add.addActionListener(e -> addFile());
        open.addActionListener(e -> openFolder());
        JPanel buttons = new JPanel(new GridLayout(1, 2, 10, 0));
        buttons.setOpaque(false);
        buttons.add(open);
        buttons.add(add);
        JPanel footerRow = new JPanel(new BorderLayout(12, 0));
        footerRow.setOpaque(false);
        footerRow.add(Widgets.help("Carpeta: " + node.library().folder()), BorderLayout.CENTER);
        footerRow.add(buttons, BorderLayout.EAST);
        mine.setFooter(footerRow);
        return page(mine);
    }

    private JComponent buildPeersPage() {
        Card peers = new Card("Peers en tu red",
                "Computadoras que encontramos automáticamente por multicast y lo que comparten.");
        styleTable(peersTable);
        TableColumnModel cols = peersTable.getColumnModel();
        cols.getColumn(0).setCellRenderer(new Widgets.Tag());
        cols.getColumn(0).setPreferredWidth(120);
        cols.getColumn(1).setCellRenderer(new Widgets.TextCell(true));
        cols.getColumn(1).setPreferredWidth(200);
        cols.getColumn(2).setCellRenderer(new Widgets.TextCell(false));
        cols.getColumn(3).setCellRenderer(new Widgets.TextCell(false));
        peers.setBody(Theme.scroll(peersTable, Color.WHITE));
        peers.setFooter(trackerDetail);
        return page(peers);
    }

    private JComponent buildLogPage() {
        Card log = new Card("Actividad", "Detalle técnico de lo que pasa en la red, en tiempo real",
                Theme.LOG_BG, new Color(0x1E293B), Color.WHITE, new Color(0x94A3B8));
        logPane.setEditable(false);
        logPane.setBackground(Theme.LOG_BG);
        logPane.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        ((DefaultCaret) logPane.getCaret()).setUpdatePolicy(DefaultCaret.ALWAYS_UPDATE);
        log.setBody(Theme.scroll(logPane, Theme.LOG_BG));
        return page(log);
    }

    private JComponent buildFooter() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(Theme.BG);
        bar.setBorder(BorderFactory.createEmptyBorder(0, 24, 12, 24));
        bar.add(footer, BorderLayout.WEST);
        bar.add(Theme.muted("Mi ID: " + PeerDirectory.shortId(node.peerId()) + "   ·   Puerto " + node.tcpPort(),
                Theme.MUTED), BorderLayout.EAST);
        return bar;
    }

    private static void styleTable(JTable table) {
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(44);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setBackground(Color.WHITE);
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setDefaultRenderer(new Widgets.HeaderCell());
        table.getTableHeader().setBorder(BorderFactory.createEmptyBorder());
    }

    private void refresh() {
        PeerDirectory dir = node.directory();
        SharedLibrary lib = node.library();
        List<RemotePeer> peers = dir.peers();

        onlineChip.set(new Color(0x4ADE80), "En línea · puerto " + node.tcpPort());
        if (node.trackerTarget() == null) {
            trackerChip.set(new Color(0xCBD5E1), "Sin tracker");
        } else if (node.trackerReachable()) {
            trackerChip.set(new Color(0x4ADE80), "Tracker conectado");
        } else {
            trackerChip.set(new Color(0xFBBF24), "Tracker sin respuesta");
        }
        peersChip.set(peers.isEmpty() ? new Color(0xCBD5E1) : new Color(0x4ADE80),
                peers.size() == 1 ? "1 peer en la red" : peers.size() + " peers en la red");

        List<NetworkRow> network = new ArrayList<>();
        for (FileEntry f : dir.knownFiles()) {
            network.add(new NetworkRow(f, dir.peersWith(f.fileId()).size(), lib.has(f.fileId()),
                    downloading.contains(f.fileId())));
        }
        networkModel.update(network, networkTable);

        List<SharedLibrary.Entry> mine = new ArrayList<>(lib.entries());
        mine.sort(Comparator.comparing(e -> e.manifest().fileName(), String.CASE_INSENSITIVE_ORDER));
        List<MineRow> mineRows = new ArrayList<>();
        for (SharedLibrary.Entry e : mine) {
            mineRows.add(new MineRow(e.manifest().fileName(), e.manifest().fileSize(), e.manifest().blockCount(),
                    dir.peersWith(e.manifest().fileId()).size()));
        }
        mineModel.update(mineRows, mineTable);

        long now = System.currentTimeMillis();
        List<PeerRow> peerRows = new ArrayList<>();
        for (RemotePeer p : peers) {
            peerRows.add(new PeerRow(PeerDirectory.shortId(p.peerId()), p.endpoint(), p.files().size(),
                    Math.max(0, (now - p.lastSeen()) / 1000)));
        }
        peersModel.update(peerRows, peersTable);

        String target = node.trackerTarget();
        if (target == null) {
            trackerDetail.setText("<html>Tracker: <b>no configurado</b>. Los peers se encuentran solos por multicast.</html>");
        } else {
            long ack = node.trackerLastAck();
            String state = node.trackerReachable() ? "<b style='color:#16A34A'>recibe tus latidos</b>"
                    : "<b style='color:#D97706'>no responde</b> (¿está encendido? ¿firewall?)";
            String last = ack > 0 ? " · última confirmación hace " + (now - ack) / 1000 + " s" : "";
            trackerDetail.setText("<html>Tracker <b>" + target + "</b>: " + state + last + "</html>");
        }

        navButtons.get(0).setCount(network.size());
        navButtons.get(1).setCount(mineRows.size());
        navButtons.get(2).setCount(peerRows.size());
    }

    private void downloadSelected() {
        int row = networkTable.getSelectedRow();
        if (row < 0) {
            info("Elige un archivo", "Primero haz clic en un archivo de la lista y luego pulsa Descargar.");
            return;
        }
        NetworkRow item = networkModel.get(networkTable.convertRowIndexToModel(row));
        FileEntry file = item.file();
        if (item.mine()) {
            info("Ya lo tienes", "\"" + file.name() + "\" ya está en tu carpeta compartida.");
            return;
        }
        if (downloading.contains(file.fileId())) {
            info("Ya se está descargando", "Mira su progreso en \"Mis descargas\".");
            return;
        }

        downloading.add(file.fileId());
        DownloadRow ui = new DownloadRow(file.name(), item.sources());
        if (downloadsEmpty.getParent() != null) downloadsList.remove(downloadsEmpty);
        downloadsList.add(ui, 0);
        downloadsList.revalidate();
        downloadsList.repaint();
        footer.setText("Descargando " + file.name() + "...");
        refresh();

        new SwingWorker<Path, int[]>() {
            @Override
            protected Path doInBackground() throws Exception {
                return node.download(file.fileId(), (done, total) -> publish(new int[]{done, total}));
            }

            @Override
            protected void process(List<int[]> chunks) {
                int[] last = chunks.get(chunks.size() - 1);
                ui.progress(last[0], last[1]);
            }

            @Override
            protected void done() {
                downloading.remove(file.fileId());
                try {
                    Path result = get();
                    ui.success(result);
                    footer.setText("Listo: " + file.name() + " se descargó y verificó correctamente");
                } catch (ExecutionException e) {
                    ui.failed(e.getCause().getMessage());
                    footer.setText("No se pudo descargar " + file.name());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                refresh();
            }
        }.execute();
    }

    private void addFile() {
        FileDialog dialog = new FileDialog((Frame) frame, "Elige el archivo que quieres compartir", FileDialog.LOAD);
        dialog.setVisible(true);
        if (dialog.getFile() == null) return;
        Path source = new File(dialog.getDirectory(), dialog.getFile()).toPath();
        Path folder = node.library().folder();
        footer.setText("Agregando " + source.getFileName() + "...");

        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                Path target = folder.resolve(source.getFileName().toString());
                if (!source.toAbsolutePath().normalize().equals(target.toAbsolutePath().normalize())) {
                    Files.copy(source, target);
                }
                node.refreshNow();
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    footer.setText(source.getFileName() + " ya se está compartiendo con la red");
                } catch (ExecutionException e) {
                    if (e.getCause() instanceof FileAlreadyExistsException) {
                        error("Ya existe", "En tu carpeta ya hay un archivo llamado \"" + source.getFileName() + "\".");
                    } else {
                        error("No se pudo agregar", e.getCause().getMessage());
                    }
                    footer.setText("No se agregó el archivo");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                refresh();
            }
        }.execute();
    }

    private void openFolder() {
        try {
            Files.createDirectories(node.library().folder());
            Desktop.getDesktop().open(node.library().folder().toFile());
        } catch (IOException | UnsupportedOperationException e) {
            error("No se pudo abrir la carpeta", String.valueOf(node.library().folder()));
        }
    }

    private void showHelp() {
        JEditorPane text = new JEditorPane("text/html", """
                <html><body style='font-family:sans-serif; font-size:12px; width:420px'>
                <h2 style='margin-top:0'>¿Cómo funciona?</h2>
                <p><b>1. Tu carpeta compartida.</b> Todo lo que esté en ella lo pueden descargar los demás.
                Puedes agregar archivos desde <i>Mis archivos</i>.</p>
                <p><b>2. Explorar la red.</b> Los peers de tu red se encuentran solos (por multicast) y aquí
                ves todo lo que comparten.</p>
                <p><b>3. Descargar.</b> El archivo se baja por bloques, <b>al mismo tiempo desde todos los
                peers</b> que lo tienen. Cada bloque se revisa con SHA-256: si llega dañado, se pide otra vez.</p>
                <p><b>4. Compartir de vuelta.</b> Al terminar, el archivo queda en tu carpeta y tú también
                empiezas a compartirlo.</p>
                <p style='color:#6B7280'>Si usas un tracker, tu peer le avisa cada 10 segundos que sigue vivo.</p>
                </body></html>""");
        text.setEditable(false);
        text.setOpaque(false);
        JOptionPane.showMessageDialog(frame, text, "Ayuda", JOptionPane.PLAIN_MESSAGE);
    }

    private void info(String title, String message) {
        JOptionPane.showMessageDialog(frame, message, title, JOptionPane.INFORMATION_MESSAGE);
    }

    private void error(String title, String message) {
        JOptionPane.showMessageDialog(frame, message, title, JOptionPane.ERROR_MESSAGE);
    }

    private static SimpleAttributeSet style(Color color) {
        SimpleAttributeSet set = new SimpleAttributeSet();
        StyleConstants.setForeground(set, color);
        return set;
    }

    private static Color logColor(String line) {
        String u = line.toUpperCase();
        if (u.contains("BLOQUES OK, 0 DAÑADOS") || u.contains("RETOMANDO")) return new Color(0x4ADE80);
        if (u.contains("ERROR") || u.contains("DANIADO") || u.contains("DAÑADO") || u.contains("VETADO")
                || u.contains("SE CAYO") || u.contains("NO SE PUDO")) return new Color(0xF87171);
        if (u.contains("CAÍDO") || u.contains("SIN RESPUESTA") || u.contains("NO RESPONDE")
                || u.contains("DEJÓ DE") || u.contains("MODO PRUEBA") || u.contains("AÚN NO HAY")) return new Color(0xFBBF24);
        if (u.contains("COMPLETA") || u.contains("PEER NUEVO") || u.contains("RECIBE LOS LATIDOS")) return new Color(0x4ADE80);
        if (u.startsWith("[DESCARGA")) return new Color(0x7DD3FC);
        if (u.startsWith("[MULTICAST")) return new Color(0xC4B5FD);
        if (u.startsWith("[HEARTBEAT")) return new Color(0xF9A8D4);
        if (u.startsWith("[CARPETA")) return new Color(0xFDE68A);
        return Theme.LOG_TEXT;
    }

    private static String peers(int n) {
        return n == 1 ? "1 peer" : n + " peers";
    }

    private record NetworkRow(FileEntry file, int sources, boolean mine, boolean busy) { }

    private record MineRow(String name, long size, int blocks, int otherCopies) { }

    private record PeerRow(String id, String endpoint, int files, long secondsAgo) { }

    private abstract static class RowsModel<T> extends AbstractTableModel {
        protected final List<T> rows = new ArrayList<>();
        private final String[] columns;

        RowsModel(String... columns) {
            this.columns = columns;
        }

        void update(List<T> newRows, JTable table) {
            if (rows.equals(newRows)) return;
            int selected = table.getSelectedRow();
            Object key = selected >= 0 && selected < rows.size() ? key(rows.get(selected)) : null;
            rows.clear();
            rows.addAll(newRows);
            fireTableDataChanged();
            if (key != null) {
                for (int i = 0; i < rows.size(); i++) {
                    if (Objects.equals(key(rows.get(i)), key)) {
                        table.setRowSelectionInterval(i, i);
                        break;
                    }
                }
            }
        }

        T get(int row) {
            return rows.get(row);
        }

        abstract Object key(T row);

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }
    }

    private static class NetworkModel extends RowsModel<NetworkRow> {
        NetworkModel() {
            super("Tipo", "Nombre", "Tamaño", "Fuentes", "Estado");
        }

        @Override
        Object key(NetworkRow row) {
            return row.file().fileId();
        }

        @Override
        public Object getValueAt(int r, int c) {
            NetworkRow row = rows.get(r);
            return switch (c) {
                case 0, 1 -> row.file().name();
                case 2 -> Theme.humanSize(row.file().size());
                case 3 -> Widgets.tag(peers(row.sources()), Theme.SUCCESS, Theme.SUCCESS_SOFT, true);
                default -> row.mine()
                        ? Widgets.tag("Ya lo tienes", Theme.MUTED, new Color(0xF3F4F6), false)
                        : row.busy()
                        ? Widgets.tag("Descargando...", Theme.WARNING, new Color(0xFEF3C7), false)
                        : Widgets.tag("Disponible", Theme.ACCENT, Theme.ACCENT_SOFT, false);
            };
        }
    }

    private static class MineModel extends RowsModel<MineRow> {
        MineModel() {
            super("Tipo", "Nombre", "Tamaño", "Bloques", "En la red");
        }

        @Override
        Object key(MineRow row) {
            return row.name();
        }

        @Override
        public Object getValueAt(int r, int c) {
            MineRow row = rows.get(r);
            return switch (c) {
                case 0, 1 -> row.name();
                case 2 -> Theme.humanSize(row.size());
                case 3 -> row.blocks() == 1 ? "1 bloque" : row.blocks() + " bloques";
                default -> row.otherCopies() == 0
                        ? Widgets.tag("Solo tú lo tienes", Theme.ACCENT, Theme.ACCENT_SOFT, true)
                        : Widgets.tag("Tú y " + peers(row.otherCopies()) + " más", Theme.SUCCESS, Theme.SUCCESS_SOFT, true);
            };
        }
    }

    private static class PeersModel extends RowsModel<PeerRow> {
        PeersModel() {
            super("Peer", "Dirección", "Comparte", "Último aviso");
        }

        @Override
        Object key(PeerRow row) {
            return row.id();
        }

        @Override
        public Object getValueAt(int r, int c) {
            PeerRow row = rows.get(r);
            return switch (c) {
                case 0 -> Widgets.tag(row.id(), Theme.ACCENT, Theme.ACCENT_SOFT, true);
                case 1 -> row.endpoint();
                case 2 -> row.files() == 1 ? "1 archivo" : row.files() + " archivos";
                default -> row.secondsAgo() <= 1 ? "justo ahora" : "hace " + row.secondsAgo() + " s";
            };
        }
    }

    private static class EmptyTable extends JTable {
        private final String title;
        private final String hint;

        EmptyTable(AbstractTableModel model, String title, String hint) {
            super(model);
            this.title = title;
            this.hint = hint;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getRowCount() > 0) return;
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.smooth(g2);
            int cy = Math.max(70, getVisibleRect().height / 2);
            g2.setFont(Theme.font(Font.BOLD, 15));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(new Color(0x9CA3AF));
            g2.drawString(title, (getWidth() - fm.stringWidth(title)) / 2, cy - 6);
            g2.setFont(Theme.font(Font.PLAIN, 12));
            fm = g2.getFontMetrics();
            g2.drawString(hint, (getWidth() - fm.stringWidth(hint)) / 2, cy + 16);
            g2.dispose();
        }
    }

    private static class NavButton extends JToggleButton {
        final String page;
        private final String label;
        private int count = -1;

        NavButton(String label, String page) {
            super(label);
            this.label = label;
            this.page = page;
            setFont(Theme.font(Font.BOLD, 13));
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder(9, 16, 9, 16));
            addItemListener(e -> repaint());
        }

        void setCount(int count) {
            if (this.count == count || page.equals("actividad")) return;
            this.count = count;
            setText(count > 0 ? label + "  " + count : label);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.smooth(g2);
            boolean on = isSelected();
            if (on) {
                g2.setColor(Color.WHITE);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                g2.setColor(Theme.BORDER);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
            } else if (getModel().isRollover()) {
                g2.setColor(new Color(0xE5E7EB));
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
            }
            g2.setFont(getFont());
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(on ? Theme.ACCENT : Theme.MUTED);
            g2.drawString(getText(), (getWidth() - fm.stringWidth(getText())) / 2,
                    (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            if (on) {
                g2.fillRoundRect(getWidth() / 2 - 12, getHeight() - 4, 24, 3, 3, 3);
            }
            g2.dispose();
        }
    }

    private class DownloadRow extends JPanel {
        private final ProgressPill pill = new ProgressPill();
        private final JLabel detail;
        private final JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));

        DownloadRow(String name, int sources) {
            super(new BorderLayout(12, 6));
            setBackground(Color.WHITE);
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER),
                    BorderFactory.createEmptyBorder(10, 4, 12, 4)));

            Widgets.FileBadge badge = new Widgets.FileBadge(34).forName(name);
            badge.setPreferredSize(new Dimension(52, 38));
            JLabel title = new JLabel(name);
            title.setFont(Theme.font(Font.BOLD, 13));
            title.setForeground(Theme.TEXT);
            detail = Theme.muted("Conectando con " + peers(sources) + "...", Theme.MUTED);

            JPanel texts = new JPanel();
            texts.setOpaque(false);
            texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
            title.setAlignmentX(LEFT_ALIGNMENT);
            detail.setAlignmentX(LEFT_ALIGNMENT);
            pill.setAlignmentX(LEFT_ALIGNMENT);
            actions.setAlignmentX(LEFT_ALIGNMENT);
            actions.setOpaque(false);
            pill.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
            pill.setPreferredSize(new Dimension(200, 24));
            pill.update(0, "Esperando...", Theme.ACCENT);
            texts.add(title);
            texts.add(Box.createVerticalStrut(2));
            texts.add(detail);
            texts.add(Box.createVerticalStrut(8));
            texts.add(pill);
            texts.add(actions);

            add(badge, BorderLayout.WEST);
            add(texts, BorderLayout.CENTER);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 120));
        }

        void progress(int done, int total) {
            int percent = done * 100 / total;
            pill.update(percent, percent + "%", Theme.ACCENT);
            detail.setText(done + " de " + total + " bloques verificados");
        }

        void success(Path result) {
            pill.update(100, "Completado y verificado", Theme.SUCCESS);
            detail.setText("Guardado en tu carpeta. Ahora tú también lo compartes.");
            RoundedButton open = new RoundedButton("Abrir carpeta", RoundedButton.Kind.SECONDARY);
            open.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
            open.setFont(Theme.font(Font.BOLD, 12));
            open.addActionListener(e -> openFolder());
            actions.add(Box.createVerticalStrut(34));
            actions.add(open);
            revalidate();
            repaint();
        }

        void failed(String message) {
            pill.update(100, "No se pudo descargar", Theme.DANGER);
            detail.setText("<html>" + message + "</html>");
        }
    }
}
