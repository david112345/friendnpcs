package dev.friendnpcs;

import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Landon's band. Heavy metal played on the whole game instead of a row of note blocks: ravagers and dragons on vocals,
 * anvils and iron doors for cymbals and snare, a grindstone for the pick scrape, and his phone going off all the way through.
 *
 * <p>The guitar is a few raspy sounds stacked in fifths and detuned, then cut dead with a stop-sound the moment a palm mute
 * should end. That hard cut is most of what makes it sound like metal and not like a tune.
 */
final class Metal {

    /** Three songs, one per script. The boss fight goes through all three as he gets angrier. */
    enum Song { SLUDGE, DJENT, THRASH }

    /** Rest, and let the last note ring. Notes are semitones above low F#; an open (ringing) chord has 100 added. */
    private static final int REST = -1, HOLD = -2, OPEN = 100;

    private static int[] riff(String s) {
        String[] t = s.trim().split("\\s+");
        int[] out = new int[t.length];
        for (int i = 0; i < t.length; i++) {
            out[i] = t[i].equals(".") ? REST : t[i].equals("-") ? HOLD
                    : t[i].endsWith("!") ? OPEN + Integer.parseInt(t[i].substring(0, t[i].length() - 1)) : Integer.parseInt(t[i]);
        }
        return out;
    }

    // slow and huge: the flat second and the tritone, left to ring
    private static final int[] SLUDGE = riff("""
            0! - - - - - 1! - 0! - - - 6! - 5! -
            0! - - - - - 3! - 1! - - - . 0 0 .
            0! - - - - - 1! - 0! - - - 8! - 7! -
            6! - - - 5! - - - 1! - 1! - 0 0 0 .""");
    // eleven eighths long against a drummer who's counting four, so it never lands in the same place twice
    private static final int[] DJENT = riff("0 0 . 0 . . 0 0 . 1! - 0 . 0 0 . 0 . 6! - 5! -");
    private static final int[] DJENT_B = riff("0! - . 0 0 . 3! - 0 . 0 0 0 . 1! - . 0 0 . 10! -");
    private static final int[] THRASH = riff("""
            0 0 0 0 3! - 0 0 0 5! - 0 6! - 5! 3!
            0 0 0 0 3! - 0 0 1! - 0 0 8! - 7! 6!
            0 0 0 0 3! - 0 0 0 5! - 0 6! - 5! 3!
            1! - 1 1 3! - 3 3 6! - 5! - 3! 1! 0! -""");
    private static final int[] CHORUS_ROOT = {0, 8, 5, 7}; // the last one is major, which is where the drama is
    private static final int[] CHORUS_THIRD = {3, 12, 8, 11};
    private static final int[] SOLO = {
            12, 12, 15, 15, 19, 19, 18, 19, 20, 20, 19, 19, 15, 15, 18, 19,
            20, 20, 24, 24, 20, 20, 19, 20, 22, 22, 20, 20, 19, 18, 15, 15,
            17, 17, 20, 20, 24, 24, 23, 24, 20, 20, 17, 17, 15, 17, 18, 17,
            19, 19, 23, 23, 24, 23, 19, 18, 19, 23, 19, 18, 23, 24, 23, 24
    };
    /** A sweep, one note a tick. */
    private static final int[] SWEEP = {12, 15, 19, 24, 19, 15, 13, 16, 19, 22, 19, 16, 11, 14, 17, 23, 17, 14, 12, 18};

    private final Collection<Player> ps;
    private final Location loc;
    private final float vol;
    private final boolean direct;

    private Metal(Collection<Player> ps, Location loc, float vol, boolean direct) {
        this.ps = ps;
        this.loc = loc;
        // finishers push everything up until it all hits the ceiling, which would flatten the mix; the boss fight (no place) doesn't
        this.vol = loc == null ? vol : vol * 0.62f;
        this.direct = direct;
    }

    static void verse(Collection<Player> ps, Location loc, Song song, int t, float vol, int energy, boolean direct) {
        Metal m = new Metal(ps, loc, vol, direct);
        switch (song) {
            case SLUDGE -> m.sludge(t, energy);
            case DJENT -> m.djent(t, energy);
            case THRASH -> m.thrash(t, energy);
        }
    }

    // ================================================================ the songs

    private void sludge(int t, int energy) {
        int pace = energy >= 2 ? 2 : 3; // it picks itself up off the floor for the last act
        if (t % pace != 0) {
            if (energy >= 1 && t % pace == 1 && t / pace % 16 >= 12) kick(0.6f);
            return;
        }
        int step = t / pace, i = step % 64, bar = i % 16;
        guitar(SLUDGE[i], 1.0f);
        if (i == 0) say(Sound.ENTITY_WARDEN_ROAR, 0.75f, 0.8f);
        if (bar == 0) crash();
        if (bar == 0 || bar == 6 || bar == 7 || bar == 12 && energy >= 1) kick(1f);
        if (bar == 8) snare(1.1f);
        if (bar % 4 == 0) china(0.45f);
        if (energy >= 1 && bar % 2 == 0) hat(0.6f, false);
        if (i % 32 == 28) fill(bar - 12);
        // something small and wrong, high up on its own
        int[] box = {12, 15, 18, -1, 12, 15, 19, -1, 11, 14, 18, -1, 13, 12, 6, -1};
        if (box[bar] >= 0 && energy < 2) {
            pan(Sound.BLOCK_NOTE_BLOCK_BELL, ExecutionMusic.pitch(box[bar] - 6), 0.7f, step % 2 == 0 ? -2.6 : 2.6);
            pan(Sound.BLOCK_NOTE_BLOCK_CHIME, ExecutionMusic.pitch(box[bar] - 6) * 1.012f, 0.35f, step % 2 == 0 ? 2.6 : -2.6);
        }
        if (energy >= 1 && i % 32 == 16) say(Sound.ENTITY_RAVAGER_ROAR, 0.6f, 0.9f);
        if (energy >= 2) {
            if (bar == 4) say(Sound.ENTITY_ENDER_DRAGON_GROWL, 1.3f, 0.7f);
            choir(new int[]{0, 1, 6, 5}[i / 16], bar);
        }
        phone(step, 24);
    }

    private void djent(int t, int energy) {
        if (t % 2 != 0) {
            choke(t / 2 % 64, DJENT);
            if (energy >= 2 && t / 2 % 16 >= 12) kick(0.7f);
            return;
        }
        int step = t / 2, i = step % 64, bar = i % 16;
        int[] r = energy >= 1 && i >= 32 ? DJENT_B : DJENT;
        int n = r[i % r.length];
        guitar(n, 1.05f);
        if (n >= 0) kick(n >= OPEN ? 1f : 0.85f); // locked to the guitar, every single note
        if (bar == 8) snare(1.15f);
        if (bar == 0) crash();
        if (bar % 4 == 0) china(0.6f);
        if (energy >= 1 && bar % 2 == 0) hat(0.55f, bar == 14);
        // ambient lead miles above it
        int[] far = {24, -1, -1, -1, -1, -1, 19, -1, -1, -1, 20, -1, -1, -1, -1, -1};
        if (far[bar] >= 0) {
            int up = far[bar] - (i / 16 % 2 == 1 ? 1 : 0);
            pan(Sound.BLOCK_NOTE_BLOCK_CHIME, ExecutionMusic.pitch(up), 0.6f, -2.4);
            pan(Sound.BLOCK_NOTE_BLOCK_TRUMPET_EXPOSED, ExecutionMusic.pitch(up), 0.6f, 2.4);
        }
        // the clip keeps buffering
        if (i % 32 >= 28) pan(Sound.UI_BUTTON_CLICK, 1f + (i % 4) * 0.3f, 0.7f, i % 2 == 0 ? -2.8 : 2.8);
        if (i == 24 || energy >= 1 && i == 56) say(Sound.ENTITY_ZOGLIN_ANGRY, 0.55f, 1f);
        if (i == 0) say(Sound.ENTITY_RAVAGER_ROAR, 0.8f, 0.8f);
        if (energy >= 2) {
            if (bar == 14) say(Sound.ENTITY_GHAST_SCREAM, 0.6f, 0.5f);
            choir(new int[]{0, 1, 3, 1}[i / 16], bar);
        }
        phone(step, 22);
    }

    private void thrash(int t, int energy) {
        int step = t / 2, i = step % 64, bar = i % 16;
        boolean blast = energy >= 2 || energy == 1 && i >= 48;
        if (t % 2 != 0) {
            choke(i, THRASH);
            if (blast) kick(0.75f);
            else if (bar % 4 == 2) kick(0.6f); // gallop
            return;
        }
        guitar(THRASH[i], 1f);
        if (blast) {
            if (step % 2 == 0) snare(0.8f);
            kick(0.8f);
            if (step % 2 == 0) hat(0.8f, false);
        } else {
            if (bar % 4 != 0 || bar == 0) {
                if (bar % 2 == 0) kick(0.95f);
            }
            if (bar % 8 == 4) snare(1f);
            hat(bar % 4 == 0 ? 0.75f : 0.45f, bar == 14);
        }
        if (i % 32 == 0) crash();
        if (i >= 60) fill(i - 60);
        if (i == 0) say(Sound.ENTITY_GOAT_SCREAMING_PREPARE_RAM, 0.7f, 1f);
        if (i == 32) say(Sound.ENTITY_ENDER_DRAGON_GROWL, 1.4f, 0.8f);
        if (energy >= 1 && (i == 16 || i == 52)) say(Sound.ENTITY_GOAT_SCREAMING_HURT, 0.6f, 0.9f);
        if (energy >= 2) {
            lead(SOLO[i], step);
            if (i == 40) say(Sound.ENTITY_GHAST_SCREAM, 0.75f, 0.6f);
        }
        phone(step, 28);
    }

    /** The chorus: blast beat, tremolo lead in thirds, a choir behind it, and a breakdown every fourth time round. */
    static void chorus(Collection<Player> ps, Location loc, int t, float vol, boolean direct) {
        Metal m = new Metal(ps, loc, vol, direct);
        int step = t / 2, i = step % 64, bar = i % 16;
        if (step / 64 % 2 == 1 && i >= 32) {
            m.breakdown(t, i - 32);
            return;
        }
        int root = CHORUS_ROOT[i / 16];
        if (t % 2 != 0) {
            m.kick(0.8f);
            m.lead(SOLO[i], t); // picked twice as fast as it's played
            return;
        }
        m.kick(0.85f);
        if (step % 2 == 1) m.snare(0.85f);
        if (step % 2 == 0) m.hat(0.8f, false);
        if (bar == 0) {
            m.crash();
            m.guitar(OPEN + root, 1.15f);
        } else if (bar == 6 || bar == 8 || bar == 14) m.guitar(OPEN + root, 0.9f);
        else if (bar % 2 == 0) m.guitar(root, 0.7f);
        m.lead(SOLO[i], t);
        m.choir(root, bar);
        if (bar == 4) m.pan(Sound.BLOCK_NOTE_BLOCK_TRUMPET, ExecutionMusic.pitch(CHORUS_THIRD[i / 16] + 12), 0.7f, 2);
        if (i == 0) m.say(Sound.ENTITY_GHAST_SCREAM, 0.7f, 0.8f);
        if (i == 32) m.say(Sound.ENTITY_RAVAGER_ROAR, 0.75f, 1f);
        if (i >= 60) m.fill(i - 60);
    }

    /** Half the speed, twice the size. */
    private void breakdown(int t, int i) {
        int[] hits = riff("0! - . 0 0 . . . 0! - . . 1! - 0 0 0! - . 0 0 . . . 6! - 5! - 1! - 0! -");
        if (t % 2 != 0) {
            if (i >= 28) kick(0.8f);
            return;
        }
        guitar(hits[i], 1.25f);
        if (hits[i] >= 0) kick(1.1f);
        if (i % 16 == 8) snare(1.3f);
        if (i % 4 == 0) china(0.8f);
        if (i == 0) {
            say(Sound.ENTITY_WARDEN_ROAR, 1.2f, 1f);
            raw(Sound.ENTITY_GENERIC_EXPLODE, 0.5f, 0.8f);
        }
        if (i == 16) say(Sound.ENTITY_ENDER_DRAGON_GROWL, 0.7f, 1f);
        if (i >= 28) snare(0.6f + (i - 28) * 0.12f);
    }

    /** Two seconds of feedback, a pick scrape and four stick clicks. He doesn't get the arcade jingle. */
    static void intro(Collection<Player> ps, Location loc, int t, float vol, boolean direct) {
        Metal m = new Metal(ps, loc, vol, direct);
        if (t == 0) {
            m.raw(Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.5f, 0.8f);
            m.guitar(OPEN, 1.2f);
            m.pan(Sound.BLOCK_BEACON_DEACTIVATE, 2f, 0.7f, -2.5);
            m.pan(Sound.ENTITY_ELDER_GUARDIAN_CURSE, 1.9f, 0.35f, 2.5); // amp feedback
        }
        if (t == 6) m.pan(Sound.BLOCK_GRINDSTONE_USE, 0.5f, 1f, 2);
        if (t == 12) m.pan(Sound.BLOCK_GRINDSTONE_USE, 0.8f, 1f, -2);
        if (t >= 16 && t % 4 == 0 && t < 32) {
            m.raw(Sound.BLOCK_NOTE_BLOCK_HAT, 0.7f, 1f);
            m.raw(Sound.BLOCK_WOOD_HIT, 1.7f, 1f);
        }
        if (t == 24) m.say(Sound.ENTITY_GOAT_SCREAMING_DEATH, 0.6f, 1f);
        if (t >= 32) {
            m.snare(0.6f + (t - 32) * 0.07f);
            if (t % 2 == 0) m.tom(1.2f - (t - 32) * 0.08f);
        }
        if (t == 39) m.gate();
    }

    /** The last thing you hear: everything stops, and then it's three hits and a scream. */
    static void drop(FriendNPCsPlugin plugin, Location at, Collection<Player> ps, float vol, boolean direct,
                     java.util.function.BiConsumer<Long, Runnable> later) {
        Metal m = new Metal(ps, at, vol, direct);
        m.gate();
        m.smash(1.1f);
        m.say(Sound.ENTITY_GHAST_SCREAM, 0.5f, 1f);
        m.say(Sound.ENTITY_WARDEN_ROAR, 1f, 1f);
        if (plugin == null || !plugin.isEnabled()) return;
        later.accept(7L, m::gate);
        later.accept(8L, () -> m.smash(1f));
        later.accept(15L, m::gate);
        later.accept(16L, () -> {
            m.smash(1.3f);
            m.raw(Sound.ENTITY_WITHER_DEATH, 0.6f, 0.6f);
            m.pan(Sound.BLOCK_BEACON_DEACTIVATE, 1.8f, 0.7f, 2.5);
        });
        later.accept(44L, () -> m.pan(Sound.UI_BUTTON_CLICK, 1.6f, 1f, 0)); // and he stops recording
    }

    private void smash(float v) {
        guitar(OPEN, v);
        kick(1.2f);
        crash();
        raw(Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 0.8f * v);
        raw(Sound.BLOCK_ANVIL_LAND, 0.5f, 0.7f * v);
    }

    // ================================================================ the band

    private void guitar(int n, float v) {
        if (n == REST) gate();
        if (n < 0) return;
        gate();
        boolean open = n >= OPEN;
        if (open) n -= OPEN;
        float low = ExecutionMusic.pitch(n), fifth = ExecutionMusic.pitch(n + 7), up = ExecutionMusic.pitch(n + 12);
        // Left and right are two takes, slightly out with each other. The square waves are the distortion, so they're on the
        // mutes too, an octave over the bass, where a guitar actually growls. The bass only thickens it.
        pan(Sound.BLOCK_NOTE_BLOCK_BIT, low, 0.8f * v, -2.2);
        pan(Sound.BLOCK_NOTE_BLOCK_BIT, Math.min(2, low * 1.018f), 0.8f * v, 2.2);
        pan(Sound.BLOCK_NOTE_BLOCK_BIT, fifth * 1.008f, 0.55f * v, open ? 1 : -1);
        pan(Sound.BLOCK_NOTE_BLOCK_GUITAR, low, 1f * v, -1.4);
        pan(Sound.BLOCK_NOTE_BLOCK_GUITAR, fifth, 0.9f * v, 1.4);
        raw(Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, up, 1f * v);
        raw(Sound.BLOCK_NOTE_BLOCK_BASS, up, 0.45f * v);
        raw(Sound.BLOCK_NOTE_BLOCK_BASS, low, 0.3f * v);
        raw(Sound.ITEM_ARMOR_EQUIP_NETHERITE, 0.8f + n * 0.03f, 0.35f * v); // the pick
        if (!open) return;
        pan(Sound.BLOCK_NOTE_BLOCK_TRUMPET_OXIDIZED, low, 1f * v, -1.6);
        pan(Sound.BLOCK_NOTE_BLOCK_TRUMPET_WEATHERED, low * 1.01f, 0.8f * v, 1.6);
        pan(Sound.BLOCK_NOTE_BLOCK_TRUMPET_OXIDIZED, fifth, 0.8f * v, 1);
        raw(Sound.ENTITY_HOGLIN_ANGRY, 0.6f + n * 0.02f, 0.4f * v); // the dirt
    }

    /** A hand on the strings. */
    private void gate() {
        for (Player p : ps) {
            if (p == null || !p.isOnline()) continue;
            for (Sound s : new Sound[]{Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, Sound.BLOCK_NOTE_BLOCK_GUITAR, Sound.BLOCK_NOTE_BLOCK_TRUMPET_OXIDIZED,
                    Sound.BLOCK_NOTE_BLOCK_BASS, Sound.BLOCK_NOTE_BLOCK_BIT, Sound.BLOCK_NOTE_BLOCK_TRUMPET_WEATHERED, Sound.ENTITY_HOGLIN_ANGRY}) {
                p.stopSound(s, SoundCategory.MASTER);
            }
        }
    }

    /** Half a step after a muted note, unless it's one that rings. */
    private void choke(int i, int[] r) {
        int n = r[i % r.length];
        if (n >= 0 && n < OPEN) gate();
    }

    private void lead(int n, int beat) {
        double side = beat % 2 == 0 ? -1.8 : 1.8;
        pan(Sound.BLOCK_NOTE_BLOCK_TRUMPET_EXPOSED, ExecutionMusic.pitch(n), 0.9f, side);
        pan(Sound.BLOCK_NOTE_BLOCK_PLING, ExecutionMusic.pitch(n) * 1.012f, 0.8f, -side);
        if (beat % 2 == 0) pan(Sound.BLOCK_NOTE_BLOCK_BANJO, ExecutionMusic.pitch(n), 0.6f, side); // pick noise
        if (beat % 128 >= 108) pan(Sound.BLOCK_NOTE_BLOCK_PLING, ExecutionMusic.pitch(SWEEP[beat % 128 - 108]), 0.8f, -side);
        if (beat % 128 == 60) pan(Sound.ITEM_TRIDENT_RIPTIDE_3, 0.6f, 0.7f, side); // dive bomb
    }

    private void choir(int root, int bar) {
        if (bar % 8 != 0) return;
        pan(Sound.BLOCK_NOTE_BLOCK_FLUTE, ExecutionMusic.pitch(root + 12), 0.8f, -2.6);
        pan(Sound.BLOCK_NOTE_BLOCK_FLUTE, ExecutionMusic.pitch(root + 15), 0.7f, 2.6);
        raw(Sound.ENTITY_ALLAY_AMBIENT_WITHOUT_ITEM, 0.5f, 0.5f);
        pan(Sound.BLOCK_BEACON_AMBIENT, 0.5f, 0.6f, 0);
    }

    private void kick(float v) {
        raw(Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.8f, 0.75f * v);
        raw(Sound.BLOCK_HEAVY_CORE_HIT, 0.6f, 0.9f * v);
        raw(Sound.BLOCK_WOODEN_TRAPDOOR_CLOSE, 2f, 0.6f * v); // the click that gets it through the guitars
    }

    private void snare(float v) {
        raw(Sound.BLOCK_NOTE_BLOCK_SNARE, 0.95f, 1.1f * v);
        raw(Sound.ENTITY_ZOMBIE_ATTACK_IRON_DOOR, 1.8f, 0.5f * v);
        if (v > 1) raw(Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.9f, 0.7f);
    }

    private void tom(float p) {
        raw(Sound.BLOCK_NOTE_BLOCK_BASEDRUM, p, 0.9f);
        raw(Sound.BLOCK_BARREL_CLOSE, p, 0.7f);
    }

    private void fill(int k) {
        tom(1.5f - k * 0.25f);
        if (k == 3) snare(1f);
    }

    private void hat(float v, boolean open) {
        raw(Sound.ITEM_ARMOR_EQUIP_CHAIN, 2f, 0.55f * v);
        raw(Sound.BLOCK_NOTE_BLOCK_HAT, 1.8f, 0.5f * v);
        if (open) raw(Sound.BLOCK_CHAIN_BREAK, 1.8f, 0.6f * v);
    }

    private void china(float v) {
        pan(Sound.BLOCK_COPPER_GRATE_HIT, 0.8f, v, 2.4);
        pan(Sound.ITEM_TRIDENT_HIT_GROUND, 1.5f, 0.5f * v, 2.4);
    }

    private void crash() {
        pan(Sound.BLOCK_ANVIL_LAND, 1.9f, 0.35f, -2.4);
        pan(Sound.ITEM_TRIDENT_THUNDER, 2f, 0.4f, 2.4);
        pan(Sound.BLOCK_GLASS_BREAK, 0.7f, 0.45f, -2);
    }

    private void say(Sound s, float p, float v) {
        raw(s, p, v * 0.9f);
    }

    /** He never stops filming. */
    private void phone(int step, int every) {
        if (step % every != every - 3) return;
        switch (ThreadLocalRandom.current().nextInt(3)) {
            case 0 -> pan(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.8f, 0.8f, 2.8);
            case 1 -> pan(Sound.BLOCK_NOTE_BLOCK_IMITATE_CREEPER, 2f, 0.5f, -2.8);
            default -> pan(Sound.UI_TOAST_IN, 1.6f, 1f, 2.8);
        }
    }

    private void raw(Sound s, float p, float v) {
        ExecutionMusic.emitRaw(ps, loc, s, p, v * vol, direct);
    }

    private void pan(Sound s, float p, float v, double side) {
        ExecutionMusic.emitPan(ps, loc, s, p, v * vol, side, direct);
    }
}
