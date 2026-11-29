package com.colorparade.batchrender;

import java.io.File;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Reaper-style wildcards for exported file names. Plain Java: no Bitwig names.
 *
 * A pattern is a file name without its extension, e.g. {@code $project - $tracknumber $track}.
 * A {@code /} in a pattern makes sub-folders inside the export folder. The extension Bitwig chose
 * is always kept.
 */
public final class FileNames {
    /** The four custom wildcards' texts ($custom1 to $custom4), as set in the panel. */
    static volatile String[] CUSTOM = {"", "", "", ""};

    private FileNames() {
    }

    /** File-name extensions Bitwig's export can write; kept as they are. */
    private static final Set<String> AUDIO_EXTENSIONS = Set.of("wav", "wave", "flac", "ogg", "mp3", "aif", "aiff", "mid", "midi");

    /** Every wildcard, for the README, the patterns file and Show Wildcards. */
    public static final String[][] WILDCARDS = {
        {"$project", "the project's file name, without .bwproject"},
        {"$track", "the track's name (Master for the master)"},
        {"$tracknumber", "the track's position in the project, 01, 02, ... (00 for the master)"},
        {"$index", "the file's position in this export, 01, 02, ..."},
        {"$count", "how many files this export writes"},
        {"$orig", "the name Bitwig gave the file"},
        {"$folder", "the name of the folder chosen in Export Audio"},
        {"$job", "the job's number in Batch Render (1 for an export rendered at once)"},
        {"$range", "the job's bars, bars 9-17"},
        {"$type", "the job's type: Clip, Time selection, Tracks"},
        {"$group", "the group the track is in (empty when it isn't in one)"},
        {"$topgroup", "the outermost group the track is in"},
        {"$clip", "the clip's name (the track's name if the clip has none, or for other jobs)"},
        {"$region", "the cue names of the job's range (Intro-Drop), or a cue section's name"},
        {"$date", "today, 2026-11-22"},
        {"$time", "the time the job started, 14-05-09"},
        {"$year", "2026"}, {"$month", "11"}, {"$day", "22"},
        {"$hour", "14"}, {"$minute", "05"}, {"$second", "09"},
        {"$custom1", "your own text 1 (set it in the panel's wildcard list)"},
        {"$custom2", "your own text 2"},
        {"$custom3", "your own text 3"},
        {"$custom4", "your own text 4"},
        {"$$", "a literal $"},
    };

    /** What one file's wildcards expand to. */
    public record Values(String project, String track, int trackNumber, int index, int count,
                         String orig, String folder, int job, LocalDateTime time, String range, String type,
                         String clip, String region, String group, String topGroup) {
        public Values(String project, String track, int trackNumber, int index, int count,
                      String orig, String folder, int job, LocalDateTime time, String range, String type,
                      String clip, String region) {
            this(project, track, trackNumber, index, count, orig, folder, job, time, range, type, clip, region, "", "");
        }

        public Values(String project, String track, int trackNumber, int index, int count,
                      String orig, String folder, int job, LocalDateTime time, String range, String type, String clip) {
            this(project, track, trackNumber, index, count, orig, folder, job, time, range, type, clip,
                    "Cue section".equals(type) ? clip : "");
        }
        public Values(String project, String track, int trackNumber, int index, int count,
                      String orig, String folder, int job, LocalDateTime time) {
            this(project, track, trackNumber, index, count, orig, folder, job, time, "", "", "", "");
        }

        public Values(String project, String track, int trackNumber, int index, int count,
                      String orig, String folder, int job, LocalDateTime time, String range, String type) {
            this(project, track, trackNumber, index, count, orig, folder, job, time, range, type, "", "");
        }
    }

    /** The parts of a file name: the name without its audio extension, and the extension (with its dot, or ""). */
    public record Split(String stem, String extension) {
    }

    public static Split split(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot > 0) {
            String ext = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
            if (AUDIO_EXTENSIONS.contains(ext)) {
                return new Split(fileName.substring(0, dot), fileName.substring(dot));
            }
        }
        return new Split(fileName, "");
    }

    /** True when the text has a wildcard in it. */
    public static boolean hasWildcard(String text) {
        if (text == null) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String[] w : WILDCARDS) {
            if (lower.contains(w[0])) {
                return true;
            }
        }
        return false;
    }

    /** Expands the wildcards in {@code pattern}. Unknown {@code $words} are left as they are. */
    public static String expand(String pattern, Values v) {
        return expand(pattern, v, null);
    }

    /** The first of the characters that stand in for a wildcard's value while the name is tidied. */
    private static final char MARK = '\uE000';

    /**
     * Expands the wildcards. With marks, each non-empty value is written as one stand-in character
     * (its text is added to marks), so tidying the name only touches the pattern's own text: a
     * track named "Drums_-_Hats" keeps its "_-_".
     */
    private static String expand(String pattern, Values v, List<String> marks) {
        Map<String, String> map = new TreeMap<>((a, b) -> b.length() != a.length() ? b.length() - a.length() : a.compareTo(b));
        LocalDateTime t = v.time();
        map.put("$$", "\u0000");
        map.put("$project", v.project());
        map.put("$track", v.track());
        map.put("$tracknumber", two(v.trackNumber()));
        map.put("$index", two(v.index()));
        map.put("$count", Integer.toString(v.count()));
        map.put("$orig", v.orig());
        map.put("$folder", v.folder());
        map.put("$job", Integer.toString(v.job()));
        map.put("$range", v.range() == null ? "" : v.range());
        map.put("$type", v.type() == null ? "" : v.type());
        map.put("$clip", v.clip() == null || v.clip().isBlank() ? v.track() : v.clip());
        map.put("$region", v.region() == null ? "" : v.region());
        map.put("$group", v.group() == null ? "" : v.group());
        map.put("$topgroup", v.topGroup() == null ? "" : v.topGroup());
        String[] custom = CUSTOM;
        for (int i = 0; i < custom.length; i++) map.put("$custom" + (i + 1), custom[i] == null ? "" : custom[i]);
        map.put("$date", String.format(Locale.ROOT, "%04d-%02d-%02d", t.getYear(), t.getMonthValue(), t.getDayOfMonth()));
        map.put("$time", String.format(Locale.ROOT, "%02d-%02d-%02d", t.getHour(), t.getMinute(), t.getSecond()));
        map.put("$year", String.format(Locale.ROOT, "%04d", t.getYear()));
        map.put("$month", two(t.getMonthValue()));
        map.put("$day", two(t.getDayOfMonth()));
        map.put("$hour", two(t.getHour()));
        map.put("$minute", two(t.getMinute()));
        map.put("$second", two(t.getSecond()));

        StringBuilder out = new StringBuilder();
        int i = 0;
        outer:
        while (i < pattern.length()) {
            char c = pattern.charAt(i);
            if (c == '$') {
                for (Map.Entry<String, String> e : map.entrySet()) { // longest first: $tracknumber before $track
                    String key = e.getKey();
                    if (pattern.regionMatches(true, i, key, 0, key.length())) {
                        String value = e.getValue() == null ? "" : e.getValue();
                        // a value is one name: a / in a track name must not make a folder
                        String text = key.equals("$$") ? value : cleanPart(value);
                        if (marks != null && !text.isEmpty() && marks.size() < 6000) {
                            out.append((char) (MARK + marks.size()));
                            marks.add(text);
                        } else {
                            out.append(text);
                        }
                        i += key.length();
                        continue outer;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString().replace('\u0000', '$');
    }

    private static String two(int n) {
        return n < 10 && n >= 0 ? "0" + n : Integer.toString(n);
    }

    /** Characters no file system takes in a name are replaced with _. Keeps / as a folder separator out. */
    static String cleanPart(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) { // a run of spaces, tabs or line breaks: one space
                if (b.length() > 0 && b.charAt(b.length() - 1) != ' ') b.append(' ');
                continue;
            }
            b.append(c < 32 || "\\/:*?\"<>|".indexOf(c) >= 0 ? '_' : c);
        }
        return b.toString();
    }

    /**
     * The relative path an expanded pattern gives: each folder part cleaned and trimmed, empty
     * parts, "." and ".." dropped (a pattern can't leave the export folder). Never empty.
     */
    /** Separators left over by empty wildcards ($group outside a group): "A -  - B" to "A - B", none at the ends. */
    static String tidy(String name) {
        String c = name.replaceAll("(\\s*[-_.]\\s*)(?:[-_.]\\s*)+", "$1");
        c = c.replaceAll("\\s{2,}", " ");
        return c.replaceAll("^[\\s\\-_.]+|[\\s\\-_]+$", "");
    }

    static String cleanRelative(String expanded) {
        String[] parts = expanded.replace('\\', '/').split("/");
        List<String> kept = new ArrayList<>();
        for (String p : parts) {
            String c = tidy(cleanPart(p)).strip();
            while (c.endsWith(".")) { // Windows drops trailing dots
                c = c.substring(0, c.length() - 1).strip();
            }
            if (!c.isEmpty() && !c.equals("..")) {
                kept.add(c);
            }
        }
        if (kept.isEmpty()) {
            kept.add("untitled");
        }
        return String.join(File.separator, kept);
    }

    /**
     * The new path for one of Bitwig's export paths.
     *
     * @param original Bitwig's path
     * @param pattern  the pattern to use, or null to only expand wildcards already in Bitwig's name
     */
    public static File rename(File original, String pattern, Values values) {
        File folder = original.getParentFile();
        Split split = split(original.getName());
        String use = pattern != null ? pattern : split.stem();
        if (!hasWildcard(use)) {
            return original;
        }
        List<String> marks = new ArrayList<>();
        String relative = cleanRelative(expand(use, values, marks));
        StringBuilder named = new StringBuilder(relative.length());
        for (int i = 0; i < relative.length(); i++) {
            char c = relative.charAt(i);
            int k = c - MARK;
            if (k >= 0 && k < marks.size()) named.append(marks.get(k).replace('\u0000', '$'));
            else named.append(c);
        }
        relative = named.toString().strip();
        if (relative.isEmpty()) relative = "untitled";
        return new File(folder, relative + split.extension());
    }

    /** What to do when a new name is already taken. */
    public enum Existing { ADD_NUMBER, OVERWRITE }

    /**
     * Makes the paths of one export unique among themselves and, with ADD_NUMBER, against files
     * already on disk ("Bass 2.wav"). Paths Bitwig chose itself (unchanged) are left alone:
     * Export Audio already asked about those.
     */
    public static File[] unique(File[] originals, File[] wanted, Existing existing) {
        return unique(originals, wanted, existing, true);
    }

    /**
     * Names no other file of the job has, and (with Add a number) no file on disk has. With
     * bitwigAsked, a name Bitwig chose itself is left alone: Export Audio already asked about it.
     */
    public static File[] unique(File[] originals, File[] wanted, Existing existing, boolean bitwigAsked) {
        File[] out = new File[wanted.length];
        Set<String> taken = new HashSet<>();
        for (int i = 0; i < wanted.length; i++) {
            File f = wanted[i];
            boolean renamed = !bitwigAsked || !f.equals(originals[i]);
            File candidate = f;
            int n = 2;
            while (taken.contains(key(candidate))
                    || (renamed && existing == Existing.ADD_NUMBER && anyExists(candidate))) {
                Split s = split(f.getName());
                candidate = new File(f.getParentFile(), s.stem() + " " + n + s.extension());
                n++;
            }
            taken.add(key(candidate));
            out[i] = candidate;
        }
        return out;
    }

    /** A file that exists with this name, or (when Bitwig adds the extension itself) with any audio extension. */
    static boolean anyExists(File f) {
        if (f.exists()) {
            return true;
        }
        return !outputs(f).isEmpty();
    }

    private static String key(File f) {
        return f.getAbsolutePath().toLowerCase(Locale.ROOT);
    }

    /**
     * The files an export wrote for one path: the path itself, or, when Bitwig added the extension
     * (one per format), every file next to it named "stem.ext" with an audio extension.
     */
    public static List<File> outputs(File path) {
        List<File> found = new ArrayList<>();
        if (path.isFile()) {
            found.add(path);
            return found;
        }
        File folder = path.getParentFile();
        File[] list = folder == null ? null : folder.listFiles();
        if (list == null) {
            return found;
        }
        String stem = split(path.getName()).stem();
        for (File f : list) {
            Split s = split(f.getName());
            if (f.isFile() && !s.extension().isEmpty() && s.stem().equals(stem)) {
                found.add(f);
            }
        }
        return found;
    }

    /** "project" for "/a/b/project.bwproject"; the folder's name for a folder; "" for null. */
    public static String projectName(String projectPath) {
        if (projectPath == null || projectPath.isBlank()) {
            return "";
        }
        File f = new File(projectPath);
        String name = f.getName();
        if (name.toLowerCase(Locale.ROOT).endsWith(".bwproject")) {
            name = name.substring(0, name.length() - ".bwproject".length());
        }
        return name;
    }
}
