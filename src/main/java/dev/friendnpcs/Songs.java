package dev.friendnpcs;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.Collection;

/**
 * Everybody's music except Landon's (that's {@link Metal}): one genre, one tempo and one band each, three songs apiece.
 *
 * <p>The tuned animals are real recordings played in key. Most sounds have several takes that each sit at a different pitch, but
 * the server can send the seed the client picks a take with, so {@link V} pins the one take that holds a note and knows what
 * note it is. The numbers were measured from the game's own sound files.
 *
 * <p>Notes are semitones above the F# two octaves below middle (92.5 Hz): 0 is a bass note, 12 a low guitar, 24 the middle.
 */
final class Songs {

    enum Genre { PSYCHO_POP, BREAKCORE, PHONK, HOEDOWN, REGGAETON, HARDSTYLE }

    /** Something that can hold a note: sound, seed for the take, the note that take is at pitch 1, and how much to turn it down. */
    private enum V {
        BASS("block.note_block.bass", 1, 0, .65), DIDG("block.note_block.didgeridoo", 1, 0, .8),
        GUITAR("block.note_block.guitar", 1, 12, 1), BRASS_LOW("block.note_block.trumpet_oxidized", 1, 12, 1),
        BRASS_MID("block.note_block.trumpet_weathered", 1, 12, .85),
        BIT("block.note_block.bit", 1, 24, 1), PLING("block.note_block.pling", 1, 24, .6), HARP("block.note_block.harp", 1, 24, 1),
        VIBES("block.note_block.iron_xylophone", 1, 24, .75), BANJO("block.note_block.banjo", 1, 24, .7),
        TRUMPET("block.note_block.trumpet", 1, 24, .8), BRASS("block.note_block.trumpet_exposed", 1, 24, .75),
        FLUTE("block.note_block.flute", 1, 36, .75), COWBELL("block.note_block.cow_bell", 1, 36, .5),
        BELL("block.note_block.bell", 1, 48, 1), CHIME("block.note_block.chime", 1, 48, 1),
        COW("entity.cow_moody.death", 829348951L, 13.87, .4), SHEEP("entity.sheep.ambient", 829348951L, 15.57, 1),
        GOAT("entity.goat.screaming.death", 2488046853L, 23.32, 1),
        GHAST("entity.happy_ghast.hurt", 9952187412L, 28.11, 1), GHAST_LOW("entity.happy_ghast.hurt", 3317395804L, 23.32, 1),
        CAT("entity.cat.ambient", 3317395804L, 30.47, 1), BEES("entity.bee.loop", 2488046853L, 2.11, 1),
        HORN("item.goat_horn.sound.1", 1, 17.96, .7), HORN_LONG("item.goat_horn.sound.4", 1, 12.32, .5),
        PLUCK("enchant.thorns.hit", 829348951L, 25.39, .75), DING("entity.experience_orb.pickup", 1, 44.73, .9),
        CROWD("entity.pillager.celebrate", 3317395804L, -5.63, .7), GROAN("block.note_block.imitate.zombie", 829348951L, -1.13, .9);

        final String key;
        final long seed;
        final double at;
        final float trim;

        V(String key, long seed, double at, double trim) {
            this.key = key;
            this.seed = seed;
            this.at = at;
            this.trim = (float) trim;
        }
    }

    private static final int REST = -99, HOLD = -98;

    private static int[] tune(String s) {
        String[] t = s.replace("|", " ").trim().split("\\s+");
        int[] out = new int[t.length];
        for (int i = 0; i < t.length; i++) out[i] = t[i].equals(".") ? REST : t[i].equals("-") ? HOLD : Integer.parseInt(t[i]);
        return out;
    }

    private static final int[] MINOR = {0, 3, 7, 12}, MAJOR = {0, 4, 7, 12}, MIN6 = {0, 3, 9, 14}, DOM = {0, 4, 10, 18},
            HALF_DIM = {0, 3, 6, 10}, DOM_B9 = {0, 4, 10, 13}, MAJ7 = {0, 4, 11, 14};

    private final Collection<Player> ps;
    private final Location loc;
    private final float vol;

    /** Each of the three songs is in its own key, so the choruses they share don't sound like the same chorus. */
    private final int key;

    private Songs(Collection<Player> ps, Location loc, Genre g, int song, float vol) {
        this.ps = ps;
        this.loc = loc;
        // evened out against each other by measuring them; the 0.62 is for the same reason as in Metal: room under the ceiling
        float even = switch (g) {
            case PSYCHO_POP -> 1.5f;
            case REGGAETON -> 1.45f;
            case BREAKCORE, HOEDOWN -> 1.3f;
            default -> 1.05f;
        };
        this.vol = (loc == null ? vol : vol * 0.62f) * even;
        this.key = switch (g) {
            case PSYCHO_POP -> new int[]{0, 2, 1}[song];
            case PHONK -> 0;
            default -> new int[]{0, -2, -1}[song];
        };
    }

    /** @param song 0 to 2 @param t ticks since the verse, or the chorus, began @param energy 0 to 2 */
    static void play(Collection<Player> ps, Location loc, Genre g, int song, int t, float vol, int energy, boolean chorus) {
        Songs s = new Songs(ps, loc, g, song, vol);
        int e = chorus ? 2 : energy;
        switch (g) {
            case PSYCHO_POP -> s.psychoPop(song, t, e, chorus);
            case BREAKCORE -> s.breakcore(song, t, e, chorus);
            case PHONK -> s.phonk(song, t, e, chorus);
            case HOEDOWN -> {
                if (song == 1 && !chorus) s.stomp(t, e);
                else if (song == 2 && !chorus) s.barnWaltz(t, e);
                else s.hoedown(song, t, e, chorus);
            }
            case REGGAETON -> s.reggaeton(song, t, e, chorus);
            case HARDSTYLE -> s.hardstyle(song, t, e, chorus);
        }
    }

    /** How long a verse or chorus runs in a boss fight before the next one, so it always turns over on a bar line. */
    static int section(Genre g, int song) {
        return switch (g) {
            case PSYCHO_POP, REGGAETON -> 192;
            case HOEDOWN -> song == 1 ? 192 : song == 2 ? 144 : 256;
            default -> 256;
        };
    }

    // ================================================================ Alex: psycho-pop. A casino lounge band having a breakdown
    // Swung in sixes: every pair of notes is 4 ticks and then 2. Lazy hip-hop at first, a big band at double speed by the end.

    private static final int[][] LOUNGE = {{0, 6, 5, 7}, {0, 1, 6, 7}, {0, 8, 5, 7}};
    private static final int[][][] LOUNGE_CHORDS = {
            {MIN6, DOM, HALF_DIM, DOM_B9}, {MIN6, MAJ7, DOM, DOM_B9}, {MIN6, MAJ7, HALF_DIM, DOM_B9}};
    private static final int[][] LOUNGE_TUNE = {
            tune("""
                24 . 27 30 31 - 30 27 24 . 25 24 . 27 . . | 30 . 33 34 36 - 34 33 30 - 28 30 . 24 . . |
                29 . 32 35 39 - 35 32 29 . 28 29 35 - 32 - | 31 35 38 41 44 41 38 35 32 . 31 . 29 28 26 ."""),
            tune("""
                24 24 . 27 . 24 31 - 30 . 27 . 24 27 24 . | 25 25 . 29 . 25 32 - 31 . 29 . 25 24 25 . |
                30 30 . 34 . 30 36 - 40 . 36 . 34 33 34 . | 35 . 38 . 41 . 43 44 43 41 38 35 32 31 29 28"""),
            tune("""
                36 - . 34 31 - 27 . 29 31 - 27 24 - . . | 36 - . 32 39 - 36 . 34 36 - 32 27 - . . |
                29 . 32 . 35 . 39 . 41 - 39 36 32 - 29 . | 31 . 35 . 38 . 41 . 43 - 41 . 38 35 31 29""")};
    private static final int[] SHOUT = tune("""
            36 . 36 39 . 36 43 - . 42 . 39 . 36 34 . | 36 . 36 40 . 36 42 - . 40 . 36 . 34 30 . |
            35 . 35 39 . 35 41 - . 39 . 35 . 32 29 . | 38 . 41 . 44 . 43 . 41 . 38 . 35 32 31 29""");

    private void psychoPop(int song, int t, int e, boolean chorus) {
        int tb = t % 48, bar = t / 48 % 4, cell = tb / 6, off = tb % 6;
        boolean fast = chorus || e >= 2 || song == 1;
        int prog = chorus ? 0 : song, root = LOUNGE[prog][bar];
        int[] ch = LOUNGE_CHORDS[prog][bar];
        // drums
        if (fast) {
            if (off == 0) {
                if (cell % 2 == 0) kick(1f, .95f);
                else snare(1f, 1.05f);
            }
            if (off == 4 && (cell == 2 || cell == 5)) kick(.7f, 1f);
            if (off == 0 || off == 4 && cell % 2 == 1) ride(off == 0 ? .8f : .55f);
            if (off == 4 && cell % 4 == 3 || cell == 7 && t % 2 == 0) snare(.45f, 1.3f);
        } else {
            if (tb == 0 || tb == 10 || tb == 24 || tb == 30) kick(1.05f, .85f);
            if (tb == 12 || tb == 36) snare(1.1f, .9f);
            if (tb == 22 || tb == 40 || tb == 46 && e > 0) snare(.35f, 1.2f);
            if (off == 0 || off == 4) ride(off == 0 ? .6f : .4f);
        }
        // the upright bass, always walking somewhere
        int next = LOUNGE[prog][(bar + 1) % 4];
        int[] walk = {0, ch[1], 7 - (ch == HALF_DIM ? 1 : 0), ch[1], 0, 12, 7, 0};
        if (off == 0 && (fast || cell % 2 == 0 || cell == 5)) {
            int n = cell == 7 || !fast && cell == 6 ? next + 1 : root + walk[cell];
            n = n > 8 ? n - 12 : n;
            play(V.BASS, n, 1.0f, 0);
            play(V.PLUCK, n + 24, .3f, .4);
        }
        // electric piano, never on the beat
        boolean stab = fast ? off == 4 && (cell == 0 || cell == 3 || cell == 5) : tb == 4 || tb == 18 || tb == 34;
        if (stab) for (int k = 1; k < 4; k++) {
            play(V.PLING, up(root + 12 + ch[k], 16), .5f, (k - 2) * 2.2);
            play(V.VIBES, up(root + 12 + ch[k], 16) + .12, .4f, (2 - k) * 2.2);
        }
        // the tune
        if (off == 0 || off == 4) {
            int idx = bar * 16 + cell * 2 + (off == 4 ? 1 : 0);
            int n = chorus ? SHOUT[idx] : LOUNGE_TUNE[song][idx];
            if (n > HOLD) {
                double side = idx % 2 == 0 ? -1 : 1;
                if (chorus) {
                    play(V.TRUMPET, n - 12, 1.1f, -1.6);
                    play(V.BRASS, n - 12 - (ch == MIN6 ? 3 : 4), .75f, 1.6);
                    play(V.BRASS_MID, n - 24, .8f, 0);
                    play(V.FLUTE, n, .5f, side);
                } else {
                    play(V.FLUTE, n, .75f, side);
                    play(V.BIT, n - 12, .7f, -side);
                    if (e >= 1) play(V.TRUMPET, n - 12, .75f, -side * 1.5);
                    if (e == 0) play(V.VIBES, n - 12 + .1, .45f, side * 2);
                }
            }
        }
        // the singer is a ghast, chopped to bits
        if (tb == 16 || tb == 28 || fast && tb == 40) {
            play(V.GHAST, up(root + 24 + ch[tb == 28 ? 1 : 2], 22), .75f, tb == 28 ? 2.4 : -2.4);
        }
        if (chorus && tb == 0) play(V.GHAST_LOW, root + 24, .8f, 0);
        // the casino floor: chips, a slot machine paying out, somebody losing
        if (tb % 24 == 15) hit("block.decorated_pot.hit", 1.9f, .35f, 2.6);
        if (tb % 24 == 17) hit("block.decorated_pot.hit", 2f, .25f, 2.6);
        if (bar == 3 && tb >= 24 && tb % 2 == 0) play(V.DING, root + 36 + ch[tb / 2 % 4], .45f, tb % 4 == 0 ? -2.5 : 2.5);
        if (bar == 1 && tb == 44) hit("block.lever.click", .9f, .8f, -2.5);
        if (t % 192 == 0) hit("block.enchantment_table.use", 1.4f, .6f, 0);
        if (chorus && t % 96 == 0) crash(.9f);
        if (song == 1 && off == 0 && cell % 2 == 0) hit("block.piston.extend", .7f, .5f, -2); // the train
        if (song == 1 && t % 192 == 96) {
            play(V.HORN, root + 12, .5f, -2);
            play(V.HORN, root + 18, .4f, 2);
        }
        if (song == 2 && t % 96 >= 84 && t % 3 == 0) hit("item.book.page_turn", 1.2f + t % 96 * .006f, .8f, t % 6 == 0 ? -2 : 2); // a riffle shuffle
        if (e >= 2 && !chorus && t % 96 == 70) hit("entity.witch.celebrate", 1.5f, .6f, 2.5);
    }

    // ================================================================ Luke: breakcore. A drum loop in a blender and an arpeggio per tick

    private static final int[][] NET = {{0, 8, 3, 10}, {0, 0, 1, 0}, {8, 10, 0, 3}};
    private static final int[][] NET_TUNE = {
            tune("""
                36 - - 39 - - 43 - 41 - 39 - 38 - 39 - | 36 - - 39 - - 44 - 43 - 41 - 39 - 36 - |
                39 - - 43 - - 46 - 43 - 41 - 43 - 39 - | 38 - - 41 - - 46 - 43 - 41 - 38 - 34 -"""),
            tune("""
                36 . 36 37 . 36 42 . 36 . 36 43 . 42 37 . | 36 . 36 37 . 36 42 . 48 . 47 . 43 . 42 . |
                37 . 37 38 . 37 43 . 37 . 37 44 . 43 41 . | 36 37 39 42 43 42 39 37 36 . 34 . 31 . 30 ."""),
            tune("""
                43 - 41 43 - 44 43 41 39 - - 36 - - 39 41 | 46 - 43 46 - 48 46 43 41 - - 38 - - 41 43 |
                48 - 46 48 - 43 46 - 43 - 41 39 - 36 39 - | 46 - 43 46 - 43 39 - 41 - 43 - 46 - 38 -""")};
    private static final String[] BREAK_KICK = {"x.x.......xx....", "x.x.......x..x..", "x.....x...xx..x.", "x..x..x...x....."};
    private static final String[] BREAK_SNARE = {"....x..x.x..x..x", "....x..x.x....x.", "....x..x..x.x..x", "....x.x.xx..xxxx"};

    private void breakcore(int song, int t, int e, boolean chorus) {
        int tb = t % 32, bar = t / 32 % 4, big = t / 32;
        // packet loss: the end of every fourth bar gets stuck and plays the same tenth of a second over and over
        boolean lag = song == 0 && bar == 3 && tb >= 20 && !chorus;
        if (lag) {
            hit("block.sculk_sensor.clicking", 1f + (tb - 20) * .08f, .5f, tb % 2 == 0 ? -2.8 : 2.8);
            if (tb % 4 >= 2 && tb >= 28) return;
            tb = 20 + tb % (tb < 26 ? 4 : 2);
        }
        // and the server going down takes the whole song with it for a second
        if (song == 1 && !chorus && big % 8 == 7 && tb >= 16) {
            if (tb == 16) quiet();
            if (tb % 3 == 0) play(V.BIT, 24 - (tb - 16), 1f, 0);
            if (tb == 30) hit("block.beacon.activate", 2f, .8f, 0);
            return;
        }
        int root = NET[chorus ? 2 : song][bar];
        boolean major = root == 8 || root == 10 || root == 3 || song == 1 && root == 1;
        int[] ch = major ? MAJOR : MINOR;
        int i = tb / 2, cut = (big * 5 + (e > 0 ? i / 8 * 3 : 0)) % 4;
        // one chord, a note every tick: how an old sound chip fakes having more than three voices
        if (t % 2 == 0) stop(V.BIT);
        play(V.BIT, up(root + 12 + ch[t % 3], 14) + (tb / 8 % 2 == 1 ? 12 : 0), .9f, t % 2 == 0 ? -2.4 : 2.4);
        play(V.BIT, up(root + 12 + ch[(t + 1) % 3], 24), .9f, t % 2 == 0 ? 2.4 : -2.4);
        if (t % 2 == 1) {
            // retriggers, and faster the angrier he is
            if (i >= 14 || e >= 1 && (i == 6 || i == 7) || e >= 2 && i >= 11) {
                float ramp = 1.1f + (tb % 8) * .09f;
                snare(.5f, ramp);
                if (e >= 2) kick(.4f, ramp + .2f);
            }
            return;
        }
        if (BREAK_KICK[cut].charAt(i) == 'x') kick(1f, 1.1f);
        if (BREAK_SNARE[cut].charAt(i) == 'x') {
            snare(i % 8 == 4 ? 1.15f : .6f, 1.2f);
            if (i % 8 == 4) hit("block.glass.break", 1.9f, .25f, -2);
        }
        if (i % 2 == 0) ride(.55f);
        if (chorus && t % 64 == 0 || t % 128 == 0) crash(.8f);
        // bass: two of them slightly out, choked between notes
        if ("x..x..x...x.x.x.".charAt(i) == 'x') {
            stop(V.DIDG);
            int n = root > 6 ? root - 12 : root;
            play(V.DIDG, n, .55f, -.8);
            play(V.DIDG, n + (i == 10 ? 12 : .14), .45f, .8);
            play(V.BRASS_MID, n + 12, .6f, 0);
            play(V.BASS, n, .6f, 0);
        }
        int n = NET_TUNE[chorus ? 2 : song][bar * 16 + i];
        if (n > HOLD) {
            play(V.PLING, n - 12, chorus ? 1f : .85f, -1.4);
            play(V.CHIME, n + (n < 36 ? 12 : 0), .6f, 1.8);
            if (e >= 1) play(V.BRASS, n - 12 + .1, .75f, 1.4);
            if (chorus) play(V.TRUMPET, n - 12 - 5 + (major ? 1 : 0), .4f, 0);
        }
        // machine noises
        switch ((big * 7 + i * 3) % 23) {
            case 1 -> hit("ui.button.click", 1.7f, .5f, 2.8);
            case 5 -> play(V.DING, up(root + 36, 36), .4f, -2.8);
            case 9 -> hit("block.crafter.craft", 1.8f, .7f, 2.8);
            case 14 -> hit("block.copper_bulb.turn_on", 1.6f, .9f, -2.8);
            default -> { }
        }
        if (e >= 1 && i == 8 && bar % 2 == 1) play(V.GHAST, up(root + 24 + ch[2], 24), .7f, 2);
        if (e >= 2 && i == 0) play(V.GHAST_LOW, up(root + 24, 18), .7f, -2);
    }

    // ================================================================ Derek: drift phonk. Cowbell, a bass that's too loud, tyres

    private static final int[][] STREET = {{0, 0, -4, -5}, {0, 0, 1, 0}, {0, -4, 3, -2}};
    private static final int[][] STREET_TUNE = {
            tune("""
                36 . 36 36 . 39 . 36 42 . 41 39 . 36 34 . | 36 . 36 36 . 39 . 36 43 . 42 41 . 39 36 . |
                32 . 32 32 . 36 . 32 39 . 37 36 . 32 31 . | 31 . 31 31 . 35 . 31 38 . 37 35 . 34 35 ."""),
            tune("""
                24 36 . 24 36 . 24 39 . 24 42 . 41 . 39 . | 24 36 . 24 36 . 24 39 . 24 43 . 42 . 41 39 |
                25 37 . 25 37 . 25 40 . 25 43 . 41 . 40 . | 24 36 . 34 . 36 . 39 . 42 41 39 36 34 31 30"""),
            tune("""
                43 - - 39 - - 36 - 38 - 39 - - - . . | 44 - - 39 - - 36 - 38 - 36 - - - . . |
                46 - - 43 - - 39 - 41 - 43 - - - . . | 41 - - 38 - - 34 - 38 - 41 - 46 - 38 -""")};

    private void phonk(int song, int t, int e, boolean chorus) {
        int tb = t % 32, bar = t / 32 % 4, i = tb / 2;
        int root = STREET[song][bar];
        boolean slow = song == 2 && e == 0;
        if (t % 2 == 1) {
            if (e >= 1 && (i == 7 || i == 15)) hat(.55f, 2f);
            if (e >= 2 && bar % 2 == 1 && i >= 12) hat(.6f, 1.7f);
            return;
        }
        // the 808: gets cut dead by the next kick, which is where the pumping comes from
        String kicks = slow ? "x.........x....." : e >= 2 ? "x..xx.x.x..xx.x." : "x..x..x...x.x...";
        if (kicks.charAt(i) == 'x') {
            stop(V.DIDG);
            stop(V.BASS);
            stop(V.BRASS_LOW);
            kick(.95f, .75f);
            hit("entity.player.attack.nodamage", .6f, .6f, 0);
            int n = root + (i == 6 && bar == 3 ? 12 : 0);
            play(V.BASS, n, .85f, 0);
            play(V.DIDG, n, .85f, 0);
            play(V.BRASS_LOW, n + 12, .75f, -1);
            play(V.BRASS_LOW, n + 12.15, .75f, 1);
        }
        if (slow ? i == 8 : i == 4 || i == 12) {
            snare(1.1f, .8f);
            hit("entity.player.attack.crit", 1.3f, .55f, 0);
        }
        if (i % 4 == 2) hat(1f, 1.4f);
        else if (e >= 1 && i % 2 == 0) hat(.5f, 1.9f);
        int n = STREET_TUNE[song][bar * 16 + i];
        if (n > HOLD) {
            if (song == 2) {
                play(V.PLING, n - 12, .9f, -1);
                play(V.BELL, n, .5f, 1.6);
                if (e >= 1) play(V.COWBELL, n, .8f, 0);
                if (i == 0) play(V.CAT, n - 12, .55f, 2.2); // somebody's crying
            } else {
                float hard = i % 4 == 0 ? 1f : .8f;
                play(V.COWBELL, n, hard, -1.5);
                play(V.COWBELL, n + .2, hard * .8f, 1.5);
                if (e >= 1) play(V.BIT, n - 12, .75f, 0);
                if (chorus) play(V.COWBELL, n > 36 ? n - 12 : n + 12, .5f, 0);
            }
            if (chorus) play(V.TRUMPET, n - 12, .7f, 1);
        }
        // slowed-down voices off an old tape
        if (i == 10 && bar % 2 == 0) hit("entity.villager.no", .55f, .9f, -2.2);
        if (i == 2 && bar == 3) hit("entity.villager.yes", .5f, .9f, 2.2);
        if (chorus && i == 0 && bar % 2 == 0) play(V.CROWD, root - 5, .4f, 0);
        if (chorus && t % 64 == 0) crash(1f);
        // the car
        if (song == 1 && t % 128 == 0) hit("entity.minecart.riding", 1.2f, .6f, 0);
        if (song == 1 && i == 14 && bar % 2 == 1) hit("entity.breeze.deflect", 1.5f, .45f, 2.6);
        if (bar == 3 && i == 12) hit("entity.blaze.shoot", 1.6f, .5f, -2.6);
        if (song == 0 && (tb == 20 || tb == 24) && bar == 1) play(V.DING, tb == 20 ? 43 : 48, .6f, 2.8); // she texted
        if (slow && t % 64 == 0) play(V.HORN_LONG, root + 12, .5f, 0);
    }

    // ================================================================ Cooper: the farm. Banjo rolls, spoons, and everything in the barn in tune

    private static final int[] FARM = {0, 5, 0, 7};
    private static final int[] ROLL = {0, 2, 3, 1, 2, 3, 0, 3, 1, 2, 3, 0, 2, 3, 1, 2};
    private static final int[] FIDDLE = tune("""
            36 - 38 40 43 - 40 38 36 - 33 36 31 - - . | 41 - 40 38 41 - 45 - 43 41 40 38 36 - - . |
            36 - 38 40 43 - 45 43 48 - 45 43 40 - 38 36 | 38 - 35 38 43 - 41 38 36 35 33 35 36 - - .""");
    private static final int[] FIDDLE_HOT = tune("""
            43 40 43 45 48 - 45 43 40 43 40 38 36 - 38 40 | 41 45 48 45 41 - 41 43 45 43 41 40 38 - 36 . |
            43 40 43 45 48 - 45 43 48 45 43 40 43 40 38 36 | 35 38 43 38 35 38 41 38 36 - 43 - 36 - . .""");

    private void hoedown(int song, int t, int e, boolean chorus) {
        int tb = t % 32, bar = t / 32 % 4, i = tb / 2, root = bar == 3 && i >= 8 ? 0 : FARM[bar]; // home for the last half bar
        boolean dark = song == 2; // the same dance, but the barn's on fire
        int[] ch = dark && root != 7 ? MINOR : MAJOR;
        if (t % 2 == 1) {
            if (e >= 1 && i % 2 == 1) hit("block.bone_block.hit", 1.8f, .5f, 2);
            if (e >= 2 && i >= 14) hit("block.scaffolding.hit", 1.6f, .8f, -2);
            return;
        }
        play(V.BANJO, up(root + 12 + ch[ROLL[i]], 12), i % 4 == 0 ? 1f : .75f, -1.8);
        if (e >= 1) play(V.BANJO, up(root + 24 + ch[ROLL[(i + 5) % 16]], 18), .5f, 1.8);
        // boom, chick
        if (i % 4 == 0) {
            int n = i % 8 == 0 ? root : root + 7;
            play(V.BASS, n > 9 ? n - 12 : n, 1f, 0);
            play(V.DIDG, n > 9 ? n - 12 : n, .55f, 0); // somebody blowing over a jug
            kick(.8f, .8f);
            hit("block.wooden_door.close", .7f, .35f, 0);
        }
        if (i % 4 == 2) {
            for (int k = 0; k < 3; k++) play(V.GUITAR, up(root + 12 + ch[k], 8), .6f, (k - 1) * 1.8);
            spoons(.9f);
        } else if (i % 2 == 1) spoons(.4f);
        if (e >= 1 && (i == 4 || i == 12)) hit("entity.player.attack.crit", 1.5f, .6f, 0); // hands
        int n = (chorus || e >= 2 ? FIDDLE_HOT : FIDDLE)[bar * 16 + i];
        if (n > HOLD) {
            if (dark && (n - 36) % 12 == 4) n--;
            play(V.BRASS, n - 12, chorus ? .95f : .75f, 1);
            play(V.FLUTE, n, .6f, 1.3);
            if (chorus) play(V.TRUMPET, n - 12 + (n > 43 ? -5 : 4), .5f, -1);
        }
        // the choir
        if (i == 0) play(V.COW, root + 12, .8f, -2);
        if (i == 8 && bar % 2 == 1) play(V.SHEEP, root + 12 + ch[1], .8f, 2.4);
        if (i == 12 && (e >= 1 || bar == 3)) play(V.SHEEP, root + 12 + ch[2], .75f, 2.4);
        if (chorus && i == 0) {
            play(V.COW, root + 12 + ch[2] - 12, .6f, 2);
            play(V.SHEEP, root + 12 + ch[1], .8f, 0);
        }
        if (i == 14 && bar == 1 || i == 6 && bar == 3 && e >= 1) hit("entity.chicken.egg", 1.6f, .8f, -2.4);
        if (i == 0 && bar == 2 && e >= 1 || chorus && i == 0 && bar % 2 == 0) play(V.GOAT, root + 24, .9f, 1); // yeehaw
        if (chorus && t % 128 == 0) crash(.8f);
    }

    private static final int[] SLIDE = tune("""
            12 . 12 15 . 12 17 . 18 17 15 . 12 . 10 . | 12 . 12 15 . 12 17 . 19 - 17 15 12 . 10 12 |
            17 . 17 20 . 17 22 . 23 22 20 . 17 . 15 . | 19 . 18 . 17 . 15 . 12 - - . 10 . 11 .""");

    /** The tractor: a swamp stomp at walking speed, with the engine keeping time. */
    private void stomp(int t, int e) {
        int tb = t % 48, bar = t / 48 % 4;
        if (tb % 6 == 0) hit("block.piston.extend", .55f + (tb % 12 == 0 ? 0 : .08f), .75f, -1.5);
        if (tb % 6 == 3) hit("block.piston.contract", .6f, .55f, 1.5);
        if (tb % 3 != 0) {
            if (e >= 2 && tb % 6 == 5) spoons(.6f);
            return;
        }
        int i = tb / 3, root = new int[]{0, 0, 5, 0}[bar];
        if (i == 0 || i == 2 || i == 8 || i == 10) { // everybody's boots
            kick(1.2f, .7f);
            hit("entity.ravager.step", .8f, .5f, 0);
            hit("block.wooden_door.close", .6f, .5f, 0);
        }
        if (i % 8 == 4) {
            snare(.8f, .8f);
            hit("entity.player.attack.crit", 1.4f, .8f, -1);
            hit("entity.player.attack.crit", 1.6f, .6f, 1);
        }
        if (e >= 1) spoons(i % 2 == 0 ? .7f : .4f);
        int n = SLIDE[bar * 16 + i];
        if (n == REST) {
            stop(V.GUITAR);
            stop(V.BRASS_LOW);
        }
        if (n > HOLD) {
            play(V.GUITAR, n, 1.1f, -1.2);
            play(V.GUITAR, n - .25, 1f, 1.2); // a bottle on the string
            play(V.BRASS_LOW, n, .65f, 0);
            play(V.BASS, n - 12, .9f, 0);
            if (e >= 1) play(V.BANJO, n + 12, .9f, 1.8);
            if (e >= 2) play(V.BRASS, n + 12, .7f, -1.8);
        }
        if (i == 0) play(V.COW, root + 12, .9f, 1.5);
        if (i == 12 && bar % 2 == 1) play(V.GOAT, root + 22, .9f, -2);
        if (e >= 1 && i == 8) play(V.SHEEP, root + 15, .8f, 2.2);
    }

    private static final int[] MUSIC_BOX = tune("36 39 43 42 39 36 | 36 39 42 45 42 39 | 37 41 44 43 41 37 | 35 38 41 43 41 38");

    /** The scarecrows' waltz. A wind-up box, and it's being wound too tight. */
    private void barnWaltz(int t, int e) {
        int pace = e >= 1 ? 3 : 4;
        if (t % pace != 0) {
            if (e >= 2 && t % pace == 1) spoons(.5f);
            return;
        }
        int s = t / pace, k = s % 6, bar = s / 6 % 4;
        int root = new int[]{0, 6, 1, 7}[bar] - (bar == 1 || bar == 3 ? 12 : 0);
        int[] ch = new int[][]{MINOR, HALF_DIM, MAJOR, DOM_B9}[bar];
        double sour = Math.sin(t / 11.0) * .3; // the spring's going
        int n = MUSIC_BOX[bar * 6 + k];
        play(V.BELL, n + 12 + sour, 1.2f, k % 2 == 0 ? -2 : 2);
        play(V.HARP, n - 12 - sour, .7f, k % 2 == 0 ? 2 : -2);
        if (k == 0) {
            play(V.BASS, root, 1.1f, 0);
            play(V.DIDG, root, .6f, 0);
            kick(.9f, .65f);
            hit("entity.warden.heartbeat", .8f, .45f, 0);
        }
        if (k == 2 || k == 4) {
            for (int c = 1; c < 4; c++) play(V.HARP, up(root + 12 + ch[c], 12) + (c == 2 ? .2 : 0), .6f, (c - 2) * 2);
            hit("block.bone_block.hit", k == 2 ? .8f : .9f, .7f, k == 2 ? -2.4 : 2.4);
            if (e >= 1) snare(.4f, .8f);
        }
        if (k == 0 && bar % 2 == 0) play(V.GROAN, root, .8f, -1.5);
        if (k == 0 && bar == 3) play(V.COW, root + 12, .9f, 2); // that cow isn't well
        if (k == 3 && bar == 1) hit("entity.creaking.twitch", .8f, .7f, 2.7);
        if (k == 5 && bar == 2) hit("entity.creaking.sway", .7f, .9f, -2.7);
        if (e >= 1) {
            play(V.BRASS, up(n - 12, 12) - .2, .55f, 0);
            if (k == 0) play(V.GHAST_LOW, up(root + 24 + ch[1], 14), .7f, 2);
        }
        if (e >= 2 && k % 2 == 1) play(V.BANJO, n - 12, .8f, -1);
    }

    // ================================================================ the Honey Keeper: reggaeton, with a hive holding the chords

    private static final int[][] HIVE = {{0, 5, 1, 0}, {0, 8, 3, 7}, {0, 5, 7, 0}};
    private static final int[][] HIVE_TUNE = {
            tune("""
                36 - 37 - 40 - 37 36 . 34 . 36 - - . . | 41 - 40 - 41 - 36 37 . 40 . 41 - - . . |
                44 - 43 - 41 - 40 41 . 43 . 37 - - . . | 37 - 40 - 37 - 36 34 . 32 . 36 - - . ."""),
            tune("""
                43 - - - 44 - 43 - 39 - - - - - . . | 44 - - - 46 - 44 - 39 - - - 36 - . . |
                46 - - - 48 - 46 - 43 - - - 39 - . . | 47 - - - 43 - 41 - 43 - - - 47 - - -"""),
            tune("""
                43 - 42 43 - 39 36 - . . 36 38 39 . 41 . | 41 - 40 41 - 36 32 - . . 32 34 36 . 38 . |
                38 - 37 38 - 35 31 - . . 31 35 38 . 41 . | 39 - 38 39 - 36 31 - . . 31 . 33 . 35 .""")};
    private static final int[] HIVE_HOOK = tune("""
            43 . 43 41 . 40 . 41 43 - . 40 . 37 36 . | 41 . 41 44 . 41 . 39 41 - . 44 . 41 39 . |
            44 . 44 43 . 41 . 43 44 - . 41 . 37 41 . | 40 . 40 41 . 43 . 41 40 - . 37 . 36 . .""");

    private void reggaeton(int song, int t, int e, boolean chorus) {
        int tb = t % 48, bar = t / 48 % 4, hive = chorus ? 0 : song;
        boolean lean = song == 0 && !chorus && bar == 3 && tb < 24; // hangs a semitone over home, then drops onto it
        int root = lean ? 1 : HIVE[hive][bar];
        int[] ch = hive == 0 ? (root == 5 ? MINOR : MAJOR) : hive == 1 ? (root == 0 ? MINOR : MAJOR) : root == 7 ? MAJOR : MINOR;
        // the swarm: a held chord that somebody is actually holding with bees
        if (tb == 0 || tb == 24 && song == 0 && !chorus && bar == 3) {
            stop(V.BEES);
            for (int k = 0; k < 3; k++) play(V.BEES, up(root + ch[k], 0), .85f, (k - 1) * 2.4);
        }
        if (tb % 3 != 0) {
            if (e >= 2 && tb >= 42) hit("block.bamboo.hit", 1.2f + (tb - 42) * .12f, .8f, 2);
            return;
        }
        int i = tb / 3;
        if (i % 4 == 0) {
            kick(1.1f, .9f);
            if (i % 8 == 0) hit("block.beehive.enter", .6f, .4f, 0);
        }
        if (i % 8 == 3 || i % 8 == 6) { // the dembow
            snare(.85f, 1.3f);
            hit("block.bamboo_wood.hit", 1.3f, .8f, 0);
        }
        hit("block.sand.hit", 1.9f, i % 2 == 0 ? .35f : .22f, 2);
        if (i == 14 || i == 15 || e >= 1 && i == 10) hit("block.decorated_pot.hit", i == 15 ? 1.1f : 1.4f, .6f, -2); // timbales
        if (i % 8 == 5) hit("block.slime_block.place", .8f, .45f, 2.4);
        if (i == 7 || i == 13 && e >= 1) hit("block.honey_block.place", .9f, 1f, -2.4);
        if ("x..x..x.x..x..x.".charAt(i) == 'x') {
            int n = i % 8 == 6 ? root + 7 : root;
            play(V.BASS, n > 7 ? n - 12 : n, 1.1f, 0);
            play(V.DIDG, n > 7 ? n - 12 : n, .5f, 0);
        }
        // guitar on the off beats; the harpsichord if she's being royal
        if (song == 1 && !chorus) {
            int[] arp = {0, 2, 1, 2, 3, 2, 1, 2};
            int n = up(root + 12 + ch[arp[i % 8]], 14);
            play(V.HARP, n, .7f, i % 2 == 0 ? -2 : 2);
            play(V.BANJO, n, .55f, i % 2 == 0 ? -2 : 2);
        } else if (i % 4 == 2 || i % 8 == 7) {
            for (int k = 0; k < 3; k++) play(V.GUITAR, up(root + 12 + ch[k], 10), .7f, (k - 1) * 1.6);
        }
        int n = (chorus ? HIVE_HOOK : HIVE_TUNE[song])[bar * 16 + i];
        if (n > HOLD) {
            if (chorus) {
                play(V.BRASS, n - 12, 1.05f, -1.2);
                play(V.TRUMPET, n - 12 - (root == 5 ? 4 : 3), .6f, 1.2);
                play(V.FLUTE, n, .7f, 0);
                play(V.HARP, n - 12, .8f, 0);
            } else {
                play(V.HARP, n - 12, 1f, -.8);
                play(V.FLUTE, n, song == 1 ? .85f : .5f, .8);
                if (song != 1) play(V.GUITAR, n - 24, .8f, 1.4);
                if (e >= 1) play(V.BRASS, n - 12, .7f, 1.4);
            }
        }
        if (i == 0 && bar % 2 == 0) play(V.GHAST, up(root + 24 + ch[2], 24), chorus ? .8f : .45f, -2); // backing singers
        if (i == 8 && (chorus || e >= 1)) play(V.GHAST, up(root + 24 + ch[1], 24), .6f, 2);
        if (song == 1 && i == 0) play(V.HORN_LONG, up(root + 12, 4), .5f, 1);
        if (chorus && t % 96 == 0) crash(.7f);
    }

    // ================================================================ the Jacked Pig: hardstyle. The kick is the song

    private static final int[][] GYM = {{0, 0, 3, 1}, {-4, -2, 0, 3}, {0, 0, 3, 1}};
    private static final int[] SCREECH = tune("""
            36 . 36 . 39 . 36 . 42 . 41 . 39 . 37 . | 36 . 36 . 39 . 36 . 43 . 42 . 39 . 36 . |
            39 . 39 . 42 . 39 . 45 . 43 . 42 . 39 . | 37 . 37 . 41 . 37 . 44 . 43 . 41 . 37 .""");
    private static final int[] EUPHORIA = tune("""
            43 - - 41 - - 39 - - 36 - - 39 - 41 - | 41 - - 39 - - 38 - - 34 - - 38 - 41 - |
            43 - - 43 - - 46 - - 48 - - 46 - 43 - | 46 - - 43 - - 39 - - 43 - - 41 - 38 -""");
    private static final int[] GABBER = tune("""
            36 36 . 36 36 . 39 . 36 36 . 36 42 . 41 . | 36 36 . 36 36 . 39 . 36 36 . 36 43 . 42 . |
            39 39 . 39 39 . 42 . 39 39 . 39 46 . 45 . | 37 37 . 37 37 . 41 . 37 37 . 37 44 . 43 .""");

    private void hardstyle(int song, int t, int e, boolean chorus) {
        int tb = t % 32, bar = t / 32 % 4, i = tb / 2;
        boolean gabber = song == 2 && !chorus;
        int root = chorus ? GYM[1][bar] : GYM[song][bar], beat = gabber && e >= 1 ? 4 : 8, k = tb % beat;
        // a punch, then the punch's own distortion in tune, cut off by the next one
        if (k == 0) {
            stop(V.DIDG);
            stop(V.BRASS_LOW);
            stop(V.BASS);
            kick(1.25f, 1.05f);
            hit("entity.ravager.step", 1.3f, .55f, 0);
        }
        if (k == 1 || k == 3 && beat == 8) {
            float v = k == 1 ? 1f : .7f;
            play(V.DIDG, root, v, 0);
            play(V.BASS, root, .7f * v, 0);
            play(V.BRASS_LOW, root + 12, .95f * v, -1.2);
            play(V.BRASS_LOW, root + 12.2, .95f * v, 1.2);
            play(V.GUITAR, root + 12, .7f * v, 0);
        }
        if (tb % 8 == 4) { // plates
            hat(1f, 1.2f);
            hit("block.copper_grate.hit", 1.4f, 1f, 2);
        }
        if (tb % 16 == 8) {
            snare(.9f, 1f);
            hit("entity.player.attack.crit", 1.2f, .6f, 0);
        }
        if (bar == 3 && tb >= 24 && (e > 0 || t % 2 == 0)) snare(.35f + (tb - 24) * .06f, .9f + (tb - 24) * .08f);
        if (t % 128 == 0) {
            crash(1f);
            hit("entity.iron_golem.repair", .7f, .5f, 0); // the bar going back on the rack
        }
        if (t % 2 == 1) return;
        int[] tune = chorus || song == 1 ? EUPHORIA : song == 0 ? SCREECH : GABBER;
        int n = tune[bar * 16 + i];
        boolean big = chorus || song == 1;
        if (n > HOLD) {
            stop(V.BIT);
            float v = chorus ? 1.35f : 1.15f;
            play(V.BIT, n - 12, v, -2);
            play(V.BIT, n - 12 + .22, v, 2);
            play(V.BRASS, n - 12 - .1, .8f * v, -1);
            play(V.TRUMPET, n - 12 + .1, .7f * v, 1);
            if (big) {
                play(V.PLING, n - 12, .7f, 0);
                play(V.PLING, up(root + 12 + (root == 0 ? 3 : 4), 12), .45f, -2.4);
                play(V.PLING, up(root + 19, 12), .45f, 2.4);
            }
        } else if (n == REST && !big) stop(V.BIT);
        if (big && i % 2 == 1) play(V.VIBES, up(root + 12 + (i % 4 == 1 ? 0 : 7), 18), .4f, i % 4 == 1 ? -2.4 : 2.4);
        // the gym
        if (i == 6 && bar % 2 == 0) hit("entity.piglin.jealous", .7f, .6f, -2.2);
        if (i == 14 && bar % 2 == 1) hit("entity.pig.ambient", .7f, 1f, 2.2);
        if (e >= 1 && i == 0 && bar % 2 == 0) {
            play(V.HORN, root + 12, .7f, -1.6);
            play(V.HORN, root + 19, .6f, 1.6);
        }
        if (e >= 2 && i == 0) play(V.CROWD, root > 0 ? root - 12 : root, .32f, 0);
        if (e >= 2 && bar == 3 && i == 8) hit("entity.pig.death", .8f, 1f, 0);
    }

    // ================================================================ in and out

    /** Two seconds of something unmistakably theirs before the band comes in. */
    static void intro(Collection<Player> ps, Location loc, Genre g, int t, float vol) {
        Songs s = new Songs(ps, loc, g, 0, vol);
        boolean l = t / 2 % 2 == 0;
        switch (g) {
            case PSYCHO_POP -> { // reels, then they stop one at a time
                if (t < 22 && t % 2 == 0) {
                    s.play(V.DING, 34 + new int[]{0, 3, 6, 9, 12, 14, 12, 9, 6, 3, 0}[t / 2], .6f, l ? -2.4 : 2.4);
                    s.play(V.VIBES, 22 + new int[]{0, 3, 6, 9, 12, 14, 12, 9, 6, 3, 0}[t / 2], .7f, l ? 2.4 : -2.4);
                    s.hit("block.lever.click", 1.5f, .5f, 0);
                }
                if (t == 0) s.hit("block.lever.click", .7f, 1f, 0);
                if (t == 22 || t == 26 || t == 30) {
                    s.kick(1.1f, .8f);
                    for (int k = 0; k < 4; k++) s.play(V.TRUMPET, 19 + (t - 22) / 4 + MIN6[k], .8f, k - 1.5);
                }
                if (t >= 32) s.snare(.4f + (t - 32) * .09f, 1f + (t - 32) * .05f);
                if (t == 34) s.hit("entity.witch.celebrate", 1.4f, .8f, 0);
            }
            case BREAKCORE -> { // dialling in
                if (t < 12 && t % 2 == 0) {
                    s.play(V.BIT, new int[]{27, 33, 25, 30, 34, 28}[t / 2], 1f, 0);
                    s.play(V.VIBES, new int[]{31, 28, 34, 25, 31, 33}[t / 2], .6f, 0);
                }
                if (t >= 14 && t < 30) {
                    s.play(V.BIT, t % 3 == 0 ? 36 : 14 + t * 7 % 19, .9f, t % 2 == 0 ? -2.8 : 2.8);
                    s.hit("block.sculk_sensor.clicking", 1.4f + t % 4 * .15f, .5f, 0);
                }
                if (t == 30) s.quiet();
                if (t >= 32) s.snare(.5f + (t - 32) * .08f, .9f + (t - 32) * .12f);
            }
            case PHONK -> { // key, starter motor, and a cowbell counting it in
                if (t == 0) s.hit("entity.minecart.riding", .8f, .9f, 0);
                if (t == 2 || t == 6 || t == 10) s.hit("block.piston.extend", 1.2f, .8f, 0);
                if (t == 12) s.hit("entity.ravager.attack", .6f, .9f, 0);
                if (t >= 16 && t < 32 && t % 4 == 0) s.play(V.COWBELL, t == 28 ? 42 : 36, 1f, 0);
                if (t == 20) s.hit("entity.villager.no", .5f, 1f, 0);
                if (t >= 32 && t % 2 == 0) s.hat(1f, 1.2f + (t - 32) * .1f);
                if (t == 34) s.hit("entity.blaze.shoot", 1.8f, .8f, 2);
            }
            case HOEDOWN -> { // a moo, a pluck, and off they go
                if (t == 0) s.play(V.COW, 12, 1f, 0);
                if (t == 8) s.play(V.SHEEP, 16, 1f, -2);
                if (t == 14) s.play(V.GOAT, 19, 1f, 2);
                if (t >= 18 && t % 2 == 0) s.play(V.BANJO, 12 + new int[]{0, 4, 7, 4, 7, 12, 7, 12, 16, 12, 19}[(t - 18) / 2], 1f, l ? -1.5 : 1.5);
                if (t >= 24 && t % 4 == 0) s.kick(1f, .7f);
                if (t >= 32) s.spoons(1f);
            }
            case REGGAETON -> { // the swarm finds its note
                if (t % 8 == 0 && t < 32) s.play(V.BEES, new int[]{0, 4, 7, 12}[t / 8], .9f, (t / 8 - 1.5) * 1.6);
                if (t == 12 || t == 24) s.hit("block.honey_block.place", .8f, 1f, 0);
                if (t >= 24 && t % 3 == 0) s.hit("block.decorated_pot.hit", .8f + (t - 24) * .06f, .9f, l ? -2 : 2);
                if (t == 36) {
                    s.snare(1f, 1.3f);
                    s.stop(V.BEES);
                }
            }
            case HARDSTYLE -> { // chalk, breath, lift
                if (t == 0) {
                    s.hit("entity.iron_golem.repair", .6f, .8f, 0);
                    s.play(V.HORN, 12, .9f, -1.5);
                    s.play(V.HORN, 19, .8f, 1.5);
                }
                if (t == 10) s.hit("entity.piglin_brute.angry", .7f, 1f, 0);
                if (t == 16) s.play(V.CROWD, 0, .8f, 0);
                if (t >= 16 && t < 32 ? t % 4 == 0 : t >= 32) {
                    s.snare(.5f + (t - 16) * .03f, .8f + (t - 16) * .05f);
                    s.play(V.BIT, 14 + (t - 16) * .9, .9f, 0);
                }
            }
        }
        if (t == 39) s.quiet();
    }

    /** Everything ringing stops, and one last chord nobody else would play. */
    static void ending(Collection<Player> ps, Location loc, Genre g, float vol) {
        Songs s = new Songs(ps, loc, g, 0, vol);
        s.quiet();
        s.kick(1.3f, .6f);
        s.crash(1f);
        switch (g) {
            case PSYCHO_POP -> {
                for (int k = 0; k < 4; k++) s.play(V.BRASS, 12 + MIN6[k], 1f, k * 1.5 - 2.2);
                s.play(V.DING, 36, .9f, 0);
            }
            case BREAKCORE -> s.play(V.DIDG, -12, 1.2f, 0);
            case PHONK -> {
                s.play(V.COWBELL, 24, 1f, 0);
                s.play(V.BASS, -12, 1.2f, 0);
            }
            case HOEDOWN -> {
                s.play(V.COW, 6, 1f, -1);
                s.play(V.SHEEP, 7, 1f, 1);
            }
            case REGGAETON -> {
                for (int k = 0; k < 3; k++) s.play(V.GUITAR, 12 + MAJOR[k], 1f, k - 1);
                s.play(V.BELL, 48, .8f, 0);
            }
            case HARDSTYLE -> {
                s.play(V.HORN_LONG, 5, .8f, 0);
                s.hit("entity.iron_golem.repair", .5f, 1f, 0);
            }
        }
    }

    // ================================================================ the kit

    private void kick(float v, float p) {
        hit("block.note_block.basedrum", p, .7f * v, 0);
        hit("block.heavy_core.hit", p * .75f, .9f * v, 0);
    }

    private void snare(float v, float p) {
        hit("block.note_block.snare", p, 1.1f * v, 0);
        hit("block.bone_block.place", p * 1.1f, .8f * v, 0);
        hit("entity.zombie.attack_iron_door", Math.min(2f, p * 1.6f), .2f * v, 0);
    }

    private void hat(float v, float p) {
        hit("block.note_block.hat", p, 1f * v, -1.2);
        hit("block.chain.place", Math.min(2f, p * 1.1f), .8f * v, 1.2);
    }

    private void ride(float v) {
        hit("block.note_block.hat", 1.9f, .9f * v, 1.8);
        hit("block.copper_grate.hit", 1.8f, 1.2f * v, 1.8);
        hit("block.chain.place", 2f, .6f * v, 1.8);
    }

    private void spoons(float v) {
        hit("block.bone_block.hit", 1.7f, .8f * v, 2);
        hit("block.bamboo_wood.hit", 1.9f, .5f * v, 2);
    }

    private void crash(float v) {
        hit("item.trident.hit_ground", 1.4f, .5f * v, -2);
        hit("block.glass.break", .8f, .4f * v, 2);
        hit("entity.firework_rocket.blast", 1.2f, .5f * v, 0);
    }

    // ================================================================ playing it

    /** The same note, but in the first octave at or above {@code floor}. */
    private static int up(int n, int floor) {
        return floor + Math.floorMod(n - floor, 12);
    }

    private void play(V v, double note, float loud, double side) {
        double off = note + key - v.at;
        while (off > 12.3) off -= 12; // a sound only bends an octave each way
        while (off < -12.3) off += 12;
        ExecutionMusic.emitKey(ps, v.key, v.seed, (float) Math.pow(2, off / 12), loud * v.trim * vol, side);
    }

    /** Drums and noises: whichever take comes up. */
    private void hit(String key, float p, float loud, double side) {
        ExecutionMusic.emitKey(ps, key, 0, p, loud * vol, side);
    }

    private void stop(V v) {
        ExecutionMusic.stopKey(ps, v.key);
    }

    /** Anything that would still be ringing. */
    private void quiet() {
        for (V v : new V[]{V.BEES, V.HORN, V.HORN_LONG, V.CROWD, V.COW, V.GHAST, V.GOAT, V.GROAN, V.BIT, V.DIDG, V.BRASS_LOW, V.BASS}) stop(v);
        ExecutionMusic.stopKey(ps, "entity.minecart.riding");
    }
}
