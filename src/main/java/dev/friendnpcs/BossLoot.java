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
            case "luke" -> "Aimbot bursts, a controller that comes back, lag-spike teleports. Later: his duo, bullet spirals, "
                    + "decoy clones (hit the wrong one and it bursts), and a nuke. Find the green circles.";
            case "alex" -> "Zyn tins fall where the circles are, a nic-buzz cloud follows you, chips fan out. Later: a roulette wheel "
                    + "on the floor (get off the colour he calls), and a deck of cards.";
            case "derek" -> "Cologne sprays and Mustang charges across the whole arena. Later: hearts that come back, and "
                    + "while two of his girlfriends are around, he can't be hurt. Plus spinning breakup beams.";
            case "cooper" -> "Pitchforks, hay bales down lanes (one lane is always clear), and ground pounds. Jump over the "
                    + "shockwave. Later: his dad (Cooper takes half damage while Dad's up), eggs, and a tornado.";
            case "honeykeeper" -> "Comb fans, sticky honey-drip circles that slow you, and royal bee swarms. Later: a sweeping "
                    + "serenade beam and rhythmic slow-jam shockwaves to jump. Phase 3: nectar storm and sticky charges.";
            case "jackedpig" -> "Two independent floating fists guard his chest — smash them first to break his guard. "
                    + "Sweeping slaps, barbell slams, plate tosses, and a spinning chase. Break the fists or reach Stage 2 for homing skulls and quakes.";
            default -> "Walls of bullets with one gap (look for the sparkles), smoke rings to jump, homing hearts. Later: ??? "
                    + "dashes at you (hit either, they share health), and a hotbox: stay in the clean air.";
        };
    }
}
