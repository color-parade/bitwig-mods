package com.colorparade.batchrender;

import bitwig.obf.AuR; // a selection (its items, as a list)
import bitwig.obf.Jvy; // a cue marker (start ie(), its section's end oiY(), name beI())
import bitwig.obf.YCD; // a track Export Audio can export
import bitwig.obf.aCZ; // a window's project view
import bitwig.obf.bjJ; // a view's time selection
import bitwig.obf.bjt; // a view's selection of items (clips, events, tracks ...)
import bitwig.obf.bju; // a view's selection (what a right-click menu is opened on)
import bitwig.obf.gZu; // something placed on the timeline: a clip, an event (start ie(), end oiY())
import bitwig.obf.hAB; // a list of selected items
import bitwig.obf.hmr; // a time range on the timeline (start scr(), end ZRB())
import com.bitwig.flt.document.core.iface.bMt; // a project
import com.bitwig.ramona.core.ytz; // a document object (its owner: K_())

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Adds what is selected in the arranger to the render queue:
 *
 * - clips: one job per clip, its track from the clip's start to its end (plus the tail);
 * - a time selection: one job with every track it covers, over its time (plus the tail);
 * - tracks only: one job with those tracks over the panel's range.
 *
 * Reads Bitwig's selection objects: a view's selection holds a list of items; a clip or event is
 * a timeline object with a start and an end; a time selection is a time range; each knows its
 * owner, up to its track. What it finds is logged, so a selection it doesn't read is easy to
 * diagnose.
 *
 * Bitwig 6.1.7 (macOS) names.
 */
final class SelectionAdd {
    private SelectionAdd() {
    }

    /** A clip or time range found in the selection. */
    private record Span(Object track, double from, double to, boolean clip, String name, Object item) {
        Span(Object track, double from, double to, boolean clip) {
            this(track, from, to, clip, "", null);
        }

        Span(Object track, double from, double to, boolean clip, String name) {
            this(track, from, to, clip, name, null);
        }
    }

    /** From a right-click menu: the selection it was opened on. */
    static String fromMenu(Object selection, boolean busFx) {
        if (!(selection instanceof bju view)) {
            return "nothing to add (" + name(selection) + ")";
        }
        return add(view, busFx);
    }

    /** From the panel: the window's current selection (the one Bitwig's own selection commands use). */
    static String fromWindow(Object windowObject, boolean busFx) {
        if (!(windowObject instanceof aCZ window)) {
            return "no project in this window";
        }
        bju view = null;
        try {
            view = window.KfU(); // the window's current selection
        } catch (Throwable t) {
            Config.MOD.log("could not read the window's selection", t);
        }
        if (view == null) {
            return null; // the caller falls back to the selected tracks
        }
        String done = add(view, busFx);
        return done;
    }

    private static String add(bju view, boolean busFx) {
        bMt project = view.CKj(); // the selection's project
        if (project == null) {
            return "no project for this selection";
        }
        List<Object> items = new ArrayList<>();
        StringBuilder seen = new StringBuilder(name(view));
        if (view instanceof bjJ time) {
            Object range = time.MgQ(); // the time selection itself
            seen.append(" time=").append(name(range));
            items.add(range);
            if (range instanceof hAB list) items.addAll(list.MgQ());
        }
        Object[] itemSelection = new Object[1];
        if (view instanceof bjt selection) {
            AuR chosen = selection.BBg(); // its selection
            itemSelection[0] = chosen;
            seen.append(" sel=").append(name(chosen));
            if (chosen != null) {
                items.add(chosen);
                items.addAll(((hAB) chosen).MgQ()); // the selected items
            }
        }
        List<Span> cues = new ArrayList<>();
        List<Span> clips = new ArrayList<>();
        List<Span> ranges = new ArrayList<>();
        Object[] timeSelection = new Object[1];
        List<Object> lanes = new ArrayList<>();
        Map<Object, Boolean> tracks = new LinkedHashMap<>();
        Map<Object, Boolean> done = new IdentityHashMap<>();
        for (Object item : items) {
            if (item == null || done.put(item, Boolean.TRUE) != null) continue;
            seen.append(' ').append(name(item));
            try {
                if (item instanceof Jvy cue) {
                    String cueName = cueName(cue);
                    seen.append(" cue \"").append(cueName).append('"');
                    cues.add(new Span(null, cue.ie(), cue.oiY(), false, cueName, cue)); // start, the section's end
                } else if (item instanceof hmr range) {
                    if (timeSelection[0] == null) {
                        timeSelection[0] = range;
                        try {
                            lanes.addAll(range.MgQ()); // what it's selected across, to select it again
                        } catch (Throwable t) {
                            Config.MOD.log("could not read the time selection's lanes", t);
                        }
                    }
                    Object owner = track(range);
                    ranges.add(new Span(owner, range.scr(), range.ZRB(), false)); // start, end
                    if (owner != null) tracks.put(owner, Boolean.TRUE);
                    for (Object lane : range.Wzm()) { // the clips the range covers
                        Object t = track(lane);
                        if (t != null) tracks.put(t, Boolean.TRUE);
                    }
                    int before = tracks.size();
                    try {
                        for (Object lane : range.YRO()) { // the lanes the range spans (empty lanes too)
                            Object t = track(lane);
                            if (t != null) tracks.put(t, Boolean.TRUE);
                        }
                    } catch (Throwable t) {
                        Config.MOD.log("could not read the time selection's lanes", t);
                    }
                    try {
                        for (Object lane : range.ymo()) {
                            Object t = track(lane);
                            if (t != null) tracks.put(t, Boolean.TRUE);
                        }
                    } catch (Throwable t) {
                        Config.MOD.log("could not read the time selection's lanes", t);
                    }
                    seen.append(" lanes+").append(tracks.size() - before);
                } else if (item instanceof gZu event) {
                    Object owner = track(event);
                    String clipName = Bw.clipName(event);
                    seen.append(" \"").append(clipName).append('"');
                    if (owner != null) clips.add(new Span(owner, event.ie(), event.oiY(), true, clipName, event)); // start, end
                } else if (item instanceof YCD track) {
                    seen.append(" \"").append(Bw.trackName(track)).append('"');
                    tracks.put(track, Boolean.TRUE);
                }
            } catch (Throwable t) {
                Config.MOD.log("could not read a selected item (" + name(item) + ")", t);
            }
        }
        Config.MOD.log("selection read: " + seen + " -> clips " + clips.size() + ", ranges " + ranges.size() + ", tracks " + tracks.size()
                + ", time selection lanes " + lanes.size());
        double tail = Config.tailBars() * 4.0; // bars of 4 beats
        if (!cues.isEmpty()) {
            return addSections(project, cues, busFx, itemSelection[0]);
        }
        if (!clips.isEmpty()) {
            int added = 0;
            String why = null;
            for (Span c : clips) {
                if (c.to() <= c.from()) continue;
                String suffix = " - bars " + PanelAdd.bar(c.from()) + "-" + PanelAdd.bar(c.to());
                String[] out = new String[1];
                Job.Origin origin = Job.Origin.items(itemSelection[0], List.of(c.item()), List.of(c.track()), c.from(), c.to());
                BatchRender.withOrigin(origin, () -> BatchRender.withClip(c.name(),
                        () -> out[0] = PanelAdd.export(project, new ArrayList<>(List.of(c.track())), c.from(), c.to() + tail, busFx, suffix)));
                why = out[0];
                if (why == null) added++;
            }
            return added > 0 ? "added " + added + (added == 1 ? " clip" : " clips") + " (one job each)" : why;
        }
        if (!ranges.isEmpty()) {
            double from = Double.MAX_VALUE, to = -Double.MAX_VALUE;
            for (Span r : ranges) {
                from = Math.min(from, r.from());
                to = Math.max(to, r.to());
            }
            List<Object> list = new ArrayList<>(tracks.keySet());
            if (list.isEmpty()) {
                list.addAll(selectedTracks(project)); // a time selection that didn't say which tracks: the selected ones
            }
            if (to <= from) { // a click in a clip (not on its title bar) leaves a time selection with no length
                return "nothing selected to add: click a clip's title bar to select it, or drag a time selection, then right-click it";
            }
            if (list.isEmpty()) {
                return "the time selection has no tracks";
            }
            String suffix = " - bars " + PanelAdd.bar(from) + "-" + PanelAdd.bar(to);
            String[] out = new String[1];
            double f = from, t = to;
            Job.Origin origin = Job.Origin.time(timeSelection[0], lanes, f, t, list);
            BatchRender.withOrigin(origin, () -> BatchRender.withSolo(list, () -> BatchRender.withKind(BatchRender.TIME_SELECTION,
                    () -> out[0] = PanelAdd.export(project, list, f, t + tail, busFx, suffix))));
            String why = out[0];
            return why == null ? "added the time selection" + (busFx ? " as " + list.size() + " stems" : " as one mix of " + list.size()
                    + (list.size() == 1 ? " track" : " tracks")) + ", bars " + PanelAdd.bar(from) + " to " + PanelAdd.bar(to) : why;
        }
        if (!tracks.isEmpty()) { // tracks only: over the range chosen in Settings
            double[] range = PanelAdd.range(project, project.vNR());
            if (range == null) {
                return "the range for track jobs is empty (Settings > Mods > Batch Render)";
            }
            List<Object> list = new ArrayList<>(tracks.keySet());
            String[] out = new String[1];
            BatchRender.withOrigin(Job.Origin.tracks(list, range[0], range[1]),
                    () -> BatchRender.withKind("Tracks", () -> out[0] = PanelAdd.export(project, list, range[0], range[1], busFx, null)));
            return out[0] == null ? "added " + list.size() + (list.size() == 1 ? " track" : " tracks") + ", bars "
                    + PanelAdd.bar(range[0]) + " to " + PanelAdd.bar(range[1]) : out[0];
        }
        return null; // nothing readable
    }

    /** Every cue marker's section in the project, from a right-click on a cue marker. */
    static String allSections(Object selection, boolean busFx) {
        if (!(selection instanceof bju view) || view.CKj() == null) {
            return "no project for this selection";
        }
        bMt project = view.CKj();
        List<Span> cues = new ArrayList<>();
        for (Jvy cue : cues(project)) {
            try {
                cues.add(new Span(null, cue.ie(), cue.oiY(), false, cueName(cue)));
            } catch (Throwable t) {
                Config.MOD.log("could not read a cue marker", t);
            }
        }
        Config.MOD.log("all cue sections: " + cues.size());
        if (cues.isEmpty()) return "this project has no cue markers";
        return addSections(project, cues, busFx, null);
    }

    /**
     * One job per section (as Reaper's regions): the master (the full mix), or with busFx the selected
     * tracks as stems through the master. Each section runs to the next cue marker, plus the tail.
     */
    private static String addSections(bMt project, List<Span> cues, boolean busFx, Object cueSelection) {
        cues.sort(java.util.Comparator.comparingDouble(Span::from));
        List<Object> tracks = new ArrayList<>();
        if (busFx) {
            tracks.addAll(selectedTracks(project));
        }
        if (tracks.isEmpty()) {
            Object master = Bw.master((com.bitwig.flt.document.core.master.CmH) project);
            if (master == null) return "could not find the master track";
            tracks.add(master);
        }
        double tail = Config.tailBars() * 4.0;
        int added = 0;
        String why = null;
        for (Span c : cues) {
            if (c.to() <= c.from()) {
                Config.MOD.log("cue \"" + c.name() + "\" has no length; skipped");
                continue;
            }
            String[] out = new String[1];
            Job.Origin origin = c.item() == null ? Job.Origin.tracks(busFx ? tracks : List.of(), c.from(), c.to())
                    : Job.Origin.items(cueSelection, List.of(c.item()), busFx ? tracks : List.of(), c.from(), c.to());
            BatchRender.withOrigin(origin, () -> BatchRender.withCue(c.name(),
                    () -> out[0] = PanelAdd.export(project, new ArrayList<>(tracks), c.from(), c.to() + tail, busFx, null)));
            why = out[0];
            if (why == null) added++;
        }
        if (added == 0) return why != null ? why : "the cue sections have no length";
        return "added " + added + (added == 1 ? " cue section" : " cue sections") + " ("
                + (tracks.size() == 1 && !busFx ? "full mix" : tracks.size() + " stems each") + ")";
    }

    /** The project's cue markers (as the Project panel lists them). */
    static List<Jvy> cues(bMt project) {
        List<Jvy> out = new ArrayList<>();
        try {
            List<?> events = ((com.bitwig.flt.document.core.master.CmH) project).jPe().juy().beI(); // global track > its cue markers
            for (Object e : events) {
                if (e instanceof Jvy cue && !out.contains(cue)) out.add(cue);
            }
        } catch (Throwable t) {
            Config.MOD.log("could not read the cue markers", t);
        }
        return out;
    }

    static String cueName(Jvy cue) {
        try {
            String n = cue.beI(); // the cue marker's name
            return n == null || n.isBlank() ? "Section" : n.strip();
        } catch (Throwable t) {
            return "Section";
        }
    }

    private static List<Object> selectedTracks(bMt project) {
        List<Object> out = new ArrayList<>();
        try {
            for (Object t : project.vNR().ymo().MgQ()) { // the selected tracks
                if (t instanceof YCD) out.add(t);
            }
        } catch (Throwable ignored) {
            // none
        }
        return out;
    }

    /** The track an object is on: itself, or the first owner that is a track. */
    static Object track(Object o) {
        Object at = o;
        for (int i = 0; i < 16 && at != null; i++) {
            if (at instanceof YCD) return at;
            at = at instanceof ytz doc ? doc.K_() : null; // its owner
        }
        return null;
    }

    private static String name(Object o) {
        return o == null ? "null" : o.getClass().getName();
    }

    static String describe() {
        return String.format(Locale.ROOT, "tail %d bar%s", Config.tailBars(), Config.tailBars() == 1 ? "" : "s");
    }
}
