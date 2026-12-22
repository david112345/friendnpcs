package dev.friendnpcs.friends;

import dev.friendnpcs.Casino;
import dev.friendnpcs.FriendNPCsPlugin;
import dev.friendnpcs.Items;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import dev.friendnpcs.NpcBody;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Mule;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Alex: gambling, Zyn and snus, and a brand-new Civic he keeps modding.
 *  - Right-click: open Alex's Casino (slots for emeralds, buy tins of Zyn).
 *  - Give the Civic part he's asking for: Civic Key + emeralds + friendship.
 *  - Give a tin of Zyn: big friendship + a free spin.
 *  - Sneak + right-click: what the Civic needs right now.
 *  - Big reward: "Alex's Civic", a tamed mule with a chest. Reliable. Gets you there.
 */
public final class Alex extends WalkingFriend {

    private final Set<UUID> freeSpins = new HashSet<>();

    public Alex(FriendNPCsPlugin plugin) {
        super(plugin, "alex", NamedTextColor.GREEN);
    }

    // ---------------------------------------------------------------- his little followers
    // A crowd of tiny girls that trails him everywhere. Count, names, what he calls them and their
    // skins are all under friends.alex.followers in config.yml.

    private final List<NpcBody> followers = new ArrayList<>();
    private final List<String> followerNames = new ArrayList<>();
    private long nextFollowerLineMs;

    private ConfigurationSection fcfg() {
        ConfigurationSection c = cfg().getConfigurationSection("followers");
        return c != null ? c : new org.bukkit.configuration.MemoryConfiguration();
    }

    /** The followers' names, in seat order. */
    public List<String> crewNames() {
        return new ArrayList<>(followerNames);
    }

    /** What Alex calls them, e.g. "the 9". */
    public String crewName() {
        return fcfg().getString("group-name", "the " + followers.size());
    }

    @Override
    protected void onSpawned() {
        if (!fcfg().getBoolean("enabled", true)) return;
        int n = Math.max(0, Math.min(20, fcfg().getInt("count", 9)));
        List<String> names = new ArrayList<>(fcfg().getStringList("names"));
        java.util.Collections.shuffle(names);
        List<String> skins = fcfg().getStringList("skins");
        double scale = fcfg().getDouble("scale", 1.0);
        Location c = body.location();
        for (int i = 0; i < n; i++) {
            String name = i < names.size() ? names.get(i) : "girl #" + (i + 1);
            NpcBody.Skin look = skins.isEmpty()
                    ? NpcBody.Skin.of(null, "girl" + (1 + i % 3))
                    : NpcBody.Skin.of(skins.get(i % skins.size()));
            NpcBody b = NpcBody.walker(slot(c, i, n), id, Component.text(name, NamedTextColor.LIGHT_PURPLE), look);
            b.setScale(scale);
            followers.add(b);
            followerNames.add(name);
        }
        nextFollowerLineMs = System.currentTimeMillis() + rng().nextLong(30_000, 70_000);
    }

    @Override
    protected void onDespawning() {
        for (NpcBody b : followers) b.remove();
        followers.clear();
        followerNames.clear();
    }

    @Override
    public boolean owns(Entity e) {
        if (super.owns(e)) return true;
        for (NpcBody b : followers) if (b.owns(e)) return true;
        return false;
    }

    private int followerIndex(Entity e) {
        for (int i = 0; i < followers.size(); i++) if (followers.get(i).owns(e)) return i;
        return -1;
    }

    /** Where follower i stands: a loose ring behind and around him. */
    private static Location slot(Location c, int i, int n) {
        double a = Math.toRadians(c.getYaw() + 90 + 360.0 * i / Math.max(1, n));
        double r = 1.6 + (i % 3) * 0.5;
        return c.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r);
    }

    @Override
    public void tick(long tick) {
        super.tick(tick);
        if (body == null) return;
        for (NpcBody b : followers) b.sync();
        if (tick % 10 == 0) followTick();
    }

    private void followTick() {
        Location c = body.location();
        int n = followers.size();
        for (int i = 0; i < n; i++) {
            NpcBody b = followers.get(i);
            if (!b.isValid()) continue;
            Location here = b.location();
            if (here.getWorld() != c.getWorld() || here.distanceSquared(c) > 20 * 20) {
                b.teleport(slot(c, i, n));
                continue;
            }
            Location want = slot(c, i, n);
            if (here.distanceSquared(want) > 1.2 * 1.2) b.moveTo(want, 1.25);
            else {
                b.stop();
                if (rng().nextInt(6) == 0) b.face(c);
            }
        }
        long now = System.currentTimeMillis();
        if (now >= nextFollowerLineMs && !followers.isEmpty() && !nearbyPlayers(12).isEmpty()) {
            nextFollowerLineMs = now + rng().nextLong(45_000, 100_000);
            if (rng().nextBoolean()) {
                String line = pick(lines("crew-lines"));
                if (line != null) sayAmbient(line.replace("{crew}", crewName()));
            } else {
                int i = rng().nextInt(followers.size());
                String line = pick(lines("follower-lines"));
                if (line != null) sayAmbientAs(Component.text(followerNames.get(i), NamedTextColor.LIGHT_PURPLE),
                        followers.get(i).location(), line);
            }
        }
    }

    @Override
    protected void onGhostNearby(Player ghost) {
        super.onGhostNearby(ghost);
        Location g = ghost.getLocation();
        for (NpcBody b : followers) {
            if (!b.isValid()) continue;
            Location here = b.location();
            double dx = here.getX() - g.getX(), dz = here.getZ() - g.getZ();
            double len = Math.hypot(dx, dz);
            if (len < 0.01) { dx = 1; dz = 0; len = 1; }
            b.moveTo(new Location(here.getWorld(), here.getX() + (dx / len) * 7.0, here.getY(), here.getZ() + (dz / len) * 7.0), 1.4);
            here.getWorld().spawnParticle(Particle.SPLASH, here.clone().add(0, 1.7, 0), 3, 0.2, 0.15, 0.2, 0.03);
        }
    }

    @Override
    public void scareInteraction(Player p, Entity clicked) {
        int i = followerIndex(clicked);
        if (i < 0) {
            super.scareInteraction(p, clicked);
            return;
        }
        onGhostNearby(p);
        plugin.ghost().repel(p, Component.text(followerNames.get(i), NamedTextColor.LIGHT_PURPLE),
                followers.get(i).location(), plugin.ghost().scaredLine("alex_girl"));
    }

    @Override
    public void interactWith(Player p, Entity clicked) {
        int i = followerIndex(clicked);
        if (i < 0) {
            super.interactWith(p, clicked);
            return;
        }
        followers.get(i).face(p.getLocation());
        String line = pick(lines("follower-lines"));
        if (line != null) sayAs(Component.text(followerNames.get(i), NamedTextColor.LIGHT_PURPLE),
                followers.get(i).location(), line);
    }

    @Override
    public void hitBy(Player p, Entity hitEntity) {
        int i = followerIndex(hitEntity);
        if (i < 0) {
            super.hitBy(p, hitEntity);
            return;
        }
        Friend.showFightLine(p, Component.text(followerNames.get(i), NamedTextColor.LIGHT_PURPLE),
                pick(List.of("ALEX", "ow?? ALEX", "he hit me", "rude")));
        Friend.showFightLine(p, nameComponent(),
                pick(List.of("yo. hands off " + crewName(), "touch " + crewName() + " again and see what happens")));
        super.hitBy(p, body.skin()); // counts as hitting Alex
    }

    public Request civicRequest() {
        Request r = Request.parse(data().getString("alex.request", null));
        if (r == null) r = newRequest();
        return r;
    }

    private Request newRequest() {
        Request r = Request.parse(pick(lines("civic-requests")));
        if (r == null) r = new Request(Material.IRON_INGOT, 8, "the Civic needs a new exhaust");
        data().set("alex.request", r.serialize());
        return r;
    }

    public boolean consumeFreeSpin(Player p) {
        return freeSpins.remove(p.getUniqueId());
    }

    public boolean hasFreeSpin(Player p) {
        return freeSpins.contains(p.getUniqueId());
    }

    @Override
    protected void onInteract(Player p, ItemStack hand, boolean sneaking) {
        pause(8000);
        if (dev.friendnpcs.CashTable.seated(p)) {
            dev.friendnpcs.CashTable.reopen(p);
            return;
        }
        if (dev.friendnpcs.Poker.seated(p)) {
            dev.friendnpcs.Poker.reopen(p);
            return;
        }

        if (Items.is(hand, Items.Kind.MANGO_POD)) {
            hand.setAmount(hand.getAmount() - 1);
            say(pick(lines("pod-gift-lines")));
            freeSpins.add(p.getUniqueId());
            body.location().getWorld().spawnParticle(Particle.CLOUD, body.location().add(0, 1.7, 0), 12, 0.2, 0.1, 0.2, 0.02);
            gainFriendship(p, 8, "alex-pod", 60_000);
            return;
        }

        Request req = civicRequest();
        if (hand.getType() == req.material() && Items.kindOf(hand) == null) {
            if (countPlain(p.getInventory(), req.material()) < req.amount()) {
                sayTo(p, "I need " + req.itemName() + ", not a sample size");
                return;
            }
            removePlain(p.getInventory(), req.material(), req.amount());
            say(pick(lines("civic-done-lines")));
            give(p, Items.create(Items.Kind.CIVIC_KEY), new ItemStack(Material.EMERALD, rng().nextInt(2, 6)));
            data().addFriendship(p.getUniqueId(), id, 10);
            showFriendship(p);
            hearts();
            newRequest();
            return;
        }

        if (!sneaking && openDialogue(p)) return;
        Casino.open(p, this);
    }

    @Override
    public Map<String, String> placeholders(Player p) {
        Map<String, String> m = super.placeholders(p);
        Request r = civicRequest();
        m.put("civic_problem", r.text());
        m.put("civic_part", r.itemName());
        m.put("pod_cost", String.valueOf(podCost()));
        return m;
    }

    @Override
    public void dialogueAction(Player p, String action) {
        switch (action) {
            case "casino" -> Casino.open(p, this);
            case "civic" -> {
                Request r = civicRequest();
                sayTo(p, r.text() + ". bring me " + r.itemName() + " (just hand it to me)");
            }
            case "free_spin" -> freeSpins.add(p.getUniqueId());
            default -> super.dialogueAction(p, action);
        }
    }

    /** Called by the casino after each spin. */
    public void reactToSpin(Player p, int payout, int bet, boolean jackpot) {
        if (jackpot) {
            say(pick(lines("jackpot-lines")));
            give(p, Items.create(Items.Kind.CIVIC_KEY));
        } else if (payout > bet) {
            if (rng().nextInt(2) == 0) sayTo(p, pick(lines("win-lines")));
        } else if (payout == 0) {
            if (rng().nextInt(3) == 0) sayTo(p, pick(lines("lose-lines")));
        }
        // Being his gambling buddy counts for something.
        gainFriendship(p, 1, "alex-spin", 30_000);
    }

    public int podCost() {
        return cfg().getInt("pod-cost-emeralds", 2);
    }

    @Override
    protected Items.Kind token() {
        return Items.Kind.CIVIC_KEY;
    }

    @Override
    protected void giveBigReward(Player p) {
        Mule civic = p.getWorld().spawn(p.getLocation(), Mule.class, m -> {
            m.customName(Component.text("Alex's Civic", NamedTextColor.GREEN));
            m.setCustomNameVisible(true);
            m.setTamed(true);
            m.setOwner(p);
            m.setAdult();
            m.setCarryingChest(true);
            m.getInventory().setSaddle(new ItemStack(Material.SADDLE));
            var hp = m.getAttribute(Attribute.MAX_HEALTH);
            if (hp != null) hp.setBaseValue(30);
            m.setHealth(30);
            var speed = m.getAttribute(Attribute.MOVEMENT_SPEED);
            if (speed != null) speed.setBaseValue(0.28);
            m.setJumpStrength(0.6);
        });
        civic.getWorld().playSound(civic.getLocation(), Sound.ENTITY_DONKEY_AMBIENT, 1f, 1f);
        say("she's yours. brand new, 200 miles on her. if you curb the wheels I'm taking her back.");
    }

    @Override
    protected List<ItemStack> knockoutLoot() {
        List<ItemStack> l = new ArrayList<>();
        l.add(chance(0.25, Items.create(Items.Kind.CIVIC_KEY)));
        l.add(some(Material.EMERALD, 1, 3));
        l.add(some(Material.GOLD_NUGGET, 2, 5));
        l.add(chance(0.5, Items.create(Items.Kind.MANGO_POD)));
        return l;
    }
}
