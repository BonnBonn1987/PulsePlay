package com.freebuff.pulseplay;

/** One beat found in an audio file. */
public final class Beat {
    /** Time from the start of the file, in milliseconds. */
    public final long timeMs;
    /** Relative strength of the beat, 0..1. */
    public final float strength;

    public Beat(long timeMs, float strength) {
        this.timeMs = timeMs;
        this.strength = strength;
    }
}
