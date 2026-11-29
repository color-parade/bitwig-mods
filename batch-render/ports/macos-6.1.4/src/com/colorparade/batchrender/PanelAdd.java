package com.colorparade.batchrender;

import bitwig.obf.cFN; // the loop region's start and end
import bitwig.obf.GCD; // the arrangement's extent (start and end)
import bitwig.obf.Wjr; // the project's export range (as Export Audio last left it)
import bitwig.obf.oBq; // an export option (from Bitwig's export preferences)
import bitwig.obf.oXh; // an export option (from Bitwig's export preferences)
import bitwig.obf.iKU; // a track Export Audio can export
import bitwig.obf.aBW; // a window's project view
import bitwig.obf.pME; // an export option (from Bitwig's export preferences)
import bitwig.obf.hS; // the project's view settings: track selection, loop, export range
import bitwig.obf.gx3; // where a render taps a track: before or after the fader
import bitwig.obf.RN1; // the export's bit depth
import bitwig.obf.buR; // an export option (from Bitwig's export preferences)
import com.bitwig.flt.app.CHR; // the application (its preferences)
import com.bitwig.flt.document.core.iface.pHd; // a project
import com.bitwig.flt.prefs.eos; // Bitwig's export preferences (what Export Audio shows and saves)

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
        if (!(windowObject instanceof aBW window)) {
            return "no project in this window";
        }
        pHd project = window.mtS(); // the window's project
        if (project == null) {
            return "no project in this window";
        }
        hS view = project.wIw(); // the project's view settings
        List<Object> tracks = new ArrayList<>();
        if (kind == MASTER) {
            iKU master = project.VpW().TD2(); // the master track
            if (master != null) {
                tracks.add(master);
            }
        } else {
            for (Object t : view.E3().FzB()) { // the selected tracks
                if (t instanceof iKU) {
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
    static String export(pHd project, List<Object> tracks, double from, double to, boolean busFx, String suffix) {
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
                boolean master = tracks.get(i) == Bw.master((com.bitwig.flt.document.core.master.g2L) project);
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
        eos p = CHR.Grk().hDc().ztx(); // Bitwig's export preferences
        int bits = p.ODA();
        RN1 depth = bits == 32 ? RN1.Hnt : bits == 24 ? RN1.MRY : RN1.cfM;
        boolean preFader = bool(p.tp2().getValue());
        boolean optionB = bool(p.iHb().getValue());
        boolean optionS = bool(p.ejd().getValue());
        int before = RenderQueue.jobs().size();
        BatchRender.fromPanel(busFx, () ->
                project.cfM(tracks, paths, p.rGR(), p.NC(), buR.cfM(p.Esj().cfM()), p.E1b(),
                        oXh.cfM(p.PD3().cfM()), p.dvk(), pME.cfM(p.emh().cfM()), p.Lcd(), oBq.cfM(p.Scv().cfM()),
                        from, to, preFader ? gx3.MRY : gx3.Hnt, depth, optionB, optionS, p.ERO().cfM())); // Export Audio's call
        if (RenderQueue.jobs().size() == before) {
            return "Bitwig didn't take the export (see the notifications)";
        }
        return null;
    }

    private static boolean bool(Object o) {
        return o instanceof Boolean b && b;
    }

    /** The start and end, in beats, for the panel's range choice; null when empty. */
    static double[] range(pHd project, hS view) {
        int choice = Config.panelRange();
        double from = 0, to = 0;
        try {
            if (choice == 1) {
                cFN loop = view.FzB().TgI(); // the loop region
                from = loop.wGc();
                to = loop.qoU();
            } else if (choice == 0) {
                Wjr export = view.emh(); // Export Audio's range in this project
                from = export.cfM();
                to = export.IwV();
            }
            if (choice == 2 || to <= from) {
                GCD arrangement = project.VpW().tSS().cfM(); // the arrangement's extent
                from = arrangement.BDm();
                to = arrangement.fFs();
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
            if (windowObject instanceof aBW window && window.mtS() != null) {
                double[] r = range(window.mtS(), window.mtS().wIw());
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
    static File folder(pHd project) {
        int mode = Config.panelFolder();
        if (mode == 2) {
            String custom = Config.customFolder();
            if (custom != null && !custom.isBlank()) return new File(custom);
        }
        if (mode == 0) {
            String last = null;
            try {
                last = CHR.Grk().hDc().ztx().OzW(); // Export Audio's last folder (Bitwig's preference)
            } catch (Throwable ignored) {
                // fall back
            }
            if (last == null || last.isBlank()) last = Config.lastFolder();
            if (last != null && !last.isBlank()) return new File(last);
        }
        String path = null;
        try {
            path = project == null ? null : project.nfq(); // the project's file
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
        pHd project = windowObject instanceof aBW window ? window.mtS() : null;
        return folder(project).getPath().replace(System.getProperty("user.home"), "~");
    }
}
