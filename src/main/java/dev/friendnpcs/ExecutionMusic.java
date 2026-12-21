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
 * Procedural 1-tick spatial cinema sound and music engine built from vanilla instruments,
 * foley, ambient beds, horns, maces, sculk, glass, and stereo-panned ear offsets.
 *
 * Preserves the legacy {@link Theme} API for LifeGame and SteroidSystem while powering
 * dynamic finisher scores ({@link Style} + {@link DropStyle}) with live silence holds,
 * risers, intensity escalations, and one-shot impact layers.
 */
final class ExecutionMusic {

    enum Theme {
        LUKE, ALEX, DEREK, COOPER, LANDON, HONEY, PIG, HELL_INTRO, HELL_LOOP
    }

    enum Style {
        PSYCHO_POP,
        SCARY_PIANO,
        HYPERPOP,
        MARVEL_CINEMA,
        PHONK_METAL,
        VOID_RIFT
    }

    enum DropStyle {
        HOLLOW_BELL,
        PIANO_SLAM,
        MACE_THUNDER,
        GLITCH_CRASH,
        PORTAL_IMPLOSION
    }

    static final class Track {
        private final FriendNPCsPlugin plugin;
        private final DropStyle dropStyle;
        private final float volume;
        private final boolean direct;
        private BukkitTask task;
        private boolean stopped;
        private boolean intense;
        private int silenceTicks;
        private int riserTicks;
        private int riserTotal;

        Track() {
            this(null, DropStyle.HOLLOW_BELL, 1.0f, false);
        }

        Track(FriendNPCsPlugin plugin, DropStyle dropStyle, float volume, boolean direct) {
            this.plugin = plugin;
            this.dropStyle = dropStyle == null ? DropStyle.HOLLOW_BELL : dropStyle;
            this.volume = volume;
            this.direct = direct;
        }

        void attach(BukkitTask task) {
            this.task = task;
        }

        /** Holds the music silent for {@code ticks} ticks (dramatic breath-hold before a strike). */
        void silence(int ticks) {
            this.silenceTicks = Math.max(this.silenceTicks, ticks);
        }

        /** Switches the track into climax mode: denser percussion, extra octaves, and stutters. */
        void intensify() {
            this.intense = true;
        }

        /** Plays an ascending tension riser over {@code ticks} ticks. */
        void riser(int ticks) {
            this.riserTotal = Math.max(1, ticks);
            this.riserTicks = this.riserTotal;
        }

        /** Fires a one-shot cinematic impact/foley layer without interrupting the score. */
        void impact(String kind, Location at, Collection<Player> listeners) {
            playImpact(kind, at, listeners, Math.max(0.85f, volume), direct);
        }

        /** Cuts the music dead with no fade and fires the track's signature ending drop. */
        void drop(Location at, Collection<Player> listeners) {
            stop();
            if (listeners == null || listeners.isEmpty()) return;
            playDrop(plugin, dropStyle, at, listeners, Math.max(0.9f, volume), direct);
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

    // ================================================================ score tables (-1 = rest)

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

    private static final int[] PSYCHO_CHORD = {0, -1, -1, 3, -1, 6, -1, 7, 0, -1, 5, -1, 6, -1, 3, 2};
    private static final int[] PSYCHO_LEAD = {12, 15, -1, 19, 18, 19, 22, -1, 24, 22, 19, 15, 18, -1, 15, 12};

    private static final int[] PIANO_L = {12, 15, 19, 18, 12, 11, 14, 18, -1, 12, 15, 22, 21, 18, 12, -1};
    private static final int[] PIANO_R = {24, -1, 23, -1, 18, 19, -1, -1, 22, -1, 18, 15, -1, 12, 11, -1};
    private static final int[] PIANO_B = {0, -1, -1, -1, 0, -1, -1, -1, 1, -1, -1, -1, 6, -1, 0, -1};

    private static final int[] HYPER_ARP = {12, 24, 19, 15, 22, 17, 24, 20, 12, 19, 24, 22, 15, 24, 19, 14};
    private static final int[] HYPER_BASS = {0, 0, -1, 0, 5, -1, 5, 7, 3, 3, -1, 3, 7, 6, 5, 2};
    private static final int[] HYPER_VOX = {24, -1, 22, -1, -1, 24, -1, 19, 20, -1, 24, -1, 22, -1, 24, -1};

    private static final int[] MARVEL_ROOT = {0, -1, 0, -1, 0, -1, 3, -1, 5, -1, 5, -1, 7, -1, 6, -1};
    private static final int[] MARVEL_LEAD = {12, -1, -1, 19, 19, -1, 22, -1, 24, -1, -1, 22, 19, -1, 17, 15};
    private static final int[] MARVEL_HARM = {16, -1, -1, 12, 15, -1, 17, -1, 19, -1, -1, 17, 14, -1, 12, 10};

    private static final int[] PHONK_COW = {15, 15, 18, -1, 15, 12, 15, 19, 18, -1, 15, 12, 14, 15, 12, -1};
    private static final int[] PHONK_GTR = {0, 0, -1, 0, 3, 0, -1, 0, 6, -1, 5, 3, 0, -1, 2, -1};

    private static final int[] VOID_ARP = {12, 18, 19, 24, 18, 13, 19, 22, 11, 17, 23, 18, 12, 18, 15, 21};
    private static final int[] VOID_SUB = {0, -1, -1, 6, -1, -1, 1, -1, 0, -1, -1, 7, -1, -1, 6, -1};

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

    // ================================================================ starters

    /** Backwards-compatible legacy Theme entry point (used by LifeGame). */
    static Track start(FriendNPCsPlugin plugin, Supplier<Location> where, Supplier<Collection<Player>> listeners,
                       Theme theme, float volume) {
        Track track = new Track(plugin, DropStyle.HOLLOW_BELL, volume,
                theme == Theme.HELL_LOOP || theme == Theme.HELL_INTRO);
        final int[] step = {0};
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
                playLoop(ps, loc, s, volume, track.direct);
            } else if (theme == Theme.HELL_INTRO) {
                playHellIntro(ps, loc, s, volume, track.direct);
            } else {
                playFinisher(ps, loc, s, theme, volume, track.direct);
            }
        }, 0L, 2L);
        track.attach(task);
        return track;
    }

    /** New 1-tick spatial multi-genre cinematic sound engine for Finishers. */
    static Track start(FriendNPCsPlugin plugin, Supplier<Location> where, Supplier<Collection<Player>> listeners,
                       Style style, DropStyle dropStyle, float volume) {
        Track track = new Track(plugin, dropStyle, volume, true);
        final int[] tick = {0};
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!track.running() || !plugin.isEnabled()) {
                track.stop();
                return;
            }
            int t = tick[0]++;
            Collection<Player> ps = listeners.get();
            if (ps == null || ps.isEmpty()) return;
            Location loc = where.get();

            // Active riser layers ride even during a breath-hold silence
            if (track.riserTicks > 0) {
                double prog = 1.0 - (track.riserTicks / (double) track.riserTotal);
                playRiserTick(ps, loc, t, prog, volume, track.direct);
                track.riserTicks--;
            }

            if (track.silenceTicks > 0) {
                track.silenceTicks--;
                return;
            }

            switch (style) {
                case PSYCHO_POP -> playPsychoPop(ps, loc, t, volume, track.intense, track.direct);
                case SCARY_PIANO -> playScaryPiano(ps, loc, t, volume, track.intense, track.direct);
                case HYPERPOP -> playHyperpop(ps, loc, t, volume, track.intense, track.direct);
                case MARVEL_CINEMA -> playMarvelCinema(ps, loc, t, volume, track.intense, track.direct);
                case PHONK_METAL -> playPhonkMetal(ps, loc, t, volume, track.intense, track.direct);
                case VOID_RIFT -> playVoidRift(ps, loc, t, volume, track.intense, track.direct);
            }
        }, 0L, 1L);
        track.attach(task);
        return track;
    }

    // ================================================================ 1-tick genre engines

    private static void playPsychoPop(Collection<Player> ps, Location loc, int t, float vol, boolean intense, boolean direct) {
        // Arcade opening sting (first 20 ticks)
        if (t < 20) {
            if (t % 2 != 0) return;
            int s = t / 2;
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, INTRO_LEAD[s], 0.9f * vol, s % 2 == 0 ? -2.2 : 2.2, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, INTRO_BASS[s], 0.85f * vol, direct);
            if (s % 2 == 0) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.82f, 0.95f * vol, direct);
            else emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.2f, 0.7f * vol, direct);
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, s % 2 == 0 ? 1.55f : 1.9f, 0.42f * vol, direct);
            return;
        }
        int step = (t - 20) / 2;
        int i = step & 15;
        boolean half = ((t - 20) & 1) == 1;
        // 1-tick micro-ratchet fills during intense mode
        if (half) {
            if (intense && (i == 7 || i == 14 || i == 15)) {
                emitPan(ps, loc, Sound.BLOCK_CHAIN_HIT, 1.75f, 0.42f * vol, i == 14 ? -2.4 : 2.4, direct);
                emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(PSYCHO_LEAD[i] >= 0 ? PSYCHO_LEAD[i] : 24),
                        0.45f * vol, 2.2, direct);
            }
            return;
        }
        float pBoost = intense ? 1.15f : 1.0f;
        if (i == 0 || i == 3 || i == 6 || i == 10 || i == 14) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.88f, 0.9f * vol * pBoost, direct);
        }
        if (i == 4 || i == 12 || i == 15) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, i == 15 ? 1.45f : 1.12f, 0.72f * vol * pBoost, direct);
            emitPan(ps, loc, Sound.BLOCK_CHAIN_HIT, 1.4f, 0.4f * vol, i == 4 ? -2.5 : 2.5, direct);
        }
        emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, i % 2 == 0 ? 1.5f : 1.92f, 0.35f * vol, direct);

        // Copper brass circus stabs + chiptune lead + stereo vocal chops
        if (PSYCHO_CHORD[i] >= 0) {
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET, pitch(PSYCHO_CHORD[i] + 12), 0.58f * vol, -2.5, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE, pitch(PSYCHO_CHORD[i] + 12), 0.5f * vol, 2.5, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, PSYCHO_CHORD[i], 0.88f * vol, direct);
        }
        if (PSYCHO_LEAD[i] >= 0) {
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(PSYCHO_LEAD[i]), 0.68f * vol, i % 2 == 0 ? -2.0 : 2.0, direct);
            if (intense) {
                emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET, pitch(PSYCHO_LEAD[i]), 0.42f * vol, 2.0, direct);
            }
        }
        if (i == 3 || i == 7 || i == 11 || i == 15) {
            double pan = i % 8 == 3 ? -2.8 : 2.8;
            emitPan(ps, loc, Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, i == 15 ? 1.85f : 1.5f, 0.35f * vol, pan, direct);
            emitPan(ps, loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, pitch(i == 15 ? 24 : 19), 0.48f * vol, -pan, direct);
        }
    }

    private static void playScaryPiano(Collection<Player> ps, Location loc, int t, float vol, boolean intense, boolean direct) {
        // Slow rubato spacing: every 6 ticks (5 when intense), eerie pauses on beats 8 & 15
        int pace = intense ? 5 : 6;
        if (t % pace != 0) {
            // Heartbeat echo & creaking wood foley on off-ticks
            if (t % (pace * 2) == 2 && intense) {
                emitRaw(ps, loc, Sound.ENTITY_WARDEN_HEARTBEAT, 0.9f, 0.7f * vol, direct);
            }
            return;
        }
        int step = t / pace;
        int i = step & 15;
        if (step == 0 || (intense && i == 0 && step % 32 == 0)) {
            emitRaw(ps, loc, Sound.AMBIENT_CAVE, 0.62f, 0.6f * vol, direct);
        }
        // Stereo-detuned haunted grand piano
        if (PIANO_L[i] >= 0) {
            float p = pitch(PIANO_L[i]);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_HARP, p, 0.85f * vol, -2.6, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_HARP, p * 0.975f, 0.72f * vol, 2.6, direct);
        }
        if (PIANO_R[i] >= 0) {
            float p = pitch(PIANO_R[i]);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE, p, 0.55f * vol, 2.8, direct);
            if (intense) {
                emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_HARP, p * 1.02f, 0.45f * vol, -2.8, direct);
            }
        }
        if (PIANO_B[i] >= 0) {
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, PIANO_B[i], 0.92f * vol, direct);
            emitRaw(ps, loc, Sound.ENTITY_WARDEN_HEARTBEAT, intense ? 1.15f : 0.85f, 0.85f * vol, direct);
        }
        if (i == 4 || i == 11) {
            emitPan(ps, loc, Sound.ENTITY_CREAKING_TWITCH, 0.85f, 0.45f * vol, i == 4 ? -2.8 : 2.8, direct);
        }
        if (i == 7 || i == 14) {
            emitPan(ps, loc, Sound.BLOCK_SCULK_SENSOR_CLICKING, 1.3f, 0.45f * vol, i == 7 ? 2.6 : -2.6, direct);
        }
        if (intense && i == 12) {
            emitRaw(ps, loc, Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, 0.68f, 0.36f * vol, direct);
        }
    }

    private static void playHyperpop(Collection<Player> ps, Location loc, int t, float vol, boolean intense, boolean direct) {
        int step = t / 2;
        int i = step & 15;
        boolean odd = (t & 1) == 1;

        // 1-tick chaotic bit-stutter bursts on fills & climax
        if (odd) {
            if (i == 7 || i == 15 || (intense && (i == 3 || i == 11 || i == 14))) {
                int n = HYPER_ARP[i];
                emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(n) * 1.01f, 0.5f * vol, i % 4 == 3 ? 2.8 : -2.8, direct);
                emitPan(ps, loc, Sound.BLOCK_GLASS_BREAK, 1.95f, 0.14f * vol, -2.6, direct);
            }
            return;
        }
        float pBoost = intense ? 1.15f : 1.0f;
        // Sub-heavy 808 kicks
        if (i == 0 || i == 3 || i == 6 || i == 9 || i == 12 || (intense && i == 14)) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.55f, 1.0f * vol * pBoost, direct);
            emitRaw(ps, loc, Sound.BLOCK_HEAVY_CORE_HIT, 0.55f, 0.65f * vol * pBoost, direct);
        }
        // Metallic glass-shatter hyperpop snares
        if (i == 4 || i == 12 || (intense && i == 15)) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.45f, 0.72f * vol * pBoost, direct);
            emitPan(ps, loc, Sound.BLOCK_GLASS_BREAK, 1.85f, 0.24f * vol * pBoost, -2.6, direct);
            emitPan(ps, loc, Sound.BLOCK_METAL_HIT, 1.75f, 0.36f * vol * pBoost, 2.6, direct);
        }
        // Detuned L/R supersaw
        int lead = HYPER_ARP[i];
        if (lead >= 0) {
            float p = pitch(lead);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, p * 0.992f, 0.66f * vol, -2.8, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, p * 1.008f, 0.66f * vol, 2.8, direct);
            if (i % 2 == 0) {
                emitPan(ps, loc, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, p, 0.42f * vol, (i % 4 == 0) ? -2.2 : 2.2, direct);
            }
        }
        if (HYPER_BASS[i] >= 0) {
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, HYPER_BASS[i], 0.95f * vol, direct);
        }
        if (HYPER_VOX[i] >= 0) {
            emitPan(ps, loc, Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, Math.min(2.0f, pitch(HYPER_VOX[i])),
                    0.42f * vol, i % 4 == 0 ? 2.8 : -2.8, direct);
        }
    }

    private static void playMarvelCinema(Collection<Player> ps, Location loc, int t, float vol, boolean intense, boolean direct) {
        if (t % 3 != 0) {
            if (intense && t % 3 == 1 && (t / 3) % 4 == 3) {
                emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.72f, 0.55f * vol, direct);
            }
            return;
        }
        int step = t / 3;
        int i = step & 15;
        float pBoost = intense ? 1.15f : 1.0f;

        // Epic section-start horn BRAAAM
        if (i == 0 && step % 32 == 0) {
            emitRaw(ps, loc, Sound.ITEM_GOAT_HORN_SOUND_2, 0.62f, 0.65f * vol, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 0.5f, 0.8f * vol, -2.5, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET_OXIDIZED, 0.5f, 0.8f * vol, 2.5, direct);
        } else if (i == 0 && step % 16 == 0) {
            emitRaw(ps, loc, Sound.ITEM_GOAT_HORN_SOUND_5, 0.7f, 0.5f * vol, direct);
        }

        // War-drum taiko ostinato
        if (i == 0 || i == 2 || i == 5 || i == 8 || i == 10 || i == 13 || i == 14) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, i % 8 == 0 ? 0.65f : 0.85f, 0.92f * vol * pBoost, direct);
            emitRaw(ps, loc, Sound.BLOCK_HEAVY_CORE_HIT, 0.7f, 0.55f * vol * pBoost, direct);
        }
        if (i == 0 || i == 8) {
            emitRaw(ps, loc, Sound.BLOCK_ANVIL_LAND, 0.5f, 0.35f * vol * pBoost, direct);
        }
        if (i == 12 || i == 15) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 0.95f, 0.65f * vol * pBoost, direct);
        }
        if (i == 14) {
            emitRaw(ps, loc, Sound.ENTITY_BREEZE_INHALE, 1.1f, 0.5f * vol, direct);
        }

        // Stacked copper brass chords & soaring melody
        if (MARVEL_ROOT[i] >= 0) {
            float p = pitch(MARVEL_ROOT[i]);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, MARVEL_ROOT[i], 0.72f * vol, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET_OXIDIZED, p, 0.6f * vol, -2.6, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET_EXPOSED, pitch(MARVEL_ROOT[i] + 7), 0.52f * vol, 2.6, direct);
        }
        if (MARVEL_LEAD[i] >= 0) {
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET, pitch(MARVEL_LEAD[i]), 0.8f * vol, -1.8, direct);
            if (intense) {
                emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET, pitch(Math.min(24, MARVEL_LEAD[i] + 12)), 0.5f * vol, 2.2, direct);
            }
        }
        if (MARVEL_HARM[i] >= 0) {
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET_EXPOSED, pitch(MARVEL_HARM[i]), 0.58f * vol, 1.8, direct);
        }
    }

    private static void playPhonkMetal(Collection<Player> ps, Location loc, int t, float vol, boolean intense, boolean direct) {
        if (t % 2 != 0) {
            if (intense && ((t / 2) & 15) >= 12) {
                emitPan(ps, loc, Sound.BLOCK_CHAIN_HIT, 1.8f, 0.38f * vol, (t % 4 == 1) ? -2.4 : 2.4, direct);
            }
            return;
        }
        int step = t / 2;
        int i = step & 15;
        float pBoost = intense ? 1.15f : 1.0f;

        // Heavy 808 kick + chain hats + anvil downbeat
        if (i == 0 || i == 2 || i == 6 || i == 8 || i == 10 || (intense && i == 14)) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.58f, 1.0f * vol * pBoost, direct);
            emitRaw(ps, loc, Sound.BLOCK_HEAVY_CORE_HIT, 0.52f, 0.62f * vol * pBoost, direct);
        }
        if (i == 4 || i == 12) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.25f, 0.78f * vol * pBoost, direct);
        }
        if (i == 0 || i == 8) {
            emitRaw(ps, loc, Sound.BLOCK_ANVIL_LAND, i == 0 ? 0.52f : 0.62f, 0.48f * vol * pBoost, direct);
        }
        emitPan(ps, loc, Sound.BLOCK_CHAIN_HIT, i % 2 == 0 ? 1.55f : 1.9f, 0.38f * vol, i % 2 == 0 ? -2.5 : 2.5, direct);

        // Low distorted fifth power chords
        if (PHONK_GTR[i] >= 0) {
            int root = PHONK_GTR[i];
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_GUITAR, pitch(root), 0.92f * vol, -2.6, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_GUITAR, pitch(root + 7), 0.78f * vol, 2.6, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, root, 0.58f * vol, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, root, 0.92f * vol, direct);
        }
        // Crisp phonk cowbell lead
        if (PHONK_COW[i] >= 0) {
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_COW_BELL, pitch(PHONK_COW[i]), (intense ? 0.85f : 0.72f) * vol,
                    i % 2 == 0 ? 1.8 : -1.8, direct);
        }
        // Industrial grindstone scrape on turnaround
        if (i == 15) {
            emitRaw(ps, loc, Sound.BLOCK_GRINDSTONE_USE, 0.75f, 0.48f * vol, direct);
        }
    }

    private static void playVoidRift(Collection<Player> ps, Location loc, int t, float vol, boolean intense, boolean direct) {
        if (t % 3 != 0) {
            if (intense && t % 3 == 1) {
                emitPan(ps, loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, pitch(VOID_ARP[(t / 3) & 15]),
                        0.32f * vol, (t % 2 == 0) ? -2.8 : 2.8, direct);
            }
            return;
        }
        int step = t / 3;
        int i = step & 15;

        if (i == 0 && step % 32 == 0) {
            emitRaw(ps, loc, Sound.BLOCK_CONDUIT_ACTIVATE, 0.85f, 0.65f * vol, direct);
            emitRaw(ps, loc, Sound.BLOCK_BEACON_AMBIENT, 0.75f, 0.55f * vol, direct);
        }
        // Deep sub pulse
        if (VOID_SUB[i] >= 0) {
            emitRaw(ps, loc, Sound.ENTITY_WARDEN_HEARTBEAT, intense ? 1.1f : 0.75f, 0.9f * vol, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, VOID_SUB[i], 0.88f * vol, direct);
        }
        // Shimmering stereo rift arps + tritone bell
        int note = VOID_ARP[i];
        emitPan(ps, loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, pitch(note), 0.62f * vol, (i % 2 == 0) ? -2.7 : 2.7, direct);
        if (i % 2 == 0) {
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_CHIME, pitch(note), 0.52f * vol, (i % 4 == 0) ? 2.7 : -2.7, direct);
        }
        if (i == 0 || i == 6 || i == 11) {
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BELL, pitch(i == 6 ? 18 : 12), 0.58f * vol, i == 6 ? 2.6 : -2.6, direct);
        }
        // Warped anchor & shulker glitches
        if (i == 4 || i == 12) {
            emitPan(ps, loc, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.85f + (i == 12 ? 0.3f : 0f), 0.38f * vol,
                    i == 4 ? -2.4 : 2.4, direct);
        }
        if (i == 7 || (intense && i == 15)) {
            emitPan(ps, loc, Sound.ENTITY_SHULKER_TELEPORT, 1.3f, 0.48f * vol, i == 7 ? 2.8 : -2.8, direct);
        }
    }

    // ================================================================ risers, impacts & drops

    private static void playRiserTick(Collection<Player> ps, Location loc, int t, double prog, float vol, boolean direct) {
        if (t % 2 == 0) {
            float p = (float) (0.55 + prog * 1.4);
            emitPan(ps, loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, p, (float) ((0.35 + prog * 0.5) * vol),
                    Math.sin(t * 0.4) * 2.8, direct);
            if (prog > 0.35 || t % 4 == 0) {
                emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 0.8f + (float) (prog * 0.9),
                        (float) ((0.3 + prog * 0.55) * vol), direct);
            }
        }
        if (prog < 0.12 && t % 6 == 0) {
            emitRaw(ps, loc, Sound.ENTITY_BREEZE_INHALE, 0.95f, 0.65f * vol, direct);
        }
        if (Math.abs(prog - 0.5) < 0.08 && t % 6 == 0) {
            emitRaw(ps, loc, Sound.ENTITY_WARDEN_SONIC_CHARGE, 1.0f, 0.6f * vol, direct);
        }
    }

    static void playImpact(String kind, Location at, Collection<Player> ps, float vol, boolean direct) {
        if (ps == null || ps.isEmpty() || kind == null) return;
        switch (kind) {
            case "slam" -> {
                emitRaw(ps, at, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 0.85f, 1.0f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_HEAVY_CORE_HIT, 0.6f, 0.95f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_WARDEN_ATTACK_IMPACT, 0.85f, 0.7f * vol, direct);
            }
            case "air_hit" -> {
                emitRaw(ps, at, Sound.ITEM_MACE_SMASH_AIR, 1.05f, 0.95f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_PLAYER_ATTACK_CRIT, 0.9f, 1.0f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_BREEZE_WIND_BURST, 1.15f, 0.8f * vol, direct);
            }
            case "rift" -> {
                emitRaw(ps, at, Sound.BLOCK_PORTAL_TRAVEL, 1.1f, 0.55f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1.25f, 0.75f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_GLASS_BREAK, 1.3f, 0.65f * vol, direct);
            }
            case "slash" -> {
                emitRaw(ps, at, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.15f, 0.95f * vol, direct);
                emitRaw(ps, at, Sound.ITEM_TRIDENT_RIPTIDE_3, 1.3f, 0.65f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_METAL_HIT, 1.6f, 0.75f * vol, direct);
            }
            case "glass" -> {
                emitRaw(ps, at, Sound.BLOCK_GLASS_BREAK, 1.0f, 0.9f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_AMETHYST_BLOCK_BREAK, 0.95f, 0.95f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1.15f, 0.85f * vol, direct);
            }
            case "braaam" -> {
                emitRaw(ps, at, Sound.ITEM_GOAT_HORN_SOUND_2, 0.65f, 0.85f * vol, direct);
                emitPan(ps, at, Sound.BLOCK_NOTE_BLOCK_TRUMPET_OXIDIZED, 0.5f, 0.95f * vol, -2.5, direct);
                emitPan(ps, at, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 0.5f, 0.95f * vol, 2.5, direct);
            }
            case "car" -> {
                emitRaw(ps, at, Sound.ENTITY_RAVAGER_ROAR, 1.4f, 0.65f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_GRINDSTONE_USE, 0.8f, 0.85f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1.0f, 0.9f * vol, direct);
            }
            case "honey" -> {
                emitRaw(ps, at, Sound.BLOCK_HONEY_BLOCK_FALL, 0.75f, 1.0f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_BEEHIVE_DRIP, 1.0f, 0.9f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_BEE_LOOP_AGGRESSIVE, 1.1f, 0.65f * vol, direct);
            }
            default -> emitRaw(ps, at, Sound.ENTITY_GENERIC_EXPLODE, 1.0f, 0.8f * vol, direct);
        }
    }

    private static void playDrop(FriendNPCsPlugin plugin, DropStyle style, Location at, Collection<Player> ps, float vol, boolean direct) {
        switch (style) {
            case HOLLOW_BELL -> {
                emitRaw(ps, at, Sound.BLOCK_BELL_RESONATE, 0.5f, 1.0f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_NOTE_BLOCK_BELL, 0.5f, 1.1f * vol, direct);
            }
            case PIANO_SLAM -> {
                emitPan(ps, at, Sound.BLOCK_NOTE_BLOCK_HARP, 0.5f, 1.1f * vol, -2.5, direct);
                emitPan(ps, at, Sound.BLOCK_NOTE_BLOCK_HARP, 0.53f, 1.1f * vol, 2.5, direct);
                emitRaw(ps, at, Sound.BLOCK_GLASS_BREAK, 0.7f, 0.8f * vol, direct);
                emitRaw(ps, at, Sound.AMBIENT_CAVE, 0.8f, 0.85f * vol, direct);
            }
            case MACE_THUNDER -> {
                emitRaw(ps, at, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 0.85f, 1.0f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.75f, 0.85f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.9f, 0.9f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_NOTE_BLOCK_TRUMPET_OXIDIZED, 0.5f, 1.0f * vol, direct);
            }
            case GLITCH_CRASH -> {
                emitRaw(ps, at, Sound.BLOCK_NOTE_BLOCK_BIT, 1.9f, 1.0f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 0.8f, 0.85f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_GLASS_BREAK, 1.4f, 0.7f * vol, direct);
                if (plugin != null && plugin.isEnabled()) {
                    Bukkit.getScheduler().runTaskLater(plugin, () -> emitRaw(ps, at, Sound.BLOCK_NOTE_BLOCK_BIT, 1.2f, 0.95f * vol, direct), 1L);
                    Bukkit.getScheduler().runTaskLater(plugin, () -> emitRaw(ps, at, Sound.BLOCK_NOTE_BLOCK_BIT, 0.6f, 0.95f * vol, direct), 2L);
                }
            }
            case PORTAL_IMPLOSION -> {
                emitRaw(ps, at, Sound.BLOCK_END_PORTAL_SPAWN, 1.2f, 0.9f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_ENDER_EYE_DEATH, 0.7f, 1.0f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_SHULKER_TELEPORT, 0.6f, 1.0f * vol, direct);
            }
        }
    }

    // ================================================================ legacy Theme engines

    private static void playFinisher(Collection<Player> ps, Location loc, int s, Theme theme, float vol, boolean direct) {
        if (s < INTRO_LEAD.length) {
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, INTRO_LEAD[s], 0.9f * vol, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, INTRO_BASS[s], 0.8f * vol, direct);
            if (s % 2 == 0) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.85f, 0.95f * vol, direct);
            else emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.15f, 0.65f * vol, direct);
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, s % 2 == 0 ? 1.5f : 1.8f, 0.45f * vol, direct);
            return;
        }
        int i = (s - INTRO_LEAD.length) & 15;
        if (i == 0 || i == 3 || i == 6 || i == 10 || i == 14) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.9f, 0.85f * vol, direct);
        }
        if (i == 4 || i == 12 || i == 15) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, i == 15 ? 1.4f : 1.1f, 0.7f * vol, direct);
        }
        emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, i % 2 == 0 ? 1.5f : 1.9f, 0.35f * vol, direct);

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
            case PIG -> {
                int[] pigRiff = {0, 0, 0, 3, 0, 0, 5, 3, 0, 0, 6, 5, 3, 2, 0, -1};
                int[] pigBass = {0, -1, 0, -1, 0, -1, 5, 3, 0, -1, 6, 5, 3, -1, 0, -1};
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_GUITAR, pigRiff[i], 0.95f * vol, direct);
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, pigBass[i], 0.95f * vol, direct);
                if (i == 0 || i == 8) emitRaw(ps, loc, Sound.BLOCK_ANVIL_LAND, 0.55f + (i == 8 ? 0.1f : 0f), 0.45f * vol, direct);
                if (i % 4 == 2) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_COW_BELL, i == 14 ? 1.25f : 0.95f, 0.7f * vol, direct);
            }
            default -> {
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_CHIME, LANDON_BOX[i], 0.7f * vol, direct);
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_HARP, LANDON_BOX[i], 0.6f * vol, direct);
                emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, LANDON_BASS[i], 0.9f * vol, direct);
                if (i == 7 || i == 15) emitRaw(ps, loc, Sound.ENTITY_ALLAY_AMBIENT_WITHOUT_ITEM, 1.6f, 0.35f * vol, direct);
            }
        }
    }

    private static void playHellIntro(Collection<Player> ps, Location loc, int s, float vol, boolean direct) {
        if (s < 12) {
            int[] notes = {12, 12, 15, 19, -1, 18, 15, 12, 19, 22, 24, -1};
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, notes[s], 0.95f * vol, direct);
            if (s % 2 == 0) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.85f, 0.9f * vol, direct);
            if (s == 1 || s == 5 || s == 9) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.2f, 0.75f * vol, direct);
            return;
        }
        int i = (s - 12) & 31;
        int c = i & 15;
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

    // ================================================================ spatial emitters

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

    /** Stereo-pans sound by offsetting playback along each listener's right-hand vector (- = left, + = right). */
    private static void emitPan(Collection<Player> ps, Location loc, Sound sound, float p, float vol, double pan, boolean direct) {
        if (vol <= 0.001f) return;
        float clamped = Math.max(0.5f, Math.min(2.0f, p));
        for (Player pl : ps) {
            if (pl == null || !pl.isOnline()) continue;
            Location base = direct || loc == null || loc.getWorld() != pl.getWorld() ? pl.getLocation() : loc;
            double yawRad = Math.toRadians(pl.getYaw());
            double rightX = -Math.cos(yawRad);
            double rightZ = -Math.sin(yawRad);
            Location panned = base.clone().add(rightX * pan, 0.0, rightZ * pan);
            pl.playSound(panned, sound, SoundCategory.RECORDS, vol, clamped);
        }
    }
}
