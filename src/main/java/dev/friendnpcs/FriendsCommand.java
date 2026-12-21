package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * /friends                      your friendship levels + where everyone is
 * /friends sethome <id>         (admin) set a friend's home where you stand
 * /friends sethome <id> <world> <x> <y> <z> [yaw]   (admin, works from RCON)
 * /friends spawn|despawn <id>   (admin)
 * /friends give <player> <item> [amount]   (admin)
 * /friends reload               (admin)
 * /friends vote off|on|status   everyone: vote to switch the whole plugin off or back on
 * /friends enable|disable       (admin) switch it without a vote
 * /friends setcar <id> [world x y z yaw]   (admin) park a friend's car here
 */
final class FriendsCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("hint", "help", "sethome", "spawn", "despawn", "give", "reload", "intro", "reset", "setcar", "checkhouse", "arena", "bosstest", "boss", "vote", "tips", "enable", "disable", "calm", "pokertest", "smitetest", "tabletest", "honey");

    private final FriendNPCsPlugin plugin;

    FriendsCommand(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    private static void msg(CommandSender s, String text, NamedTextColor c) {
        s.sendMessage(Component.text(text, c));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("vote")) {
            vote(sender, args);
            return true;
        }
        if (sub.equals("tips") && plugin.running()) {
            tips(sender, args);
            return true;
        }
        if (!plugin.running() && !List.of("enable", "disable", "help").contains(sub)) {
            plugin.vote().status(sender);
            return true;
        }
        if (args.length == 0 || List.of("hint", "hints", "status", "progress").contains(sub)) {
            status(sender);
            return true;
        }
        if (!sub.equals("help") && !sender.hasPermission("friendnpcs.admin")) {
            if (SUBS.contains(sub)) msg(sender, "That one's for ops. /friends shows your friends and hints.", NamedTextColor.RED);
            else status(sender); // anything else just shows your friends and hints
            return true;
        }
        switch (sub) {
            case "sethome" -> setHome(sender, args);
            case "setcar" -> {
                Friend f = friendArg(sender, args);
                if (f != null) setCar(sender, f.id, Arrays.copyOfRange(args, 1, args.length));
            }
            case "setmustang" -> setCar(sender, "derek", args);
            case "checkhouse" -> {
                Friend f = friendArg(sender, args);
                if (f == null) return true;
                org.bukkit.block.Block door;
                if (args.length >= 6 && Bukkit.getWorld(args[2]) != null) {
                    try {
                        door = Bukkit.getWorld(args[2]).getBlockAt(Integer.parseInt(args[3]), Integer.parseInt(args[4]),
                                Integer.parseInt(args[5]));
                    } catch (NumberFormatException ex) {
                        msg(sender, "Coordinates must be whole numbers.", NamedTextColor.RED);
                        return true;
                    }
                } else if (sender instanceof Player p && p.getTargetBlockExact(6) != null) {
                    door = p.getTargetBlockExact(6);
                } else {
                    msg(sender, "/friends checkhouse <id> [world x y z]  (or look at the door)", NamedTextColor.RED);
                    return true;
                }
                plugin.houses().report(sender, f, door);
            }
            case "arena" -> {
                Friend f = friendArg(sender, args);
                if (f == null) return true;
                org.bukkit.block.Block lode;
                if (args.length >= 6 && Bukkit.getWorld(args[2]) != null) {
                    try {
                        lode = Bukkit.getWorld(args[2]).getBlockAt(Integer.parseInt(args[3]), Integer.parseInt(args[4]),
                                Integer.parseInt(args[5]));
                    } catch (NumberFormatException ex) {
                        msg(sender, "Coordinates must be whole numbers.", NamedTextColor.RED);
                        return true;
                    }
                } else if (sender instanceof Player p && p.getTargetBlockExact(6) != null) {
                    lode = p.getTargetBlockExact(6);
                } else {
                    msg(sender, "/friends arena <id> [world x y z]  (or look at the lodestone)", NamedTextColor.RED);
                    return true;
                }
                plugin.bosses().adminAssign(sender, f, lode);
            }
            case "bosstest" -> {
                Friend f = friendArg(sender, args);
                if (f == null) return true;
                int phase = 1;
                try {
                    if (args.length >= 3) phase = Math.max(1, Math.min(3, Integer.parseInt(args[2])));
                } catch (NumberFormatException ignored) {
                }
                plugin.bosses().adminTest(sender, f, phase, args.length >= 4 ? args[3] : null);
            }
            case "boss" -> {
                String what = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "status";
                switch (what) {
                    case "stop" -> {
                        plugin.bosses().adminStop();
                        msg(sender, "Stopped all boss fights.", NamedTextColor.GREEN);
                    }
                    case "loot" -> plugin.bosses().adminLoot(sender, args.length >= 3 ? args[2].toLowerCase(Locale.ROOT) : "cooper");
                    case "move" -> {
                        if (args.length >= 4) plugin.bosses().adminMove(args[2].toLowerCase(Locale.ROOT), args[3]);
                    }
                    case "hit" -> {
                        if (args.length < 4) {
                            msg(sender, "/friends boss hit <id> <amount>", NamedTextColor.RED);
                            return true;
                        }
                        plugin.bosses().adminHit(args[2].toLowerCase(Locale.ROOT), Double.parseDouble(args[3]));
                    }
                    default -> msg(sender, plugin.bosses().adminStatus(), NamedTextColor.GRAY);
                }
            }
            case "enable", "disable" -> {
                boolean off = sub.equals("disable");
                plugin.vote().reset();
                if (plugin.isOff() == off) {
                    msg(sender, "FriendNPCs is already " + (off ? "off" : "on") + ".", NamedTextColor.GRAY);
                    return true;
                }
                plugin.setOff(off);
                Bukkit.broadcast(Component.text("FriendNPCs was switched " + (off ? "OFF" : "ON") + " by an admin.",
                        off ? NamedTextColor.RED : NamedTextColor.GREEN));
            }
            case "spawn" -> {
                Friend f = friendArg(sender, args);
                if (f == null) return true;
                Location home = plugin.data().home(f.id);
                if (home == null) {
                    msg(sender, f.name() + " has no home yet. Use /friends sethome " + f.id, NamedTextColor.RED);
                    return true;
                }
                f.spawn(home);
                msg(sender, "Spawned " + f.name() + ".", NamedTextColor.GREEN);
            }
            case "despawn" -> {
                Friend f = friendArg(sender, args);
                if (f == null) return true;
                f.despawn();
                msg(sender, "Despawned " + f.name() + ". They'll come back when their home chunk reloads, or use /friends spawn.", NamedTextColor.YELLOW);
            }
            case "give" -> give(sender, args);
            case "pokertest" -> {
                int hands = args.length >= 2 ? Integer.parseInt(args[1]) : 200;
                msg(sender, "Running " + hands + " bot-only cash game hands...", NamedTextColor.GRAY);
                CashTable.selfTest(plugin, plugin.friends().get("alex"), sender, hands);
            }
            case "calm" -> {
                Player t = args.length >= 2 ? Bukkit.getPlayerExact(args[1])
                        : sender instanceof Player self ? self : null;
                if (t == null) {
                    msg(sender, "/friends calm <player>", NamedTextColor.RED);
                    return true;
                }
                int n = plugin.retaliation().calm(t);
                msg(sender, "Everyone has forgiven " + t.getName() + ". Bad effects cleared"
                        + (n > 0 ? ", " + n + " summons sent home." : "."), NamedTextColor.GREEN);
                if (t != sender) t.sendMessage(Component.text("Everyone's calmed down. You're forgiven.", NamedTextColor.GREEN));
            }
            case "honey" -> {
                HoneyKeeper hk = plugin.honey();
                String what = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
                if (what.equals("remove")) {
                    hk.remove();
                    msg(sender, "The Honey Keeper is gone. He comes back the next time someone bottles a full hive.", NamedTextColor.YELLOW);
                } else if (what.equals("here") && sender instanceof Player self) {
                    hk.setHome(self.getLocation());
                    msg(sender, "The Honey Keeper lives here now.", NamedTextColor.GOLD);
                } else if (args.length >= 5 && Bukkit.getWorld(args[1]) != null) {
                    try {
                        hk.setHome(new Location(Bukkit.getWorld(args[1]), Double.parseDouble(args[2]), Double.parseDouble(args[3]),
                                Double.parseDouble(args[4]), args.length > 5 ? Float.parseFloat(args[5]) : 0f, 0f));
                        msg(sender, "The Honey Keeper lives there now.", NamedTextColor.GOLD);
                    } catch (NumberFormatException ex) {
                        msg(sender, "Coordinates must be numbers.", NamedTextColor.RED);
                    }
                } else {
                    msg(sender, hk.where(), NamedTextColor.GOLD);
                    msg(sender, "/friends honey here | <world x y z [yaw]> | remove", NamedTextColor.GRAY);
                }
            }
            case "tabletest" -> {
                Location at;
                if (args.length >= 5 && Bukkit.getWorld(args[1]) != null) {
                    try {
                        at = new Location(Bukkit.getWorld(args[1]), Double.parseDouble(args[2]), Double.parseDouble(args[3]),
                                Double.parseDouble(args[4]), args.length > 5 ? Float.parseFloat(args[5]) : 0f, 0f);
                    } catch (NumberFormatException ex) {
                        msg(sender, "Coordinates must be numbers.", NamedTextColor.RED);
                        return true;
                    }
                } else if (sender instanceof Player self) {
                    at = self.getLocation();
                } else {
                    msg(sender, "/friends tabletest [world x y z [yaw]]", NamedTextColor.RED);
                    return true;
                }
                CashTable.preview(plugin, plugin.friends().get("alex"), at);
                msg(sender, "Setting up the cash table for a 10-second preview.", NamedTextColor.YELLOW);
            }
            case "smitetest" -> {
                Friend f = friendArg(sender, args);
                if (f == null) return true;
                org.bukkit.entity.LivingEntity victim;
                if (args.length >= 6 && Bukkit.getWorld(args[2]) != null) {
                    Location at;
                    try {
                        at = new Location(Bukkit.getWorld(args[2]), Double.parseDouble(args[3]), Double.parseDouble(args[4]), Double.parseDouble(args[5]));
                    } catch (NumberFormatException ex) {
                        msg(sender, "Coordinates must be numbers.", NamedTextColor.RED);
                        return true;
                    }
                    victim = at.getWorld().spawn(at, org.bukkit.entity.Husk.class, h -> {
                        NpcBody.markOwned(h, "summon:fx:test");
                        h.setAI(false);
                        h.customName(Component.text("Test Dummy"));
                    });
                } else if (args.length >= 3 && Bukkit.getPlayerExact(args[2]) != null) {
                    victim = Bukkit.getPlayerExact(args[2]);
                } else if (sender instanceof Player self) {
                    victim = self;
                } else {
                    msg(sender, "/friends smitetest <id> [player | world x y z]", NamedTextColor.RED);
                    return true;
                }
                plugin.retaliation().execute(f, victim);
                msg(sender, "Running " + f.name() + "'s finisher on " + victim.getName() + ".", NamedTextColor.YELLOW);
            }
            case "intro" -> {
                Friend f = friendArg(sender, args);
                if (f == null) return true;
                Player p = sender instanceof Player pl ? pl : null;
                Location where = p != null ? p.getLocation() : null;
                if (args.length >= 6) {
                    World w = Bukkit.getWorld(args[2]);
                    if (w == null) {
                        msg(sender, "Unknown world " + args[2], NamedTextColor.RED);
                        return true;
                    }
                    where = new Location(w, Double.parseDouble(args[3]), Double.parseDouble(args[4]), Double.parseDouble(args[5]));
                }
                if (where == null) {
                    msg(sender, "From console/RCON: /friends intro <id> <world> <x> <y> <z>", NamedTextColor.RED);
                    return true;
                }
                msg(sender, plugin.intros().forceIntro(f.id, where, p), NamedTextColor.YELLOW);
            }
            case "reset" -> {
                Friend f = friendArg(sender, args);
                if (f == null) return true;
                plugin.intros().reset(f.id);
                msg(sender, f.name() + " is reset: their intro will happen again.", NamedTextColor.YELLOW);
            }
            case "reload" -> {
                plugin.reloadConfig();
                plugin.dialogue().reload();
                msg(sender, "FriendNPCs config and dialogue reloaded.", NamedTextColor.GREEN);
            }
            default -> help(sender);
        }
        return true;
    }

    private void status(CommandSender sender) {
        msg(sender, "--- Friends ---", NamedTextColor.LIGHT_PURPLE);
        for (Friend f : plugin.friends().all()) {
            Component line = Component.text(f.name() + ": ", NamedTextColor.WHITE);
            if (sender instanceof Player p) {
                int fr = plugin.data().friendship(p.getUniqueId(), f.id);
                line = line.append(Component.text("friendship " + fr + "/100  ", fr >= 60 ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
            }
            Location home = plugin.data().home(f.id);
            String where;
            if (!plugin.intros().movedIn(f.id)) {
                sender.sendMessage(Component.text("??? ", NamedTextColor.WHITE)
                        .append(Component.text(plugin.intros().hint(f.id).replace("???", "").trim(), NamedTextColor.GRAY)));
                continue;
            }
            if (home == null) where = "no home set";
            else if (f.isSpawned()) where = "around " + home.getBlockX() + ", " + home.getBlockY() + ", " + home.getBlockZ();
            else if (!f.canRespawnNow()) where = "knocked out (" + f.respawnInSeconds() + "s)";
            else where = "home at " + home.getBlockX() + ", " + home.getBlockY() + ", " + home.getBlockZ() + " (area not loaded)";
            sender.sendMessage(line.append(Component.text(where, NamedTextColor.GRAY)));
            if (sender instanceof Player p) {
                String h = hints(p, f);
                if (!h.isEmpty()) sender.sendMessage(Component.text("   " + h, NamedTextColor.DARK_GRAY));
            }
        }
        if (sender.hasPermission("friendnpcs.admin")) msg(sender, "/friends help for admin commands", NamedTextColor.DARK_GRAY);
    }

    /** What's next with a friend: house, car, boss. Vague until you're close enough to them. */
    private String hints(Player p, Friend f) {
        int fr = plugin.data().friendship(p.getUniqueId(), f.id);
        var cfg = plugin.getConfig();
        List<String> out = new ArrayList<>();
        String lives = plugin.houses() == null ? null : plugin.houses().livesWith(f.id);
        if (lives != null) out.add("lives in " + lives);
        else if (fr >= 20) out.add("wants a house (Lease: paper + bed + emerald block, right-click your door)");
        else out.add("house: ???");

        if (plugin.cars() != null && plugin.cars().has(f.id)) {
            String car = plugin.cars().carName(f.id);
            Items.Kind key = plugin.cars().keyOf(f.id);
            if (key != null && Friend.countItems(p.getInventory(), key) > 0) out.add("you have the keys to the " + car);
            else if (f.id.equals("alex") && fr >= 40) {
                out.add(car + ": beat him at High Stakes Poker in his casino (friendship " + cfg.getInt("poker.friendship-needed", 60)
                        + ", buy-in " + cfg.getInt("poker.buy-in-civic-keys", 3) + " Civic Keys + " + cfg.getInt("poker.buy-in-emeralds", 32)
                        + " emeralds). He's good.");
            } else if (fr >= 50) {
                out.add(car + ": friendship " + cfg.getInt("cars.friendship-needed", 90) + ", then give him "
                        + cfg.getInt("cars.tokens-needed", 6) + " of his tokens at once");
            } else out.add("car: ???");
        }

        String arena = plugin.bosses() == null ? null : plugin.bosses().arenaLine(f, p);
        int bossFr = cfg.getInt("bosses.friendship-needed", 75);
        if (arena != null) out.add("boss: " + arena);
        else if (fr >= bossFr) out.add("boss: Fight Contract (paper + netherite ingot + nether star), right-click a Lodestone in an arena");
        else if (fr >= 50) out.add("boss: ??? (needs " + bossFr + " friendship)");
        return String.join("  |  ", out);
    }

    private void help(CommandSender s) {
        msg(s, "/friends (or /friends hint) - friendship, hints and what's next with each friend", NamedTextColor.GRAY);
        msg(s, "/friends sethome <luke|alex|derek|cooper|landon> [world x y z yaw]", NamedTextColor.GRAY);
        msg(s, "/friends spawn|despawn <id>", NamedTextColor.GRAY);
        msg(s, "/friends calm [player] - forgive them, clear the friends' effects and summons", NamedTextColor.GRAY);
        msg(s, "/friends tabletest [world x y z [yaw]] - a 10-second preview of the cash game's table", NamedTextColor.GRAY);
        msg(s, "/friends honey [here | world x y z [yaw] | remove] - where the Honey Keeper lives, or move him", NamedTextColor.GRAY);
        msg(s, "/friends smitetest <id> [player | world x y z] - preview a friend's finisher (it kills!) or run it on a dummy", NamedTextColor.GRAY);
        msg(s, "/friends give <player> <item> [amount]  items: " + Arrays.stream(Items.Kind.values())
                .map(k -> k.name().toLowerCase(Locale.ROOT)).collect(Collectors.joining(", ")), NamedTextColor.GRAY);
        msg(s, "/friends intro <id> - play a friend's intro around you (cooper's spawns a real Wither!)", NamedTextColor.GRAY);
        msg(s, "/friends reset <id> - forget a friend so their intro happens again", NamedTextColor.GRAY);
        msg(s, "/friends setcar <id> [world x y z yaw] - park a friend's car here", NamedTextColor.GRAY);
        msg(s, "/friends checkhouse <id> [world x y z] - a friend's house checklist for a door", NamedTextColor.GRAY);
        msg(s, "/friends arena <id> [world x y z] - sign a friend to the arena at a lodestone (no checks)", NamedTextColor.GRAY);
        msg(s, "/friends bosstest <id> [phase] [move] - run a boss fight against a test dummy", NamedTextColor.GRAY);
        msg(s, "/friends boss [status|stop|hit <id> <amount>|move <id> <move>|loot <id>] - boss fight controls", NamedTextColor.GRAY);
        msg(s, "/friends reload", NamedTextColor.GRAY);
        msg(s, "/friends tips on|off|now - the little tips over your hotbar (anyone can use it)", NamedTextColor.GRAY);
        msg(s, "/friends vote off|on|status - everyone can vote the whole plugin off or back on", NamedTextColor.GRAY);
        msg(s, "/friends enable|disable - switch it without a vote", NamedTextColor.GRAY);
    }

    private Friend friendArg(CommandSender sender, String[] args) {
        Friend f = args.length > 1 ? plugin.friends().get(args[1]) : null;
        if (f == null) msg(sender, "Which friend? luke, alex, derek, cooper or landon", NamedTextColor.RED);
        return f;
    }

    private void setHome(CommandSender sender, String[] args) {
        Friend f = friendArg(sender, args);
        if (f == null) return;
        Location loc;
        if (args.length >= 6) {
            World w = Bukkit.getWorld(args[2]);
            if (w == null) {
                msg(sender, "Unknown world " + args[2], NamedTextColor.RED);
                return;
            }
            try {
                loc = new Location(w, Double.parseDouble(args[3]), Double.parseDouble(args[4]), Double.parseDouble(args[5]),
                        args.length > 6 ? Float.parseFloat(args[6]) : 0f, 0f);
            } catch (NumberFormatException ex) {
                msg(sender, "Coordinates must be numbers.", NamedTextColor.RED);
                return;
            }
        } else if (sender instanceof Player p) {
            loc = p.getLocation();
        } else {
            msg(sender, "From console/RCON: /friends sethome <id> <world> <x> <y> <z> [yaw]", NamedTextColor.RED);
            return;
        }
        plugin.data().setHome(f.id, loc);
        if (f.id.equals("landon")) plugin.data().set("landon.bf.world", null); // boyfriend sits to his right
        plugin.data().save();
        f.despawn();
        msg(sender, f.name() + "'s home set. They'll show up in a second.", NamedTextColor.GREEN);
    }

    private void tips(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || plugin.tips() == null) {
            msg(sender, "Tips are for players.", NamedTextColor.RED);
            return;
        }
        String what = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        switch (what) {
            case "off" -> {
                plugin.tips().setEnabled(p, false);
                msg(sender, "No more tips. /friends tips on brings them back.", NamedTextColor.GRAY);
            }
            case "on" -> {
                plugin.tips().setEnabled(p, true);
                msg(sender, "Tips are on. One shows up every so often over your hotbar.", NamedTextColor.GRAY);
            }
            case "now" -> plugin.tips().show(p);
            default -> msg(sender, "Tips are " + (plugin.tips().enabled(p) ? "on" : "off")
                    + ". /friends tips on|off, or /friends tips now for one right away.", NamedTextColor.GRAY);
        }
    }

    private void vote(CommandSender sender, String[] args) {
        String what = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "status";
        if (what.equals("status") || !(sender instanceof Player p)) {
            if (!what.equals("status")) msg(sender, "Only players can vote. Use /friends enable|disable.", NamedTextColor.RED);
            plugin.vote().status(sender);
            return;
        }
        switch (what) {
            case "off" -> plugin.vote().vote(p, true);
            case "on" -> plugin.vote().vote(p, false);
            default -> msg(sender, "/friends vote off|on|status", NamedTextColor.RED);
        }
    }

    /** args[0] is ignored (the subcommand or friend id); world x y z yaw follow. */
    private void setCar(CommandSender sender, String friend, String[] args) {
        Location loc;
        if (args.length >= 5) {
            World w = Bukkit.getWorld(args[1]);
            if (w == null) {
                msg(sender, "Unknown world " + args[1], NamedTextColor.RED);
                return;
            }
            try {
                loc = new Location(w, Double.parseDouble(args[2]), Double.parseDouble(args[3]), Double.parseDouble(args[4]),
                        args.length > 5 ? Float.parseFloat(args[5]) : 0f, 0f);
            } catch (NumberFormatException ex) {
                msg(sender, "Coordinates must be numbers.", NamedTextColor.RED);
                return;
            }
        } else if (sender instanceof Player p) {
            loc = p.getLocation();
        } else {
            msg(sender, "From console/RCON: /friends setcar <id> <world> <x> <y> <z> [yaw]", NamedTextColor.RED);
            return;
        }
        loc.setPitch(0f);
        plugin.cars().setParking(friend, loc);
        msg(sender, plugin.cars().carName(friend) + " is parked there now.", NamedTextColor.GREEN);
    }

    private void give(CommandSender sender, String[] args) {
        if (args.length < 3) {
            msg(sender, "/friends give <player> <item> [amount]", NamedTextColor.RED);
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        Items.Kind kind = Items.parse(args[2]);
        if (target == null || kind == null) {
            msg(sender, "Unknown player or item.", NamedTextColor.RED);
            return;
        }
        int amount = 1;
        if (args.length > 3) {
            try {
                amount = Integer.parseInt(args[3]);
            } catch (NumberFormatException ignored) {
            }
        }
        Friend.give(target, Items.create(kind, amount));
        msg(sender, "Gave " + target.getName() + " " + amount + " " + kind.name().toLowerCase(Locale.ROOT), NamedTextColor.GREEN);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 2 && args[0].equalsIgnoreCase("vote")) out.addAll(List.of("off", "on", "status"));
        else if (args.length == 2 && args[0].equalsIgnoreCase("tips")) out.addAll(List.of("off", "on", "now"));
        else if (!sender.hasPermission("friendnpcs.admin")) {
            if (args.length == 1) out.addAll(List.of("hint", "help", "vote", "tips"));
        } else if (args.length == 1) out.addAll(SUBS);
        else if (args.length == 2 && List.of("sethome", "spawn", "despawn", "intro", "reset", "setcar", "checkhouse", "arena", "bosstest", "smitetest").contains(args[0].toLowerCase(Locale.ROOT))) {
            for (Friend f : plugin.friends().all()) out.add(f.id);
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("give") || args[0].equalsIgnoreCase("calm"))) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("honey")) {
            out.addAll(List.of("here", "remove"));
            for (World w : Bukkit.getWorlds()) out.add(w.getName());
        } else if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            for (Items.Kind k : Items.Kind.values()) out.add(k.name().toLowerCase(Locale.ROOT));
        }
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
