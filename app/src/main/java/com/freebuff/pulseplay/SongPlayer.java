package com.freebuff.pulseplay;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Turns notes or beats into vibration pulses on the phone's motor.
 * Melodies are scheduled by absolute uptime so the rhythm stays steady.
 * Picked audio files play through MediaPlayer. A worker thread reads the audio
 * position and fires each beat pulse, so a busy screen never delays the rhythm.
 */
public final class SongPlayer {

    public enum State { STOPPED, PLAYING, PAUSED }

    public interface Listener {
        void onStateChanged(State state);

        void onNote(Song.NoteEvent note, int visualAmplitude);

        void onBeat(float strength, int visualAmplitude);

        void onFinished();

        void onError(String message);
    }

    private static final long AUDIO_LOOKAHEAD_MS = 25L;
    private static final long AUDIO_TICK_MS = 8L;

    /** Each beat of the track makes one pulse. */
    public static final int VIBE_BEATS = 0;
    /** The vibration follows the loudness of the whole music, like a small speaker. */
    public static final int VIBE_MUSIC = 1;
    private static final long MUSIC_FRAME_MS = 20L;
    private static final int MUSIC_CHUNK_FRAMES = 100; // 2 seconds of music in one waveform
    private static final long MUSIC_VISUAL_MS = 85L;

    private final Object audioLock = new Object();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final Context appContext;
    private final Vibrator vibrator;
    private final boolean hasVibrator;
    private final boolean hasAmplitude;

    private Song song;
    private volatile State state = State.STOPPED;
    private int currentIndex = 0;
    private long noteStartUptime = 0L;
    private long noteDurationMs = 0L;
    private float speed = 1f;
    private volatile float strength = 0.8f;

    private volatile boolean audioMode = false;
    private Uri audioUri;
    private List<Beat> audioBeats = Collections.emptyList();
    private volatile int vibeMode = VIBE_BEATS;
    private int[] audioEnvelope = new int[0];
    private int nextChunkFrame = -1;
    private long lastMusicVisualMs = 0L;
    private volatile long audioDurationMs = 0L;
    private MediaPlayer mediaPlayer;
    private boolean mediaPrepared = false;
    private boolean pendingAudioPlay = false;
    private int nextBeatIndex = 0;
    private volatile long lastAudioPositionMs = 0L;
    private HandlerThread audioThread;
    private Handler audioHandler;

    /** Runs on the worker thread while an audio file plays. */
    private final Runnable audioTicker = new Runnable() {
        @Override
        public void run() {
            List<Beat> due = null;
            boolean reachedEnd = false;
            float musicStrength = -1f;
            int musicVisualAmplitude = 0;
            synchronized (audioLock) {
                if (!audioMode || state != State.PLAYING || mediaPlayer == null) {
                    return;
                }
                int position;
                try {
                    position = mediaPlayer.getCurrentPosition();
                } catch (Throwable t) {
                    position = (int) lastAudioPositionMs;
                }
                if (position < lastAudioPositionMs - 250L) {
                    // The position jumped backwards. Start the vibration again from here.
                    nextBeatIndex = firstBeatAtOrAfter(position);
                    nextChunkFrame = -1;
                    cancelVibration();
                }
                lastAudioPositionMs = position;
                if (position >= audioDurationMs) {
                    reachedEnd = true;
                } else if (vibeMode == VIBE_MUSIC) {
                    int envLength = audioEnvelope == null ? 0 : audioEnvelope.length;
                    int frame = envelopeFrameAt(position);
                    if (nextChunkFrame < 0) {
                        nextChunkFrame = frame;
                    }
                    if (nextChunkFrame < envLength
                            && nextChunkFrame * MUSIC_FRAME_MS <= position) {
                        nextChunkFrame = startMusicChunk(nextChunkFrame);
                    }
                    long now = SystemClock.uptimeMillis();
                    if (now - lastMusicVisualMs >= MUSIC_VISUAL_MS) {
                        lastMusicVisualMs = now;
                        int amp = frame < envLength ? audioEnvelope[frame] : 0;
                        musicStrength = amp / 255f;
                        musicVisualAmplitude = hasAmplitude
                                ? amp : Math.round(120 + 135 * musicStrength);
                    }
                } else {
                    while (nextBeatIndex < audioBeats.size()
                            && audioBeats.get(nextBeatIndex).timeMs <= position + AUDIO_LOOKAHEAD_MS) {
                        Beat beat = audioBeats.get(nextBeatIndex++);
                        if (beat.timeMs >= position - 180L) {
                            if (due == null) {
                                due = new ArrayList<>(4);
                            }
                            due.add(beat);
                        }
                    }
                }
            }
            if (due != null) {
                for (Beat beat : due) {
                    triggerBeat(beat);
                }
            }
            if (musicStrength >= 0f) {
                final float s = musicStrength;
                final int visual = musicVisualAmplitude;
                handler.post(() -> {
                    if (audioMode && state == State.PLAYING && vibeMode == VIBE_MUSIC) {
                        listener.onBeat(s, visual);
                    }
                });
            }
            if (reachedEnd) {
                // Finish on the main thread, where the UI callbacks belong.
                handler.post(() -> finishAudio());
                return;
            }
            Handler h = audioHandler;
            if (h != null) {
                h.postDelayed(this, AUDIO_TICK_MS);
            }
        }
    };

    public SongPlayer(Context context, Listener listener) {
        this.listener = listener;
        this.appContext = context.getApplicationContext();
        Vibrator found = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibratorManager manager =
                    (VibratorManager) context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            if (manager != null) {
                found = manager.getDefaultVibrator();
            }
        } else {
            found = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
        }
        this.vibrator = found;
        this.hasVibrator = vibrator != null && vibrator.hasVibrator();
        this.hasAmplitude = hasVibrator && vibrator.hasAmplitudeControl();
    }

    public boolean hasVibrator() {
        return hasVibrator;
    }

    public boolean hasAmplitudeControl() {
        return hasAmplitude;
    }

    public State getState() {
        return state;
    }

    public boolean isPlaying() {
        return state == State.PLAYING;
    }

    public boolean isAudioMode() {
        return audioMode;
    }

    /** Loads a melody without changing the UI state. Call {@link #stop()} first if needed. */
    public void setSong(Song song) {
        removeAudioTicker();
        handler.removeCallbacksAndMessages(null);
        synchronized (audioLock) {
            audioMode = false;
            state = State.STOPPED;
            currentIndex = 0;
            noteDurationMs = 0L;
            audioUri = null;
            audioBeats = Collections.emptyList();
            audioEnvelope = new int[0];
            audioDurationMs = 0L;
            nextBeatIndex = 0;
            nextChunkFrame = -1;
            lastMusicVisualMs = 0L;
            lastAudioPositionMs = 0L;
            releaseMediaPlayer();
            this.song = song;
        }
        cancelVibration();
    }

    /**
     * Loads an audio file and its beat list. The media player prepares in the background.
     * Call {@link #stop()} first if another track is active.
     */
    public void setAudioTrack(Uri uri, List<Beat> beats, long durationMs, int[] envelope) {
        removeAudioTicker();
        handler.removeCallbacksAndMessages(null);
        synchronized (audioLock) {
            releaseMediaPlayer();
            audioMode = true;
            song = null;
            state = State.STOPPED;
            currentIndex = 0;
            noteDurationMs = 0L;
            audioUri = uri;
            audioBeats = beats == null ? Collections.emptyList() : beats;
            audioEnvelope = envelope == null ? new int[0] : envelope;
            audioDurationMs = Math.max(1L, durationMs);
            nextBeatIndex = 0;
            nextChunkFrame = -1;
            lastMusicVisualMs = 0L;
            lastAudioPositionMs = 0L;
            prepareAudio();
        }
        cancelVibration();
    }

    /** Switches between beat pulses and full-music vibration. Safe while playing. */
    public void setAudioVibeMode(int mode) {
        int m = mode == VIBE_MUSIC ? VIBE_MUSIC : VIBE_BEATS;
        boolean changed = vibeMode != m;
        vibeMode = m;
        if (!audioMode || !changed) {
            return;
        }
        synchronized (audioLock) {
            cancelVibration();
            if (mediaPlayer != null && mediaPrepared) {
                int position;
                try {
                    position = mediaPlayer.getCurrentPosition();
                } catch (Throwable t) {
                    position = (int) lastAudioPositionMs;
                }
                lastAudioPositionMs = position;
                nextBeatIndex = firstBeatAtOrAfter(position + AUDIO_LOOKAHEAD_MS);
                nextChunkFrame = -1;
                lastMusicVisualMs = 0L;
            }
        }
    }

    public int getAudioVibeMode() {
        return vibeMode;
    }

    public void setSpeed(float speed) {
        this.speed = Math.max(0.25f, Math.min(2.0f, speed));
    }

    public void setStrength(float strength) {
        this.strength = Math.max(0.05f, Math.min(1.0f, strength));
    }

    public float getSpeed() {
        return speed;
    }

    /** Starts or resumes playback. Returns false when the phone cannot vibrate. */
    public boolean play() {
        if (!hasVibrator) {
            return false;
        }
        if (audioMode) {
            return playAudio();
        }
        if (song == null || song.notes.isEmpty()) {
            return false;
        }
        if (state == State.PLAYING) {
            return true;
        }
        if (state == State.STOPPED) {
            currentIndex = 0;
        }
        state = State.PLAYING;
        noteDurationMs = 0L;
        listener.onStateChanged(State.PLAYING);
        if (state == State.PLAYING) {
            startNote(currentIndex, SystemClock.uptimeMillis());
        }
        return true;
    }

    public void pause() {
        if (state != State.PLAYING) {
            return;
        }
        if (audioMode) {
            pauseAudio();
            return;
        }
        handler.removeCallbacksAndMessages(null);
        cancelVibration();
        state = State.PAUSED;
        noteDurationMs = 0L;
        if (song != null && currentIndex >= song.notes.size()) {
            currentIndex = Math.max(0, song.notes.size() - 1);
        }
        listener.onStateChanged(State.PAUSED);
    }

    public void stop() {
        boolean wasActive = state != State.STOPPED;
        removeAudioTicker();
        handler.removeCallbacksAndMessages(null);
        cancelVibration();
        synchronized (audioLock) {
            state = State.STOPPED;
            currentIndex = 0;
            noteDurationMs = 0L;
            pendingAudioPlay = false;
            nextBeatIndex = 0;
            nextChunkFrame = -1;
            lastMusicVisualMs = 0L;
            lastAudioPositionMs = 0L;
            if (audioMode && mediaPlayer != null && mediaPrepared) {
                try {
                    if (mediaPlayer.isPlaying()) {
                        mediaPlayer.pause();
                    }
                    mediaPlayer.seekTo(0);
                } catch (Throwable ignored) {
                }
            }
        }
        if (wasActive) {
            listener.onStateChanged(State.STOPPED);
        }
    }

    /** Releases the player and makes sure the motor and media player are off. */
    public void release() {
        removeAudioTicker();
        handler.removeCallbacksAndMessages(null);
        cancelVibration();
        synchronized (audioLock) {
            state = State.STOPPED;
            pendingAudioPlay = false;
            audioMode = false;
            nextChunkFrame = -1;
            lastMusicVisualMs = 0L;
            audioEnvelope = new int[0];
            releaseMediaPlayer();
            if (audioThread != null) {
                audioThread.quitSafely();
                audioThread = null;
                audioHandler = null;
            }
        }
    }

    // ---------------------------------------------------------------- audio mode

    private boolean playAudio() {
        boolean started = false;
        boolean failed = false;
        synchronized (audioLock) {
            if (!audioMode || audioUri == null) {
                return false;
            }
            if (vibeMode == VIBE_MUSIC) {
                if (audioEnvelope == null || audioEnvelope.length == 0) {
                    return false;
                }
            } else if (audioBeats.isEmpty()) {
                return false;
            }
            if (state == State.PLAYING) {
                return true;
            }
            if (state == State.STOPPED) {
                nextBeatIndex = 0;
                lastAudioPositionMs = 0L;
            }
            if (mediaPlayer == null) {
                prepareAudio();
            }
            if (mediaPlayer == null) {
                return false;
            }
            if (mediaPrepared) {
                if (state == State.STOPPED) {
                    try {
                        mediaPlayer.seekTo(0);
                    } catch (Throwable ignored) {
                    }
                }
                started = startAudioPlaybackLocked();
                failed = !started;
            } else {
                pendingAudioPlay = true;
            }
        }
        if (started) {
            listener.onStateChanged(State.PLAYING);
        } else if (failed) {
            listener.onError("This audio file cannot be played.");
        }
        return true;
    }

    /** Caller must hold {@link #audioLock}. */
    private void prepareAudio() {
        if (audioUri == null) {
            return;
        }
        try {
            final MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            mp.setDataSource(appContext, audioUri);
            mp.setOnPreparedListener(m -> {
                boolean started = false;
                boolean failed = false;
                synchronized (audioLock) {
                    if (m != mediaPlayer) {
                        return;
                    }
                    mediaPrepared = true;
                    if (pendingAudioPlay && state == State.STOPPED && audioMode) {
                        pendingAudioPlay = false;
                        started = startAudioPlaybackLocked();
                        failed = !started;
                    }
                }
                if (started) {
                    listener.onStateChanged(State.PLAYING);
                } else if (failed) {
                    listener.onError("This audio file cannot be played.");
                }
            });
            mp.setOnCompletionListener(m -> {
                synchronized (audioLock) {
                    if (m != mediaPlayer) {
                        return;
                    }
                }
                finishAudio();
            });
            mp.setOnErrorListener((m, what, extra) -> {
                handler.post(() -> {
                    boolean notify = false;
                    synchronized (audioLock) {
                        if (m == mediaPlayer) {
                            releaseMediaPlayer();
                            notify = true;
                        }
                    }
                    if (notify) {
                        listener.onError("This audio file cannot be played.");
                    }
                });
                return true;
            });
            mediaPlayer = mp;
            mp.prepareAsync();
        } catch (Throwable t) {
            mediaPrepared = false;
            pendingAudioPlay = false;
            releaseMediaPlayer();
            handler.post(() -> {
                if (audioMode) {
                    listener.onError("This audio file cannot be played.");
                }
            });
        }
    }

    /** Caller must hold {@link #audioLock}. Starts the ticker and sets the state to PLAYING. */
    private boolean startAudioPlaybackLocked() {
        if (!audioMode || mediaPlayer == null || !mediaPrepared || state == State.PLAYING) {
            return false;
        }
        try {
            mediaPlayer.start();
        } catch (Throwable t) {
            return false;
        }
        state = State.PLAYING;
        lastAudioPositionMs = Math.max(0L, mediaPlayer.getCurrentPosition());
        nextChunkFrame = -1;
        lastMusicVisualMs = 0L;
        ensureAudioThread();
        removeAudioTicker();
        if (audioHandler != null) {
            audioHandler.post(audioTicker);
        }
        return true;
    }

    private void pauseAudio() {
        synchronized (audioLock) {
            if (state != State.PLAYING) {
                return;
            }
            removeAudioTicker();
            cancelVibration();
            int position = (int) lastAudioPositionMs;
            if (mediaPlayer != null) {
                try {
                    mediaPlayer.pause();
                    position = mediaPlayer.getCurrentPosition();
                } catch (Throwable ignored) {
                }
            }
            lastAudioPositionMs = Math.max(0, position);
            nextBeatIndex = firstBeatAtOrAfter(lastAudioPositionMs + 10L);
            nextChunkFrame = -1;
            lastMusicVisualMs = 0L;
            state = State.PAUSED;
        }
        listener.onStateChanged(State.PAUSED);
    }

    private void finishAudio() {
        synchronized (audioLock) {
            if (state != State.PLAYING) {
                return;
            }
            removeAudioTicker();
            cancelVibration();
            state = State.STOPPED;
            nextBeatIndex = 0;
            nextChunkFrame = -1;
            lastMusicVisualMs = 0L;
            lastAudioPositionMs = 0L;
            pendingAudioPlay = false;
            if (mediaPlayer != null) {
                try {
                    mediaPlayer.pause();
                    mediaPlayer.seekTo(0);
                } catch (Throwable ignored) {
                }
            }
        }
        listener.onFinished();
    }

    /** Runs on the audio worker thread. */
    private void triggerBeat(Beat beat) {
        if (!audioMode || state != State.PLAYING) {
            return;
        }
        float s = Math.max(0f, Math.min(1f, beat.strength));
        int amplitude;
        if (hasAmplitude) {
            float base = 95f + 160f * s;
            amplitude = clamp(Math.round(base * strength), 1, 255);
        } else {
            amplitude = VibrationEffect.DEFAULT_AMPLITUDE;
        }
        long onMs = 34L + Math.round(42L * s);
        try {
            vibrator.vibrate(VibrationEffect.createOneShot(onMs, amplitude));
        } catch (Throwable ignored) {
            // Some vendor ROMs can reject a request while haptics are disabled.
        }
        final int visualAmplitude = hasAmplitude ? amplitude : Math.round(120 + 135 * s);
        handler.post(() -> {
            if (audioMode && state == State.PLAYING) {
                listener.onBeat(s, visualAmplitude);
            }
        });
    }

    /** Caller must hold {@link #audioLock}. Starts one waveform chunk and returns the next frame. */
    private int startMusicChunk(int startFrame) {
        int[] env = audioEnvelope;
        int length = env == null ? 0 : env.length;
        if (startFrame >= length) {
            return length;
        }
        int count = Math.min(MUSIC_CHUNK_FRAMES, length - startFrame);
        long[] timings = new long[count + 1];
        int[] amplitudes = new int[count];
        timings[0] = 0L;
        float drive = strength;
        for (int i = 0; i < count; i++) {
            timings[i + 1] = MUSIC_FRAME_MS;
            int level = env[startFrame + i];
            if (hasAmplitude) {
                amplitudes[i] = clamp(Math.round(level * drive), 0, 255);
            } else {
                amplitudes[i] = level > 0 ? VibrationEffect.DEFAULT_AMPLITUDE : 0;
            }
        }
        try {
            vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1));
        } catch (Throwable ignored) {
            // Some vendor ROMs can reject a request while haptics are disabled.
        }
        return startFrame + count;
    }

    /** Caller must hold {@link #audioLock}. */
    private int envelopeFrameAt(int positionMs) {
        int length = audioEnvelope == null ? 0 : audioEnvelope.length;
        if (length == 0 || positionMs <= 0) {
            return 0;
        }
        int frame = (int) (positionMs / MUSIC_FRAME_MS);
        return Math.max(0, Math.min(length, frame));
    }

    /** Caller must hold {@link #audioLock}. */
    private int firstBeatAtOrAfter(long timeMs) {
        int lo = 0;
        int hi = audioBeats.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (audioBeats.get(mid).timeMs < timeMs) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    /** Caller must hold {@link #audioLock}. */
    private void releaseMediaPlayer() {
        if (mediaPlayer != null) {
            try {
                mediaPlayer.setOnPreparedListener(null);
                mediaPlayer.setOnCompletionListener(null);
                mediaPlayer.setOnErrorListener(null);
                mediaPlayer.reset();
            } catch (Throwable ignored) {
            }
            try {
                mediaPlayer.release();
            } catch (Throwable ignored) {
            }
            mediaPlayer = null;
        }
        mediaPrepared = false;
        pendingAudioPlay = false;
    }

    private void ensureAudioThread() {
        if (audioThread == null || !audioThread.isAlive()) {
            audioThread = new HandlerThread("pulseplay-audio");
            audioThread.start();
            audioHandler = new Handler(audioThread.getLooper());
        }
    }

    private void removeAudioTicker() {
        Handler h = audioHandler;
        if (h != null) {
            h.removeCallbacks(audioTicker);
        }
    }

    // --------------------------------------------------------------- melody mode

    private void startNote(final int index, long atUptime) {
        if (state != State.PLAYING || song == null) {
            return;
        }
        if (index >= song.notes.size()) {
            handler.removeCallbacksAndMessages(null);
            cancelVibration();
            state = State.STOPPED;
            currentIndex = 0;
            noteDurationMs = 0L;
            listener.onFinished();
            return;
        }

        long now = SystemClock.uptimeMillis();
        if (atUptime < now) {
            atUptime = now;
        }

        Song.NoteEvent note = song.notes.get(index);
        currentIndex = index;
        noteStartUptime = atUptime;
        noteDurationMs = Math.max(24L, Math.round(note.beats * 60000.0 / song.bpm / speed));

        if (note.rest) {
            listener.onNote(note, 0);
        } else {
            // Higher notes get a slightly shorter pulse and a stronger motor drive.
            double onFraction = 0.80 + 0.10 * (1.0 - note.pitchNorm);
            long onMs = Math.max(16L, Math.min(noteDurationMs, Math.round(noteDurationMs * onFraction)));
            int amplitude;
            if (hasAmplitude) {
                float base = 70f + 185f * (float) Math.pow(note.pitchNorm, 0.85);
                amplitude = clamp(Math.round(base * strength), 1, 255);
            } else {
                amplitude = VibrationEffect.DEFAULT_AMPLITUDE;
            }
            try {
                vibrator.vibrate(VibrationEffect.createOneShot(onMs, amplitude));
            } catch (Throwable ignored) {
                // Some vendor ROMs can reject a request while haptics are disabled.
            }
            int visualAmplitude = hasAmplitude ? amplitude : Math.round(120 + 135 * note.pitchNorm);
            listener.onNote(note, visualAmplitude);
        }

        long nextAt = atUptime + noteDurationMs;
        handler.postAtTime(() -> startNote(index + 1, nextAt), nextAt);
    }

    private void cancelVibration() {
        if (vibrator == null) {
            return;
        }
        try {
            vibrator.cancel();
        } catch (Throwable ignored) {
        }
    }

    /** Playback position as a fraction of the whole track, 0..1. */
    public float getProgress() {
        if (audioMode) {
            if (audioDurationMs <= 0L) {
                return 0f;
            }
            long position = (state == State.PLAYING || state == State.PAUSED)
                    ? lastAudioPositionMs : 0L;
            return Math.max(0f, Math.min(1f, position / (float) audioDurationMs));
        }
        if (song == null || song.totalBeats <= 0f) {
            return 0f;
        }
        if (state == State.PLAYING && currentIndex >= 0 && currentIndex < song.notes.size()
                && noteDurationMs > 0L) {
            long elapsed = SystemClock.uptimeMillis() - noteStartUptime;
            float fraction = Math.max(0f, Math.min(1f, elapsed / (float) noteDurationMs));
            Song.NoteEvent note = song.notes.get(currentIndex);
            float beat = note.startBeat + note.beats * fraction;
            return Math.max(0f, Math.min(1f, beat / song.totalBeats));
        }
        if (state == State.PAUSED && currentIndex >= 0 && currentIndex < song.notes.size()) {
            return Math.max(0f, Math.min(1f, song.notes.get(currentIndex).startBeat / song.totalBeats));
        }
        return 0f;
    }

    public double getTotalSeconds() {
        if (audioMode) {
            return audioDurationMs / 1000.0;
        }
        if (song == null || song.bpm <= 0 || speed <= 0f) {
            return 0.0;
        }
        return song.totalBeats * 60.0 / song.bpm / speed;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
