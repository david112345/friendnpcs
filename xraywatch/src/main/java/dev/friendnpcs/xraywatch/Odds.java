package dev.friendnpcs.xraywatch;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * The maths, with nothing of the server in it so it can be simulated.
 *
 * Where the bait goes is random and only depends on a secret, so for someone who can't see it every fresh block they dig past
 * has the same small chance ({@link Zone#density}) of being bait, whatever they're doing and however good they are at mining.
 * The score is a running likelihood ratio (CUSUM): up when a block was bait, down a little when it wasn't, never below 0.
 * By Lorden's bound, luck alone takes at least e^score blocks on average to get to a score.
 */
final class Odds {

    /** How much more often than chance an x-rayer is taken to hit bait. Lower than they really manage. */
    static final double RATIO = 12;

    /** One band of rock that gets bait. */
    record Zone(int minY, int maxY, int perChunk) {
        double density() {
            return perChunk / (256.0 * (maxY - minY + 1));
        }

        boolean has(int y) {
            return y >= minY && y <= maxY;
        }
    }

    static final Zone OVERWORLD = new Zone(-60, -5, 3), OLD = new Zone(5, 45, 2), NETHER = new Zone(8, 22, 1);

    /** The bait in a chunk for one player: always the same spots for the same secret. */
    static int[][] bait(long secret, int cx, int cz, Zone z) {
        SplittableRandom r = new SplittableRandom(mix(secret ^ mix(cx * 0x9E3779B97F4A7C15L ^ mix(cz * 0xC2B2AE3D27D4EB4FL + z.minY))));
        int[][] out = new int[z.perChunk][];
        for (int i = 0; i < out.length; i++) {
            out[i] = new int[]{(cx << 4) + r.nextInt(16), z.minY + r.nextInt(z.maxY - z.minY + 1), (cz << 4) + r.nextInt(16)};
        }
        return out;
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
        double score;
        long passed;
        int finds;
        /** Finds since the score was last at 0: the run that's under suspicion. */
        int run;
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

        void pass(double density) {
            passed++;
            score -= density * (RATIO - 1);
            if (score <= 0) {
                score = 0;
                run = 0;
            }
        }

        void find() {
            finds++;
            run++;
            score += Math.log(RATIO);
        }

        void reset() {
            score = 0;
            run = 0;
        }
    }
}
