package com.colorparade.batchrender;

import bitwig.obf.rll; // the render settings an export task runs with (formats, tap point, real-time)
import com.bitwig.flt.document.core.master.CmH; // the project document

import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * One Export Audio request: what the dialog asked for, kept so it can be rendered later.
 * File names are worked out when the job starts rendering, so $date and $time are the render's.
 */
final class Job {
    final CmH document;
    final List<?> tracks;
    final String[] paths;   // Bitwig's own paths, one per track
    final boolean wave;
    volatile double from;   // the render's start and end, in beats (the end includes the tail)
    volatile double to;
    volatile double rangeFrom; // the range without the tail, as picked (a clip, time selection, cue or bars)
    volatile double rangeTo;
    final double tail;      // beats after rangeTo
    volatile String rangeName; // "Intro-Drop" when the range was picked by cue markers, else null
    final rll settings;
    final java.util.Map<java.lang.reflect.Field, Object> settingsValues; // the settings as Export Audio set them, for each render's own copy
    final java.util.Map<java.lang.reflect.Field, Object> formatValues;
    final LocalDateTime added = LocalDateTime.now();
    final boolean busFx;   // stems through the master, as chosen when the job was made
    final String source;   // "panel" or "dialog"
    final String kind;     // Clip, Time selection, Tracks, Master, Export Audio
    final String clip;     // the clip's name, for a clip job ("" if none)
    volatile int format = Config.defaultFormat(); // the Format column: one of Formats.PRESETS (new jobs: WAV 16, or the last set for all)
    volatile String pattern = Config.pattern();      // the file name pattern; null: Bitwig's names
    volatile int normalize = Config.modeChoice();    // a Normalizer.Mode ordinal
    final java.util.Map<Object, Boolean[]> mix;      // the job's solos and mutes (what plays), from the mixer when added; the panel edits them
    volatile boolean extraMix;                       // a stems job from Export Audio with Master ticked too: the mix as well
    volatile boolean masterFx = true;                // the master's own devices and fader on what goes through it (the mix, stems via master)
    volatile boolean enabled = true;                 // unticked in the panel: skipped by Render
    final Origin origin;   // the selection it was made from (null: Export Audio)

    /**
     * What a job was made from: the time selection (its lanes and range, without the tail), the
     * selection its clips or cue markers were in (and those items), and its tracks.
     */
    record Origin(Object timeSelection, List<?> lanes, double from, double to,
                  Object itemSelection, List<?> items, List<?> tracks) {
        static Origin time(Object range, List<?> lanes, double from, double to, List<?> tracks) {
            return new Origin(range, List.copyOf(lanes), from, to, null, List.of(), List.copyOf(tracks));
        }

        static Origin items(Object selection, List<?> items, List<?> tracks, double from, double to) {
            return new Origin(null, List.of(), from, to, selection, List.copyOf(items), List.copyOf(tracks));
        }

        static Origin tracks(List<?> tracks, double from, double to) {
            return new Origin(null, List.of(), from, to, null, List.of(), List.copyOf(tracks));
        }
    }

    static final int FX_DRY = 0;    // before the track's effects
    static final int FX_TRACK = 1;  // the track's own effects (and fader)
    static final int FX_BUS = 2;    // soloed through its groups, returns and the master
    static final int FX_MIX = 3;    // one file: the master, with the job's solos and mutes
    static final String[] FX_LABELS = {"Dry stems", "Stems", "Stems via master", "Mix"};
    static final int[] FX_ORDER = {FX_MIX, FX_BUS, FX_TRACK, FX_DRY}; // the Output column's cycle
    volatile int fx;                                 // the Output column: the mix, or the soloed tracks as stems (how they're taken)
    final int originalTap;                           // where Export Audio's settings tap the tracks

    volatile int number;              // its number in the queue (1 for an export rendered at once)
    String[] rendered;       // the paths it rendered to, once started
    String outcome = "";     // how it went, for Show Render Queue
    volatile File folder;    // where it renders to; the panel's folder button moves waiting jobs here

    Job(BatchRender.Request r, rll settings) {
        this.busFx = BatchRender.busFxFor();
        this.source = BatchRender.sourceFor();
        this.kind = BatchRender.kindFor();
        this.clip = BatchRender.clipFor();
        this.origin = BatchRender.originFor();
        this.document = r.document();
        Bw.rememberContext(r.document()); // Export Audio's own context, for renders started later from elsewhere
        this.tracks = List.copyOf(r.tracks());
        this.paths = r.paths().clone();
        File first = this.paths.length == 0 ? null : new File(this.paths[0]).getParentFile();
        this.folder = first;
        this.wave = r.wave();
        this.from = r.from();
        this.to = r.to();
        Origin o = BatchRender.originFor();
        boolean known = o != null && o.to() > o.from() && o.to() <= r.to() + 1e-9;
        this.rangeFrom = known ? o.from() : r.from();
        this.rangeTo = known ? o.to() : r.to();
        this.tail = Math.max(0, r.to() - this.rangeTo);
        this.settings = settings;
        this.settingsValues = Formats.snapshot(settings);
        java.util.Map<java.lang.reflect.Field, Object> fv;
        try {
            fv = Formats.snapshot(settings.kwH());
        } catch (Throwable t) {
            fv = new java.util.HashMap<>();
        }
        this.formatValues = fv;
        if ("dialog".equals(source)) { // from Export Audio: the formats chosen there, when a preset matches
            int preset = Formats.presetFor(settings);
            if (preset >= 0) this.format = preset;
        }
        this.originalTap = Bw.tap(settings);
        java.util.Map<Object, Boolean[]> m;
        try {
            m = Bw.mixSnapshot(r.document());
        } catch (Throwable t) {
            Config.MOD.log("could not record the solo and mute", t);
            m = java.util.Map.of();
        }
        this.mix = new java.util.LinkedHashMap<>(m);
        java.util.List<?> pre = BatchRender.presoloFor();
        if (!pre.isEmpty() && soloed() == 0) { // a time selection with nothing soloed: its tracks are what it's about
            for (Object t : pre) {
                if (mix.containsKey(t)) setSolo(t, true);
            }
        }
        // what it renders: the mix (S and M say what plays), or stems (S says which tracks)
        Object master = Bw.master(r.document());
        List<Object> stems = new ArrayList<>();
        boolean withMaster = false;
        for (Object t : r.tracks()) {
            if (t == null) continue;
            if (t == master) withMaster = true;
            else stems.add(t);
        }
        boolean mixJob = BatchRender.TIME_SELECTION.equals(kind) && !busFx || stems.isEmpty() && withMaster;
        if (mixJob) {
            fx = FX_MIX;
        } else {
            fx = busFx ? FX_BUS : originalTap == Bw.TAP_PRE_FX ? FX_DRY : FX_TRACK;
            for (Boolean[] v : mix.values()) v[0] = false; // the stems are exactly the job's tracks
            for (Object t : stems) setSolo(t, true);
            extraMix = withMaster;
        }
    }

    /** True when the track gets a file of its own (a stem). */
    boolean renders(Object track) {
        return fx != FX_MIX && track != Bw.master(document) && solo(track);
    }

    /** The files' tracks in the project's order, the master (the mix) last; tracks removed from the project are left out. */
    List<Object> renderList() {
        List<Object> out = new ArrayList<>();
        Object master = Bw.master(document);
        if (fx != FX_MIX) {
            for (Object t : Bw.allTracks(document)) {
                if (t != master && solo(t)) out.add(t);
            }
        }
        if (master != null && (fx == FX_MIX || extraMix)) out.add(master);
        return out;
    }

    /** Ticked tracks other than the master. */
    int stemCount() {
        Object master = Bw.master(document);
        int n = 0;
        for (Object t : renderList()) if (t != master) n++;
        return n;
    }

    boolean solo(Object track) {
        Boolean[] v = mix.get(track);
        return v != null && Boolean.TRUE.equals(v[0]);
    }

    boolean mute(Object track) {
        Boolean[] v = mix.get(track);
        return v != null && Boolean.TRUE.equals(v[1]);
    }

    void setSolo(Object track, boolean on) {
        mix.computeIfAbsent(track, k -> new Boolean[] {false, false})[0] = on;
    }

    void setMute(Object track, boolean on) {
        mix.computeIfAbsent(track, k -> new Boolean[] {false, false})[1] = on;
    }

    /** Clears every solo and mute of the job. */
    void clearMix() {
        for (Boolean[] v : mix.values()) {
            v[0] = false;
            v[1] = false;
        }
    }

    /** Takes the mixer's solos and mutes as they are now. */
    void takeCurrentMix() {
        java.util.Map<Object, Boolean[]> now = Bw.mixSnapshot(document);
        mix.clear();
        mix.putAll(now);
    }

    /** The soloed tracks' names, for the panel. */
    String soloNames() {
        List<String> names = new ArrayList<>();
        for (java.util.Map.Entry<Object, Boolean[]> e : mix.entrySet()) {
            if (Boolean.TRUE.equals(e.getValue()[0])) names.add(Bw.trackName(e.getKey()));
        }
        return String.join(", ", names);
    }

    int soloed() {
        int n = 0;
        for (Boolean[] v : mix.values()) if (Boolean.TRUE.equals(v[0])) n++;
        return n;
    }

    int muted() {
        int n = 0;
        for (Boolean[] v : mix.values()) if (Boolean.TRUE.equals(v[1])) n++;
        return n;
    }

    /** The tracks' names, for the panel. */
    String trackNames() {
        List<String> names = new ArrayList<>();
        Object master = Bw.master(document);
        for (Object t : renderList()) {
            String n = Bw.trackName(t);
            if (t == master) {
                String solos = soloNames();
                n = (n.isEmpty() ? "Master" : n) + (solos.isEmpty() ? " (full mix)" : " (" + solos + ")") + (masterFx ? "" : " no master FX");
            }
            names.add(n.isEmpty() ? "?" : n);
        }
        if (names.isEmpty()) return "no tracks soloed";
        String list = String.join(", ", names);
        String part = rangeName != null && BatchRender.CUE_SECTION.equals(kind) ? rangeName : clip; // the cues it now spans
        return part.isEmpty() ? list : list + " / " + part;
    }

    String project() {
        String shown = Bw.projectName(document);
        if (shown != null) {
            return shown;
        }
        String name = FileNames.projectName(Bw.projectPath(document));
        if (name.isEmpty() && paths.length > 0) {
            File folder = new File(paths[0]).getParentFile();
            name = folder == null ? "Untitled" : folder.getName();
        }
        return name.isEmpty() ? "Untitled" : name;
    }

    /** "Job 2: My Song, 4 files (Drums, Bass, Keys, Master), added 14:05". */
    String label() {
        List<String> names = new ArrayList<>();
        List<Object> list = renderList();
        for (Object t : list) {
            String n = Bw.trackName(t);
            names.add(n.isEmpty() ? "?" : n);
            if (names.size() == 6 && list.size() > 6) {
                names.add("...");
                break;
            }
        }
        return "Job " + number + ": " + project() + ", " + list.size() + (list.size() == 1 ? " file" : " files")
                + (fx == FX_BUS ? ", stems through the master" : "")
                + " (" + String.join(", ", names) + "), added " + added.format(DateTimeFormatter.ofPattern("HH:mm"));
    }

    /** True when the mod has nothing to change: Bitwig's own export does the same. */
    static boolean plain(BatchRender.Request r) {
        if (Config.queueMode() || Config.normalizing() || Config.pattern() != null || Config.busFx()) {
            return false;
        }
        for (String p : r.paths()) {
            if (p != null && FileNames.hasWildcard(new File(p).getName())) {
                return false;
            }
        }
        return true;
    }

    /** Works out the file names to render to now, with the current file-name options. */
    String[] plan() {
        return plan(true);
    }

    /** The files it would write now, without making any folder: for the panel's preview. */
    String[] preview() {
        return plan(false);
    }

    /** "bars 9-17": the job's range, without the tail. */
    String rangeText() {
        return "bars " + PanelAdd.bar(rangeFrom) + "-" + PanelAdd.bar(rangeTo);
    }

    /** What the Range column shows: the cue names, or the bars. */
    String rangeLabel() {
        return rangeName != null ? rangeName : rangeText();
    }

    /** A new range (no tail; the job's tail is added): from cue markers, typed bars, or back to its own. */
    void setRange(double start, double end, String name) {
        rangeFrom = start;
        rangeTo = end;
        rangeName = name;
        from = start;
        to = end + tail;
    }

    /** The cue name for $region: the range's cue names, or a cue section's own. */
    String region() {
        if (rangeName != null) return rangeName;
        return BatchRender.CUE_SECTION.equals(kind) ? clip : "";
    }

    /** The wildcards' values for file i of renderList() (as plan() fills them). */
    FileNames.Values values(int i, LocalDateTime now) {
        List<Object> list = renderList();
        if (list.isEmpty()) {
            return new FileNames.Values(project(), "", 0, 1, 1, "", "", number, now, rangeText(), kind, clip, region());
        }
        return valuesFor(list, i, original(list.get(i)), now);
    }

    private FileNames.Values valuesFor(List<Object> list, int i, File original, LocalDateTime now) {
        Object track = list.get(i);
        Object master = Bw.master(document);
        String name = Bw.trackName(track);
        String orig = FileNames.split(original.getName()).stem();
        int position = track == master ? 0 : Bw.allTracks(document).indexOf(track) + 1;
        File folder = original.getParentFile();
        List<String> groups = track == master ? List.of() : Bw.groups(track);
        return new FileNames.Values(project(), name.isEmpty() ? orig : name, position, i + 1,
                list.size(), orig, folder == null ? "" : folder.getName(), number, now, rangeText(), kind, clip, region(),
                groups.isEmpty() ? "" : groups.get(0), groups.isEmpty() ? "" : groups.get(groups.size() - 1));
    }

    /** The folder files go to: the panel's choice, else the one the job was made with. */
    private File folder() {
        if (this.folder != null) return this.folder;
        return paths.length > 0 ? new File(paths[0]).getParentFile() : null;
    }

    /**
     * A track's file before the file-name pattern: Bitwig's (or the mod's) own name when the job
     * was made with it, the mix's name for the master, else the track's name (and the section or bars).
     */
    private File original(Object track) {
        int at = tracks.indexOf(track);
        if (at >= 0 && at < paths.length) {
            String name = new File(paths[at]).getName();
            int bars = name.lastIndexOf(" - bars ");
            if (bars >= 0) name = name.substring(0, bars) + barsSuffix(); // the range as it is now
            else if (rangeName != null && BatchRender.CUE_SECTION.equals(kind) && name.equals(FileNames.cleanPart(clip).strip())) name = FileNames.cleanPart(rangeName).strip();
            return new File(folder(), name);
        }
        String suffix = barsSuffix();
        if (track == Bw.master(document)) {
            return new File(folder(), mixBase(suffix));
        }
        String name = Bw.trackName(track);
        if (name.isBlank()) name = "Track";
        String base = BatchRender.CUE_SECTION.equals(kind) && !clip.isEmpty() ? name + " - " + (rangeName != null ? rangeName : clip) : name + suffix;
        return new File(folder(), FileNames.cleanPart(base).strip());
    }

    private String[] plan(boolean make) {
        LocalDateTime now = LocalDateTime.now();
        String pattern = this.pattern == null || this.pattern.isBlank() ? null : this.pattern;
        List<Object> list = renderList();
        File[] originals = new File[list.size()];
        File[] wanted = new File[list.size()];
        for (int i = 0; i < list.size(); i++) {
            originals[i] = original(list.get(i));
            wanted[i] = FileNames.rename(originals[i], pattern, valuesFor(list, i, originals[i], now));
        }
        File[] unique = FileNames.unique(originals, wanted, Config.existing(), false);
        String[] out = new String[unique.length];
        for (int i = 0; i < unique.length; i++) {
            File parent = unique[i].getParentFile();
            if (make && parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                Config.MOD.log("could not make the folder " + parent);
            }
            out[i] = unique[i].getPath();
        }
        return out;
    }

    /** The master's file name: the cue's name, the project and the bars for a time selection, else "Mix" and the bars. */
    private String mixBase(String suffix) {
        if (BatchRender.CUE_SECTION.equals(kind) && !clip.isEmpty()) return FileNames.cleanPart(rangeName != null ? rangeName : clip).strip();
        if (BatchRender.TIME_SELECTION.equals(kind)) return FileNames.cleanPart(project()).strip() + suffix;
        return "Mix" + suffix;
    }

    /** " - bars 9-17" (or " - Intro-Drop") when the job was made from a clip or time selection, else "". */
    private String barsSuffix() {
        boolean had = false;
        if (paths.length > 0) {
            had = FileNames.split(new File(paths[0]).getName()).stem().contains(" - bars ");
        }
        if (!had && rangeName == null) return "";
        return " - " + FileNames.cleanPart(rangeLabel()).strip();
    }

    /** The files the render wrote: one per path and format. */
    /** A copy of the job, every setting included, to change (another format, say) and render too. */
    private Job(Job o) {
        busFx = o.busFx;
        source = o.source;
        kind = o.kind;
        clip = o.clip;
        origin = o.origin;
        document = o.document;
        tracks = o.tracks;
        paths = o.paths;
        wave = o.wave;
        from = o.from;
        to = o.to;
        rangeFrom = o.rangeFrom;
        rangeTo = o.rangeTo;
        tail = o.tail;
        rangeName = o.rangeName;
        settings = o.settings;
        settingsValues = o.settingsValues;
        formatValues = o.formatValues;
        originalTap = o.originalTap;
        pattern = o.pattern;
        normalize = o.normalize;
        format = o.format;
        fx = o.fx;
        extraMix = o.extraMix;
        masterFx = o.masterFx;
        enabled = o.enabled;
        folder = o.folder;
        java.util.Map<Object, Boolean[]> m = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<Object, Boolean[]> e : o.mix.entrySet()) m.put(e.getKey(), e.getValue().clone());
        mix = m;
    }

    Job copy() {
        return new Job(this);
    }

    /** True when it writes WAV files (normalize works on WAV only). */
    boolean writesWav() {
        return Formats.wave(this);
    }

    /** The render's length in seconds (the tail included), from the project's tempo map. */
    double seconds() {
        return Bw.seconds(document, from, to);
    }

    List<File> outputs() {
        List<File> files = new ArrayList<>();
        if (rendered == null) {
            return files;
        }
        for (String p : rendered) {
            files.addAll(FileNames.outputs(new File(p)));
        }
        return files;
    }
}
