package gui;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;

public class Card extends JPanel {

    private static final int RADIUS = 18;

    private final Color background;
    private final Color border;

    public Card(String title, String subtitle) {
        this(title, subtitle, Theme.CARD, Theme.BORDER, Theme.TEXT, Theme.MUTED);
    }

    public Card(String title, String subtitle, Color background, Color border, Color titleColor, Color subtitleColor) {
        super(new BorderLayout(0, 12));
        this.background = background;
        this.border = border;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));

        JPanel head = new JPanel();
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        head.setOpaque(false);
        head.add(Theme.title(title, titleColor));
        if (subtitle != null) head.add(Theme.muted(subtitle, subtitleColor));
        add(head, BorderLayout.NORTH);
    }

    public void setBody(Component body) {
        add(body, BorderLayout.CENTER);
    }

    public void setFooter(Component footer) {
        add(footer, BorderLayout.SOUTH);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.smooth(g2);
        g2.setColor(background);
        g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, RADIUS, RADIUS);
        g2.setColor(border);
        g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, RADIUS, RADIUS);
        g2.dispose();
        super.paintComponent(g);
    }
}
