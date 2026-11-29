package com.colorparade.batchrender;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Normalizes rendered WAV files, as Reaper's render dialog does. Plain Java: no Bitwig names.
 *
 * Each file is measured, a gain is worked out from the target (and the ceiling), and the gain is
 * written to a copy that then replaces the file, so a failure never leaves half a file.
 */
public final class Normalizer {
    public enum Mode {
        OFF("Off"), PEAK("Peak (dBFS)"), TRUE_PEAK("True peak (dBTP)"), LOUDNESS("Loudness (LUFS-I)"), RMS("RMS (dB)");

        public final String label;

        Mode(String label) {
            this.label = label;
        }
    }

    /** What to do. Targets and the ceiling are in dB (LUFS for loudness). */
    public record Options(Mode mode, double target, boolean together, boolean onlyDown,
                          boolean limitPeaks, double ceiling) {
    }

    /** What happened to one file. */
    public record Result(File file, boolean changed, String text) {
    }

    private Normalizer() {
    }

    /** Normalizes the files. Never throws: every problem is one file's result. */
    public static List<Result> normalize(List<File> files, Options o) {
        List<Result> results = new ArrayList<>();
        if (o.mode() == Mode.OFF || files.isEmpty()) {
            return results;
        }
        List<File> wavs = new ArrayList<>();
        List<Wav> formats = new ArrayList<>();
        List<Meter> meters = new ArrayList<>();
        boolean wantTp = o.mode() == Mode.TRUE_PEAK || o.limitPeaks();
        for (File f : files) {
            try {
                Wav wav = Wav.open(f);
                if (wav == null) {
                    results.add(new Result(f, false, "not normalized: only WAV files can be (" + f.getName() + ")"));
                    continue;
                }
                Meter m = new Meter(wav.channels, wav.sampleRate, wantTp);
                wav.read(f, m);
                wavs.add(f);
                formats.add(wav);
                meters.add(m);
            } catch (Throwable t) {
                results.add(new Result(f, false, "could not read " + f.getName() + ": " + t.getMessage()));
            }
        }
        if (wavs.isEmpty()) {
            return results;
        }
        if (o.together()) {
            double measured = measure(meters, o.mode());
            double top = topPeak(meters);
            double gain = gainDb(measured, top, o);
            for (int i = 0; i < wavs.size(); i++) {
                results.add(apply(wavs.get(i), formats.get(i), gain, measured, o, " (all files by the same amount)"));
            }
        } else {
            for (int i = 0; i < wavs.size(); i++) {
                Meter m = meters.get(i);
                double measured = measure(List.of(m), o.mode());
                double gain = gainDb(measured, topPeak(List.of(m)), o);
                results.add(apply(wavs.get(i), formats.get(i), gain, measured, o, ""));
            }
        }
        return results;
    }

    /** The level that is compared with the target. */
    static double measure(List<Meter> meters, Mode mode) {
        switch (mode) {
            case PEAK: {
                double p = 0;
                for (Meter m : meters) p = Math.max(p, m.peak);
                return Meter.db(p);
            }
            case TRUE_PEAK: {
                double p = 0;
                for (Meter m : meters) p = Math.max(p, m.truePeak());
                return Meter.db(p);
            }
            case LOUDNESS: {
                List<Double> all = new ArrayList<>();
                for (Meter m : meters) all.addAll(m.blocks);
                return Meter.integrated(all);
            }
            case RMS: {
                double sum = 0;
                long n = 0;
                for (Meter m : meters) {
                    sum += m.sumSquares;
                    n += m.samples;
                }
                return n == 0 ? Double.NEGATIVE_INFINITY : 10 * Math.log10(sum / n);
            }
            default:
                return Double.NaN;
        }
    }

    /** The highest peak, as the ceiling sees it (true peak when measured). */
    private static double topPeak(List<Meter> meters) {
        double p = 0;
        for (Meter m : meters) p = Math.max(p, m.truePeak());
        return Meter.db(p);
    }

    /**
     * Below this peak a file counts as silent: what is left is dither or denormal noise, and raising
     * it to the target would make a loud hiss.
     */
    static final double SILENT_DB = -70;

    /** The gain in dB, or NaN for a silent file (left alone). */
    static double gainDb(double measured, double peakDb, Options o) {
        if (Double.isInfinite(measured) || Double.isNaN(measured) || !(peakDb > SILENT_DB)) {
            return Double.NaN;
        }
        double gain = o.target() - measured;
        if (o.onlyDown() && gain > 0) {
            gain = 0;
        }
        if (o.limitPeaks() && !Double.isInfinite(peakDb)) {
            gain = Math.min(gain, o.ceiling() - peakDb);
        }
        return gain;
    }

    private static Result apply(File f, Wav wav, double gainDb, double measured, Options o, String note) {
        String unit = o.mode() == Mode.LOUDNESS ? " LUFS" : o.mode() == Mode.TRUE_PEAK ? " dBTP" : " dB";
        if (Double.isNaN(gainDb)) {
            return new Result(f, false, f.getName() + ": silent, left as it is");
        }
        String was = String.format(Locale.ROOT, "%.1f%s", measured, unit);
        if (Math.abs(gainDb) < 0.01) {
            return new Result(f, false, f.getName() + ": " + was + ", already on target");
        }
        Path temp = null;
        try {
            Path path = f.toPath();
            temp = Files.createTempFile(path.toAbsolutePath().getParent(), "." + f.getName() + ".", ".normalizing");
            Files.copy(path, temp, StandardCopyOption.REPLACE_EXISTING);
            wav.applyGain(temp.toFile(), Math.pow(10, gainDb / 20));
            try {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicNotPossible) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
            temp = null;
            return new Result(f, true, String.format(Locale.ROOT, "%s: %s, %+.2f dB%s", f.getName(), was, gainDb, note));
        } catch (Throwable t) {
            return new Result(f, false, "could not normalize " + f.getName() + ": " + t.getMessage());
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // a leftover hidden temp file is all that remains
                }
            }
        }
    }
}
