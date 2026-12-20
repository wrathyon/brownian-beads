package gui;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;

/**
 * Brownian Beads Viewer - play back a folder of microscope frames, see the
 * detected beads and their tracks,
 * tune the detector with sliders and watch the Boltzmann constant / Avogadro
 * number estimate update live.
 *
 * Run: gui.BrownianViewer (opens a folder chooser) or gui.BrownianViewer
 * <frames-folder>
 * Physics fields on the right (scale, time step, radius, viscosity,
 * temperature) are editable:
 * set them to the values your experiment / Estimator uses.
 */
public class BrownianViewer extends JPanel {
    public static void main(String[] a) {
        SwingUtilities.invokeLater(() -> {
            BrownianViewer v = new BrownianViewer();
            Ui.show("Brownian Beads Viewer", v, 1200, 760);
            if (a.length > 0)
                v.load(new File(a[0]));
            else if (new File("data").isDirectory())
                v.load(new File("data"));
        });
    }

    private static final double KB_TRUE = 1.380649e-23, R_GAS = 8.314462618, NA_TRUE = 6.02214076e23;
    private File[] files = new File[0];
    private final Map<Integer, BufferedImage> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, BufferedImage> e) {
            return size() > 30;
        }
    };
    private int frame;
    private boolean playing, bright = true;
    private final Map<Integer, List<double[]>> detections = new HashMap<>(); // frame -> beads {x, y, mass}
    private volatile Result result;
    private SwingWorker<Result, Void> worker;
    private boolean analysing;
    private final JSlider thr = Ui.slider(10, 250, 120), mass = Ui.slider(2, 300, 20), dist = Ui.slider(2, 60, 20),
            frameSlider = Ui.slider(0, 0, 0), speed = Ui.slider(1, 10, 4);
    private final JTextField fScale = Ui.field(5), fDt = Ui.field(5), fRad = Ui.field(5), fEta = Ui.field(5),
            fTemp = Ui.field(5);
    private final Ui.Btn open = new Ui.Btn("Open folder"), play = new Ui.Btn("Play", Ui.GREEN),
            bBright = new Ui.Btn("Bright beads"), bDark = new Ui.Btn("Dark beads");
    private final JLabel frameLbl = Ui.label("0 / 0", 12, Ui.MUTED, false);
    private final View view = new View();
    private final Side side = new Side();
    private final javax.swing.Timer debounce = new javax.swing.Timer(350, e -> analyse());

    private static final class Result {
        List<List<double[]>> tracks = new ArrayList<>();
        List<double[]> disp = new ArrayList<>();
        double msdPx;
        int frames;
    }

    public BrownianViewer() {
        setLayout(new BorderLayout());
        setBackground(Ui.BG);
        debounce.setRepeats(false);
        fScale.setText("0.175");
        fDt.setText("0.5");
        fRad.setText("0.5");
        fEta.setText("0.9135");
        fTemp.setText("297");
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 10));
        bar.setBackground(Ui.PANEL);
        bar.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Ui.LINE));
        frameSlider.setPreferredSize(new Dimension(300, 26));
        bar.add(open);
        bar.add(play);
        bar.add(frameSlider);
        bar.add(frameLbl);
        bar.add(Ui.label("Speed", 12, Ui.MUTED, false));
        bar.add(speed);
        JPanel main = new JPanel(new BorderLayout(14, 0));
        main.setOpaque(false);
        main.add(view, BorderLayout.CENTER);
        main.add(side, BorderLayout.EAST);
        JPanel pad = new JPanel(new BorderLayout());
        pad.setOpaque(false);
        pad.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        pad.add(main);
        add(pad, BorderLayout.CENTER);
        add(bar, BorderLayout.SOUTH);
        open.addActionListener(e -> choose());
        play.addActionListener(e -> {
            if (files.length == 0) {
                choose();
                return;
            }
            playing = !playing;
            play.setText(playing ? "Pause" : "Play");
        });
        frameSlider.addChangeListener(e -> {
            frame = frameSlider.getValue();
            updateLabel();
        });
        for (JSlider s : new JSlider[] { thr, mass, dist })
            s.addChangeListener(e -> paramsChanged());
        for (JTextField f : new JTextField[] { fScale, fDt, fRad, fEta, fTemp })
            f.addActionListener(e -> side.repaint());
        bBright.setActive(true);
        bBright.addActionListener(e -> {
            bright = true;
            bBright.setActive(true);
            bDark.setActive(false);
            paramsChanged();
        });
        bDark.addActionListener(e -> {
            bright = false;
            bBright.setActive(false);
            bDark.setActive(true);
            paramsChanged();
        });
        new javax.swing.Timer(16, e -> tick()).start();
        String dir = System.getProperty("beads.dir");
        if (dir != null)
            load(new File(dir));
    }

    // ---------- loading & detection ----------
    private void choose() {
        JFileChooser fc = new JFileChooser(new File("."));
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle("Choose the folder with the frames");
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
            load(fc.getSelectedFile());
    }

    public void load(File dir) {
        File[] fs = dir.listFiles((d, n) -> n.toLowerCase().matches(".*\\.(png|jpg|jpeg|bmp|gif)"));
        if (fs == null || fs.length == 0) {
            JOptionPane.showMessageDialog(this, "No images found in " + dir);
            return;
        }
        Arrays.sort(fs, Comparator.comparing(File::getName));
        files = fs;
        cache.clear();
        frame = 0;
        playing = false;
        play.setText("Play");
        frameSlider.setMaximum(fs.length - 1);
        frameSlider.setValue(0);
        paramsChanged();
        updateLabel();
    }

    private void updateLabel() {
        frameLbl.setText((frame + 1) + " / " + files.length);
    }

    private void paramsChanged() {
        detections.clear();
        result = null;
        debounce.restart();
    }

    private BufferedImage img(int i) {
        BufferedImage b = cache.get(i);
        if (b == null) {
            try {
                b = ImageIO.read(files[i]);
            } catch (Exception e) {
                return null;
            }
            cache.put(i, b);
        }
        return b;
    }

    private List<double[]> detect(BufferedImage im, int thrV, int minMass, boolean bright) {
        int w = im.getWidth(), h = im.getHeight();
        boolean[] on = new boolean[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int p = im.getRGB(x, y),
                        l = (int) (0.299 * ((p >> 16) & 255) + 0.587 * ((p >> 8) & 255) + 0.114 * (p & 255));
                on[y * w + x] = bright ? l >= thrV : l <= thrV;
            }
        List<double[]> beads = new ArrayList<>();
        int[] stack = new int[w * h];
        for (int s = 0; s < w * h; s++) {
            if (!on[s])
                continue;
            int sp = 0;
            stack[sp++] = s;
            on[s] = false;
            double sx = 0, sy = 0;
            int n = 0;
            while (sp > 0) {
                int c = stack[--sp], cx = c % w, cy = c / w;
                sx += cx;
                sy += cy;
                n++;
                if (cx > 0 && on[c - 1]) {
                    on[c - 1] = false;
                    stack[sp++] = c - 1;
                }
                if (cx < w - 1 && on[c + 1]) {
                    on[c + 1] = false;
                    stack[sp++] = c + 1;
                }
                if (cy > 0 && on[c - w]) {
                    on[c - w] = false;
                    stack[sp++] = c - w;
                }
                if (cy < h - 1 && on[c + w]) {
                    on[c + w] = false;
                    stack[sp++] = c + w;
                }
            }
            if (n >= minMass)
                beads.add(new double[] { sx / n, sy / n, n });
        }
        return beads;
    }

    private List<double[]> beadsAt(int i) {
        List<double[]> b = detections.get(i);
        if (b != null)
            return b;
        BufferedImage im = img(i);
        if (im == null)
            return new ArrayList<>();
        b = detect(im, thr.getValue(), mass.getValue(), bright);
        detections.put(i, b);
        return b;
    }

    /**
     * Detect in every frame, link beads between frames (nearest neighbour within
     * max distance) and collect displacements.
     */
    private void analyse() {
        if (files.length < 2)
            return;
        if (worker != null)
            worker.cancel(true);
        final int thrV = thr.getValue(), minMass = mass.getValue(), maxD = dist.getValue();
        final boolean br = bright;
        final File[] fs = files;
        analysing = true;
        side.repaint();
        worker = new SwingWorker<>() {
            @Override
            protected Result doInBackground() throws Exception {
                Result r = new Result();
                r.frames = fs.length;
                List<List<double[]>> active = new ArrayList<>();
                double sum = 0;
                for (int f = 0; f < fs.length; f++) {
                    if (isCancelled())
                        return null;
                    BufferedImage im = ImageIO.read(fs[f]);
                    List<double[]> beads = detect(im, thrV, minMass, br);
                    List<double[]> cand = new ArrayList<>();
                    for (int t = 0; t < active.size(); t++) {
                        double[] last = active.get(t).get(active.get(t).size() - 1);
                        if (last[0] != f - 1)
                            continue;
                        for (int b = 0; b < beads.size(); b++) {
                            double d = Math.hypot(beads.get(b)[0] - last[1], beads.get(b)[1] - last[2]);
                            if (d <= maxD)
                                cand.add(new double[] { d, t, b });
                        }
                    }
                    cand.sort(Comparator.comparingDouble(c -> c[0]));
                    boolean[] usedT = new boolean[active.size()], usedB = new boolean[beads.size()];
                    for (double[] c : cand) {
                        int t = (int) c[1], b = (int) c[2];
                        if (usedT[t] || usedB[b])
                            continue;
                        usedT[t] = usedB[b] = true;
                        List<double[]> tr = active.get(t);
                        double[] last = tr.get(tr.size() - 1);
                        double dx = beads.get(b)[0] - last[1], dy = beads.get(b)[1] - last[2];
                        r.disp.add(new double[] { dx, dy });
                        sum += dx * dx + dy * dy;
                        tr.add(new double[] { f, beads.get(b)[0], beads.get(b)[1] });
                    }
                    for (int b = 0; b < beads.size(); b++)
                        if (!usedB[b]) {
                            List<double[]> tr = new ArrayList<>();
                            tr.add(new double[] { f, beads.get(b)[0], beads.get(b)[1] });
                            active.add(tr);
                        }
                }
                r.tracks = active;
                r.msdPx = r.disp.isEmpty() ? 0 : sum / r.disp.size();
                return r;
            }

            @Override
            protected void done() {
                try {
                    Result r = get();
                    if (r != null)
                        result = r;
                } catch (Exception ignored) {
                }
                analysing = false;
                side.repaint();
            }
        };
        worker.execute();
    }

    private double num(JTextField f, double def) {
        try {
            return Double.parseDouble(f.getText().trim());
        } catch (Exception e) {
            return def;
        }
    }

    private double[] physics() { // {k, NA, D}
        Result r = result;
        if (r == null || r.disp.isEmpty())
            return null;
        double scale = num(fScale, 0.175) * 1e-6, dt = num(fDt, 0.5), a = num(fRad, 0.5) * 1e-6,
                eta = num(fEta, 0.9135) * 1e-3, T = num(fTemp, 297);
        double msd = r.msdPx * scale * scale, D = msd / (4 * dt), k = 6 * Math.PI * eta * a * D / T;
        return new double[] { k, R_GAS / k, D };
    }

    private long lastAdv;

    private void tick() {
        if (playing && files.length > 0) {
            long now = System.currentTimeMillis();
            if (now - lastAdv > 1000.0 / (1 + speed.getValue() * 2.5)) {
                lastAdv = now;
                frame = (frame + 1) % files.length;
                frameSlider.setValue(frame);
            }
        }
        view.repaint();
    }

    // ---------- drawing ----------
    private final class View extends JPanel {
        View() {
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Ui.aa(g0);
            int W = getWidth(), H = getHeight();
            g.setColor(Ui.PANEL);
            g.fill(new RoundRectangle2D.Float(0, 0, W, H, 18, 18));
            Ui.text(g, "BROWNIAN BEADS", 22, 34, Ui.font(18f, Font.BOLD), Ui.TEXT);
            if (files.length == 0) {
                Ui.centered(g, "Open the folder that contains your frames", W / 2f, H / 2f - 10,
                        Ui.font(18f, Font.BOLD), Ui.TEXT);
                Ui.centered(g, "(the data/ folder of the brownian-beads project)", W / 2f, H / 2f + 20,
                        Ui.font(13f, Font.PLAIN), Ui.MUTED);
                g.dispose();
                return;
            }
            BufferedImage im = img(frame);
            if (im == null) {
                g.dispose();
                return;
            }
            double sc = Math.min((W - 40.0) / im.getWidth(), (H - 110.0) / im.getHeight()), iw = im.getWidth() * sc,
                    ih = im.getHeight() * sc, ox = (W - iw) / 2, oy = 52 + (H - 52 - 14 - ih) / 2;
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            Shape clip = g.getClip();
            g.clip(new RoundRectangle2D.Double(ox, oy, iw, ih, 14, 14));
            g.drawImage(im, (int) ox, (int) oy, (int) iw, (int) ih, null);
            g.setClip(clip);
            g.setColor(Ui.LINE);
            g.draw(new RoundRectangle2D.Double(ox, oy, iw, ih, 14, 14));
            Result r = result;
            if (r != null)
                for (List<double[]> tr : r.tracks) { // trails (last 40 frames)
                    Path2D p = new Path2D.Double();
                    boolean started = false;
                    for (double[] pt : tr)
                        if (pt[0] <= frame && pt[0] > frame - 40) {
                            double x = ox + pt[1] * sc, y = oy + pt[2] * sc;
                            if (!started) {
                                p.moveTo(x, y);
                                started = true;
                            } else
                                p.lineTo(x, y);
                        }
                    if (started) {
                        g.setColor(Ui.alpha(Ui.AMBER, 170));
                        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                        g.draw(p);
                    }
                }
            for (double[] b : beadsAt(frame)) {
                double rr = Math.max(7, Math.sqrt(b[2] / Math.PI) * sc + 4), x = ox + b[0] * sc, y = oy + b[1] * sc;
                g.setColor(Ui.alpha(Ui.CYAN, 60));
                g.fill(new Ellipse2D.Double(x - rr, y - rr, rr * 2, rr * 2));
                g.setColor(Ui.CYAN);
                g.setStroke(new BasicStroke(1.8f));
                g.draw(new Ellipse2D.Double(x - rr, y - rr, rr * 2, rr * 2));
            }
            Ui.text(g, files[frame].getName() + "   \u00B7   " + beadsAt(frame).size() + " beads", (float) ox,
                    (float) (oy - 8), Ui.font(12f, Font.PLAIN), Ui.MUTED);
            g.dispose();
        }
    }

    private final class Side extends JPanel {
        Side() {
            setOpaque(false);
            setPreferredSize(new Dimension(330, 0));
            setLayout(null);
            int y = 62;
            y = row("Threshold", thr, y);
            y = row("Min bead size (px)", mass, y);
            y = row("Max jump (px)", dist, y);
            bBright.setBounds(20, y, 140, 34);
            bDark.setBounds(170, y, 140, 34);
            add(bBright);
            add(bDark);
            y += 46;
            String[] labels = { "\u00B5m per pixel", "Time step (s)", "Bead radius (\u00B5m)", "Viscosity (mPa\u00B7s)",
                    "Temperature (K)" };
            JTextField[] fs = { fScale, fDt, fRad, fEta, fTemp };
            for (int i = 0; i < 5; i++) {
                JLabel l = Ui.label(labels[i], 12, Ui.MUTED, false);
                l.setBounds(20, y + i * 34, 170, 28);
                add(l);
                fs[i].setBounds(210, y + i * 34, 100, 28);
                add(fs[i]);
                fs[i].getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                    public void insertUpdate(javax.swing.event.DocumentEvent e) {
                        repaint();
                    }

                    public void removeUpdate(javax.swing.event.DocumentEvent e) {
                        repaint();
                    }

                    public void changedUpdate(javax.swing.event.DocumentEvent e) {
                        repaint();
                    }
                });
            }
        }

        private int row(String name, JSlider s, int y) {
            JLabel l = Ui.label(name, 12, Ui.MUTED, false);
            l.setBounds(20, y, 200, 18);
            add(l);
            s.setBounds(14, y + 16, 300, 26);
            add(s);
            return y + 50;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Ui.aa(g0);
            int W = getWidth(), H = getHeight();
            g.setColor(Ui.PANEL);
            g.fill(new RoundRectangle2D.Float(0, 0, W, H, 18, 18));
            g.setColor(Ui.LINE);
            g.draw(new RoundRectangle2D.Float(0.5f, 0.5f, W - 1, H - 1, 18, 18));
            Ui.text(g, "DETECTOR", 20, 38, Ui.font(11f, Font.BOLD), Ui.MUTED);
            int y0 = 62 + 150 + 46 + 5 * 34 + 12;
            Ui.text(g, "ESTIMATE", 20, y0, Ui.font(11f, Font.BOLD), Ui.MUTED);
            double[] ph = physics();
            Result r = result;
            if (analysing)
                Ui.text(g, "analysing frames\u2026", 230, y0, Ui.font(11f, Font.BOLD), Ui.AMBER);
            if (ph == null)
                Ui.text(g,
                        files.length < 2 ? "Open a folder to begin"
                                : (analysing ? "" : "No tracked beads \u2014 adjust the detector"),
                        20, y0 + 30, Ui.font(13f, Font.PLAIN), Ui.MUTED);
            else {
                Ui.text(g, "k  =  " + String.format("%.3e", ph[0]) + " J/K", 20, y0 + 34, Ui.mono(17f), Ui.GREEN);
                Ui.text(g, String.format("%+.1f %% vs 1.381e-23", (ph[0] / KB_TRUE - 1) * 100), 20, y0 + 54,
                        Ui.font(11f, Font.PLAIN), Ui.MUTED);
                Ui.text(g, "N\u2090 =  " + String.format("%.3e", ph[1]) + " /mol", 20, y0 + 84, Ui.mono(17f), Ui.CYAN);
                Ui.text(g, String.format("%+.1f %% vs 6.022e23", (ph[1] / NA_TRUE - 1) * 100), 20, y0 + 104,
                        Ui.font(11f, Font.PLAIN), Ui.MUTED);
                Ui.text(g, r.disp.size() + " displacements  \u00B7  " + r.tracks.size() + " tracks", 20, y0 + 130,
                        Ui.font(11f, Font.PLAIN), Ui.MUTED);
                histogram(g, r, 20, y0 + 156, W - 40, Math.max(40, H - (y0 + 156) - 16));
            }
            g.dispose();
        }

        private void histogram(Graphics2D g, Result r, int x, int y, int w, int h) {
            if (h < 30)
                return;
            int bins = 21;
            double sd = 0;
            for (double[] d : r.disp)
                sd += d[0] * d[0] + d[1] * d[1];
            sd = Math.sqrt(sd / (2.0 * r.disp.size()));
            double lim = Math.max(1e-6, sd * 3.2), bw = 2 * lim / bins;
            int[] c = new int[bins];
            int mx = 1;
            for (double[] d : r.disp)
                for (double v : d) {
                    int b = (int) ((v + lim) / bw);
                    if (b >= 0 && b < bins) {
                        c[b]++;
                        mx = Math.max(mx, c[b]);
                    }
                }
            for (int i = 0; i < bins; i++) {
                double bh = (h - 6) * c[i] / (double) mx;
                g.setColor(Ui.alpha(Ui.VIOLET, 190));
                g.fill(new RoundRectangle2D.Double(x + i * w / (double) bins + 1, y + h - bh, w / (double) bins - 2, bh,
                        4, 4));
            }
            Path2D p = new Path2D.Double();
            double tot = 2.0 * r.disp.size() * bw;
            for (int i = 0; i <= 80; i++) {
                double v = -lim + 2 * lim * i / 80,
                        f = tot * Math.exp(-v * v / (2 * sd * sd)) / (sd * Math.sqrt(2 * Math.PI));
                double px = x + w * i / 80.0, py = y + h - (h - 6) * f / mx;
                if (i == 0)
                    p.moveTo(px, py);
                else
                    p.lineTo(px, py);
            }
            g.setColor(Ui.AMBER);
            g.setStroke(new BasicStroke(2f));
            g.draw(p);
            Ui.text(g, "displacement per frame (px) \u00B7 Gaussian fit", x, y - 2, Ui.font(10f, Font.PLAIN), Ui.MUTED);
        }
    }
}
