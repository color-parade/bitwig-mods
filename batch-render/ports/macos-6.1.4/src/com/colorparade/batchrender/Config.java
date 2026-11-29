package com.colorparade.batchrender;

import bml.api.Bml;
import bml.api.Settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** The mod's options, kept with BML's settings for the mod. Safe on any thread. */
final class Config {
    static final Bml.Mod MOD = Bml.mod("batch-render");
    private static final Settings STORE = MOD.settings();

    private Config() {
    }

    /** The file-name choices in Settings. The last one reads the patterns file. */
    static final String[] PATTERN_LABELS = {
        "Bitwig's names (wildcards typed in them still work)",
        "$project - $track",
        "$track",
        "$tracknumber - $track",
        "$project - $tracknumber - $track",
        "$project/$track",
        "$project - $track - $date",
        "Custom: first line of filename-patterns.txt",
    };
    static final int PATTERN_CUSTOM = PATTERN_LABELS.length - 1;

    static final String[] EXISTING_LABELS = {"Add a number (Bass 2.wav)", "Overwrite it"};

    static final String[] MODE_LABELS;

    static {
        Normalizer.Mode[] modes = Normalizer.Mode.values();
        MODE_LABELS = new String[modes.length];
        for (int i = 0; i < modes.length; i++) MODE_LABELS[i] = modes[i].label;
        try {
            loadCustom();
        } catch (Throwable t) {
            MOD.log("could not read the custom wildcards", t);
        }
    }

    // ------------------------------------------------------------------ the queue

    static boolean queueMode() { return bool("queue_mode", false); }
    static void setQueueMode(boolean v) { putBool("queue_mode", v); }

    /** The folder of the last export made in Export Audio; the panel's jobs go there. */
    static String lastFolder() { return STORE.get("last_folder", null); }
    static void setLastFolder(String v) {
        try { STORE.put("last_folder", v); } catch (Throwable t) { MOD.log("could not save the folder", t); }
    }

    static final String[] RANGE_LABELS = {"Export range", "Loop", "Arrangement"};
    static int panelRange() { return clamp(integer("panel_range", 0), RANGE_LABELS.length); }
    static void setPanelRange(int v) { putInt("panel_range", v); }

    static final String[] FOLDER_LABELS = {"Export Audio's folder", "Project folder / Exports", "Chosen folder"};
    static String customFolder() { return STORE.get("custom_folder", null); }
    static void setCustomFolder(String v) {
        try { STORE.put("custom_folder", v); } catch (Throwable t) { MOD.log("could not save the folder", t); }
    }
    /** The panel's column widths as dragged: extra layout units per column (index 1: the Job / File name split, in percent). */
    private static double[] widths;

    static double[] columnWidths() {
        if (widths == null) {
            double[] w = new double[8];
            try {
                String[] parts = STORE.get("column_widths", "").split(",");
                for (int i = 0; i < parts.length && i < w.length; i++) if (!parts[i].isBlank()) w[i] = Double.parseDouble(parts[i]);
            } catch (Throwable ignored) {
                // defaults
            }
            widths = w;
        }
        return widths;
    }

    static void setColumnWidths(double[] w) {
        widths = w;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < w.length; i++) b.append(i == 0 ? "" : ",").append(Math.round(w[i]));
        try { STORE.put("column_widths", b.toString()); } catch (Throwable t) { MOD.log("could not save the column widths", t); }
    }


    /** The custom wildcards' texts, kept between sessions. */
    static void loadCustom() {
        String[] c = new String[4];
        for (int i = 0; i < 4; i++) c[i] = STORE.get("custom" + (i + 1), "");
        FileNames.CUSTOM = c;
    }

    static void setCustom(int i, String text) {
        String[] c = FileNames.CUSTOM.clone();
        c[i] = text == null ? "" : text;
        FileNames.CUSTOM = c;
        try { STORE.put("custom" + (i + 1), c[i]); } catch (Throwable t) { MOD.log("could not save a custom wildcard", t); }
    }

    /** The format new jobs start with: WAV 16, or the one last set for all jobs (the Format header). */
    static int defaultFormat() {
        try {
            int f = Integer.parseInt(STORE.get("default_format", "0"));
            return f >= 0 && f < Formats.PRESETS.length ? f : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    static void setDefaultFormat(int f) {
        try { STORE.put("default_format", Integer.toString(f)); } catch (Throwable t) { MOD.log("could not save the default format", t); }
    }

    /** Put between wildcards as they're added from the panel. */
    static String separator() { return STORE.get("separator", " - "); }
    static void setSeparator(String v) {
        try { STORE.put("separator", v == null ? "" : v); } catch (Throwable t) { MOD.log("could not save the separator", t); }
    }
    static int panelFolder() { return clamp(integer("panel_folder", 0), FOLDER_LABELS.length); }
    static void setPanelFolder(int v) { putInt("panel_folder", v); }

    /** Bars added after a clip's or time selection's end, so reverbs and delays ring out. */
    static final int[] TAIL_CHOICES = {0, 1, 2, 4};
    static int tailBars() {
        int v = integer("tail_bars", 1);
        return v < 0 ? 0 : Math.min(v, 16);
    }
    static void setTailBars(int v) { putInt("tail_bars", v); }

    static boolean busFx() { return bool("bus_fx", false); }
    static void setBusFx(boolean v) { putBool("bus_fx", v); }

    static boolean openFolderOnce() { return bool("open_folder_once", true); }
    static void setOpenFolderOnce(boolean v) { putBool("open_folder_once", v); }

    // ------------------------------------------------------------------ file names

    static int patternChoice() { return clamp(integer("pattern", 0), PATTERN_LABELS.length); }
    static void setPatternChoice(int v) { putInt("pattern", v); }

    static int existingChoice() { return clamp(integer("existing", 0), EXISTING_LABELS.length); }
    static void setExistingChoice(int v) { putInt("existing", v); }

    static FileNames.Existing existing() {
        return existingChoice() == 1 ? FileNames.Existing.OVERWRITE : FileNames.Existing.ADD_NUMBER;
    }

    /** The pattern for every exported file, or null to keep Bitwig's names (expanding wildcards in them). */
    static String pattern() {
        int c = patternChoice();
        if (c == 0) {
            return null;
        }
        if (c == PATTERN_CUSTOM) {
            return customPattern();
        }
        return PATTERN_LABELS[c];
    }

    /** The patterns file in the mod's data folder. */
    static Path patternsFile() {
        return MOD.resource("patterns").resolve("filename-patterns.txt");
    }

    /** The first line of the patterns file that isn't blank or a # comment; null if there is none. */
    static String customPattern() {
        try {
            List<String> lines = Files.readAllLines(patternsFile(), StandardCharsets.UTF_8);
            for (String line : lines) {
                String t = line.strip();
                if (!t.isEmpty() && !t.startsWith("#")) {
                    return t;
                }
            }
        } catch (IOException | RuntimeException e) {
            MOD.log("could not read the patterns file", e);
        }
        return null;
    }

    // ------------------------------------------------------------------ normalizing

    static int modeChoice() { return clamp(integer("normalize", 0), MODE_LABELS.length); }
    static void setModeChoice(int v) { putInt("normalize", v); }

    static double peakTarget() { return number("peak_target", -1.0); }
    static void setPeakTarget(double v) { putNumber("peak_target", v); }

    static double truePeakTarget() { return number("true_peak_target", -1.0); }
    static void setTruePeakTarget(double v) { putNumber("true_peak_target", v); }

    static double loudnessTarget() { return number("loudness_target", -14.0); }
    static void setLoudnessTarget(double v) { putNumber("loudness_target", v); }

    static double rmsTarget() { return number("rms_target", -18.0); }
    static void setRmsTarget(double v) { putNumber("rms_target", v); }

    static boolean together() { return bool("together", false); }
    static void setTogether(boolean v) { putBool("together", v); }

    static boolean onlyDown() { return bool("only_down", false); }
    static void setOnlyDown(boolean v) { putBool("only_down", v); }

    static boolean limitPeaks() { return bool("limit_peaks", true); }
    static void setLimitPeaks(boolean v) { putBool("limit_peaks", v); }

    static double ceiling() { return number("ceiling", -1.0); }
    static void setCeiling(double v) { putNumber("ceiling", v); }

    /** The normalize options as they are now. */
    static Normalizer.Options normalizeOptions() {
        Normalizer.Mode mode = Normalizer.Mode.values()[modeChoice()];
        double target = switch (mode) {
            case PEAK -> peakTarget();
            case TRUE_PEAK -> truePeakTarget();
            case LOUDNESS -> loudnessTarget();
            case RMS -> rmsTarget();
            default -> 0;
        };
        return new Normalizer.Options(mode, target, together(), onlyDown(), limitPeaks(), ceiling());
    }

    /** The normalize options with this mode (a job's), the rest as in Settings. */
    static Normalizer.Options normalizeOptions(int modeIndex) {
        Normalizer.Mode mode = Normalizer.Mode.values()[modeIndex < 0 || modeIndex >= MODE_LABELS.length ? 0 : modeIndex];
        double target = switch (mode) {
            case PEAK -> peakTarget();
            case TRUE_PEAK -> truePeakTarget();
            case LOUDNESS -> loudnessTarget();
            case RMS -> rmsTarget();
            default -> 0;
        };
        return new Normalizer.Options(mode, target, together(), onlyDown(), limitPeaks(), ceiling());
    }

    static boolean normalizing() {
        return modeChoice() != Normalizer.Mode.OFF.ordinal();
    }

    // ------------------------------------------------------------------ storage

    private static boolean bool(String key, boolean fallback) {
        try {
            return STORE.getBoolean(key, fallback);
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static void putBool(String key, boolean v) {
        try {
            STORE.putBoolean(key, v);
        } catch (Throwable t) {
            MOD.log("could not save " + key, t);
        }
    }

    private static int integer(String key, int fallback) {
        try {
            return STORE.getInt(key, fallback);
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static void putInt(String key, int v) {
        try {
            STORE.putInt(key, v);
        } catch (Throwable t) {
            MOD.log("could not save " + key, t);
        }
    }

    private static double number(String key, double fallback) {
        try {
            String s = STORE.get(key, null);
            return s == null ? fallback : Double.parseDouble(s);
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static void putNumber(String key, double v) {
        try {
            STORE.put(key, String.format(Locale.ROOT, "%.2f", v));
        } catch (Throwable t) {
            MOD.log("could not save " + key, t);
        }
    }

    private static int clamp(int v, int count) {
        return v < 0 || v >= count ? 0 : v;
    }
}
