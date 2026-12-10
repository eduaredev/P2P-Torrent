package gui;

import javax.swing.BorderFactory;
import javax.swing.ButtonModel;
import javax.swing.JButton;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;

public class RoundedButton extends JButton {

    public enum Kind { PRIMARY, SECONDARY }

    private final Kind kind;

    public RoundedButton(String text, Kind kind) {
        super(text);
        this.kind = kind;
        setContentAreaFilled(false);
        setFocusPainted(false);
        setBorderPainted(false);
        setOpaque(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setFont(Theme.font(Font.BOLD, 13));
        setForeground(kind == Kind.PRIMARY ? Color.WHITE : Theme.ACCENT);
        setBorder(BorderFactory.createEmptyBorder(10, 18, 10, 18));
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.smooth(g2);
        ButtonModel m = getModel();
        Color fill;
        if (kind == Kind.PRIMARY) {
            if (!isEnabled()) fill = new Color(0xA5B4FC);
            else if (m.isPressed()) fill = new Color(0x3730A3);
            else if (m.isRollover()) fill = Theme.ACCENT_DARK;
            else fill = Theme.ACCENT;
        } else {
            if (!isEnabled()) fill = Theme.BG;
            else if (m.isPressed()) fill = new Color(0xE0E7FF);
            else if (m.isRollover()) fill = Theme.ACCENT_SOFT;
            else fill = Color.WHITE;
        }
        g2.setColor(fill);
        g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
        if (kind == Kind.SECONDARY) {
            g2.setColor(new Color(0xC7D2FE));
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
        }
        Color textColor;
        if (kind == Kind.PRIMARY) textColor = Color.WHITE;
        else textColor = isEnabled() ? Theme.ACCENT : new Color(0x9CA3AF);
        g2.setFont(getFont());
        FontMetrics fm = g2.getFontMetrics();
        int x = (getWidth() - fm.stringWidth(getText())) / 2;
        int y = (getHeight() - fm.getHeight()) / 2 + fm.getAscent();
        g2.setColor(textColor);
        g2.drawString(getText(), x, y);
        g2.dispose();
    }
}
