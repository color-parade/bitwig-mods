package com.colorparade.batchrender;

import bitwig.obf.XuP; // Export Audio's MP3 quality (LOW, MEDIUM, HIGH, MAX)
import bitwig.obf.rll; // the render settings an export task runs with
import bitwig.obf.yvd; // Export Audio's WAV bit depth (INT16, INT24, FLOAT32)
import bitwig.obf.zN;  // Export Audio's FLAC bit depth (BIT16, BIT24)
import com.bitwig.flt.document.core.master.Gcs; // the render settings' formats

/** The Format column: a job's file type and bit depth, set on Bitwig's own render settings before it renders. */
final class Formats {
    private Formats() {
    }

    /** One choice: which formats, and their depth or quality (names as Bitwig's enums have them). */
    record Preset(String label, boolean wav, String wavDepth, boolean flac, String flacDepth, boolean mp3) {
    }

    static final Preset[] PRESETS = {
        new Preset("WAV 16", true, "INT16", false, null, false),
        new Preset("WAV 24", true, "INT24", false, null, false),
        new Preset("WAV 32f", true, "FLOAT32", false, null, false),
        new Preset("FLAC 16", false, null, true, "BIT16", false),
        new Preset("FLAC 24", false, null, true, "BIT24", false),
        new Preset("MP3", false, null, false, null, true),
        new Preset("WAV 24 + MP3", true, "INT24", false, null, true),
    };

    /** An object's own settings: its on/off switches, numbers and choices (nothing else), with the fields. */
    static java.util.Map<java.lang.reflect.Field, Object> snapshot(Object o) {
        java.util.Map<java.lang.reflect.Field, Object> out = new java.util.HashMap<>();
        if (o == null) return out;
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getName().startsWith("com.bitwig.ramona.")) break; // the settings' own fields, not the document machinery's
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                Class<?> t = f.getType();
                if (!(t.isPrimitive() || t.isEnum())) continue;
                try {
                    f.setAccessible(true);
                    out.put(f, f.get(o));
                } catch (Throwable ignored) {
                    // not this one
                }
            }
        }
        return out;
    }

    private static void restore(Object o, java.util.Map<java.lang.reflect.Field, Object> values) {
        for (java.util.Map.Entry<java.lang.reflect.Field, Object> e : values.entrySet()) {
            try {
                if (e.getKey().getDeclaringClass().isInstance(o)) e.getKey().set(o, e.getValue());
            } catch (Throwable ignored) {
                // not this one
            }
        }
    }

    /**
     * New render settings for one render, made as Export Audio makes them and set as the job's were
     * when it was added: Bitwig's settings serve one export task only, so a second pass (or a
     * duplicate of the job) reusing them fails. On the document thread.
     */
    static rll fresh(Job job) {
        rll settings = rll.Bqk(); // as Export Audio makes them
        restore(settings, job.settingsValues);
        try {
            restore(settings.kwH(), job.formatValues);
        } catch (Throwable t) {
            Config.MOD.log("could not copy job " + job.number + "'s formats", t);
        }
        return settings;
    }

    /**
     * The preset matching the formats chosen in Export Audio (WAV 32-bit float, FLAC 24 ...), or -1
     * when none does (Opus, Vorbis, several formats at once).
     */
    static int presetFor(rll settings) {
        try {
            Gcs g = settings.kwH();
            boolean wav = g.VNw(), flac = g.XnJ(), mp3 = g.CtA();
            if (g.qJX() || g.fmw()) return -1; // Vorbis or Opus
            String wavDepth = wav ? g.PJ3().name() : null;
            String flacDepth = flac ? g.SQL().name() : null;
            for (int i = 0; i < PRESETS.length; i++) {
                Preset p = PRESETS[i];
                if (p.wav() == wav && p.flac() == flac && p.mp3() == mp3
                        && (!wav || p.wavDepth().equals(wavDepth)) && (!flac || p.flacDepth().equals(flacDepth))) {
                    return i;
                }
            }
        } catch (Throwable t) {
            Config.MOD.log("could not read Export Audio's formats", t);
        }
        return -1;
    }

    /** Sets the job's format on the render settings, just before it renders. On the document thread. */
    static void apply(Job job, rll settings) {
        Gcs g;
        try {
            g = settings.kwH(); // the settings' formats
        } catch (Throwable t) {
            Config.MOD.log("could not read job " + job.number + "'s formats", t);
            return;
        }
        if (job.format < 0 || job.format >= PRESETS.length) return;
        Preset p = PRESETS[job.format];
        try {
            g.JTf(p.wav());
            if (p.wav()) g.beI(yvd.valueOf(p.wavDepth()));
            g.gNZ(p.flac());
            if (p.flac()) g.beI(zN.valueOf(p.flacDepth()));
            g.SQL(p.mp3());
            if (p.mp3()) g.beI(XuP.valueOf("MAX"));
            g.dvk(false); // Ogg Vorbis off
            g.scr(false); // Opus off
        } catch (Throwable t) {
            Config.MOD.log("could not set job " + job.number + "'s format", t);
        }
    }

    /** The WAV flag the export task is made with. */
    static boolean wave(Job job) {
        return job.format < 0 || job.format >= PRESETS.length ? job.wave : PRESETS[job.format].wav();
    }
}
