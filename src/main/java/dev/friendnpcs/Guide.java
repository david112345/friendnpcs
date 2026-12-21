package dev.friendnpcs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

import java.util.List;

/**
 * The Book of the Boys: a guide in the style of an old book of folk tales. Everyone gets one on
 * their first join and again whenever they respawn without one. It never drops on death.
 */
public final class Guide implements Listener {

    private static final TextColor INK = TextColor.color(0x3B2A1A);
    private static final TextColor RUBRIC = TextColor.color(0x8B1A1A);

    private final FriendNPCsPlugin plugin;

    Guide(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("guide-book", true);
    }

    private static Component page(String title, String body) {
        return Component.text(title, RUBRIC).decorate(TextDecoration.BOLD)
                .append(Component.text("\n\n" + body, INK).decoration(TextDecoration.BOLD, false));
    }

    static ItemStack create() {
        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        meta.setTitle("The Book of the Boys");
        meta.setAuthor("the Elders");
        meta.setGeneration(BookMeta.Generation.TATTERED);
        meta.displayName(Items.plain("The Book of the Boys", NamedTextColor.GOLD));
        meta.pages(List.of(
            page("THE BOOK OF THE BOYS", "Being a true account of five wanderers, their customs, and how a traveller may win their favour.\n\nKeep it close. It finds its way back to thee, even in death."),
            page("I. Of the Five", "Five souls wander these lands: Luke, Alex, Derek, Cooper and Landon.\n\nNone walk the world until some strange deed calls them forth. Speak /friends and the wind shall whisper hints."),
            page("II. The Riddles", "LUKE dwells beneath the earth. Heed the voice that speaks numbers in the chat, and dig where it points.\n\nALEX keeps company in the halls of trial, deep below, where copper keys turn."),
            page("II. The Riddles", "DEREK cannot resist a steed. Tame a wild one.\n\nCOOPER rides the storm. Raise the three-headed terror.\n\nLANDON follows music. Set a disc spinning."),
            page("III. Of Speech", "Lay thy hand upon one (right-click) to speak with him. Gifts he loves raise his favour, to a hundred.\n\nWhat he says to thee is for thine ears alone."),
            page("III. Of Tokens", "Each friend bears a token. Gather all five, add a block of gold, and craft The Group Chat.\n\nIt saves the bearer from death itself. The boys always come. Eventually."),
            page("IV. A Warning", "Strike not the five. Twice they warn thee. Then they strike back.\n\nPersist, and each ends thee in his own terrible way. Grudges cool with time. A totem may yet save thee."),
            page("V. Of Hearth", "Build one a house to his liking and he moves in of his own will. Stand near the door as the last stone is laid."),
            page("V. Of Hearth", "To learn his wants, craft a Lease: paper, a bed, and a block of emerald. Touch it to the door.\n\nA roof, a floor of twenty-four, a light, and his heart's desires."),
            page("VI. Of Steeds", "Each keeps a carriage that needs no horse. To ride it, hold its key: earn ninety favour, then give him six of his tokens at once.\n\nAlex's key is won only at cards."),
            page("VII. Of Cards", "In Alex's casino lies a table. Win sixty of his favour and play him for his carriage: three Civic Keys and 32 emeralds.\n\nWatch his face. It tells the truth. Mostly."),
            page("VII. Of Cards", "Play once, and the Cash Game opens: thee against Alex and his nine, for emeralds.\n\nNone of them cheat. All of them are good."),
            page("VIII. The Trials", "When one respects thee (75 favour), thou mayst face him in battle.\n\nRaise a round arena about a Lodestone and dress it his way. The Fight Contract, touched to it, tells what is lacking."),
            page("VIII. The Trials", "Craft the Contract: paper, netherite ingot, nether star. Then pay five of his tokens to begin.\n\nArmour availeth little. Dodge, or perish."),
            page("IX. The Honey Keeper", "Open a hive brimming with honey and a strange man cometh. He loveth honey. Too well.\n\nTrade with him. Sell him honey, and as his love grows, so do his treasures."),
            page("X. Last Words", "Shouldst thou tire of the five, gather three souls and speak /friends vote off.\n\nGo now, traveller. The boys are out there somewhere.")));
        Items.tagGuide(meta);
        book.setItemMeta(meta);
        return book;
    }

    static boolean isGuide(ItemStack s) {
        return Items.is(s, Items.Kind.GUIDE);
    }

    private static boolean has(Player p) {
        for (ItemStack s : p.getInventory().getContents()) if (isGuide(s)) return true;
        return false;
    }

    private void giveIfMissing(Player p) {
        if (!enabled() || !p.isOnline() || has(p)) return;
        for (ItemStack left : p.getInventory().addItem(create()).values()) p.getWorld().dropItem(p.getLocation(), left);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        String key = "guide-given." + p.getUniqueId();
        if (plugin.data().getInt(key, 0) == 1) return; // only the first time; after that it comes back on respawn
        plugin.data().set(key, 1);
        Bukkit.getScheduler().runTaskLater(plugin, () -> giveIfMissing(p), 20L);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        e.getDrops().removeIf(Guide::isGuide); // it finds its way back on respawn
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> giveIfMissing(p), 2L);
    }
}
