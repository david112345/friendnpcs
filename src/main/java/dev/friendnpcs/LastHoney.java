package dev.friendnpcs;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.data.BlockData;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Bee;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Stay a while. He stops fighting and looks after you: inside his candles he heals you, and honey rises up your body while he does.
 * Honey slows you down, and hitting him knocks some of it off. The deeper you were, the more that hit hurts him, and past the waist his
 * bees leave you alone, so there's always a reason to let him go on a bit longer. Let it close over your face and you live there now.
 * He never gets angry. As his health drops he just can't bear you leaving.
 */
final class LastHoney extends LastPhase {

    /** Up to here on someone, out of 1. */
    private static final double FEET = 0.05, WAIST = 0.4, CHEST = 0.7;
    private static final double A_HIT = 0.25; // how much honey one hit knocks off
    private static final int KEPT = 84;       // ticks from the honey closing to the end
    private static final Color AMBER = Color.fromRGB(0xF2B233), ANGRY = Color.fromRGB(0xFF3030);
    private static final TextColor GOLD = TextColor.color(0xF2B233);
    private static final String[] NAMES = {"Barb", "Denise", "Bea", "Linda", "Queenie", "Sharon", "Maya", "Dolores", "Trish", "Pam"};

    /** Someone he's looking after. */
    private static final class Guest {
        final BossBar bar = BossBar.bossBar(Component.empty(), 0, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        final List<BlockDisplay> jar = new ArrayList<>(), wax = new ArrayList<>();
        Location drawnAt;
        double honey, drawn, slowed;
        int level, lastHit = -100, lastSting, sting = 30, lid, kept, pulls, away, shallow, owed;
        float front;
        boolean toldDeep;
    }

    /** One of his girls. */
    private static final class Worker {
        Bee bee;
        String name;
        Location at;
        Vector v = new Vector(), dive;
        UUID mark;
        int wait, wind, flying;
        double side;
    }

    private final Map<UUID, Guest> guests = new HashMap<>();
    private final List<BlockDisplay> candles = new ArrayList<>(), walls = new ArrayList<>();
    private final List<Worker> bees = new ArrayList<>();
    private final NamespacedKey key;
    private int at, saidAt = -100, wall, begged, names = BossFight.rng().nextInt(NAMES.length);
    private UUID with;
    private int withUntil;

    LastHoney(BossFight f) {
        super(f);
        key = new NamespacedKey(f.plugin, "stay_a_while");
    }

    @Override
    String title() {
        return "STAY A WHILE";
    }

    @Override
    String subtitle() {
        return "hit him or the honey keeps rising";
    }

    /** 0 when this starts, 1 when he's about to lose you. */
    private double need() {
        return Math.max(0, Math.min(1, 1 - f.hp / (f.maxHp / 3)));
    }

    private double reach() {
        return 4.6 + 1.6 * need();
    }

    /** What a hit is worth to someone this deep in. */
    private static double worth(double honey) {
        return 0.15 + 4.4 * Math.pow(honey, 1.5);
    }

    private Guest guest(Player p) {
        return guests.computeIfAbsent(p.getUniqueId(), k -> {
            Guest g = new Guest();
            g.lastSting = at;
            g.sting = at + 30;
            p.showBossBar(g.bar);
            return g;
        });
    }

    // ================================================================ his room

    @Override
    void start() {
        f.contactDamage = 0;
        for (Entity e : new ArrayList<>(f.adds)) e.remove();
        f.adds.clear();
        if (f.body.getEquipment() != null) f.body.getEquipment().setItemInMainHand(new ItemStack(Material.HONEY_BOTTLE));
        BlockData candle = Bukkit.createBlockData("minecraft:yellow_candle[candles=3,lit=true]");
        for (int i = 0; i < 12; i++) {
            BlockDisplay d = block(candleSpot(i), candle, 15);
            shape(d, 0, new Vector3f(-0.65f, 0, -0.65f), new Vector3f(1.3f, 1.3f, 1.3f), 0);
            candles.add(d);
        }
        BlockData comb = Material.HONEYCOMB_BLOCK.createBlockData();
        for (int i = 0; i < 16; i++) walls.add(block(f.center.clone(), comb, 9));
        raise(0.4f);
        for (int i = 0; i < 3; i++) hire();
        f.say("Put that down, baby. Come sit.");
    }

    private Location candleSpot(int i) {
        double a = Math.toRadians(i * 30 + at * 0.4), r = reach();
        return f.pos.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r);
    }

    /** The comb round the edge of the arena. It only ever goes up. */
    private void raise(float high) {
        float r = (float) f.radius - 0.4f, wide = (float) (Math.PI * 2 * r / 16) + 0.15f;
        for (int i = 0; i < walls.size(); i++) {
            shape(walls.get(i), (float) (Math.PI * 2 * i / 16), new Vector3f(-wide / 2, 0, r), new Vector3f(wide, high, 0.25f), high < 1 ? 0 : 50);
        }
        if (high < 1) return;
        for (Player p : players()) {
            p.playSound(p.getLocation(), Sound.ITEM_HONEYCOMB_WAX_ON, 1.4f, 0.6f);
            p.playSound(p.getLocation(), Sound.BLOCK_WOODEN_DOOR_CLOSE, 1.2f, 0.6f);
        }
    }

    private BlockDisplay block(Location where, BlockData b, int light) {
        Location l = where.clone();
        l.setYaw(0);
        l.setPitch(0);
        return f.w.spawn(l, BlockDisplay.class, d -> {
            NpcBody.markOwned(d, "boss:" + f.friend.id);
            d.setPersistent(false);
            d.setBlock(b);
            d.setTeleportDuration(2);
            d.setBrightness(new Display.Brightness(light, light));
        });
    }

    /** A box whose near bottom corner is at {@code from}, all of it turned {@code turn} radians around where the display stands. */
    private static void shape(BlockDisplay d, float turn, Vector3f from, Vector3f size, int ticks) {
        Quaternionf q = new Quaternionf().rotateY(turn);
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(new Transformation(from.rotate(q), q, size, new Quaternionf()));
    }

    // ================================================================ every tick

    @Override
    void tick(int now) {
        at = now;
        double need = need();
        guests.entrySet().removeIf(e -> { // logged off: nobody calls release for them
            if (Bukkit.getPlayer(e.getKey()) != null) return false;
            clear(e.getValue().jar);
            clear(e.getValue().wax);
            return true;
        });
        for (Player p : players()) if (!p.isDead()) look(p, guest(p), need);
        walk(need);
        for (int i = 0; i < candles.size(); i++) candles.get(i).teleport(flat(candleSpot(i)));
        if (at % 8 == 0 && f.pos.getY() < f.floorY + 1) f.ringParticles(f.floorAt(f.pos), reach(), AMBER, 1f);
        bees(need);
        talk(need);
    }

    private static Location flat(Location l) {
        l.setYaw(0);
        l.setPitch(0);
        return l;
    }

    private boolean inReach(Location l) {
        return Math.hypot(l.getX() - f.pos.getX(), l.getZ() - f.pos.getZ()) <= reach() && Math.abs(l.getY() - f.pos.getY()) < 4.5;
    }

    /** One player's tick: pouring, or being kept. */
    private void look(Player p, Guest g, double need) {
        if (g.kept > 0) {
            keep(p, g);
            follow(p, g);
            return;
        }
        boolean near = inReach(p.getLocation());
        boolean pouring = near && at - g.lastHit > 22 - 10 * need;
        g.away = near ? 0 : g.away + 1;
        if (pouring) {
            g.honey = Math.min(1, g.honey + 0.0052 + 0.0048 * need);
            pour(p, g, need);
        } else if (!near && g.honey < 1) {
            g.honey = Math.max(0, g.honey - 0.0015);
        }
        if (g.honey >= 1) {
            g.lid = Math.max(1, g.lid + (pouring ? 1 : -1));
            lid(p, g, g.lid / (80 - 26 * need));
        }
        level(p, g);
        draw(g, 6);
        follow(p, g);
        slow(p, g);
        if (g.kept == 0 && p.getHealth() < 8 && !near && at % 60 == 0) {
            f.kit.note(p, Component.text("You're hurt. He'd fix that, you know.", GOLD));
        }
    }

    private void pour(Player p, Guest g, double need) {
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        double full = max == null ? 20 : max.getValue();
        if (at % (int) (10 - 3 * need) == 0 && p.getHealth() < full) {
            p.setHealth(Math.min(full, p.getHealth() + 1));
            if (at % 2 == 0) f.w.spawnParticle(Particle.HEART, p.getLocation().add(0, 2.1, 0), 1, 0.3, 0.1, 0.3, 0);
        }
        if (at % 4 == 0) f.w.spawnParticle(Particle.FALLING_HONEY, p.getLocation().add(0, 2.2, 0), 3, 0.3, 0.1, 0.3, 0);
        if (at % 6 == 0) { // out of his jar and over to you
            Vector from = f.chest().toVector(), to = p.getLocation().add(0, 1.2, 0).toVector().subtract(from);
            Particle.DustOptions dust = new Particle.DustOptions(AMBER, 1f);
            for (double s = 0.15; s < 1; s += 0.17) {
                f.w.spawnParticle(Particle.DUST, from.clone().add(to.clone().multiply(s)).add(new Vector(0, Math.sin(s * Math.PI) * 0.9, 0)).toLocation(f.w),
                        1, 0.03, 0.03, 0.03, 0, dust);
            }
        }
        if (at % 22 == 0) p.playSound(p.getLocation(), Sound.BLOCK_HONEY_BLOCK_SLIDE, 0.7f, (float) (1.1 - g.honey * 0.5));
        if (at % 70 == 0) f.w.playSound(f.pos, Sound.ENTITY_VILLAGER_AMBIENT, 0.9f, 0.6f);
        if (g.honey >= CHEST && at % (g.honey >= 1 ? 14 : 24) == 0) p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 1.2f, 0.8f);
    }

    /** Which bit of them it's reached. */
    private static int levelOf(double honey) {
        return honey >= 1 ? 4 : honey >= CHEST ? 3 : honey >= WAIST ? 2 : honey >= FEET ? 1 : 0;
    }

    private void level(Player p, Guest g) {
        int was = g.level, now = levelOf(g.honey);
        if (now != was || at % 5 == 0) {
            String hits = "your hits x" + String.format(java.util.Locale.ROOT, "%.1f", worth(g.honey));
            g.bar.progress((float) g.honey);
            g.bar.color(now >= 3 ? BossBar.Color.RED : BossBar.Color.YELLOW);
            g.bar.name(Component.text(switch (now) {
                case 0 -> "No honey on you";
                case 1 -> "Honey at your feet";
                case 2 -> "Honey at your waist";
                case 3 -> "Honey at your chest";
                default -> "HONEY AT YOUR FACE";
            }, now >= 3 ? NamedTextColor.RED : GOLD).append(Component.text("   " + hits, NamedTextColor.WHITE)));
        }
        g.level = now;
        if (now <= was) return;
        p.playSound(p.getLocation(), Sound.BLOCK_HONEY_BLOCK_PLACE, 1f, 1.1f - now * 0.15f);
        switch (now) {
            case 1 -> f.kit.note(p, Component.text("He's healing you. The more honey, the harder you hit.", GOLD));
            case 2 -> {
                f.kit.note(p, Component.text("The bees leave you alone in here.", GOLD));
                line(p, "See? The girls like you better like this.", "Doesn't that feel better, baby?", "There you go. Let the day go.");
            }
            case 3 -> {
                Screen.title(p, Title.title(Component.empty(), Component.text("It's at your chest. Hit him.", NamedTextColor.RED),
                        Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(1100), Duration.ofMillis(300))));
                saidAt = at;
            }
            case 4 -> {
                Screen.title(p, Title.title(Component.text("HIT HIM", NamedTextColor.RED).decorate(TextDecoration.BOLD),
                        Component.text("or you're staying", GOLD),
                        Title.Times.times(Duration.ofMillis(50), Duration.ofMillis(2600), Duration.ofMillis(200))));
                p.playSound(p.getLocation(), Sound.ITEM_HONEYCOMB_WAX_ON, 1.4f, 0.5f);
                saidAt = at;
            }
            default -> {
            }
        }
    }

    private void slow(Player p, Guest g) {
        double want = g.honey < FEET ? 0 : -0.7 * g.honey;
        if (Math.abs(want - g.slowed) < 0.04 && (want != 0 || g.slowed == 0)) return;
        g.slowed = want;
        modify(p, Attribute.MOVEMENT_SPEED, want);
    }

    private void modify(Player p, Attribute what, double by) {
        AttributeInstance a = p.getAttribute(what);
        if (a == null) return;
        a.removeModifier(key);
        if (by != 0) a.addTransientModifier(new AttributeModifier(key, by, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
    }

    // ================================================================ the honey on someone

    /** Four thin sides with the top of the honey between them: from the inside it's a jar filling up. */
    private void draw(Guest g, int ticks) {
        if (g.jar.isEmpty() || Math.abs(g.honey - g.drawn) < 0.025 && (g.honey < 1 || g.drawn == 1)) return;
        g.drawn = g.honey;
        float h = (float) (0.05 + 1.95 * Math.pow(g.honey, 0.85)), wide = 1.3f;
        for (int i = 0; i < 4; i++) {
            shape(g.jar.get(i), (float) (Math.PI / 2 * i), new Vector3f(-wide / 2, 0, wide / 2 - 0.1f), new Vector3f(wide, h, 0.1f), ticks);
        }
        boolean under = h < 1.45f; // over that it would be in their eyes
        shape(g.jar.get(4), 0, new Vector3f(-0.56f, under ? h - 0.1f : 1.35f, -0.56f), under ? new Vector3f(1.12f, 0.05f, 1.12f) : new Vector3f(), ticks);
        float pool = (float) (1.4 + g.honey);
        shape(g.jar.get(5), 0.4f, new Vector3f(-pool / 2, 0.01f, -pool / 2), new Vector3f(pool, 0.07f, pool), ticks);
    }

    /** Keeps it all on them. Aims a little ahead: they see it about two ticks late. */
    private void follow(Player p, Guest g) {
        if (g.honey < 0.02 && g.kept == 0) {
            clear(g.jar);
            g.drawn = 0;
            return;
        }
        Location l = flat(p.getLocation());
        if (g.jar.isEmpty()) {
            BlockData honey = Material.HONEY_BLOCK.createBlockData();
            for (int i = 0; i < 6; i++) g.jar.add(block(l, honey, 12));
            g.drawn = -1;
            draw(g, 0);
        }
        l.add(f.kit.motion(p).multiply(new Vector(2, 1, 2)));
        if (g.drawnAt != null && g.drawnAt.getWorld() == l.getWorld() && g.drawnAt.distanceSquared(l) < 0.0004 && at % 20 != 0) return;
        g.drawnAt = l;
        for (BlockDisplay d : g.jar) d.teleport(l);
        for (BlockDisplay d : g.wax) d.teleport(l);
    }

    /** The honey's at their face and he's putting the wax on, {@code part} of the way there. A hit still gets them out. */
    private void lid(Player p, Guest g, double part) {
        if (g.wax.isEmpty()) {
            g.front = (float) Math.toRadians(-BossFight.yawTo(p.getLocation(), f.pos));
            BlockData comb = Material.HONEYCOMB_BLOCK.createBlockData();
            Location l = flat(p.getLocation());
            for (int i = 0; i < 5; i++) {
                BlockDisplay d = block(l, comb, 11);
                shape(d, 0, new Vector3f(), new Vector3f(), 0);
                g.wax.add(d);
            }
            g.drawnAt = null;
        }
        if (at % 5 == 0) {
            wax(g, 0, (float) Math.min(1.3, part * 1.3), 5); // low enough in front that they can still see him
            for (int i = 1; i < 4; i++) wax(g, i, (float) (2.15 * Math.min(1, part * 1.15)), 5);
            p.playSound(p.getLocation(), Sound.BLOCK_CORAL_BLOCK_PLACE, 0.6f, (float) (0.6 + part * 0.5));
        }
        if (part < 1) return;
        g.kept = 1;
        modify(p, Attribute.MOVEMENT_SPEED, -1);
        modify(p, Attribute.JUMP_STRENGTH, -1);
    }

    private static void wax(Guest g, int side, float high, int ticks) {
        shape(g.wax.get(side), g.front + (float) (Math.PI / 2 * side), new Vector3f(-0.82f, 0, 0.7f), new Vector3f(1.64f, high, 0.12f), ticks);
    }

    /** Too late. He tucks them in, quietly, and that's it: unless somebody else gets to him. */
    private void keep(Player p, Guest g) {
        int k = g.kept++;
        Vector m = f.kit.motion(p);
        if (Math.hypot(m.getX(), m.getZ()) > 0.04) p.setVelocity(new Vector(0, -0.1, 0));
        if (k == 1) {
            whisper(p, "There. All tucked in.");
            g.bar.name(Component.text("You're staying", GOLD));
            wax(g, 0, 2.15f, 46);
            for (Player o : players()) {
                if (o != p) f.kit.note(o, Component.text(p.getName() + " is being kept! Hit him 3 times!", NamedTextColor.RED));
            }
        }
        if (k % 26 == 4) p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 0.9f, 0.5f);
        if (k % 20 == 10) p.playSound(p.getLocation(), Sound.ENTITY_BEE_POLLINATE, 0.6f, 0.6f);
        if (k == 40) whisper(p, "You never have to leave again.");
        if (k == 46) {
            shape(g.wax.get(4), g.front, new Vector3f(-0.82f, 2.1f, -0.82f), new Vector3f(1.64f, 0.1f, 1.64f), 10);
            p.playSound(p.getLocation(), Sound.ITEM_HONEYCOMB_WAX_ON, 1.2f, 0.5f);
        }
        if (k == 54) p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 60, 0, false, false, false));
        if (k == KEPT) {
            // not one of his hits: there's no dashing out of this
            f.bosses.markRecentFighter(p);
            f.bosses.lastHitBy.put(p.getUniqueId(), f.friend.name() + ", " + f.epithet());
            p.setNoDamageTicks(0);
            p.damage(10000, DamageSource.builder(DamageType.DROWN).build());
        }
        if (k > KEPT + 5) free(p, g, "He'd run out of wax."); // a totem, or something else that wouldn't let them die
    }

    private static void whisper(Player p, String line) {
        Screen.title(p, Title.title(Component.empty(), Component.text(line, GOLD),
                Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(1500), Duration.ofMillis(300))));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_AMBIENT, 0.8f, 0.5f);
    }

    /** Out of the wax and most of the honey. */
    private void free(Player p, Guest g, String why) {
        g.kept = g.lid = g.pulls = 0;
        g.honey = 0.3;
        g.lastHit = at;
        clear(g.wax);
        p.removePotionEffect(PotionEffectType.BLINDNESS);
        modify(p, Attribute.JUMP_STRENGTH, 0);
        slow(p, g);
        crack(p, 1);
        Screen.title(p, Title.title(Component.text("OUT", GOLD).decorate(TextDecoration.BOLD), Component.text(why, NamedTextColor.WHITE),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1200), Duration.ofMillis(300))));
    }

    private void crack(Player p, double deep) {
        Location c = p.getLocation().add(0, 0.3 + deep, 0);
        f.w.spawnParticle(Particle.BLOCK, c, (int) (10 + deep * 50), 0.5, 0.2 + deep * 0.5, 0.5, 0.1, Material.HONEY_BLOCK.createBlockData());
        f.w.playSound(c, Sound.BLOCK_HONEY_BLOCK_BREAK, (float) (0.6 + deep), (float) (1.3 - deep * 0.6));
        if (deep >= WAIST) f.w.playSound(c, Sound.BLOCK_BEEHIVE_SHEAR, 1f, (float) (1.4 - deep * 0.6));
    }

    private static void clear(List<BlockDisplay> l) {
        for (BlockDisplay d : l) d.remove();
        l.clear();
    }

    // ================================================================ hitting him

    @Override
    double dealt(Player by, Entity what) {
        Guest g = guest(by);
        if (g.kept > 0) return 0;
        double deep = g.honey;
        g.honey = Math.max(0, deep - A_HIT);
        g.lastHit = at;
        g.lid = 0;
        clear(g.wax);
        if (deep >= FEET) crack(by, deep);
        draw(g, 2);
        level(by, g);
        slow(by, g);
        g.owed = Math.min(5, g.owed + 1); // they saw that
        if (deep >= WAIST) {
            g.shallow = 0;
            f.w.playSound(f.pos, Sound.ENTITY_VILLAGER_NO, 1f, 0.7f);
            if (!g.toldDeep) {
                g.toldDeep = true;
                f.kit.note(by, Component.text("The deeper you were, the more that hurt him.", GOLD));
            } else if (deep >= CHEST) {
                line(by, need() > 0.6
                        ? new String[]{"I can fix that. I can fix that.", "Why do they always get up?", "Don't. Don't go."}
                        : new String[]{"...Ow. That's okay. You're tired.", "But you were so warm.", "Don't get up, you'll spill."});
            }
        } else if (deep < 0.15 && ++g.shallow % 5 == 0) {
            f.kit.note(by, Component.text("He barely feels that. Let him pour first.", GOLD));
        }
        for (Player p : players()) {
            Guest o = guests.get(p.getUniqueId());
            if (o == null || o.kept == 0 || o.kept > KEPT || p == by) continue;
            crack(p, 0.5);
            if (++o.pulls >= 3) free(p, o, by.getName() + " got you out");
        }
        return worth(deep);
    }

    @Override
    String hint() {
        return "You can't lift your arms.";
    }

    // ================================================================ him

    /** Whoever he's furthest along with, and he doesn't change his mind quickly. */
    private LivingEntity beloved() {
        LivingEntity best = null;
        double score = -1e9;
        for (LivingEntity e : targets()) {
            Guest g = guests.get(e.getUniqueId());
            double s = (g == null ? 0 : g.honey * 20 + g.kept * 10) - e.getLocation().distance(f.pos) * 0.5;
            if (e.getUniqueId().equals(with) && at < withUntil) s += 12;
            if (s > score) {
                score = s;
                best = e;
            }
        }
        if (best != null && !best.getUniqueId().equals(with)) {
            with = best.getUniqueId();
            withUntil = at + 120;
        }
        return best;
    }

    private void walk(double need) {
        LivingEntity e = beloved();
        if (e == null) return;
        Guest g = guests.get(e.getUniqueId());
        Location l = e.getLocation();
        Vector off = f.pos.toVector().subtract(l.toVector()).setY(0);
        if (off.lengthSquared() < 0.01) off = new Vector(1, 0, 0);
        // comes to you, never backs off: hit him and he just stands there
        double gap = Math.min(Math.max(1.1, off.length()), g != null && g.honey >= CHEST ? 1.9 : 2.3);
        Location to = l.clone().add(off.normalize().multiply(gap));
        // he takes the stairs: up when they've settled there, not for every jump
        if (e.getVelocity().getY() > 0.1 || !e.isOnGround()) to.setY(Math.abs(l.getY() - f.pos.getY()) > 3.5 ? l.getY() : f.pos.getY());
        to.setY(Math.max(f.floorY, to.getY()));
        f.drift(to, 0.16 + 0.13 * need);
        f.overrideYaw = BossFight.yawTo(f.pos, l);
    }

    private void line(Player to, String... lines) {
        if (at - saidAt < 90 || !to.getUniqueId().equals(with) && players().size() > 1) return;
        saidAt = at;
        f.say(BossFight.pick(lines));
    }

    /** What he says on his own as it slips away from him. Everything here happens once. */
    private void talk(double need) {
        String s = null;
        if (begged == 0 && at > 25) s = "You look worn out. Let me get that.";
        else if (begged == 1 && need > 0.2) s = "No rush. I lit the candles and everything.";
        else if (begged == 2 && need > 0.4) s = "I shut the door, by the way. There was a draft.";
        else if (begged == 3 && need > 0.6) s = "You're not leaving? We only just got warm.";
        else if (begged == 4 && need > 0.75) s = "I sealed the windows too. For you.";
        else if (begged == 5 && need > 0.88) s = "Please. I'll pour slower. I'll be better.";
        if (s != null && at - saidAt > 45) {
            begged++;
            saidAt = at;
            f.say(s);
            if (begged == 3 || begged == 5) raise(++wall == 1 ? 3.5f : 8f);
            return;
        }
        for (Player p : players()) {
            Guest g = guests.get(p.getUniqueId());
            if (g != null && g.away == 90) {
                line(p, need > 0.6 ? "I'll come to you. I don't mind walking." : "Where are you going? It's cold over there.");
            }
        }
    }

    // ================================================================ the girls

    private void hire() {
        Worker b = new Worker();
        b.name = NAMES[names++ % NAMES.length];
        b.side = BossFight.rng().nextDouble(Math.PI * 2);
        b.at = f.chest().add(0, 1.5, 0);
        b.wait = 20;
        b.bee = f.w.spawn(b.at, Bee.class, e -> {
            NpcBody.markOwned(e, "boss:" + f.friend.id);
            e.customName(Component.text(b.name, GOLD));
            e.setCustomNameVisible(true);
            e.setAI(false);
            e.setGravity(false);
            e.setCollidable(false);
            e.setRemoveWhenFarAway(false);
            e.setPersistent(false);
            e.setInvulnerable(true); // only while she's coming at you can you swat her; otherwise every sweep would get them
            AttributeInstance sc = e.getAttribute(Attribute.SCALE);
            if (sc != null) sc.setBaseValue(1.25);
        });
        bees.add(b);
    }

    /** They go for whoever isn't being good, quicker for every hit he took off them, and settle around whoever is. */
    private void bees(double need) {
        for (Worker b : new ArrayList<>(bees)) {
            if (b.bee.isValid() && !b.bee.isDead()) continue;
            bees.remove(b);
            b.bee.remove();
            if (at - saidAt >= 60) {
                saidAt = at;
                f.say("That was " + b.name + ". " + BossFight.pick("She was only worried about you.", "She liked you.", "She had plans."));
            }
        }
        int staff = Math.min(8, 3 + (int) Math.round(need * 3) + Math.max(0, targets().size() - 1));
        if (at % 90 == 60 && bees.size() < staff) hire();

        List<LivingEntity> good = new ArrayList<>();
        for (LivingEntity e : targets()) {
            Guest g = guests.get(e.getUniqueId());
            if (g != null && g.honey >= WAIST) {
                good.add(e);
                continue;
            }
            if (g == null ? at % 70 != 0 : at < (g.owed > 0 ? Math.min(g.sting, g.lastSting + 28 - 14 * need) : g.sting)) continue;
            Worker free = null;
            for (Worker b : bees) if (b.mark == null && b.wait <= 0 && (free == null || BossFight.rng().nextBoolean())) free = b;
            if (free == null) continue;
            free.mark = e.getUniqueId();
            free.wind = free.flying = 0;
            free.side = BossFight.rng().nextDouble(Math.PI * 2);
            if (g != null) {
                g.owed = Math.max(0, g.owed - 1);
                g.lastSting = at;
                g.sting = at + (int) (62 - 32 * need);
            }
        }
        for (int i = 0; i < bees.size(); i++) {
            Worker b = bees.get(i);
            if (b.wait > 0) b.wait--;
            if (b.mark != null) sting(b, need);
            else hum(b, i, good);
            b.at.add(b.v);
            f.inside(b.at);
            if (b.at.getY() < f.floorY + 0.4) b.at.setY(f.floorY + 0.4);
            Vector look = b.dive != null ? b.dive : b.v;
            if (look.lengthSquared() > 0.0004) b.at.setDirection(look);
            b.at.setPitch(0);
            b.bee.teleport(b.at);
        }
    }

    private void hum(Worker b, int i, List<LivingEntity> good) {
        LivingEntity e = good.isEmpty() ? null : good.get(i % good.size());
        double a = b.side + at * (e == null ? 0.06 : 0.035), r = e == null ? 2.6 : 1.3;
        Location to = (e == null ? f.pos.clone().add(0, 3.6, 0) : e.getLocation().add(0, 2.9, 0)).add(Math.cos(a) * r, Math.sin(at / 9.0 + i) * 0.35, Math.sin(a) * r);
        steer(b, to, 0.45);
    }

    private static void steer(Worker b, Location to, double top) {
        Vector want = to.toVector().subtract(b.at.toVector()).multiply(0.3);
        if (want.length() > top) want.normalize().multiply(top);
        b.v.add(want.subtract(b.v).multiply(0.35));
    }

    /** Backs off, glares down a red line that stops following you a moment before she goes, then straight along it. */
    private void sting(Worker b, double need) {
        LivingEntity e = null;
        for (LivingEntity x : targets()) if (x.getUniqueId().equals(b.mark)) e = x;
        Guest g = e == null ? null : guests.get(e.getUniqueId());
        if (e == null || b.dive == null && g != null && g.honey >= WAIST) { // forgiven
            calm(b, 10);
            return;
        }
        int wind = (int) Math.round(26 - 6 * need);
        Location c = BossFight.bodyCenter(e);
        if (b.dive == null) {
            if (b.wind == 0) {
                b.bee.setAnger(400);
                b.bee.setInvulnerable(false);
                f.w.playSound(b.at, Sound.ENTITY_BEE_LOOP_AGGRESSIVE, 1.6f, 1.5f);
            }
            Location back = c.clone().add(Math.cos(b.side) * 5.5, 2.4, Math.sin(b.side) * 5.5);
            f.inside(back);
            if (b.wind < wind - 5) steer(b, back, 0.8);
            else b.v.multiply(0.5);
            if (b.wind > 5 && b.wind < wind - 5 && b.wind % 2 == 0) f.lineWarn(b.at, c, ANGRY);
            if (++b.wind == wind - 5) {
                Vector to = c.add(f.kit.motion(e).setY(0).multiply(5)).toVector();
                b.dive = BossFight.unit(to.subtract(b.at.toVector()));
                f.lineWarn(b.at, b.at.clone().add(b.dive.clone().multiply(9)), ANGRY);
                f.w.playSound(b.at, Sound.ENTITY_BEE_HURT, 1.2f, 1.7f);
            }
            return;
        }
        if (++b.wind <= wind) {
            b.v.multiply(0.5);
            f.lineWarn(b.at, b.at.clone().add(b.dive.clone().multiply(9)), ANGRY);
            return;
        }
        b.v = b.dive.clone();
        for (LivingEntity x : targets()) {
            if (BossFight.bodyCenter(x).distanceSquared(b.at.clone().add(b.v)) > 1.1 * 1.1) continue;
            Guest o = guests.get(x.getUniqueId());
            if (o != null && o.honey >= WAIST) continue;
            if (f.hurt(x, 7)) f.w.playSound(b.at, Sound.ENTITY_BEE_STING, 1.3f, 1f);
            calm(b, 26);
            return;
        }
        if (++b.flying > 11 || b.at.getY() < f.floorY + 0.5) calm(b, 26);
    }

    private static void calm(Worker b, int rest) {
        b.mark = null;
        b.dive = null;
        b.v.multiply(0.3);
        b.wait = rest;
        b.bee.setAnger(0);
        b.bee.setInvulnerable(true);
    }

    // ================================================================ letting go

    @Override
    void release(Player p) {
        modify(p, Attribute.MOVEMENT_SPEED, 0);
        modify(p, Attribute.JUMP_STRENGTH, 0);
        Guest g = guests.remove(p.getUniqueId());
        if (g == null) return;
        p.hideBossBar(g.bar);
        if (g.kept > 54) p.removePotionEffect(PotionEffectType.BLINDNESS);
        clear(g.jar);
        clear(g.wax);
    }

    @Override
    void stop() {
        for (UUID id : new ArrayList<>(guests.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) release(p);
        }
        for (Guest g : guests.values()) {
            clear(g.jar);
            clear(g.wax);
        }
        guests.clear();
        clear(candles);
        clear(walls);
        for (Worker b : bees) b.bee.remove();
        bees.clear();
    }
}
