package com.colorparade.batchrender;

import bitwig.obf.PiT;
import bitwig.obf.rll; // the render settings an export task runs with // a track in the project (audio, instrument, hybrid, group, effect, master)

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One job rendered as one or more passes of Bitwig's own Export Audio task, one after another:
 *
 *  - Stems (ticked tracks other than the master), Dry or Track FX: one pass, every stem from its own
 *    output (before its effects, or after them), nothing soloed, the job's mutes.
 *  - Stems, Bus FX: a pass per stem, that track soloed and the master rendered after its fader, so
 *    the stem carries its groups', returns' and the master's effects. (The approach of "Export:
 *    Stems with Bus Effects" by kalifrn, MIT licence.)
 *  - The master (when ticked): the job's solos and mutes, the master after its fader, or before its
 *    effects with the master chain off.
 *
 * When stems and the master would be taken the same way (nothing soloed, the same tap), they share
 * one pass, as Export Audio does. At the end (done, cancelled or failed) every solo, mute and Solo as
 * Cue is put back as it was. Everything here runs on the document thread.
 */
final class JobPasses implements RenderTask.Listener {
    /** One render: these tracks to these files, with these tracks soloed, tapped here. */
    private record Pass(List<Object> tracks, String[] paths, Set<Object> solo, int tap, String label) {
    }

    private final Job job;
    private final RenderQueue.Run run;
    private final boolean firstJob;
    private final boolean lastJob;
    private final List<Pass> passes = new ArrayList<>();
    private final Map<Object, Boolean[]> before;
    private final boolean soloAsCue;
    private int pass;
    private volatile boolean cancelled;
    private boolean restored;

    private JobPasses(Job job, RenderQueue.Run run, boolean firstJob, boolean lastJob) {
        this.job = job;
        this.run = run;
        this.firstJob = firstJob;
        this.lastJob = lastJob;
        this.before = Bw.mixSnapshot(job.document);
        this.soloAsCue = Bw.soloAsCue(job.document);
    }

    /** The passes for the job's ticked tracks; job.rendered holds their files, in renderList() order. */
    static JobPasses plan(Job job, RenderQueue.Run run, boolean firstJob, boolean lastJob) {
        JobPasses jp = new JobPasses(job, run, firstJob, lastJob);
        List<Object> list = job.renderList();
        Object master = Bw.master(job.document);
        List<Object> stems = new ArrayList<>();
        List<String> stemPaths = new ArrayList<>();
        String masterPath = null;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) == master) masterPath = job.rendered[i];
            else {
                stems.add(list.get(i));
                stemPaths.add(job.rendered[i]);
            }
        }
        List<?> current = Bw.allTracks(job.document);
        Set<Object> solos = new HashSet<>(); // what plays in the mix: the job's solos (a stems job's extra mix: everything)
        if (job.fx == Job.FX_MIX) {
            for (Object t : current) {
                if (t != master && job.solo(t)) solos.add(t);
            }
        }
        int stemTap = job.fx == Job.FX_DRY ? Bw.TAP_PRE_FX
                : job.originalTap == Bw.TAP_PRE_FX ? Bw.TAP_POST_FADER : job.originalTap;
        int masterTap = job.masterFx ? (job.originalTap == Bw.TAP_PRE_FX ? Bw.TAP_POST_FADER : job.originalTap) : Bw.TAP_PRE_FX;
        boolean together = masterPath != null && !stems.isEmpty() && job.fx != Job.FX_BUS && solos.isEmpty() && stemTap == masterTap;
        if (!stems.isEmpty() && job.fx == Job.FX_BUS) {
            for (int i = 0; i < stems.size(); i++) {
                jp.passes.add(new Pass(List.of(master), new String[] {stemPaths.get(i)}, Set.of(stems.get(i)), masterTap,
                        "stem " + (i + 1) + " of " + stems.size()));
            }
        } else if (!stems.isEmpty()) {
            List<Object> tracks = new ArrayList<>(stems);
            List<String> paths = new ArrayList<>(stemPaths);
            if (together) {
                tracks.add(master);
                paths.add(masterPath);
            }
            jp.passes.add(new Pass(tracks, paths.toArray(new String[0]), Set.of(), stemTap, together ? "stems and mix" : "stems"));
        }
        if (masterPath != null && !together) {
            jp.passes.add(new Pass(List.of(master), new String[] {masterPath}, solos, masterTap, "mix"));
        }
        return jp;
    }

    /** Starts the first pass. */
    void start() {
        Config.MOD.log("job " + job.number + ": " + passes.size() + " pass(es): " + describe());
        if (passes.isEmpty()) {
            run.jobDone(job, false, "no tracks are soloed to export");
            return;
        }
        try {
            runPass();
        } catch (Throwable t) {
            stop("could not start", t);
        }
    }

    private String describe() {
        List<String> out = new ArrayList<>();
        for (Pass p : passes) out.add(p.label() + " (" + p.tracks().size() + " track(s), " + p.solo().size() + " soloed, tap " + p.tap() + ")");
        return String.join("; ", out);
    }

    private void runPass() {
        Pass p = passes.get(pass);
        isolate(p);
        rll settings = Formats.fresh(job); // each export task gets settings of its own
        Bw.setTap(settings, p.tap());
        Formats.apply(job, settings);
        Bw.inEdit(job.document, () -> // Bitwig makes an export task inside an edit, as when you press Export
                new RenderTask(this, job.document, p.tracks(), p.paths(), Formats.wave(job), job.from, job.to,
                        firstJob && pass == 0, pass == passes.size() - 1 && (lastJob || !Config.openFolderOnce()))
                        .Gef(settings)); // start Bitwig's export task
    }

    /** Solos what this pass plays (nothing: everything), mutes the job's mutes, Solo as Cue off. */
    private void isolate(Pass p) {
        if (Bw.soloAsCue(job.document)) {
            Bw.setSoloAsCue(job.document, false); // or solo wouldn't silence the other tracks on the master
        }
        Map<Object, Boolean[]> state = new LinkedHashMap<>();
        Object master = Bw.master(job.document);
        boolean stemPass = !p.label().equals("mix");
        Set<Object> rendered = new HashSet<>(p.tracks());
        rendered.addAll(p.solo());
        for (Object t : Bw.allTracks(job.document)) {
            if (t == master) continue;
            boolean mute = job.mute(t);
            if (stemPass && rendered.contains(t)) mute = false; // a stem is never silenced by its own M
            state.put(t, new Boolean[] {p.solo().contains(t), mute});
        }
        if (master != null) state.put(master, new Boolean[] {false, false});
        Bw.applyMix(job.document, state);
    }

    @Override
    public String progressText() {
        String base = run.progressText(job);
        String what = passes.size() > 1 ? passes.get(Math.min(pass, passes.size() - 1)).label() : null;
        if (what == null) return base;
        return base == null ? "Exporting " + what : base + ", " + what;
    }

    @Override
    public void cancelled() {
        cancelled = true;
        run.cancel();
    }

    @Override
    public void done(boolean success, String message) {
        Bw.rememberContext(job.document);
        if (!success || cancelled || pass >= passes.size() - 1) {
            restore();
            run.jobDone(job, success, message);
            return;
        }
        pass++;
        try {
            Bw.onDocumentThread(job.document, () -> {
                try {
                    runPass();
                } catch (Throwable t) {
                    stop("the render stopped", t);
                }
            });
        } catch (Throwable t) {
            stop("the render stopped", t);
        }
    }

    private void stop(String what, Throwable t) {
        Config.MOD.log("job " + job.number + ": " + what, t);
        restore();
        Bw.exportError(job.document, "Render stopped: " + (t.getMessage() == null ? what : t.getMessage()));
        run.jobDone(job, false, t.getMessage() == null ? what : t.getMessage());
    }

    /** Puts every solo, mute and Solo as Cue back. Safe to call more than once. */
    private void restore() {
        if (restored) {
            return;
        }
        restored = true;
        try {
            Bw.applyMix(job.document, before);
        } catch (Throwable t) {
            Config.MOD.log("could not put the solos and mutes back", t);
        }
        try {
            if (Bw.soloAsCue(job.document) != soloAsCue) {
                Bw.setSoloAsCue(job.document, soloAsCue);
            }
        } catch (Throwable t) {
            Config.MOD.log("could not restore Solo as Cue", t);
        }
    }
}
