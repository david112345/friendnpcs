package dev.friendnpcs;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.Collection;
import java.util.function.Supplier;

/**
 * Original "psycho-pop" execution soundtracks built from vanilla note blocks and SFX:
 *  1. Punchy 8-bit arcade intro over the opening card.
 *  2. High-BPM character-specific remix (chiptune, casino jazz-circus, punk guitar,
 *     manic banjo hoedown, eerie music-box waltz, or hell drag breakbeat).
 *  3. Sudden dead cut into a single hollow echoing bell note at the moment of death.
 */
final class ExecutionMusic {

    enum Theme {
        LUKE, ALEX, DEREK, COOPER, LANDON, HONEY, PIG, HELL_INTRO, HELL_LOOP
    }

    static final class Track {
        private BukkitTask task;
        private boolean stopped;

        void attach(BukkitTask task) {
            this.task = task;
        }

        /** Cuts the music dead with no fade and slams a single hollow echoing note. */
        void drop(Location at, Collection<Player> listeners) {
            stop();
            if (listeners == null) return;
            for (Player p : listeners) {
                if (p == null || !p.isOnline()) continue;
                Location target = at != null && at.getWorld() == p.getWorld() ? at : p.getLocation();
                p.playSound(target, Sound.BLOCK_BELL_RESONATE, SoundCategory.RECORDS, 1.0f, 0.5f);
                p.playSound(target, Sound.BLOCK_NOTE_BLOCK_BELL, SoundCategory.RECORDS, 1.1f, 0.5f);
            }
        }

        /** Stops playback silently. */
        void stop() {
            if (stopped) return;
            stopped = true;
            if (task != null) task.cancel();
            task = null;
        }

        boolean running() {
            return !stopped;
        }
    }

    /** Exact note-block pitch for semitones relative to F# (0 = F# low, 12 = F# mid, 24 = F# high). */
    static float pitch(int semitone) {
        double p = Math.pow(2.0, (semitone - 12) / 12.0);
        return (float) Math.max(0.5, Math.min(2.0, p));
    }

    // -1 denotes rest
    private static final int[] INTRO_LEAD = {12, 15, 19, 18, 15, 12, 19, 22, 24, -1};
    private static final int[] INTRO_BASS = {0, -1, 0, -1, 3, -1, 5, -1, 7, -1};

    private static final int[] LUKE_ARP = {12, 15, 19, 24, 19, 15, 10, 14, 17, 22, 17, 14, 8, 12, 15, 20};
    private static final int[] LUKE_MEL = {24, -1, 22, 19, -1, 24, 22, 19, 17, -1, 19, 22, 20, 19, 15, -1};

    private static final int[] ALEX_BASS = {0, -1, 3, 4, 5, -1, 7, 10, 12, -1, 10, 7, 5, -1, 3, 2};
    private static final int[] ALEX_STAB = {12, -1, -1, 15, -1, 18, -1, 19, -1, 22, 19, -1, 18, -1, 15, 14};

    private static final int[] DEREK_RIFF = {0, 0, 12, 0, 3, 3, 15, 3, 5, 5, 17, 5, 6, 5, 3, 2};
    private static final int[] DEREK_LEAD = {12, -1, 15, 17, -1, 18, 17, 15, 12, -1, 19, -1, 18, 17, 15, 14};

    private static final int[] COOPER_BANJO = {12, 16, 19, 24, 19, 16, 12, 19, 14, 17, 21, 24, 21, 17, 14, 19};
    private static final int[] COOPER_FLUTE = {24, -1, 21, 19, 16, -1, 19, 21, 24, 21, 19, -1, 17, 16, 14, -1};

    private static final int[] LANDON_BOX = {12, 15, 18, -1, 12, 15, 19, -1, 11, 14, 18, -1, 10, 13, 17, 22};
    private static final int[] LANDON_BASS = {0, -1, -1, 6, -1, -1, 0, -1, 1, -1, -1, 7, -1, -1, 5, -1};

    private static final int[] HELL_BASS = {
            0, -1, 3, -1, 5, -1, 6, 7, 12, -1, 10, -1, 7, -1, 5, 3,
            0, -1, 4, -1, 7, -1, 10, -1, 8, -1, 7, 5, 3, -1, 2, 1
    };
    private static final int[] HELL_LEAD = {
            12, 15, -1, 19, 18, -1, 15, 12, 19, 22, -1, 24, 22, 19, 18, -1,
            17, 19, 22, -1, 24, -1, 22, 20, 19, -1, 17, 15, 14, -1, 12, -1
    };
    private static final int[] HELL_CHOP = {22, -1, -1, -1, 24, -1, -1, 21, -1, -1, 22, -1, 19, -1, 18, -1};

    private static final int[] LOOP_BASS = {
            0, -1, 3, -1, 5, -1, 6, -1, 7, -1, 10, -1, 7, -1, 5, -1,
            2, -1, 5, -1, 7, -1, 9, -1, 10, -1, 9, -1, 7, -1, 4, -1,
            3, -1, 7, -1, 10, -1, 12, -1, 10, -1, 8, -1, 7, -1, 3, -1,
            5, -1, 8, -1, 7, -1, 5, -1, 3, -1, 2, -1, 1, -1, 0, -1
    };
    private static final int[] LOOP_MEL = {
            12, -1, -1, 15, -1, 19, -1, -1, 18, -1, 15, -1, 12, -1, -1, -1,
            14, -1, -1, 17, -1, 21, -1, -1, 19, -1, 17, -1, 14, -1, -1, -1,
            15, -1, 19, -1, 22, -1, 19, -1, 20, -1, 19, -1, 15, -1, -1, -1,
            17, -1, 15, -1, 14, -1, 12, -1, 15, -1, 14, -1, 12, -1, -1, -1
    };

    private ExecutionMusic() {
    }

    static Track start(FriendNPCsPlugin plugin, Supplier<Location> where, Supplier<Collection<Player>> listeners,
                       Theme theme, float volume) {
        Track track = new Track();
        final int[] step = {0};
        final boolean direct = theme == Theme.HELL_LOOP || theme == Theme.HELL_INTRO;
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!track.running() || !plugin.isEnabled()) {
                track.stop();
                return;
            }
            Collection<Player> ps = listeners.get();
            if (ps == null || ps.isEmpty()) return;
            Location loc = where.get();
            int s = step[0]++;
            if (theme == Theme.HELL_LOOP) {
                playLoop(ps, loc, s, volume, direct);
            } else if (theme == Theme.HELL_INTRO) {
                playHellIntro(ps, loc, s, volume, direct);
            } else {
                playFinisher(ps, loc, s, theme, volume, direct);
            }
        }, 0L, 2L);
        track.attach(task);
        return track;
    }

    private static void playFinisher(Collection<Player> ps, Location loc, int s, Theme theme, float vol, boolean direct) {
        if (s < INTRO_LEAD.length) {
            // Part 1: 8-bit retro arcade intro ("twisted game show" vibe)
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, INTRO_LEAD[s], 0.9f * vol, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, INTRO_BASS[s], 0.8f * vol, direct);
            if (s % 2 == 0) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.85f, 0.95f * vol, direct);
            else emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.15f, 0.65f * vol, direct);
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, s % 2 == 0 ? 1.5f : 1.8f, 0.45f * vol, direct);
            return;
        }
        int i = (s - INTRO_LEAD.length) & 15;
        // High-BPM driving breakbeat
        if (i == 0 || i == 3 || i == 6 || i == 10 || i == 14) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.9f, 0.85f * vol, direct);
        }
        if (i == 4 || i == 12 || i == 15) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, i == 15 ? 1.4f : 1.1f, 0.7f * vol, direct);
        }
        emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, i % 2 == 0 ? 1.5f : 1.9f, 0.35f * vol, direct);

        // Part 2: Character-specific psycho-pop remix
        switch (theme) {
            case LUKE -> {
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, LUKE_ARP[i], 0.7f * vol, direct);
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_PLING, LUKE_MEL[i], 0.65f * vol, direct);
                if (i % 4 == 3) emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, 24, 0.45f * vol, direct);
            }
            case ALEX -> {
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, ALEX_BASS[i], 0.9f * vol, direct);
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE, ALEX_STAB[i], 0.75f * vol, direct);
                if (i == 4 || i == 12) emitRaw(ps, loc, Sound.ENTITY_VILLAGER_YES, 1.55f + (i == 12 ? 0.25f : 0f), 0.35f * vol, direct);
                if (i % 4 == 2) emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_PLING, ALEX_STAB[i], 0.55f * vol, direct);
            }
            case DEREK -> {
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_GUITAR, DEREK_RIFF[i], 0.85f * vol, direct);
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, DEREK_LEAD[i], 0.6f * vol, direct);
                if (i % 2 == 1) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.75f, 0.5f * vol, direct);
            }
            case COOPER -> {
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BANJO, COOPER_BANJO[i], 0.8f * vol, direct);
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_FLUTE, COOPER_FLUTE[i], 0.6f * vol, direct);
                if (i % 4 == 0 || i == 14) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_COW_BELL, 1.0f + (i == 14 ? 0.25f : 0f), 0.65f * vol, direct);
            }
            case HONEY -> {
                int[] honeyBass = {0, -1, 3, -1, 5, -1, 7, 10, 12, -1, 10, 7, 5, -1, 3, 2};
                int[] honeyArp = {12, 16, 19, 24, 22, 19, 16, 21, 14, 17, 21, 24, 19, 17, 16, 12};
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, honeyBass[i], 0.9f * vol, direct);
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_CHIME, honeyArp[i], 0.72f * vol, direct);
                if (i % 2 == 0) emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_FLUTE, honeyArp[i], 0.58f * vol, direct);
                if (i == 3 || i == 11) emitRaw(ps, loc, Sound.BLOCK_BEEHIVE_DRIP, 1.15f + (i == 11 ? 0.2f : 0f), 0.7f * vol, direct);
                if (i == 7 || i == 15) emitRaw(ps, loc, Sound.ENTITY_VILLAGER_YES, i == 15 ? 1.75f : 1.5f, 0.35f * vol, direct);
            }
            case PIG -> { // Heavy gym-metal power chords + clanging iron plates
                int[] pigRiff = {0, 0, 0, 3, 0, 0, 5, 3, 0, 0, 6, 5, 3, 2, 0, -1};
                int[] pigBass = {0, -1, 0, -1, 0, -1, 5, 3, 0, -1, 6, 5, 3, -1, 0, -1};
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_GUITAR, pigRiff[i], 0.95f * vol, direct);
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, pigBass[i], 0.95f * vol, direct);
                if (i == 0 || i == 8) emitRaw(ps, loc, Sound.BLOCK_ANVIL_LAND, 0.55f + (i == 8 ? 0.1f : 0f), 0.45f * vol, direct);
                if (i % 4 == 2) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_COW_BELL, i == 14 ? 1.25f : 0.95f, 0.7f * vol, direct);
            }
            default -> { // LANDON: eerie twisted music-box waltz + heavy bass + glitches
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_CHIME, LANDON_BOX[i], 0.7f * vol, direct);
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_HARP, LANDON_BOX[i], 0.6f * vol, direct);
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, LANDON_BASS[i], 0.9f * vol, direct);
                if (i == 7 || i == 15) emitRaw(ps, loc, Sound.ENTITY_ALLAY_AMBIENT_WITHOUT_ITEM, 1.6f, 0.35f * vol, direct);
            }
        }
    }

    private static void playHellIntro(Collection<Player> ps, Location loc, int s, float vol, boolean direct) {
        if (s < 12) {
            // Punchy 8-bit "GAME OVER" arcade fanfare
            int[] notes = {12, 12, 15, 19, -1, 18, 15, 12, 19, 22, 24, -1};
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, notes[s], 0.95f * vol, direct);
            if (s % 2 == 0) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.85f, 0.9f * vol, direct);
            if (s == 1 || s == 5 || s == 9) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.2f, 0.75f * vol, direct);
            return;
        }
        int i = (s - 12) & 31;
        int c = i & 15;
        // Manic breakbeat escalating as the tunnel drag speeds up
        if (c == 0 || c == 3 || c == 6 || c == 10 || c == 13) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.9f, 0.9f * vol, direct);
        }
        if (c == 4 || c == 12 || (s > 35 && c == 15)) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.2f, 0.75f * vol, direct);
        }
        emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, c % 2 == 0 ? 1.5f : 1.95f, 0.4f * vol, direct);
        emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, HELL_BASS[i], 0.85f * vol, direct);
        emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, HELL_LEAD[i], 0.75f * vol, direct);
        if (c % 4 == 2) emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE, HELL_LEAD[i], 0.55f * vol, direct);
        if (HELL_CHOP[c] >= 0) {
            emitRaw(ps, loc, Sound.ENTITY_ALLAY_AMBIENT_WITHOUT_ITEM, pitch(HELL_CHOP[c]), 0.28f * vol, direct);
            emitRaw(ps, loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, pitch(HELL_CHOP[c]), 0.35f * vol, direct);
        }
    }

    private static void playLoop(Collection<Player> ps, Location loc, int s, float vol, boolean direct) {
        int i = s & 63;
        int bar = i & 15;
        // Upbeat, quiet jazzy-circus electronic pulse behind the poker table
        if (bar == 0 || bar == 6 || bar == 10) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.85f, 0.55f * vol, direct);
        if (bar == 4 || bar == 12) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.05f, 0.4f * vol, direct);
        if (bar % 2 == 0 || bar == 7 || bar == 15) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, bar % 2 == 0 ? 1.45f : 1.75f, 0.28f * vol, direct);
        emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, LOOP_BASS[i], 0.8f * vol, direct);
        if (LOOP_MEL[i] >= 0) {
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, LOOP_MEL[i], 0.38f * vol, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_PLING, LOOP_MEL[i], 0.45f * vol, direct);
        }
        if (bar == 14 && (i == 14 || i == 46)) {
            emitRaw(ps, loc, Sound.ENTITY_ALLAY_AMBIENT_WITHOUT_ITEM, 1.5f, 0.22f * vol, direct);
        }
    }

    private static void emit(Collection<Player> ps, Location loc, Sound sound, int semitone, float vol, boolean direct) {
        if (semitone < 0 || vol <= 0.001f) return;
        emitRaw(ps, loc, sound, pitch(semitone), vol, direct);
    }

    private static void emitRaw(Collection<Player> ps, Location loc, Sound sound, float p, float vol, boolean direct) {
        if (vol <= 0.001f) return;
        float clamped = Math.max(0.5f, Math.min(2.0f, p));
        for (Player pl : ps) {
            if (pl == null || !pl.isOnline()) continue;
            Location target = direct || loc == null || loc.getWorld() != pl.getWorld() ? pl.getLocation() : loc;
            pl.playSound(target, sound, SoundCategory.RECORDS, vol, clamped);
        }
    }
}
