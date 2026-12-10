package gui;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;

public final class Widgets {

    public static final Color ROW_SELECTED = new Color(0xEEF2FF);

    private Widgets() { }

    public static class HintField extends JTextField {
        private final String hint;

        public HintField(String hint, int columns) {
            super(columns);
            this.hint = hint;
            Theme.styleField(this);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getText().isEmpty() && !isFocusOwner()) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                g2.setColor(new Color(0x9CA3AF));
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                int y = (getHeight() - fm.getHeight()) / 2 + fm.getAscent();
                g2.drawString(hint, getInsets().left, y);
                g2.dispose();
            }
        }
    }

    public static class Chip extends JComponent {
        private Color dot = new Color(0xCBD5E1);
        private String text = "";

        public Chip() {
            setFont(Theme.font(Font.BOLD, 12));
            setPreferredSize(new Dimension(150, 30));
        }

        public void set(Color dot, String text) {
            if (this.dot.equals(dot) && this.text.equals(text)) return;
            this.dot = dot;
            this.text = text;
            FontMetrics fm = getFontMetrics(getFont());
            setPreferredSize(new Dimension(fm.stringWidth(text) + 42, 30));
            revalidate();
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.smooth(g2);
            g2.setColor(new Color(255, 255, 255, 46));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
            g2.setColor(dot);
            g2.fillOval(13, getHeight() / 2 - 4, 8, 8);
            g2.setFont(getFont());
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(Color.WHITE);
            g2.drawString(text, 29, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            g2.dispose();
        }
    }

    public static JLabel fieldLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(Theme.font(Font.BOLD, 13));
        label.setForeground(Theme.TEXT);
        return label;
    }

    public static JLabel help(String text) {
        JLabel label = new JLabel("<html>" + text + "</html>");
        label.setFont(Theme.font(Font.PLAIN, 12));
        label.setForeground(Theme.MUTED);
        return label;
    }

    public static class TextCell extends DefaultTableCellRenderer {
        private final boolean bold;

        public TextCell(boolean bold) {
            this.bold = bold;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                       boolean focus, int row, int column) {
            super.getTableCellRendererComponent(table, value, selected, false, row, column);
            setFont(Theme.font(bold ? Font.BOLD : Font.PLAIN, 13));
            setForeground(bold ? Theme.TEXT : Theme.MUTED);
            setBackground(selected ? ROW_SELECTED : Color.WHITE);
            setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
            return this;
        }
    }

    public static class HeaderCell extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                       boolean focus, int row, int column) {
            super.getTableCellRendererComponent(table, value, false, false, row, column);
            setFont(Theme.font(Font.BOLD, 11));
            setForeground(Theme.MUTED);
            setBackground(Color.WHITE);
            setText(String.valueOf(value).toUpperCase());
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER),
                    BorderFactory.createEmptyBorder(8, 10, 8, 10)));
            return this;
        }
    }

    public static class FileBadge extends JComponent implements TableCellRenderer {
        private String label = "";
        private Color color = Theme.MUTED;
        private boolean selected;
        private boolean inTable;
        private final int size;

        public FileBadge(int size) {
            this.size = size;
            setPreferredSize(new Dimension(size + 8, size));
        }

        public FileBadge forName(String fileName) {
            this.label = Theme.extension(fileName);
            this.color = Theme.colorForExtension(fileName);
            return this;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                       boolean focus, int row, int column) {
            forName(String.valueOf(value));
            this.selected = selected;
            this.inTable = true;
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.smooth(g2);
            if (inTable) {
                g2.setColor(selected ? ROW_SELECTED : Color.WHITE);
                g2.fillRect(0, 0, getWidth(), getHeight());
            }
            int w = Math.min(size + 8, getWidth() - 12);
            int h = Math.min(size, getHeight() - 8);
            int x = 10;
            int y = (getHeight() - h) / 2;
            g2.setColor(Theme.soft(color));
            g2.fillRoundRect(x, y, w, h, 10, 10);
            g2.setFont(Theme.font(Font.BOLD, size > 30 ? 10 : 9));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(color);
            g2.drawString(label, x + (w - fm.stringWidth(label)) / 2, y + (h - fm.getHeight()) / 2 + fm.getAscent());
            g2.dispose();
        }
    }

    public static class Tag extends JComponent implements TableCellRenderer {
        private String text = "";
        private Color fg = Theme.MUTED;
        private Color bg = new Color(0xF3F4F6);
        private boolean dot;
        private boolean selected;

        public Tag set(String text, Color fg, Color bg, boolean dot) {
            this.text = text;
            this.fg = fg;
            this.bg = bg;
            this.dot = dot;
            return this;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                       boolean focus, int row, int column) {
            this.selected = selected;
            if (value instanceof Tag t) set(t.text, t.fg, t.bg, t.dot);
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.smooth(g2);
            g2.setColor(selected ? ROW_SELECTED : Color.WHITE);
            g2.fillRect(0, 0, getWidth(), getHeight());
            g2.setFont(Theme.font(Font.BOLD, 11));
            FontMetrics fm = g2.getFontMetrics();
            int pad = dot ? 22 : 16;
            int w = fm.stringWidth(text) + pad;
            int h = 22;
            int x = 10;
            int y = (getHeight() - h) / 2;
            g2.setColor(bg);
            g2.fillRoundRect(x, y, w, h, h, h);
            g2.setColor(fg);
            int tx = x + 8;
            if (dot) {
                g2.fillOval(x + 8, y + h / 2 - 3, 6, 6);
                tx = x + 17;
            }
            g2.drawString(text, tx, y + (h - fm.getHeight()) / 2 + fm.getAscent());
            g2.dispose();
        }
    }

    public static Tag tag(String text, Color fg, Color bg, boolean dot) {
        return new Tag().set(text, fg, bg, dot);
    }
}
