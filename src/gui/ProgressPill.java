package gui;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;

public class ProgressPill extends JComponent {

    private int value;
    private String text = "Sin descargas en curso";
    private Color fill = Theme.ACCENT;

    public ProgressPill() {
        setPreferredSize(new Dimension(220, 28));
        setFont(Theme.font(Font.BOLD, 12));
    }

    public void update(int value, String text, Color fill) {
        this.value = Math.max(0, Math.min(100, value));
        this.text = text;
        this.fill = fill;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.smooth(g2);
        int w = getWidth();
        int h = getHeight();
        int filled = w * value / 100;

        g2.setColor(new Color(0xE5E7EB));
        g2.fillRoundRect(0, 0, w, h, h, h);
        if (filled > 0) {
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, Math.max(filled, h), h, h, h);
        }

        g2.setFont(getFont());
        FontMetrics fm = g2.getFontMetrics();
        int x = (w - fm.stringWidth(text)) / 2;
        int y = (h - fm.getHeight()) / 2 + fm.getAscent();
        g2.setColor(new Color(0x374151));
        g2.drawString(text, x, y);
        if (filled > 0) {
            g2.setClip(0, 0, Math.max(filled, h), h);
            g2.setColor(Color.WHITE);
            g2.drawString(text, x, y);
        }
        g2.dispose();
    }
}
