package dev.friendnpcs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Ghost curse from losing Bet Your Life: you keep your inventory, but become a translucent
 * spectral ghost for a full Minecraft day (20 real minutes by default). Every NPC is terrified
 * of you, flees or turns away, and refuses to talk, trade, play poker, lease houses, or fight.
 */
public final class GhostCurse implements Listener {

    private static final String TEAM_NAME = "friendnpcs_ghost";
    private static final Color WISP_COLOR = Color.fromRGB(0xB8F3FF);

    private final FriendNPCsPlugin plugin;
    private final Map<String, Long> chatCooldown = new HashMap<>();
    private long tickCount;

    GhostCurse(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isGhost(Player p) {
        return p != null && isGhost(p.getUniqueId());
    }

    public boolean isGhost(UUID id) {
        return remainingMs(id) > 0;
    }

    public long remainingSeconds(UUID id) {
        long ms = remainingMs(id);
        return ms <= 0 ? 0 : (ms + 999L) / 1000L;
    }

    private long remainingMs(UUID id) {
        if (id == null || plugin.data() == null) return 0;
        long until = plugin.data().getLong("ghost." + id + ".until", 0L);
        return Math.max(0L, until - System.currentTimeMillis());
    }

    public long defaultDurationMs() {
        double minutes = plugin.getConfig().getDouble("poker.life.ghost-minutes", 20.0);
        return Math.max(10_000L, Math.round(minutes * 60_000.0));
    }

    public void curse(Player p) {
        if (p == null) return;
        curse(p.getUniqueId(), defaultDurationMs());
    }

    public void curse(UUID id, long durationMs) {
        long until = System.currentTimeMillis() + Math.max(1000L, durationMs);
        plugin.data().set("ghost." + id + ".until", until);
        plugin.data().save();
        Player p = Bukkit.getPlayer(id);
        if (p != null && p.isOnline()) {
            applyVisuals(p);
            announceCurse(p);
        }
    }

    public void cure(Player p, boolean announce) {
        if (p == null) return;
        UUID id = p.getUniqueId();
        boolean wasCursed = plugin.data().getLong("ghost." + id + ".until", 0L) > 0L;
        plugin.data().set("ghost." + id + ".until", null);
        plugin.data().save();
        removeFromTeam(p);
        if (p.isOnline()) {
            p.removePotionEffect(PotionEffectType.INVISIBILITY);
            p.removePotionEffect(PotionEffectType.GLOWING);
            if (announce && wasCursed) {
                p.sendMessage(Component.text("Warmth returns to your bones; the pale veil lifts.", NamedTextColor.GREEN));
                p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.7f, 1.3f);
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.4f);
            }
        }
    }

    private void announceCurse(Player p) {
        Location l = p.getLocation();
        p.getWorld().spawnParticle(Particle.SOUL, l.clone().add(0, 1.0, 0), 35, 0.5, 0.8, 0.5, 0.04);
        p.playSound(l, Sound.ENTITY_GHAST_WARN, 0.9f, 0.8f);
        p.playSound(l, Sound.ENTITY_VEX_AMBIENT, 0.9f, 0.7f);
        p.playSound(l, Sound.BLOCK_SOUL_SAND_BREAK, 1.0f, 0.7f);
        long secs = remainingSeconds(p.getUniqueId());
        String label = secs >= 1140 && secs <= 1260 ? "a full day" : formatTime(secs);
        p.showTitle(Title.title(
                Component.text("PALE SHADE", NamedTextColor.AQUA),
                Component.text("You haunt the living for " + label, NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(3200), Duration.ofMillis(700))));
    }

    /**
     * Passive proximity version: always shows particles, sounds, and actionbar, but only sends the
     * chat line if ambient dialogue is enabled for {@code p}.
     */
    public boolean repelPassive(Player p, Component speaker, Location npcLoc, String line) {
        return repelInternal(p, speaker, npcLoc, line, true);
    }

    /**
     * If {@code p} is a ghost, scares the NPC off and returns {@code true} so the caller blocks interaction.
     */
    public boolean repel(Player p, Component speaker, Location npcLoc, String line) {
        return repelInternal(p, speaker, npcLoc, line, false);
    }

    private boolean repelInternal(Player p, Component speaker, Location npcLoc, String line, boolean passive) {
        if (!isGhost(p)) return false;
        if (!passive || dev.friendnpcs.friends.Friend.ambientChatterOn(p)) {
            String who = PlainTextComponentSerializer.plainText().serialize(speaker);
            String key = p.getUniqueId() + "|" + who;
            long now = System.currentTimeMillis();
            if (chatCooldown.getOrDefault(key, 0L) <= now) {
                chatCooldown.put(key, now + 2500L);
                if (line != null && !line.isEmpty()) {
                    p.sendMessage(Component.text("<", NamedTextColor.GRAY)
                            .append(speaker)
                            .append(Component.text("> ", NamedTextColor.GRAY))
                            .append(Component.text(line, NamedTextColor.WHITE)));
                }
            }
        }
        if (npcLoc != null && npcLoc.getWorld() != null) {
            Location head = npcLoc.clone().add(0, 1.8, 0);
            npcLoc.getWorld().spawnParticle(Particle.SPLASH, head, 10, 0.3, 0.2, 0.3, 0.05);
            npcLoc.getWorld().spawnParticle(Particle.SMOKE, head, 4, 0.25, 0.15, 0.25, 0.01);
        }
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.3f);
        p.playSound(p.getLocation(), Sound.ENTITY_GHAST_AMBIENT, 0.35f, 1.5f);
        p.sendActionBar(Component.text("Pale shade (" + formatTime(remainingSeconds(p.getUniqueId()))
                + ") \u2014 all eyes flee you.", NamedTextColor.AQUA));
        return true;
    }

    public String scaredLine(String npcId) {
        List<String> lines = switch (npcId == null ? "" : npcId) {
            case "luke" -> List.of(
                    "bro WHOA you're transparent. get out of my room",
                    "is this a glitch?? stop floating near my monitor",
                    "no way. I'm logging off. go haunt someone else");
            case "alex" -> List.of(
                    "NAHHH you're dead dead. get away from my casino",
                    "bro you lost the game. stay haunted over THERE",
                    "no ghosts at the table. you're freaking out the girls");
            case "alex_girl" -> List.of(
                    "ALEX!! there's a ghost!!",
                    "eek! go away! why can I see through you?!",
                    "nope nope nope I'm not sitting near a ghost");
            case "derek" -> List.of(
                    "bro NOT right now I'm trying to impress someone!",
                    "get back! ghosts ruin the vibe AND the paint!",
                    "WHOA! you're scaring my girlfriends, back up!");
            case "derek_gf" -> List.of(
                    "DEREK! who invited a ghost?!",
                    "oh absolutely not, I'm leaving",
                    "don't float near me!!");
            case "cooper" -> List.of(
                    "DAAAAD!! THERE'S A GHOST IN THE CROPS!!",
                    "ahhh! stay back! the chickens are screaming!",
                    "mom said ghosts aren't real!! why are you glowing?!");
            case "landon" -> List.of(
                    "um... you're literally haunting the couch right now",
                    "babe don't look at it. bad energy. terrible energy.",
                    "no. just no. come back when you're corporeal");
            case "landon_bf" -> List.of(
                    "...",
                    "*stares in sheer terror*",
                    "*backs slowly off the couch*");
            case "honeykeeper" -> List.of(
                    "OH! OH NO! You're cold! You're SO cold! Stay away from the hives!",
                    "Ghosts don't even taste honey! Shoo! Back to the nether!",
                    "My bees are panicking and honestly so am I! Leave!");
            case "jackedpig" -> List.of(
                    "WHOA! Zero body fat AND zero opacity?! Back off my rack!",
                    "Bro, I can bench four plates — I am NOT spotting a ghost!",
                    "Nope! Cardio I hate, hauntings I hate MORE!");
            default -> List.of(
                    "A GHOST! Stay back!",
                    "Nope! Not talking to a ghost!",
                    "Go haunt somebody else!");
        };
        return lines.get(ThreadLocalRandom.current().nextInt(lines.size()));
    }

    public static String formatTime(long seconds) {
        long m = seconds / 60;
        long s = seconds % 60;
        if (m > 0) return m + "m " + String.format("%02ds", s);
        return s + "s";
    }

    // ---------------------------------------------------------------- ticking & visuals

    void tick() {
        tickCount++;
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            long until = plugin.data().getLong("ghost." + p.getUniqueId() + ".until", 0L);
            if (until > 0L && now >= until) {
                cure(p, true);
                continue;
            }
            if (until > now) {
                if (!p.isDead()) {
                    applyVisuals(p);
                    Location l = p.getLocation();
                    p.getWorld().spawnParticle(Particle.SOUL, l.clone().add(0, 1.0, 0), 2, 0.35, 0.5, 0.35, 0.01);
                    p.getWorld().spawnParticle(Particle.DUST, l.clone().add(0, 0.6, 0), 2, 0.3, 0.4, 0.3, 0,
                            new Particle.DustOptions(WISP_COLOR, 1.0f));
                    if (tickCount % 8 == 0 && p.getOpenInventory().getType() == org.bukkit.event.inventory.InventoryType.CRAFTING) {
                        p.sendActionBar(Component.text("Shade \u2022 " + formatTime(remainingSeconds(p.getUniqueId()))
                                + " \u2022 the living shy away", NamedTextColor.AQUA));
                    }
                }
            } else {
                removeFromTeam(p);
            }
        }
    }

    private void applyVisuals(Player p) {
        Team team = ghostTeam();
        if (!team.hasEntry(p.getName())) team.addEntry(p.getName());
        p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 60, 0, true, false, true));
        p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 60, 0, true, false, false));
    }

    private Team ghostTeam() {
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        Team team = sb.getTeam(TEAM_NAME);
        if (team == null) team = sb.registerNewTeam(TEAM_NAME);
        team.setCanSeeFriendlyInvisibles(true);
        team.color(NamedTextColor.AQUA);
        team.prefix(Component.text("[Ghost] ", NamedTextColor.AQUA));
        team.setOption(Team.Option.COLLISION_RULE, Team.OptionStatus.NEVER);
        return team;
    }

    private void removeFromTeam(Player p) {
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        Team team = sb.getTeam(TEAM_NAME);
        if (team != null && team.hasEntry(p.getName())) team.removeEntry(p.getName());
    }

    void stopAll() {
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        Team team = sb.getTeam(TEAM_NAME);
        if (team != null) {
            for (String entry : List.copyOf(team.getEntries())) team.removeEntry(entry);
            try {
                team.unregister();
            } catch (IllegalStateException ignored) {
            }
        }
        chatCooldown.clear();
    }

    // ---------------------------------------------------------------- events

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player pl = Bukkit.getPlayer(id);
            if (pl != null && pl.isOnline() && isGhost(pl)) {
                applyVisuals(pl);
                announceCurse(pl);
            }
        }, 2L);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player pl = Bukkit.getPlayer(id);
            if (pl == null || !pl.isOnline()) return;
            long until = plugin.data().getLong("ghost." + id + ".until", 0L);
            if (until > 0L && System.currentTimeMillis() >= until) {
                cure(pl, true);
            } else if (until > System.currentTimeMillis()) {
                applyVisuals(pl);
                pl.sendMessage(Component.text("Your soul still walks pale for " + formatTime(remainingSeconds(id)) + ".",
                        NamedTextColor.AQUA));
            } else {
                removeFromTeam(pl);
            }
        }, 5L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMilk(PlayerItemConsumeEvent e) {
        if (e.getItem().getType() != Material.MILK_BUCKET) return;
        Player p = e.getPlayer();
        if (!isGhost(p)) return;
        UUID id = p.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player pl = Bukkit.getPlayer(id);
            if (pl != null && pl.isOnline() && isGhost(pl)) {
                applyVisuals(pl);
                pl.sendActionBar(Component.text("No mortal draught lifts a shade's curse.", NamedTextColor.AQUA));
            }
        }, 1L);
    }
}
