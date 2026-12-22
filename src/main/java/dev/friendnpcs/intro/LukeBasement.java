package dev.friendnpcs.intro;

import dev.friendnpcs.FriendNPCsPlugin;
import dev.friendnpcs.Items;
import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.data.type.Ladder;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * Luke's hidden basement: a small underground room a few hundred blocks from spawn,
 * built once. Luke's home is his chair in there, so he's sitting at his setup when you find him.
 * Until someone finds him, he posts his rough location in a fake Discord message every so often.
 */
public final class LukeBasement {

    private final FriendNPCsPlugin plugin;
    private final Intros intros;
    private long nextHintMs = System.currentTimeMillis() + 3 * 60_000L;
    private boolean triedBuild;

    LukeBasement(FriendNPCsPlugin plugin, Intros intros) {
        this.plugin = plugin;
        this.intros = intros;
    }

    /** Luke's seat in the basement, or null if it hasn't been built. */
    public Location seat() {
        String w = plugin.data().getString("basement.world", null);
        if (w == null || Bukkit.getWorld(w) == null) return null;
        Location l = new Location(Bukkit.getWorld(w), plugin.data().getInt("basement.x", 0) + 0.5,
                plugin.data().getInt("basement.y", 0) + 0.5, plugin.data().getInt("basement.z", 0) + 0.5);
        l.setYaw(180); // facing his monitors (north)
        return l;
    }

    /** Called every 2 seconds. */
    void tick() {
        if (intros.movedIn("luke")) return;
        if (!triedBuild) {
            triedBuild = true;
            if (seat() == null && plugin.data().home("luke") == null) ensureBuilt();
        }
        Location seat = seat();
        if (seat == null) return;

        // Found him?
        for (Player p : seat.getNearbyPlayers(10)) {
            plugin.data().set("intro.luke.found", 1);
            plugin.data().save();
            Friend luke = plugin.friends().get("luke");
            Bukkit.getScheduler().runTaskLater(plugin, () -> luke.say("oh. you actually came."), 20L);
            Bukkit.getScheduler().runTaskLater(plugin, () -> luke.say("close the hatch, the sunlight hurts"), 70L);
            return;
        }

        // Discord hints while nobody has found him.
        long now = System.currentTimeMillis();
        if (now < nextHintMs || Bukkit.getOnlinePlayers().isEmpty()) return;
        nextHintMs = now + plugin.getConfig().getLong("intros.luke-hint-minutes", 20) * 60_000L;
        List<String> lines = plugin.getConfig().getStringList("intros.luke-discord-lines");
        if (lines.isEmpty()) return;
        String line = lines.get(ThreadLocalRandom.current().nextInt(lines.size()))
                .replace("{x}", String.valueOf(Math.round(seat.getX() / 25.0) * 25))
                .replace("{z}", String.valueOf(Math.round(seat.getZ() / 25.0) * 25));
        var msg = Component.text("[Discord] ", NamedTextColor.BLUE)
                .append(Component.text("#general ", NamedTextColor.GRAY))
                .append(Component.text(plugin.friends().get("luke").name(), NamedTextColor.AQUA))
                .append(Component.text(": " + line, NamedTextColor.WHITE));
        for (Player pl : Bukkit.getOnlinePlayers()) {
            if (Friend.hintsOn(pl)) pl.sendMessage(msg);
        }
    }

    /** Builds the basement if needed and points Luke's home at it. Returns the seat. */
    public Location ensureBuilt() {
        Location existing = seat();
        if (existing != null) return existing;
        World w = intros.mainWorld();
        Location spawn = w.getSpawnLocation();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int min = plugin.getConfig().getInt("intros.luke-basement-min-distance", 250);
        int max = plugin.getConfig().getInt("intros.luke-basement-max-distance", 600);
        try {
            for (int attempt = 0; attempt < 12; attempt++) {
                double angle = r.nextDouble(Math.PI * 2);
                double dist = r.nextDouble(min, Math.max(min + 1, max));
                int x = spawn.getBlockX() + (int) (Math.cos(angle) * dist);
                int z = spawn.getBlockZ() + (int) (Math.sin(angle) * dist);
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) w.getChunkAt((x >> 4) + dx, (z >> 4) + dz);
                Block top = w.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                if (top.isLiquid() || top.getType() == Material.ICE || top.getY() < w.getSeaLevel() - 2) continue;
                Location seat = build(w, x, top.getY(), z);
                plugin.data().set("basement.world", w.getName());
                plugin.data().set("basement.x", seat.getBlockX());
                plugin.data().set("basement.y", seat.getBlockY());
                plugin.data().set("basement.z", seat.getBlockZ());
                plugin.data().setHome("luke", seat());
                plugin.data().save();
                plugin.getLogger().info("Built Luke's basement at " + x + ", " + top.getY() + ", " + z);
                return seat();
            }
            plugin.getLogger().warning("Couldn't find dry land for Luke's basement after 12 tries.");
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Failed to build Luke's basement", e);
        }
        return null;
    }

    // ---------------------------------------------------------------- the build

    /** Room interior is 7 wide (x -3..3), 5 deep (z -2..2), 3 tall. Returns the chair block. */
    private Location build(World w, int cx, int surfaceY, int cz) {
        int floor = Math.max(w.getMinHeight() + 2, surfaceY - 10);
        // Shell + air.
        for (int x = -4; x <= 4; x++) for (int z = -3; z <= 3; z++) for (int y = floor; y <= floor + 4; y++) {
            boolean shell = x == -4 || x == 4 || z == -3 || z == 3 || y == floor || y == floor + 4;
            Material m = shell ? (y == floor ? Material.DARK_OAK_PLANKS : Material.STONE_BRICKS) : Material.AIR;
            set(w, cx + x, y, cz + z, m);
        }
        // Gray carpet, because he's not an animal.
        for (int x = -3; x <= 3; x++) for (int z = -2; z <= 2; z++) set(w, cx + x, floor + 1, cz + z, Material.GRAY_CARPET);
        // Cobwebs in the corners (he hasn't cleaned).
        set(w, cx - 3, floor + 3, cz + 2, Material.COBWEB);
        set(w, cx + 3, floor + 3, cz - 2, Material.COBWEB);
        set(w, cx - 3, floor + 3, cz - 2, Material.COBWEB);

        // Desk along the north wall, monitors on it, powered from behind.
        for (int x = -1; x <= 1; x++) {
            Block desk = w.getBlockAt(cx + x, floor + 1, cz - 2);
            Slab slab = (Slab) Material.DARK_OAK_SLAB.createBlockData();
            slab.setType(Slab.Type.TOP);
            desk.setBlockData(slab, false);
            set(w, cx + x, floor + 2, cz - 3, Material.REDSTONE_BLOCK);
            Block lamp = w.getBlockAt(cx + x, floor + 2, cz - 2);
            Lightable lit = (Lightable) Material.REDSTONE_LAMP.createBlockData();
            lit.setLit(true);
            lamp.setBlockData(lit, false);
        }
        // The chair, facing the monitors.
        Block chair = w.getBlockAt(cx, floor + 1, cz - 1);
        Stairs stairs = (Stairs) Material.DARK_OAK_STAIRS.createBlockData();
        stairs.setFacing(BlockFace.SOUTH);
        chair.setBlockData(stairs, false);

        // Lights.
        set(w, cx - 2, floor + 4, cz + 1, Material.SEA_LANTERN);
        set(w, cx + 2, floor + 4, cz + 1, Material.SEA_LANTERN);

        // The "fridge".
        Block fridge = w.getBlockAt(cx + 3, floor + 1, cz - 2);
        fridge.setType(Material.CHEST, false);
        if (fridge.getState() instanceof Chest chest) {
            Inventory inv = chest.getBlockInventory();
            inv.addItem(Items.create(Items.Kind.GAMER_FUEL), Items.create(Items.Kind.GAMER_FUEL),
                    new ItemStack(Material.GLASS_BOTTLE, 14), new ItemStack(Material.COOKIE, 9),
                    new ItemStack(Material.EXPERIENCE_BOTTLE, 6), new ItemStack(Material.REDSTONE, 12));
        }

        // Ladder shaft up to a hatch, sealed in stone brick so caves and water stay out.
        int sx = cx + 3, sz = cz + 2;
        for (int y = floor + 1; y <= surfaceY; y++) {
            if (y > floor + 3) {
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dz != 0) set(w, sx + dx, y, sz + dz, Material.STONE_BRICKS);
                }
            }
            Block shaft = w.getBlockAt(sx, y, sz);
            if (y == surfaceY) {
                TrapDoor td = (TrapDoor) Material.SPRUCE_TRAPDOOR.createBlockData();
                td.setHalf(org.bukkit.block.data.Bisected.Half.TOP);
                td.setFacing(BlockFace.NORTH);
                td.setOpen(false);
                shaft.setBlockData(td, false);
            } else {
                Ladder ladder = (Ladder) Material.LADDER.createBlockData();
                ladder.setFacing(BlockFace.WEST); // attached to the block on its east side
                shaft.setBlockData(ladder, false);
            }
        }
        // Make sure the ladder has something to hang on inside the room too.
        for (int y = floor + 1; y <= floor + 3; y++) set(w, sx + 1, y, sz, Material.STONE_BRICKS);

        // Sign next to the hatch.
        Block signBlock = w.getBlockAt(sx - 1, surfaceY + 1, sz);
        BlockData sd = Material.OAK_SIGN.createBlockData();
        if (sd instanceof Rotatable rot) rot.setRotation(BlockFace.SOUTH);
        signBlock.setBlockData(sd, false);
        if (signBlock.getState() instanceof Sign sign) {
            var front = sign.getSide(Side.FRONT);
            front.line(0, Component.text("LUKE'S BASEMENT"));
            front.line(1, Component.text("knock first"));
            front.line(2, Component.text("(don't knock)"));
            front.line(3, Component.text("I'm in a match"));
            sign.update(true, false);
        }
        return chair.getLocation();
    }

    private static void set(World w, int x, int y, int z, Material m) {
        w.getBlockAt(x, y, z).setType(m, false);
    }
}
