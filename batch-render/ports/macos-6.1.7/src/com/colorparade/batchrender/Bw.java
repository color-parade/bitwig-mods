package com.colorparade.batchrender;

import bitwig.obf.EaH; // a boolean value that holds a switch
import bitwig.obf.EcE; // a boolean switch (get, set)
import bitwig.obf.ZWV; // a track's mixer section (volume, pan, mute, solo)
import bitwig.obf.rll; // the render settings an export task runs with
import bitwig.obf.vT; // where a render taps a track: before the effects, before the fader, after it ...
import bitwig.obf.PiT; // a track in the project (audio, instrument, hybrid, group, effect, master)
import com.bitwig.flt.document.core.iface.bMt; // a project (its file path)
import com.bitwig.flt.document.core.master.CmH; // the project document
import com.bitwig.ramona.core.ClS; // the document's host: runs work later on the document thread
import com.bitwig.ramona.core.oey; // a document context, entered while that work runs

import java.util.List;

/**
 * Every call into Bitwig outside the hooks and the export task, in one place. Bitwig 6.1.4
 * (Windows) names, each with what it is.
 */
final class Bw {
    private Bw() {
    }

    /** The track's name as Bitwig shows it; "" if it has none. */
    static String trackName(Object track) {
        try {
            if (track instanceof PiT t) {
                String name = t.cb_(); // the track's displayed name
                return name == null ? "" : name;
            }
        } catch (Throwable t) {
            Config.MOD.log("could not read a track's name", t);
        }
        return "";
    }

    /** The group tracks a track is in, the nearest first. */
    static java.util.List<Object> groupTracks(Object track) {
        java.util.List<Object> out = new java.util.ArrayList<>();
        Object at = track instanceof com.bitwig.ramona.core.ytz doc ? doc.K_() : null;
        for (int i = 0; i < 24 && at != null; i++) {
            // a group is a track list (its tracks' owner) with a channel of its own; the root's is the master
            if (at instanceof com.bitwig.flt.document.core.iface.WIc group && !(at instanceof com.bitwig.flt.document.core.iface.uVN)) {
                Object channel = null;
                try {
                    channel = group.np2(); // the group's own track
                } catch (Throwable ignored) {
                    // none
                }
                if (channel != null && channel != track && !out.contains(channel)) out.add(channel);
            }
            at = at instanceof com.bitwig.ramona.core.ytz doc ? doc.K_() : null;
        }
        return out;
    }

    /** The names of the groups a track is in, the nearest first. */
    static java.util.List<String> groups(Object track) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (Object group : groupTracks(track)) {
            String n = trackName(group);
            if (!n.isBlank()) out.add(n);
        }
        return out;
    }

    /** A clip's name as the arranger shows it; "" when it has none. */
    static String clipName(Object clip) {
        try {
            if (clip instanceof bitwig.obf.ogn c) {
                String name = c.CKj(); // the clip's name
                return name == null ? "" : name.strip();
            }
        } catch (Throwable t) {
            Config.MOD.log("could not read a clip's name", t);
        }
        return "";
    }

    /** Every track in the project, groups' contents included, in the project's order. */
    static List<?> allTracks(CmH document) {
        try {
            List<?> list = document.svk().vlg(); // the project's track list, flattened
            return list == null ? List.of() : list;
        } catch (Throwable t) {
            Config.MOD.log("could not list the project's tracks", t);
            return List.of();
        }
    }

    /**
     * Runs r inside an edit of the document (as a click in Bitwig's interface does), opening one only
     * when none is open: Bitwig's export task reads the open edit when it's made, and a job started
     * when the previous render finished has none.
     */
    static void inEdit(CmH document, Runnable r) {
        boolean open = false;
        try {
            if (com.bitwig.ramona.core.ClS.Gef((com.bitwig.ramona.core.jyE) document) == null) {
                document.beI("Batch Render", false);
                open = true;
            }
        } catch (Throwable t) {
            Config.MOD.log("could not open an edit; starting without one", t);
        }
        try {
            r.run();
        } finally {
            if (open) document.beI(false);
        }
    }

    /** Seconds between two positions in beats, by the project's tempo map (tempo changes included); NaN if unknown. */
    static double seconds(CmH document, double fromBeats, double toBeats) {
        try {
            bitwig.obf.OnD transport = document.XzC(); // the transport: converts beats and seconds
            // one of its two conversions is beats -> seconds: at any tempo over 60 bpm a beat is under a second
            boolean first = transport.MgQ(4.0) <= transport.BBg(4.0);
            double a = first ? transport.MgQ(fromBeats) : transport.BBg(fromBeats);
            double b = first ? transport.MgQ(toBeats) : transport.BBg(toBeats);
            return b - a;
        } catch (Throwable t) {
            return Double.NaN;
        }
    }

    /** "3:42" (or "1:02:03"); "" when unknown. */
    static String clock(double seconds) {
        if (Double.isNaN(seconds) || seconds < 0) return "";
        long s = Math.round(seconds);
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }

    /** The project's effect (return) tracks. */
    static List<?> effectTracks(CmH document) {
        try {
            List<?> list = document.EVg().iUU(); // the root group's effect tracks
            return list == null ? List.of() : list;
        } catch (Throwable t) {
            return List.of();
        }
    }

    /** The master track, or null. */
    static Object master(CmH document) {
        try {
            return document.EVg().np2(); // the root group's master channel
        } catch (Throwable t) {
            return null;
        }
    }

    /** The project's file path as Bitwig reports it, or null for a project never saved. */
    static String projectPath(CmH document) {
        try {
            return ((bMt) document).ckt(); // the project's file
        } catch (Throwable t) {
            return null;
        }
    }

    /** Runs {@code work} later on the document's thread, inside the document's context. */
    /** Each document's last known work context, for work started from a thread that has none (after normalizing, say). */
    private static final java.util.Map<Object, oey> CONTEXTS = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /** Notes the document's current work context, when there is one (call from Bitwig's own callbacks). */
    static void rememberContext(CmH document) {
        try {
            oey context = document.waj().af();
            if (context != null) CONTEXTS.put(document, context);
        } catch (Throwable ignored) {
            // none
        }
    }

    static void onDocumentThread(CmH document, Runnable work) {
        ClS host = document.waj(); // the document's host
        oey now = host.af(); // the context the document's work runs in
        if (now != null) CONTEXTS.put(document, now);
        oey context = now != null ? now : CONTEXTS.get(document); // none here: the last one seen
        host.asyncExec(() -> {
            host.beI(context); // enter the document's context
            try {
                work.run();
            } catch (Throwable t) {
                Config.MOD.log("work on the document thread failed", t);
            } finally {
                host.kwH(); // leave it
            }
        });
    }

    /** Bitwig's own export error message, shown the way Export Audio shows its errors. */
    static void exportError(CmH document, String text) {
        try {
            document.dvk(text); // the document's export error message
        } catch (Throwable ignored) {
            // the message is a courtesy
        }
    }

    // ------------------------------------------------------------------ solo, for stems through the master

    /** True when the track is soloed. */
    static boolean solo(PiT track) {
        return mixer(track).tWW(); // its solo state
    }

    /** Solos or unsolos the track. Solo isn't an Undo step in Bitwig. */
    static void setSolo(PiT track, boolean on) {
        mixer(track).Gef(on); // solo
    }

    /** The project's Solo as Cue switch. */
    static boolean soloAsCue(CmH document) {
        return document.zs();
    }

    static void setSoloAsCue(CmH document, boolean on) {
        document.Jvg(on);
    }

    static final int TAP_PRE_FX = 0, TAP_PRE_FADER = 1, TAP_POST_FADER = 2;

    /** Where the settings tap the tracks: TAP_PRE_FX, TAP_PRE_FADER or TAP_POST_FADER. */
    static int tap(rll settings) {
        try {
            vT t = settings.Gef; // the tap point
            return t == vT.beI ? TAP_PRE_FX : t == vT.Gef ? TAP_PRE_FADER : TAP_POST_FADER;
        } catch (Throwable e) {
            return TAP_POST_FADER;
        }
    }

    static void setTap(rll settings, int tap) {
        settings.Gef(tap == TAP_PRE_FX ? vT.beI : tap == TAP_PRE_FADER ? vT.Gef : vT.sCA); // before the effects, before the fader, after it
    }

    /** Renders tap the master after its fader, whatever Export Audio's Pre-fader says. */
    static void tapAfterFader(rll settings) {
        settings.Gef(vT.sCA); // after the fader
    }

    // ------------------------------------------------------------------ mute, and the mix snapshot

    /** The track's mute switch (a boolean value), as Bitwig's controller API reaches it. */
    private static Object muteValue(PiT track) {
        return mixer(track).Bqk(); // the mute atom
    }

    /** True when muted; null when the mute can't be read. */
    static Boolean mute(PiT track) {
        Object v = muteValue(track);
        if (v instanceof EcE b) return b.Anf(); // its value
        if (v instanceof EaH a) return a.GwM().getBoolValue();
        return null;
    }

    static boolean setMute(PiT track, boolean on) {
        Object v = muteValue(track);
        if (v instanceof EcE b) {
            b.beI(on); // set it
            return true;
        }
        if (v instanceof EaH a) {
            a.GwM().setBoolValue(on);
            return true;
        }
        return false;
    }

    /** Every track's solo and mute now: {solo, mute}, mute null when unreadable. */
    static java.util.Map<Object, Boolean[]> mixSnapshot(CmH document) {
        java.util.Map<Object, Boolean[]> map = new java.util.LinkedHashMap<>();
        java.util.List<Object> all = new java.util.ArrayList<>(allTracks(document));
        Object master = master(document);
        if (master != null && !all.contains(master)) all.add(master);
        for (Object t : all) {
            if (t instanceof PiT track) {
                try {
                    map.put(track, new Boolean[] {solo(track), mute(track)});
                } catch (Throwable e) {
                    Config.MOD.log("could not read a track's solo or mute", e);
                }
            }
        }
        return map;
    }

    /** Sets every track in the snapshot that is still in the project to its solo and mute. */
    static void applyMix(CmH document, java.util.Map<Object, Boolean[]> snapshot) {
        List<?> current = allTracks(document);
        Object master = master(document);
        for (java.util.Map.Entry<Object, Boolean[]> e : snapshot.entrySet()) {
            if (!(e.getKey() instanceof PiT track) || (track != master && !current.contains(track))) continue;
            try {
                if (e.getValue()[0] != null && solo(track) != e.getValue()[0]) setSolo(track, e.getValue()[0]);
                Boolean m = e.getValue()[1];
                if (m != null && !m.equals(mute(track))) setMute(track, m);
            } catch (Throwable t) {
                Config.MOD.log("could not set a track's solo or mute", t);
            }
        }
    }

    /** The project's name as Bitwig shows it, or null. */
    static String projectName(CmH document) {
        try {
            String path = document.iEE(); // the project's file, as Bitwig names its tab after it
            if (path == null || path.isBlank()) {
                return "Untitled";
            }
            String n = FileNames.projectName(path);
            return n.isBlank() ? null : n;
        } catch (Throwable t) {
            return null;
        }
    }

    private static ZWV mixer(PiT track) {
        return track.LYs(); // the track's mixer section
    }
}
