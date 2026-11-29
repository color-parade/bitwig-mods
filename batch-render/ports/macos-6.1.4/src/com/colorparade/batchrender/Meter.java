package com.colorparade.batchrender;

import java.util.ArrayList;
import java.util.List;

/**
 * Measures one file in a single pass: sample peak, true peak (4x oversampled, as ITU-R BS.1770
 * Annex 2 suggests), integrated loudness (BS.1770-4: K-weighting, 400 ms blocks with 75% overlap,
 * absolute gate -70 LUFS, relative gate -10 LU) and RMS. Plain Java: no Bitwig names.
 *
 * Loudness blocks are kept, so the loudness of several files taken together (one program) can be
 * worked out with {@link #integrated(List)}.
 */
final class Meter implements Wav.BlockReader {
    private final int channels;
    private final double[] weights;
    private final Biquad[] shelf;
    private final Biquad[] highpass;
    private final TruePeak[] truePeak;
    private final boolean wantTruePeak;

    private final int step;          // 100 ms of frames
    private final double[] stepSum;   // per channel: K-weighted sum of squares in the current 100 ms
    private int stepFill;
    private final List<double[]> steps = new ArrayList<>(); // per 100 ms: per channel sums
    /** Per 400 ms block: sum over channels of weight * mean square. */
    final List<Double> blocks = new ArrayList<>();

    double peak;
    double truePeakValue;
    double sumSquares;
    long samples;

    Meter(int channels, int sampleRate, boolean wantTruePeak) {
        this.channels = channels;
        this.wantTruePeak = wantTruePeak;
        weights = new double[channels];
        shelf = new Biquad[channels];
        highpass = new Biquad[channels];
        truePeak = new TruePeak[channels];
        for (int c = 0; c < channels; c++) {
            // channel order L, R, C, LFE, Ls, Rs: LFE isn't counted, surrounds weigh 1.41
            weights[c] = channels >= 6 && c == 3 ? 0.0 : (channels >= 5 && c >= 4 ? 1.41 : 1.0);
            shelf[c] = Biquad.highShelf(sampleRate);
            highpass[c] = Biquad.highPass(sampleRate);
            truePeak[c] = new TruePeak();
        }
        step = Math.max(1, (int) Math.round(sampleRate * 0.1));
        stepSum = new double[channels];
    }

    @Override
    public void block(double[] block, int frames) {
        for (int f = 0; f < frames; f++) {
            int base = f * channels;
            for (int c = 0; c < channels; c++) {
                double x = block[base + c];
                double a = Math.abs(x);
                if (a > peak) {
                    peak = a;
                }
                if (wantTruePeak) {
                    double t = truePeak[c].next(x);
                    if (t > truePeakValue) {
                        truePeakValue = t;
                    }
                }
                sumSquares += x * x;
                double k = highpass[c].next(shelf[c].next(x));
                stepSum[c] += k * k;
            }
            samples += channels;
            if (++stepFill == step) {
                endStep();
            }
        }
    }

    private void endStep() {
        steps.add(stepSum.clone());
        java.util.Arrays.fill(stepSum, 0.0);
        stepFill = 0;
        if (steps.size() >= 4) { // a 400 ms block: the last four 100 ms steps
            int n = steps.size();
            double sum = 0;
            for (int c = 0; c < channels; c++) {
                double ms = (steps.get(n - 1)[c] + steps.get(n - 2)[c] + steps.get(n - 3)[c] + steps.get(n - 4)[c]) / (4.0 * step);
                sum += weights[c] * ms;
            }
            blocks.add(sum);
            steps.remove(0); // keep three for the next block
        }
    }

    /** The true peak, or the sample peak if that is higher (or true peak wasn't measured). */
    double truePeak() {
        return Math.max(peak, truePeakValue);
    }

    /** Mean square over all channels. */
    double meanSquare() {
        return samples == 0 ? 0 : sumSquares / samples;
    }

    /** Integrated loudness in LUFS of these blocks taken as one program; -infinity for silence. */
    static double integrated(List<Double> blocks) {
        double abs = Math.pow(10, (-70 + 0.691) / 10);
        double sum = 0;
        int n = 0;
        for (double b : blocks) {
            if (b > abs) {
                sum += b;
                n++;
            }
        }
        if (n == 0) {
            return Double.NEGATIVE_INFINITY;
        }
        double relative = (sum / n) * Math.pow(10, -10 / 10.0); // -10 LU below the absolutely gated loudness
        double sum2 = 0;
        int n2 = 0;
        for (double b : blocks) {
            if (b > abs && b > relative) {
                sum2 += b;
                n2++;
            }
        }
        return n2 == 0 ? Double.NEGATIVE_INFINITY : -0.691 + 10 * Math.log10(sum2 / n2);
    }

    static double db(double linear) {
        return linear <= 0 ? Double.NEGATIVE_INFINITY : 20 * Math.log10(linear);
    }

    /** A biquad filter, direct form I. */
    static final class Biquad {
        final double b0, b1, b2, a1, a2;
        private double x1, x2, y1, y2;

        Biquad(double b0, double b1, double b2, double a0, double a1, double a2) {
            this.b0 = b0 / a0;
            this.b1 = b1 / a0;
            this.b2 = b2 / a0;
            this.a1 = a1 / a0;
            this.a2 = a2 / a0;
        }

        double next(double x) {
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1;
            x1 = x;
            y2 = y1;
            y1 = y;
            return y;
        }

        /** BS.1770's first K-weighting stage (the head's acoustic effect), for any sample rate (as libebur128). */
        static Biquad highShelf(double fs) {
            double f0 = 1681.974450955533, g = 3.999843853973347, q = 0.7071752369554196;
            double k = Math.tan(Math.PI * f0 / fs);
            double vh = Math.pow(10.0, g / 20.0);
            double vb = Math.pow(vh, 0.4996667741545416);
            return new Biquad(vh + vb * k / q + k * k, 2.0 * (k * k - vh), vh - vb * k / q + k * k,
                    1.0 + k / q + k * k, 2.0 * (k * k - 1.0), 1.0 - k / q + k * k);
        }

        /** BS.1770's second K-weighting stage (RLB high-pass), for any sample rate (as libebur128). */
        static Biquad highPass(double fs) {
            double f0 = 38.13547087602444, q = 0.5003270373238773;
            double k = Math.tan(Math.PI * f0 / fs);
            double a0 = 1.0 + k / q + k * k;
            // the reference numerator is 1, -2, 1: unscaled by a0
            return new Biquad(a0, -2.0 * a0, a0, a0, 2.0 * (k * k - 1.0), 1.0 - k / q + k * k);
        }
    }

    /** 4x oversampling peak detector: a 128-tap Kaiser-windowed sinc interpolator, 32 taps per phase. */
    static final class TruePeak {
        private static final int TAPS = 32;
        private static final double[][] PHASES = phases();
        private final double[] history = new double[TAPS];
        private int pos;

        private static double[][] phases() {
            int len = TAPS * 4;
            double beta = 8.0;
            double centre = (len - 1) / 2.0;
            double[][] p = new double[4][TAPS];
            for (int i = 0; i < len; i++) {
                double t = (i - centre) / 4.0; // in input samples
                double sinc = Math.abs(t) < 1e-12 ? 1 : Math.sin(Math.PI * t) / (Math.PI * t);
                double r = (i - centre) / centre;
                double w = bessel0(beta * Math.sqrt(Math.max(0, 1 - r * r))) / bessel0(beta);
                p[i % 4][i / 4] = sinc * w;
            }
            for (int ph = 0; ph < 4; ph++) {
                double sum = 0;
                for (int k = 0; k < TAPS; k++) sum += p[ph][k];
                for (int k = 0; k < TAPS; k++) p[ph][k] /= sum; // each phase passes DC at unity
            }
            return p;
        }

        private static double bessel0(double x) {
            double sum = 1, term = 1;
            for (int k = 1; k < 50; k++) {
                term *= (x / (2 * k)) * (x / (2 * k));
                sum += term;
            }
            return sum;
        }

        double next(double x) {
            history[pos] = x;
            pos = (pos + 1) % TAPS;
            double max = 0;
            for (double[] phase : PHASES) {
                double y = 0;
                for (int k = 0; k < TAPS; k++) {
                    y += phase[k] * history[(pos + k) % TAPS];
                }
                double a = Math.abs(y);
                if (a > max) {
                    max = a;
                }
            }
            return max;
        }
    }
}
