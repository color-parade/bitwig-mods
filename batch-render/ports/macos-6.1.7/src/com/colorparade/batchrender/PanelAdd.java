package com.colorparade.batchrender;

import bitwig.obf.BQn; // the loop region's start and end
import bitwig.obf.JqQ; // the arrangement's extent (start and end)
import bitwig.obf.Oo2; // the project's export range (as Export Audio last left it)
import bitwig.obf.T2r; // an export option (from Bitwig's export preferences)
import bitwig.obf.XuP; // an export option (from Bitwig's export preferences)
import bitwig.obf.YCD; // a track Export Audio can export
import bitwig.obf.aCZ; // a window's project view
import bitwig.obf.cEF; // an export option (from Bitwig's export preferences)
import bitwig.obf.fLj; // the project's view settings: track selection, loop, export range
import bitwig.obf.vT; // where a render taps a track: before or after the fader
import bitwig.obf.yvd; // the export's bit depth
import bitwig.obf.zN; // an export option (from Bitwig's export preferences)
import com.bitwig.flt.app.Hvv; // the application (its preferences)
import com.bitwig.flt.document.core.iface.bMt; // a project
import com.bitwig.flt.prefs.NyT; // Bitwig's export preferences (what Export Audio shows and saves)

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The panel's Add buttons: the selected tracks (or the master) become a queued job, exported
 * exactly as Export Audio would, with Bitwig's saved export preferences (formats, bit depth,
 * dither, real-time ...), the panel's time range and folder. The call is Export Audio's own call
 * into the project, so the mod's hooks queue it like any other export.
 *
 * Bitwig 6.1.7 (macOS) names.
 */
final class PanelAdd {
    static final int SELECTED = 0;
    static final int STEMS = 1;
    static final int MASTER = 2;

    private PanelAdd() {
    }

    /** Adds a job from the window's project. Returns a short message for the panel's status line. */
    static String add(Object windowObject, int kind) {
        if (!(windowObject instanceof aCZ window)) {
            return "no project in this window";
        }
        bMt project = window.cdX(); // the window's project
        if (project == null) {
            return "no project in this window";
        }
        fLj view = project.vNR(); // the project's view settings
        List<Object> tracks = new ArrayList<>();
        if (kind == MASTER) {
            YCD master = project.EVg().np2(); // the master track
            if (master != null) {
                tracks.add(master);
            }
        } else {
            for (Object t : view.ymo().MgQ()) { // the selected tracks
                if (t instanceof YCD) {
                    tracks.add(t);
                }
            }
        }
        if (tracks.isEmpty()) {
            return kind == MASTER ? "no master track found" : "select one or more tracks first";
        }
        double[] range = range(project, view);
        if (range == null) {
            return "the time range is empty: set a loop, or use Export Audio's range";
        }
        String msg = export(project, tracks, range[0], range[1], kind == STEMS, null);
        if (msg != null) {
            return msg;
        }
        return "added " + tracks.size() + (tracks.size() == 1 ? " track" : " tracks")
                + (kind == STEMS ? " as stems through the master" : "") + " to " + folder(project).getName();
    }

    /**
     * Queues one export of these tracks over [from, to) beats, exactly as Export Audio would.
     * {@code suffix}: added to each file's name (e.g. " - bars 17-25"), or null.
     * Returns null when the job was queued, or why not.
     */
    static String export(bMt project, List<Object> tracks, double from, double to, boolean busFx, String suffix) {
        File folder = folder(project);
        if (!folder.isDirectory() && !folder.mkdirs()) {
            return "can't make the folder " + folder;
        }
        String[] paths = new String[tracks.size()];
        java.util.Set<String> used = new java.util.HashSet<>();
        for (int i = 0; i < paths.length; i++) {
            String clip = BatchRender.clipFor();
            String name;
            if (BatchRender.CUE_SECTION.equals(BatchRender.kindFor())) { // the section's name; a track's stem: "Track - Section"
                boolean master = tracks.get(i) == Bw.master((com.bitwig.flt.document.core.master.CmH) project);
                String section = clip.isEmpty() ? "Section" : clip;
                name = master ? section : Bw.trackName(tracks.get(i)) + " - " + section;
            } else {
                name = clip.isEmpty() ? Bw.trackName(tracks.get(i)) : clip; // a named clip's file is named after it
            }
            String base = FileNames.cleanPart((name.isBlank() ? "Track " + (i + 1) : name) + (suffix == null ? "" : suffix)).strip();
            String unique = base;
            for (int n = 2; !used.add(unique.toLowerCase(java.util.Locale.ROOT)); n++) unique = base + " " + n;
            paths[i] = new File(folder, unique).getPath(); // the folder, then the track's name; Bitwig adds the extension
        }
        NyT p = Hvv.mEL().oHY().wBT(); // Bitwig's export preferences
        int bits = p.SQL();
        yvd depth = bits == 32 ? yvd.sCA : bits == 24 ? yvd.Gef : yvd.beI;
        boolean preFader = bool(p.mEL().getValue());
        boolean optionB = bool(p.PJ3().getValue());
        boolean optionS = bool(p.Hqm().getValue());
        int before = RenderQueue.jobs().size();
        BatchRender.fromPanel(busFx, () ->
                project.beI(tracks, paths, p.XnJ(), p.qJX(), zN.beI(p.LRq().beI()), p.CtA(),
                        XuP.beI(p.Gak().beI()), p.VNw(), cEF.beI(p.mYH().beI()), p.rw3(), T2r.beI(p.GKF().beI()),
                        from, to, preFader ? vT.Gef : vT.sCA, depth, optionB, optionS, p.kwH().beI())); // Export Audio's call
        if (RenderQueue.jobs().size() == before) {
            return "Bitwig didn't take the export (see the notifications)";
        }
        return null;
    }

    private static boolean bool(Object o) {
        return o instanceof Boolean b && b;
    }

    /** The start and end, in beats, for the panel's range choice; null when empty. */
    static double[] range(bMt project, fLj view) {
        int choice = Config.panelRange();
        double from = 0, to = 0;
        try {
            if (choice == 1) {
                BQn loop = view.MgQ().TaR(); // the loop region
                from = loop.scr();
                to = loop.ZRB();
            } else if (choice == 0) {
                Oo2 export = view.mYH(); // Export Audio's range in this project
                from = export.beI();
                to = export.BBg();
            }
            if (choice == 2 || to <= from) {
                JqQ arrangement = project.EVg().Fhl().beI(); // the arrangement's extent
                from = arrangement.Bqd();
                to = arrangement.ccv();
            }
        } catch (Throwable t) {
            Config.MOD.log("could not read the time range", t);
            return null;
        }
        return to > from ? new double[] {from, to} : null;
    }

    /** "beats 0 to 64" for the panel. */
    static String rangeText(Object windowObject) {
        try {
            if (windowObject instanceof aCZ window && window.cdX() != null) {
                double[] r = range(window.cdX(), window.cdX().vNR());
                if (r != null) {
                    return String.format(java.util.Locale.ROOT, "bar %s to %s", bar(r[0]), bar(r[1]));
                }
            }
        } catch (Throwable ignored) {
            // shown as unknown
        }
        return "empty";
    }

    /**
     * A beat position in 4/4 as Bitwig shows it, counted from 1: "5" on a bar line, "5.3" on a beat,
     * else "5.3.2" (bar, beat, sixteenth; the ticks past the sixteenth are left out).
     */
    static String bar(double beats) {
        long sixteenths = Math.round(Math.floor(beats * 4 + 1e-6));
        boolean onSixteenth = Math.abs(beats * 4 - Math.rint(beats * 4)) < 1e-6;
        if (onSixteenth) sixteenths = Math.round(beats * 4);
        long bar = Math.floorDiv(sixteenths, 16) + 1;
        long beat = Math.floorMod(sixteenths, 16) / 4 + 1;
        long sixteenth = Math.floorMod(sixteenths, 4) + 1;
        if (onSixteenth && beat == 1 && sixteenth == 1) return Long.toString(bar);
        if (onSixteenth && sixteenth == 1) return bar + "." + beat;
        return bar + "." + beat + "." + sixteenth;
    }

    /** Where the panel's jobs go. */
    static File folder(bMt project) {
        int mode = Config.panelFolder();
        if (mode == 2) {
            String custom = Config.customFolder();
            if (custom != null && !custom.isBlank()) return new File(custom);
        }
        if (mode == 0) {
            String last = null;
            try {
                last = Hvv.mEL().oHY().wBT().fmw(); // Export Audio's last folder (Bitwig's preference)
            } catch (Throwable ignored) {
                // fall back
            }
            if (last == null || last.isBlank()) last = Config.lastFolder();
            if (last != null && !last.isBlank()) return new File(last);
        }
        String path = null;
        try {
            path = project == null ? null : project.ckt(); // the project's file
        } catch (Throwable ignored) {
            // not saved
        }
        if (path != null && !path.isBlank()) {
            File f = new File(path);
            File dir = f.isDirectory() ? f : f.getParentFile();
            if (dir != null) {
                return new File(dir, "Exports");
            }
        }
        return new File(System.getProperty("user.home"), "Music/Bitwig Exports");
    }

    static String folderText(Object windowObject) {
        bMt project = windowObject instanceof aCZ window ? window.cdX() : null;
        return folder(project).getPath().replace(System.getProperty("user.home"), "~");
    }
}
