package com.colorparade.batchrender;

import bitwig.obf.ICh; // a selection that can be set to a list of items
import bitwig.obf.HOH; // the arranger's time selection
import com.bitwig.flt.document.core.master.g2L;
import java.util.ArrayList;
import java.util.List;

/** Selects in Bitwig what a job was made from: its tracks, then its clip or cue marker, or its time selection. */
final class ShowJob {
    private ShowJob() {
    }

    /** Returns what it will select, for the panel's status line, or why it can't. */
    static String show(Job job) {
        Job.Origin origin = job.origin;
        if (origin == null) {
            return "job " + job.number + " came from Export Audio: nothing to select";
        }
        g2L document = job.document;
        Bw.onDocumentThread(document, () -> select(job, document, origin));
        if (origin.timeSelection() != null) return "selected job " + job.number + "'s time selection";
        if (!origin.items().isEmpty()) return "selected job " + job.number + "'s " + (job.kind.equals("Clip") ? "clip" : "cue marker");
        return origin.tracks().isEmpty() ? "nothing to select for job " + job.number : "selected job " + job.number + "'s tracks";
    }

    private static void select(Job job, g2L document, Job.Origin origin) {
        List<Object> tracks = new ArrayList<>();
        List<?> current = Bw.allTracks(document);
        for (Object t : origin.tracks()) {
            if (current.contains(t)) tracks.add(t);
        }
        if (!tracks.isEmpty()) {
            try {
                ICh trackSelection = document.wIw().E3(); // the selected tracks
                trackSelection.cfM(tracks);
            } catch (Throwable t) {
                Config.MOD.log("could not select job " + job.number + "'s tracks", t);
            }
        }
        if (origin.itemSelection() instanceof ICh items && !origin.items().isEmpty()) {
            try {
                items.cfM(new ArrayList<>(origin.items())); // the clip or cue marker
            } catch (Throwable t) {
                Config.MOD.log("could not select job " + job.number + "'s " + job.kind, t);
            }
        }
        if (origin.timeSelection() instanceof HOH range) {
            try {
                if (!origin.lanes().isEmpty()) {
                    range.cfM(new ArrayList<>(origin.lanes())); // the lanes it spanned (none read: leave them)
                }
                range.cfM(job.rangeFrom, job.rangeTo);        // its start and end as they are now (without the tail)
            } catch (Throwable t) {
                Config.MOD.log("could not set job " + job.number + "'s time selection", t);
            }
        }
        Config.MOD.log("show job " + job.number + ": " + tracks.size() + " track(s), " + origin.items().size() + " item(s), "
                + (origin.timeSelection() != null ? "time " + origin.from() + "-" + origin.to() + " over " + origin.lanes().size() + " lane(s)" : "no time selection"));
        RenderQueue.changed();
    }

    /** Replaces the job with one made from the window's selection now, keeping its settings. */
    static String update(Job job, Object window) {
        Config.MOD.log("update job " + job.number + " from the selection");
        boolean stems = job.fx == Job.FX_BUS;
        RenderQueue.replaceNext(job);
        String result;
        try {
            result = SelectionAdd.fromWindow(window, stems);
        } catch (Throwable t) {
            Config.MOD.log("could not read the selection", t);
            result = "could not read the selection: " + t;
        }
        if (result == null) {
            RenderQueue.replaceNext(null);
            return "select a time selection, clip, cue marker or tracks in the arranger first";
        }
        return result.startsWith("added") ? "updated job " + job.number + " from the selection" + (result.contains(" clips") ? " (extra clips were added as new jobs)" : "") : result;
    }
}
