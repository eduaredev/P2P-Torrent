package gui;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

public final class Theme {

    public static final Color BG = new Color(0xF3F4F8);
    public static final Color CARD = Color.WHITE;
    public static final Color BORDER = new Color(0xE5E7EB);
    public static final Color TEXT = new Color(0x111827);
    public static final Color MUTED = new Color(0x6B7280);
    public static final Color ACCENT = new Color(0x4F46E5);
    public static final Color ACCENT_DARK = new Color(0x4338CA);
    public static final Color ACCENT_SOFT = new Color(0xEEF2FF);
    public static final Color VIOLET = new Color(0x7C3AED);
    public static final Color SUCCESS = new Color(0x16A34A);
    public static final Color SUCCESS_SOFT = new Color(0xDCFCE7);
    public static final Color DANGER = new Color(0xDC2626);
    public static final Color WARNING = new Color(0xD97706);
    public static final Color LOG_BG = new Color(0x0F172A);
    public static final Color LOG_TEXT = new Color(0xCBD5E1);

    public static final String FONT = pickFont();

    private Theme() { }

    private static String pickFont() {
        Set<String> available = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Collections.addAll(available, GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        for (String name : List.of("Segoe UI", "Inter", "Roboto", "Helvetica Neue", "Arial")) {
            if (available.contains(name)) return name;
        }
        return Font.SANS_SERIF;
    }

    public static Font font(int style, int size) {
        return new Font(FONT, style, size);
    }

    public static void install() {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception ignored) {
        }
        FontUIResource base = new FontUIResource(font(Font.PLAIN, 13));
        for (Object key : Collections.list(UIManager.getDefaults().keys())) {
            if (UIManager.get(key) instanceof FontUIResource) UIManager.put(key, base);
        }
        UIManager.put("Panel.background", new ColorUIResource(BG));
        UIManager.put("OptionPane.background", new ColorUIResource(Color.WHITE));
        UIManager.put("OptionPane.messageForeground", new ColorUIResource(TEXT));
    }

    public static JLabel title(String text, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(font(Font.BOLD, 15));
        label.setForeground(color);
        return label;
    }

    public static JLabel muted(String text, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(font(Font.PLAIN, 12));
        label.setForeground(color);
        return label;
    }

    public static void styleField(JComponent field) {
        field.setFont(font(Font.PLAIN, 13));
        field.setBorder(fieldBorder());
    }

    public static Border fieldBorder() {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(0xD1D5DB), 1, true),
                BorderFactory.createEmptyBorder(5, 8, 5, 8));
    }

    public static JScrollPane scroll(Component view, Color background) {
        JScrollPane pane = new JScrollPane(view);
        pane.setBorder(BorderFactory.createEmptyBorder());
        pane.getViewport().setBackground(background);
        pane.setBackground(background);
        pane.getVerticalScrollBar().setUI(new ThinScrollBarUI(background));
        pane.getHorizontalScrollBar().setUI(new ThinScrollBarUI(background));
        pane.getVerticalScrollBar().setPreferredSize(new Dimension(10, 10));
        pane.getHorizontalScrollBar().setPreferredSize(new Dimension(10, 10));
        pane.getVerticalScrollBar().setUnitIncrement(16);
        return pane;
    }

    public static void smooth(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }

    public static Color colorForExtension(String fileName) {
        String ext = extension(fileName);
        return switch (ext) {
            case "PDF" -> new Color(0xDC2626);
            case "PNG", "JPG", "JPEG", "GIF", "BMP", "WEBP" -> new Color(0x059669);
            case "MP4", "MKV", "AVI", "MOV" -> new Color(0x7C3AED);
            case "MP3", "WAV", "FLAC", "OGG" -> new Color(0xEA580C);
            case "ZIP", "RAR", "7Z", "TAR", "GZ" -> new Color(0xB45309);
            case "DOC", "DOCX", "TXT", "MD" -> new Color(0x2563EB);
            case "XLS", "XLSX", "CSV" -> new Color(0x15803D);
            case "PPT", "PPTX" -> new Color(0xC2410C);
            default -> new Color(0x475569);
        };
    }

    public static String extension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) return "FILE";
        String ext = fileName.substring(dot + 1).toUpperCase();
        return ext.length() > 4 ? ext.substring(0, 4) : ext;
    }

    public static Color soft(Color c) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), 34);
    }

    public static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
