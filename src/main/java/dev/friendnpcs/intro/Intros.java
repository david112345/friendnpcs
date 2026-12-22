package dev.friendnpcs.intro;

import dev.friendnpcs.Screen;
import dev.friendnpcs.DataStore;
import dev.friendnpcs.FriendNPCsPlugin;
import dev.friendnpcs.Items;
import dev.friendnpcs.NpcBody;
import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Item;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wither;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.generator.structure.GeneratedStructure;
import org.bukkit.generator.structure.Structure;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * How each friend first shows up, and how they move in for good.
 *
 *  Cooper  (summoned)  First Wither built: he runs up to pet it and gets blown up.
 *                      Drops the Totem of Cooper -> hay bale + carved pumpkin scarecrow ritual.
 *  Derek   (summoned)  First horse tamed: he comes to admire it, a girlfriend drags him off.
 *                      Drops his Phone -> right-click a tamed horse with it.
 *  Alex    (found)     Inside a Trial Chamber, three days deep in "rigged" vaults.
 *                      Hands you an IOU -> emerald block + lever "slot machine" ritual.
 *  Landon  (summoned)  First music disc played: he and his boyfriend film a TikTok dance to it.
 *                      Drop a Couch Cushion -> two stairs side by side, right-click one.
 *  Luke    (found)     In his own hidden basement (see LukeBasement). Never leaves.
 *                      At higher friendship he gives you his Gaming Chair to move his setup.
 *
 * A friend "moves in" when they get a home; until then their intro can trigger
 * (again after a cooldown, in case someone loses the item).
 */
public final class Intros implements Listener {

    private final FriendNPCsPlugin plugin;
    private final LukeBasement basement;

    public Intros(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        this.basement = new LukeBasement(plugin, this);
        Bukkit.getScheduler().runTaskTimer(plugin, this::scanStructures, 100L, 40L);
    }

    public LukeBasement basement() {
        return basement;
    }

    private DataStore data() {
        return plugin.data();
    }

    private Friend friend(String id) {
        return plugin.friends().get(id);
    }

    private static ThreadLocalRandom rng() {
        return ThreadLocalRandom.current();
    }

    // ---------------------------------------------------------------- state

    /** Has this friend moved in (has a home)? Luke counts as met once someone finds the basement. */
    public boolean movedIn(String id) {
        if (id.equals("luke")) return data().getInt("intro.luke.found", 0) == 1;
        return data().home(id) != null;
    }

    private boolean canTrigger(String id) {
        if (movedIn(id)) return false;
        long last = data().getLong("intro." + id + ".last", 0);
        long retry = plugin.getConfig().getLong("intros.retry-minutes", 10) * 60_000L;
        return System.currentTimeMillis() - last > retry;
    }

    private void markTriggered(String id) {
        data().set("intro." + id + ".last", System.currentTimeMillis());
    }

    public void reset(String id) {
        data().set("intro." + id + ".last", null);
        if (id.equals("luke")) {
            data().set("intro.luke.found", null);
            Location seat = basement.seat();
            if (seat != null) data().setHome("luke", seat);
            else data().clearHome("luke");
        } else {
            data().clearHome(id);
        }
        Friend f = friend(id);
        if (f != null) f.despawn();
        data().save();
    }

    /** How to find a friend who hasn't shown up yet. Gets clearer as more friends are found. */
    public String hint(String id) {
        List<String> steps = plugin.getConfig().getStringList("intros.hint-steps." + id);
        if (steps.isEmpty()) return plugin.getConfig().getString("intros.hints." + id, "???");
        int found = 0;
        for (Friend f : plugin.friends().all()) if (movedIn(f.id)) found++;
        int step = found >= 3 ? 2 : found >= 1 ? 1 : 0;
        return steps.get(Math.min(step, steps.size() - 1));
    }

    /** Friends who haven't shown up yet. */
    public List<String> missing() {
        List<String> out = new java.util.ArrayList<>();
        for (Friend f : plugin.friends().all()) if (!movedIn(f.id)) out.add(f.id);
        return out;
    }

    // ---------------------------------------------------------------- shared helpers

    private Actor actor(Scene s, String id, Location at) {
        Friend f = friend(id);
        return s.cast(Actor.spawn(at, f.nameComponent(), f.look()));
    }

    private static void speak(Location where, Component who, String line) {
        Component msg = Component.text("<", NamedTextColor.GRAY).append(who)
                .append(Component.text("> ", NamedTextColor.GRAY))
                .append(Component.text(line, NamedTextColor.WHITE));
        for (Player p : where.getNearbyPlayers(40)) p.sendMessage(msg);
    }

    /** Drops a revival item that can't burn, blow up or despawn, and glows so you can find it. */
    private static void dropRevival(Location at, Items.Kind kind) {
        Item item = at.getWorld().dropItem(at.clone().add(0, 0.5, 0), Items.create(kind));
        item.setInvulnerable(true);
        item.setUnlimitedLifetime(true);
        item.setGlowing(true);
        item.setCanMobPickup(false);
    }

    /** Ground-level spot near a location (scans a few blocks up and down). */
    private static Location ground(Location l) {
        Block start = l.getBlock().getRelative(0, 3, 0);
        for (int dy = 0; dy <= 8; dy++) {
            Block feet = start.getRelative(0, -dy, 0);
            if (feet.getRelative(0, -1, 0).getType().isSolid() && feet.isPassable() && !feet.isLiquid()
                    && feet.getRelative(0, 1, 0).isPassable()) {
                return feet.getLocation().add(0.5, 0, 0.5);
            }
        }
        return l.clone();
    }

    private static Vector flatDir(Location from, Location to) {
        Vector v = to.toVector().subtract(from.toVector()).setY(0);
        return v.lengthSquared() < 0.01 ? new Vector(1, 0, 0) : v.normalize();
    }

    private static Player nearestPlayer(Location l, double r) {
        Player best = null;
        double bd = r * r;
        for (Player p : l.getNearbyPlayers(r)) {
            double d = p.getLocation().distanceSquared(l);
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    /** Sets the friend's home; the FriendManager spawns them there within a second. */
    private void moveIn(String id, Location home) {
        data().setHome(id, home);
        data().set("intro." + id + ".last", null);
        data().save();
        Friend f = friend(id);
        if (f != null) f.despawn();
    }

    private void later(double seconds, Runnable r) {
        Bukkit.getScheduler().runTaskLater(plugin, r, Math.max(1, Math.round(seconds * 20)));
    }

    // ================================================================ COOPER: the Wither

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWitherBuilt(CreatureSpawnEvent e) {
        if (e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.BUILD_WITHER) return;
        if (!(e.getEntity() instanceof Wither w) || !canTrigger("cooper")) return;
        Player builder = nearestPlayer(w.getLocation(), 32);
        if (builder == null) return;
        markTriggered("cooper");
        cooperScene(w, builder.getLocation());
    }

    public void cooperScene(Wither w, Location builder) {
        Location wl = w.getLocation();
        Vector toWither = flatDir(builder, wl);
        Location start = ground(builder.clone().subtract(toWither.clone().multiply(5)));
        Location stopAt = ground(wl.clone().subtract(toWither.clone().multiply(3.5)));
        Scene s = new Scene();
        Actor[] c = new Actor[1];
        boolean[] dead = {false};

        Runnable die = () -> {
            if (dead[0] || c[0] == null) return;
            dead[0] = true;
            Actor a = c[0];
            a.hurt();
            a.launch(flatDir(w.isValid() ? w.getLocation() : wl, a.loc()).multiply(1.1).setY(0.9));
            Component death = Component.text(friend("cooper").name() + " was blown up by Wither", NamedTextColor.WHITE);
            a.loc().getWorld().getPlayers().forEach(p -> p.sendMessage(death));
            int at = s.tick();
            s.at((at + 30) / 20.0, () -> {
                Location l = a.loc();
                a.poof(Particle.POOF);
                l.getWorld().playSound(l, Sound.ENTITY_PLAYER_DEATH, 1f, 1f);
                dropRevival(l, Items.Kind.COOPER_TOTEM);
                Actor.narrate(l, "*Cooper dropped something. It's glowing.*");
            });
        };

        s.at(0.5, () -> Actor.narrate(start, "*Someone is sprinting across the field toward the Wither...*"))
         .at(1.0, () -> {
             c[0] = actor(s, "cooper", start);
             c[0].walkTo(stopAt, 0.32);
         })
         .at(1.5, () -> c[0].say("WAIT WAIT WAIT"))
         .at(3.5, () -> c[0].say("dad said there's a pest problem out here"))
         .at(5.5, () -> { c[0].face(wl); c[0].say("is that a... really big crow?"); })
         .at(7.5, () -> { c[0].swing(); c[0].say("hi buddy!! I'm Cooper!"); })
         .at(9.0, () -> c[0].say("can I pet it? I'm gonna pet it."))
         .at(10.0, () -> c[0].walkTo(wl, 0.15))
         .everyTick(() -> {
             if (c[0] == null || dead[0]) return;
             // Dies exactly when the Wither finishes charging and explodes.
             if (!w.isValid() || w.getInvulnerabilityTicks() <= 2) die.run();
         })
         .at(12.5, die) // fallback
         .endAfter(16)
         .start();
    }

    // ================================================================ DEREK: first horse tamed

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTame(EntityTameEvent e) {
        if (!(e.getEntity() instanceof AbstractHorse h) || h instanceof Llama) return;
        if (!(e.getOwner() instanceof Player p) || !canTrigger("derek")) return;
        markTriggered("derek");
        later(2, () -> derekScene(h, p.getLocation()));
    }

    public void derekScene(AbstractHorse horse, Location pl) {
        Location hl = horse.getLocation();
        Vector away = flatDir(hl, pl);
        Location start = ground(pl.clone().add(away.clone().multiply(9)));
        Vector side = new Vector(-away.getZ(), 0, away.getX());
        Location gfStart = ground(pl.clone().add(side.clone().multiply(11)));
        Location exit = ground(pl.clone().add(side.clone().multiply(-14)));
        List<String> names = plugin.getConfig().getStringList("friends.derek.girlfriend-names");
        String gfName = names.isEmpty() ? "Kayleigh" : names.get(rng().nextInt(names.size()));
        List<String> skins = plugin.getConfig().getStringList("friends.derek.girlfriend-skins");
        NpcBody.Skin gfSkin = NpcBody.Skin.of(skins.isEmpty() ? null : skins.get(rng().nextInt(skins.size())));

        Scene s = new Scene();
        Actor[] d = new Actor[1];
        Actor[] g = new Actor[1];
        s.at(0.0, () -> Actor.narrate(start, "*Someone is jogging over. Very excited. About your horse.*"))
         .at(0.5, () -> { d[0] = actor(s, "derek", start); d[0].walkTo(ground(hl.clone().add(away.clone().multiply(2.5))), 0.25); })
         .at(1.5, () -> d[0].say("YO. is that a Mustang??"))
         .at(4.5, () -> { d[0].face(horse.isValid() ? horse.getLocation() : hl); d[0].say("...no. it's a horse. still. respect."); })
         .at(6.5, () -> d[0].say("can I ride it? I'm a great driver. ask anyone. actually don't ask anyone."))
         .at(8.5, () -> {
             g[0] = s.cast(Actor.spawn(gfStart, Component.text(gfName, NamedTextColor.LIGHT_PURPLE), gfSkin));
             g[0].say("DEREK.");
         })
         .at(9.5, () -> { d[0].face(g[0].loc()); d[0].say("oh no"); })
         .at(10.5, () -> { g[0].say("you said you were at the GYM"); g[0].walkTo(d[0].loc(), 0.22); })
         .at(12.5, () -> d[0].say("babe it's a HORSE. look at it!"))
         .at(14.0, () -> g[0].say("we're leaving. NOW."))
         .at(15.0, () -> {
             Location dropAt = d[0].loc();
             dropRevival(dropAt, Items.Kind.DEREK_PHONE);
             d[0].walkTo(exit, 0.3);
             g[0].walkTo(exit, 0.3);
             Actor.narrate(dropAt, "*Derek dropped his phone. It's buzzing. A lot.*");
         })
         .at(16.0, () -> d[0].say("I'LL TEXT YOU GUYS"))
         .at(18.5, () -> { d[0].poof(Particle.CLOUD); g[0].poof(Particle.CLOUD); })
         .endAfter(19)
         .start();
    }

    // ================================================================ LANDON: first music disc played

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onJukebox(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        Block b = e.getClickedBlock();
        ItemStack item = e.getItem();
        if (b == null || b.getType() != Material.JUKEBOX || item == null || !item.getType().name().startsWith("MUSIC_DISC")) return;
        if (!canTrigger("landon")) return;
        markTriggered("landon");
        Location at = b.getLocation().add(0.5, 1, 0.5);
        later(1.5, () -> landonScene(at, e.getPlayer().getLocation()));
    }

    public void landonScene(Location music, Location viewer) {
        Friend landon = friend("landon");
        dev.friendnpcs.friends.Landon ld = (dev.friendnpcs.friends.Landon) landon;
        Vector toViewer = flatDir(music, viewer);
        Vector side = new Vector(-toViewer.getZ(), 0, toViewer.getX());
        Location stage = ground(music.clone().add(toViewer.clone().multiply(3)));
        Location lSpot = ground(stage.clone().add(side.clone().multiply(0.8)));
        Location bSpot = ground(stage.clone().subtract(side.clone().multiply(0.8)));
        Location exit = ground(stage.clone().add(side.clone().multiply(14)));
        Location in = ground(stage.clone().subtract(side.clone().multiply(10)));
        Component bfName = Component.text(ld.bfName(), NamedTextColor.BLUE);
        NpcBody.Skin bfSkin = NpcBody.Skin.of(landon.config().getString("boyfriend-skin", ""), "landon_bf");

        Scene s = new Scene();
        Actor[] l = new Actor[1];
        Actor[] b = new Actor[1];
        boolean[] dancing = {false};
        s.at(0.0, () -> Actor.narrate(stage, "*Two people are speed-walking toward the music, phones out.*"))
         .at(0.5, () -> {
             l[0] = actor(s, "landon", in);
             b[0] = s.cast(Actor.spawn(in.clone().add(side.clone().multiply(-1)), bfName, bfSkin));
             l[0].walkTo(lSpot, 0.3);
             b[0].walkTo(bSpot, 0.3);
         })
         .at(1.0, () -> l[0].say("OMG this song is trending right now"))
         .at(3.0, () -> b[0].say("babe. BABE. we have to do the dance"))
         .at(4.5, () -> { l[0].face(viewer); b[0].face(viewer); l[0].say("you. hold the phone. landscape. no, portrait."); })
         .at(6.0, () -> { dancing[0] = true; l[0].say("ok go. 5, 6, 7, 8"); })
         .everyTick(() -> {
             if (!dancing[0] || l[0] == null) return;
             int t = s.tick();
             if (t % 10 == 0) { l[0].launch(new Vector(0, 0.42, 0)); l[0].swing(); }
             if (t % 10 == 5) { b[0].launch(new Vector(0, 0.42, 0)); b[0].swing(); }
             if (t % 4 == 0) {
                 l[0].face(l[0].loc().clone().add(Math.cos(t / 3.0), 0, Math.sin(t / 3.0)));
                 b[0].face(b[0].loc().clone().add(-Math.cos(t / 3.0), 0, -Math.sin(t / 3.0)));
             }
         })
         .at(10.0, () -> {
             dancing[0] = false;
             // The transition.
             stage.getWorld().spawnParticle(Particle.FIREWORK, stage.clone().add(0, 1, 0), 40, 0.6, 0.8, 0.6, 0.05);
             Location a = l[0].loc(), c = b[0].loc();
             l[0].remove();
             b[0].remove();
             l[0] = actor(s, "landon", c);
             b[0] = s.cast(Actor.spawn(a, bfName, bfSkin));
             l[0].face(viewer);
             b[0].face(viewer);
         })
         .at(10.5, () -> b[0].say("THE TRANSITION. did you get the transition??"))
         .at(12.5, () -> l[0].say("posting it. we're going home to watch it get 12 views."))
         .at(14.5, () -> {
             dropRevival(l[0].loc(), Items.Kind.COUCH_CUSHION);
             Actor.narrate(l[0].loc(), "*Landon dropped a couch cushion. It smells like... herbs.*");
             l[0].walkTo(exit, 0.3);
             b[0].walkTo(exit, 0.3);
         })
         .at(15.5, () -> b[0].say("follow us btw"))
         .at(18.0, () -> { l[0].poof(Particle.CAMPFIRE_COSY_SMOKE); b[0].poof(Particle.CAMPFIRE_COSY_SMOKE); })
         .endAfter(18.5)
         .start();
    }

    // ================================================================ ALEX: found in a Trial Chamber

    private List<Structure> alexStructures() {
        List<Structure> out = new ArrayList<>();
        for (String key : plugin.getConfig().getStringList("intros.alex-found-in")) {
            NamespacedKey k = NamespacedKey.fromString(key);
            Structure st = k == null ? null : Registry.STRUCTURE.get(k);
            if (st != null) out.add(st);
        }
        return out;
    }

    private void scanStructures() {
        basement.tick();
        if (!canTrigger("alex")) return;
        List<Structure> wanted = alexStructures();
        if (wanted.isEmpty()) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location l = p.getLocation();
            for (Structure st : wanted) {
                for (GeneratedStructure gs : l.getWorld().getStructures(l.getBlockX() >> 4, l.getBlockZ() >> 4, st)) {
                    if (gs.getBoundingBox().contains(l.toVector())) {
                        markTriggered("alex");
                        alexScene(p.getLocation(), p);
                        return;
                    }
                }
            }
        }
    }

    public void alexScene(Location eye, Player p) {
        Vector fwd = eye.getDirection().setY(0);
        if (fwd.lengthSquared() < 0.01) fwd = new Vector(0, 0, 1);
        fwd.normalize();
        Location spot = ground(eye.clone().add(fwd.clone().multiply(4)));
        Location exit = ground(spot.clone().add(fwd.clone().multiply(10)));
        Scene s = new Scene();
        Actor[] a = new Actor[1];
        s.at(0.0, () -> Actor.narrate(spot, "*You hear someone arguing with a vault.*"))
         .at(1.0, () -> { a[0] = actor(s, "alex", spot); a[0].face(eye); a[0].say("BRO. FINALLY. a human."); })
         .at(3.0, () -> a[0].say("I've been down here three days. these vaults are RIGGED."))
         .at(5.5, () -> a[0].say("forty keys. forty vaults. forty arrows."))
         .at(8.0, () -> {
             Location l = a[0].loc().add(0, 1.6, 0);
             l.getWorld().spawnParticle(Particle.CLOUD, l, 15, 0.2, 0.1, 0.2, 0.02);
             a[0].say("*pops a Zyn* ok. I'm done. I'm cashing out. for real this time.");
         })
         .at(10.5, () -> {
             a[0].face(eye);
             a[0].say("here. build me a real casino and I'll pull up. the house always wins, so I'm gonna BE the house.");
             if (p != null && p.isOnline()) Friend.give(p, Items.create(Items.Kind.ALEX_IOU));
             else dropRevival(a[0].loc(), Items.Kind.ALEX_IOU);
         })
         .at(13.0, () -> { a[0].say("the Civic's parked outside. somewhere. I'll find it."); a[0].walkTo(exit, 0.3); })
         .at(15.5, () -> a[0].poof(Particle.CLOUD))
         .endAfter(16)
         .start();
    }

    // ================================================================ rituals (moving in)

    @EventHandler(priority = EventPriority.HIGH)
    public void onRitualBlock(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        Block b = e.getClickedBlock();
        ItemStack hand = e.getItem();
        Items.Kind kind = Items.kindOf(hand);
        if (b == null || kind == null) return;
        Player p = e.getPlayer();

        switch (kind) {
            case COOPER_TOTEM -> {
                e.setCancelled(true);
                if (b.getType() != Material.CARVED_PUMPKIN || b.getRelative(BlockFace.DOWN).getType() != Material.HAY_BLOCK) {
                    Screen.bar(p, Component.text("Right-click a Carved Pumpkin sitting on a Hay Bale.", NamedTextColor.GOLD));
                    return;
                }
                if (alreadyHere(p, "cooper")) return;
                hand.setAmount(hand.getAmount() - 1);
                Block hay = b.getRelative(BlockFace.DOWN);
                Location home = hay.getLocation().add(0.5, 0, 0.5);
                home.setYaw(p.getLocation().getYaw() + 180);
                b.setType(Material.AIR);
                hay.setType(Material.AIR);
                b.getWorld().strikeLightningEffect(home);
                moveIn("cooper", home);
                Component dad = Component.text(friend("cooper").config().getString("dad-name", "Cooper's Dad"), NamedTextColor.DARK_GREEN);
                later(1.5, () -> friend("cooper").say("I'M BACK!! did I miss dinner?"));
                later(3.5, () -> speak(home, dad, "COOPER. CHORES."));
                later(5.0, () -> friend("cooper").say("COMING DAD"));
            }
            case ALEX_IOU -> {
                e.setCancelled(true);
                if (b.getType() != Material.EMERALD_BLOCK || !hasAdjacent(b, Material.LEVER)) {
                    Screen.bar(p, Component.text("Right-click an Emerald Block with a Lever on it.", NamedTextColor.GREEN));
                    return;
                }
                if (alreadyHere(p, "alex")) return;
                hand.setAmount(hand.getAmount() - 1);
                Location home = p.getLocation();
                b.getWorld().spawnParticle(Particle.CLOUD, home.clone().add(0, 1, 0), 40, 0.6, 0.8, 0.6, 0.02);
                b.getWorld().playSound(home, Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1.5f);
                moveIn("alex", home);
                later(1.5, () -> friend("alex").say("you built me a CASINO?? I'm never leaving."));
                later(3.5, () -> friend("alex").say("first spin's on you though"));
            }
            case GAMING_CHAIR -> {
                e.setCancelled(true);
                if (!Tag.STAIRS.isTagged(b.getType()) || !hasAdjacent(b, Material.REDSTONE_LAMP)) {
                    Screen.bar(p, Component.text("Right-click stairs that have a Redstone Lamp next to them.", NamedTextColor.AQUA));
                    return;
                }
                hand.setAmount(hand.getAmount() - 1);
                Location home = b.getLocation().add(0.5, 0.5, 0.5);
                Block lamp = adjacent(b, Material.REDSTONE_LAMP);
                if (lamp != null) {
                    Vector v = lamp.getLocation().toVector().subtract(b.getLocation().toVector());
                    home.setYaw((float) Math.toDegrees(Math.atan2(-v.getX(), v.getZ())));
                }
                data().set("intro.luke.found", 1);
                moveIn("luke", home);
                Bukkit.broadcast(Component.text(friend("luke").name() + " joined the game", NamedTextColor.YELLOW));
                later(1.5, () -> friend("luke").say("ok this setup is mid but I'll make it work"));
            }
            case COUCH_CUSHION -> {
                e.setCancelled(true);
                Block other = Tag.STAIRS.isTagged(b.getType()) ? adjacentStairs(b) : null;
                if (other == null) {
                    Screen.bar(p, Component.text("Right-click one of two stairs placed side by side.", NamedTextColor.LIGHT_PURPLE));
                    return;
                }
                if (alreadyHere(p, "landon")) return;
                hand.setAmount(hand.getAmount() - 1);
                float yaw = seatYaw(b);
                Location home = b.getLocation().add(0.5, 0.5, 0.5);
                home.setYaw(yaw);
                Location bfSeat = other.getLocation().add(0.5, 0.5, 0.5);
                bfSeat.setYaw(yaw);
                ((dev.friendnpcs.friends.Landon) friend("landon")).setBfSeat(bfSeat);
                b.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, home.clone().add(0, 1, 0), 12, 0.6, 0.4, 0.6, 0.01);
                moveIn("landon", home);
                later(1.5, () -> friend("landon").say("ok this couch is actually perfect"));
                later(3.5, () -> friend("landon").say("we're never getting up. this is our life now."));
            }
            default -> { }
        }
    }

    /** Another stairs block directly beside this one (same height), forming a couch. */
    private static Block adjacentStairs(Block b) {
        for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Block n = b.getRelative(f);
            if (Tag.STAIRS.isTagged(n.getType())) return n;
        }
        return null;
    }

    /** Which way someone sitting on these stairs faces (away from the backrest). */
    private static float seatYaw(Block stairs) {
        if (stairs.getBlockData() instanceof org.bukkit.block.data.type.Stairs st) {
            BlockFace look = st.getFacing().getOppositeFace();
            return switch (look) {
                case SOUTH -> 0f;
                case WEST -> 90f;
                case NORTH -> 180f;
                default -> -90f;
            };
        }
        return 0f;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPhoneOnHorse(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (!Items.is(hand, Items.Kind.DEREK_PHONE)) return;
        Entity clicked = e.getRightClicked();
        if (dev.friendnpcs.Cars.isCar(clicked)) return;
        e.setCancelled(true);
        if (!(clicked instanceof AbstractHorse h) || h instanceof Llama || !h.isTamed()) {
            Screen.bar(p, Component.text("Right-click a horse you've tamed.", NamedTextColor.RED));
            return;
        }
        if (alreadyHere(p, "derek")) return;
        hand.setAmount(hand.getAmount() - 1);
        Location home = p.getLocation();
        moveIn("derek", home);
        h.getWorld().playSound(h.getLocation(), Sound.ENTITY_HORSE_ANGRY, 1f, 1f);
        later(1.5, () -> friend("derek").say("is that a— okay. I'm staying here."));
        later(3.5, () -> friend("derek").say("nobody tell them where I am"));
    }

    private boolean alreadyHere(Player p, String id) {
        if (data().home(id) == null) return false;
        p.sendMessage(Component.text(friend(id).name() + " already lives here. (/friends sethome to move them)", NamedTextColor.GRAY));
        return true;
    }

    private static boolean hasAdjacent(Block b, Material m) {
        return adjacent(b, m) != null;
    }

    private static Block adjacent(Block b, Material m) {
        for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN}) {
            Block n = b.getRelative(f);
            if (n.getType() == m) return n;
        }
        return null;
    }

    // ================================================================ admin: force an intro

    /** /friends intro <id>: plays the intro around the admin. Cooper's spawns a real Wither. */
    public String forceIntro(String id, Location where, Player p) {
        Vector fwd = where.getDirection().setY(0);
        if (fwd.lengthSquared() < 0.01) fwd = new Vector(0, 0, 1);
        fwd.normalize();
        switch (id) {
            case "cooper" -> {
                Location at = ground(where.clone().add(fwd.multiply(12)));
                Wither w = where.getWorld().spawn(at, Wither.class, Wither::enterInvulnerabilityPhase);
                cooperScene(w, where);
                return "A Wither is charging up 12 blocks in front of you. Good luck.";
            }
            case "derek" -> {
                Horse h = where.getWorld().spawn(ground(where.clone().add(2, 0, 0)), Horse.class, hz -> {
                    hz.setTamed(true);
                    if (p != null) hz.setOwner(p);
                });
                derekScene(h, where);
                return "Spawned a tamed horse and started Derek's intro.";
            }
            case "landon" -> {
                landonScene(where.clone().add(fwd.clone().multiply(4)), where);
                return "Started Landon's intro.";
            }
            case "alex" -> {
                alexScene(where, p);
                return "Started Alex's intro.";
            }
            case "luke" -> {
                Location seat = basement.ensureBuilt();
                return seat == null ? "Couldn't build Luke's basement (see console)."
                        : "Luke's basement is at " + seat.getBlockX() + " " + seat.getBlockY() + " " + seat.getBlockZ()
                        + " in " + seat.getWorld().getName() + ".";
            }
            default -> {
                return "Unknown friend.";
            }
        }
    }

    World mainWorld() {
        return Bukkit.getWorlds().getFirst();
    }
}
