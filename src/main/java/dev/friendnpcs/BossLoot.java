package dev.friendnpcs;

import org.bukkit.inventory.ItemStack;

/** Names and blurbs for the boss fights, and each boss's unique drop. */
final class BossLoot {

    private BossLoot() {}

    static Items.Kind uniqueKind(String friend) {
        return switch (friend) {
            case "luke" -> Items.Kind.AIMBOT;
            case "alex" -> Items.Kind.LUCKY_POD;
            case "derek" -> Items.Kind.BLACK_BOOK;
            case "cooper" -> Items.Kind.DADS_PITCHFORK;
            case "honeykeeper" -> Items.Kind.BEE_CROWN;
            case "jackedpig" -> Items.Kind.STRENGTH_RECIPE;
            default -> Items.Kind.LANDONS_STASH;
        };
    }

    static ItemStack unique(String friend) {
        return Items.create(uniqueKind(friend));
    }

    static String uniqueName(String friend) {
        return switch (friend) {
            case "luke" -> "Luke's Aimbot (a bow whose arrows find their target)";
            case "alex" -> "Alex's Lucky Snus Tin (offhand: some hits just miss you)";
            case "derek" -> "Derek's Little Black Book (calls his exes to fight for you)";
            case "cooper" -> "Dad's Pitchfork (a brutal trident; crops grow around you)";
            case "honeykeeper" -> "Crown of the Hive (helmet: sends angry bees after enemies you hit; bees never sting you)";
            case "jackedpig" -> "Blueprint: Boar's Iron Tonic (permanent +2.0 Attack Damage brew)";
            default -> "Landon's Stash (heals and shields you, never runs out)";
        };
    }

    /** What they pay out besides the unique, for the fight offer. */
    static String signature(String friend) {
        return switch (friend) {
            case "luke" -> "tokens, two maxed enchanted books, a stack of XP bottles";
            case "alex" -> "tokens, emerald and gold blocks (he flips a coin: triple or not)";
            case "derek" -> "tokens, extra diamonds, cologne";
            case "cooper" -> "tokens, a stack of golden carrots, golden apples";
            case "honeykeeper" -> "Golden Nectar, honey blocks, enchanted golden apples";
            case "jackedpig" -> "steroids, ancient debris, iron blocks";
            default -> "tokens, totems of undying, brownies";
        };
    }

    static String epithet(String friend) {
        return switch (friend) {
            case "luke" -> "the Tryhard";
            case "alex" -> "the House";
            case "derek" -> "the Player";
            case "cooper" -> "the Farmhand";
            case "honeykeeper" -> "the Sovereign of the Hive";
            case "jackedpig" -> "the Unstoppable Bulk";
            default -> "the Algorithm";
        };
    }

    static String blurb(String friend) {
        return switch (friend) {
            case "luke" -> "Two of them, one health bar. One shoots from your side while the other dives at you, then they swap. "
                    + "Later: a flamethrower, dives from both sides at once, and a nuke: find the green circles. At the end: he lags.";
            case "alex" -> "Never chases you, just blinks from seat to seat and throws. Watch which one he is when he shuffles himself "
                    + "in with copies: hit the real one to stun him. Later: a roulette floor (get off the colour he calls) and a deck of cards. At the end: read him.";
            case "derek" -> "Never stops driving. Charges in chains, leaving fire behind, with laps and twisters in between. While two "
                    + "of his girlfriends are around he can't be hurt. At the end: lights out, and he brings friends.";
            case "cooper" -> "A tractor pulling a long train of hay wagons that burrows under the field and comes up at you. Hit any "
                    + "wagon. Watch the dirt. Later: his dad (Cooper takes half damage while Dad's up), then two trains. At the end: just chores.";
            case "honeykeeper" -> "Lines up level with you and flies straight across, back and forth: change your height. Then parks "
                    + "overhead and rains honey while the bees come. Later: a serenade beam. At the end he's nice to you. Don't let him.";
            case "jackedpig" -> "Two floating fists guard his chest: smash them first. Slaps, barbell slams, plates and a spinning chase. "
                    + "With no fists left he jumps on you instead. At the end: he spots you.";
            default -> "Floats over you making patterns: hearts that drift and then chase, lines that turn into lances, petals that "
                    + "open and close, sweeping rays. Later: ??? joins (they share health). At the end: don't look behind you.";
        };
    }
}
