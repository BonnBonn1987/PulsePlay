package com.freebuff.pulseplay;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Built-in melodies. All of them are traditional or public-domain pieces. */
public final class Songs {

    private Songs() {
    }

    public static List<Song> all() {
        List<Song> songs = new ArrayList<>();

        songs.add(new Song(
                "Ode to Joy",
                "Ludwig van Beethoven",
                116,
                0xFFFFC857,
                0xFFFF6B6B,
                "E4:1 E4:1 F4:1 G4:1 G4:1 F4:1 E4:1 D4:1 C4:1 C4:1 D4:1 E4:1 E4:1.5 D4:0.5 D4:2 " +
                "E4:1 E4:1 F4:1 G4:1 G4:1 F4:1 E4:1 D4:1 C4:1 C4:1 D4:1 E4:1 D4:1.5 C4:0.5 C4:2 " +
                "D4:1 D4:1 E4:1 C4:1 D4:1 E4:0.5 F4:0.5 E4:1 C4:1 D4:1 E4:0.5 F4:0.5 E4:1 D4:1 C4:1 D4:1 G3:2 " +
                "E4:1 E4:1 F4:1 G4:1 G4:1 F4:1 E4:1 D4:1 C4:1 C4:1 D4:1 E4:1 D4:1.5 C4:0.5 C4:2"
        ));

        songs.add(new Song(
                "Für Elise",
                "Ludwig van Beethoven",
                116,
                0xFFA78BFA,
                0xFFF472B6,
                "E5:0.5 D#5:0.5 E5:0.5 D#5:0.5 E5:0.5 B4:0.5 D5:0.5 C5:0.5 A4:2.5 " +
                "C4:0.5 E4:0.5 A4:0.5 B4:2.5 E4:0.5 G#4:0.5 B4:0.5 C5:2.5 E4:0.5 " +
                "E5:0.5 D#5:0.5 E5:0.5 D#5:0.5 E5:0.5 B4:0.5 D5:0.5 C5:0.5 A4:2.5 " +
                "C4:0.5 E4:0.5 A4:0.5 B4:2.5 E4:0.5 C5:0.5 B4:0.5 A4:3"
        ));

        songs.add(new Song(
                "Twinkle Twinkle",
                "Traditional",
                110,
                0xFF38BDF8,
                0xFF818CF8,
                "C5:1 C5:1 G5:1 G5:1 A5:1 A5:1 G5:2 " +
                "F5:1 F5:1 E5:1 E5:1 D5:1 D5:1 C5:2 " +
                "G5:1 G5:1 F5:1 F5:1 E5:1 E5:1 D5:2 " +
                "G5:1 G5:1 F5:1 F5:1 E5:1 E5:1 D5:2 " +
                "C5:1 C5:1 G5:1 G5:1 A5:1 A5:1 G5:2 " +
                "F5:1 F5:1 E5:1 E5:1 D5:1 D5:1 C5:2"
        ));

        songs.add(new Song(
                "Happy Birthday",
                "Traditional",
                112,
                0xFFFF5FA2,
                0xFFFFB86B,
                "C4:0.75 C4:0.25 D4:1 C4:1 F4:1 E4:2 " +
                "C4:0.75 C4:0.25 D4:1 C4:1 G4:1 F4:2 " +
                "C4:0.75 C4:0.25 C5:1 A4:1 F4:1 E4:1 D4:2 " +
                "Bb4:0.75 Bb4:0.25 A4:1 F4:1 G4:1 F4:2"
        ));

        songs.add(new Song(
                "Jingle Bells",
                "James Lord Pierpont",
                132,
                0xFF7DD3FC,
                0xFF5EEAD4,
                "E5:1 E5:1 E5:2 E5:1 E5:1 E5:2 E5:1 G5:1 C5:1.5 D5:0.5 E5:4 " +
                "F5:1 F5:1 F5:1.5 F5:0.5 F5:1 E5:1 E5:1.5 E5:0.5 E5:1 D5:1 D5:1 E5:1 D5:2 G5:2 " +
                "E5:1 E5:1 E5:2 E5:1 E5:1 E5:2 E5:1 G5:1 C5:1.5 D5:0.5 E5:4 " +
                "F5:1 F5:1 F5:1.5 F5:0.5 F5:1 E5:1 E5:1.5 E5:0.5 E5:1 D5:1 D5:1 E5:1 D5:2 G5:2"
        ));

        songs.add(new Song(
                "Symphony No. 5",
                "Ludwig van Beethoven",
                108,
                0xFFFF4D6D,
                0xFF8B5CF6,
                "G4:0.5 G4:0.5 G4:0.5 Eb4:2.5 R:0.5 F4:0.5 F4:0.5 F4:0.5 D4:3 R:0.5 " +
                "G4:0.5 G4:0.5 G4:0.5 Eb4:2.5 R:0.5 Ab4:0.5 Ab4:0.5 Ab4:0.5 F4:2.5 R:0.5 " +
                "Bb4:0.5 Bb4:0.5 Bb4:0.5 G4:3.5"
        ));

        songs.add(new Song(
                "Frère Jacques",
                "Traditional",
                112,
                0xFF34D399,
                0xFF38BDF8,
                "C5:1 D5:1 E5:1 C5:1 C5:1 D5:1 E5:1 C5:1 E5:1 F5:1 G5:2 E5:1 F5:1 G5:2 " +
                "G5:0.5 A5:0.5 G5:0.5 F5:0.5 E5:1 C5:1 G5:0.5 A5:0.5 G5:0.5 F5:0.5 E5:1 C5:1 " +
                "C5:1 G4:1 C5:2 C5:1 G4:1 C5:2"
        ));

        return Collections.unmodifiableList(songs);
    }
}
