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
 * Conducts the music: finisher tracks (intro, verse, chorus on demand, silences, risers, impacts and the final drop), boss
 * fight tracks that change song with the phase, and quiet loops. The songs themselves are in {@link Songs} and {@link Metal}.
 */
final class ExecutionMusic {

    /** One song per finisher. Everyone has a genre to themselves; see {@link Songs}, and {@link Metal} for Landon. */
    enum Style {
        HOUSE_EDGE(Songs.Genre.PSYCHO_POP, 0), HELL_EXPRESS(Songs.Genre.PSYCHO_POP, 1), REPO_MAN(Songs.Genre.PSYCHO_POP, 2),
        PACKET_LOSS(Songs.Genre.BREAKCORE, 0), CRASH_DUMP(Songs.Genre.BREAKCORE, 1), NO_CLIP(Songs.Genre.BREAKCORE, 2),
        GROUP_CHAT(Songs.Genre.PHONK, 0), REDLINE(Songs.Genre.PHONK, 1), LEFT_ON_READ(Songs.Genre.PHONK, 2),
        TWISTER(Songs.Genre.HOEDOWN, 0), TRACTOR_STOMP(Songs.Genre.HOEDOWN, 1), BARN_WALTZ(Songs.Genre.HOEDOWN, 2),
        ROYAL_JELLY(Songs.Genre.REGGAETON, 0), QUEEN_BEE(Songs.Genre.REGGAETON, 1), SLOW_NECTAR(Songs.Genre.REGGAETON, 2),
        ONE_REP_MAX(Songs.Genre.HARDSTYLE, 0), SKY_SUPERSET(Songs.Genre.HARDSTYLE, 1), DROP_SET(Songs.Genre.HARDSTYLE, 2),
        SLUDGE(null, 0), DJENT(null, 1), THRASH(null, 2);

        final Songs.Genre genre;
        final int song;

        Style(Songs.Genre genre, int song) {
            this.genre = genre;
            this.song = song;
        }

        Metal.Song metal() {
            return genre == null ? Metal.Song.values()[song] : null;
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
        private Style style;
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
            loud(gain, () -> {
                if (style != null && style.genre != null) Songs.ending(listeners, at, style.genre, Math.max(0.9f, volume));
                playDrop(plugin, dropStyle, at, listeners, Math.max(0.9f, volume), direct);
            });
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

    private ExecutionMusic() {
    }

    // ================================================================ starters

    /** One song looped quietly for as long as something lasts: no intro, no chorus, no fades (the hell poker table). */
    static Track loop(FriendNPCsPlugin plugin, Supplier<Collection<Player>> listeners, Style style, int energy, float volume) {
        Track track = new Track(plugin, DropStyle.HOLLOW_BELL, volume, true);
        final int[] tick = {0};
        track.attach(Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!track.running() || !plugin.isEnabled()) {
                track.stop();
                return;
            }
            Songs.play(listeners.get(), null, style.genre, style.song, tick[0]++, volume, energy, false);
        }, 0L, 1L));
        return track;
    }

    /** A finisher: two seconds of intro, the verse building up, and the chorus whenever the minigame asks for it. */
    static Track start(FriendNPCsPlugin plugin, Supplier<Location> where, Supplier<Collection<Player>> listeners,
                       Style style, DropStyle dropStyle, float volume) {
        Track track = new Track(plugin, dropStyle, volume, true);
        track.style = style;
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

            if (t < 40 && style.metal() != null) {
                Metal.intro(ps, loc, t, volume, track.direct);
                return;
            }
            if (t < 40) {
                Songs.intro(ps, loc, style.genre, t, volume);
                return;
            }

            if (style.metal() != null) {
                if (track.feverAt >= 0) Metal.chorus(ps, loc, t - track.feverAt, volume, track.direct);
                else Metal.verse(ps, loc, style.metal(), t - 40, volume, track.energy, track.direct);
                return;
            }

            boolean chorus = track.feverAt >= 0;
            Songs.play(ps, loc, style.genre, style.song, chorus ? t - track.feverAt : t - 40, volume, track.energy, chorus);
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
        final int[] sect = {-1, 0, 0, 0}; // which, when it started, how long, which song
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
            // a different song of theirs every phase, and only ever changing over at the end of a section
            if (sect[0] < 0 || t - sect[1] >= sect[2]) {
                sect[0]++;
                sect[1] = t;
                sect[3] = Math.max(0, Math.min(2, ph - 1));
                sect[2] = Songs.section(style.genre, sect[0] % 2 == 1 && sect[3] > 0 ? 0 : sect[3]);
            }
            Songs.play(ps, null, style.genre, sect[3], t - sect[1], volume, ph - 1, sect[0] % 2 == 1);
        }), 0L, 1L));
        return track;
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

    // ================================================================ spatial emitters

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

    /**
     * A sound by name at one ear, optionally pinned to one of its takes: the client picks between a sound's recordings with the
     * seed it's sent, so the same seed always gets the same one. Seed 0 = whichever.
     */
    static void emitKey(Collection<Player> ps, String key, long seed, float p, float vol, double pan) {
        boolean boosted = loudGain > 0;
        float v = boosted ? vol * loudGain : vol;
        if (v <= 0.004f) return;
        float clamped = Math.max(0.5f, Math.min(2.0f, p));
        for (Player pl : ps) {
            if (pl == null || !pl.isOnline()) continue;
            double yawRad = Math.toRadians(pl.getYaw()), side = pan * 0.6;
            Location at = pl.getEyeLocation().add(-Math.cos(yawRad) * side, 0, -Math.sin(yawRad) * side);
            pl.playSound(at, key, boosted ? SoundCategory.MASTER : SoundCategory.RECORDS, reach(v), clamped,
                    seed != 0 ? seed : java.util.concurrent.ThreadLocalRandom.current().nextLong());
        }
    }

    static void stopKey(Collection<Player> ps, String key) {
        for (Player pl : ps) {
            if (pl != null && pl.isOnline()) pl.stopSound(key, loudGain > 0 ? SoundCategory.MASTER : SoundCategory.RECORDS);
        }
    }
}
