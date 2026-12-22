package dev.friendnpcs.friends;

import dev.friendnpcs.FriendNPCsPlugin;
import dev.friendnpcs.Items;
import dev.friendnpcs.NpcBody;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Landon: lives on the couch with his boyfriend, scrolling TikTok. Also: brownies.
 * The boyfriend has no name on purpose ("???"), and Landon is vague about him.
 *  - He and his boyfriend sit side by side on their couch (two stairs).
 *  - Scroll with him (dialogue, or sneak + right-click): a random "trend" buff, every 5 minutes.
 *  - Give him 16 grass ("it's for a project"): Special Brownies.
 *  - Bring the prop he needs for their next TikTok: Ring Light + emeralds + friendship.
 *  - Big reward: a set of Matching Hoodies (Protection IV), one for you and one for your person.
 */
public final class Landon extends Friend {

    private NpcBody bf;
    private float homeYaw;
    private long nextBfLineMs = System.currentTimeMillis() + 30_000;
    private final Map<UUID, Long> scrollCooldown = new HashMap<>();

    public Landon(FriendNPCsPlugin plugin) {
        super(plugin, "landon", NamedTextColor.LIGHT_PURPLE);
    }

    public String bfName() {
        return cfg().getString("boyfriend-name", "???");
    }

    private Component bfComponent() {
        return Component.text(bfName(), NamedTextColor.BLUE);
    }

    // ---------------------------------------------------------------- body: two people on a couch

    @Override
    protected NpcBody createBody(Location home) {
        homeYaw = home.getYaw();
        double off = cfg().getDouble("sit-y-offset", 0.0);
        bf = NpcBody.sitter(bfSeat(home), off, id, bfComponent(), NpcBody.Skin.of(cfg().getString("boyfriend-skin", ""), "landon_bf"));
        return NpcBody.sitter(home, off, id, nameComponent(), skin());
    }

    /** The boyfriend's seat: saved by the couch ritual, otherwise the spot to Landon's right. */
    private Location bfSeat(Location home) {
        String w = data().getString("landon.bf.world", null);
        World world = w == null ? null : org.bukkit.Bukkit.getWorld(w);
        if (world != null) {
            Location l = new Location(world, Double.parseDouble(data().getString("landon.bf.x", "0")),
                    Double.parseDouble(data().getString("landon.bf.y", "0")),
                    Double.parseDouble(data().getString("landon.bf.z", "0")));
            l.setYaw(home.getYaw());
            if (l.distanceSquared(home) < 9) return l;
        }
        double rad = Math.toRadians(home.getYaw());
        Location l = home.clone().add(Math.cos(rad), 0, Math.sin(rad));
        l.setYaw(home.getYaw());
        return l;
    }

    public void setBfSeat(Location l) {
        data().set("landon.bf.world", l.getWorld().getName());
        data().set("landon.bf.x", String.valueOf(l.getX()));
        data().set("landon.bf.y", String.valueOf(l.getY()));
        data().set("landon.bf.z", String.valueOf(l.getZ()));
    }

    @Override
    protected void onDespawning() {
        if (bf != null) bf.remove();
        bf = null;
    }

    @Override
    public boolean owns(Entity e) {
        return super.owns(e) || (bf != null && bf.owns(e));
    }

    @Override
    public void tick(long tick) {
        super.tick(tick);
        if (bf != null && !bf.isValid()) {
            lost();
        }
    }

    @Override
    protected void secondTick() {
        Player near = nearestPlayer(4);
        if (near != null) body.face(near.getLocation());
        else body.faceYaw(homeYaw);
        // Thumbs. Scrolling.
        if (rng().nextInt(2) == 0) body.swingArm();
        if (bf != null && rng().nextInt(3) == 0) bf.swingArm();
        if (rng().nextInt(25) == 0) {
            Location l = body.location().add(0, 1.6, 0);
            l.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, l, 2, 0.1, 0.1, 0.1, 0.01);
        }
        long now = System.currentTimeMillis();
        if (bf != null && now >= nextBfLineMs) {
            nextBfLineMs = now + rng().nextLong(50_000, 110_000);
            if (!nearbyPlayers(12).isEmpty()) bfSayAmbient(pick(lines("boyfriend-lines")));
        }
    }

    private void bfSay(String line) {
        if (bf != null && line != null) sayAs(bfComponent(), bf.location(), line.replace("{name}", name()));
    }

    private void bfSayAmbient(String line) {
        if (bf != null && line != null) sayAmbientAs(bfComponent(), bf.location(), line.replace("{name}", name()));
    }

    // ---------------------------------------------------------------- interaction

    @Override
    protected void onGhostNearby(Player ghost) {
        super.onGhostNearby(ghost);
        if (bf != null && bf.isValid()) {
            Location here = bf.location();
            Location g = ghost.getLocation();
            double dx = here.getX() - g.getX(), dz = here.getZ() - g.getZ();
            bf.faceYaw((float) Math.toDegrees(Math.atan2(-dx, dz)) + rng().nextFloat(-25f, 25f));
            here.getWorld().spawnParticle(Particle.SPLASH, here.clone().add(0, 1.8, 0), 4, 0.25, 0.15, 0.25, 0.03);
        }
    }

    @Override
    public void scareInteraction(Player p, Entity clicked) {
        if (bf != null && bf.owns(clicked)) {
            onGhostNearby(p);
            plugin.ghost().repel(p, bfComponent(), bf.location(), plugin.ghost().scaredLine("landon_bf"));
            return;
        }
        super.scareInteraction(p, clicked);
    }

    @Override
    public void interactWith(Player p, Entity clicked) {
        if (bf != null && bf.owns(clicked) && !p.isSneaking() && Items.kindOf(p.getInventory().getItemInMainHand()) == null) {
            bf.face(p.getLocation());
            bfSay(pick(lines("boyfriend-greet-lines")));
        }
        super.interactWith(p, clicked);
    }

    @Override
    public void hitBy(Player p, Entity hitEntity) {
        if (bf != null && bf.owns(hitEntity)) {
            bf.hurtAnimation();
            String bl = pick(lines("boyfriend-hit-lines"));
            if (bl != null) Friend.showFightLine(p, bfComponent(), bl.replace("{name}", name()));
            Friend.showFightLine(p, nameComponent(), "HEY. not him. hit me instead. actually don't.");
            return;
        }
        super.hitBy(p, hitEntity);
    }

    @Override
    protected void onKnockedOut(Player p) {
        String bl = pick(lines("boyfriend-scold-lines"));
        if (bl != null) Friend.showFightLine(p, bfComponent(), bl.replace("{name}", name()));
    }

    @Override
    protected void onInteract(Player p, ItemStack hand, boolean sneaking) {
        int grassNeeded = cfg().getInt("grass-per-batch", 16);
        if (hand.getType() == Material.SHORT_GRASS && Items.kindOf(hand) == null) {
            if (countPlain(p.getInventory(), Material.SHORT_GRASS) < grassNeeded) {
                sayTo(p, "I need like " + grassNeeded + " of those. it's for a project.");
                return;
            }
            removePlain(p.getInventory(), Material.SHORT_GRASS, grassNeeded);
            give(p, Items.create(Items.Kind.SPECIAL_BROWNIE, cfg().getInt("brownies-per-batch", 2)));
            say(pick(lines("grass-lines")));
            gainFriendship(p, 3, "landon-grass", 120_000);
            return;
        }

        Request req = filmRequest();
        if (hand.getType() == req.material() && Items.kindOf(hand) == null) {
            if (countPlain(p.getInventory(), req.material()) < req.amount()) {
                sayTo(p, "we need " + req.itemName() + ". the vision is very specific.");
                return;
            }
            removePlain(p.getInventory(), req.material(), req.amount());
            say(pick(lines("film-done-lines")));
            bfSay("this one's gonna do numbers");
            give(p, Items.create(Items.Kind.RING_LIGHT), new ItemStack(Material.EMERALD, rng().nextInt(2, 6)));
            data().addFriendship(p.getUniqueId(), id, 10);
            showFriendship(p);
            hearts();
            newFilmRequest();
            return;
        }

        if (!sneaking && openDialogue(p)) return;
        scroll(p);
    }

    /** Scroll TikTok together: a random "trend" potion effect, once per cooldown. */
    private void scroll(Player p) {
        long now = System.currentTimeMillis();
        Long until = scrollCooldown.get(p.getUniqueId());
        if (until != null && now < until) {
            sayTo(p, "the algorithm needs to refresh. give it " + ((until - now) / 1000 + 1) + "s");
            return;
        }
        scrollCooldown.put(p.getUniqueId(), now + cfg().getLong("scroll-cooldown-seconds", 300) * 1000L);
        String line = pick(lines("trends"));
        String[] t = line == null ? new String[]{"speed", "120", "0", "a video of a guy running"} : line.split(":", 4);
        PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft(t[0].trim().toLowerCase()));
        int secs = Integer.parseInt(t[1].trim());
        int amp = Integer.parseInt(t[2].trim());
        String trend = t.length > 3 ? t[3].trim() : "something";
        if (type != null) p.addPotionEffect(new PotionEffect(type, secs * 20, amp));
        sayTo(p, "LOOK at this. " + trend + ". we have to try it");
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
        gainFriendship(p, 1, "landon-scroll", 60_000);
    }

    public Request filmRequest() {
        Request r = Request.parse(data().getString("landon.request", null));
        return r != null ? r : newFilmRequest();
    }

    private Request newFilmRequest() {
        Request r = Request.parse(pick(lines("film-requests")));
        if (r == null) r = new Request(Material.GLOW_INK_SAC, 8, "the ring light died");
        data().set("landon.request", r.serialize());
        return r;
    }

    @Override
    public Map<String, String> placeholders(Player p) {
        Map<String, String> m = super.placeholders(p);
        Request r = filmRequest();
        m.put("bf", bfName());
        m.put("film_problem", r.text());
        m.put("film_item", r.itemName());
        return m;
    }

    @Override
    public void dialogueAction(Player p, String action) {
        switch (action) {
            case "scroll" -> scroll(p);
            case "film" -> {
                Request r = filmRequest();
                sayTo(p, r.text() + ". bring us " + r.itemName() + " (just hand it to me)");
            }
            case "bf" -> bfSay(pick(lines("boyfriend-lines")));
            default -> super.dialogueAction(p, action);
        }
    }

    @Override
    protected Items.Kind token() {
        return Items.Kind.RING_LIGHT;
    }

    @Override
    protected String carKeyLine() {
        return "okay you're officially in the group chat now. here. the keys. don't be weird about the smell.";
    }

    @Override
    protected void giveBigReward(Player p) {
        give(p, Items.create(Items.Kind.HOODIE_PINK), Items.create(Items.Kind.HOODIE_BLUE));
        say("matching hoodies. one for you, one for your person. don't be weird about it.");
        bfSay("we have the same ones. we're iconic.");
    }

    @Override
    protected List<ItemStack> knockoutLoot() {
        List<ItemStack> l = new ArrayList<>();
        l.add(chance(0.25, Items.create(Items.Kind.RING_LIGHT)));
        l.add(chance(0.5, Items.create(Items.Kind.SPECIAL_BROWNIE, rng().nextInt(1, 3))));
        l.add(some(Material.SHORT_GRASS, 4, 8));
        l.add(some(Material.GLOW_INK_SAC, 1, 2));
        return l;
    }
}
