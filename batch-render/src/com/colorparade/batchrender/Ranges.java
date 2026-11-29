package com.colorparade.batchrender;

import bitwig.obf.DzC; // a cue marker (start ie(), its section's end oiY(), name beI())
import com.bitwig.flt.document.core.master.g2L;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A job's range from cue markers ("Intro", "Intro - Drop") or bars ("9-17"). */
final class Ranges {
    private Ranges() {
    }

    /** A cue marker's section: from the marker to the next one (or the arrangement's end). */
    record Section(String name, double from, double to) {
    }

    /** A range picked or typed: start and end in beats (no tail), and its name ("Intro-Drop"), or null for bars. */
    record Range(double from, double to, String name) {
    }

    /** The project's cue sections in order. */
    static List<Section> sections(g2L document) {
        List<Section> out = new ArrayList<>();
        for (DzC cue : SelectionAdd.cues(document)) {
            try {
                if (cue.QWG() > cue.x3t()) out.add(new Section(SelectionAdd.cueName(cue), cue.x3t(), cue.QWG()));
            } catch (Throwable t) {
                Config.MOD.log("could not read a cue marker", t);
            }
        }
        out.sort(Comparator.comparingDouble(Section::from));
        return out;
    }

    /** From section a to section b (either order): a's start to b's end, named "A" or "A-B". */
    static Range span(Section a, Section b) {
        Section first = a.from() <= b.from() ? a : b, last = first == a ? b : a;
        String name = first == last ? first.name() : first.name() + "-" + last.name();
        return new Range(first.from(), Math.max(first.to(), last.to()), name);
    }

    private static final Pattern BARS = Pattern.compile("^\\s*(?:bars?\\s*)?(\\d+(?:\\.\\d+)?)\\s*(?:-|–|to)\\s*(\\d+(?:\\.\\d+)?)\\s*$",
            Pattern.CASE_INSENSITIVE);

    /** "9-17", "bars 9-17", "Intro", "Intro - Drop", "intro to drop"; null when it can't tell. */
    static Range parse(String text, List<Section> sections) {
        if (text == null || text.isBlank()) return null;
        Matcher m = BARS.matcher(text);
        if (m.matches()) {
            double a = (Double.parseDouble(m.group(1)) - 1) * 4, b = (Double.parseDouble(m.group(2)) - 1) * 4;
            return b > a ? new Range(a, b, null) : null;
        }
        Section whole = find(text, sections);
        if (whole != null) return span(whole, whole);
        String lower = text.toLowerCase(Locale.ROOT);
        for (String sep : new String[] {" to ", " - ", " – ", "–", "-", ".."}) {
            for (int at = lower.indexOf(sep); at >= 0; at = lower.indexOf(sep, at + 1)) {
                Section a = find(text.substring(0, at), sections), b = find(text.substring(at + sep.length()), sections);
                if (a != null && b != null) return span(a, b);
            }
        }
        return null;
    }

    private static Section find(String name, List<Section> sections) {
        String n = name.strip();
        for (Section s : sections) if (s.name().equalsIgnoreCase(n)) return s;
        for (Section s : sections) if (s.name().toLowerCase(Locale.ROOT).startsWith(n.toLowerCase(Locale.ROOT)) && n.length() >= 2) return s;
        return null;
    }
}
