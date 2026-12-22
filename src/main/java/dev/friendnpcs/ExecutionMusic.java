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
        VOID_RIFT,
        /** Landon: see {@link Metal}. */
        SLUDGE, DJENT, THRASH;

        Metal.Song metal() {
            return switch (this) {
                case SLUDGE -> Metal.Song.SLUDGE;
                case DJENT -> Metal.Song.DJENT;
                case THRASH -> Metal.Song.THRASH;
                default -> null;
            };
        }
    }

    enum DropStyle {
        HOLLOW_BELL,
        PIANO_SLAM,
        MACE_THUNDER,
        GLITCH_CRASH,
        PORTAL_IMPLOSION,
        BREAKDOWN
    }

    static final class Track {
        private final FriendNPCsPlugin plugin;
        private final DropStyle dropStyle;
        private final float volume;
        private final boolean direct;
        private BukkitTask task;
        private boolean stopped;
        private int energy;
        private int silenceTicks;
        private int riserTicks;
        private int riserTotal;
        /** Above 0 on finisher tracks: how hard they're pushed. */
        private float gain;
        private int feverAt = -1;
        private boolean feverAsked;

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
            this.energy = Math.max(this.energy, 1);
        }

        /** Switches the track into frantic overdrive for the final psycho-pop stretch. */
        void overdrive() {
            this.energy = 2;
        }

        /** Drops the verse and goes into the chorus from its first beat. {@link #feverOver} goes back. */
        void fever() {
            feverAsked = true;
        }

        void feverOver() {
            feverAsked = false;
            feverAt = -1;
        }

        /** Plays an ascending tension riser over {@code ticks} ticks. */
        void riser(int ticks) {
            this.riserTotal = Math.max(1, ticks);
            this.riserTicks = this.riserTotal;
        }

        /** Fires a one-shot cinematic impact/foley layer without interrupting the score. */
        void impact(String kind, Location at, Collection<Player> listeners) {
            loud(gain, () -> playImpact(kind, at, listeners, Math.max(0.85f, volume), direct));
        }

        /** Cuts the music dead with no fade and fires the track's signature ending drop. */
        void drop(Location at, Collection<Player> listeners) {
            stop();
            if (listeners == null || listeners.isEmpty()) return;
            loud(gain, () -> playDrop(plugin, dropStyle, at, listeners, Math.max(0.9f, volume), direct));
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

    private static final int[] PSYCHO_CHORD = {
            0, -1, -1, 3, -1, 6, -1, 7, 0, -1, 5, -1, 6, -1, 3, 2,
            0, -1, 4, -1, 7, -1, 10, -1, 8, -1, 7, 5, 6, -1, 3, 2,
            0, -1, -1, 3, -1, 6, -1, 7, 3, -1, 6, -1, 10, -1, 7, 6,
            5, -1, 8, -1, 7, -1, 10, -1, 11, -1, 10, 7, 6, 5, 3, 2
    };
    private static final int[] PSYCHO_LEAD = {
            12, 15, -1, 19, 18, 19, 22, -1, 24, 22, 19, 15, 18, -1, 15, 12,
            12, 16, 19, 24, 22, 19, 18, 19, 20, -1, 19, 17, 15, 18, 19, 24,
            15, 19, 22, -1, 24, 22, 19, 18, 22, 24, 19, -1, 18, 19, 22, 24,
            24, 22, 20, 19, 18, 19, 22, 24, 24, 23, 22, 19, 18, 15, 12, -1
    };
    private static final int[] PSYCHO_VOX = {
            -1, -1, -1, 22, -1, -1, -1, 24, -1, -1, -1, 19, -1, -1, -1, 24,
            -1, -1, 20, -1, -1, -1, 22, -1, -1, -1, 24, -1, -1, 22, 24, -1,
            -1, -1, -1, 24, -1, -1, -1, 21, -1, -1, -1, 22, -1, -1, -1, 24,
            -1, 24, -1, 22, -1, 24, -1, 22, 24, -1, 24, -1, 24, 22, 24, -1
    };

    // Manic off-kilter Flohwalzer-meets-psycho-pop circus piano
    private static final int[] PIANO_L = {
            18, 16, 12, 12, 16, 18, 12, 12, 16, 18, 12, 18, 16, 15, 12, -1,
            19, 18, 15, 15, 18, 19, 15, 15, 22, 21, 18, 15, 12, 14, 15, 18,
            18, 16, 12, 12, 16, 18, 12, 12, 23, 22, 19, 18, 15, 14, 12, 11,
            24, 23, 22, 21, 19, 18, 16, 15, 18, 12, 18, 12, 19, 18, 15, 12
    };
    private static final int[] PIANO_R = {
            24, -1, 24, 22, 21, -1, 22, -1, 24, -1, 18, -1, 23, 22, 19, -1,
            24, -1, 22, -1, 24, -1, 23, -1, 22, -1, 18, -1, 19, -1, 24, -1,
            24, 22, 21, 18, 24, 22, 19, 18, 24, -1, 24, -1, 23, 22, 21, 18,
            24, -1, 24, 23, 22, 21, 19, 18, 24, 18, 24, 18, 24, -1, 24, -1
    };
    private static final int[] PIANO_B = {
            0, -1, 6, -1, 0, -1, 6, -1, 1, -1, 7, -1, 6, -1, 5, 3,
            0, -1, 3, -1, 6, -1, 7, -1, 1, -1, 6, -1, 5, -1, 3, 2,
            0, -1, 6, -1, 0, -1, 7, -1, 3, -1, 9, -1, 6, -1, 5, 2,
            0, 0, 6, 6, 1, 1, 7, 7, 6, -1, 6, -1, 5, 3, 2, 0
    };

    private static final int[] HYPER_ARP = {
            12, 24, 19, 15, 22, 17, 24, 20, 12, 19, 24, 22, 15, 24, 19, 14,
            15, 24, 22, 19, 24, 20, 17, 24, 12, 22, 24, 19, 18, 24, 15, 19,
            12, 24, 18, 22, 24, 19, 15, 24, 17, 24, 22, 19, 20, 24, 19, 15,
            24, 19, 24, 22, 24, 18, 24, 19, 22, 24, 20, 24, 19, 18, 15, 24
    };
    private static final int[] HYPER_BASS = {
            0, 0, -1, 0, 5, -1, 5, 7, 3, 3, -1, 3, 7, 6, 5, 2,
            0, -1, 0, 3, 5, 5, -1, 7, 8, -1, 7, 5, 6, -1, 5, 2,
            0, 0, 3, -1, 5, -1, 7, 10, 3, 3, -1, 6, 7, 7, 5, 3,
            0, 0, 7, 0, 5, 5, 10, 5, 8, 7, 6, 5, 3, 2, 1, 0
    };
    private static final int[] HYPER_VOX = {
            24, -1, 22, -1, -1, 24, -1, 19, 20, -1, 24, -1, 22, -1, 24, -1,
            -1, 24, -1, 22, 24, -1, 19, -1, 22, -1, 24, -1, 24, 22, -1, 24,
            24, -1, 24, 22, -1, 20, -1, 24, 22, -1, 24, -1, 24, -1, 22, -1,
            24, 22, 24, -1, 24, 22, 24, -1, 24, -1, 24, -1, 24, 24, 22, -1
    };

    private static final int[] MARVEL_ROOT = {
            0, -1, 0, -1, 0, -1, 3, -1, 5, -1, 5, -1, 7, -1, 6, -1,
            0, -1, 3, -1, 5, -1, 8, -1, 7, -1, 5, -1, 3, -1, 2, -1,
            0, -1, 0, -1, 4, -1, 7, -1, 5, -1, 8, -1, 10, -1, 7, -1,
            8, -1, 7, -1, 5, -1, 3, -1, 6, -1, 7, -1, 10, -1, 12, -1
    };
    private static final int[] MARVEL_LEAD = {
            12, -1, -1, 19, 19, -1, 22, -1, 24, -1, -1, 22, 19, -1, 17, 15,
            12, -1, 15, 19, 24, -1, 22, 19, 20, -1, 19, 17, 15, -1, 14, 12,
            15, -1, 19, 22, 24, -1, 22, 19, 22, 24, 19, -1, 17, 19, 22, 24,
            24, 22, 19, 24, 22, 19, 17, 19, 24, -1, 22, 19, 18, 19, 22, 24
    };
    private static final int[] MARVEL_HARM = {
            16, -1, -1, 12, 15, -1, 17, -1, 19, -1, -1, 17, 14, -1, 12, 10,
            16, -1, 12, 15, 19, -1, 17, 15, 16, -1, 15, 12, 10, -1, 9, 7,
            12, -1, 15, 17, 19, -1, 17, 15, 17, 19, 15, -1, 12, 15, 17, 19,
            19, 17, 15, 19, 17, 15, 12, 15, 19, -1, 17, 15, 14, 15, 17, 19
    };

    private static final int[] PHONK_COW = {
            15, 15, 18, -1, 15, 12, 15, 19, 18, -1, 15, 12, 14, 15, 12, -1,
            15, 18, 22, -1, 19, 18, 15, 12, 15, 15, 18, 19, 22, 19, 18, 15,
            12, 15, 18, -1, 22, 18, 15, 19, 24, -1, 22, 19, 18, 15, 12, -1,
            15, 15, 18, 18, 19, 19, 22, -1, 24, 22, 19, 18, 15, 14, 12, -1
    };
    private static final int[] PHONK_GTR = {
            0, 0, -1, 0, 3, 0, -1, 0, 6, -1, 5, 3, 0, -1, 2, -1,
            0, 0, 3, 0, 5, 5, -1, 3, 6, 6, 5, 3, 2, -1, 0, -1,
            0, 0, -1, 3, 5, -1, 6, 7, 6, -1, 5, 3, 0, 0, 2, -1,
            0, 0, 6, 0, 5, 0, 3, 0, 7, 6, 5, 3, 2, 1, 0, -1
    };

    private static final int[] VOID_ARP = {
            12, 18, 19, 24, 18, 13, 19, 22, 11, 17, 23, 18, 12, 18, 15, 21,
            13, 19, 24, 18, 15, 21, 22, 17, 12, 18, 23, 19, 11, 17, 18, 24,
            12, 19, 18, 24, 21, 18, 15, 22, 13, 19, 23, 18, 15, 21, 24, 19,
            18, 24, 22, 19, 18, 24, 23, 21, 19, 24, 22, 18, 15, 13, 12, 24
    };
    private static final int[] VOID_SUB = {
            0, -1, -1, 6, -1, -1, 1, -1, 0, -1, -1, 7, -1, -1, 6, -1,
            0, -1, 3, -1, 6, -1, 1, -1, 5, -1, 7, -1, 6, -1, 3, -1,
            0, -1, 6, -1, 1, -1, 7, -1, 0, -1, 6, -1, 8, -1, 7, -1,
            6, -1, 5, -1, 3, -1, 1, -1, 0, -1, 6, -1, 7, -1, 6, -1
    };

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

    /** New 1-tick spatial multi-genre psycho-pop cinematic sound engine for Finishers. */
    static Track start(FriendNPCsPlugin plugin, Supplier<Location> where, Supplier<Collection<Player>> listeners,
                       Style style, DropStyle dropStyle, float volume) {
        Track track = new Track(plugin, dropStyle, volume, true);
        track.gain = (float) Math.max(0.1, Math.min(3.0, plugin.getConfig().getDouble("retaliation.finisher-volume", 1.7)));
        final int[] tick = {0};
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> loud(track.gain, () -> {
            if (!track.running() || !plugin.isEnabled()) {
                track.stop();
                return;
            }
            int t = tick[0]++;
            if (track.feverAsked && track.feverAt < 0) track.feverAt = t;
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

            // Mandatory 40-tick (2.0s) 8-bit GAME OVER psycho-pop arcade intro across every style
            if (t < 40 && style.metal() != null) {
                Metal.intro(ps, loc, t, volume, track.direct);
                return;
            }
            if (t < 40) {
                playArcadeIntro(ps, loc, t, volume, track.direct);
                return;
            }

            if (style.metal() != null) {
                if (track.feverAt >= 0) Metal.chorus(ps, loc, t - track.feverAt, volume, track.direct);
                else Metal.verse(ps, loc, style.metal(), t - 40, volume, track.energy, track.direct);
                return;
            }

            if (track.feverAt >= 0) {
                playFever(ps, loc, t - track.feverAt, style, volume, track.direct);
                return;
            }

            int bt = t - 40;
            int e = track.energy;
            switch (style) {
                case PSYCHO_POP -> playPsychoPop(ps, loc, bt, volume, e, track.direct);
                case SCARY_PIANO -> playScaryPiano(ps, loc, bt, volume, e, track.direct);
                case HYPERPOP -> playHyperpop(ps, loc, bt, volume, e, track.direct);
                case MARVEL_CINEMA -> playMarvelCinema(ps, loc, bt, volume, e, track.direct);
                case PHONK_METAL -> playPhonkMetal(ps, loc, bt, volume, e, track.direct);
                case VOID_RIFT -> playVoidRift(ps, loc, bt, volume, e, track.direct);
                default -> { }
            }
        }), 0L, 1L);
        track.attach(task);
        return track;
    }

    /**
     * Boss fight music: goes round and round for as long as the fight does, eight bars of the boss's own
     * style and then the chorus, and gets busier with every phase.
     */
    static Track fight(FriendNPCsPlugin plugin, Supplier<? extends Collection<Player>> listeners, Style style,
                       java.util.function.IntSupplier phase, float volume) {
        Track track = new Track(plugin, DropStyle.HOLLOW_BELL, volume, true);
        final int[] tick = {0};
        track.attach(Bukkit.getScheduler().runTaskTimer(plugin, () -> loud(1f, () -> {
            if (!track.running() || !plugin.isEnabled()) {
                track.stop();
                return;
            }
            int t = tick[0]++, at = t % 256, ph = phase.getAsInt();
            Collection<Player> ps = listeners.get();
            if (ps == null || ps.isEmpty()) return;
            if (style.metal() != null) { // he works through the whole set list, a heavier song each phase
                if ((t / 256) % 3 == 2) Metal.chorus(ps, null, at, volume, true);
                else Metal.verse(ps, null, Metal.Song.values()[Math.max(0, Math.min(2, ph - 1))], at, volume, (t / 256) % 3 + (ph >= 3 ? 1 : 0), true);
                return;
            }
            if ((t / 256) % 2 == 1 || ph >= 3) {
                playFever(ps, null, at, style, volume, true);
                return;
            }
            int e = ph - 1;
            switch (style) {
                case PSYCHO_POP -> playPsychoPop(ps, null, at, volume, e, true);
                case SCARY_PIANO -> playScaryPiano(ps, null, at, volume, e, true);
                case HYPERPOP -> playHyperpop(ps, null, at, volume, e, true);
                case MARVEL_CINEMA -> playMarvelCinema(ps, null, at, volume, e, true);
                case PHONK_METAL -> playPhonkMetal(ps, null, at, volume, e, true);
                case VOID_RIFT -> playVoidRift(ps, null, at, volume, e, true);
                default -> { }
            }
        }), 0L, 1L));
        return track;
    }

    // ================================================================ 40-tick arcade intro

    private static void playArcadeIntro(Collection<Player> ps, Location loc, int t, float vol, boolean direct) {
        if (t < 20) {
            if (t % 2 != 0) return;
            int s = t / 2;
            double pan = s % 2 == 0 ? -2.4 : 2.4;
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(INTRO_LEAD[s]), 0.92f * vol, pan, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_PLING, pitch(INTRO_LEAD[s]), 0.55f * vol, -pan, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, INTRO_BASS[s], 0.88f * vol, direct);
            if (s % 2 == 0) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.85f, 0.98f * vol, direct);
            else emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.25f, 0.78f * vol, direct);
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, s % 2 == 0 ? 1.6f : 1.95f, 0.45f * vol, direct);
            if (s == 0 || s == 4 || s == 8) {
                emitRaw(ps, loc, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.4f + s * 0.06f, 0.55f * vol, direct);
            }
            return;
        }
        // Climbing chromatic psycho-pop circus turnaround + snare ratchet slam into tick 40
        int sub = t - 20;
        if (sub >= 14) {
            // 1-tick frantic ratchet roll on t = 34..39
            float rPitch = 1.0f + (sub - 14) * 0.16f;
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, rPitch, 0.85f * vol, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(18 + (sub - 14)), 0.75f * vol, sub % 2 == 0 ? -2.6 : 2.6, direct);
            if (sub == 18) emitRaw(ps, loc, Sound.BLOCK_GLASS_BREAK, 1.6f, 0.55f * vol, direct);
            return;
        }
        if (sub % 2 != 0) return;
        int s = sub / 2;
        int note = 12 + s * 2;
        double pan = s % 2 == 0 ? -2.6 : 2.6;
        emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET, pitch(note), 0.7f * vol, pan, direct);
        emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE, pitch(Math.min(24, note + 3)), 0.58f * vol, -pan, direct);
        emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(Math.min(24, note)), 0.75f * vol, -pan, direct);
        emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.78f + s * 0.04f, 0.92f * vol, direct);
        emitPan(ps, loc, Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, Math.min(2.0f, 1.3f + s * 0.1f), 0.35f * vol, pan, direct);
    }

    // ================================================================ 1-tick 3-tier psycho-pop engines

    private static void playPsychoPop(Collection<Player> ps, Location loc, int bt, float vol, int energy, boolean direct) {
        int step = bt / 2;
        int i = step & 63;
        int bar = i & 15;
        boolean half = (bt & 1) == 1;
        if (half) {
            if (energy >= 1 && (bar == 7 || bar == 14 || bar == 15)) {
                emitPan(ps, loc, Sound.BLOCK_CHAIN_HIT, 1.8f, 0.45f * vol, bar == 14 ? -2.5 : 2.5, direct);
                emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(PSYCHO_LEAD[i] >= 0 ? PSYCHO_LEAD[i] : 24),
                        0.48f * vol, 2.3, direct);
            }
            if (energy >= 2) {
                // Overdrive frantic 1-tick bit arpeggio & double-time snare bursts
                int trill = PSYCHO_LEAD[(i + 2) & 63];
                if (trill >= 0) emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(Math.min(24, trill + 5)),
                        0.4f * vol, (bt % 4 == 1) ? -2.8 : 2.8, direct);
                if (bar == 3 || bar == 11 || bar == 13 || bar == 15) {
                    emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.55f, 0.6f * vol, direct);
                }
            }
            return;
        }
        float boost = energy == 2 ? 1.22f : energy == 1 ? 1.12f : 1.0f;
        if (bar == 0 || bar == 3 || bar == 6 || bar == 10 || bar == 14 || (energy >= 2 && bar == 12)) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, energy == 2 ? 0.94f : 0.88f, 0.95f * vol * boost, direct);
            if (energy >= 1 && bar % 8 == 0) emitRaw(ps, loc, Sound.BLOCK_HEAVY_CORE_HIT, 0.62f, 0.55f * vol, direct);
        }
        if (bar == 4 || bar == 12 || bar == 15) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, bar == 15 ? 1.5f : 1.15f, 0.78f * vol * boost, direct);
            emitPan(ps, loc, Sound.BLOCK_CHAIN_HIT, 1.45f, 0.44f * vol, bar == 4 ? -2.6 : 2.6, direct);
        }
        emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, bar % 2 == 0 ? 1.55f : 1.95f, 0.38f * vol, direct);

        if (PSYCHO_CHORD[i] >= 0) {
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET, pitch(PSYCHO_CHORD[i] + 12), 0.62f * vol, -2.5, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE, pitch(PSYCHO_CHORD[i] + 12), 0.54f * vol, 2.5, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, PSYCHO_CHORD[i], 0.92f * vol, direct);
        }
        if (PSYCHO_LEAD[i] >= 0) {
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(PSYCHO_LEAD[i]), 0.72f * vol, i % 2 == 0 ? -2.2 : 2.2, direct);
            if (energy >= 1) {
                emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET, pitch(PSYCHO_LEAD[i]), 0.48f * vol, 2.2, direct);
            }
            if (energy >= 2) {
                emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_PLING, pitch(Math.min(24, PSYCHO_LEAD[i] + 12)), 0.48f * vol, -2.5, direct);
            }
        }
        if (PSYCHO_VOX[i] >= 0) {
            double pan = i % 8 < 4 ? -2.8 : 2.8;
            emitPan(ps, loc, Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, energy >= 2 ? 1.95f : 1.6f, 0.38f * vol, pan, direct);
            emitPan(ps, loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, pitch(PSYCHO_VOX[i]), 0.52f * vol, -pan, direct);
            if (bar == 15 || (energy >= 2 && bar == 7)) {
                emitPan(ps, loc, Sound.ENTITY_VILLAGER_YES, energy >= 2 ? 1.95f : 1.75f, 0.36f * vol, pan, direct);
            }
        }
    }

    private static void playScaryPiano(Collection<Player> ps, Location loc, int bt, float vol, int energy, boolean direct) {
        // Manic Flohwalzer circus bounce: 3-tick base accelerating to 2-tick hammering in energy >= 1
        int pace = energy >= 1 ? 2 : 3;
        if (bt % pace != 0) {
            if (energy >= 2 && bt % 2 == 1) {
                int n = PIANO_R[(bt / pace) & 63];
                if (n >= 0) emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE, pitch(n) * 1.015f, 0.45f * vol, 2.8, direct);
            }
            return;
        }
        int step = bt / pace;
        int i = step & 63;
        int bar = i & 15;
        if (step == 0 || (energy >= 1 && i == 0 && step % 64 == 0)) {
            emitRaw(ps, loc, Sound.AMBIENT_CAVE, 0.65f, 0.55f * vol, direct);
        }
        // Driving psycho-pop breakbeat underneath the haunted grand piano
        if (bar == 0 || bar == 6 || bar == 10 || (energy >= 2 && bar == 14)) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.85f, 0.82f * vol, direct);
        }
        if (bar == 4 || bar == 12 || (energy >= 1 && bar == 15)) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, bar == 15 ? 1.45f : 1.1f, 0.68f * vol, direct);
        }
        emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, bar % 2 == 0 ? 1.55f : 1.9f, 0.34f * vol, direct);

        // Detuned manic stereo piano
        if (PIANO_L[i] >= 0) {
            float p = pitch(PIANO_L[i]);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_HARP, p, 0.88f * vol, -2.6, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_HARP, p * (energy >= 2 ? 0.96f : 0.978f), 0.74f * vol, 2.6, direct);
        }
        if (PIANO_R[i] >= 0) {
            float p = pitch(PIANO_R[i]);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE, p, 0.62f * vol, 2.8, direct);
            if (energy >= 1) emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, p, 0.42f * vol, -2.4, direct);
            if (energy >= 2) emitPan(ps, loc, Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, 1.9f, 0.35f * vol, -2.8, direct);
        }
        if (PIANO_B[i] >= 0) {
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, PIANO_B[i], 0.92f * vol, direct);
            if (bar == 0 || bar == 8) emitRaw(ps, loc, Sound.ENTITY_WARDEN_HEARTBEAT, energy >= 2 ? 1.2f : 0.9f, 0.8f * vol, direct);
        }
        if (bar == 4 || bar == 11) {
            emitPan(ps, loc, Sound.ENTITY_CREAKING_TWITCH, 0.9f, 0.42f * vol, bar == 4 ? -2.8 : 2.8, direct);
        }
        if (bar == 7 || bar == 14) {
            emitPan(ps, loc, Sound.BLOCK_SCULK_SENSOR_CLICKING, 1.35f, 0.42f * vol, bar == 7 ? 2.6 : -2.6, direct);
        }
        if (energy >= 2 && bar == 12) {
            emitRaw(ps, loc, Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, 0.75f, 0.38f * vol, direct);
        }
    }

    private static void playHyperpop(Collection<Player> ps, Location loc, int bt, float vol, int energy, boolean direct) {
        int step = bt / 2;
        int i = step & 63;
        int bar = i & 15;
        boolean odd = (bt & 1) == 1;
        if (odd) {
            if (bar == 7 || bar == 15 || (energy >= 1 && (bar == 3 || bar == 11 || bar == 14)) || energy >= 2) {
                int n = HYPER_ARP[i];
                emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(n) * (energy >= 2 ? 1.02f : 1.01f),
                        (energy >= 2 ? 0.56f : 0.48f) * vol, i % 4 == 3 ? 2.8 : -2.8, direct);
                if (energy >= 1 && (bar == 7 || bar == 15 || energy >= 2 && bar % 4 == 3)) {
                    emitPan(ps, loc, Sound.BLOCK_GLASS_BREAK, 1.95f, 0.18f * vol, -2.6, direct);
                }
            }
            return;
        }
        float boost = energy == 2 ? 1.2f : energy == 1 ? 1.12f : 1.0f;
        if (bar == 0 || bar == 3 || bar == 6 || bar == 9 || bar == 12 || (energy >= 1 && bar == 14)) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.56f, 1.0f * vol * boost, direct);
            emitRaw(ps, loc, Sound.BLOCK_HEAVY_CORE_HIT, 0.56f, 0.68f * vol * boost, direct);
        }
        if (bar == 4 || bar == 12 || (energy >= 1 && bar == 15)) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.5f, 0.78f * vol * boost, direct);
            emitPan(ps, loc, Sound.BLOCK_GLASS_BREAK, 1.88f, 0.28f * vol * boost, -2.6, direct);
            emitPan(ps, loc, Sound.BLOCK_METAL_HIT, 1.8f, 0.4f * vol * boost, 2.6, direct);
        }
        int lead = HYPER_ARP[i];
        if (lead >= 0) {
            float p = pitch(lead);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, p * 0.992f, 0.68f * vol, -2.8, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, p * 1.008f, 0.68f * vol, 2.8, direct);
            if (bar % 2 == 0) emitPan(ps, loc, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, p, 0.45f * vol, (bar % 4 == 0) ? -2.2 : 2.2, direct);
            if (bar % 4 == 2) emitPan(ps, loc, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, Math.min(2.0f, p * 1.1f), 0.3f * vol, 2.5, direct);
        }
        if (HYPER_BASS[i] >= 0) emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, HYPER_BASS[i], 0.96f * vol, direct);
        if (HYPER_VOX[i] >= 0) {
            emitPan(ps, loc, Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, Math.min(2.0f, pitch(HYPER_VOX[i])),
                    (energy >= 2 ? 0.5f : 0.42f) * vol, bar % 4 == 0 ? 2.8 : -2.8, direct);
        }
    }

    private static void playMarvelCinema(Collection<Player> ps, Location loc, int bt, float vol, int energy, boolean direct) {
        int step = bt / 2;
        int i = step & 63;
        int bar = i & 15;
        boolean odd = (bt & 1) == 1;
        if (odd) {
            if (energy >= 2 || (energy >= 1 && bar >= 12)) {
                emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(MARVEL_LEAD[i] >= 0 ? MARVEL_LEAD[i] : 24),
                        0.42f * vol, (bt % 4 == 1) ? -2.6 : 2.6, direct);
                if (bar == 15) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.35f, 0.6f * vol, direct);
            }
            return;
        }
        float boost = energy == 2 ? 1.2f : energy == 1 ? 1.12f : 1.0f;
        if (bar == 0 && (i == 0 || i == 32)) {
            emitRaw(ps, loc, Sound.ITEM_GOAT_HORN_SOUND_2, 0.62f, 0.65f * vol, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 0.5f, 0.8f * vol, -2.5, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET_OXIDIZED, 0.5f, 0.8f * vol, 2.5, direct);
        } else if (bar == 0 && i == 48) {
            emitRaw(ps, loc, Sound.ITEM_GOAT_HORN_SOUND_5, 0.72f, 0.55f * vol, direct);
        }
        if (bar == 0 || bar == 2 || bar == 5 || bar == 8 || bar == 10 || bar == 13 || bar == 14) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, bar % 8 == 0 ? 0.65f : 0.88f, 0.94f * vol * boost, direct);
            emitRaw(ps, loc, Sound.BLOCK_HEAVY_CORE_HIT, 0.72f, 0.56f * vol * boost, direct);
        }
        if (bar == 0 || bar == 8) emitRaw(ps, loc, Sound.BLOCK_ANVIL_LAND, 0.52f, 0.36f * vol * boost, direct);
        if (bar == 4 || bar == 12 || bar == 15) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.0f, 0.7f * vol * boost, direct);
        emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, bar % 2 == 0 ? 1.5f : 1.9f, 0.32f * vol, direct);
        if (bar == 14) emitRaw(ps, loc, Sound.ENTITY_BREEZE_INHALE, 1.15f, 0.48f * vol, direct);

        if (MARVEL_ROOT[i] >= 0) {
            float p = pitch(MARVEL_ROOT[i]);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, MARVEL_ROOT[i], 0.72f * vol, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET_OXIDIZED, p, 0.62f * vol, -2.6, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET_EXPOSED, pitch(Math.min(24, MARVEL_ROOT[i] + 7)), 0.54f * vol, 2.6, direct);
        }
        if (MARVEL_LEAD[i] >= 0) {
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET, pitch(MARVEL_LEAD[i]), 0.82f * vol, -1.8, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(MARVEL_LEAD[i]), 0.44f * vol, 2.2, direct);
            if (energy >= 1) {
                emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET, pitch(Math.min(24, MARVEL_LEAD[i] + 12)), 0.55f * vol, 2.2, direct);
            }
        }
        if (MARVEL_HARM[i] >= 0) {
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_TRUMPET_EXPOSED, pitch(MARVEL_HARM[i]), 0.58f * vol, 1.8, direct);
        }
    }

    private static void playPhonkMetal(Collection<Player> ps, Location loc, int bt, float vol, int energy, boolean direct) {
        int step = bt / 2;
        int i = step & 63;
        int bar = i & 15;
        boolean odd = (bt & 1) == 1;
        if (odd) {
            if (energy >= 1 && (bar >= 12 || energy >= 2 && bar % 2 == 1)) {
                emitPan(ps, loc, Sound.BLOCK_CHAIN_HIT, 1.85f, 0.42f * vol, (bt % 4 == 1) ? -2.4 : 2.4, direct);
                if (energy >= 2) {
                    emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_COW_BELL, pitch(PHONK_COW[i] >= 0 ? PHONK_COW[i] : 18),
                            0.52f * vol, 2.2, direct);
                }
            }
            return;
        }
        float boost = energy == 2 ? 1.22f : energy == 1 ? 1.12f : 1.0f;
        if (bar == 0 || bar == 2 || bar == 6 || bar == 8 || bar == 10 || (energy >= 1 && bar == 14)) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.58f, 1.0f * vol * boost, direct);
            emitRaw(ps, loc, Sound.BLOCK_HEAVY_CORE_HIT, 0.52f, 0.65f * vol * boost, direct);
        }
        if (bar == 4 || bar == 12 || (energy >= 2 && bar == 15)) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, bar == 15 ? 1.45f : 1.25f, 0.8f * vol * boost, direct);
        }
        if (bar == 0 || bar == 8) emitRaw(ps, loc, Sound.BLOCK_ANVIL_LAND, bar == 0 ? 0.52f : 0.62f, 0.5f * vol * boost, direct);
        emitPan(ps, loc, Sound.BLOCK_CHAIN_HIT, bar % 2 == 0 ? 1.55f : 1.9f, 0.4f * vol, bar % 2 == 0 ? -2.5 : 2.5, direct);

        if (PHONK_GTR[i] >= 0) {
            int root = PHONK_GTR[i];
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_GUITAR, pitch(root), 0.94f * vol, -2.6, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_GUITAR, pitch(root + 7), 0.8f * vol, 2.6, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, root, 0.6f * vol, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, root, 0.94f * vol, direct);
        }
        if (PHONK_COW[i] >= 0) {
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_COW_BELL, pitch(PHONK_COW[i]), (energy >= 1 ? 0.88f : 0.74f) * vol,
                    bar % 2 == 0 ? 1.8 : -1.8, direct);
            emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(PHONK_COW[i]), 0.48f * vol, bar % 2 == 0 ? -2.1 : 2.1, direct);
            if (energy >= 1 && (bar == 7 || bar == 15)) {
                emitPan(ps, loc, Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, energy >= 2 ? 1.95f : 1.65f, 0.36f * vol, -2.7, direct);
            }
        }
        if (bar == 15) emitRaw(ps, loc, Sound.BLOCK_GRINDSTONE_USE, 0.75f, 0.5f * vol, direct);
    }

    private static void playVoidRift(Collection<Player> ps, Location loc, int bt, float vol, int energy, boolean direct) {
        int step = bt / 2;
        int i = step & 63;
        int bar = i & 15;
        boolean odd = (bt & 1) == 1;
        if (odd) {
            if (energy >= 1 && (bar % 2 == 1 || energy >= 2)) {
                emitPan(ps, loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, pitch(VOID_ARP[i]),
                        (energy >= 2 ? 0.45f : 0.35f) * vol, (bt % 4 == 1) ? -2.8 : 2.8, direct);
            }
            return;
        }
        if (bar == 0 && (i == 0 || i == 32)) {
            emitRaw(ps, loc, Sound.BLOCK_CONDUIT_ACTIVATE, 0.85f, 0.62f * vol, direct);
            emitRaw(ps, loc, Sound.BLOCK_BEACON_AMBIENT, 0.75f, 0.52f * vol, direct);
        }
        // Driving psycho-pop breakbeat + warped sub
        if (bar == 0 || bar == 3 || bar == 6 || bar == 10 || (energy >= 2 && bar == 14)) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.82f, 0.86f * vol, direct);
        }
        if (bar == 4 || bar == 12 || (energy >= 1 && bar == 15)) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.32f, 0.68f * vol, direct);
        }
        emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, bar % 2 == 0 ? 1.5f : 1.95f, 0.32f * vol, direct);

        if (VOID_SUB[i] >= 0) {
            emitRaw(ps, loc, Sound.ENTITY_WARDEN_HEARTBEAT, energy >= 2 ? 1.15f : 0.8f, 0.85f * vol, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, VOID_SUB[i], 0.9f * vol, direct);
        }
        int note = VOID_ARP[i];
        emitPan(ps, loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, pitch(note), 0.62f * vol, (bar % 2 == 0) ? -2.7 : 2.7, direct);
        emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(note), 0.45f * vol, (bar % 2 == 0) ? 2.5 : -2.5, direct);
        if (bar % 2 == 0) emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_CHIME, pitch(note), 0.52f * vol, (bar % 4 == 0) ? 2.7 : -2.7, direct);
        if (bar == 0 || bar == 6 || bar == 11) emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BELL, pitch(bar == 6 ? 18 : 12), 0.58f * vol, bar == 6 ? 2.6 : -2.6, direct);
        if (bar == 4 || bar == 12) emitPan(ps, loc, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.85f + (bar == 12 ? 0.3f : 0f), 0.4f * vol, bar == 4 ? -2.4 : 2.4, direct);
        if (bar == 7 || (energy >= 1 && bar == 15)) {
            emitPan(ps, loc, Sound.ENTITY_SHULKER_TELEPORT, 1.35f, 0.5f * vol, bar == 7 ? 2.8 : -2.8, direct);
            emitPan(ps, loc, Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, 1.85f, 0.32f * vol, bar == 7 ? -2.6 : 2.6, direct);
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
            case "button" -> {
                emitRaw(ps, at, Sound.BLOCK_STONE_BUTTON_CLICK_ON, 0.75f, 1.0f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_ANVIL_LAND, 0.55f, 0.75f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.85f, 0.75f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_NOTE_BLOCK_BIT, 2.0f, 0.85f * vol, direct);
                emitRaw(ps, at, Sound.BLOCK_BELL_RESONATE, 1.6f, 0.65f * vol, direct);
            }
            case "confetti" -> {
                emitRaw(ps, at, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.35f, 0.9f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.9f, 0.7f * vol, direct);
                emitPan(ps, at, Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, 1.85f, 0.55f * vol, -2.5, direct);
                emitPan(ps, at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.75f, 0.75f * vol, 2.5, direct);
            }
            case "buzzer" -> {
                emitPan(ps, at, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 0.55f, 1.0f * vol, -2.4, direct);
                emitPan(ps, at, Sound.BLOCK_NOTE_BLOCK_BIT, 0.55f, 0.95f * vol, 2.4, direct);
                emitRaw(ps, at, Sound.BLOCK_NOTE_BLOCK_TRUMPET_OXIDIZED, 0.52f, 0.9f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_VILLAGER_YES, 0.6f, 0.85f * vol, direct);
            }
            case "cheer" -> {
                emitRaw(ps, at, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.55f, 0.8f * vol, direct);
                emitPan(ps, at, Sound.BLOCK_NOTE_BLOCK_BELL, 1.8f, 0.75f * vol, -2.4, direct);
                emitPan(ps, at, Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, 1.95f, 0.55f * vol, 2.4, direct);
            }
            case "rankup" -> {
                emitRaw(ps, at, Sound.ENTITY_PLAYER_LEVELUP, 1.5f, 1.0f * vol, direct);
                emitRaw(ps, at, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.7f, 0.9f * vol, direct);
                emitRaw(ps, at, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1.3f, 0.9f * vol, direct);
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
            case BREAKDOWN -> {
                float g = loudGain;
                Metal.drop(plugin, at, ps, vol, direct, (ticks, r) -> Bukkit.getScheduler().runTaskLater(plugin, () -> loud(g, r), ticks));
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
                    float g = loudGain;
                    Bukkit.getScheduler().runTaskLater(plugin, () -> loud(g, () -> emitRaw(ps, at, Sound.BLOCK_NOTE_BLOCK_BIT, 1.2f, 0.95f * vol, direct)), 1L);
                    Bukkit.getScheduler().runTaskLater(plugin, () -> loud(g, () -> emitRaw(ps, at, Sound.BLOCK_NOTE_BLOCK_BIT, 0.6f, 0.95f * vol, direct)), 2L);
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

    // ---- loudness. A client never plays a sound above full gain: volume past 1 only carries further. So
    // "louder" means quiet layers brought up to full, no fall-off with distance, the big hits doubled,
    // and the master slider instead of the (often turned down) jukebox one.

    /** 0 = normal playback; above that we're inside a finisher track and this is its gain. */
    private static float loudGain;

    private static void loud(float gain, Runnable r) {
        float before = loudGain;
        loudGain = gain;
        try {
            r.run();
        } finally {
            loudGain = before;
        }
    }

    static void emitRaw(Collection<Player> ps, Location loc, Sound sound, float p, float vol, boolean direct) {
        if (vol <= 0.001f) return;
        float clamped = Math.max(0.5f, Math.min(2.0f, p));
        for (Player pl : ps) {
            if (pl == null || !pl.isOnline()) continue;
            if (loudGain > 0 && direct) {
                float v = vol * loudGain;
                // tied to the player, so it stays loud while they're being launched around
                pl.playSound(pl, sound, SoundCategory.MASTER, reach(v), clamped);
                if (v >= 1.45f) pl.playSound(pl, sound, SoundCategory.MASTER, Math.min(1f, v - 0.7f), clamped);
                continue;
            }
            Location target = direct || loc == null || loc.getWorld() != pl.getWorld() ? pl.getLocation() : loc;
            pl.playSound(target, sound, SoundCategory.RECORDS, vol, clamped);
        }
    }

    /** At full gain, extra volume only widens the range: enough that a few blocks cost nothing. */
    private static float reach(float v) {
        return v >= 1f ? 5f : v;
    }

    /** Stereo-pans sound by offsetting playback along each listener's right-hand vector (- = left, + = right). */
    static void emitPan(Collection<Player> ps, Location loc, Sound sound, float p, float vol, double pan, boolean direct) {
        if (vol <= 0.001f) return;
        float clamped = Math.max(0.5f, Math.min(2.0f, p));
        for (Player pl : ps) {
            if (pl == null || !pl.isOnline()) continue;
            boolean boosted = loudGain > 0 && direct;
            Location base = boosted ? pl.getEyeLocation()
                    : direct || loc == null || loc.getWorld() != pl.getWorld() ? pl.getLocation() : loc;
            double yawRad = Math.toRadians(pl.getYaw());
            double side = boosted ? pan * 0.6 : pan;
            Location panned = base.clone().add(-Math.cos(yawRad) * side, 0.0, -Math.sin(yawRad) * side);
            pl.playSound(panned, sound, boosted ? SoundCategory.MASTER : SoundCategory.RECORDS,
                    boosted ? reach(vol * loudGain) : vol, clamped);
        }
    }

    // ================================================================ fever: the chorus every finisher blows up into

    private static final int[] FEVER_LEAD = {
            19, -1, 19, 22, -1, 24, -1, 22, 19, -1, 17, 15, -1, 17, 19, -1,
            20, -1, 20, 22, -1, 24, -1, 20, 19, -1, 15, 12, -1, 15, 17, -1,
            22, -1, 22, 19, -1, 22, -1, 24, 22, -1, 19, 15, -1, 19, 22, -1,
            17, -1, 22, 17, -1, 14, -1, 17, 22, -1, 24, 22, 24, 22, 24, 24
    };
    private static final int[] FEVER_ROOT = {0, 8, 3, 10};
    private static final int[][] FEVER_CHORD = {{12, 15, 19, 24}, {12, 15, 20, 24}, {15, 19, 22, 19}, {14, 17, 22, 17}};

    /** Two bright instruments per style, so the chorus still sounds like the finisher it's in. */
    private static Sound[] feverVoices(Style style) {
        return switch (style) {
            case PSYCHO_POP -> new Sound[]{Sound.BLOCK_NOTE_BLOCK_BIT, Sound.BLOCK_NOTE_BLOCK_TRUMPET};
            case SCARY_PIANO -> new Sound[]{Sound.BLOCK_NOTE_BLOCK_HARP, Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE};
            case HYPERPOP -> new Sound[]{Sound.BLOCK_NOTE_BLOCK_BIT, Sound.BLOCK_NOTE_BLOCK_PLING};
            case MARVEL_CINEMA -> new Sound[]{Sound.BLOCK_NOTE_BLOCK_TRUMPET, Sound.BLOCK_NOTE_BLOCK_TRUMPET_EXPOSED};
            case PHONK_METAL -> new Sound[]{Sound.BLOCK_NOTE_BLOCK_COW_BELL, Sound.BLOCK_NOTE_BLOCK_GUITAR};
            default -> new Sound[]{Sound.BLOCK_NOTE_BLOCK_TRUMPET_OXIDIZED, Sound.BLOCK_NOTE_BLOCK_GUITAR};
            case VOID_RIFT -> new Sound[]{Sound.BLOCK_NOTE_BLOCK_BELL, Sound.BLOCK_AMETHYST_BLOCK_CHIME};
        };
    }

    /** 150 bpm, four on the floor, 32 ticks a bar. From bar 5 the arpeggio doubles and the lead gets a harmony. */
    private static void playFever(Collection<Player> ps, Location loc, int f, Style style, float vol, boolean direct) {
        int bar = f / 32, chord = bar & 3;
        boolean bonus = bar >= 4;
        Sound[] voice = feverVoices(style);
        int[] tones = FEVER_CHORD[chord];
        if ((f & 1) == 1) {
            if (bonus) emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BIT, pitch(tones[(f / 2 + 1) & 3]), 0.5f * vol, f % 4 == 1 ? -2.6 : 2.6, direct);
            if (f % 32 >= 24) emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.0f + (f % 32 - 24) * 0.1f, 0.6f * vol, direct);
            return;
        }
        int step = f / 2, s = step & 15;
        if (s == 0) {
            emitRaw(ps, loc, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1.1f, 1.0f * vol, direct);
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, 0.5f, 1.0f * vol, direct);
        }
        if (s % 4 == 0) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.8f, 1.25f * vol, direct);
            emitRaw(ps, loc, Sound.BLOCK_HEAVY_CORE_HIT, 0.6f, 0.8f * vol, direct);
        } else if (s % 4 == 2) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_HAT, 1.2f, 0.85f * vol, direct);
            emit(ps, loc, Sound.BLOCK_NOTE_BLOCK_BASS, FEVER_ROOT[chord], 1.0f * vol, direct);
        }
        if (s == 4 || s == 12) {
            emitRaw(ps, loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.2f, 1.1f * vol, direct);
            emitRaw(ps, loc, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.6f, 0.5f * vol, direct);
        }
        if (s == 0 || s == 6 || s == 12) { // chord stabs
            for (int k = 0; k < 3; k++) emitPan(ps, loc, voice[1], pitch(tones[k]), 0.65f * vol, (k - 1) * 2.4, direct);
        }
        emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_PLING, pitch(tones[step & 3]), 0.45f * vol, s % 2 == 0 ? 2.6 : -2.6, direct);
        int lead = FEVER_LEAD[step & 63];
        if (lead >= 0) {
            emitRaw(ps, loc, voice[0], pitch(lead), 1.1f * vol, direct);
            if (bonus) emitPan(ps, loc, voice[0], pitch(lead - 12), 0.8f * vol, -1.5, direct);
            if (bonus) emitPan(ps, loc, Sound.BLOCK_NOTE_BLOCK_BELL, pitch(lead), 0.7f * vol, 1.5, direct);
        }
    }
}
