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
 * The Book of Friends: a guide in the style of an old book of folk tales. Everyone gets one on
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

    static final String TITLE = "The Book of Friends";

    static ItemStack create() {
        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        meta.setTitle(TITLE);
        meta.setAuthor("the Elders");
        meta.setGeneration(BookMeta.Generation.TATTERED);
        meta.displayName(Items.plain(TITLE, NamedTextColor.GOLD));
        meta.lore(List.of(Component.text("Bound to this slot for good.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, true),
                Component.text("Click it, sneak + F, or /guide to read.", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)));
        meta.pages(List.of(
            page("THE BOOK OF FRIENDS", "Being a true account of five wanderers, their customs, and how a traveller may win their favour.\n\nKeep it close. It finds its way back to thee, even in death."),
            page("I. Of the Five", "Five souls wander these lands: Luke, Alex, Derek, Cooper and Landon.\n\nNone walk the world until some strange deed calls them forth. Speak /friends and the wind shall whisper hints."),
            page("II. The Riddles", "LUKE dwells beneath the earth. Heed the voice that speaks numbers in the chat, and dig where it points.\n\nALEX keeps company in the halls of trial, deep below, where copper keys turn."),
            page("II. The Riddles", "DEREK cannot resist a steed. Tame a wild one.\n\nCOOPER rides the storm. Raise the three-headed terror.\n\nLANDON follows music. Set a disc spinning."),
            page("III. Of Speech", "Lay thy hand upon one (right-click) to speak with him. Gifts he loves raise his favour, to a hundred. Slow it comes, a little each day, but it never fades, though thou strike him.\n\nWhat he says to thee is for thine ears alone."),
            page("III. Of Tokens", "Each friend bears a token. Gather all five, add a block of gold, and craft The Group Chat.\n\nIt saves the bearer from death itself. The five always come. Eventually."),
            page("IV. A Warning", "Strike not the five. Twice they warn thee. Then they strike back.\n\nPersist, and each ends thee in his own terrible way. Grudges cool with time. A totem may yet save thee."),
            page("V. Of Hearth", "Build one a house to his liking and he moves in of his own will. Stand near the door as the last stone is laid."),
            page("V. Of Hearth", "To learn his wants, craft a Lease: paper, a bed, and a block of emerald. Touch it to the door, or speak /friends example <name> to step inside a sky-built model.\n\nA roof, 24+ floor, light, core pieces, and enough theme points are close enough."),
            page("VI. Of Steeds", "Each keeps a carriage that needs no horse. To ride it, hold its key: earn ninety favour, then give him six of his tokens at once.\n\nAlex's key is won only at cards."),
            page("VII. Of Cards", "In Alex's casino lies a table. Win sixty of his favour and play him for his carriage: three Civic Keys and 32 emeralds.\n\nWatch his face. It tells the truth. Mostly."),
            page("VII. Of Cards", "Play once, and the Cash Game opens: thee against Alex and six of his nine, for emeralds. Broke? Bet Your Life drags thee to Hell against Alex and three vexes. Lose, keep thy gear, yet walk a day as a ghost all fear."),
            page("VIII. The Trials", "When one respects thee (75 favour), thou mayst face him in battle.\n\nRaise a round arena about a Lodestone and dress it his way. The Fight Contract, touched to it, tells what is lacking."),
            page("VIII. The Trials", "Craft the Contract: paper, netherite ingot, nether star. Then pay five of his tokens to begin.\n\nArmour availeth little. Dodge, or perish."),
            page("IX. The Honey Keeper", "Open a hive brimming with honey and he cometh. Earn his slow favour with honey, flowers and words, build him a candlelit apiary, or pay sixteen honey blocks to face the Sovereign of the Hive."),
            page("X. The Iron Boar", "Breed swine and one in a hundred swells into a towering Titan of Iron. Break his twin fists, claim the Iron Tonic blueprint, and win his gym-side trade — yet beware his crimson vials, lest the PCT Demon pay a visit."),
            page("XI. Last Words", "Shouldst thou tire of the five, gather three souls and speak /friends vote off.\n\nGo now, traveller. The five are out there somewhere.")));
        Items.tagGuide(meta);
        book.setItemMeta(meta);
        return book;
    }

    /** Not an old copy under a previous title. */
    private static boolean current(ItemStack s) {
        return s.getItemMeta() instanceof BookMeta m && TITLE.equals(m.getTitle());
    }

    static boolean isGuide(ItemStack s) {
        return Items.is(s, Items.Kind.GUIDE);
    }

    // ================================================================ the locked slot
    // The book lives in one slot of the main inventory for good: it can't be moved, dropped,
    // stored or lost, and it's put back if it ever goes missing. Read it by clicking it,
    // sneak + F (swap hands), or /guide.

    /** Inventory slot it lives in (9-35 is the main inventory; 17 is the top-right corner). */
    private int slot() {
        int s = plugin.getConfig().getInt("guide-slot", 17);
        return s < 9 || s > 35 ? 17 : s;
    }

    /** Puts the book in its slot, moves whatever was there, and removes any stray copies. */
    void enforce(Player p) {
        if (!enabled() || !p.isOnline() || p.isDead()) return;
        var inv = p.getInventory();
        int slot = slot();
        for (int i = 0; i < inv.getSize(); i++) {
            if (i != slot && isGuide(inv.getItem(i))) inv.setItem(i, null);
        }
        if (isGuide(p.getItemOnCursor())) p.setItemOnCursor(null);
        ItemStack there = inv.getItem(slot);
        if (isGuide(there) && current(there)) return;
        if (isGuide(there)) there = null; // an old copy: swap in the new one
        inv.setItem(slot, create());
        if (there != null && !there.getType().isAir()) { // shuffle whatever was in the way somewhere else
            for (ItemStack left : inv.addItem(there).values()) p.getWorld().dropItem(p.getLocation(), left);
        }
    }

    void enforceAll() {
        for (Player p : Bukkit.getOnlinePlayers()) enforce(p);
    }

    void open(Player p) {
        p.closeInventory();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) p.openBook(create());
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(org.bukkit.event.inventory.InventoryClickEvent e) {
        if (!enabled() || !(e.getWhoClicked() instanceof Player p)) return;
        boolean hotbarSwap = e.getClick() == org.bukkit.event.inventory.ClickType.NUMBER_KEY && e.getHotbarButton() >= 0
                && isGuide(p.getInventory().getItem(e.getHotbarButton()));
        if (isGuide(e.getCurrentItem()) || isGuide(e.getCursor()) || hotbarSwap) {
            e.setCancelled(true);
            if (isGuide(e.getCurrentItem())) open(p); // clicking it reads it
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(org.bukkit.event.inventory.InventoryDragEvent e) {
        if (enabled() && isGuide(e.getOldCursor())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(org.bukkit.event.player.PlayerDropItemEvent e) {
        if (enabled() && isGuide(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }

    @EventHandler
    public void onSwap(org.bukkit.event.player.PlayerSwapHandItemsEvent e) {
        if (!enabled()) return;
        if (isGuide(e.getMainHandItem()) || isGuide(e.getOffHandItem())) e.setCancelled(true);
        if (e.getPlayer().isSneaking()) { // sneak + F reads it from anywhere
            e.setCancelled(true);
            open(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        e.getDrops().removeIf(Guide::isGuide); // it's put back on respawn
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> enforce(p), 20L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> enforce(p), 2L);
    }
}
