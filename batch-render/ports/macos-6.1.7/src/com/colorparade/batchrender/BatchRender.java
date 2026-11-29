package com.colorparade.batchrender;

import bitwig.obf.rll; // the render settings an export task runs with (formats, tap point, real-time)
import bitwig.obf.cKJ; // the Export Audio dialog
import bitwig.obf.dXL; // a vertical or horizontal group of widgets
import bitwig.obf.dwF; // a widget
import bitwig.obf.dAW; // a checkbox
import bitwig.obf.lKW; // the Export Audio task (one render target per exported track)
import bml.api.Arg;
import bml.api.At;
import bml.api.Hook;
import bml.api.This;
import com.bitwig.flt.document.core.master.CmH; // the project document

import java.util.List;

/**
 * Export: Batch Render Queue. The helper class: the three hooks.
 *
 * Export Audio is left as Bitwig's own unless the mod has something to do: with "Add to render
 * queue" ticked the export becomes a job in the queue instead of rendering; with a file-name
 * pattern (or wildcards in Bitwig's names) or normalizing on, it renders at once through the mod,
 * with the new names, and is normalized afterwards.
 */
public final class BatchRender {
    static final String DIALOG_LABEL = "Add to Batch Render (render it later from the Batch Render panel)";
    static final String BUS_FX_LABEL = "Stems include group, return and master effects";

    /** Set while the panel calls the export method: the export is queued, whatever the options say. */
    private static final ThreadLocal<Boolean> FROM_PANEL = new ThreadLocal<>();
    /** The panel's choice of stems through the master for the job it is adding; null: the option's. */
    private static final ThreadLocal<Boolean> PANEL_BUS_FX = new ThreadLocal<>();

    /** Runs the export call {@code call} as a panel add: queued, with the panel's stems choice. */
    static void fromPanel(boolean busFx, Runnable call) {
        FROM_PANEL.set(Boolean.TRUE);
        PANEL_BUS_FX.set(busFx);
        try {
            call.run();
        } finally {
            FROM_PANEL.remove();
            PANEL_BUS_FX.remove();
        }
    }

    static boolean busFxFor() {
        Boolean b = PANEL_BUS_FX.get();
        return b != null ? b : Config.busFx();
    }

    /** What the job being added is: set by the panel and the right-click menus. */
    private static final ThreadLocal<String> KIND = new ThreadLocal<>();

    static void withKind(String kind, Runnable call) {
        KIND.set(kind);
        try {
            call.run();
        } finally {
            KIND.remove();
        }
    }

    /** The clip's name, while a clip job is added. */
    private static final ThreadLocal<String> CLIP = new ThreadLocal<>();

    static void withClip(String name, Runnable call) {
        CLIP.set(name == null ? "" : name);
        try {
            withKind("Clip", call);
        } finally {
            CLIP.remove();
        }
    }

    static final String CUE_SECTION = "Cue section";
    static final String TIME_SELECTION = "Time selection";

    /** Tracks to start soloed in the job being added (a time selection's tracks). */
    private static final ThreadLocal<List<?>> PRESOLO = new ThreadLocal<>();

    static void withSolo(List<?> tracks, Runnable call) {
        PRESOLO.set(tracks);
        try {
            call.run();
        } finally {
            PRESOLO.remove();
        }
    }

    /** What the job being added was made from, to select it again from the panel. */
    private static final ThreadLocal<Job.Origin> ORIGIN = new ThreadLocal<>();

    static void withOrigin(Job.Origin origin, Runnable call) {
        ORIGIN.set(origin);
        try {
            call.run();
        } finally {
            ORIGIN.remove();
        }
    }

    static Job.Origin originFor() {
        return ORIGIN.get();
    }

    static List<?> presoloFor() {
        List<?> l = PRESOLO.get();
        return l == null ? List.of() : l;
    }

    /** A cue marker's section being added: its name, and the kind "Cue section". */
    static void withCue(String name, Runnable call) {
        CLIP.set(name == null ? "" : name);
        try {
            withKind(CUE_SECTION, call);
        } finally {
            CLIP.remove();
        }
    }

    static String clipFor() {
        String c = CLIP.get();
        return c == null ? "" : c;
    }

    static String kindFor() {
        String k = KIND.get();
        return k != null ? k : FROM_PANEL.get() != null ? "Tracks" : "Export Audio";
    }

    static String sourceFor() {
        return FROM_PANEL.get() != null ? "panel" : "dialog";
    }

    /** The export request seen at the start of the document's export method, for the start hook below. */
    private static final ThreadLocal<Request> REQUEST = new ThreadLocal<>();

    private BatchRender() {
    }

    /**
     * Export Audio dialog: the call that adds Bitwig's last option checkbox (open the folder when
     * done) to the Options column. Adds that checkbox, then the mod's own below it.
     */
    @Hook(id = "add-dialog-option", target = cKJ.class, method = "Gef(Lcom/bitwig/flt/document/core/iface/bMt;)V",
          at = At.REPLACE_CALL, callOwner = dXL.class, call = "IvP(LdwF;)V", occurrence = 15)
    public static void addOption(dXL options, dwF widget) {
        options.IvP(widget); // what Bitwig adds here
        if (!(widget instanceof dAW)) { // not the options checkbox: the dialog has changed, add nothing
            Config.MOD.log("Export Audio dialog layout not recognised; the mod's options aren't shown there");
            return;
        }
        try {
            options.IvP(dAW.beI(BUS_FX_LABEL, new OptionValue(Config.busFx(), Config::setBusFx))); // a checkbox with its label
            options.IvP(dAW.beI(DIALOG_LABEL, new OptionValue(Config.queueMode(), Config::setQueueMode)));
        } catch (Throwable t) {
            Config.MOD.log("could not add the option to the Export Audio dialog", t);
        }
    }

    /** Document: note what is being exported (tracks, files, WAV or not, time range). */
    @Hook(id = "note-export-request", target = CmH.class,
          method = "Gef(Ljava/util/List;[Ljava/lang/String;ZZLzN;ZLXuP;ZLcEF;ZLT2r;DDLvT;Lyvd;ZZI)V",
          at = At.ENTRY)
    public static void noteRequest(@This CmH document, @Arg(0) List<?> tracks, @Arg(1) String[] paths,
                                   @Arg(2) boolean wave, @Arg(11) double from, @Arg(12) double to) {
        try {
            REQUEST.set(new Request(document, tracks, paths, wave, from, to));
            if (FROM_PANEL.get() == null && paths != null && paths.length > 0) {
                java.io.File folder = new java.io.File(paths[0]).getParentFile();
                if (folder != null) {
                    Config.setLastFolder(folder.getPath()); // the panel's jobs go where Export Audio last went
                }
            }
        } catch (Throwable t) {
            REQUEST.remove();
        }
    }

    /**
     * Document: the call that starts the Export Audio task. With nothing for the mod to do it
     * starts as in Bitwig; otherwise the job is queued, or rendered at once through the mod.
     */
    @Hook(id = "start-export", target = CmH.class,
          method = "Gef(Ljava/util/List;[Ljava/lang/String;ZZLzN;ZLXuP;ZLcEF;ZLT2r;DDLvT;Lyvd;ZZI)V",
          at = At.REPLACE_CALL, callOwner = lKW.class, call = "Gef(Lrll;)V", occurrence = 1)
    public static void startExport(lKW task, rll settings) {
        Request request = REQUEST.get();
        REQUEST.remove();
        Job job = null;
        try {
            boolean panel = FROM_PANEL.get() != null;
            if (request != null && request.valid() && (panel || !Job.plain(request))) {
                job = new Job(request, settings);
            }
        } catch (Throwable t) {
            Config.MOD.log("could not take over the export; exporting as Bitwig does", t);
            job = null;
        }
        if (job == null) {
            task.Gef(settings); // Bitwig's own export
            return;
        }
        if (Config.queueMode() || FROM_PANEL.get() != null) {
            RenderQueue.add(job); // Bitwig's task is dropped unstarted: the job renders later
            return;
        }
        RenderQueue.renderNow(job);
    }

    /** What the document was asked to export. */
    record Request(CmH document, List<?> tracks, String[] paths, boolean wave, double from, double to) {
        boolean valid() {
            return document != null && tracks != null && paths != null && !tracks.isEmpty()
                    && paths.length == tracks.size();
        }
    }
}
