package com.colorparade.batchrender;

import bml.notifications.Notifications;
import bml.notifications.Severity;
import bml.notifications.Task;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The render queue (Reaper's "Add to render queue" / "Render queue"), and the run that renders
 * jobs one after another.
 *
 * Jobs live for the Bitwig session: each holds its project and Export Audio's settings, so a
 * job whose project was closed fails when its turn comes and stays in the queue. A job that
 * rendered leaves the queue.
 *
 * Renders start on the document thread (Bitwig's own export task does the rendering);
 * normalizing runs on the mod's own worker thread between jobs.
 */
final class RenderQueue {
    private static final List<Job> QUEUE = new ArrayList<>(); // guarded by RenderQueue.class
    private static int nextNumber = 1;
    private static volatile Run running;
    private static volatile int version;   // changes whenever the queue or a run changes: the panel repaints

    static int version() {
        return version;
    }

    static void changed() {
        version++;
    }

    /** The job rendering now, or null. */
    static Job current() {
        Run r = running;
        return r == null ? null : r.currentOrNull();
    }

    static synchronized void remove(Job job) {
        if (running != null && running.fromQueue && running.contains(job)) {
            Notifications.toast("Batch Render: that job is in the running render");
            return;
        }
        QUEUE.remove(job);
        changed();
    }

    /** Adds a copy of the job right after it (to render it in another format, say). */
    static synchronized Job duplicate(Job job) {
        int at = QUEUE.indexOf(job);
        if (at < 0) return null;
        Job copy = job.copy();
        copy.number = nextNumber++;
        QUEUE.add(at + 1, copy);
        changed();
        return copy;
    }

    /** Puts the job at this index among the others (dragged in the panel). */
    static synchronized void moveTo(Job job, int index) {
        int from = QUEUE.indexOf(job);
        if (from < 0) return;
        QUEUE.remove(from);
        QUEUE.add(Math.max(0, Math.min(index, QUEUE.size())), job);
        changed();
    }

    /** Ticks every job, or unticks them all when they're all ticked. */
    static synchronized void tickAll() {
        toggleAll();
    }

    /** Moves the job up (-1) or down (+1) in the queue. */
    static synchronized void move(Job job, int delta) {
        int i = QUEUE.indexOf(job);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= QUEUE.size()) {
            return;
        }
        QUEUE.remove(i);
        QUEUE.add(j, job);
        changed();
    }

    /** Ticks every job, or unticks them all when all are ticked. */
    static synchronized void toggleAll() {
        boolean all = true;
        for (Job j : QUEUE) all &= j.enabled;
        for (Job j : QUEUE) j.enabled = !all;
        changed();
    }

    static void setFx(Job job, int fx) {
        job.fx = fx;
        changed();
    }

    static void toggle(Job job) {
        job.enabled = !job.enabled;
        changed();
    }

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "batch-render-worker");
        t.setDaemon(true);
        return t;
    });

    private RenderQueue() {
    }

    // ------------------------------------------------------------------ the queue

    /** A job the next added job replaces ("Update from selection"), and until when. */
    private static Job replacing;
    private static long replacingUntil;

    static synchronized void replaceNext(Job old) {
        replacing = old;
        replacingUntil = System.currentTimeMillis() + 3000;
    }

    /** The job added (or updated) last: the panel shows it. */
    static volatile Job lastAdded;

    static synchronized void add(Job job) {
        lastAdded = job;
        Job old = replacing;
        if (old != null && System.currentTimeMillis() < replacingUntil && QUEUE.contains(old)) {
            replacing = null;
            job.number = old.number;
            job.pattern = old.pattern;
            job.normalize = old.normalize;
            job.enabled = old.enabled;
            job.folder = old.folder;
            if (old.kind.equals(job.kind)) job.fx = old.fx;
            job.masterFx = old.masterFx;
            if (!BatchRender.TIME_SELECTION.equals(job.kind)) { // a time selection solos its new tracks
                job.mix.clear();
                job.mix.putAll(old.mix);
            }
            QUEUE.set(QUEUE.indexOf(old), job);
            changed();
            Notifications.toast("Batch Render: updated job " + job.number + ": " + job.label());
            return;
        }
        replacing = null;
        job.number = nextNumber++;
        QUEUE.add(job);
        changed();
        String what = job.label().replaceFirst(", added \\d\\d:\\d\\d$", ""); // just added: no time
        Notifications.toast("Batch Render: added " + what + ". " + QUEUE.size()
                + (QUEUE.size() == 1 ? " job" : " jobs") + " waiting");
    }

    static synchronized List<Job> jobs() {
        return List.copyOf(QUEUE);
    }

    static synchronized void clear() {
        if (running != null && running.fromQueue) {
            Notifications.toast("Batch Render: rendering; cancel it first");
            return;
        }
        int n = QUEUE.size();
        QUEUE.clear();
        nextNumber = 1;
        changed();
        Notifications.toast("Batch Render: removed " + n + (n == 1 ? " job" : " jobs") );
    }

    static synchronized void removeLast() {
        if (running != null && running.fromQueue) {
            Notifications.toast("Batch Render: rendering; cancel it first");
            return;
        }
        if (QUEUE.isEmpty()) {
            Notifications.toast("Batch Render: there are no jobs");
            return;
        }
        Job job = QUEUE.remove(QUEUE.size() - 1);
        changed();
        Notifications.toast("Batch Render: removed " + job.label());
    }

    private static synchronized void rendered(Job job) {
        QUEUE.remove(job);
        if (QUEUE.isEmpty()) {
            nextNumber = 1;
        }
        changed();
    }

    /** Shows the queue in the notification centre, with buttons to render or clear it. */
    static void show() {
        List<Job> jobs = jobs();
        Run run = running;
        StringBuilder text = new StringBuilder();
        if (jobs.isEmpty()) {
            text.append("No jobs yet. Right-click clips, a time selection, cue markers or tracks > Add to Batch Render, or tick \"Add to Batch Render\" in Export Audio.");
        }
        for (Job j : jobs) {
            text.append(j.label());
            if (!j.outcome.isEmpty()) {
                text.append(" [").append(j.outcome).append(']');
            }
            text.append('\n');
        }
        String title = "Batch Render: " + jobs.size() + (jobs.size() == 1 ? " job" : " jobs")
                + (run != null ? " (rendering)" : "");
        var message = Notifications.message(Severity.INFORMATION, title, text.toString().strip()).quiet(false);
        if (!jobs.isEmpty() && run == null) {
            message.action("Render All", RenderQueue::renderAll).action("Clear", RenderQueue::clear);
        }
        message.post();
    }

    // ------------------------------------------------------------------ rendering

    static boolean busy() {
        return running != null;
    }

    /**
     * An export the user asked for now, with the mod's file names or normalizing. Called on the
     * document thread from inside Export Audio, so the render starts at once, as Bitwig's would.
     */
    static void renderNow(Job job) {
        Run current = running;
        if (current != null) {
            job.number = 0;
            current.append(job);
            Notifications.toast("Batch Render: a render is running; this export renders after it");
            return;
        }
        job.number = 1;
        Run run = new Run(new ArrayList<>(List.of(job)), false);
        running = run;
        run.startCurrent();
    }

    /** Renders every job in the queue, in order. Runs from an action, on Bitwig's UI thread. */
    static void renderAll() {
        for (Job j : jobs()) Bw.rememberContext(j.document); // the click's context: later jobs start in it
        List<Job> jobs;
        synchronized (RenderQueue.class) {
            if (running != null) {
                Notifications.toast("Batch Render: already rendering");
                return;
            }
            if (QUEUE.isEmpty()) {
                Notifications.toast("Batch Render: there are no jobs");
                return;
            }
            jobs = new ArrayList<>();
            for (Job j : QUEUE) {
                if (j.enabled) {
                    j.outcome = "";
                    jobs.add(j);
                }
            }
            if (jobs.isEmpty()) {
                Notifications.toast("Batch Render: every job is unticked");
                return;
            }
            running = new Run(jobs, true);
        }
        running.scheduleCurrent();
    }

    /** One run: jobs rendered one after another. */
    static final class Run {
        final List<Job> jobs;     // guarded by this
        final boolean fromQueue;
        private int index;
        private volatile boolean cancelled;
        private final Task task;
        private final List<String> notes = new ArrayList<>();
        private int ok;
        private int failed;
        private final long started = System.currentTimeMillis();

        Run(List<Job> jobs, boolean fromQueue) {
            this.jobs = jobs;
            this.fromQueue = fromQueue;
            this.task = fromQueue ? Notifications.task("Batch Render", this::cancel) : null;
            if (task != null) {
                task.status("Starting " + jobs.size() + (jobs.size() == 1 ? " job" : " jobs")).progress(0);
            }
        }

        synchronized void append(Job job) {
            jobs.add(job);
        }

        private synchronized int size() {
            return jobs.size();
        }

        private synchronized Job current() {
            return jobs.get(index);
        }

        synchronized Job currentOrNull() {
            return index < jobs.size() ? jobs.get(index) : null;
        }

        synchronized boolean contains(Job job) {
            return jobs.contains(job);
        }

        void cancel() {
            cancelled = true;
        }

        /** Text for Bitwig's progress window, or null for Bitwig's own. */
        String progressText(Job job) {
            int n = size();
            return n > 1 || fromQueue ? "Batch Render: job " + (index + 1) + " of " + n + " (" + job.project() + ")" : null;
        }

        /** Starts the current job on the document thread. */
        void scheduleCurrent() {
            Job job = current();
            try {
                Bw.onDocumentThread(job.document, this::startCurrent);
            } catch (Throwable t) {
                Config.MOD.log("job " + job.number + ": its project is gone", t);
                jobDone(job, false, "its project was closed");
            }
        }

        /** Starts the current job. On the document thread. */
        void startCurrent() {
            changed();
            Job job = current();
            int n = size();
            if (task != null) {
                task.status("Job " + (index + 1) + " of " + n + ": " + job.project()).progress(index / (double) n);
            }
            try {
                job.rendered = job.plan();
                Config.MOD.log("job " + job.number + " (" + job.kind + ", " + Job.FX_LABELS[job.fx] + "): beats " + job.from + " to " + job.to
                        + ", " + job.rendered.length + " file(s), to " + String.join(" | ", job.rendered));
                if (job.rendered.length == 0) {
                    jobDone(job, false, "no tracks are ticked");
                    return;
                }
                JobPasses.plan(job, this, index == 0, index == n - 1).start();
            } catch (Throwable t) {
                Config.MOD.log("job " + job.number + ": could not start", t);
                jobDone(job, false, t.getMessage() == null ? t.toString() : t.getMessage());
            }
        }

        /** A job's render ended. Normalizes it on the worker, then goes on. */
        private java.util.Map<Object, Boolean[]> restoreMix;
        private boolean restoreCue;

        private void putBackMix(Job job) {
            java.util.Map<Object, Boolean[]> back = restoreMix;
            restoreMix = null;
            if (back != null) {
                try {
                    Bw.applyMix(job.document, back);
                } catch (Throwable t) {
                    Config.MOD.log("could not put the solo and mute back", t);
                }
            }
            if (restoreCue) {
                restoreCue = false;
                try {
                    Bw.setSoloAsCue(job.document, true);
                } catch (Throwable t) {
                    Config.MOD.log("could not put Solo as Cue back", t);
                }
            }
        }

        void jobDone(Job job, boolean success, String message) {
            putBackMix(job);
            Config.MOD.log("job " + job.number + " ended: " + (success ? "success" : "failed") + (message == null ? "" : " (" + message + ")")
                    + "; files found: " + job.outputs());
            if (success) {
                ok++;
                job.outcome = "rendered";
                if (fromQueue) {
                    rendered(job);
                }
                changed();
            } else {
                failed++;
                changed();
                job.outcome = cancelled ? "cancelled" : "failed" + (message == null || message.isBlank() ? "" : ": " + message);
                notes.add("Job " + job.number + " " + job.outcome);
            }
            WORKER.execute(() -> {
                try {
                    if (success && job.normalize != Normalizer.Mode.OFF.ordinal() && job.writesWav()) {
                        normalize(job);
                    }
                } catch (Throwable t) {
                    Config.MOD.log("normalizing job " + job.number + " failed", t);
                    notes.add("Job " + job.number + ": normalizing failed: " + t.getMessage());
                }
                advance();
            });
        }

        private void normalize(Job job) {
            List<File> files = job.outputs();
            if (task != null) {
                task.status("Normalizing job " + job.number + " (" + files.size() + " files)");
            }
            List<Normalizer.Result> results = Normalizer.normalize(files, Config.normalizeOptions(job.normalize));
            int changed = 0, notWav = 0, silent = 0;
            List<String> lines = new ArrayList<>();
            List<String> problems = new ArrayList<>();
            for (Normalizer.Result r : results) {
                Config.MOD.log("job " + job.number + ": " + r.text());
                if (r.changed()) {
                    changed++;
                }
                if (r.text().startsWith("not normalized: only WAV")) {
                    notWav++; // said once, below
                    continue;
                }
                if (r.text().contains(": silent, left as it is")) silent++;
                if (r.text().startsWith("could not")) problems.add(r.text());
                lines.add(r.text());
            }
            int wavs = results.size() - notWav;
            String summary = "normalized " + changed + " of " + wavs + (wavs == 1 ? " WAV file" : " WAV files")
                    + (silent > 0 ? " (" + silent + " silent, left alone)" : "")
                    + (notWav > 0 ? "; " + notWav + " other " + (notWav == 1 ? "file" : "files") + " (MP3, FLAC) left as rendered: only WAVs are normalized" : "");
            if (!fromQueue && jobs.size() == 1) {
                Notifications.message(Severity.INFORMATION, summary.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + summary.substring(1),
                        String.join("\n", lines)).dismissAfterSeconds(20).post();
            } else {
                notes.add("Job " + job.number + ": " + summary);
                for (String l : problems) notes.add("  " + l);
            }
        }

        private void advance() {
            boolean more;
            synchronized (this) {
                index++;
                more = !cancelled && index < jobs.size();
            }
            if (more) {
                scheduleCurrent();
            } else {
                finish();
            }
        }

        private void finish() {
            running = null;
            changed();
            if (task != null) {
                task.progress(1).finish();
            }
            if (!fromQueue && size() == 1) {
                return; // Bitwig's own export reported it
            }
            int left = jobs().size();
            long seconds = (System.currentTimeMillis() - started) / 1000;
            String title = cancelled ? "Batch Render cancelled" : failed > 0 ? "Batch Render finished with problems" : "Batch Render finished";
            StringBuilder text = new StringBuilder();
            text.append(ok).append(ok == 1 ? " job" : " jobs").append(" rendered");
            if (failed > 0) {
                text.append(", ").append(failed).append(" failed");
            }
            text.append(" in ").append(seconds / 60).append(" min ").append(seconds % 60).append(" s.");
            if (left > 0) {
                text.append(' ').append(left).append(left == 1 ? " job stays" : " jobs stay").append(" in the list, to render again.");
            }
            for (String n : notes) {
                text.append('\n').append(n);
            }
            Severity severity = failed > 0 && !cancelled ? Severity.WARNING : Severity.INFORMATION;
            Notifications.message(severity, title, text.toString()).quiet(false).post();
        }
    }
}
