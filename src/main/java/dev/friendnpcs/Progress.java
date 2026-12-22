package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Lightable;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The ladder past netherite. Beating somebody for the first time changes the world or gives you something you keep,
 * and what you get is what you need for the next one. Only three of them wake up an ore: the others each do their own thing.
 * Nothing is locked. You can go for anyone whenever you like, you'll just hit softer and get hit harder.
 */
final class Progress implements Listener {

    /** Everybody in order: who, which tier of gear they expect, and what the first win does. */
    private enum Rung {
        COOPER("cooper", 0, "Cooperite wakes up deep in the overworld"),
        HONEY(HoneyKeeper.ID, 1, "Honey Hearts: extra hearts, for good"),
        DEREK("derek", 1, "Chromite wakes up in the Nether"),
        PIG(JackedPig.ID, 1, "the Iron Tonic: extra damage, for good"),
        ALEX("alex", 2, "Loaded Dice: gamble on your weapon in an anvil"),
        LUKE("luke", 2, "Lagstone wakes up in the End"),
        LANDON("landon", 3, "Algorite: the last weapon");

        final String id, gives;
        final int needs;

        Rung(String id, int needs, String gives) {
            this.id = id;
            this.needs = needs;
            this.gives = gives;
        }

        static Rung of(String id) {
            for (Rung r : values()) if (r.id.equals(id)) return r;
            return null;
        }
    }

    enum Tier {
        COOPERITE("Cooperite", 0xE08A3C, Items.Kind.COOPERITE, "cooper", Material.WAXED_WEATHERED_COPPER_BULB, World.Environment.NORMAL,
                -58, -6, 3, 10, 0, "Reaper", "Every 5th hit cuts down everything around you.",
                "Full set, Homegrown: your hearts grow back when nobody's hit you for a while."),
        CHROMITE("Chromite", 0xF2D43A, Items.Kind.CHROMITE, "derek", Material.WAXED_EXPOSED_COPPER_BULB, World.Environment.NETHER,
                10, 100, 3, 12, 0.4, "Burnout", "Swings faster than anything that size should.",
                "Full set, Redline: run for 3 seconds and your next hit is half again as hard."),
        LAGSTONE("Lagstone", 0x35E0E8, Items.Kind.LAGSTONE, "luke", Material.WAXED_OXIDIZED_COPPER_BULB, World.Environment.THE_END,
                4, 62, 3, 14, 0.2, "Desync", "Every 3rd hit lands twice. The second one's late.",
                "Full set, Rollback: a killing blow puts you back where you were 3 seconds ago. Once every 2 minutes."),
        ALGORITE("Algorite", 0xFF4FA3, Items.Kind.ALGORITE, "landon", null, null,
                0, 0, 0, 17, 0.3, "Infinite Scroll", "Goes viral: every hit in a row is harder and jumps to somebody else.", "");

        final String label, boss, weapon, weaponPerk, setPerk;
        final TextColor color;
        final Items.Kind ore;
        final Material block;
        final World.Environment where;
        final int minY, maxY, veins;
        final double damage, speed;

        Tier(String label, int color, Items.Kind ore, String boss, Material block, World.Environment where, int minY, int maxY, int veins,
             double damage, double speed, String weapon, String weaponPerk, String setPerk) {
            this.label = label;
            this.color = TextColor.color(color);
            this.ore = ore;
            this.boss = boss;
            this.block = block;
            this.where = where;
            this.minY = minY;
            this.maxY = maxY;
            this.veins = veins;
            this.damage = damage;
            this.speed = speed;
            this.weapon = weapon;
            this.weaponPerk = weaponPerk;
            this.setPerk = setPerk;
        }

        int n() {
            return ordinal() + 1;
        }

        String id() {
            return label.toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** What a Loaded Die can do to a weapon. Weighted: most of the time it's fine. */
    private enum Roll {
        JACKPOT("Jackpot", 4, 3, 0.2), HEATER("On a Heater", 12, 2, 0), QUICK("Quick Fold", 16, 0, 0.3), EDGE("House Edge", 26, 1, 0),
        TILT("On Tilt", 16, 3, -0.3), BEAT("Bad Beat", 16, -1, 0), BUSTED("Busted", 10, -2, -0.1);

        final String label;
        final int weight;
        final double damage, speed;

        Roll(String label, int weight, double damage, double speed) {
            this.label = label;
            this.weight = weight;
            this.damage = damage;
            this.speed = speed;
        }

        static Roll any() {
            int r = ThreadLocalRandom.current().nextInt(100);
            for (Roll x : values()) if ((r -= x.weight) < 0) return x;
            return EDGE;
        }
    }

    private static final Set<Material> OVERWORLD = Set.of(Material.DEEPSLATE, Material.TUFF, Material.STONE);
    private static final Set<Material> NETHER = Set.of(Material.NETHERRACK, Material.BLACKSTONE, Material.BASALT);
    private static final Set<Material> END = Set.of(Material.END_STONE);
    private static final BlockFace[] SIDES = {BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};
    private static final int MAX_HEARTS = 5;

    private final FriendNPCsPlugin plugin;
    private final NamespacedKey tierKey, linesKey, rollKey, oresKey, heartKey;
    private final ArrayDeque<Chunk> planting = new ArrayDeque<>();
    /** Lagstone that has already jumped, by where it is now. */
    private final Map<Location, Integer> hops = new HashMap<>();
    private final Map<UUID, State> states = new HashMap<>();
    private boolean echo; // our own extra hits, on their way round

    private static final class State {
        long lastHurt, lastHit, rollbackAt, running;
        int combo, viral;
        boolean redline;
        final ArrayDeque<Location> trail = new ArrayDeque<>();
        final ArrayDeque<Double> health = new ArrayDeque<>();
    }

    Progress(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        tierKey = new NamespacedKey(plugin, "gear_tier");
        linesKey = new NamespacedKey(plugin, "gear_lines");
        rollKey = new NamespacedKey(plugin, "gear_roll");
        oresKey = new NamespacedKey(plugin, "ores");
        heartKey = new NamespacedKey(plugin, "honey_hearts");
    }

    private boolean on() {
        return plugin.getConfig().getBoolean("progression.enabled", true);
    }

    void start() {
        // wins from before there was a ladder count
        for (Rung r : Rung.values()) {
            if (!beaten(r.id) && !plugin.data().keys("boss." + r.id + ".wins").isEmpty()) plugin.data().set("progress.beat." + r.id, 1);
        }
        queueLoaded();
        for (Player p : Bukkit.getOnlinePlayers()) hearts(p);
        Bukkit.getScheduler().runTaskTimer(plugin, this::plantSome, 40L, 1L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 5L);
    }

    boolean beaten(String id) {
        return plugin.data().getInt("progress.beat." + id, 0) > 0;
    }

    private boolean awake(Tier t) {
        return on() && t.block != null && beaten(t.boss);
    }

    // ================================================================ winning

    /** Somebody got their share of a win, arena or brawl. Adds what the ladder owes them, and wakes things up the first time. */
    void won(String id, List<ItemStack> loot) {
        Rung r = Rung.of(id);
        if (!on() || r == null) return;
        switch (r) {
            case HONEY -> loot.add(Items.create(Items.Kind.HONEY_HEART));
            case ALEX -> loot.add(Items.create(Items.Kind.LOADED_DIE, 3));
            case LANDON -> loot.add(Items.create(Items.Kind.ALGORITE, 8));
            case PIG -> { } // his blueprint is the prize, and he hands that out himself
            default -> {
                for (Tier t : Tier.values()) if (t.boss.equals(id)) loot.add(Items.create(t.ore, 4));
            }
        }
        if (beaten(id)) return;
        plugin.data().set("progress.beat." + id, 1);
        plugin.data().save();
        Bukkit.getScheduler().runTaskLater(plugin, () -> announce(r), 70L);
        for (Tier t : Tier.values()) if (t.boss.equals(id) && t.block != null) queueLoaded();
    }

    private void announce(Rung r) {
        Tier ore = null;
        for (Tier t : Tier.values()) if (t.boss.equals(r.id)) ore = t;
        String big = ore != null ? ore.label.toUpperCase(java.util.Locale.ROOT) : r == Rung.HONEY ? "HONEY HEARTS" : r == Rung.ALEX ? "LOADED DICE" : "IRON TONIC";
        String small = switch (r) {
            case COOPER -> "something's growing under the deepslate";
            case DEREK -> "the Nether smells like cologne and gas";
            case LUKE -> "the End just dropped a packet";
            case LANDON -> "you're on everybody's page now";
            case HONEY -> "he left you a piece of it";
            case ALEX -> "the house is taking bets on your sword";
            case PIG -> "read the blueprint. drink the tonic.";
        };
        TextColor c = ore != null ? ore.color : r == Rung.HONEY ? NamedTextColor.GOLD : r == Rung.ALEX ? NamedTextColor.GREEN : NamedTextColor.RED;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (plugin.retaliation() == null || !plugin.retaliation().finishers().busy(p.getUniqueId())) {
                Screen.title(p, net.kyori.adventure.title.Title.title(Component.text(big, c).decorate(TextDecoration.BOLD), Component.text(small, NamedTextColor.WHITE)));
            }
            p.playSound(p, Sound.ENTITY_WARDEN_EMERGE, 0.7f, 0.6f);
            p.playSound(p, Sound.BLOCK_END_PORTAL_SPAWN, 0.5f, 1.3f);
            p.sendMessage(Component.text(plain(r.gives) + ". ", c).append(Component.text(next(r), NamedTextColor.GRAY)));
        }
    }

    private static String plain(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private String next(Rung just) {
        for (Rung r : Rung.values()) if (!beaten(r.id)) return "Next up: " + name(r) + ". See /friends progress.";
        return "That's everybody.";
    }

    private String name(Rung r) {
        return switch (r) {
            case HONEY -> plugin.getConfig().getString("honey-keeper.name", "Honey Keeper");
            case PIG -> "Jacked Pig";
            default -> {
                for (Friend f : plugin.friends().all()) if (f.id.equals(r.id)) yield f.name();
                yield plain(r.id);
            }
        };
    }

    /** /friends progress */
    void show(CommandSender to) {
        if (!on()) {
            to.sendMessage(Component.text("Progression is off (progression.enabled).", NamedTextColor.GRAY));
            return;
        }
        to.sendMessage(Component.text("The ladder", NamedTextColor.GOLD).decorate(TextDecoration.BOLD)
                .append(Component.text("  any order works, this one hurts least", NamedTextColor.GRAY).decoration(TextDecoration.BOLD, false)));
        boolean first = true;
        for (Rung r : Rung.values()) {
            boolean done = beaten(r.id);
            boolean now = !done && first;
            if (now) first = false;
            String gear = r.needs == 0 ? "netherite" : Tier.values()[r.needs - 1].label;
            to.sendMessage(Component.text(done ? " \u2714 " : now ? " \u25B6 " : " \u2022 ", done ? NamedTextColor.GREEN : now ? NamedTextColor.YELLOW : NamedTextColor.DARK_GRAY)
                    .append(Component.text(name(r), done ? NamedTextColor.GREEN : NamedTextColor.WHITE))
                    .append(Component.text(" (" + gear + "): " + (done || now ? r.gives : "???"), NamedTextColor.GRAY)));
        }
        if (to instanceof Player p) {
            int a = armor(p), w = tier(p.getInventory().getItemInMainHand());
            to.sendMessage(Component.text("You're wearing " + (a == 0 ? "nothing past netherite" : Tier.values()[a - 1].label)
                    + (w == 0 ? "" : " and holding " + Tier.values()[w - 1].label) + ".", NamedTextColor.GRAY));
        }
        for (Tier t : Tier.values()) {
            if (!beaten(t.boss)) continue;
            String how = t.block == null ? "8 on a Lagstone sword in an anvil"
                    : "in " + switch (t.where) {
                        case NETHER -> "the Nether";
                        case THE_END -> "the End";
                        default -> "the deep, under 0,";
                    } + " with a " + (t.n() == 1 ? "netherite" : Tier.values()[t.n() - 2].label) + " pickaxe. Anvil it onto your "
                    + (t.n() == 1 ? "netherite" : Tier.values()[t.n() - 2].label) + " gear";
            to.sendMessage(Component.text(t.label + ": ", t.color).append(Component.text(how + ".", NamedTextColor.GRAY)));
        }
    }

    // ================================================================ how you measure up

    int tier(ItemStack i) {
        if (i == null || i.isEmpty() || !i.hasItemMeta()) return 0;
        return i.getItemMeta().getPersistentDataContainer().getOrDefault(tierKey, PersistentDataType.INTEGER, 0);
    }

    /** Average of the four pieces, rounded down. */
    int armor(Player p) {
        int sum = 0;
        for (ItemStack i : p.getInventory().getArmorContents()) sum += tier(i);
        return sum / 4;
    }

    private boolean wearsFull(Player p, Tier t) {
        for (ItemStack i : p.getInventory().getArmorContents()) if (tier(i) < t.n()) return false;
        return true;
    }

    /** How much of your damage a boss feels. Matching gear is 1. */
    double dealing(Player p, String boss) {
        Rung r = Rung.of(boss);
        if (!on() || r == null) return 1;
        int d = Math.max(armor(p), tier(p.getInventory().getItemInMainHand())) - r.needs;
        return d >= 0 ? 1 : Math.pow(0.75, -d);
    }

    /** How much of a boss's damage you feel. Matching gear is 1. */
    double taking(Player p, String boss) {
        Rung r = Rung.of(boss);
        if (!on() || r == null) return 1;
        int d = armor(p) - r.needs;
        return d >= 0 ? Math.pow(0.9, d) : Math.pow(1.2, -d);
    }

    /** Tells someone walking in underdressed what they're missing. */
    void sizeUp(Player p, String boss) {
        Rung r = Rung.of(boss);
        if (!on() || r == null || armor(p) >= r.needs) return;
        Tier t = Tier.values()[r.needs - 1];
        p.sendMessage(Component.text(name(r) + " is a ", NamedTextColor.GRAY).append(Component.text(t.label, t.color))
                .append(Component.text(" fight. In what you're wearing they hit harder and you hit softer.", NamedTextColor.GRAY)));
    }

    // ================================================================ the ore

    private void queueLoaded() {
        for (World w : Bukkit.getWorlds()) for (Chunk c : w.getLoadedChunks()) queue(c);
    }

    private void queue(Chunk c) {
        for (Tier t : Tier.values()) {
            if (awake(t) && c.getWorld().getEnvironment() == t.where
                    && !c.getPersistentDataContainer().has(doneKey(t), PersistentDataType.BYTE)) {
                planting.add(c);
                return;
            }
        }
    }

    private NamespacedKey doneKey(Tier t) {
        return new NamespacedKey(plugin, "planted_" + t.id());
    }

    @EventHandler
    public void onChunk(ChunkLoadEvent e) {
        queue(e.getChunk());
    }

    /** A few chunks a tick: every chunk gets its ore the first time it's loaded after the ore wakes up, old ones included. */
    private void plantSome() {
        for (int i = 0; i < 6 && !planting.isEmpty(); i++) {
            Chunk c = planting.poll();
            if (!c.isLoaded() || !c.isGenerated()) continue;
            for (Tier t : Tier.values()) {
                if (awake(t) && c.getWorld().getEnvironment() == t.where) plant(c, t);
            }
        }
    }

    private static Set<Material> host(Tier t) {
        return t.where == World.Environment.NETHER ? NETHER : t.where == World.Environment.THE_END ? END : OVERWORLD;
    }

    private void plant(Chunk c, Tier t) {
        var data = c.getPersistentDataContainer();
        if (data.has(doneKey(t), PersistentDataType.BYTE)) return;
        data.set(doneKey(t), PersistentDataType.BYTE, (byte) 1);
        Set<Material> host = host(t);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Set<Integer> spots = ores(c);
        int min = Math.max(t.minY, c.getWorld().getMinHeight() + 6);
        for (int v = 0; v < t.veins; v++) {
            for (int tries = 0; tries < 40; tries++) {
                Block b = c.getBlock(r.nextInt(2, 14), r.nextInt(min, t.maxY + 1), r.nextInt(2, 14));
                if (!buried(b, host, t)) continue;
                List<Block> vein = new ArrayList<>(List.of(b));
                int n = r.nextInt(3, 6);
                for (int k = 0; k < 20 && vein.size() < n; k++) {
                    Block nb = vein.get(r.nextInt(vein.size())).getRelative(SIDES[r.nextInt(6)]);
                    if (!vein.contains(nb) && nb.getX() >> 4 == c.getX() && nb.getZ() >> 4 == c.getZ() && buried(nb, host, t)) vein.add(nb);
                }
                for (Block x : vein) {
                    set(x, t);
                    spots.add(pack(x));
                }
                break;
            }
        }
        save(c, spots);
    }

    /** Only in untouched rock, never where it would change what somebody can see. */
    private static boolean buried(Block b, Set<Material> host, Tier t) {
        if (!host.contains(b.getType())) return false;
        for (BlockFace f : SIDES) {
            Material m = b.getRelative(f).getType();
            if (!m.isOccluding() && m != t.block) return false;
        }
        return true;
    }

    private static void set(Block b, Tier t) {
        Lightable d = (Lightable) t.block.createBlockData();
        d.setLit(true);
        b.setBlockData(d, false);
    }

    private static int pack(Block b) {
        return (b.getX() & 15) | (b.getZ() & 15) << 4 | (b.getY() + 2048) << 8;
    }

    private Set<Integer> ores(Chunk c) {
        int[] a = c.getPersistentDataContainer().get(oresKey, PersistentDataType.INTEGER_ARRAY);
        Set<Integer> s = new HashSet<>();
        if (a != null) for (int i : a) s.add(i);
        return s;
    }

    private void save(Chunk c, Set<Integer> spots) {
        c.getPersistentDataContainer().set(oresKey, PersistentDataType.INTEGER_ARRAY, spots.stream().mapToInt(Integer::intValue).toArray());
    }

    /** Which ore this is, or null. The block alone isn't enough: people build with copper bulbs. */
    private Tier oreAt(Block b) {
        for (Tier t : Tier.values()) {
            if (t.block == b.getType()) return ores(b.getChunk()).contains(pack(b)) ? t : null;
        }
        return null;
    }

    private boolean canMine(Player p, Tier t) {
        ItemStack i = p.getInventory().getItemInMainHand();
        return i.getType() == Material.NETHERITE_PICKAXE && tier(i) >= t.n() - 1;
    }

    @EventHandler(ignoreCancelled = true)
    public void onOreHit(BlockDamageEvent e) {
        Tier t = oreAt(e.getBlock());
        if (t == null || e.getPlayer().getGameMode() == GameMode.CREATIVE || canMine(e.getPlayer(), t)) return;
        Screen.bar(e.getPlayer(), Component.text("Needs a " + (t.n() == 1 ? "netherite" : Tier.values()[t.n() - 2].label) + " pickaxe", t.color));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onOreBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        Tier t = oreAt(b);
        if (t == null) return;
        Player p = e.getPlayer();
        if (p.getGameMode() != GameMode.CREATIVE) {
            if (!canMine(p, t)) {
                e.setCancelled(true);
                b.getWorld().playSound(b.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.5f, 1.8f);
                return;
            }
            if (t == Tier.LAGSTONE && hop(b, t)) {
                e.setCancelled(true);
                return;
            }
        }
        hops.remove(b.getLocation());
        Set<Integer> s = ores(b.getChunk());
        s.remove(pack(b));
        save(b.getChunk(), s);
        e.setDropItems(false);
        e.setExpToDrop(4 + t.n() * 3);
        if (p.getGameMode() == GameMode.CREATIVE) return;
        int fortune = p.getInventory().getItemInMainHand().getEnchantmentLevel(org.bukkit.enchantments.Enchantment.FORTUNE);
        int n = 1 + (ThreadLocalRandom.current().nextInt(100) < fortune * 15 ? 1 : 0);
        b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), Items.create(t.ore, n));
        b.getWorld().spawnParticle(Particle.DUST, b.getLocation().add(0.5, 0.5, 0.5), 20, 0.4, 0.4, 0.4, new Particle.DustOptions(org.bukkit.Color.fromRGB(t.color.value()), 1.3f));
        b.getWorld().playSound(b.getLocation(), Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1f, 0.7f + t.n() * 0.2f);
    }

    /** Lagstone isn't always where you just hit it. Twice at most, and never far. */
    private boolean hop(Block b, Tier t) {
        int had = hops.getOrDefault(b.getLocation(), 0);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (had >= 2 || r.nextInt(100) >= 45) return false;
        for (int i = 0; i < 30; i++) {
            Block to = b.getRelative(r.nextInt(-2, 3), r.nextInt(-1, 3), r.nextInt(-2, 3));
            if (to.equals(b) || !host(t).contains(to.getType()) || !to.getChunk().equals(b.getChunk())) continue;
            boolean open = false; // somewhere they can see it, or right behind the hole it left
            for (BlockFace f : SIDES) if (!to.getRelative(f).getType().isOccluding() || to.getRelative(f).equals(b)) open = true;
            if (!open) continue;
            Set<Integer> s = ores(b.getChunk());
            s.remove(pack(b));
            s.add(pack(to));
            save(b.getChunk(), s);
            b.setType(Material.AIR);
            set(to, t);
            hops.remove(b.getLocation());
            hops.put(to.getLocation(), had + 1);
            b.getWorld().spawnParticle(Particle.REVERSE_PORTAL, b.getLocation().add(0.5, 0.5, 0.5), 25, 0.3, 0.3, 0.3, 0.05);
            b.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, to.getLocation().add(0.5, 0.5, 0.5), 25, 0.5, 0.5, 0.5, 0.05);
            b.getWorld().playSound(to.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.8f);
            return true;
        }
        return false;
    }

    // creepers and pistons don't get any
    @EventHandler(ignoreCancelled = true)
    public void onBlast(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> oreAt(b) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlast(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> oreAt(b) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPush(BlockPistonExtendEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> oreAt(b) != null)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPull(BlockPistonRetractEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> oreAt(b) != null)) e.setCancelled(true);
    }

    // ================================================================ the gear

    /** How many of the ore this takes, or 0 if it isn't something you can upgrade. */
    private static int cost(Material m) {
        return switch (m) {
            case NETHERITE_HELMET -> 5;
            case NETHERITE_CHESTPLATE -> 8;
            case NETHERITE_LEGGINGS -> 7;
            case NETHERITE_BOOTS, NETHERITE_SWORD, NETHERITE_PICKAXE -> 4;
            default -> 0;
        };
    }

    private static boolean reforgeable(ItemStack i) {
        String n = i.getType().name();
        return (n.endsWith("_SWORD") || n.endsWith("_AXE")) && Items.kindOf(i) == null;
    }

    /** The same item a tier up: enchantments, name, trim and wear all stay. */
    ItemStack upgrade(ItemStack from, Tier t) {
        ItemStack out = from.clone();
        out.setAmount(1);
        out.editMeta(m -> {
            m.getPersistentDataContainer().set(tierKey, PersistentDataType.INTEGER, t.n());
            String piece = from.getType().name().replace("NETHERITE_", "").toLowerCase(java.util.Locale.ROOT);
            m.itemName(Component.text(piece.equals("sword") ? t.weapon : t.label + " " + plain(piece), t.color));
            m.setItemModel(new NamespacedKey("friendnpcs", t.id() + "_" + piece));
            EquipmentSlot slot = from.getType().getEquipmentSlot();
            if (slot.isArmor()) {
                var eq = m.getEquippable();
                eq.setSlot(slot);
                eq.setModel(new NamespacedKey("friendnpcs", t.id()));
                eq.setEquipSound(Sound.ITEM_ARMOR_EQUIP_NETHERITE);
                m.setEquippable(eq);
            }
        });
        dress(out);
        return out;
    }

    /** Works out the numbers and the writing on it from its tier and its roll. */
    private void dress(ItemStack i) {
        int n = tier(i);
        Tier t = n == 0 ? null : Tier.values()[n - 1];
        Material mat = i.getType();
        EquipmentSlot slot = mat.getEquipmentSlot();
        ItemMeta m = i.getItemMeta();
        Roll roll = roll(m);
        boolean sword = mat.name().endsWith("_SWORD"), pick = mat.name().endsWith("_PICKAXE");
        Map<Attribute, Double> add = new HashMap<>();
        if (t != null && slot.isArmor()) {
            add.put(Attribute.ARMOR, n * 0.5);
            add.put(Attribute.ARMOR_TOUGHNESS, (double) n);
            add.put(Attribute.MAX_HEALTH, (double) n);
        }
        if (t != null && sword) {
            add.put(Attribute.ATTACK_DAMAGE, t.damage - 8);
            add.put(Attribute.ATTACK_SPEED, t.speed);
        }
        if (t != null && pick) add.put(Attribute.MINING_EFFICIENCY, n * 3.0);
        if (roll != null) {
            add.merge(Attribute.ATTACK_DAMAGE, roll.damage, Double::sum);
            add.merge(Attribute.ATTACK_SPEED, roll.speed, Double::sum);
        }
        // setting any modifier drops the item's own, so those go back on, with ours added in
        var mods = com.google.common.collect.LinkedHashMultimap.<Attribute, AttributeModifier>create();
        EquipmentSlotGroup group = slot.isArmor() ? slot.getGroup() : EquipmentSlotGroup.MAINHAND;
        mat.getDefaultAttributeModifiers().forEach((a, x) -> {
            double extra = x.getOperation() == AttributeModifier.Operation.ADD_NUMBER && add.containsKey(a) ? add.remove(a) : 0;
            mods.put(a, new AttributeModifier(x.getKey(), x.getAmount() + extra, x.getOperation(), x.getSlotGroup()));
        });
        add.forEach((a, v) -> {
            if (v != 0) mods.put(a, new AttributeModifier(new NamespacedKey(plugin, "gear_" + mat.name().toLowerCase(java.util.Locale.ROOT)), v,
                    AttributeModifier.Operation.ADD_NUMBER, group));
        });
        m.setAttributeModifiers(mods);

        List<Component> lore = new ArrayList<>(m.hasLore() ? m.lore() : List.of());
        int old = m.getPersistentDataContainer().getOrDefault(linesKey, PersistentDataType.INTEGER, 0);
        for (int k = 0; k < old && !lore.isEmpty(); k++) lore.removeLast();
        List<Component> ours = new ArrayList<>();
        if (roll != null) ours.add(line(roll.label, roll.damage >= 0 && roll != Roll.TILT ? NamedTextColor.GREEN : NamedTextColor.RED));
        if (t != null && sword) ours.add(line(t.weaponPerk, NamedTextColor.GRAY));
        if (t != null && slot.isArmor()) ours.add(line(t.setPerk, NamedTextColor.GRAY));
        if (t != null && pick) ours.add(line(n < 3 ? "Bites into " + Tier.values()[n].label + "." : "Bites into anything.", NamedTextColor.GRAY));
        lore.addAll(ours);
        m.lore(lore);
        m.getPersistentDataContainer().set(linesKey, PersistentDataType.INTEGER, ours.size());
        i.setItemMeta(m);
    }

    private static Component line(String s, TextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    private Roll roll(ItemMeta m) {
        String s = m.getPersistentDataContainer().get(rollKey, PersistentDataType.STRING);
        try {
            return s == null || s.equals("?") ? null : Roll.valueOf(s);
        } catch (IllegalArgumentException x) {
            return null;
        }
    }

    /** Last word on the anvil: vanilla has no idea what any of this is. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAnvil(PrepareAnvilEvent e) {
        ItemStack item = e.getInventory().getFirstItem(), add = e.getInventory().getSecondItem();
        if (item == null || item.isEmpty() || add == null || add.isEmpty()) return;
        Items.Kind k = Items.kindOf(add);
        if (k == Items.Kind.LOADED_DIE) {
            if (!reforgeable(item) || item.getAmount() != 1) {
                e.setResult(null);
                return;
            }
            ItemStack out = item.clone();
            out.editMeta(m -> {
                m.getPersistentDataContainer().set(rollKey, PersistentDataType.STRING, "?");
                List<Component> l = new ArrayList<>(m.hasLore() ? m.lore() : List.of());
                l.add(line("??? Take it and find out.", NamedTextColor.GREEN));
                m.lore(l);
            });
            result(e, out, 1, 3);
            return;
        }
        for (Tier t : Tier.values()) {
            if (t.ore != k) continue;
            int n = cost(item.getType());
            if (t == Tier.ALGORITE) n = item.getType() == Material.NETHERITE_SWORD ? 8 : 0;
            boolean ok = n > 0 && item.getType().name().startsWith("NETHERITE_") && Items.kindOf(item) == null
                    && tier(item) == t.n() - 1 && add.getAmount() >= n && item.getAmount() == 1;
            if (ok) result(e, upgrade(item, t), n, 8);
            else e.setResult(null);
            return;
        }
    }

    private static void result(PrepareAnvilEvent e, ItemStack out, int uses, int levels) {
        e.setResult(out);
        e.getView().setRepairItemCountCost(uses);
        e.getView().setRepairCost(levels);
    }

    /** The die lands when you take the weapon, not before. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTake(InventoryClickEvent e) {
        if (!(e.getInventory() instanceof AnvilInventory inv) || e.getRawSlot() != 2 || !(e.getWhoClicked() instanceof Player p)) return;
        ItemStack out = e.getCurrentItem(), in = inv.getFirstItem();
        if (out == null || out.isEmpty() || in == null || !Items.is(inv.getSecondItem(), Items.Kind.LOADED_DIE)) return;
        if (!"?".equals(out.getItemMeta().getPersistentDataContainer().get(rollKey, PersistentDataType.STRING))) return;
        if (p.getGameMode() != GameMode.CREATIVE && p.getLevel() < 3) return;
        Roll r = Roll.any();
        ItemStack done = in.clone();
        done.editMeta(m -> m.getPersistentDataContainer().set(rollKey, PersistentDataType.STRING, r.name()));
        dress(done);
        e.setCurrentItem(done);
        boolean good = r.damage > 0 || r == Roll.QUICK;
        p.playSound(p, good ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_BEACON_DEACTIVATE, 0.8f, r == Roll.JACKPOT ? 1.6f : good ? 1f : 0.7f);
        p.sendMessage(Component.text(r.label + "! ", good ? NamedTextColor.GREEN : NamedTextColor.RED).append(Component.text(
                (r.damage == 0 ? "" : String.format("%+.0f damage ", r.damage)) + (r.speed == 0 ? "" : String.format("%+.1f speed", r.speed)), NamedTextColor.GRAY)));
    }

    /** Ore and dice look like echo shards to the game. They don't make compasses. */
    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack i : e.getInventory().getMatrix()) {
            Items.Kind k = Items.kindOf(i);
            if (k == Items.Kind.COOPERITE || k == Items.Kind.CHROMITE || k == Items.Kind.LAGSTONE || k == Items.Kind.ALGORITE
                    || k == Items.Kind.HONEY_HEART || k == Items.Kind.LOADED_DIE) {
                e.getInventory().setResult(null);
                return;
            }
        }
    }

    // ================================================================ honey hearts

    @EventHandler
    public void onEat(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() == null) return;
        if (!Items.is(e.getItem(), Items.Kind.HONEY_HEART)) return;
        e.setUseItemInHand(Event.Result.DENY);
        e.setUseInteractedBlock(Event.Result.DENY);
        Player p = e.getPlayer();
        String key = "progress.hearts." + p.getUniqueId();
        int had = plugin.data().getInt(key, 0);
        if (had >= MAX_HEARTS) {
            Screen.bar(p, Component.text("You're full of honey. " + MAX_HEARTS + " is the most anyone can take.", NamedTextColor.GOLD));
            return;
        }
        e.getItem().subtract();
        plugin.data().set(key, had + 1);
        hearts(p);
        p.heal(2);
        p.playSound(p, Sound.ITEM_HONEY_BOTTLE_DRINK, 1f, 0.8f);
        p.playSound(p, Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 0.8f);
        p.getWorld().spawnParticle(Particle.HEART, p.getLocation().add(0, 2, 0), 6, 0.4, 0.3, 0.4);
        Screen.bar(p, Component.text("One more heart, for good. (" + (had + 1) + "/" + MAX_HEARTS + ")", NamedTextColor.GOLD));
    }

    private void hearts(Player p) {
        var a = p.getAttribute(Attribute.MAX_HEALTH);
        if (a == null) return;
        a.removeModifier(heartKey);
        int n = on() ? plugin.data().getInt("progress.hearts." + p.getUniqueId(), 0) : 0;
        if (n > 0) a.addTransientModifier(new AttributeModifier(heartKey, n * 2.0, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        hearts(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        states.remove(e.getPlayer().getUniqueId());
        viralAt.remove(e.getPlayer().getUniqueId());
    }

    // ================================================================ what the gear does

    private State state(Player p) {
        return states.computeIfAbsent(p.getUniqueId(), k -> new State());
    }

    private boolean busy(Player p) {
        return plugin.retaliation() != null && plugin.retaliation().finishers().busy(p.getUniqueId());
    }

    /** Four times a second. */
    private void tick() {
        if (!on()) return;
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.isDead()) continue;
            State s = state(p);
            if (busy(p)) {
                s.trail.clear();
                s.health.clear();
                continue;
            }
            if (wearsFull(p, Tier.LAGSTONE)) {
                s.trail.add(p.getLocation());
                s.health.add(p.getHealth());
                while (s.trail.size() > 13) {
                    s.trail.poll();
                    s.health.poll();
                }
            }
            double max = p.getAttribute(Attribute.MAX_HEALTH).getValue();
            if (now - s.lastHurt > 6000 && p.getHealth() < max && wearsFull(p, Tier.COOPERITE)) p.setHealth(Math.min(max, p.getHealth() + 0.25));
            if (p.isSprinting() && wearsFull(p, Tier.CHROMITE)) {
                if (s.running == 0) s.running = now;
                if (now - s.running > 3000) {
                    if (!s.redline) p.playSound(p, Sound.BLOCK_PISTON_EXTEND, 0.6f, 1.7f);
                    s.redline = true;
                    s.lastHit = 0;
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 12, 0, true, false, false));
                    p.getWorld().spawnParticle(Particle.SMALL_FLAME, p.getLocation().add(0, 0.1, 0), 2, 0.15, 0, 0.15, 0.01);
                }
            } else {
                s.running = 0;
                if (s.redline && s.lastHit == 0) s.lastHit = now;
                if (s.redline && now - s.lastHit > 2500) s.redline = false; // wears off if you stand around
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p) state(p).lastHurt = System.currentTimeMillis();
    }

    /** Lagstone set: the hit that would have killed you never happened. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLethal(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || e.getFinalDamage() < p.getHealth() || !on() || busy(p)) return;
        if (e.getCause() == EntityDamageEvent.DamageCause.KILL || e.getCause() == EntityDamageEvent.DamageCause.VOID || !wearsFull(p, Tier.LAGSTONE)) return;
        State s = state(p);
        long now = System.currentTimeMillis();
        if (now < s.rollbackAt || s.trail.isEmpty()) return;
        s.rollbackAt = now + 120_000;
        Location to = s.trail.peek();
        double hp = Math.max(6, s.health.peek());
        s.trail.clear();
        s.health.clear();
        e.setCancelled(true);
        p.setHealth(Math.min(hp, p.getAttribute(Attribute.MAX_HEALTH).getValue()));
        p.setNoDamageTicks(30);
        p.setFireTicks(0);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline() || p.isDead() || busy(p)) return;
            p.getWorld().spawnParticle(Particle.REVERSE_PORTAL, p.getLocation().add(0, 1, 0), 40, 0.3, 0.8, 0.3, 0.05);
            p.setFallDistance(0);
            if (to.getWorld() == p.getWorld() && to.distanceSquared(p.getLocation()) < 60 * 60) p.teleport(to);
            p.playSound(p, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1f, 1.5f);
            Screen.bar(p, Component.text("Rolled back. Not again for 2 minutes.", Tier.LAGSTONE.color));
        });
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwing(EntityDamageByEntityEvent e) {
        if (echo || !on() || !(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity hit)
                || e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        State s = state(p);
        if (s.redline && wearsFull(p, Tier.CHROMITE)) {
            s.redline = false;
            s.running = 0;
            e.setDamage(e.getDamage() * 1.5);
            hit.getWorld().spawnParticle(Particle.FLAME, hit.getLocation().add(0, 1, 0), 20, 0.3, 0.5, 0.3, 0.08);
            hit.getWorld().playSound(hit.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.4f, 1.7f);
        }
        int n = tier(p.getInventory().getItemInMainHand());
        if (n == 0 || !p.getInventory().getItemInMainHand().getType().name().endsWith("_SWORD")) return;
        double dmg = e.getDamage();
        // full swings only. The cooldown's already been reset by now, but a weak swing shows in the damage
        if (dmg < p.getAttribute(Attribute.ATTACK_DAMAGE).getValue() * 0.8) return;
        switch (Tier.values()[n - 1]) {
            case COOPERITE -> {
                if (++s.combo % 5 != 0) return;
                p.getWorld().playSound(p.getLocation(), Sound.ITEM_TRIDENT_RIPTIDE_1, 0.7f, 0.9f);
                for (int k = 0; k < 16; k++) {
                    double a = k * Math.PI / 8;
                    p.getWorld().spawnParticle(Particle.SWEEP_ATTACK, p.getLocation().add(Math.cos(a) * 3, 1, Math.sin(a) * 3), 1);
                }
                for (LivingEntity x : others(p, hit, 4.5)) extra(p, x, dmg * 0.8);
            }
            case LAGSTONE -> {
                if (++s.combo % 3 != 0) return;
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!p.isOnline() || !hit.isValid() || hit.getWorld() != p.getWorld()) return;
                    hit.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, hit.getLocation().add(0, 1, 0), 25, 0.4, 0.6, 0.4, 0.1);
                    hit.getWorld().playSound(hit.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.5f, 2f);
                    hit.setNoDamageTicks(0);
                    extra(p, hit, dmg * 0.7);
                }, 11L);
            }
            case ALGORITE -> {
                long now = System.currentTimeMillis();
                s.viral = now - viralAt.getOrDefault(p.getUniqueId(), 0L) < 4000 ? Math.min(10, s.viral + 1) : 0;
                viralAt.put(p.getUniqueId(), now);
                e.setDamage(dmg * (1 + s.viral * 0.05));
                if (s.viral > 0) Screen.bar(p, Component.text("\u2764 " + (long) (12 * Math.pow(2.6, s.viral)) + " views", Tier.ALGORITE.color));
                List<LivingEntity> near = others(p, hit, 7);
                if (near.isEmpty()) return;
                LivingEntity to = near.getFirst();
                Location a = hit.getLocation().add(0, 1, 0);
                var step = to.getLocation().add(0, 1, 0).subtract(a).toVector().multiply(0.1);
                for (int k = 0; k < 10; k++) a.getWorld().spawnParticle(Particle.CHERRY_LEAVES, a.add(step), 1, 0, 0, 0, 0);
                extra(p, to, dmg * 0.6);
            }
            default -> { }
        }
    }

    private final Map<UUID, Long> viralAt = new HashMap<>();

    /** Hostile things near what they hit, nearest first. Never people, pets or livestock. */
    private static List<LivingEntity> others(Player p, LivingEntity hit, double r) {
        Collection<LivingEntity> all = hit.getLocation().getNearbyLivingEntities(r);
        List<LivingEntity> l = new ArrayList<>();
        for (LivingEntity x : all) if (x != hit && x != p && x instanceof Monster && NpcBody.ownerOf(x) == null) l.add(x);
        l.sort(java.util.Comparator.comparingDouble(x -> x.getLocation().distanceSquared(hit.getLocation())));
        return l;
    }

    private void extra(Player p, LivingEntity to, double dmg) {
        echo = true;
        try {
            to.damage(dmg, p);
        } finally {
            echo = false;
        }
    }

    // ================================================================ admin

    /** /friends progress beat|forget <id>|gear <1-3> */
    void admin(CommandSender to, String[] a) {
        String what = a.length > 1 ? a[1].toLowerCase(java.util.Locale.ROOT) : "";
        Rung r = a.length > 2 ? Arrays.stream(Rung.values()).filter(x -> x.id.equals(a[2].toLowerCase(java.util.Locale.ROOT))).findFirst().orElse(null) : null;
        if (what.equals("beat") && r != null) {
            won(r.id, new ArrayList<>());
            to.sendMessage(Component.text(r.id + " counts as beaten.", NamedTextColor.GREEN));
        } else if (what.equals("forget") && r != null) {
            plugin.data().set("progress.beat." + r.id, 0);
            to.sendMessage(Component.text(r.id + " counts as not beaten. Ore that's already in the ground stays.", NamedTextColor.GREEN));
        } else if (what.equals("gear") && to instanceof Player p && a.length > 2 && a[2].matches("[1-4]")) {
            Tier t = Tier.values()[Integer.parseInt(a[2]) - 1];
            for (Material m : t == Tier.ALGORITE ? List.of(Material.NETHERITE_SWORD) : List.of(Material.NETHERITE_HELMET, Material.NETHERITE_CHESTPLATE,
                    Material.NETHERITE_LEGGINGS, Material.NETHERITE_BOOTS, Material.NETHERITE_SWORD, Material.NETHERITE_PICKAXE)) {
                Friend.give(p, upgrade(new ItemStack(m), t));
            }
        } else {
            to.sendMessage(Component.text("/friends progress [beat <friend> | forget <friend> | gear <1-4>]", NamedTextColor.RED));
        }
    }
}
