package com.colorparade.batchrender;

import bitwig.obf.iok; // a colour
import bitwig.obf.dJH; // a mouse press, as a gesture receives it
import bitwig.obf.dJI; // a mouse release
import bitwig.obf.dJM; // a mouse move while a gesture is held
import bitwig.obf.dLB; // what Bitwig's text editor edits: the widget, the text, where, and what to do with it
import bitwig.obf.dLC; // Bitwig's text editor popup (as when renaming)
import bitwig.obf.dns; // a widget, as Bitwig types it
import bitwig.obf.dmO; // a callback before each display frame
import bitwig.obf.dpM; // a display frame
import bitwig.obf.dpN; // Bitwig's UI event loop
import bitwig.obf.drd; // a subscription to the display frames
import bitwig.obf.drv; // told when the UI scale around a widget changes
import bitwig.obf.drX; // a mouse gesture (press, drag, release)
import bitwig.obf.dve; // a widget
import bitwig.obf.duG; // a window
import bitwig.obf.eeY; // a theme colour
import bitwig.obf.eoV; // a set of held modifier keys
import bitwig.obf.eoW; // a mouse button
import bml.panels.ViewContext;
import com.bitwig.base.geom.DlD; // a rectangle (whole units)
import com.bitwig.graphics.Hpk; // a font
import com.bitwig.windowing_system.z2y; // told when a file dialog closes
import com.bitwig.windowing_system.WzZ; // a file dialog
import com.bitwig.windowing_system.RKg; // what a file dialog chooses (files, a folder)

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/**
 * The Render Queue panel: an overview of the queued jobs, each one's options a click away.
 *
 * Jobs come from right-clicking clips, a time selection or track headers (Add to Render Queue)
 * and from Export Audio. Here: tick, type, the job, its file name (typed, with wildcards), range,
 * FX, normalizing, solo and mute, status; reorder and remove. A click on a column's header sets
 * that column for every ticked job.
 *
 * Drawn by the mod (as Mix Map's panel is). While shown it checks the queue once per display
 * frame and repaints when something changed.
 *
 * Bitwig 6.1.7 (macOS) names.
 */
final class QueueWidget extends dve implements drv {
    private static final long PAD = 8;     // the spacing grid: 4 / 8 layout units throughout
    private static iok accent, onAccent, good, bad;

    private static void colours() {
        if (accent != null) return;
        try {
            accent = iok.cfM("#E8743B");   // Bitwig's orange, a touch softer
            onAccent = iok.cfM("#1B1B1B");
            good = iok.cfM("#5DBB63");
            bad = iok.cfM("#E05A5A");
        } catch (Throwable t) {
            Config.MOD.log("could not make the panel's colours", t);
        }
    }
    private static final long ROW = 22;
    private static final long BUTTON_PAD = 10;

    private ViewContext context;
    private drd frames;
    private boolean subscribing;
    private int seenVersion = -1;
    private String status = "";
    private long statusAt;
    private double scroll;
    private Job selected;           // the job the bottom pane previews
    private Job seenAdded;          // the last added job this panel has shown
    private boolean naming;         // the bottom pane shows the wildcards (building a file name)
    private double hoverX = -1, hoverY = -1; // the mouse over the panel (-1: away)
    private Job dragJob;            // a job being dragged to a new place in the queue
    private double dragY;
    private final List<double[]> rowSpans = new ArrayList<>(); // each job row's top and bottom, as painted
    private String tip;             // the tooltip under the mouse, painted last
    private double tipX, tipY;
    static volatile Job lastSelected; // the job the pane shows, for the keyboard actions
    static volatile Object lastWindow; // the window the panel was last painted in, for the add shortcut
    private Object openEditor;      // a text field of ours still open: a click in the panel keeps what's typed
    private boolean picking;        // the bottom pane shows the cue markers (picking a range)
    private double gridScroll;      // the track list's scroll
    private double[] gridArea;      // the track list's area (x, y, w, h, row height), for the mouse wheel

    /** What a press at a place does: filled in while painting. */
    private final List<Hit> hits = new ArrayList<>();

    private record Hit(double x, double y, double w, double h, Runnable action, int scrolls, Job job) { // scrolls: 0 none, 1 the list, 2 the tracks, 3 reorder, ±10+ a column edge
        Hit(double x, double y, double w, double h, Runnable action, int scrolls) {
            this(x, y, w, h, action, scrolls, null);
        }

        boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private QueueWidget() {
    }

    static QueueWidget create(ViewContext context) {
        QueueWidget widget = new QueueWidget();
        widget.context = context;
        widget.H_(); // Bitwig's initialisation
        return widget;
    }

    // ---------- Sizes: fills its place like a stock panel ----------

    @Override
    public com.bitwig.base.geom.tfK mL_() {
        return com.bitwig.base.geom.tfK.cfM(); // zero
    }

    @Override
    public com.bitwig.base.geom.tfK nj_() {
        return com.bitwig.base.geom.tfK.MRY(); // unbounded
    }

    @Override
    public dve MJ() {
        return this; // Bitwig's typed self
    }

    @Override
    public dns UZr() {
        return this; // Bitwig's typed self
    }

    // ---------- Display frames: repaint when the queue changes ----------

    private final dmO tick = new dmO() {
        @Override
        public void aboutToPaint(dpM frame) {
            onFrame();
        }
    };

    private void onFrame() {
        try {
            if (!shown()) {
                stopFrames();
                return;
            }
            boolean statusExpired = !status.isEmpty() && System.currentTimeMillis() - statusAt > 8000;
            if (RenderQueue.version() != seenVersion || statusExpired || RenderQueue.busy()) {
                if (statusExpired) status = "";
                jbi(); // repaint
            }
        } catch (Throwable failure) {
            stopFrames();
            Config.MOD.log("the Render Queue panel stopped updating", failure);
        }
    }

    private boolean shown() {
        return ZTl() && context.shown(); // attached to a window, and the view shown there
    }

    private void startFrames() {
        if (frames != null || subscribing) return;
        subscribing = true;
        dpN.TVZ().asyncExec(() -> { // after the current paint
            subscribing = false;
            if (frames == null && shown()) {
                frames = drd.cfM(tick, this); // this window's display frames
            }
        });
    }

    private void stopFrames() {
        if (frames != null) {
            frames.cfM(); // unsubscribes
            frames = null;
        }
    }

    @Override
    public void iy_() {
        stopFrames(); // disposed: the window closes or is rebuilt
        super.iy_();
    }

    /** The mouse moved over the panel (no button held): what's under it lights up. */
    @Override
    public void cfM(dJM move) {
        super.cfM(move);
        double x = move.hbP(), y = move.Grk();
        if (x != hoverX || y != hoverY) {
            hoverX = x;
            hoverY = y;
            jbi();
        }
    }

    /** The mouse left the panel. */
    @Override
    public void cfM(bitwig.obf.dJL exit) {
        super.cfM(exit);
        hoverX = -1;
        hoverY = -1;
        jbi();
    }

    /** The UI scale around it changed: repaint at the new scale. */
    @Override
    public void cfM(duG window) {
        jbi();
    }

    private double u(long units) {
        return eLY(units); // layout units, scaled with the UI
    }

    // ---------- Painting ----------

    @Override
    public void cfM(com.bitwig.graphics.SYo g) {
        startFrames();
        seenVersion = RenderQueue.version();
        hits.clear();
        gridArea = null;
        try {
            paintAll(g);
        } catch (Throwable failure) {
            Config.MOD.log("the Render Queue panel could not draw", failure);
        }
    }

    private final class Painter {
        final com.bitwig.graphics.SYo g;
        final Hpk font;
        final iok text;
        final double ascent;

        Painter(com.bitwig.graphics.SYo g) {
            this.g = g;
            this.font = kI_().cfM(MrC(), QueueWidget.this); // the widget's font (as a label's)
            this.text = e3y().cfM(QueueWidget.this);       // the theme's text colour
            this.ascent = font.cfM().cfM();                // the font's ascent
        }

        double width(String s) {
            return font.cfM(s).IwV(); // the text's advance
        }

        void rect(double x, double y, double w, double h, iok colour) {
            g.MRY(x, y, w, h);
            g.Hnt(colour);
            g.wGc(); // fill
        }

        void frame(double x, double y, double w, double h, iok colour) {
            g.MRY(x + 0.5, y + 0.5, Math.max(0, w - 1), Math.max(0, h - 1));
            g.Hnt(colour);
            g.IwV(1);
            g.hbP(); // stroke
        }

        void label(double x, double top, double h, String s, iok colour) {
            g.cfM(x, top + (h + ascent) / 2 - 1, s, colour);
        }

        boolean hovered(double x, double y, double w, double h) {
            return hoverX >= x && hoverX < x + w && hoverY >= y && hoverY < y + h;
        }

        /** A button: the one main action solid in the accent colour, the rest quiet outlines. */
        double button(double x, double y, String label, boolean strong, boolean enabled, Runnable action) {
            double w = width(label) + 2 * u(BUTTON_PAD), h = u(ROW);
            boolean over = enabled && hovered(x, y, w, h);
            if (strong && accent != null) {
                rect(x, y, w, h, enabled ? (over ? accent.cfM(0.85F) : accent) : text.cfM(0.10F));
                label(x + u(BUTTON_PAD), y, h, label, enabled ? onAccent : text.cfM(0.4F));
            } else {
                if (over) rect(x, y, w, h, text.cfM(0.08F));
                frame(x, y, w, h, text.cfM(enabled ? (over ? 0.40F : 0.22F) : 0.10F));
                label(x + u(BUTTON_PAD), y, h, label, enabled ? text.cfM(0.9F) : text.cfM(0.4F));
            }
            if (enabled) hits.add(new Hit(x, y, w, h, action, 0));
            return w;
        }

        /** A clickable cell: a faint box with its text, lighter under the mouse. */
        void cell(double x, double y, double w, double h, String s, iok colour, Runnable action) {
            boolean over = action != null && hovered(x, y, w, h);
            rect(x, y + 2, w, h - 4, text.cfM(over ? 0.12F : 0.045F));
            label(x + u(4), y, h, fit(this, s, w - u(8)), colour);
            if (action != null) hits.add(new Hit(x, y, w, h, action, 0));
        }

        /** A status pill: a coloured box with its word. */
        void pill(double x, double y, double w, double h, String s, iok fill, iok colour) {
            rect(x, y + u(4), w, h - u(8), fill);
            label(x + u(6), y, h, fit(this, s, w - u(12)), colour);
        }

        /** A small section heading. */
        void heading(double x, double y, double h, String s) {
            label(x, y, h, s.toUpperCase(Locale.ROOT), text.cfM(0.42F));
        }

        /** An (i) mark: its text shows while the mouse is over it. Returns its width. */
        double info(double x, double y, double h, String help) {
            double size = h - u(8);
            boolean over = hovered(x - u(2), y, size + u(4), h);
            frame(x, y + u(4), size, size, text.cfM(over ? 0.7F : 0.35F));
            label(x + (size - width("i")) / 2, y + u(4), size, "i", text.cfM(over ? 0.9F : 0.5F));
            if (over) {
                tip = help;
                tipX = x;
                tipY = y + h;
            }
            return size + u(6);
        }

        /** The tooltip, wrapped, in a box under (or above) its mark. */
        void paintTip(double w, double h) {
            if (tip == null) return;
            double maxW = Math.min(u(420), w - 2 * u(PAD));
            List<String> lines = new ArrayList<>();
            StringBuilder lineText = new StringBuilder();
            for (String word : tip.split(" ")) {
                String next = lineText.length() == 0 ? word : lineText + " " + word;
                if (width(next) > maxW - 2 * u(PAD) && lineText.length() > 0) {
                    lines.add(lineText.toString());
                    lineText = new StringBuilder(word);
                } else {
                    lineText = new StringBuilder(next);
                }
            }
            if (lineText.length() > 0) lines.add(lineText.toString());
            double lh = u(ROW - 4), bw = 0;
            for (String l : lines) bw = Math.max(bw, width(l));
            bw += 2 * u(PAD);
            double bh = lines.size() * lh + u(PAD);
            double x = Math.max(u(PAD), Math.min(tipX, w - bw - u(PAD)));
            double y = tipY + bh > h ? Math.max(0, tipY - bh - u(ROW)) : tipY;
            iok back = paneBackground != null ? paneBackground : text.cfM(0.0F);
            rect(x, y, bw, bh, back);
            rect(x, y, bw, bh, text.cfM(0.10F));
            frame(x, y, bw, bh, text.cfM(0.35F));
            for (int i = 0; i < lines.size(); i++) label(x + u(PAD), y + u(PAD) / 2 + i * lh, lh, lines.get(i), text.cfM(0.9F));
        }

        /** A checkbox: ticked ones filled in the accent colour, so on and off tell apart at a glance. */
        void check(double x, double y, double size, boolean on) {
            if (on && accent != null) {
                rect(x, y, size, size, accent);
                rect(x + size * 0.3, y + size * 0.3, size * 0.4, size * 0.4, onAccent != null ? onAccent : text);
            } else {
                frame(x, y, size, size, text.cfM(0.5F));
                if (on) rect(x + size * 0.25, y + size * 0.25, size * 0.5, size * 0.5, text);
            }
        }
    }

    private iok paneBackground;

    private void paintAll(com.bitwig.graphics.SYo g) {
        colours();
        try {
            lastWindow = context.window();
        } catch (Throwable ignored) {
            // none
        }
        tip = null;
        Painter p = new Painter(g);
        double w = Sxo(), h = yiX(); // width, height
        g.qoU(); // save
        g.cfM(p.font);
        eeY background = jl_().BAa().cfM("Grey 1"); // the theme's dark grey
        if (background != null) p.rect(0, 0, w, h, background.cfM(this));
        paneBackground = background == null ? null : background.cfM(this);
        double x = u(PAD), y = u(PAD);
        boolean running = RenderQueue.busy();
        int jobs = RenderQueue.jobs().size();
        x += p.button(x, y, running ? "Rendering..." : "Render (" + enabledCount() + ")", true, !running && jobs > 0, RenderQueue::renderAll) + u(6);
        x += p.button(x, y, "Clear", false, !running && jobs > 0, RenderQueue::clear) + u(6);
        x += p.button(x, y, "Clear all names", false, jobs > 0, () -> {
            for (Job j : RenderQueue.jobs()) j.pattern = null;
            say("every job is back to its default file names");
        }) + u(18);
        x += p.button(x, y, "Folder: " + PanelAdd.folderText(context.window()), false, true, this::chooseFolder) + u(18);
        if (status.isEmpty()) {
            x += p.info(x, y, u(ROW), "Add jobs by right-clicking clips, a time selection, cue markers or track headers > Add to Batch Render, or tick \"Add to Batch Render\" in Export Audio. Click a job to see its files and tracks below; click a cell to change it; drag a row by its grip to reorder. Keyboard: bind \"Render Batch\", \"Add Selection to Batch Render\", \"Remove Selected Batch Render Job\" and \"Tick All Batch Render Jobs\" in Settings > Shortcuts.") + u(4);
        }
        String line = status.isEmpty() ? "" : status;
        p.label(x, y, u(ROW), fit(p, line, w - x - u(PAD)), p.text.cfM(status.isEmpty() ? 0.45F : 0.9F));
        y += u(ROW) + u(PAD);
        p.rect(0, y, w, 1, p.text.cfM(0.12F));
        double paneH = Math.max(10 * u(ROW - 4) + u(PAD) * 2, (h - y) * 0.45); // the job's files, solos and mutes
        double tableBottom = Math.max(y + 1 + 3 * u(ROW), h - paneH);
        paintJobs(p, y + 1, w, tableBottom);
        paintPane(p, tableBottom, w, h - tableBottom, background == null ? null : background.cfM(this));
        p.paintTip(w, h);
        g.ucQ(); // restore
    }

    private static int enabledCount() {
        int n = 0;
        for (Job j : RenderQueue.jobs()) if (j.enabled) n++;
        return n;
    }

    // ---------- The table ----------

    private static final String[] NORM_SHORT = {"Off", "Peak", "True peak", "LUFS", "RMS"};

    private static String normText(int mode) {
        if (mode <= 0 || mode >= NORM_SHORT.length) return "Off";
        double target = Config.normalizeOptions(mode).target();
        return NORM_SHORT[mode] + " " + (target == Math.rint(target) ? Long.toString((long) target) : String.format(Locale.ROOT, "%.1f", target));
    }

    private static String mixText(Job job) {
        int s = job.soloed(), m = job.muted();
        if (s + m == 0) return "-";
        return (s > 0 ? "S" + s : "") + (s > 0 && m > 0 ? " " : "") + (m > 0 ? "M" + m : "");
    }

    private static String nameText(Job job) {
        return job.pattern == null || job.pattern.isBlank() ? "(Bitwig's names)" : job.pattern;
    }

    /** The ticked jobs, or all of them when none is ticked. */
    private static List<Job> targets() {
        List<Job> all = RenderQueue.jobs(), ticked = new ArrayList<>();
        for (Job j : all) if (j.enabled) ticked.add(j);
        return ticked.isEmpty() ? all : ticked;
    }

    private void paintJobs(Painter p, double top, double w, double h) {
        List<Job> jobs = RenderQueue.jobs();
        Job current = RenderQueue.current();
        double row = u(ROW) + u(4);
        double box = u(12);
        double bx = u(PAD);
        double gap = u(8);
        // fixed columns, right to left; the job's description takes what is left
        double buttonsW = u(22);
        double[] extra = Config.columnWidths(); // what the user dragged the columns to (layout units)
        double statusW = u(90) + u((long) extra[6]);
        double mixW = u(64) + u((long) extra[5]);
        double normW = Math.max(p.width("True peak -1.0"), u(80)) + u(8) + u((long) extra[4]);
        double fxW = p.width("Stems via master") + u(12) + u((long) extra[3]);
        double rangeW = p.width("bars 999-999") + u(70) + u((long) extra[2]);
        double typeW = p.width("Time selection") + u(4) + u((long) extra[0]);
        double colButtons = w - u(PAD) - buttonsW;
        double colStatus = colButtons - gap - statusW;
        double colMix = colStatus - gap - mixW;
        double formatW = p.width("WAV 24 + MP3") + u(12) + u((long) extra[7]);
        double colNorm = colMix - gap - normW;
        double colFormat = colNorm - gap - formatW;
        double colFx = colFormat - gap - fxW;
        double colRange = colFx - gap - rangeW;
        double colType = bx + box + gap;
        double colJob = colType + typeW + gap;
        double flexible = colRange - gap - colJob;
        double jobW = Math.max(u(80), flexible * Math.max(0.1, Math.min(0.85, 0.35 + extra[1] / 100.0)));
        double colName = colJob + jobW + gap;
        double nameW = Math.max(u(60), colRange - gap - colName);

        // header: tick all; a click on FX, Normalize, Solo/Mute or Name sets it for every ticked job
        double hy = top + u(2);
        boolean all = !jobs.isEmpty();
        for (Job j : jobs) all &= j.enabled;
        p.check(bx, hy + (row - box) / 2, box, all);
        if (!jobs.isEmpty()) hits.add(new Hit(bx - u(4), hy, box + u(8), row, RenderQueue::toggleAll, 0));
        iok head = p.text.cfM(0.5F);
        // column edges to drag: the left edge of each right-hand column, and the edges after Type and Job
        double[][] edges = {
            {colJob - gap / 2, 0, 1}, {colName - gap / 2, 1, 1}, {colRange - gap / 2, 2, -1}, {colFx - gap / 2, 3, -1},
            {colFormat - gap / 2, 7, -1}, {colNorm - gap / 2, 4, -1}, {colMix - gap / 2, 5, -1}, {colStatus - gap / 2, 6, -1}};
        for (double[] e : edges) {
            p.rect(e[0], hy + u(5), 1, row - u(10), p.text.cfM(0.18F));
            int col = (int) e[1];
            hits.add(new Hit(e[0] - u(5), hy, u(10), row, null, e[2] > 0 ? 10 + col : -(10 + col))); // 10+: grows right; -10-: grows left
        }
        p.label(colType, hy, row, "Type", head);
        p.label(colJob, hy, row, jobs.isEmpty() ? "Job" : "Job (" + jobs.size() + ")", head);
        header(p, colName, hy, nameW, row, "File name", () -> {
            List<Job> t = targets();
            if (t.isEmpty()) return;
            editText(t.get(0).pattern == null ? "" : t.get(0).pattern, colName, hy, nameW, row, s -> {
                for (Job j : t) j.pattern = s.isBlank() ? null : s.strip();
            });
        });
        p.label(colRange, hy, row, "Range", head);
        header(p, colFx, hy, fxW, row, "Output", () -> {
            List<Job> t = targets();
            if (t.isEmpty()) return;
            int next = nextOutput(t.get(0).fx);
            for (Job j : t) RenderQueue.setFx(j, next);
        });
        header(p, colFormat, hy, formatW, row, "Format", () -> { // every ticked job, and new jobs from now on
            List<Job> t = targets();
            int next = ((t.isEmpty() ? Config.defaultFormat() : t.get(0).format) + 1) % Formats.PRESETS.length;
            for (Job j : t) j.format = next;
            Config.setDefaultFormat(next);
            say("Format: " + Formats.PRESETS[next].label() + " for " + (t.isEmpty() ? "" : t.size() + (t.size() == 1 ? " job" : " jobs") + " and ") + "new jobs");
        });
        header(p, colNorm, hy, normW, row, "Normalize", () -> {
            List<Job> t = targets();
            if (t.isEmpty()) return;
            int next = (t.get(0).normalize + 1) % NORM_SHORT.length;
            for (Job j : t) j.normalize = next;
            RenderQueue.changed();
        });
        p.label(colMix, hy, row, "Solo/Mute", head);
        p.label(colStatus, hy, row, "Status", head);
        double listTop = hy + row;
        p.rect(0, listTop, w, 1, p.text.cfM(0.08F));

        double listHeight = h - listTop;
        double content = jobs.size() * row + u(PAD);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, content - listHeight)));
        hits.add(new Hit(0, listTop, w, listHeight, null, 1)); // dragging the list scrolls it (added first: cells win)
        rowSpans.clear();
        if (jobs.isEmpty()) {
            paintEmpty(p, colType, listTop + u(PAD), w, h);
            return;
        }
        for (int i = 0; i < jobs.size(); i++) {
            Job job = jobs.get(i);
            double y = listTop + u(PAD) / 2 + i * row - Math.round(scroll / row) * row; // scrolls a whole row at a time
            rowSpans.add(new double[] {y, y + row});
            if (y < listTop - 0.5 || y + row > h + 0.5) continue; // only whole rows: none under the header
            boolean over = p.hovered(0, y, w, row) && dragJob == null;
            if (job == current) {
                p.rect(0, y, w, row, p.text.cfM(0.16F));
            } else if (job == previewed()) {
                p.rect(0, y, w, row, p.text.cfM(0.11F));
                p.rect(0, y, u(3), row, accent != null ? accent : p.text.cfM(0.6F));
            } else if (over) {
                p.rect(0, y, w, row, p.text.cfM(0.06F));
            } else if (i % 2 == 1) {
                p.rect(0, y, w, row, p.text.cfM(0.025F));
            }
            if (job == dragJob) p.rect(0, y, w, row, p.text.cfM(0.08F));
            // the grip: drag a row by it to reorder
            double gx = u(1), gy = y + row / 2 - u(5);
            iok dots = p.text.cfM(over || job == dragJob ? 0.55F : 0.18F);
            for (int dy = 0; dy < 3; dy++) for (int dx = 0; dx < 2; dx++) p.rect(gx + dx * u(3), gy + dy * u(4), u(2), u(2), dots);
            hits.add(new Hit(0, y, bx - u(2), row, null, 3, job));
            p.check(bx, y + (row - box) / 2, box, job.enabled);
            hits.add(new Hit(bx - u(4), y, box + u(8), row, () -> RenderQueue.toggle(job), 0));
            iok colour = job.enabled ? p.text : p.text.cfM(0.45F);
            iok dim = job.enabled ? p.text.cfM(0.65F) : p.text.cfM(0.35F);

            hits.add(new Hit(colType, y, colName - gap - colType, row, () -> {
                selected = job;
                naming = false;
                picking = false;
                String shown = ShowJob.show(job); // select it in the arranger
                if (!shown.contains("nothing to select")) say(shown); // a quiet click when there is nothing to show
            }, 0));
            p.label(colType, y, row, fit(p, job.kind, typeW), dim);
            p.label(colJob, y, row, fit(p, job.project() + ": " + job.trackNames(), jobW), colour);
            double ny = y;
            p.cell(colName, y, nameW, row, nameText(job), job.pattern == null ? dim : colour,
                    () -> {
                        selected = job;
                        naming = true; // the wildcards show below while it's typed
                        picking = false;
                        RenderQueue.changed();
                        editText(job.pattern == null ? "" : job.pattern, colName, ny, nameW, row,
                                s -> job.pattern = s.isBlank() ? null : s.strip());
                    });
            double ry = y;
            String length = Bw.clock(job.seconds());
            p.cell(colRange, y, rangeW, row, job.rangeLabel() + (length.isEmpty() ? "" : "  \u00B7 " + length), colour, () -> {
                selected = job;
                naming = false;
                picking = true; // the cue markers show below while it's typed
                RenderQueue.changed();
                editText(job.rangeLabel(), colRange, ry, Math.max(rangeW, u(160)), row, typed -> {
                    Ranges.Range r = Ranges.parse(typed, Ranges.sections(job.document));
                    if (r == null) {
                        say("couldn't read \"" + typed + "\": type bars (9-17) or cue names (Intro, Intro - Drop)");
                        return;
                    }
                    job.setRange(r.from(), r.to(), r.name());
                    say("job " + job.number + ": " + job.rangeLabel());
                });
            });
            p.cell(colFx, y, fxW, row, Job.FX_LABELS[job.fx], colour, () -> RenderQueue.setFx(job, nextOutput(job.fx)));
            p.cell(colFormat, y, formatW, row, Formats.PRESETS[job.format].label(), colour, () -> {
                job.format = (job.format + 1) % Formats.PRESETS.length;
                RenderQueue.changed();
            });
            if (job.writesWav()) {
                boolean alsoOther = job.format >= 0 && job.format < Formats.PRESETS.length && Formats.PRESETS[job.format].mp3();
                String norm = normText(job.normalize) + (alsoOther && job.normalize != 0 ? " (WAV)" : ""); // the MP3 is left as rendered
                p.cell(colNorm, y, normW, row, norm, job.normalize == 0 ? dim : colour, () -> {
                    job.normalize = (job.normalize + 1) % NORM_SHORT.length;
                    RenderQueue.changed();
                });
            } else {
                p.cell(colNorm, y, normW, row, "- (WAV only)", dim, null);
            }
            boolean used = job.soloed() + job.muted() > 0;
            p.cell(colMix, y, mixW, row, mixText(job), used ? colour : dim, () -> { // edit them in the pane below
                selected = job;
                naming = false;
                RenderQueue.changed();
            });
            // the status as a pill: queued, rendering (moving stripe), done, failed
            String state = job == current ? "Rendering" : job.outcome.isEmpty() ? "Queued" : job.outcome.startsWith("failed") ? "Failed"
                    : job.outcome.equals("rendered") ? "Done" : job.outcome.substring(0, 1).toUpperCase(Locale.ROOT) + job.outcome.substring(1);
            iok fill = job == current && accent != null ? accent.cfM(0.30F)
                    : state.equals("Done") && good != null ? good.cfM(0.30F)
                    : state.equals("Failed") && bad != null ? bad.cfM(0.35F) : p.text.cfM(0.07F);
            double pw = Math.min(statusW, p.width(state) + u(14));
            p.pill(colStatus, y, pw, row, state, fill, state.equals("Queued") ? dim : p.text);
            if (job == current && accent != null) { // a stripe moving across while it renders
                double t = (System.currentTimeMillis() % 1200) / 1200.0;
                p.rect(colStatus + (pw - u(10)) * t, y + row - u(6), u(10), u(2), accent);
            }
            if (state.equals("Failed")) p.info(colStatus + pw + u(4), y, row, job.outcome);
            // remove: shown on the row under the mouse
            if (over || job == previewed()) {
                double bw = u(20);
                double xx = colButtons + buttonsW - bw;
                boolean onX = p.hovered(xx, y, bw, row);
                if (onX) p.rect(xx, y + 2, bw, row - 4, bad != null ? bad.cfM(0.35F) : p.text.cfM(0.15F));
                p.label(xx + (bw - p.width("\u00D7")) / 2, y, row, "\u00D7", p.text.cfM(onX ? 1F : 0.6F));
                hits.add(new Hit(xx, y, bw, row, () -> RenderQueue.remove(job), 0));
            }
        }
        if (dragJob != null) { // where it would land
            double at = dropLine(listTop + u(PAD) / 2);
            if (accent != null) p.rect(0, at - 1, w, 2, accent);
        }
    }

    /** The y between rows the dragged job would land at. */
    private double dropLine(double firstTop) {
        double line = firstTop;
        for (double[] r : rowSpans) {
            double mid = (r[0] + r[1]) / 2;
            if (dragY > mid) line = r[1];
        }
        return line;
    }

    /** Where the dragged job lands: the index among the other jobs. */
    private int dropIndex(Job job) {
        List<Job> jobs = RenderQueue.jobs();
        int index = 0;
        for (int i = 0; i < rowSpans.size() && i < jobs.size(); i++) {
            double mid = (rowSpans.get(i)[0] + rowSpans.get(i)[1]) / 2;
            if (dragY > mid && jobs.get(i) != job) index++;
        }
        return index;
    }

    /** An empty queue: how to add jobs. */
    private void paintEmpty(Painter p, double x, double y, double w, double h) {
        double line = u(ROW);
        p.label(x, y, line, "No jobs yet", p.text.cfM(0.85F));
        y += line + u(4);
        String[][] ways = {
            {"Clip", "Right-click clips > Add to Batch Render: one job per clip, with its own range"},
            {"Time", "Right-click a time selection > Add to Batch Render: one mix of the tracks it spans"},
            {"Cue", "Right-click a cue marker > Add to Batch Render: its section (or all sections)"},
            {"Track", "Right-click track headers > Add to Batch Render: those tracks as stems"},
            {"Export", "Or tick \"Add to Batch Render\" in Export Audio, then export as usual"},
        };
        for (String[] way : ways) {
            if (y + line > h) break;
            double tw = p.width("Export") + u(12);
            p.rect(x, y + u(3), tw, line - u(6), p.text.cfM(0.08F));
            p.label(x + u(6), y, line, way[0], p.text.cfM(0.6F));
            p.label(x + tw + u(10), y, line, fit(p, way[1], w - x - tw - u(20)), p.text.cfM(0.55F));
            y += line + u(2);
        }
    }

    private Job previewed() {
        Job shown = previewedJob();
        lastSelected = shown;
        return shown;
    }

    private Job previewedJob() {
        List<Job> jobs = RenderQueue.jobs();
        Job added = RenderQueue.lastAdded;
        if (added != seenAdded) { // a job was just added: show it
            seenAdded = added;
            if (added != null && jobs.contains(added)) {
                selected = added;
                naming = false;
                picking = false;
            }
        }
        if (selected != null && jobs.contains(selected)) return selected;
        if (selected != null) { // replaced by Update from selection: the job with its number
            for (Job j : jobs) {
                if (j.number == selected.number) {
                    selected = j;
                    return j;
                }
            }
        }
        Job current = RenderQueue.current();
        if (current != null && jobs.contains(current)) return current;
        return jobs.isEmpty() ? null : jobs.get(0);
    }

    /** The bottom pane: the files the chosen job will write, or the wildcards. */
    private void paintPane(Painter p, double top, double w, double h, iok bg) {
        if (h <= 0) return;
        if (bg != null) p.rect(0, top, w, h, bg);
        p.rect(0, top, w, 1, p.text.cfM(0.14F));
        hits.add(new Hit(0, top, w, h, null, 0)); // covers the rows under it
        double line = u(ROW - 4);
        double x0 = u(PAD), y = top + u(PAD) / 2;
        iok dim = p.text.cfM(0.5F);
        Job job = previewed();
        if (job == null) {
            p.label(x0, y, line, "Add a job to see its files, solos and mutes here.", dim);
            return;
        }
        // the job's line: what it is, then Show, Update from selection, and Wildcards / Done
        String nameKey = naming || picking ? "Done" : "Wildcards";
        double showW = p.width("Show in arranger") + u(16), updW = p.width("Update from selection") + u(16), wcW = p.width(nameKey) + u(16);
        double dupW = p.width("Duplicate") + u(16);
        double bx = w - x0 - showW - updW - wcW - u(12);
        double labelEnd = bx - dupW - u(6);
        p.cell(labelEnd, y, dupW, line, "Duplicate", p.text, () -> {
            Job copy = RenderQueue.duplicate(job);
            if (copy != null) {
                selected = copy;
                say("job " + copy.number + " is a copy of job " + job.number + ": change its Format (or anything) and both render");
            }
        });
        p.label(x0, y, line, fit(p, "Job " + job.number + ": " + job.kind + ", " + job.trackNames(), labelEnd - x0 - u(12)), p.text);
        p.cell(bx, y, showW, line, "Show in arranger", p.text, () -> say(ShowJob.show(job)));
        p.cell(bx + showW + u(6), y, updW, line, "Update from selection", p.text, () -> say(ShowJob.update(job, context.window())));
        p.cell(bx + showW + updW + u(12), y, wcW, line, nameKey, naming || picking ? p.text : p.text.cfM(0.8F), () -> {
            naming = !naming && !picking;
            picking = false;
            RenderQueue.changed();
        });
        y += line + u(6);
        double bottom = top + h - u(PAD) / 2;
        if (picking) {
            paintCues(p, job, x0, y, w, bottom, line, dim);
            return;
        }
        if (naming) {
            y = paintNameBuilder(p, job, x0, y, w, line, dim);
            p.heading(x0, y, line, "Wildcards");
            p.info(x0 + p.width("WILDCARDS") + u(8), y, line, "Click a wildcard to add it to the end of the file name, after the separator. The values are this job's first file's. A / in the name makes a sub-folder; empty wildcards leave no stray separators.");
            y += line;
            paintWildcards(p, job, x0, y, w, bottom, line, dim);
            return;
        }
        double split = Math.max(u(240), Math.min(w * 0.4, u(520)));
        p.rect(split - u(8), y, 1, bottom - y, p.text.cfM(0.12F));
        paintFiles(p, job, x0, y, split - u(16), bottom, line, dim);
        paintTracks(p, job, split, y, w - x0, bottom, line, bg, dim);
    }

    /**
     * The project's cue sections, to pick the job's range: a click takes that section; a click on
     * another then stretches it from the first to that one (Intro - Drop). Bars can be typed.
     */
    private void paintCues(Painter p, Job job, double x0, double y, double w, double bottom, double line, iok dim) {
        List<Ranges.Section> sections;
        try {
            sections = Ranges.sections(job.document);
        } catch (Throwable t) {
            sections = List.of();
        }
        String help = sections.isEmpty() ? "This project has no cue markers. Type bars in the field (9-17)."
                : "Tick the sections the range covers: it runs from the start of the first ticked one to the end of the last, "
                + "everything in between included (tick Intro and Chorus: Intro to the end of Chorus). Or type bars (9-17) or cue names (Intro - Chorus).";
        p.heading(x0, y, line, "Range");
        double hx = x0 + p.width("RANGE") + u(8);
        hx += p.info(hx, y, line, help + " The tail from Settings is added after the end.");
        p.label(hx + u(4), y, line, fit(p, job.rangeLabel() + (job.rangeName != null ? "  (" + job.rangeText() + ")" : ""), w - hx - x0), p.text.cfM(0.75F));
        y += line + u(4);
        // which sections the range covers now
        int first = -1, last = -1;
        for (int i = 0; i < sections.size(); i++) {
            Ranges.Section sec = sections.get(i);
            if (sec.from() >= job.rangeFrom - 1e-6 && sec.to() <= job.rangeTo + 1e-6) {
                if (first < 0) first = i;
                last = i;
            }
        }
        double box = line - u(8);
        double cx = x0, cy = y;
        for (int i = 0; i < sections.size(); i++) {
            Ranges.Section sec = sections.get(i);
            String label = sec.name() + "  " + PanelAdd.bar(sec.from()) + "-" + PanelAdd.bar(sec.to());
            double cw = box + u(8) + p.width(label) + u(16);
            if (cx + cw > w - x0 && cx > x0) {
                cx = x0;
                cy += line + u(4);
            }
            if (cy + line > bottom) break;
            boolean on = first >= 0 && i >= first && i <= last;
            boolean over = p.hovered(cx, cy, cw, line);
            p.rect(cx, cy, cw, line, on && accent != null ? accent.cfM(over ? 0.45F : 0.30F) : p.text.cfM(over ? 0.12F : 0.06F));
            p.check(cx + u(6), cy + (line - box) / 2, box, on);
            p.label(cx + box + u(12), cy, line, label, on ? p.text : dim);
            int index = i, f = first, l = last;
            List<Ranges.Section> all = sections;
            hits.add(new Hit(cx, cy, cw, line, () -> {
                int a = f, b = l;
                if (a < 0) { // nothing ticked yet: just this one
                    a = index;
                    b = index;
                } else if (index < a) {
                    a = index;                       // ticking before: the range starts there
                } else if (index > b) {
                    b = index;                       // ticking after: the range ends there
                } else if (a == b) {
                    return;                          // the only one ticked stays
                } else if (index == a) {
                    a++;                             // unticking the first: starts at the next
                } else {
                    b = index - 1;                   // unticking the last, or one in the middle: ends before it
                }
                Ranges.Range r = Ranges.span(all.get(a), all.get(b));
                job.setRange(r.from(), r.to(), r.name());
                say("job " + job.number + ": " + job.rangeLabel() + " (" + job.rangeText() + ")");
            }, 0));
            cx += cw + u(6);
        }
    }

    /** The wildcards with their values for the job; a click adds one to its file name. */
    private void paintWildcards(Painter p, Job job, double x0, double y, double w, double bottom, double line, iok dim) {
        FileNames.Values v;
        try {
            v = job.values(0, java.time.LocalDateTime.now());
        } catch (Throwable t) {
            v = null;
        }
        List<String[]> items = new ArrayList<>();
        for (String[] wc : FileNames.WILDCARDS) {
            String value = v == null ? "" : wc[0].equals("$$") ? "$" : FileNames.expand(wc[0], v);
            items.add(new String[] {wc[0], value});
        }
        double keyW = p.width("$tracknumber") + u(8);
        double colW = keyW + u(150);
        // as many columns as fit, in order down each; scrolls (wheel or drag) when they don't all fit
        int cols = Math.max(1, (int) ((w - x0 + u(8)) / (colW + u(8))));
        int rows = (items.size() + cols - 1) / cols;
        double rowH = line + u(2);
        double visible = bottom - y;
        double content = rows * rowH;
        gridScroll = Math.max(0, Math.min(gridScroll, Math.max(0, content - visible)));
        gridArea = new double[] {x0, y, w - x0, visible, rowH};
        hits.add(new Hit(x0, y, w - x0, visible, null, 2));
        for (int i = 0; i < items.size(); i++) {
            int col = i / rows, r = i % rows;
            double cx = x0 + col * (colW + u(8));
            double cy = y + r * rowH - gridScroll;
            if (cy < y - 0.5 || cy + line > bottom + 0.5) continue;
            String key = items.get(i)[0];
            int custom = key.startsWith("$custom") ? key.charAt(key.length() - 1) - '1' : -1;
            double addW = custom >= 0 ? keyW + u(4) : colW; // a custom one: its text is a field of its own
            p.cell(cx, cy, addW, line, "", p.text, () -> {
                job.pattern = Wildcards.append(job.pattern, key, Config.separator());
                RenderQueue.changed();
            });
            p.label(cx + u(4), cy, line, key, p.text);
            if (custom >= 0) {
                String text = FileNames.CUSTOM[custom];
                double fx = cx + addW + u(2), fw = colW - addW - u(2), fy = cy;
                p.cell(fx, cy, fw, line, text.isEmpty() ? "click to type its text" : text, text.isEmpty() ? dim : p.text, () ->
                        editText(text, fx, fy, Math.max(fw, u(160)), line, typed -> {
                            Config.setCustom(custom, typed);
                            say("$custom" + (custom + 1) + " is now \"" + typed + "\"");
                        }));
            } else {
                p.label(cx + u(4) + keyW, cy, line, fit(p, items.get(i)[1], colW - keyW - u(8)), dim);
            }
        }
        if (content > visible) {
            double barH = Math.max(u(14), visible * visible / content);
            double barY = y + (visible - barH) * gridScroll / (content - visible);
            p.rect(w - u(4), barY, u(4), barH, p.text.cfM(0.35F));
        }
    }

    /** The files the job will write, with every wildcard filled in. */
    private void paintFiles(Painter p, Job job, double x0, double y, double x1, double bottom, double line, iok dim) {
        String[] files;
        try {
            files = job.preview();
        } catch (Throwable t) {
            p.label(x0, y, line, fit(p, "Could not work out the names: " + t, x1 - x0), dim);
            return;
        }
        java.io.File folder = files.length == 0 ? null : new java.io.File(files[0]).getParentFile();
        String home = System.getProperty("user.home");
        String where = folder == null ? "" : folder.getPath().replace(home, "~");
        p.heading(x0, y, line, "Files");
        double fx = x0 + p.width("FILES") + u(10);
        String length = Bw.clock(job.seconds());
        boolean twoFormats = job.format >= 0 && job.format < Formats.PRESETS.length && Formats.PRESETS[job.format].mp3() && Formats.PRESETS[job.format].wav();
        p.label(fx, y, line, fit(p, files.length + (files.length == 1 ? " file" : " files") + (twoFormats ? " (each as WAV and MP3)" : "") + (length.isEmpty() ? "" : ", " + length + (files.length == 1 ? "" : " each"))
                + " (tail included), to " + where, x1 - fx), dim);
        y += line;
        int rows = Math.max(1, (int) ((bottom - y) / line));
        for (int i = 0; i < files.length; i++) {
            if (i == rows - 1 && files.length > rows) {
                p.label(x0, y + i * line, line, "... and " + (files.length - i) + " more", dim);
                break;
            }
            String f = files[i];
            String shown = folder != null && f.startsWith(folder.getPath() + java.io.File.separator)
                    ? f.substring(folder.getPath().length() + 1) : f.replace(home, "~");
            p.label(x0, y + i * line, line, fit(p, shown, x1 - x0), p.text);
        }
    }

    private static final String[][] SEPARATORS = {
        {"None", ""}, {"Space", " "}, {"' - '", " - "}, {"_", "_"}, {"-", "-"}, {".", "."}, {"/ folder", "/"},
    };

    /**
     * Above the wildcards: the separator put between wildcards as they're added (one chosen at a time,
     * or Custom to type one), Undo last and Clear, then the name so far and the file it gives.
     */
    private double paintNameBuilder(Painter p, Job job, double x0, double y, double w, double line, iok dim) {
        String sep = Config.separator();
        double x = x0;
        p.heading(x, y, line, "Separator");
        x += p.width("SEPARATOR") + u(10);
        boolean preset = false;
        for (String[] s : SEPARATORS) {
            boolean on = s[1].equals(sep);
            preset |= on;
            double cw = p.width(s[0]) + u(14);
            p.rect(x, y + 1, cw, line - 2, p.text.cfM(on ? 0.30F : 0.06F));
            p.label(x + u(7), y, line, s[0], on ? p.text : dim);
            hits.add(new Hit(x, y, cw, line, () -> {
                Config.setSeparator(s[1]);
                RenderQueue.changed();
            }, 0));
            x += cw + u(3);
        }
        String customLabel = preset ? "Custom..." : "Custom: '" + sep + "'";
        double cw = p.width(customLabel) + u(14);
        double cx = x, cy = y;
        p.rect(x, y + 1, cw, line - 2, p.text.cfM(preset ? 0.06F : 0.30F));
        p.label(x + u(7), y, line, customLabel, preset ? dim : p.text);
        hits.add(new Hit(x, y, cw, line, () -> editText(sep, cx, cy, Math.max(cw, u(80)), line, typed -> {
            Config.setSeparator(typed);
            RenderQueue.changed();
        }), 0));
        double undoW = p.width("Undo last") + u(16), clearW = p.width("Clear name") + u(16), allW = p.width("Apply to all jobs") + u(16);
        double rx = w - x0 - undoW - clearW - allW - u(12);
        if (rx > x + cw + u(8)) {
            p.cell(rx + undoW + clearW + u(12), y, allW, line, "Apply to all jobs", p.text, () -> {
                int n = 0;
                for (Job j : RenderQueue.jobs()) {
                    if (j != job) {
                        j.pattern = job.pattern;
                        n++;
                    }
                }
                say(n == 0 ? "there are no other jobs" : "job " + job.number + "'s file name now on " + n + (n == 1 ? " other job" : " other jobs")
                        + (job.pattern == null ? " (default names)" : ": " + job.pattern));
            });
            p.cell(rx, y, undoW, line, "Undo last", p.text, () -> {
                job.pattern = Wildcards.undoLast(job.pattern, Config.separator());
                RenderQueue.changed();
            });
            p.cell(rx + undoW + u(6), y, clearW, line, "Clear name", p.text, () -> {
                job.pattern = null;
                RenderQueue.changed();
            });
        }
        y += line + u(2);
        String name = job.pattern == null || job.pattern.isBlank() ? "(Bitwig's names)" : job.pattern;
        double nx = x0 + p.width("Separator") + u(8);
        p.heading(x0, y, line, "Name");
        p.label(nx, y, line, fit(p, name, w - nx - x0), p.text);
        String[] files;
        try {
            files = job.preview();
        } catch (Throwable t) {
            files = new String[0];
        }
        // every file it gives, two to a line (the stems and the mix)
        double colW = (w - nx - x0) / 2;
        int shown = Math.min(files.length, 6);
        for (int i = 0; i < shown; i++) {
            if (i % 2 == 0) y += line;
            String f = new java.io.File(files[i]).getName();
            if (i == shown - 1 && files.length > shown) f = "... and " + (files.length - i) + " more";
            p.label(nx + (i % 2) * colW, y, line, fit(p, "-> " + f, colW - u(10)), p.text.cfM(0.75F));
        }
        if (files.length > 0) p.label(x0, y - (Math.max(0, (shown - 1) / 2)) * line, line, "FILES", p.text.cfM(0.42F));
        return y + line + u(4);
    }

    /** The Output column's next choice: Mix, Stems via master, Stems, Dry stems. */
    static int nextOutput(int fx) {
        for (int i = 0; i < Job.FX_ORDER.length; i++) {
            if (Job.FX_ORDER[i] == fx) return Job.FX_ORDER[(i + 1) % Job.FX_ORDER.length];
        }
        return Job.FX_MIX;
    }

    private static final String[][] OUTPUTS = {
        {"3", "Mix", "One file: the master, with the soloed tracks playing (none soloed: everything) and the muted ones silent."},
        {"2", "Stems via master", "A file per soloed track, each soloed through its groups, returns and the master, so the stems add up to the mix."},
        {"1", "Stems", "A file per soloed track, from its own output, with its own effects."},
        {"0", "Dry stems", "A file per soloed track, from its own output, before its effects."},
    };

    /**
     * The job's tracks, laid out like the arranger, with one S / M list: for the mix, what plays;
     * for stems, which tracks get a file. On top: the output, and whether the master's devices
     * are on. Scrolls with the mouse wheel or by dragging.
     */
    private void paintTracks(Painter p, Job job, double x0, double y, double x1, double bottom, double line, iok bg, iok dim) {
        Object master;
        List<Object> tracks = new ArrayList<>();
        try {
            master = Bw.master(job.document);
            for (Object t : Bw.allTracks(job.document)) {
                if (t != master) tracks.add(t);
            }
        } catch (Throwable t) {
            p.label(x0, y, line, "Could not list the project's tracks.", dim);
            return;
        }
        boolean mix = job.fx == Job.FX_MIX;
        // the output
        double x = x0;
        p.heading(x, y, line, "Output");
        x += p.width("OUTPUT") + u(8);
        for (String[] o : OUTPUTS) {
            int fx = Integer.parseInt(o[0]);
            double cw = p.width(o[1]) + u(16);
            if (x + cw > x1) break;
            boolean on = job.fx == fx;
            boolean over = p.hovered(x, y, cw, line);
            p.rect(x, y + 1, cw, line - 2, on && accent != null ? accent.cfM(0.35F) : p.text.cfM(over ? 0.12F : 0.05F));
            p.label(x + u(8), y, line, o[1], on ? p.text : dim);
            hits.add(new Hit(x, y, cw, line, () -> RenderQueue.setFx(job, fx), 0));
            if (over) {
                tip = o[2];
                tipX = x;
                tipY = y + line;
            }
            x += cw + u(4);
        }
        y += line + u(6);
        // the master's devices: on whatever goes through the master (the mix, stems via master)
        boolean throughMaster = mix || job.fx == Job.FX_BUS || job.extraMix;
        double box = line - u(4);
        p.check(x0, y + (line - box) / 2, box, job.masterFx && throughMaster);
        p.label(x0 + box + u(8), y, line, "Include master FX", throughMaster ? p.text : dim);
        if (throughMaster) {
            hits.add(new Hit(x0, y, box + u(12) + p.width("Include master FX"), line, () -> {
                job.masterFx = !job.masterFx;
                RenderQueue.changed();
            }, 0));
        }
        double ix = x0 + box + u(14) + p.width("Include master FX");
        ix += p.info(ix, y, line, "On: the master's devices and fader, as you hear it. Off: the master before its own devices (no master limiter or EQ), groups and returns still on." + (throughMaster ? "" : " Stems taken from their own outputs don't go through the master."));
        if (job.extraMix) {
            p.label(ix + u(8), y, line, "+ the mix, as ticked in Export Audio", dim);
            double dw = p.width("Drop it") + u(14);
            double dx = ix + u(16) + p.width("+ the mix, as ticked in Export Audio");
            if (dx + dw < x1) p.cell(dx, y, dw, line, "Drop it", p.text, () -> {
                job.extraMix = false;
                RenderQueue.changed();
            });
        }
        y += line + u(6);
        java.util.Set<Object> effects = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        effects.addAll(Bw.effectTracks(job.document));
        // warnings: things that would be counted twice
        if (job.fx == Job.FX_BUS) {
            int doubled = 0;
            for (Object t : effects) if (job.renders(t)) doubled++;
            if (doubled > 0) {
                p.rect(x0, y, x1 - x0, line, bad != null ? bad.cfM(0.18F) : p.text.cfM(0.10F));
                p.label(x0 + u(6), y, line, fit(p, "Stems via master already include the returns: the " + doubled
                        + (doubled == 1 ? " soloed FX track counts" : " soloed FX tracks count") + " them twice.", x1 - x0 - u(12)), p.text);
                y += line + u(4);
            }
        }
        if (!mix) {
            int inside = 0;
            String example = null;
            for (Object t : tracks) {
                if (!job.renders(t)) continue;
                for (Object g : Bw.groupTracks(t)) {
                    if (job.renders(g)) {
                        inside++;
                        if (example == null) example = Bw.trackName(t) + " is inside " + Bw.trackName(g);
                        break;
                    }
                }
            }
            if (inside > 0) {
                p.rect(x0, y, x1 - x0, line, bad != null ? bad.cfM(0.18F) : p.text.cfM(0.10F));
                p.label(x0 + u(6), y, line, fit(p, inside + (inside == 1 ? " soloed track is" : " soloed tracks are")
                        + " inside a soloed group (" + example + "): the group's stem already has them.", x1 - x0 - u(12)), p.text);
                y += line + u(4);
            }
        }
        // the list's header
        double rowH = line + u(2);
        double sX = x0, mX = sX + box + u(3), nameX = mX + box + u(12);
        double offW = p.width("All off") + u(16), curW = p.width("Current mixer") + u(16);
        double bx = x1 - offW - curW - u(6);
        String what = mix ? "Plays in the mix" : "Gets a file";
        p.heading(x0, y, line, mix ? "Solo / Mute" : "Solo = export");
        double sx = x0 + p.width(mix ? "SOLO / MUTE" : "SOLO = EXPORT") + u(8);
        sx += p.info(sx, y, line, mix ? "S: plays in the mix (none soloed: everything plays). M: silent. They start as the mixer was when the job was added."
                : "S: this track gets a file of its own. M doesn't apply to stems.") + u(4);
        String[] keys = {"All tracks", "Returns", "None"};
        for (String key : keys) {
            double kw = p.width(key) + u(14);
            if (sx + kw > bx - u(8)) break;
            List<Object> all = tracks;
            p.cell(sx, y, kw, line, key, p.text, () -> {
                switch (key) {
                    case "All tracks" -> {
                        for (Object t : all) if (!effects.contains(t)) job.setSolo(t, true);
                    }
                    case "Returns" -> {
                        boolean allOn = true;
                        for (Object t : effects) allOn &= job.solo(t);
                        for (Object t : effects) job.setSolo(t, !allOn);
                    }
                    default -> {
                        for (Object t : all) job.setSolo(t, false);
                    }
                }
                RenderQueue.changed();
            });
            sx += kw + u(4);
        }
        p.cell(bx, y, offW, line, "All off", p.text, () -> {
            job.clearMix();
            RenderQueue.changed();
        });
        p.cell(bx + offW + u(6), y, curW, line, "Current mixer", p.text, () -> {
            job.takeCurrentMix();
            RenderQueue.changed();
        });
        y += line + u(4);
        if (tracks.isEmpty()) {
            p.label(x0, y, line, "This project has no tracks.", dim);
            return;
        }
        if (!mix) { // the line stays, so soloing the first track doesn't move the list under the mouse
            int n = job.soloed();
            p.label(x0, y, line, n == 0 ? "Solo the tracks to export (S), or set Output to Mix."
                    : n + (n == 1 ? " track soloed: one file" : " tracks soloed: one file each"), n == 0 ? p.text.cfM(0.75F) : dim);
            y += line + u(2);
        }
        double visible = bottom - y;
        double content = tracks.size() * rowH;
        gridScroll = Math.max(0, Math.min(gridScroll, Math.max(0, content - visible)));
        gridArea = new double[] {x0, y, x1 - x0, visible, rowH};
        hits.add(new Hit(x0, y, x1 - x0, visible, null, 2)); // dragging scrolls the list (cells win)
        for (int i = 0; i < tracks.size(); i++) {
            Object t = tracks.get(i);
            double cy = y + i * rowH - gridScroll;
            if (cy < y - 0.5 || cy + rowH > bottom + 0.5) continue;
            if (p.hovered(x0, cy, x1 - x0, rowH)) p.rect(x0, cy, x1 - x0 - u(6), rowH, p.text.cfM(0.05F));
            else if (i % 2 == 1) p.rect(x0, cy, x1 - x0 - u(6), rowH, p.text.cfM(0.025F));
            boolean s = job.solo(t), m = job.mute(t);
            toggleBox(p, sX, cy + u(3), box, "S", s, bg, () -> {
                job.setSolo(t, !job.solo(t));
                RenderQueue.changed();
            });
            if (mix) {
                toggleBox(p, mX, cy + u(3), box, "M", m, bg, () -> {
                    job.setMute(t, !job.mute(t));
                    RenderQueue.changed();
                });
            } else {
                p.frame(mX, cy + u(3), box, box, p.text.cfM(0.08F)); // M: not for stems
            }
            String name = Bw.trackName(t);
            double indent = depth(t) * u(14);
            double nx = nameX + indent;
            if (effects.contains(t)) { // a return: tagged, as the arranger sets them apart
                double tw = p.width("FX") + u(8);
                p.rect(nx, cy + u(3), tw, box, p.text.cfM(0.14F));
                p.label(nx + u(4), cy + u(1), box + u(4), "FX", dim);
                nx += tw + u(6);
            }
            boolean playing = mix ? !m && (s || job.soloed() == 0) : s;
            p.label(nx, cy, rowH, fit(p, name.isEmpty() ? "?" : name, x1 - nx - u(10)), playing ? p.text : dim);
        }
        if (content > visible) {
            double barH = Math.max(u(14), visible * visible / content);
            double barY = y + (visible - barH) * gridScroll / (content - visible);
            p.rect(x1 - u(4), barY, u(4), barH, p.text.cfM(0.35F));
        }
    }

    /** How many groups a track is inside, for the indent. */
    private static int depth(Object track) {
        return Math.min(Bw.groupTracks(track).size(), 8);
    }

    private void toggleBox(Painter p, double x, double y, double size, String letter, boolean on, iok bg, Runnable action) {
        p.rect(x, y, size, size, p.text.cfM(on ? 0.75F : 0.08F));
        p.label(x + (size - p.width(letter)) / 2, y, size, letter, on && bg != null ? bg : p.text.cfM(0.55F));
        hits.add(new Hit(x, y, size, size, action, 0));
    }

    /** A clickable column header. */
    /** A column heading that sets the column for every ticked job: it lights up and says so under the mouse. */
    private void header(Painter p, double x, double y, double w, double h, String s, Runnable action) {
        boolean over = p.hovered(x - u(4), y, w, h);
        if (over) {
            p.rect(x - u(4), y + u(3), Math.min(w, p.width(s) + u(10)), h - u(6), p.text.cfM(0.10F));
            tip = "Click to set " + s.toLowerCase(Locale.ROOT) + " for every ticked job"
                    + (s.equals("Format") ? " (and for new jobs)" : "") + ", from the first one's.";
            tipX = x;
            tipY = y + h;
        }
        p.label(x, y, h, fit(p, s, w), p.text.cfM(over ? 0.95F : 0.7F));
        hits.add(new Hit(x, y, w, h, action, 0));
    }

    private static String fit(Painter p, String s, double max) {
        if (p.width(s) <= max) return s;
        String t = s;
        while (t.length() > 1 && p.width(t + "...") > max) t = t.substring(0, t.length() - 1);
        return t + "...";
    }

    // ---------- Text: Bitwig's own editor, over the cell ----------

    /** Opens Bitwig's text editor (as for renaming) over a cell; {@code commit} gets the text typed. */
    private void editText(String initial, double x, double y, double w, double h, Consumer<String> commit) {
        try {
            dLC.cfM(new dLB() { // Bitwig's text editor popup
                @Override
                public dve cfM() {
                    return QueueWidget.this; // the widget it edits over
                }

                @Override
                public CompletionStage MRY() {
                    return CompletableFuture.completedStage(initial); // the text to start with
                }

                @Override
                public void cfM(String text) { // what was typed
                    openEditor = null;
                    try {
                        commit.accept(text == null ? "" : text);
                    } catch (Throwable t) {
                        Config.MOD.log("could not take the typed name", t);
                    }
                    RenderQueue.changed();
                }

                @Override
                public DlD Hnt() {
                    return new DlD(Math.round(x), Math.round(y), Math.round(w), Math.round(h)); // where, in the widget
                }
            });
            try {
                Object top = jg_().FCz(); // the window's top popup: the field just opened
                openEditor = top instanceof dLC ? top : null;
                if (openEditor == null) Config.MOD.log("text field: the top popup is " + (top == null ? "none" : top.getClass().getName()));
            } catch (Throwable t) {
                openEditor = null;
            }
        } catch (Throwable t) {
            Config.MOD.log("could not open the text editor", t);
            say("could not open the text editor (see the log)");
        }
    }

    /**
     * Keeps what's typed in an open field of ours when something else in the panel is clicked
     * (Bitwig's field would drop it): takes the text as if Enter was pressed.
     */
    private void commitOpenEditor() {
        Object editor = openEditor;
        openEditor = null;
        if (!(editor instanceof dLC field)) return;
        try {
            for (java.lang.reflect.Field f : dLC.class.getDeclaredFields()) {
                if (f.getType() == boolean.class && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    f.setBoolean(field, false); // not cancelled
                }
            }
            field.gfw(); // take the text and close
        } catch (Throwable t) {
            Config.MOD.log("could not keep the typed text", t);
        }
    }

    private void say(String s) {
        status = s;
        statusAt = System.currentTimeMillis();
        RenderQueue.changed();
    }

    /** Bitwig's own folder dialog (as Export Audio's); the folder becomes where new jobs go. */
    private void chooseFolder() {
        try {
            WzZ dialog = ACD(); // a file dialog for this widget's window
            dialog.cfM("Choose the Batch Render folder");
            dialog.cfM(RKg.Hnt); // choose a folder (as Export Audio's target folder)
            dialog.MRY(false);
            dialog.Hnt(false);
            dialog.cfM(false);
            String start = PanelAdd.folderText(context.window()).replaceFirst("^~", System.getProperty("user.home"));
            dialog.Hnt(new java.io.File(start)); // the folder it opens in
            dialog.cfM((z2y) closed -> {
                try {
                    if (closed.fJR()) { // accepted
                        java.io.File f = closed.hUR(); // the chosen folder
                        if (f != null) {
                            Config.setCustomFolder((f.isDirectory() ? f : f.getParentFile()).getAbsolutePath());
                            Config.setPanelFolder(2);
                            java.io.File chosen = new java.io.File(Config.customFolder());
                            int moved = 0;
                            for (Job job : RenderQueue.jobs()) {
                                if (job.rendered == null) {
                                    job.folder = chosen;
                                    moved++;
                                }
                            }
                            Config.MOD.log("folder chosen: " + chosen + " (" + moved + " waiting job(s) moved there)");
                            say((moved > 0 ? moved + (moved == 1 ? " job" : " jobs") + " and new jobs" : "new jobs") + " go to " + Config.customFolder());
                            RenderQueue.changed();
                        }
                    }
                } catch (Throwable t) {
                    Config.MOD.log("the folder dialog failed", t);
                }
            });
            dialog.TtY(); // show it
        } catch (Throwable t) {
            Config.MOD.log("could not open the folder dialog", t);
            say("could not open the folder dialog (see the log)");
        }
    }

    // ---------- Mouse ----------

    /** The mouse wheel over the panel (with and without modifier keys). */
    @Override
    public bitwig.obf.dsc cfM(double x, double y, com.bitwig.base.geom.IBe direction, eoV mods) {
        return wheel(x, y);
    }

    @Override
    public bitwig.obf.dsc MRY(double x, double y, com.bitwig.base.geom.IBe direction, eoV mods) {
        return wheel(x, y);
    }

    /** The mouse wheel: scrolls the track list under the pointer, else the job list (Bitwig's scroll direction setting applies). */
    private bitwig.obf.dsc wheel(double x, double y) {
        double[] area = gridArea;
        boolean onTracks = area != null && x >= area[0] && x < area[0] + area[2] && y >= area[1] && y < area[1] + area[3];
        double step = onTracks ? area[4] : u(ROW);
        return new bitwig.obf.dsc(this) {
            @Override
            public void cfM(bitwig.obf.dJN event) {
                int clicks = dpN.TVZ().Sye() ? -event.cfM() : event.cfM(); // as Bitwig's own lists read it
                if (onTracks) gridScroll += clicks * step;
                else scroll += clicks * step;
                jbi();
            }
        };
    }

    /**
     * Which gesture a press here would start. Bitwig also asks on every mouse move (for the
     * cursor and hints), so this only returns the gesture; the action runs on the real press.
     */
    @Override
    public drX MRY(eoW button, double x, double y, eoV mods, int clicks) {
        if (button != eoW.cfM) return null; // the main button
        for (int i = hits.size() - 1; i >= 0; i--) { // the last drawn is on top
            if (hits.get(i).contains(x, y)) return new Press(hits.get(i), x, y);
        }
        return null;
    }

    private final class Press extends drX {
        private final Hit hit;
        private final double pressY;
        private final double pressX;
        private double[] startWidths;
        private double startScroll;
        private boolean pressed;

        Press(Hit hit, double x, double y) {
            this.pressX = x;
            this.hit = hit;
            this.pressY = y;
        }

        @Override
        public void cfM(dJH press) {
            if (pressed) return;
            pressed = true;
            startScroll = hit.scrolls() == 2 ? gridScroll : scroll;
            if (hit.scrolls() == 3 && hit.job() != null) { // the grip: start dragging the row
                dragJob = hit.job();
                dragY = pressY;
                jbi();
            }
            startWidths = Config.columnWidths().clone();
            commitOpenEditor(); // a field still open keeps its text before the click does anything
            if (hit.action() != null) {
                try {
                    hit.action().run();
                } catch (Throwable t) {
                    Config.MOD.log("a Render Queue panel click failed", t);
                }
                jbi();
            }
        }

        @Override
        public void cfM(dJM move) {
            if (hit.scrolls() == 0) return;
            if (hit.scrolls() == 3) {
                dragY = move.Grk();
                jbi();
                return;
            }
            if (hit.scrolls() >= 10 || hit.scrolls() <= -10) { // a column edge: drag to resize
                int code = hit.scrolls();
                boolean leftSide = code >= 10;            // Type and Job grow to the right; the rest to the left
                int col = leftSide ? code - 10 : -code - 10;
                double dx = (move.hbP() - pressX) / u(1);   // in layout units
                double[] w = startWidths.clone();
                if (col == 1) w[1] = startWidths[1] + dx / 8;  // the Job / File name split, in percent
                else w[col] = startWidths[col] + (leftSide ? dx : -dx);
                w[col] = Math.max(col == 1 ? -30 : -40, Math.min(col == 1 ? 50 : 400, w[col]));
                Config.setColumnWidths(w);
                jbi();
                return;
            }
            double to = startScroll + (move.Grk() - pressY); // like a scroll bar: drag down to go down
            if (hit.scrolls() == 2) gridScroll = to; else scroll = to;
            jbi();
        }

        @Override
        public void cfM(dJI release) {
            Job dragged = dragJob;
            if (dragged != null) {
                int to = dropIndex(dragged);
                dragJob = null;
                RenderQueue.moveTo(dragged, to);
                jbi();
            }
            super.cfM(release);
        }

        /** Asks for the mouse moves while held (the list scrolls by dragging). */
        @Override
        public boolean jC_() {
            return hit.scrolls() != 0;
        }
    }
}
