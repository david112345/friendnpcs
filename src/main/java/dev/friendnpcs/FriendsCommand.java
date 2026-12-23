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

    /** /friends finisher [player] [who] [script] [ending] [when the ride comes] [die], in any order. Leave anything out and it's random. */
    private void finisher(CommandSender sender, String[] args) {
        java.util.Set<Player> victims = new java.util.LinkedHashSet<>();
        List<Friend> all = new ArrayList<>(plugin.friends().all());
        for (String id : List.of(HoneyKeeper.ID, JackedPig.ID)) {
            Friend f = friendOrHoneyArg(sender, new String[]{"finisher", id});
            if (f != null && !all.contains(f)) all.add(f);
        }
        Friend who = null;
        String script = null;
        FinisherEncore.Kind ending = null;
        Finishers.When when = null;
        boolean die = false;
        for (int i = 1; i < args.length; i++) {
            String a = args[i].toLowerCase(Locale.ROOT);
            String id = normalizeBossId(a);
            Friend f = all.stream().filter(x -> x.id.equalsIgnoreCase(id) || x.id.equalsIgnoreCase(a)).findFirst().orElse(null);
            Friend owner = all.stream().filter(x -> Finishers.variantsFor(x.id).contains(a)).findFirst().orElse(null);
            if (f != null) who = f;
            else if (owner != null) {
                script = a;
                who = owner;
            } else switch (a) {
                case "random" -> { }
                case "minigame" -> ending = FinisherEncore.Kind.OWN;
                case "rank" -> ending = FinisherEncore.Kind.RANK;
                case "noending" -> ending = FinisherEncore.Kind.NONE;
                case "ridefirst" -> when = Finishers.When.START;
                case "ridemiddle" -> when = Finishers.When.MIDDLE;
                case "noride" -> when = Finishers.When.NEVER;
                case "die" -> die = true;
                case "@a" -> victims.addAll(Bukkit.getOnlinePlayers());
                default -> {
                    // @name is for players called the same as a friend or one of the words above
                    Player v = Bukkit.getPlayerExact(a.startsWith("@") ? a.substring(1) : a);
                    if (v != null) {
                        victims.add(v);
                        break;
                    }
                    msg(sender, "Don't know \"" + args[i] + "\". Try /friends finisher derek mustang_launch minigame ridefirst (press tab, any order)", NamedTextColor.RED);
                    return;
                }
            }
        }
        if (who == null) who = all.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(all.size()));
        Finishers fin = plugin.retaliation().finishers();
        if (victims.isEmpty()) {
            if (!(sender instanceof Player self)) {
                msg(sender, "Say who: /friends finisher <player> [friend] [script]", NamedTextColor.RED);
                return;
            }
            victims.add(self);
        }
        for (Player p : victims) {
            boolean self = p == sender;
            String name = self ? "You" : p.getName(), are = self ? "You're" : name + " is";
            if (p.isDead() || !self && plugin.isBusy(p)) {
                msg(sender, are + (p.isDead() ? " dead right now." : " in a fight, a game or a finisher already."), NamedTextColor.YELLOW);
                continue;
            }
            String chosen;
            fin.forcedEncore = ending;
            fin.forcedWhen = when;
            fin.rehearsal = !die;
            try {
                chosen = plugin.retaliation().execute(who, p, script);
            } finally {
                fin.forcedEncore = null;
                fin.forcedWhen = null;
                fin.rehearsal = false;
            }
            if (chosen == null) msg(sender, are + " already in one.", NamedTextColor.YELLOW);
            else msg(sender, who.name() + ": " + chosen + (self ? "" : " on " + name) + (die ? self ? ". You asked for it." : ". This one's real." : ". " + name + " won't die."), NamedTextColor.YELLOW);
        }
    }

    private List<String> finisherWords(String[] args) {
        List<String> out = new ArrayList<>();
        String id = args.length > 2 ? normalizeBossId(args[1]) : "";
        List<String> ids = new ArrayList<>();
        for (Friend f : plugin.friends().all()) ids.add(f.id);
        ids.add(HoneyKeeper.ID);
        ids.add(JackedPig.ID);
        if (args.length == 2) {
            out.addAll(ids);
            for (String x : ids) out.addAll(Finishers.variantsFor(x));
            out.add("random");
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            if (args.length == 3 && ids.contains(id)) out.addAll(Finishers.variantsFor(id));
            out.addAll(List.of("minigame", "rank", "noending", "ridefirst", "ridemiddle", "noride", "die"));
            out.removeAll(List.of(args).subList(1, args.length - 1));
        }
        return out;
    }

    private static final List<String> SUBS = List.of("hint", "hints", "help", "guide", "example", "sethome", "spawn", "despawn", "give", "reload", "intro", "reset", "setcar", "checkhouse", "arena", "bosstest", "boss", "vote", "tips", "dialogue", "chatter", "enable", "disable", "calm", "pokertest", "lifetest", "helltest", "ghost", "finisher", "smitetest", "tabletest", "honey", "pig", "flee", "brawl", "restore", "progress");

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
        if ((sub.equals("chatter") || sub.equals("chat") || sub.equals("dialogue") || sub.equals("dialog")) && plugin.running()) {
            chatter(sender, args);
            return true;
        }
        if ((sub.equals("hint") || sub.equals("hints")) && args.length >= 2 && plugin.running()) {
            hintsToggle(sender, args);
            return true;
        }
        if (sub.equals("restore")) { // works while the plugin is voted off too
            if (sender.hasPermission("friendnpcs.admin")) plugin.deaths().command(sender, args);
            else msg(sender, "That one's for ops.", NamedTextColor.RED);
            return true;
        }
        if (!plugin.running() && !List.of("enable", "disable", "help").contains(sub)) {
            plugin.vote().status(sender);
            return true;
        }
        if (args.length == 0 || List.of("hint", "hints", "status").contains(sub)) {
            status(sender);
            return true;
        }
        if (sub.equals("guide") || sub.equals("book")) {
            if (!(sender instanceof Player p)) {
                msg(sender, "Only players can read The Book of Friends.", NamedTextColor.GRAY);
            } else if (!plugin.getConfig().getBoolean("guide-book", true)) {
                msg(sender, "The guide is switched off.", NamedTextColor.GRAY);
            } else {
                plugin.guide().open(p);
            }
            return true;
        }
        if (sub.equals("flee")) {
            if (!(sender instanceof Player p) || !plugin.bosses().flee(p)) msg(sender, "You're not in anyone's arena.", NamedTextColor.GRAY);
            return true;
        }
        if (sub.equals("progress")) {
            if (args.length > 1 && sender.hasPermission("friendnpcs.admin")) plugin.progress().admin(sender, args);
            else plugin.progress().show(sender);
            return true;
        }
        if (sub.equals("example")) {
            example(sender, args);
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
                Friend f = friendOrHoneyArg(sender, args);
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
                Friend f = friendOrHoneyArg(sender, args);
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
            case "brawl" -> {
                Friend f = friendOrHoneyArg(sender, args);
                if (f == null) return true;
                Player p = args.length >= 3 ? Bukkit.getPlayerExact(args[2]) : sender instanceof Player self ? self : null;
                if (p == null) msg(sender, "/friends brawl <id> [player]", NamedTextColor.RED);
                else if (!plugin.bosses().startBrawl(f, p)) msg(sender, "Can't right now (survival mode only, and they can't be busy).", NamedTextColor.RED);
            }
            case "bosstest" -> {
                Friend f = friendOrHoneyArg(sender, args);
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
                    case "loot" -> plugin.bosses().adminLoot(sender, normalizeBossId(args.length >= 3 ? args[2] : "cooper"));
                    case "move" -> {
                        if (args.length >= 4) plugin.bosses().adminMove(normalizeBossId(args[2]), args[3]);
                    }
                    case "hit" -> {
                        if (args.length < 4) {
                            msg(sender, "/friends boss hit <id> <amount>", NamedTextColor.RED);
                            return true;
                        }
                        plugin.bosses().adminHit(normalizeBossId(args[2]), Double.parseDouble(args[3]));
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
            case "lifetest" -> {
                int hands = 150;
                if (args.length >= 2) {
                    try {
                        hands = Math.max(1, Integer.parseInt(args[1]));
                    } catch (NumberFormatException ignored) {
                    }
                }
                msg(sender, "Running " + hands + " bot-only Bet Your Life (all-SOLVER) hands...", NamedTextColor.GRAY);
                CashTable.lifeSelfTest(plugin, plugin.friends().get("alex"), sender, hands);
            }
            case "helltest" -> {
                Player target = args.length >= 2 ? Bukkit.getPlayerExact(args[1])
                        : sender instanceof Player self ? self : null;
                if (target == null) {
                    msg(sender, "/friends helltest [player]", NamedTextColor.RED);
                    return true;
                }
                boolean started = LifeGame.start(plugin, target, plugin.friends().get("alex"), true);
                msg(sender, started ? "Sent " + target.getName() + " to Hell's Table."
                        : "Couldn't start Hell's Table (already in a game or preview).", started ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.RED);
            }
            case "ghost" -> {
                if (args.length < 2) {
                    msg(sender, "/friends ghost <player> [seconds|off]", NamedTextColor.RED);
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    msg(sender, "Player not online: " + args[1], NamedTextColor.RED);
                    return true;
                }
                if (plugin.ghost() == null) {
                    msg(sender, "Ghost curse isn't available.", NamedTextColor.RED);
                    return true;
                }
                if (args.length >= 3 && args[2].equalsIgnoreCase("off")) {
                    plugin.ghost().cure(target, true);
                    msg(sender, "Cured " + target.getName() + "'s ghost curse.", NamedTextColor.GREEN);
                } else {
                    long ms = plugin.ghost().defaultDurationMs();
                    if (args.length >= 3) {
                        try {
                            ms = Math.max(1L, Long.parseLong(args[2])) * 1000L;
                        } catch (NumberFormatException e) {
                            msg(sender, "/friends ghost <player> [seconds|off]", NamedTextColor.RED);
                            return true;
                        }
                    }
                    plugin.ghost().curse(target.getUniqueId(), ms);
                    msg(sender, "Turned " + target.getName() + " into a ghost for " + (ms / 1000L) + "s.", NamedTextColor.AQUA);
                }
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
            case "pig" -> {
                JackedPig jp = plugin.jackedPig();
                if (jp == null) {
                    msg(sender, "Jacked Pig isn't available.", NamedTextColor.RED);
                    return true;
                }
                String what = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
                if (what.equals("remove")) {
                    jp.remove();
                    msg(sender, "Jacked Pig despawned and home cleared.", NamedTextColor.YELLOW);
                } else if (what.equals("reset")) {
                    jp.reset();
                    msg(sender, "Jacked Pig reset: locked again until a rare piglet is bred.", NamedTextColor.YELLOW);
                } else if (what.equals("here") && sender instanceof Player self) {
                    jp.setHome(self.getLocation());
                    msg(sender, "Jacked Pig is unlocked and lives here now.", NamedTextColor.LIGHT_PURPLE);
                } else if (what.equals("spawn")) {
                    Player target = args.length >= 3 ? Bukkit.getPlayerExact(args[2])
                            : sender instanceof Player self ? self : null;
                    if (target == null) {
                        msg(sender, "/friends pig spawn <player>", NamedTextColor.RED);
                        return true;
                    }
                    jp.spawnWild(target.getLocation().add(3, 0, 0), target);
                    msg(sender, "Mutating a wild Jacked Pig near " + target.getName() + ".", NamedTextColor.LIGHT_PURPLE);
                } else if (what.equals("fight")) {
                    Location at;
                    if (args.length >= 6 && Bukkit.getWorld(args[2]) != null) {
                        try {
                            at = new Location(Bukkit.getWorld(args[2]), Double.parseDouble(args[3]),
                                    Double.parseDouble(args[4]), Double.parseDouble(args[5]));
                        } catch (NumberFormatException ex) {
                            msg(sender, "Coordinates must be numbers.", NamedTextColor.RED);
                            return true;
                        }
                    } else if (sender instanceof Player self) {
                        at = self.getLocation();
                    } else {
                        msg(sender, "/friends pig fight [world x y z]", NamedTextColor.RED);
                        return true;
                    }
                    boolean ok = plugin.bosses().startWildPig(at, sender instanceof Player self ? self : null);
                    msg(sender, ok ? "Started wild Jacked Pig fight." : "Couldn't start (already fighting?).",
                            ok ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.RED);
                } else if (what.equals("pct")) {
                    Player target = args.length >= 3 ? Bukkit.getPlayerExact(args[2])
                            : sender instanceof Player self ? self : null;
                    if (target == null) {
                        msg(sender, "/friends pig pct <player>", NamedTextColor.RED);
                        return true;
                    }
                    plugin.steroids().visitPctDemon(target);
                    msg(sender, "Summoned the PCT Demon for " + target.getName() + ".", NamedTextColor.LIGHT_PURPLE);
                } else if (what.equals("clear")) {
                    Player target = args.length >= 3 ? Bukkit.getPlayerExact(args[2])
                            : sender instanceof Player self ? self : null;
                    if (target == null) {
                        msg(sender, "/friends pig clear <player>", NamedTextColor.RED);
                        return true;
                    }
                    plugin.steroids().clear(target);
                    msg(sender, "Cleared steroid cycle and PCT crash for " + target.getName() + ".", NamedTextColor.GREEN);
                } else if (args.length >= 5 && Bukkit.getWorld(args[1]) != null) {
                    try {
                        jp.setHome(new Location(Bukkit.getWorld(args[1]), Double.parseDouble(args[2]), Double.parseDouble(args[3]),
                                Double.parseDouble(args[4]), args.length > 5 ? Float.parseFloat(args[5]) : 0f, 0f));
                        msg(sender, "Jacked Pig is unlocked and lives there now.", NamedTextColor.LIGHT_PURPLE);
                    } catch (NumberFormatException ex) {
                        msg(sender, "Coordinates must be numbers.", NamedTextColor.RED);
                    }
                } else {
                    msg(sender, jp.where(), NamedTextColor.LIGHT_PURPLE);
                    msg(sender, "/friends pig here | <world x y z [yaw]> | spawn [player] | fight [world x y z] | pct <player> | clear <player> | remove | reset", NamedTextColor.GRAY);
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
            case "finisher" -> finisher(sender, args);
            case "smitetest" -> {
                Friend f = friendOrHoneyArg(sender, args);
                if (f == null) return true;
                String variant = null;
                int idx = 2;
                if (args.length >= 3 && Finishers.variantsFor(f.id).contains(args[2].toLowerCase(Locale.ROOT))) {
                    variant = args[2].toLowerCase(Locale.ROOT);
                    idx = 3;
                }
                org.bukkit.entity.LivingEntity victim;
                if (args.length >= idx + 4 && Bukkit.getWorld(args[idx]) != null) {
                    Location at;
                    try {
                        at = new Location(Bukkit.getWorld(args[idx]), Double.parseDouble(args[idx + 1]),
                                Double.parseDouble(args[idx + 2]), Double.parseDouble(args[idx + 3]));
                    } catch (NumberFormatException ex) {
                        msg(sender, "Coordinates must be numbers.", NamedTextColor.RED);
                        return true;
                    }
                    victim = at.getWorld().spawn(at, org.bukkit.entity.Husk.class, h -> {
                        NpcBody.markOwned(h, "summon:fx:test");
                        h.setAI(false);
                        h.customName(Component.text("Test Dummy"));
                    });
                } else if (args.length >= idx + 1 && Bukkit.getPlayerExact(args[idx]) != null) {
                    victim = Bukkit.getPlayerExact(args[idx]);
                } else if (sender instanceof Player self && (args.length <= idx || List.of("own", "none", "rank").contains(args[idx].toLowerCase(Locale.ROOT)))) {
                    victim = self;
                } else {
                    if (args.length > idx) msg(sender, "No player, world or variant called \"" + args[idx] + "\".", NamedTextColor.RED);
                    msg(sender, "/friends smitetest <id> [variant] [player | world x y z]  (variants: "
                            + String.join(", ", Finishers.variantsFor(f.id)) + ")", NamedTextColor.RED);
                    return true;
                }
                // last word own|none|rank picks the ending
                try {
                    plugin.retaliation().finishers().forcedEncore = FinisherEncore.Kind.valueOf(args[args.length - 1].toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ignored) {
                    // whatever comes up
                }
                plugin.retaliation().finishers().forcedRide = true;
                String chosen = plugin.retaliation().execute(f, victim, variant);
                plugin.retaliation().finishers().forcedEncore = null;
                plugin.retaliation().finishers().forcedRide = false;
                if (chosen == null) {
                    msg(sender, victim.getName() + " is already in a finisher.", NamedTextColor.YELLOW);
                } else {
                    msg(sender, "Running " + f.name() + "'s finisher (" + chosen + ") on " + victim.getName() + ".", NamedTextColor.YELLOW);
                }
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
        boolean showHints = sender instanceof Player sp ? Friend.hintsOn(sp) : Friend.hintsGlobalOn();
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
                if (showHints) {
                    sender.sendMessage(Component.text("??? ", NamedTextColor.WHITE)
                            .append(Component.text(plugin.intros().hint(f.id).replace("???", "").trim(), NamedTextColor.GRAY)));
                } else {
                    sender.sendMessage(Component.text("??? ", NamedTextColor.WHITE)
                            .append(Component.text("undiscovered", NamedTextColor.DARK_GRAY)));
                }
                continue;
            }
            if (home == null) where = "no home set";
            else if (f.isSpawned()) where = "around " + home.getBlockX() + ", " + home.getBlockY() + ", " + home.getBlockZ();
            else if (!f.canRespawnNow()) where = "knocked out (" + f.respawnInSeconds() + "s)";
            else where = "home at " + home.getBlockX() + ", " + home.getBlockY() + ", " + home.getBlockZ() + " (area not loaded)";
            sender.sendMessage(line.append(Component.text(where, NamedTextColor.GRAY)));
            if (showHints && sender instanceof Player p) {
                String h = hints(p, f);
                if (!h.isEmpty()) sender.sendMessage(Component.text("   " + h, NamedTextColor.DARK_GRAY));
            }
        }
        if (plugin.honey() != null && plugin.honey().enabled()) {
            Location hHome = plugin.honey().home();
            if (hHome == null) {
                sender.sendMessage(Component.text("??? ", NamedTextColor.WHITE)
                        .append(Component.text(showHints ? "open a full beehive" : "undiscovered",
                                showHints ? NamedTextColor.GRAY : NamedTextColor.DARK_GRAY)));
            } else {
                Friend hk = plugin.honey().identity();
                Component line = Component.text(hk.name() + ": ", NamedTextColor.GOLD);
                if (sender instanceof Player p) {
                    int fr = plugin.honey().friendship(p);
                    line = line.append(Component.text("friendship " + fr + "/100  ", fr >= 60 ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
                }
                String where;
                if (hk.isSpawned()) where = "around " + hHome.getBlockX() + ", " + hHome.getBlockY() + ", " + hHome.getBlockZ();
                else if (!hk.canRespawnNow()) where = "knocked out (" + hk.respawnInSeconds() + "s)";
                else where = "home at " + hHome.getBlockX() + ", " + hHome.getBlockY() + ", " + hHome.getBlockZ() + " (area not loaded)";
                sender.sendMessage(line.append(Component.text(where, NamedTextColor.GRAY)));
                if (showHints && sender instanceof Player p) {
                    String h = honeyHints(p, hk);
                    if (!h.isEmpty()) sender.sendMessage(Component.text("   " + h, NamedTextColor.DARK_GRAY));
                }
            }
        }
        if (plugin.jackedPig() != null && plugin.jackedPig().enabled()) {
            JackedPig pig = plugin.jackedPig();
            if (!pig.unlocked()) {
                sender.sendMessage(Component.text("??? ", NamedTextColor.WHITE)
                        .append(Component.text(showHints ? "breed pigs \u2014 one in a hundred is built different" : "undiscovered",
                                showHints ? NamedTextColor.GRAY : NamedTextColor.DARK_GRAY)));
            } else {
                Location pHome = pig.home();
                Friend jp = pig.identity();
                Component line = Component.text(jp.name() + ": ", NamedTextColor.LIGHT_PURPLE);
                if (sender instanceof Player p) {
                    int fr = pig.friendship(p);
                    line = line.append(Component.text("friendship " + fr + "/100  ", fr >= 60 ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
                }
                String where;
                if (pHome == null) where = "no home set";
                else if (jp.isSpawned()) where = "around " + pHome.getBlockX() + ", " + pHome.getBlockY() + ", " + pHome.getBlockZ();
                else if (!jp.canRespawnNow()) where = "knocked out (" + jp.respawnInSeconds() + "s)";
                else where = "home at " + pHome.getBlockX() + ", " + pHome.getBlockY() + ", " + pHome.getBlockZ() + " (area not loaded)";
                sender.sendMessage(line.append(Component.text(where, NamedTextColor.GRAY)));
                if (showHints && sender instanceof Player p) {
                    String h = pigHints(p, jp);
                    if (!h.isEmpty()) sender.sendMessage(Component.text("   " + h, NamedTextColor.DARK_GRAY));
                }
            }
        }
        if (!showHints) msg(sender, "Hints are off. /friends hints on brings them back.", NamedTextColor.DARK_GRAY);
        else if (sender instanceof Player) msg(sender, "/friends hints off hides hints and hotbar tips.", NamedTextColor.DARK_GRAY);
        if (sender.hasPermission("friendnpcs.admin")) msg(sender, "/friends help for admin commands", NamedTextColor.DARK_GRAY);
    }

    private String pigHints(Player p, Friend jp) {
        int fr = plugin.jackedPig().friendship(p);
        var cfg = plugin.getConfig();
        List<String> out = new ArrayList<>();
        String lives = plugin.houses() == null ? null : plugin.houses().livesWith(JackedPig.ID);
        if (lives != null) out.add("lives in " + lives);
        else if (fr >= 20) out.add("wants a gym (/friends example jackedpig)");
        else out.add("house: ???");
        String arena = plugin.bosses() == null ? null : plugin.bosses().arenaLine(jp, p);
        int bossFr = cfg.getInt("bosses.friendship-needed", 75);
        int ironNeed = plugin.bosses() == null ? cfg.getInt("bosses.pig-iron-blocks-to-fight", 8) : plugin.bosses().pigIronBlocksNeeded();
        if (arena != null) out.add("boss: " + arena);
        else if (fr >= bossFr) out.add("boss: Fight Contract on a Lodestone in an Iron Ring (" + ironNeed + " iron blocks)");
        else if (fr >= 50) out.add("boss: ??? (needs " + bossFr + " friendship)");
        return String.join("  |  ", out);
    }

    private String honeyHints(Player p, Friend hk) {
        int fr = plugin.honey().friendship(p);
        var cfg = plugin.getConfig();
        List<String> out = new ArrayList<>();
        String lives = plugin.houses() == null ? null : plugin.houses().livesWith(HoneyKeeper.ID);
        if (lives != null) out.add("lives in " + lives);
        else if (fr >= 20) out.add("wants a house (/friends example honeykeeper)");
        else out.add("house: ???");
        String arena = plugin.bosses() == null ? null : plugin.bosses().arenaLine(hk, p);
        int bossFr = cfg.getInt("bosses.friendship-needed", 75);
        int honeyNeed = plugin.bosses() == null ? cfg.getInt("bosses.honey-blocks-to-fight", 16) : plugin.bosses().honeyBlocksNeeded();
        if (arena != null) out.add("boss: " + arena);
        else if (fr >= bossFr) out.add("boss: Fight Contract on a Lodestone in an apiary arena (" + honeyNeed + " honey blocks)");
        else if (fr >= 50) out.add("boss: ??? (needs " + bossFr + " friendship)");
        return String.join("  |  ", out);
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

    private void example(CommandSender sender, String[] args) {
        if (args.length < 2) {
            msg(sender, "/friends example <luke|alex|derek|cooper|landon|honeykeeper|jackedpig>"
                    + (sender.hasPermission("friendnpcs.admin") ? " | verify" : ""), NamedTextColor.GRAY);
            return;
        }
        String target = args[1].toLowerCase(Locale.ROOT);
        if (target.equals("verify")) {
            if (!sender.hasPermission("friendnpcs.admin")) {
                msg(sender, "That one's for ops.", NamedTextColor.RED);
                return;
            }
            World w = sender instanceof Player p ? p.getWorld() : null;
            String report = HousePreview.verifyAll(plugin, w);
            for (String line : report.split("\n")) {
                msg(sender, line, line.contains("FAIL") ? NamedTextColor.RED : NamedTextColor.GREEN);
            }
            return;
        }
        if (!(sender instanceof Player p)) {
            msg(sender, "Only players can preview an example house (ops can run /friends example verify).", NamedTextColor.RED);
            return;
        }
        String norm = HousePreview.normalizeId(target);
        if (norm == null) {
            msg(sender, "Which friend? luke, alex, derek, cooper, landon, honeykeeper or jackedpig", NamedTextColor.RED);
            return;
        }
        String name = norm.equals(HoneyKeeper.ID) && plugin.honey() != null
                ? plugin.honey().identity().name()
                : norm.equals(JackedPig.ID) && plugin.jackedPig() != null
                ? plugin.jackedPig().name()
                : plugin.friends().get(norm) != null ? plugin.friends().get(norm).name() : norm;
        HousePreview.start(plugin, p, norm, name);
    }

    private void help(CommandSender s) {
        msg(s, "/friends (or /friends hint) - friendship, hints and what's next with each friend", NamedTextColor.GRAY);
        msg(s, "/friends hints [off|on|status] - toggle hints, join nudges, Discord pings and hotbar tips (ops: all on|off)", NamedTextColor.GRAY);
        msg(s, "/guide (or /friends guide, or sneak + F) - read The Book of Friends", NamedTextColor.GRAY);
        msg(s, "/friends dialogue [off|on|status] - toggle non-player-initiated NPC dialogue (alias: chatter; off by default; ops: all on|off)", NamedTextColor.GRAY);
        msg(s, "/friends example <luke|alex|derek|cooper|landon|honeykeeper|jackedpig> - preview an example house in the sky", NamedTextColor.GRAY);
        msg(s, "/friends sethome <luke|alex|derek|cooper|landon> [world x y z yaw]", NamedTextColor.GRAY);
        msg(s, "/friends spawn|despawn <id>", NamedTextColor.GRAY);
        msg(s, "/friends calm [player] - forgive them, clear the friends' effects and summons", NamedTextColor.GRAY);
        msg(s, "/friends tabletest [world x y z [yaw]] - a 10-second preview of the cash game's table", NamedTextColor.GRAY);
        msg(s, "/friends lifetest [hands] - bot-only Bet Your Life (all-SOLVER) self-test", NamedTextColor.GRAY);
        msg(s, "/friends helltest [player] - launch Bet Your Life in Hell (forces even in creative)", NamedTextColor.GRAY);
        msg(s, "/friends ghost <player> [seconds|off] - apply or cure the ghost curse", NamedTextColor.GRAY);
        msg(s, "/friends honey [here | world x y z [yaw] | remove] - where the Honey Keeper lives, or move him", NamedTextColor.GRAY);
        msg(s, "/friends pig [here | world x y z | spawn [player] | fight [world x y z] | pct <player> | clear <player> | remove | reset]", NamedTextColor.GRAY);
        msg(s, "/friends finisher [player] [friend] [script] [minigame|rank|noending] [ridefirst|ridemiddle|noride] [die] - put yourself or anyone in any finisher. Nobody dies unless you add die", NamedTextColor.GRAY);
        msg(s, "/friends smitetest <id> [variant] [player | world x y z] - preview one of an NPC's 3 finishers (it kills!) or run it on a dummy", NamedTextColor.GRAY);
        msg(s, "/friends give <player> <item> [amount]  items: " + Arrays.stream(Items.Kind.values())
                .map(k -> k.name().toLowerCase(Locale.ROOT)).collect(Collectors.joining(", ")), NamedTextColor.GRAY);
        msg(s, "/friends intro <id> - play a friend's intro around you (cooper's spawns a real Wither!)", NamedTextColor.GRAY);
        msg(s, "/friends reset <id> - forget a friend so their intro happens again", NamedTextColor.GRAY);
        msg(s, "/friends setcar <id> [world x y z yaw] - park a friend's car here", NamedTextColor.GRAY);
        msg(s, "/friends checkhouse <id|honeykeeper|jackedpig> [world x y z] - a house checklist for a door", NamedTextColor.GRAY);
        msg(s, "/friends example verify - build, scan and undo all 7 example houses", NamedTextColor.GRAY);
        msg(s, "/friends arena <id|honeykeeper|jackedpig> [world x y z] - sign to the arena at a lodestone (no checks)", NamedTextColor.GRAY);
        msg(s, "/friends bosstest <id|honeykeeper|jackedpig> [phase] [move] - run a boss fight against a test dummy", NamedTextColor.GRAY);
        msg(s, "/friends boss [status|stop|hit <id> <amount>|move <id> <move>|loot <id>] - boss fight controls", NamedTextColor.GRAY);
        msg(s, "/friends brawl <id> [player] - start a fight in their sky arena right now", NamedTextColor.GRAY);
        msg(s, "/friends flee - leave a fight in a friend's sky arena (anyone can use it)", NamedTextColor.GRAY);
        msg(s, "/friends restore <player> [number] [view] - give back what someone had when they died", NamedTextColor.GRAY);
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

    private Friend friendOrHoneyArg(CommandSender sender, String[] args) {
        if (args.length > 1) {
            String raw = args[1].toLowerCase(Locale.ROOT);
            if ((raw.equals("honeykeeper") || raw.equals("honey")) && plugin.honey() != null) {
                return plugin.honey().identity();
            }
            if ((raw.equals("jackedpig") || raw.equals("pig") || raw.equals("jacked")) && plugin.jackedPig() != null) {
                return plugin.jackedPig().identity();
            }
            Friend f = plugin.friends().get(raw);
            if (f != null) return f;
        }
        msg(sender, "Which friend? luke, alex, derek, cooper, landon, honeykeeper or jackedpig", NamedTextColor.RED);
        return null;
    }

    private static String normalizeBossId(String raw) {
        String s = raw.toLowerCase(Locale.ROOT);
        if (s.equals("honey")) return HoneyKeeper.ID;
        if (s.equals("pig") || s.equals("jacked")) return JackedPig.ID;
        return s;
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
                String note = Friend.hintsOn(p) ? "" : " (Note: hints are currently off — run /friends hints on to see tips.)";
                msg(sender, "Tips are on. One shows up every so often over your hotbar." + note, NamedTextColor.GRAY);
            }
            case "now" -> plugin.tips().show(p);
            default -> msg(sender, "Tips are " + (plugin.tips().enabled(p) ? "on" : "off")
                    + ". /friends tips on|off, or /friends tips now for one right away.", NamedTextColor.GRAY);
        }
    }

    private void hintsToggle(CommandSender sender, String[] args) {
        String first = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (first.equals("all") || first.equals("global")) {
            if (!sender.hasPermission("friendnpcs.admin")) {
                msg(sender, "That one's for ops. Use /friends hints off|on for yourself.", NamedTextColor.RED);
                return;
            }
            String mode = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
            switch (mode) {
                case "off" -> {
                    Friend.setHintsGlobal(false);
                    msg(sender, "Hints are now OFF server-wide (join nudges, Discord pings, hotbar tips, milestone hints, /friends spoilers).", NamedTextColor.GREEN);
                }
                case "on" -> {
                    Friend.setHintsGlobal(true);
                    msg(sender, "Hints are now ON server-wide.", NamedTextColor.GREEN);
                }
                default -> msg(sender, "Hints are " + (Friend.hintsGlobalOn() ? "on" : "off")
                        + " server-wide. /friends hints all on|off", NamedTextColor.GRAY);
            }
            return;
        }
        if (!(sender instanceof Player p)) {
            msg(sender, "Hints are " + (Friend.hintsGlobalOn() ? "on" : "off")
                    + " server-wide. /friends hints all on|off", NamedTextColor.GRAY);
            return;
        }
        switch (first) {
            case "off" -> {
                Friend.setHints(p, false);
                msg(sender, "Hints are off for you (join nudges, Discord pings, hotbar tips, milestone hints, and /friends spoilers). /friends hints on brings them back.", NamedTextColor.GRAY);
            }
            case "on" -> {
                Friend.setHints(p, true);
                msg(sender, "Hints are on for you.", NamedTextColor.GRAY);
            }
            default -> {
                boolean global = Friend.hintsGlobalOn();
                boolean mine = Friend.hintsOn(p);
                msg(sender, "Hints are " + (mine ? "on" : "off") + " for you (server default: "
                        + (global ? "on" : "off") + "). /friends hints on|off"
                        + (sender.hasPermission("friendnpcs.admin") ? " | all on|off" : ""), NamedTextColor.GRAY);
            }
        }
    }

    private void chatter(CommandSender sender, String[] args) {
        String first = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (first.equals("all") || first.equals("global")) {
            if (!sender.hasPermission("friendnpcs.admin")) {
                msg(sender, "That one's for ops. Use /friends dialogue off|on for yourself.", NamedTextColor.RED);
                return;
            }
            String mode = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
            switch (mode) {
                case "off" -> {
                    Friend.setAmbientChatterGlobal(false);
                    msg(sender, "Non-player-initiated NPC dialogue is now OFF server-wide.", NamedTextColor.GREEN);
                }
                case "on" -> {
                    Friend.setAmbientChatterGlobal(true);
                    msg(sender, "Non-player-initiated NPC dialogue is now ON server-wide.", NamedTextColor.GREEN);
                }
                default -> msg(sender, "Non-player-initiated NPC dialogue is " + (Friend.ambientChatterGlobalOn() ? "on" : "off")
                        + " server-wide (off by default). /friends dialogue all on|off", NamedTextColor.GRAY);
            }
            return;
        }
        if (!(sender instanceof Player p)) {
            msg(sender, "Non-player-initiated NPC dialogue is " + (Friend.ambientChatterGlobalOn() ? "on" : "off")
                    + " server-wide (off by default). /friends dialogue all on|off", NamedTextColor.GRAY);
            return;
        }
        switch (first) {
            case "off" -> {
                Friend.setAmbientChatter(p, false);
                msg(sender, "Non-player-initiated NPC dialogue is off for you. You'll still see replies when you talk to them. /friends dialogue on brings it back.", NamedTextColor.GRAY);
            }
            case "on" -> {
                Friend.setAmbientChatter(p, true);
                msg(sender, "Non-player-initiated NPC dialogue is on for you. /friends dialogue off silences it again.", NamedTextColor.GRAY);
            }
            default -> {
                boolean global = Friend.ambientChatterGlobalOn();
                boolean mine = Friend.ambientChatterOn(p);
                msg(sender, "Non-player-initiated NPC dialogue is " + (mine ? "on" : "off") + " for you (server default: "
                        + (global ? "on" : "off") + "). /friends dialogue on|off"
                        + (sender.hasPermission("friendnpcs.admin") ? " | all on|off" : ""), NamedTextColor.GRAY);
            }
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
        else if (args.length == 2 && (args[0].equalsIgnoreCase("chatter") || args[0].equalsIgnoreCase("chat")
                || args[0].equalsIgnoreCase("dialogue") || args[0].equalsIgnoreCase("dialog")
                || args[0].equalsIgnoreCase("hint") || args[0].equalsIgnoreCase("hints"))) {
            out.addAll(List.of("off", "on", "status"));
            if (sender.hasPermission("friendnpcs.admin")) out.add("all");
        } else if (args.length == 3 && (args[0].equalsIgnoreCase("chatter") || args[0].equalsIgnoreCase("chat")
                || args[0].equalsIgnoreCase("dialogue") || args[0].equalsIgnoreCase("dialog")
                || args[0].equalsIgnoreCase("hint") || args[0].equalsIgnoreCase("hints"))
                && (args[1].equalsIgnoreCase("all") || args[1].equalsIgnoreCase("global"))
                && sender.hasPermission("friendnpcs.admin")) {
            out.addAll(List.of("on", "off"));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("example")) {
            for (Friend f : plugin.friends().all()) out.add(f.id);
            out.add(HoneyKeeper.ID);
            out.add(JackedPig.ID);
            if (sender.hasPermission("friendnpcs.admin")) out.add("verify");
        } else if (!sender.hasPermission("friendnpcs.admin")) {
            if (args.length == 1) out.addAll(List.of("progress", "hint", "hints", "help", "guide", "example", "vote", "tips", "dialogue", "chatter", "flee"));
        } else if (args.length == 1) out.addAll(SUBS);
        else if (args.length == 2 && args[0].equalsIgnoreCase("progress")) out.addAll(List.of("beat", "forget", "gear"));
        else if (args.length == 3 && args[0].equalsIgnoreCase("progress") && !args[1].equalsIgnoreCase("gear")) {
            for (Friend f : plugin.friends().all()) out.add(f.id);
            out.add(HoneyKeeper.ID);
            out.add(JackedPig.ID);
        }
        else if (args[0].equalsIgnoreCase("finisher")) out.addAll(finisherWords(args));
        else if (args.length == 2 && List.of("sethome", "spawn", "despawn", "intro", "reset", "setcar").contains(args[0].toLowerCase(Locale.ROOT))) {
            for (Friend f : plugin.friends().all()) out.add(f.id);
        } else if (args.length == 2 && List.of("checkhouse", "arena", "bosstest", "smitetest", "brawl").contains(args[0].toLowerCase(Locale.ROOT))) {
            for (Friend f : plugin.friends().all()) out.add(f.id);
            out.add(HoneyKeeper.ID);
            out.add(JackedPig.ID);
        } else if (args.length == 2 && List.of("give", "calm", "helltest", "ghost").contains(args[0].toLowerCase(Locale.ROOT))) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("restore")) {
            out.addAll(plugin.deaths().names());
        } else if (args.length == 3 && args[0].equalsIgnoreCase("restore")) {
            out.addAll(List.of("1", "2", "3"));
        } else if (args.length == 4 && args[0].equalsIgnoreCase("restore")) {
            out.addAll(List.of("view", "again"));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("brawl")) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("honey")) {
            out.addAll(List.of("here", "remove"));
            for (World w : Bukkit.getWorlds()) out.add(w.getName());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("pig")) {
            out.addAll(List.of("here", "remove", "reset", "spawn", "fight", "pct", "clear"));
            for (World w : Bukkit.getWorlds()) out.add(w.getName());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("boss")) {
            out.addAll(List.of("status", "stop", "hit", "move", "loot"));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("smitetest")) {
            out.addAll(Finishers.variantsFor(normalizeBossId(args[1])));
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            for (World w : Bukkit.getWorlds()) out.add(w.getName());
        } else if (args.length == 4 && args[0].equalsIgnoreCase("smitetest")
                && Finishers.variantsFor(normalizeBossId(args[1])).contains(args[2].toLowerCase(Locale.ROOT))) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            for (World w : Bukkit.getWorlds()) out.add(w.getName());
        } else if (args.length == 3 && args[0].equalsIgnoreCase("pig")
                && List.of("spawn", "pct", "clear").contains(args[1].toLowerCase(Locale.ROOT))) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            for (Items.Kind k : Items.Kind.values()) out.add(k.name().toLowerCase(Locale.ROOT));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("ghost")) {
            out.addAll(List.of("off", "60", "1200"));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("boss")
                && List.of("hit", "move", "loot").contains(args[1].toLowerCase(Locale.ROOT))) {
            for (Friend f : plugin.friends().all()) out.add(f.id);
            out.add(HoneyKeeper.ID);
            out.add(JackedPig.ID);
        }
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
