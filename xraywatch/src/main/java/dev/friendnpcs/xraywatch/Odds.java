package dev.friendnpcs.xraywatch;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * The maths, with nothing of the server in it so it can be simulated.
 *
 * Where the bait goes is random and only depends on a secret, so for someone who can't see it every fresh block they dig past
 * has the same small chance ({@link Band#density}) of being bait, whatever they're doing and however good they are at mining.
 * Each score is a running likelihood ratio (CUSUM): up when a block was bait, down a little when it wasn't, never below 0.
 * By Lorden's bound, luck alone takes at least e^score blocks on average to get one of them to a score.
 */
final class Odds {

    /**
     * How much more often than chance an x-rayer is taken to hit bait. One score each, the highest counts: someone going from ore to ore
     * is far above chance, someone who digs a lot in between (or keeps picking real ores) only a little.
     */
    static final double[] RATIOS = {2.5, 5, 12};

    /** Rock that gets bait, {@code perChunk} of it between two heights. */
    record Band(int minY, int maxY, int perChunk) {
        double density() {
            return perChunk / (256.0 * (maxY - minY + 1));
        }
    }

    /** Bands from the bottom up, no gaps. */
    record Zone(Band... bands) {
        int minY() {
            return bands[0].minY;
        }

        int maxY() {
            return bands[bands.length - 1].maxY;
        }

        /** The chance of any one block at this height being bait; 0 outside the zone. */
        double density(int y) {
            for (Band b : bands) if (y >= b.minY && y <= b.maxY) return b.density();
            return 0;
        }
    }

    /** Most of it goes where diamonds are mined. More than this and honest digging hits too much of it. */
    static final Zone OVERWORLD = new Zone(new Band(-60, -38, 2), new Band(-37, -5, 1)), OLD = new Zone(new Band(5, 45, 2)), NETHER = new Zone(new Band(8, 22, 1));

    /** The bait in a chunk for one player: always the same spots for the same secret. */
    static int[][] bait(long secret, int cx, int cz, Zone z) {
        SplittableRandom r = new SplittableRandom(mix(secret ^ mix(cx * 0x9E3779B97F4A7C15L ^ mix(cz * 0xC2B2AE3D27D4EB4FL + z.minY()))));
        List<int[]> out = new ArrayList<>();
        for (Band b : z.bands) for (int i = 0; i < b.perChunk; i++) {
            out.add(new int[]{(cx << 4) + r.nextInt(16), b.minY + r.nextInt(b.maxY - b.minY + 1), (cz << 4) + r.nextInt(16)});
        }
        return out.toArray(new int[0][]);
    }

    static long mix(long v) {
        v = (v ^ v >>> 30) * 0xBF58476D1CE4E5B9L;
        v = (v ^ v >>> 27) * 0x94D049BB133111EBL;
        return v ^ v >>> 31;
    }

    static long key(int x, int y, int z) {
        return (x & 0x3FFFFFFL) << 38 | (z & 0x3FFFFFFL) << 12 | y & 0xFFFL;
    }

    /** Certainty n = odds of 1 in 10^n, as a score. */
    static double score(double certainty) {
        return certainty * Math.log(10);
    }

    /** One player's record. */
    static final class Record {
        /** Digging to bait, to bait or diamonds, and to anything worth having. Which shows it first depends on what they're after. */
        final Track bait = new Track(), best = new Track(), any = new Track();
        long passed;
        int finds;
        /** Real veins dug up to that nobody could see. */
        int reals;
        /** Every bait they've got to, so none counts twice. */
        final Set<Long> found = new HashSet<>();
        private final Map<Long, Boolean> seen = new LinkedHashMap<>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, Boolean> e) {
                return size() > 8000;
            }
        };

        /** True the first time they dig past this block (as far as anyone remembers). */
        boolean fresh(long key) {
            return seen.put(key, true) == null;
        }

        /** The one that looks worse. */
        Track worst() {
            Track t = bait.score() >= best.score() ? bait : best;
            return any.score() > t.score() ? any : t;
        }

        void reset() {
            bait.reset();
            best.reset();
            any.reset();
        }
    }

    /** One line of suspicion. */
    static final class Track {
        final double[] scores = new double[RATIOS.length];
        /** Finds since the score was last at 0: the run that's under suspicion. */
        int run;

        double score() {
            double m = 0;
            for (double v : scores) m = Math.max(m, v);
            return m;
        }

        void pass(double density) {
            for (int i = 0; i < scores.length; i++) scores[i] = Math.max(0, scores[i] - density * (RATIOS[i] - 1));
            if (score() == 0) run = 0;
        }

        void find() {
            run++;
            for (int i = 0; i < scores.length; i++) scores[i] += Math.log(RATIOS[i]);
        }

        void reset() {
            java.util.Arrays.fill(scores, 0);
            run = 0;
        }
    }
}
