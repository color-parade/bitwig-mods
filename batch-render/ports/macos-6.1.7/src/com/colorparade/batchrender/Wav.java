package com.colorparade.batchrender;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.StandardOpenOption;

/**
 * A WAV file's sample data, read and written in blocks. Plain Java: no Bitwig names.
 *
 * Reads RIFF/WAVE (and RF64) with PCM 8/16/24/32-bit or IEEE float 32/64-bit samples, including
 * WAVE_FORMAT_EXTENSIBLE. Anything else is "not a WAV this can change".
 */
final class Wav {
    final int channels;
    final int sampleRate;
    final int bits;
    final boolean floating;
    final long dataOffset;
    final long dataBytes;
    final int frameBytes;

    private Wav(int channels, int sampleRate, int bits, boolean floating, long dataOffset, long dataBytes) {
        this.channels = channels;
        this.sampleRate = sampleRate;
        this.bits = bits;
        this.floating = floating;
        this.dataOffset = dataOffset;
        this.frameBytes = channels * (bits / 8);
        this.dataBytes = dataBytes - dataBytes % frameBytes;
    }

    long frames() {
        return dataBytes / frameBytes;
    }

    /** The file's format, or null when it isn't a WAV this class handles. */
    static Wav open(File file) throws IOException {
        try (FileChannel ch = FileChannel.open(file.toPath(), StandardOpenOption.READ)) {
            ByteBuffer head = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
            if (read(ch, head, 0) < 12) {
                return null;
            }
            String riff = tag(head, 0);
            if (!(riff.equals("RIFF") || riff.equals("RF64")) || !tag(head, 8).equals("WAVE")) {
                return null;
            }
            boolean rf64 = riff.equals("RF64");
            long ds64Data = -1;
            int channels = 0, rate = 0, bits = 0, format = 0;
            boolean haveFmt = false;
            long pos = 12;
            long size = ch.size();
            ByteBuffer chunk = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
            while (pos + 8 <= size) {
                chunk.clear();
                if (read(ch, chunk, pos) < 8) {
                    break;
                }
                String id = tag(chunk, 0);
                long len = Integer.toUnsignedLong(chunk.getInt(4));
                long body = pos + 8;
                if (id.equals("ds64")) {
                    ByteBuffer ds = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
                    read(ch, ds, body);
                    ds64Data = ds.getLong(8);
                } else if (id.equals("fmt ")) {
                    ByteBuffer fmt = ByteBuffer.allocate((int) Math.min(len, 64)).order(ByteOrder.LITTLE_ENDIAN);
                    read(ch, fmt, body);
                    format = fmt.getShort(0) & 0xffff;
                    channels = fmt.getShort(2) & 0xffff;
                    rate = fmt.getInt(4);
                    bits = fmt.getShort(14) & 0xffff;
                    if (format == 0xFFFE && len >= 40) {
                        format = fmt.getShort(24) & 0xffff; // the sub-format GUID starts with the format tag
                    }
                    haveFmt = true;
                } else if (id.equals("data")) {
                    if (!haveFmt) {
                        return null;
                    }
                    long dataLen = (rf64 && len == 0xFFFFFFFFL && ds64Data >= 0) ? ds64Data : len;
                    dataLen = Math.min(dataLen, size - body); // a file still being written, or cut short
                    boolean floating = format == 3;
                    boolean ok = (format == 1 && (bits == 8 || bits == 16 || bits == 24 || bits == 32))
                            || (floating && (bits == 32 || bits == 64));
                    if (!ok || channels < 1 || rate < 1) {
                        return null;
                    }
                    return new Wav(channels, rate, bits, floating, body, dataLen);
                }
                pos = body + len + (len & 1); // chunks are padded to even sizes
            }
            return null;
        }
    }

    private static int read(FileChannel ch, ByteBuffer b, long at) throws IOException {
        int total = 0;
        while (b.hasRemaining()) {
            int n = ch.read(b, at + total);
            if (n < 0) {
                break;
            }
            total += n;
        }
        b.flip();
        return total;
    }

    private static String tag(ByteBuffer b, int at) {
        char[] c = new char[4];
        for (int i = 0; i < 4; i++) {
            c[i] = (char) (b.get(at + i) & 0xff);
        }
        return new String(c);
    }

    /** Receives blocks of samples: {@code block[frame * channels + channel]}, as -1..1 (floats may exceed it). */
    interface BlockReader {
        void block(double[] block, int frames);
    }

    static final int BLOCK_FRAMES = 16384;

    /** Reads every sample, in order, in blocks. */
    void read(File file, BlockReader reader) throws IOException {
        try (FileChannel ch = FileChannel.open(file.toPath(), StandardOpenOption.READ)) {
            ByteBuffer buf = ByteBuffer.allocate(BLOCK_FRAMES * frameBytes).order(ByteOrder.LITTLE_ENDIAN);
            double[] block = new double[BLOCK_FRAMES * channels];
            long done = 0;
            while (done < dataBytes) {
                buf.clear();
                buf.limit((int) Math.min(buf.capacity(), dataBytes - done));
                int n = 0;
                while (buf.hasRemaining()) {
                    int r = ch.read(buf, dataOffset + done + n);
                    if (r < 0) {
                        break;
                    }
                    n += r;
                }
                if (n <= 0) {
                    break;
                }
                int frames = n / frameBytes;
                buf.flip();
                decode(buf, block, frames * channels);
                reader.block(block, frames);
                done += (long) frames * frameBytes;
                if (frames == 0) {
                    break;
                }
            }
        }
    }

    /**
     * Multiplies every sample of {@code file} by {@code gain}, in place. Integer formats up to 24
     * bits get TPDF dither and are clipped at full scale; floats are written as they come.
     */
    void applyGain(File file, double gain) throws IOException {
        java.util.Random rnd = new java.util.Random(0x5eed);
        double scale = bits == 8 ? 128.0 : bits == 16 ? 32768.0 : bits == 24 ? 8388608.0 : 2147483648.0;
        boolean dither = !floating && bits <= 24;
        try (FileChannel ch = FileChannel.open(file.toPath(), StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            ByteBuffer buf = ByteBuffer.allocate(BLOCK_FRAMES * frameBytes).order(ByteOrder.LITTLE_ENDIAN);
            double[] block = new double[BLOCK_FRAMES * channels];
            long done = 0;
            while (done < dataBytes) {
                buf.clear();
                buf.limit((int) Math.min(buf.capacity(), dataBytes - done));
                int n = 0;
                while (buf.hasRemaining()) {
                    int r = ch.read(buf, dataOffset + done + n);
                    if (r < 0) {
                        break;
                    }
                    n += r;
                }
                int frames = n / frameBytes;
                if (frames == 0) {
                    break;
                }
                int count = frames * channels;
                buf.flip();
                decode(buf, block, count);
                buf.clear();
                for (int i = 0; i < count; i++) {
                    double x = block[i] * gain;
                    if (floating) {
                        if (bits == 32) {
                            buf.putFloat((float) x);
                        } else {
                            buf.putDouble(x);
                        }
                        continue;
                    }
                    double d = dither ? (rnd.nextDouble() - rnd.nextDouble()) : 0.0; // TPDF, +-1 LSB
                    long q = Math.round(x * scale + d);
                    long max = (long) scale - 1;
                    long min = -(long) scale;
                    q = Math.max(min, Math.min(max, q));
                    switch (bits) {
                        case 8 -> buf.put((byte) (q + 128));
                        case 16 -> buf.putShort((short) q);
                        case 24 -> {
                            buf.put((byte) q);
                            buf.put((byte) (q >> 8));
                            buf.put((byte) (q >> 16));
                        }
                        default -> buf.putInt((int) q);
                    }
                }
                buf.flip();
                long at = dataOffset + done;
                while (buf.hasRemaining()) {
                    at += ch.write(buf, at);
                }
                done += (long) frames * frameBytes;
            }
            ch.force(true);
        }
    }

    private void decode(ByteBuffer buf, double[] out, int count) {
        for (int i = 0; i < count; i++) {
            double v;
            if (floating) {
                v = bits == 32 ? buf.getFloat() : buf.getDouble();
            } else {
                switch (bits) {
                    case 8 -> v = ((buf.get() & 0xff) - 128) / 128.0;
                    case 16 -> v = buf.getShort() / 32768.0;
                    case 24 -> {
                        int b0 = buf.get() & 0xff, b1 = buf.get() & 0xff, b2 = buf.get();
                        v = ((b2 << 16) | (b1 << 8) | b0) / 8388608.0;
                    }
                    default -> v = buf.getInt() / 2147483648.0;
                }
            }
            out[i] = v;
        }
    }

    @Override
    public String toString() {
        return channels + " ch, " + sampleRate + " Hz, " + bits + "-bit " + (floating ? "float" : "PCM");
    }
}
