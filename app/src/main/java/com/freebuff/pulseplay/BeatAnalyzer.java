package com.freebuff.pulseplay;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Finds beats in an audio file.
 * The file is decoded to pulses of sound energy (20 ms frames).
 * Strong rises in low and full-band energy mark a beat.
 * Only the first 10 minutes are analyzed.
 */
public final class BeatAnalyzer {

    public static final class Result {
        public final List<Beat> beats;
        public final long durationMs;
        public final String error;
        public final boolean cancelled;
        /** Loudness of the whole music for each 20 ms frame, 0 (silence) to 255 (loudest). */
        public final int[] envelope;

        private Result(List<Beat> beats, long durationMs, String error, boolean cancelled,
                       int[] envelope) {
            this.beats = beats;
            this.durationMs = durationMs;
            this.error = error;
            this.cancelled = cancelled;
            this.envelope = envelope == null ? new int[0] : envelope;
        }

        static Result ok(List<Beat> beats, long durationMs, int[] envelope) {
            return new Result(beats, durationMs, null, false, envelope);
        }

        static Result error(String message) {
            return new Result(Collections.emptyList(), 0L, message, false, null);
        }

        static Result cancelled() {
            return new Result(Collections.emptyList(), 0L, null, true, null);
        }
    }

    public interface ProgressListener {
        /** Percent 0..100 of the file decoded so far. */
        void onProgress(int percent);
    }

    private static final long MAX_ANALYSIS_MS = 10L * 60L * 1000L;
    private static final int FRAME_MS = 20;
    private static final long MIN_BEAT_GAP_MS = 120L;
    private static final double LOW_PASS_HZ = 160.0;

    private BeatAnalyzer() {
    }

    public static Result analyze(Context context, Uri uri, ProgressListener listener,
                                 AtomicBoolean cancel) {
        MediaExtractor extractor = null;
        MediaCodec codec = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(context, uri, null);

            int trackIndex = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                String mime = candidate.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    trackIndex = i;
                    format = candidate;
                    break;
                }
            }
            if (trackIndex < 0 || format == null) {
                return Result.error("This file has no audio track.");
            }
            String mime = format.getString(MediaFormat.KEY_MIME);
            if (mime == null) {
                return Result.error("This file has no audio track.");
            }

            extractor.selectTrack(trackIndex);
            int sampleRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            int encoding = format.containsKey(MediaFormat.KEY_PCM_ENCODING)
                    ? format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    : AudioFormat.ENCODING_PCM_16BIT;
            long durationUs = format.containsKey(MediaFormat.KEY_DURATION)
                    ? format.getLong(MediaFormat.KEY_DURATION) : 0L;

            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();

            FrameAccumulator acc = new FrameAccumulator();
            acc.configure(sampleRate, channels, encoding);

            final long maxUs = MAX_ANALYSIS_MS * 1000L;
            long expectedUs = durationUs > 0L ? Math.min(durationUs, maxUs) : 0L;
            long lastPtsUs = 0L;
            int lastPercent = -1;
            long lastProgressUptime = 0L;
            if (listener != null) {
                listener.onProgress(0);
            }

            boolean inputDone = false;
            boolean outputDone = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

            while (!outputDone) {
                if (cancel != null && cancel.get()) {
                    return Result.cancelled();
                }

                if (!inputDone) {
                    int inIndex = codec.dequeueInputBuffer(10000);
                    if (inIndex >= 0) {
                        ByteBuffer inBuf = codec.getInputBuffer(inIndex);
                        int sampleSize = inBuf == null ? -1 : extractor.readSampleData(inBuf, 0);
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            long ptsUs = extractor.getSampleTime();
                            codec.queueInputBuffer(inIndex, 0, sampleSize, ptsUs, 0);
                            extractor.advance();
                        }
                    }
                }

                int outIndex = codec.dequeueOutputBuffer(info, 10000);
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat outFormat = codec.getOutputFormat();
                    int sr = outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                            ? outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) : acc.sampleRate;
                    int ch = outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                            ? outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : acc.channels;
                    int enc = outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
                            ? outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            : AudioFormat.ENCODING_PCM_16BIT;
                    acc.configure(sr, ch, enc);
                } else if (outIndex >= 0) {
                    if (info.size > 0) {
                        ByteBuffer outBuf = codec.getOutputBuffer(outIndex);
                        if (outBuf != null) {
                            acc.process(outBuf, info);
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false);

                    if (info.presentationTimeUs > lastPtsUs) {
                        lastPtsUs = info.presentationTimeUs;
                    }
                    if (listener != null && expectedUs > 0L) {
                        int percent = (int) Math.max(0L,
                                Math.min(100L, info.presentationTimeUs * 100L / expectedUs));
                        long now = android.os.SystemClock.uptimeMillis();
                        if (percent >= lastPercent + 2 && now - lastProgressUptime >= 180L) {
                            lastPercent = percent;
                            lastProgressUptime = now;
                            listener.onProgress(percent);
                        }
                    }
                    if (info.presentationTimeUs >= maxUs) {
                        outputDone = true;
                    }
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                    }
                }
            }

            if (listener != null) {
                listener.onProgress(100);
            }
            if (cancel != null && cancel.get()) {
                return Result.cancelled();
            }

            long reportedMs = durationUs > 0L ? durationUs / 1000L : 0L;
            long decodedMs = lastPtsUs > 0L ? lastPtsUs / 1000L : acc.frameCount() * FRAME_MS;
            long durationMs = Math.max(reportedMs, decodedMs);
            if (durationMs <= 0L) {
                durationMs = acc.frameCount() * FRAME_MS;
            }
            durationMs = Math.min(durationMs, MAX_ANALYSIS_MS);
            if (durationMs < FRAME_MS * 4L) {
                return Result.error("This audio file is too short.");
            }

            List<Beat> beats = pickBeats(acc.lowRms, acc.fullRms, durationMs);
            int[] envelope = buildEnvelope(acc.fullRms);
            return Result.ok(beats, durationMs, envelope);
        } catch (Throwable t) {
            if (cancel != null && cancel.get()) {
                return Result.cancelled();
            }
            return Result.error("Could not read this audio file. Try MP3, M4A, or WAV.");
        } finally {
            if (codec != null) {
                try {
                    codec.stop();
                } catch (Throwable ignored) {
                }
                try {
                    codec.release();
                } catch (Throwable ignored) {
                }
            }
            if (extractor != null) {
                try {
                    extractor.release();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** A local peak in the onset-strength curve. */
    private static final class Peak {
        final int index;
        final float flux;

        Peak(int index, float flux) {
            this.index = index;
            this.flux = flux;
        }
    }

    /**
     * Picks beats from the energy envelope.
     * Onset strength is the rise of low (bass) energy plus 40% of the rise of full-band energy.
     * A beat must also jump clearly above the level just before it. This rejects smooth
     * pads, held tones and tiny level wobbles that have no real beat.
     */
    private static List<Beat> pickBeats(List<Float> lowRms, List<Float> fullRms, long durationMs) {
        int n = Math.min(lowRms.size(), fullRms.size());
        if (n < 10) {
            return Collections.emptyList();
        }
        float[] flux = new float[n];
        int positiveCount = 0;
        float loudnessSum = 0f;
        for (int i = 0; i < n; i++) {
            loudnessSum += fullRms.get(i);
            if (i == 0) {
                continue;
            }
            float lowRise = Math.max(0f, lowRms.get(i) - lowRms.get(i - 1));
            float fullRise = Math.max(0f, fullRms.get(i) - fullRms.get(i - 1));
            flux[i] = lowRise + 0.40f * fullRise;
            if (flux[i] > 1e-5f) {
                positiveCount++;
            }
        }
        if (positiveCount < 4) {
            return Collections.emptyList();
        }
        float loudness = loudnessSum / n;
        if (loudness <= 1e-5f) {
            return Collections.emptyList();
        }

        float[] positive = new float[positiveCount];
        int k = 0;
        for (int i = 1; i < n; i++) {
            if (flux[i] > 1e-5f) {
                positive[k++] = flux[i];
            }
        }
        Arrays.sort(positive);
        float reference = positive[Math.max(0, (int) (positive.length * 0.80f) - 1)];
        if (reference <= 1e-5f) {
            return Collections.emptyList();
        }

        List<Peak> peaks = new ArrayList<>();
        for (int i = 2; i < n - 1; i++) {
            if (flux[i] <= flux[i - 1] || flux[i] < flux[i + 1]) {
                continue; // not a local peak
            }
            if (flux[i] < 0.06f * loudness) {
                continue; // too small compared with the overall audio level
            }
            float prevLevel = lowRms.get(i - 1) + 0.5f * fullRms.get(i - 1) + 1e-6f;
            if (flux[i] / prevLevel < 0.19f) {
                continue; // energy was already high: a swell, not a beat
            }
            int from = Math.max(1, i - 12);
            float sum = 0f;
            for (int j = from; j < i; j++) {
                sum += flux[j];
            }
            float localMean = sum / (i - from);
            float threshold = Math.max(0.06f * reference, localMean * 1.25f + 0.02f * reference);
            if (flux[i] < threshold) {
                continue;
            }
            peaks.add(new Peak(i, flux[i]));
        }
        if (peaks.size() < 4) {
            return Collections.emptyList();
        }

        // Scale the beat strengths so the strongest common beats reach full drive.
        float[] peakFlux = new float[peaks.size()];
        for (int i = 0; i < peaks.size(); i++) {
            peakFlux[i] = peaks.get(i).flux;
        }
        Arrays.sort(peakFlux);
        float peakReference = peakFlux[Math.max(0, (int) (peakFlux.length * 0.90f) - 1)];
        if (peakReference <= 1e-5f) {
            return Collections.emptyList();
        }

        List<Beat> beats = new ArrayList<>();
        for (Peak peak : peaks) {
            long timeMs = (long) peak.index * FRAME_MS;
            if (timeMs >= durationMs - 40L) {
                continue;
            }
            float strength = Math.max(0f, Math.min(1f, peak.flux / peakReference));
            if (!beats.isEmpty() && timeMs - beats.get(beats.size() - 1).timeMs < MIN_BEAT_GAP_MS) {
                Beat last = beats.get(beats.size() - 1);
                if (strength > last.strength) {
                    // Keep the stronger of two beats that are too close together.
                    beats.set(beats.size() - 1, new Beat(timeMs, strength));
                }
                continue;
            }
            beats.add(new Beat(timeMs, strength));
        }
        return beats;
    }

    /**
     * Builds the loudness envelope of the whole audio (every sound, not only beats).
     * Each value is scaled so that the loud parts reach the full motor drive.
     */
    static int[] buildEnvelope(List<Float> fullRms) {
        int n = fullRms.size();
        int[] envelope = new int[n];
        if (n == 0) {
            return envelope;
        }
        float[] sorted = new float[n];
        for (int i = 0; i < n; i++) {
            float value = fullRms.get(i);
            sorted[i] = value >= 0f ? value : 0f;
        }
        Arrays.sort(sorted);
        float reference = sorted[Math.max(0, (int) (n * 0.95f) - 1)];
        if (reference <= 1e-5f) {
            return envelope;
        }
        for (int i = 0; i < n; i++) {
            float norm = Math.max(0f, fullRms.get(i) / reference);
            if (norm > 1f) {
                norm = 1f;
            }
            // A gentle curve keeps quiet passages feelable too.
            int amp = Math.round(255f * (float) Math.pow(norm, 0.60));
            if (amp < 4) {
                amp = 0;
            }
            envelope[i] = Math.max(0, Math.min(255, amp));
        }
        return envelope;
    }

    /** Collects short-time energy frames from decoded PCM. */
    private static final class FrameAccumulator {
        final List<Float> lowRms = new ArrayList<>();
        final List<Float> fullRms = new ArrayList<>();

        int sampleRate = 44100;
        int channels = 2;
        int encoding = AudioFormat.ENCODING_PCM_16BIT;
        int frameSamples = 882;
        double lowPassAlpha = 0.0;
        double lowPassState = 0.0;
        double lowSum = 0.0;
        double fullSum = 0.0;
        int frameCount = 0;

        void configure(int sampleRate, int channels, int encoding) {
            this.sampleRate = sampleRate > 0 ? sampleRate : 44100;
            this.channels = Math.max(1, channels);
            this.encoding = encoding;
            this.frameSamples = Math.max(1, (int) Math.round(this.sampleRate * FRAME_MS / 1000.0));
            this.lowPassAlpha = 1.0 - Math.exp(-2.0 * Math.PI * LOW_PASS_HZ / this.sampleRate);
            // Start a new frame after a format change.
            this.lowPassState = 0.0;
            this.lowSum = 0.0;
            this.fullSum = 0.0;
            this.frameCount = 0;
        }

        int frameCount() {
            return lowRms.size();
        }

        void process(ByteBuffer buffer, MediaCodec.BufferInfo info) {
            ByteBuffer dup = buffer.duplicate();
            dup.order(ByteOrder.LITTLE_ENDIAN);
            int start = Math.max(0, info.offset);
            int end = Math.min(dup.capacity(), start + Math.max(0, info.size));
            if (end <= start) {
                return;
            }
            dup.position(start);
            dup.limit(end);

            if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                FloatBuffer fb = dup.asFloatBuffer();
                int frames = fb.remaining() / channels;
                for (int i = 0; i < frames; i++) {
                    float sum = 0f;
                    for (int c = 0; c < channels; c++) {
                        sum += fb.get();
                    }
                    addSample(sum / channels);
                }
            } else if (encoding == AudioFormat.ENCODING_PCM_8BIT) {
                int frames = dup.remaining() / channels;
                for (int i = 0; i < frames; i++) {
                    float sum = 0f;
                    for (int c = 0; c < channels; c++) {
                        sum += ((dup.get() & 0xFF) - 128) / 128f;
                    }
                    addSample(sum / channels);
                }
            } else if (encoding == AudioFormat.ENCODING_PCM_32BIT) {
                IntBuffer ib = dup.asIntBuffer();
                int frames = ib.remaining() / channels;
                for (int i = 0; i < frames; i++) {
                    float sum = 0f;
                    for (int c = 0; c < channels; c++) {
                        sum += (float) (ib.get() / 2147483648.0);
                    }
                    addSample(sum / channels);
                }
            } else if (encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED) {
                int frames = dup.remaining() / (3 * channels);
                for (int i = 0; i < frames; i++) {
                    float sum = 0f;
                    for (int c = 0; c < channels; c++) {
                        int b0 = dup.get() & 0xFF;
                        int b1 = dup.get() & 0xFF;
                        int b2 = dup.get() & 0xFF;
                        int value = b0 | (b1 << 8) | (b2 << 16);
                        if ((value & 0x800000) != 0) {
                            value |= ~0xFFFFFF;
                        }
                        sum += value / 8388608f;
                    }
                    addSample(sum / channels);
                }
            } else {
                ShortBuffer sb = dup.asShortBuffer();
                int frames = sb.remaining() / channels;
                for (int i = 0; i < frames; i++) {
                    float sum = 0f;
                    for (int c = 0; c < channels; c++) {
                        sum += sb.get() / 32768f;
                    }
                    addSample(sum / channels);
                }
            }
        }

        private void addSample(float x) {
            lowPassState += lowPassAlpha * (x - lowPassState);
            lowSum += lowPassState * lowPassState;
            fullSum += (double) x * x;
            frameCount++;
            if (frameCount >= frameSamples) {
                lowRms.add((float) Math.sqrt(lowSum / frameCount));
                fullRms.add((float) Math.sqrt(fullSum / frameCount));
                lowSum = 0.0;
                fullSum = 0.0;
                frameCount = 0;
            }
        }
    }
}
