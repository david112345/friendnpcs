package dev.friendnpcs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Players vote to switch the whole plugin off (friends, faith, the Mustang, skins) or back on.
 * A vote passes once enough online players agree (vote.votes-needed, 3 by default). Votes run out
 * after a few minutes, and a player's vote is dropped when they log off.
 *
 * This listener stays registered while everything else is off, so the vote to turn it back on works.
 */
public final class ModVote implements Listener {

    private final FriendNPCsPlugin plugin;
    private final Set<UUID> votes = new LinkedHashSet<>();
    /** What the current vote is for: true = turn off, false = turn on. Null when nobody's voting. */
    private Boolean wantOff;
    private long startedMs;

    ModVote(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    private int needed() {
        return Math.max(1, plugin.getConfig().getInt("vote.votes-needed", 3));
    }

    private long expireMs() {
        return Math.max(1, plugin.getConfig().getLong("vote.expire-minutes", 5)) * 60_000L;
    }

    private static String word(boolean off) {
        return off ? "off" : "on";
    }

    private void expireIfStale() {
        if (wantOff != null && System.currentTimeMillis() - startedMs > expireMs()) {
            Bukkit.broadcast(Component.text("The vote to turn FriendNPCs " + word(wantOff) + " ran out of time.",
                    NamedTextColor.GRAY));
            clear();
        }
    }

    private void clear() {
        votes.clear();
        wantOff = null;
    }

    public void vote(Player p, boolean off) {
        expireIfStale();
        if (plugin.isOff() == off) {
            p.sendMessage(Component.text("FriendNPCs is already " + word(off) + ".", NamedTextColor.GRAY));
            return;
        }
        if (wantOff == null || wantOff != off) {
            clear();
            wantOff = off;
            startedMs = System.currentTimeMillis();
        }
        if (!votes.add(p.getUniqueId())) {
            p.sendMessage(Component.text("You already voted. " + votes.size() + "/" + needed() + " so far.",
                    NamedTextColor.GRAY));
            return;
        }
        int have = votes.size(), need = needed();
        Bukkit.broadcast(Component.text(p.getName() + " voted to turn FriendNPCs " + word(off) + " (" + have + "/" + need
                + "). ", NamedTextColor.YELLOW)
                .append(Component.text(have < need ? "/friends vote " + word(off) + " to agree" : "", NamedTextColor.GRAY)));
        if (have >= need) {
            clear();
            plugin.setOff(off);
            Bukkit.broadcast(Component.text("Vote passed. FriendNPCs is now " + word(off).toUpperCase() + ".",
                    off ? NamedTextColor.RED : NamedTextColor.GREEN)
                    .append(Component.text(off ? " Vote again with /friends vote on." : "", NamedTextColor.GRAY)));
        }
    }

    public void status(CommandSender s) {
        expireIfStale();
        s.sendMessage(Component.text("FriendNPCs is " + word(plugin.isOff()).toUpperCase() + ".",
                plugin.isOff() ? NamedTextColor.RED : NamedTextColor.GREEN));
        if (wantOff == null) {
            s.sendMessage(Component.text("No vote going. Start one with /friends vote " + word(!plugin.isOff())
                    + " (needs " + needed() + " players).", NamedTextColor.GRAY));
        } else {
            long left = Math.max(0, (expireMs() - (System.currentTimeMillis() - startedMs)) / 1000);
            s.sendMessage(Component.text("Vote to turn it " + word(wantOff) + ": " + votes.size() + "/" + needed()
                    + ", " + left / 60 + "m " + left % 60 + "s left.", NamedTextColor.YELLOW));
        }
    }

    /** An admin switched it by hand, so any vote in progress is moot. */
    void reset() {
        clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        votes.remove(e.getPlayer().getUniqueId());
        if (votes.isEmpty()) clear();
    }

    /** While switched off, anything of ours that was saved in a chunk gets removed when the chunk loads. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        if (!plugin.isOff()) return;
        for (Entity en : e.getEntities()) {
            if (en.getScoreboardTags().contains(NpcBody.ENTITY_TAG)) en.remove();
        }
    }
}
