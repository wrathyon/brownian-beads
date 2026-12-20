package gui;

import javax.swing.*;
import javax.swing.plaf.basic.BasicSliderUI;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;

/**
 * Shared look for every GUI in this pack: palette, fonts and a few flat,
 * hand-painted widgets.
 */
public final class Ui {
    private Ui() {
    }

    public static final Color BG = new Color(0x0D1220);
    public static final Color PANEL = new Color(0x151C30);
    public static final Color PANEL2 = new Color(0x1C2540);
    public static final Color LINE = new Color(0x2B375A);
    public static final Color TEXT = new Color(0xE8ECF8);
    public static final Color MUTED = new Color(0x8D99BA);
    public static final Color CYAN = new Color(0x4CC9F0);
    public static final Color VIOLET = new Color(0x8B6CFF);
    public static final Color GREEN = new Color(0x3DDC97);
    public static final Color RED = new Color(0xFF5C7A);
    public static final Color AMBER = new Color(0xFFB84D);

    public static Font font(float size, int style) {
        return new Font(Font.SANS_SERIF, style, 1).deriveFont(style, size);
    }

    public static Font mono(float size) {
        return new Font(Font.MONOSPACED, Font.BOLD, 1).deriveFont(Font.BOLD, size);
    }

    public static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
    }

    public static Color mix(Color a, Color b, double t) {
        t = Math.max(0, Math.min(1, t));
        return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    public static Graphics2D aa(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
    }

    public static void text(Graphics2D g, String s, float x, float y, Font f, Color c) {
        g.setFont(f);
        g.setColor(c);
        g.drawString(s, x, y);
    }

    public static void centered(Graphics2D g, String s, float cx, float cy, Font f, Color c) {
        g.setFont(f);
        g.setColor(c);
        FontMetrics fm = g.getFontMetrics();
        g.drawString(s, cx - fm.stringWidth(s) / 2f, cy + (fm.getAscent() - fm.getDescent()) / 2f);
    }

    public static void glow(Graphics2D g, Shape s, Color c, int layers) {
        Stroke old = g.getStroke();
        for (int i = layers; i >= 1; i--) {
            g.setColor(alpha(c, 70 / i));
            g.setStroke(new BasicStroke(i * 3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(s);
        }
        g.setStroke(old);
    }

    public static JLabel label(String s, float size, Color c, boolean bold) {
        JLabel l = new JLabel(s);
        l.setFont(font(size, bold ? Font.BOLD : Font.PLAIN));
        l.setForeground(c);
        return l;
    }

    public static JPanel card(LayoutManager lm) {
        JPanel p = new JPanel(lm) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                g2.setColor(PANEL);
                g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 18, 18));
                g2.setColor(LINE);
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, getHeight() - 1, 18, 18));
                g2.dispose();
            }
        };
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        return p;
    }

    /**
     * Flat rounded button. accent = filled colour button; setActive makes it look
     * "selected".
     */
    public static final class Btn extends JButton {
        private boolean hover, active;
        private final Color accent;

        public Btn(String text) {
            this(text, null);
        }

        public Btn(String text, Color accent) {
            super(text);
            this.accent = accent;
            setFont(font(13f, Font.BOLD));
            setForeground(accent != null ? BG : TEXT);
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setFocusable(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }
            });
        }

        public void setActive(boolean a) {
            active = a;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            Color fill, fg = getForeground();
            if (!isEnabled()) {
                fill = PANEL2;
                fg = MUTED;
            } else if (accent != null)
                fill = hover ? mix(accent, Color.WHITE, 0.18) : accent;
            else if (active) {
                fill = alpha(CYAN, 55);
                fg = CYAN;
            } else
                fill = hover ? LINE : PANEL2;
            g2.setColor(fill);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 12, 12));
            if (accent == null && active) {
                g2.setColor(CYAN);
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, getHeight() - 1, 12, 12));
            }
            g2.setFont(getFont());
            g2.setColor(fg);
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(getText(), (getWidth() - fm.stringWidth(getText())) / 2f,
                    (getHeight() + fm.getAscent() - fm.getDescent()) / 2f);
            g2.dispose();
        }
    }

    public static JSlider slider(int min, int max, int value) {
        JSlider s = new JSlider(min, max, value);
        s.setOpaque(false);
        s.setFocusable(false);
        s.setPreferredSize(new Dimension(120, 26));
        s.setUI(new BasicSliderUI(s) {
            @Override
            public void paintTrack(Graphics g) {
                Graphics2D g2 = aa(g);
                Rectangle t = trackRect;
                int cy = t.y + t.height / 2;
                g2.setColor(LINE);
                g2.fill(new RoundRectangle2D.Float(t.x, cy - 2, t.width, 4, 4, 4));
                g2.setColor(CYAN);
                g2.fill(new RoundRectangle2D.Float(t.x, cy - 2, thumbRect.x + thumbRect.width / 2f - t.x, 4, 4, 4));
                g2.dispose();
            }

            @Override
            public void paintThumb(Graphics g) {
                Graphics2D g2 = aa(g);
                g2.setColor(alpha(CYAN, 60));
                g2.fillOval(thumbRect.x - 2, thumbRect.y - 2, thumbRect.width + 4, thumbRect.height + 4);
                g2.setColor(TEXT);
                g2.fillOval(thumbRect.x + 2, thumbRect.y + 2, thumbRect.width - 4, thumbRect.height - 4);
                g2.dispose();
            }

            @Override
            public void paintFocus(Graphics g) {
            }

            @Override
            protected Dimension getThumbSize() {
                return new Dimension(18, 18);
            }
        });
        return s;
    }

    public static JTextField field(int cols) {
        JTextField f = new JTextField(cols);
        f.setFont(font(13f, Font.PLAIN));
        f.setBackground(PANEL2);
        f.setForeground(TEXT);
        f.setCaretColor(CYAN);
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(LINE, 1, true), BorderFactory.createEmptyBorder(6, 10, 6, 10)));
        return f;
    }

    public static void show(String title, JComponent content, int w, int h) {
        SwingUtilities.invokeLater(() -> {
            JFrame f = new JFrame(title);
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setContentPane(content);
            f.setSize(w, h);
            f.setMinimumSize(new Dimension(Math.min(w, 760), Math.min(h, 520)));
            f.setLocationRelativeTo(null);
            f.setVisible(true);
        });
    }
}
