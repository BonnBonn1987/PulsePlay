package com.freebuff.pulseplay;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One melody that can be played on a vibration motor.
 * The note text is a whitespace-separated list of "Pitch:beats" tokens,
 * for example "E5:1 D#5:0.5 R:1". "R" is a rest.
 */
public final class Song {

    public static final class NoteEvent {
        public final String name;
        public final int midi;
        public final boolean rest;
        public final float beats;
        public final float startBeat;
        /** 0 for the lowest note of the song, 1 for the highest. */
        public final float pitchNorm;

        NoteEvent(String name, int midi, boolean rest, float beats, float startBeat, float pitchNorm) {
            this.name = name;
            this.midi = midi;
            this.rest = rest;
            this.beats = beats;
            this.startBeat = startBeat;
            this.pitchNorm = pitchNorm;
        }
    }

    private static final class Raw {
        final String name;
        final int midi;
        final boolean rest;
        final float beats;
        final float startBeat;

        Raw(String name, int midi, boolean rest, float beats, float startBeat) {
            this.name = name;
            this.midi = midi;
            this.rest = rest;
            this.beats = beats;
            this.startBeat = startBeat;
        }
    }

    public final String title;
    public final String composer;
    public final int bpm;
    public final int accent1;
    public final int accent2;
    public final List<NoteEvent> notes;
    public final float totalBeats;

    public Song(String title, String composer, int bpm, int accent1, int accent2, String noteText) {
        this.title = title;
        this.composer = composer;
        this.bpm = bpm;
        this.accent1 = accent1;
        this.accent2 = accent2;

        String[] tokens = noteText.trim().split("\\s+");
        List<Raw> raw = new ArrayList<>(tokens.length);
        float beat = 0f;
        int minMidi = 127;
        int maxMidi = 0;

        for (String token : tokens) {
            int colon = token.indexOf(':');
            if (colon <= 0 || colon == token.length() - 1) {
                throw new IllegalArgumentException("Bad note token: " + token);
            }
            String pitch = token.substring(0, colon);
            float beats = Float.parseFloat(token.substring(colon + 1));
            if (beats <= 0f) {
                throw new IllegalArgumentException("Note length must be positive: " + token);
            }
            boolean rest = pitch.equals("R");
            int midi = rest ? -1 : midiOf(pitch);
            if (!rest) {
                minMidi = Math.min(minMidi, midi);
                maxMidi = Math.max(maxMidi, midi);
            }
            raw.add(new Raw(pitch, midi, rest, beats, beat));
            beat += beats;
        }

        int range = Math.max(0, maxMidi - minMidi);
        List<NoteEvent> events = new ArrayList<>(raw.size());
        for (Raw r : raw) {
            float norm = r.rest ? 0f : (range == 0 ? 0.5f : (r.midi - minMidi) / (float) range);
            events.add(new NoteEvent(r.name, r.midi, r.rest, r.beats, r.startBeat, norm));
        }
        this.notes = Collections.unmodifiableList(events);
        this.totalBeats = beat;
    }

    private static int midiOf(String pitch) {
        char letter = Character.toUpperCase(pitch.charAt(0));
        int semitone;
        switch (letter) {
            case 'C': semitone = 0; break;
            case 'D': semitone = 2; break;
            case 'E': semitone = 4; break;
            case 'F': semitone = 5; break;
            case 'G': semitone = 7; break;
            case 'A': semitone = 9; break;
            case 'B': semitone = 11; break;
            default: throw new IllegalArgumentException("Bad pitch: " + pitch);
        }
        int index = 1;
        if (pitch.length() > 1) {
            char accidental = pitch.charAt(1);
            if (accidental == '#') {
                semitone += 1;
                index = 2;
            } else if (accidental == 'b') {
                semitone -= 1;
                index = 2;
            }
        }
        int octave = Integer.parseInt(pitch.substring(index));
        return 12 * (octave + 1) + semitone;
    }
}
