package lwAnn;

// Headless GUI test harness for lwAnn (OSRR replication, not part of upstream).
//
// It starts the unmodified lwAnn application (lwAnn.Main) in the same JVM, under Xvfb, and
// drives it with java.awt.Robot: real mouse clicks on the "File" menu, the "Add Label" /
// "Delete Label" buttons and the label list, real typing in the label dialog, real mouse
// drags on the image (left = draw, right = erase) and real key presses (ctrl+z, h, j, k,
// left/right arrows). The only programmatic step is choosing the directory in the
// JFileChooser (setSelectedFile + approveSelection), because typing a path in it is fragile.
// It reads the application's own data model (same package) to check every step and saves
// screenshots of the window.
//
// Phases (one JVM each, so that "reload" really is a restart of the program):
//   mkdata  <dataDir>                    create synthetic jpg scenes
//   annotate <dataDir> <outDir> <state>  label, draw, erase, undo, navigate; write state
//   reload  <dataDir> <outDir> <state>   restart, reload directory, compare with state
//
// Prints "[check] PASS|FAIL ..." lines and finally "[phase] <name> PASS|FAIL".

import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;

public class LwAnnDemo {
    static Robot robot;
    static DrawingBoard board;
    static int failures = 0, checks = 0;
    static File outDir;

    // ------------------------------------------------------------------ utilities
    static void check(boolean ok, String what) {
        checks++;
        if (!ok) failures++;
        System.out.println("[check] " + (ok ? "PASS" : "FAIL") + " " + what);
        System.out.flush();
    }

    static <T> T onEdt(final Callable<T> c) throws Exception {
        final AtomicReference<T> r = new AtomicReference<T>();
        final AtomicReference<Exception> ex = new AtomicReference<Exception>();
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                try { r.set(c.call()); } catch (Exception e) { ex.set(e); }
            }
        });
        if (ex.get() != null) throw ex.get();
        return r.get();
    }

    /** Reflection access: DrawingBoard's LabelTools/PaintSurface are private inner classes. */
    static Object get(Object o, String name) {
        try {
            java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    static void sleep(int ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { } }

    static void settle() { robot.waitForIdle(); sleep(250); robot.waitForIdle(); }

    static Point screenPos(final Component c, final int dx, final int dy) throws Exception {
        return onEdt(new Callable<Point>() {
            public Point call() { Point p = c.getLocationOnScreen(); return new Point(p.x + dx, p.y + dy); }
        });
    }

    static void click(Point p, int button) {
        robot.mouseMove(p.x, p.y);
        sleep(80);
        robot.mousePress(button);
        sleep(60);
        robot.mouseRelease(button);
        settle();
    }

    static void clickCenter(final Component c) throws Exception {
        Dimension d = onEdt(new Callable<Dimension>() { public Dimension call() { return c.getSize(); } });
        click(screenPos(c, d.width / 2, d.height / 2), InputEvent.BUTTON1_MASK);
    }

    /** Drag on the paint surface along a polyline (surface coordinates). */
    static void drag(int button, int[][] pts) throws Exception {
        Point o = screenPos(((Component) get(board, "paintSurface")), 0, 0);
        robot.mouseMove(o.x + pts[0][0], o.y + pts[0][1]);
        sleep(100);
        robot.mousePress(button);
        sleep(80);
        for (int i = 1; i < pts.length; i++) {
            int x0 = pts[i - 1][0], y0 = pts[i - 1][1], x1 = pts[i][0], y1 = pts[i][1];
            int n = Math.max(1, (int) (Math.hypot(x1 - x0, y1 - y0) / 6));
            for (int k = 1; k <= n; k++) {
                robot.mouseMove(o.x + x0 + (x1 - x0) * k / n, o.y + y0 + (y1 - y0) * k / n);
                sleep(8);
            }
        }
        sleep(80);
        robot.mouseRelease(button);
        settle();
    }

    static void key(int code) { robot.keyPress(code); sleep(40); robot.keyRelease(code); settle(); }

    static void ctrlKey(int code) {
        robot.keyPress(KeyEvent.VK_CONTROL); sleep(40);
        robot.keyPress(code); sleep(40); robot.keyRelease(code); sleep(40);
        robot.keyRelease(KeyEvent.VK_CONTROL); settle();
    }

    static void typeLower(String s) {
        for (char ch : s.toCharArray()) {
            int code = KeyEvent.getExtendedKeyCodeForChar(ch);
            robot.keyPress(code); sleep(20); robot.keyRelease(code); sleep(20);
        }
    }

    static void screenshot(String name) throws Exception {
        settle();
        sleep(300);
        Rectangle r = onEdt(new Callable<Rectangle>() {
            public Rectangle call() { return new Rectangle(board.getLocationOnScreen(), board.getSize()); }
        });
        BufferedImage img = robot.createScreenCapture(r);
        File f = new File(outDir, name + ".png");
        ImageIO.write(img, "png", f);
        System.out.println("[shot] " + f.getAbsolutePath());
    }

    static <T extends Component> T find(Container root, Class<T> cls, String text) {
        for (Component c : root.getComponents()) {
            if (cls.isInstance(c)) {
                if (text == null) return cls.cast(c);
                String t = null;
                if (c instanceof AbstractButton) t = ((AbstractButton) c).getText();
                if (text.equals(t)) return cls.cast(c);
            }
            if (c instanceof Container) {
                T r = find((Container) c, cls, text);
                if (r != null) return r;
            }
            if (c instanceof JMenu) {
                for (Component mc : ((JMenu) c).getMenuComponents()) {
                    if (cls.isInstance(mc) && text != null && mc instanceof AbstractButton
                            && text.equals(((AbstractButton) mc).getText())) return cls.cast(mc);
                }
            }
        }
        return null;
    }

    static JDialog waitDialog(int timeoutMs) {
        long t0 = System.currentTimeMillis();
        while (System.currentTimeMillis() - t0 < timeoutMs) {
            for (Window w : Window.getWindows()) {
                if (w instanceof JDialog && w.isShowing()) return (JDialog) w;
            }
            sleep(100);
        }
        return null;
    }

    static int alphaPixels(BufferedImage img) {
        if (img == null) return -1;
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++)
            for (int x = 0; x < img.getWidth(); x++)
                if ((img.getRGB(x, y) >>> 24) != 0) n++;
        return n;
    }

    // ------------------------------------------------------------------ app actions
    static void startApp() throws Exception {
        Thread t = new Thread(new Runnable() { public void run() { Main.main(new String[0]); } });
        t.start();
        long t0 = System.currentTimeMillis();
        while (board == null && System.currentTimeMillis() - t0 < 20000) {
            for (Frame f : Frame.getFrames())
                if (f instanceof DrawingBoard && f.isShowing() && ((DrawingBoard) f).getJMenuBar() != null)
                    board = (DrawingBoard) f;
            sleep(200);
        }
        check(board != null, "lwAnn main window (DrawingBoard) is shown");
        if (board == null) finish("startup");
        settle();
        sleep(500);
    }

    static void loadDirectory(final File dir) throws Exception {
        JMenuBar mb = board.getJMenuBar();
        final JMenu file = mb.getMenu(0);
        screenshot("00_startup");
        for (int i = 0; i < 30 && mb.getHeight() == 0; i++) sleep(100);
        System.out.println("[info] menu bar showing=" + mb.isShowing() + " size=" + mb.getSize());
        if (mb.getHeight() == 0) {
            // Upstream race: DrawingBoard calls setJMenuBar() after setVisible(true) and never
            // revalidates, so the menu bar can stay 0x0 (invisible, File menu unreachable).
            // On a desktop a window-manager resize/move would trigger the layout; the frame is
            // not resizable, so we trigger it here the same way (validate) and report it.
            System.out.println("[info] UPSTREAM-BUG menu bar not laid out (0x0) -> harness calls validate() on the frame");
            onEdt(new Callable<Object>() { public Object call() { board.validate(); return null; } });
            settle();
            System.out.println("[info] menu bar after validate size=" + mb.getSize());
        }
        clickCenter(file);
        sleep(500);
        System.out.println("[info] File menu popup visible=" + file.isPopupMenuVisible());
        JMenuItem load = onEdt(new Callable<JMenuItem>() {
            public JMenuItem call() { return (JMenuItem) file.getMenuComponent(0); }
        });
        check("Load Directory".equals(load.getText()), "File menu has 'Load Directory'");
        clickCenter(load);
        JDialog dlg = waitDialog(10000);
        final JFileChooser fc = dlg == null ? null : find(dlg.getContentPane(), JFileChooser.class, null);
        check(fc != null, "clicking File > Load Directory opens a JFileChooser");
        if (fc == null) finish("load");
        onEdt(new Callable<Object>() {
            public Object call() {
                fc.setCurrentDirectory(dir.getParentFile());
                fc.setSelectedFile(dir);
                fc.approveSelection();
                return null;
            }
        });
        settle();
        sleep(800);
        settle();
    }

    static void addLabel(String name) throws Exception {
        JButton add = find(board.getContentPane(), JButton.class, "Add Label");
        clickCenter(add);
        JDialog dlg = waitDialog(10000);
        check(dlg != null, "'Add Label' opens the input dialog (" + name + ")");
        if (dlg == null) return;
        sleep(300);
        typeLower(name);
        key(KeyEvent.VK_ENTER);
        sleep(300);
        settle();
    }

    static void selectLabel(final int idx) throws Exception {
        final JList list = ((JList) get(get(board, "labelTools"), "list"));
        Point p = onEdt(new Callable<Point>() {
            public Point call() {
                Rectangle r = list.getCellBounds(idx, idx);
                Point s = list.getLocationOnScreen();
                return new Point(s.x + r.x + r.width / 2, s.y + r.y + r.height / 2);
            }
        });
        click(p, InputEvent.BUTTON1_MASK);
    }

    static File currentFile() throws Exception {
        return onEdt(new Callable<File>() { public File call() { return board.files.get(board.cur_file_idx); } });
    }

    /** Navigate with arrow keys until the scene image is `target`. */
    static boolean gotoFile(File target) throws Exception {
        for (int pass = 0; pass < 2; pass++) {
            int kc = pass == 0 ? KeyEvent.VK_RIGHT : KeyEvent.VK_LEFT;
            for (int i = 0; i < 20; i++) {
                if (currentFile().getAbsoluteFile().equals(target.getAbsoluteFile())) return true;
                int before = board.cur_file_idx;
                key(kc);
                sleep(200);
                if (board.cur_file_idx == before) break;
            }
        }
        return currentFile().getAbsoluteFile().equals(target.getAbsoluteFile());
    }

    static String sceneSummary() throws Exception {
        return onEdt(new Callable<String>() {
            public String call() {
                StringBuilder sb = new StringBuilder();
                for (LabelRegister l : board.curSceneData.labels) {
                    int pts = 0;
                    for (BrushSequence b : l.strokes) pts += b.points.size();
                    if (sb.length() > 0) sb.append(";");
                    sb.append(l.label).append(":strokes=").append(l.strokes.size())
                      .append(",points=").append(pts).append(",pixels=").append(alphaPixels(l.canvas));
                }
                return sb.toString();
            }
        });
    }

    static List<String> labelNames() throws Exception {
        return onEdt(new Callable<List<String>>() {
            public List<String> call() {
                List<String> r = new ArrayList<String>();
                for (LabelRegister l : board.curSceneData.labels) r.add(l.label);
                return r;
            }
        });
    }

    static List<String> listModelNames() throws Exception {
        return onEdt(new Callable<List<String>>() {
            public List<String> call() {
                List<String> r = new ArrayList<String>();
                for (int i = 0; i < ((DefaultListModel) get(get(board, "labelTools"), "listModel")).size(); i++) r.add(((DefaultListModel) get(get(board, "labelTools"), "listModel")).get(i).toString());
                return r;
            }
        });
    }

    static LabelRegister label(final String name) throws Exception {
        return onEdt(new Callable<LabelRegister>() {
            public LabelRegister call() {
                for (LabelRegister l : board.curSceneData.labels) if (l.label.equals(name)) return l;
                return null;
            }
        });
    }

    static int points(LabelRegister l) {
        int n = 0;
        for (BrushSequence b : l.strokes) n += b.points.size();
        return n;
    }

    static void finish(String phase) {
        System.out.println("[phase] " + phase + " " + (failures == 0 ? "PASS" : "FAIL")
                + " (" + (checks - failures) + "/" + checks + " checks passed)");
        System.out.flush();
        Runtime.getRuntime().halt(failures == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ phases
    static void mkdata(File dataDir) throws Exception {
        String[] scenes = { "scene_000/rgb.jpg", "scene_001/rgb.jpg", "scene_002/rgb.jpg",
                            "flat/view_a.jpg", "flat/view_b.jpg" };
        Random rnd = new Random(7);
        for (int s = 0; s < scenes.length; s++) {
            File f = new File(dataDir, scenes[s]);
            f.getParentFile().mkdirs();
            BufferedImage img = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setPaint(new GradientPaint(0, 0, new Color(200, 205, 215), 0, 240, new Color(150, 155, 165)));
            g.fillRect(0, 0, 640, 240);                       // wall
            g.setColor(new Color(160, 110, 70));
            g.fillRect(0, 240, 640, 240);                     // table
            for (int o = 0; o < 4; o++) {                     // "objects" on the table
                g.setColor(new Color(rnd.nextInt(200), rnd.nextInt(200), rnd.nextInt(200)));
                int x = 40 + o * 150 + rnd.nextInt(30), y = 200 + rnd.nextInt(60);
                if (o % 2 == 0) g.fillRoundRect(x, y, 90, 70 + rnd.nextInt(40), 15, 15);
                else g.fillOval(x, y, 80, 80);
            }
            g.setColor(Color.BLACK);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 22));
            g.drawString(scenes[s], 20, 40);
            g.dispose();
            ImageIO.write(img, "jpg", f);
            System.out.println("[mkdata] " + f + " " + f.length() + " bytes");
        }
    }

    static void annotate(File dataDir, File stateFile) throws Exception {
        startApp();
        loadDirectory(dataDir);
        int nFiles = onEdt(new Callable<Integer>() { public Integer call() { return board.files == null ? -1 : board.files.size(); } });
        check(nFiles == 5, "directory scan found all 5 jpg files recursively (found " + nFiles + ")");
        File s0 = new File(dataDir, "scene_000/rgb.jpg");
        check(gotoFile(s0), "right/left arrow navigation reaches scene_000/rgb.jpg");
        File dat0 = new File(s0.getParentFile(), "lwann_data.dat");
        check(dat0.exists(), "lwann_data.dat created next to the image on first visit");
        screenshot("01_loaded_scene_000");

        // label 1: mug
        addLabel("mug");
        check(labelNames().equals(Arrays.asList("mug")), "label 'mug' added to the scene model " + labelNames());
        check(listModelNames().equals(Arrays.asList("mug")), "label 'mug' shown in the list " + listModelNames());
        selectLabel(0);
        check(((LabelRegister) get(get(board, "paintSurface"), "currentLabel")) != null && "mug".equals(((LabelRegister) get(get(board, "paintSurface"), "currentLabel")).label),
                "clicking the list entry selects 'mug' for drawing");
        long m0 = dat0.lastModified();
        sleep(1100);
        drag(InputEvent.BUTTON1_MASK, new int[][] { {120, 330}, {200, 330}, {200, 400}, {120, 400}, {120, 340} });
        LabelRegister mug = label("mug");
        int mugPts = points(mug), mugPix = alphaPixels(mug.canvas);
        check(mug.strokes.size() == 1 && mugPts > 10 && mugPix > 1000,
                "left-drag drew one stroke for 'mug' (points=" + mugPts + ", pixels=" + mugPix + ")");
        check(dat0.lastModified() > m0, "lwann_data.dat rewritten on mouse release (auto-save)");

        // label 2: keyboard
        addLabel("keyboard");
        selectLabel(1);
        drag(InputEvent.BUTTON1_MASK, new int[][] { {500, 560}, {800, 560}, {800, 600}, {500, 600} });
        LabelRegister kb = label("keyboard");
        int kbPix1 = alphaPixels(kb.canvas), kbStrokes1 = kb.strokes.size();
        check(labelNames().equals(Arrays.asList("mug", "keyboard")) && kbStrokes1 == 1 && kbPix1 > 1000,
                "second label 'keyboard' drawn (pixels=" + kbPix1 + ")");
        screenshot("02_two_labels");

        // undo (ctrl+z) and redo (ctrl+y)
        drag(InputEvent.BUTTON1_MASK, new int[][] { {600, 200}, {900, 250} });
        int kbPix2 = alphaPixels(label("keyboard").canvas);
        check(label("keyboard").strokes.size() == 2 && kbPix2 > kbPix1, "extra 'keyboard' stroke added (pixels=" + kbPix2 + ")");
        ctrlKey(KeyEvent.VK_Z);
        int kbPix3 = alphaPixels(label("keyboard").canvas);
        check(label("keyboard").strokes.size() == 1 && kbPix3 == kbPix1,
                "ctrl+z removed the last stroke (strokes=" + label("keyboard").strokes.size() + ", pixels=" + kbPix3 + ")");
        ctrlKey(KeyEvent.VK_Y);
        int kbStrokesRedo = label("keyboard").strokes.size();
        System.out.println("[info] after ctrl+y the label has " + kbStrokesRedo
                + " stroke(s) (redo only pushes onto the UI stack, it does not restore the drawing)");

        // eraser: right-drag through the left edge of the mug box
        int before = points(label("mug"));
        drag(InputEvent.BUTTON3_MASK, new int[][] { {120, 320}, {120, 410} });
        int after = points(label("mug"));
        check(after < before, "right-drag eraser removed brush points from 'mug' (" + before + " -> " + after + ")");
        mugPts = after;
        mugPix = alphaPixels(label("mug").canvas);
        screenshot("03_after_undo_and_erase");

        // display toggles
        key(KeyEvent.VK_J);
        check(((Boolean) get(get(board, "paintSurface"), "fade_labels")), "'j' renders labels at 50% opacity");
        screenshot("04_fade_j");
        key(KeyEvent.VK_J);
        key(KeyEvent.VK_H);
        check(((Boolean) get(get(board, "paintSurface"), "hide_labels")), "'h' hides all labels");
        screenshot("05_hidden_h");
        key(KeyEvent.VK_H);
        check(!((Boolean) get(get(board, "paintSurface"), "hide_labels")), "'h' again shows the labels");

        // brush size: 'k' cycles 24 -> 48 -> 12 -> 24
        float b0 = DrawingBoard.BRUSH_SIZE;
        key(KeyEvent.VK_K);
        float b1 = DrawingBoard.BRUSH_SIZE;
        check(b0 == 24f && b1 == 48f, "'k' cycles the brush size (" + b0 + " -> " + b1 + ")");

        // scene 1: palette must be empty, add 'book' with the big brush
        File s1 = new File(dataDir, "scene_001/rgb.jpg");
        check(gotoFile(s1), "arrow keys move to scene_001");
        check(labelNames().isEmpty(), "label palette does not carry over to a new scene (as documented)");
        addLabel("book");
        selectLabel(0);
        drag(InputEvent.BUTTON1_MASK, new int[][] { {300, 300}, {450, 450} });
        LabelRegister book = label("book");
        float bw = book.strokes.get(0).brush_size;
        check(book != null && points(book) > 5 && bw == 48f, "'book' drawn on scene_001 with brush size " + bw);
        key(KeyEvent.VK_K); key(KeyEvent.VK_K);   // back to 24
        screenshot("06_scene_001_book");

        // flat directory: two images in the same folder share one lwann_data.dat
        File fa = new File(dataDir, "flat/view_a.jpg");
        check(gotoFile(fa), "arrow keys move to flat/view_a.jpg");
        addLabel("chair");
        selectLabel(0);
        drag(InputEvent.BUTTON1_MASK, new int[][] { {100, 100}, {300, 120} });

        // delete label: add 'tmp', delete it with the button
        addLabel("tmp");
        selectLabel(1);
        JButton del = find(board.getContentPane(), JButton.class, "Delete Label");
        clickCenter(del);
        check(labelNames().equals(Arrays.asList("chair")), "'Delete Label' removed 'tmp' " + labelNames());

        // back to scene 0 within the same session
        check(gotoFile(s0), "back to scene_000");
        check(labelNames().equals(Arrays.asList("mug", "keyboard")), "scene_000 labels restored when navigating back " + labelNames());
        screenshot("07_back_to_scene_000");

        Properties st = new Properties();
        st.setProperty("scene_000", sceneSummary());
        gotoFile(s1);
        st.setProperty("scene_001", sceneSummary());
        gotoFile(fa);
        st.setProperty("flat_a", sceneSummary());
        gotoFile(s0);
        for (String k : new TreeSet<String>(st.stringPropertyNames())) System.out.println("[state] " + k + " = " + st.getProperty(k));
        FileOutputStream fo = new FileOutputStream(stateFile);
        st.store(fo, "lwAnn state after annotate phase");
        fo.close();

        // close the window like a user (EXIT_ON_CLOSE); print the verdict first
        System.out.println("[phase] annotate " + (failures == 0 ? "PASS" : "FAIL")
                + " (" + (checks - failures) + "/" + checks + " checks passed)");
        System.out.flush();
        onEdt(new Callable<Object>() {
            public Object call() { board.dispatchEvent(new WindowEvent(board, WindowEvent.WINDOW_CLOSING)); return null; }
        });
        sleep(3000);
        Runtime.getRuntime().halt(failures == 0 ? 0 : 1);
    }

    static void reload(File dataDir, File stateFile) throws Exception {
        Properties st = new Properties();
        FileInputStream fi = new FileInputStream(stateFile);
        st.load(fi);
        fi.close();
        startApp();
        loadDirectory(dataDir);
        File s0 = new File(dataDir, "scene_000/rgb.jpg"), s1 = new File(dataDir, "scene_001/rgb.jpg");
        File fa = new File(dataDir, "flat/view_a.jpg"), fb = new File(dataDir, "flat/view_b.jpg");
        File s2 = new File(dataDir, "scene_002/rgb.jpg");

        check(gotoFile(s0), "reopened program reaches scene_000");
        String now0 = sceneSummary();
        System.out.println("[state] scene_000 now   = " + now0);
        check(now0.equals(st.getProperty("scene_000")), "scene_000 labels, strokes and label masks identical after restart");
        screenshot("08_restart_scene_000");

        check(gotoFile(s1), "reopened program reaches scene_001");
        String now1 = sceneSummary();
        System.out.println("[state] scene_001 now   = " + now1);
        check(now1.equals(st.getProperty("scene_001")), "scene_001 labels, strokes and label masks identical after restart");
        screenshot("09_restart_scene_001");

        check(gotoFile(s2), "reopened program reaches scene_002");
        check(labelNames().isEmpty(), "untouched scene_002 has no labels");

        check(gotoFile(fa), "reopened program reaches flat/view_a.jpg");
        String nowA = sceneSummary();
        check(nowA.equals(st.getProperty("flat_a")), "flat/view_a labels persisted " + labelNames());
        check(gotoFile(fb), "reaches flat/view_b.jpg");
        String nowB = sceneSummary();
        System.out.println("[info] flat/view_b.jpg (never annotated) shows: " + labelNames()
                + (nowB.equals(nowA) ? "  <- same data as view_a: one lwann_data.dat per directory" : ""));
        screenshot("10_flat_view_b");

        // per-label PNG masks dumped next to lwann_data.dat
        for (File d : new File[] { s0.getParentFile(), s1.getParentFile() }) {
            List<String> pngs = new ArrayList<String>();
            for (File f : d.listFiles()) if (f.getName().endsWith(".png")) pngs.add(f.getName());
            Collections.sort(pngs);
            check(!pngs.isEmpty(), "per-label mask PNGs dumped in " + d.getName() + ": " + pngs);
        }
        finish("reload");
    }

    public static void main(String[] args) throws Exception {
        String phase = args[0];
        File dataDir = new File(args[1]).getAbsoluteFile();
        if (phase.equals("mkdata")) { mkdata(dataDir); return; }
        outDir = new File(args[2]);
        outDir.mkdirs();
        File state = new File(args[3]);
        robot = new Robot();
        robot.setAutoWaitForIdle(false);
        try {
            if (phase.equals("annotate")) annotate(dataDir, state);
            else if (phase.equals("reload")) reload(dataDir, state);
            else throw new IllegalArgumentException(phase);
        } catch (Throwable t) {
            t.printStackTrace();
            check(false, "exception: " + t);
            finish(phase);
        }
    }
}
