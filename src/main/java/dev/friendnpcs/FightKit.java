package dev.friendnpcs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What fighters can do during a boss fight and nowhere else: dash (sneak), double jump and wings
 * (jump in mid-air, hold to fly), and a grappling hook (swap hands). Dashing through an attack is a
 * perfect dodge: it costs nothing and your hits land harder for a moment.
 *
 * Every push is a single velocity change and the wings are a levitation effect, so the player's own
 * game does the moving. Correcting their position every tick is what makes this kind of thing feel laggy.
 */
final class FightKit {

    static final int DASH_COOLDOWN = 20, DASH_SAFE = 8, HOOK_COOLDOWN = 45, WING_FUEL = 40, HIT_SAFE = 12, BOOST = 45;
    private static final double HOOK_RANGE = 32;

    private final FriendNPCsPlugin plugin;
    private final BossFight fight;
    private final Map<UUID, State> states = new HashMap<>();

    static final class State {
        boolean jump, sneak, usedDouble, wings, dodged, rammed;
        int dashSafe, hitSafe, dashCd, hookCd, boost, quiet;
        int fuel = WING_FUEL;
        Vector last;
        Vector motion = new Vector();
        String hud = "";
        int hudAge;
    }

    FightKit(FriendNPCsPlugin plugin, BossFight fight) {
        this.plugin = plugin;
        this.fight = fight;
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("bosses.fight-moves", true);
    }

    // ================================================================ on and off

    private record Boost(Attribute attribute, double amount, AttributeModifier.Operation op) {
    }

    private static List<Boost> boosts() {
        var scale = AttributeModifier.Operation.MULTIPLY_SCALAR_1;
        var add = AttributeModifier.Operation.ADD_NUMBER;
        return List.of(
                new Boost(Attribute.MOVEMENT_SPEED, 0.25, scale),
                new Boost(Attribute.ATTACK_SPEED, 0.5, scale),
                new Boost(Attribute.AIR_DRAG_MODIFIER, -0.4, scale), // steer in the air, not just drift
                new Boost(Attribute.ENTITY_INTERACTION_RANGE, 1.5, add),
                new Boost(Attribute.STEP_HEIGHT, 0.5, add),
                new Boost(Attribute.SAFE_FALL_DISTANCE, 200, add));
    }

    private NamespacedKey key() {
        return new NamespacedKey(plugin, "fight_kit");
    }

    private final java.util.Set<UUID> told = new java.util.HashSet<>();

    void add(Player p) {
        if (!enabled() || states.containsKey(p.getUniqueId())) return;
        states.put(p.getUniqueId(), new State());
        for (Boost b : boosts()) {
            AttributeInstance a = p.getAttribute(b.attribute());
            if (a == null) continue;
            a.removeModifier(key());
            a.addTransientModifier(new AttributeModifier(key(), b.amount(), b.op()));
        }
        if (!told.add(p.getUniqueId())) return; // a last phase can take the moves away and give them back
        p.sendMessage(Component.text("Fight moves: ", NamedTextColor.GOLD)
                .append(Component.text("SNEAK", NamedTextColor.YELLOW)).append(Component.text(" dash (nothing hits you mid-dash)  ", NamedTextColor.GRAY))
                .append(Component.text("JUMP in the air", NamedTextColor.YELLOW)).append(Component.text(" double jump, hold to fly  ", NamedTextColor.GRAY))
                .append(Component.text("F", NamedTextColor.YELLOW)).append(Component.text(" grapple to the boss or a block", NamedTextColor.GRAY)));
    }

    void remove(UUID id) {
        State s = states.remove(id);
        Player p = plugin.getServer().getPlayer(id);
        if (s == null || p == null) return;
        for (Boost b : boosts()) {
            AttributeInstance a = p.getAttribute(b.attribute());
            if (a != null) a.removeModifier(key());
        }
        if (s.wings) p.removePotionEffect(PotionEffectType.LEVITATION);
        p.setFallDistance(0);
        // the fight can end with you high up: land softly
        if (!p.isDead() && !onGround(p)) p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 80, 0, false, false, false));
    }

    void clear() {
        for (UUID id : new ArrayList<>(states.keySet())) remove(id);
    }

    boolean has(Player p) {
        return states.containsKey(p.getUniqueId());
    }

    // ================================================================ input

    /** What the player reports; only ever used for their own movement. */
    @SuppressWarnings("deprecation")
    private static boolean onGround(Player p) {
        return p.isOnGround();
    }

    void input(Player p, Input in) {
        State s = states.get(p.getUniqueId());
        if (s == null || p.isDead()) return;
        boolean jump = in.isJump() && !s.jump, sneak = in.isSneak() && !s.sneak;
        s.jump = in.isJump();
        s.sneak = in.isSneak();
        if (jump && !onGround(p)) airJump(p, s, in);
        if (!s.jump && s.wings) fold(p, s);
        if (sneak) dash(p, s, in);
    }

    /** The way the held keys point, or null when none are held. */
    private static Vector heading(Player p, Input in) {
        double f = (in.isForward() ? 1 : 0) - (in.isBackward() ? 1 : 0);
        double l = (in.isLeft() ? 1 : 0) - (in.isRight() ? 1 : 0);
        if (f == 0 && l == 0) return null;
        double yaw = Math.toRadians(p.getYaw());
        double sin = Math.sin(yaw), cos = Math.cos(yaw);
        return new Vector(-sin * f + cos * l, 0, cos * f + sin * l).normalize();
    }

    private void airJump(Player p, State s, Input in) {
        s.wings = true;
        if (s.usedDouble) return;
        s.usedDouble = true;
        Vector h = heading(p, in);
        Vector v = h == null ? new Vector() : h.multiply(0.5);
        p.setVelocity(v.setY(0.68));
        p.getWorld().spawnParticle(Particle.GUST, p.getLocation(), 1);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_BREEZE_JUMP, 0.7f, 1.5f);
    }

    private void fold(Player p, State s) {
        s.wings = false;
        p.removePotionEffect(PotionEffectType.LEVITATION);
    }

    private void dash(Player p, State s, Input in) {
        if (s.dashCd > 0) return;
        Vector h = heading(p, in);
        if (h == null) {
            double yaw = Math.toRadians(p.getYaw());
            h = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        }
        s.dashCd = DASH_COOLDOWN;
        s.dashSafe = DASH_SAFE;
        s.dodged = false;
        s.rammed = false;
        p.setVelocity(h.multiply(1.45).setY(onGround(p) ? 0.22 : 0.12));
        p.setFallDistance(0);
        p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation().add(0, 0.8, 0), 12, 0.3, 0.4, 0.3, 0.02);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_BREEZE_SHOOT, 0.8f, 1.7f);
    }

    /** Swap hands: pulls you to the boss if you're roughly looking at it, else to the block you're looking at. */
    void hook(Player p) {
        State s = states.get(p.getUniqueId());
        if (s == null || s.hookCd > 0 || p.isDead()) return;
        Location eye = p.getEyeLocation();
        Vector look = eye.getDirection();
        Location to = null;
        if (fight.body != null && fight.body.isValid()) {
            Location c = fight.chest();
            Vector d = c.toVector().subtract(eye.toVector());
            double dist = d.length();
            if (dist > 0.1 && dist < HOOK_RANGE && d.multiply(1 / dist).dot(look) > 0.88) to = c;
        }
        if (to == null) {
            RayTraceResult r = p.getWorld().rayTraceBlocks(eye, look, HOOK_RANGE, FluidCollisionMode.NEVER, true);
            if (r != null && !r.getHitBlock().getType().equals(org.bukkit.Material.BARRIER)) to = r.getHitPosition().toLocation(p.getWorld());
        }
        if (to == null) {
            p.playSound(p, Sound.BLOCK_CHAIN_FALL, 0.7f, 1.6f);
            return;
        }
        s.hookCd = HOOK_COOLDOWN;
        s.usedDouble = false;
        s.fuel = Math.max(s.fuel, WING_FUEL / 2);
        Vector pull = to.toVector().subtract(eye.toVector());
        double dist = pull.length();
        if (dist < 0.1) return;
        pull.multiply(1 / dist);
        for (double d = 1; d < dist; d += 0.7) {
            p.getWorld().spawnParticle(Particle.CRIT, eye.clone().add(pull.clone().multiply(d)), 1, 0, 0, 0, 0);
        }
        Vector v = pull.multiply(Math.max(0.8, Math.min(2.2, dist * 0.15)));
        p.setVelocity(v.setY(Math.max(-1.0, Math.min(1.5, v.getY() + 0.28))));
        p.setFallDistance(0);
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_CHAIN_PLACE, 1f, 1.3f);
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_TRIDENT_RIPTIDE_1, 0.6f, 1.6f);
    }

    // ================================================================ getting hit, or not

    boolean safe(LivingEntity e) {
        State s = states.get(e.getUniqueId());
        return s != null && (s.dashSafe > 0 || s.hitSafe > 0);
    }

    /** An attack reached someone who can't be hit right now. Mid-dash, that's a perfect dodge. */
    void missed(LivingEntity e) {
        State s = states.get(e.getUniqueId());
        if (s == null || s.dashSafe <= 0 || s.dodged || !(e instanceof Player p)) return;
        s.dodged = true;
        s.dashCd = 0;
        s.boost = BOOST;
        note(p, Component.text("PERFECT DODGE  ", NamedTextColor.AQUA)
                .append(Component.text("hits x1.75", NamedTextColor.GOLD)));
        p.playSound(p, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.8f);
        p.playSound(p, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 1.5f);
        p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 14, 0.3, 0.5, 0.3, 0.12);
    }

    void gotHit(LivingEntity e) {
        State s = states.get(e.getUniqueId());
        if (s != null) s.hitSafe = HIT_SAFE;
    }

    double power(Player p) {
        State s = states.get(p.getUniqueId());
        return s != null && s.boost > 0 ? 1.75 : 1;
    }

    /** How far someone really moved last tick. The server's own idea of a player's velocity is mostly zero. */
    Vector motion(LivingEntity e) {
        if (e instanceof org.bukkit.entity.Mob m && !m.hasAI()) return new Vector(); // the test dummy never really moves
        State s = states.get(e.getUniqueId());
        return s == null ? e.getVelocity() : s.motion.clone();
    }

    // ================================================================ every tick

    void tick(TextColor trail) {
        for (Player p : fight.players()) {
            State s = states.get(p.getUniqueId());
            if (s == null || p.isDead()) continue;
            Vector now = p.getLocation().toVector();
            if (s.last != null) {
                Vector m = now.clone().subtract(s.last);
                s.motion = m.lengthSquared() > 16 ? new Vector() : m;
            }
            s.last = now;
            if (s.hitSafe > 0) s.hitSafe--;
            if (s.dashCd > 0) s.dashCd--;
            if (s.hookCd > 0) s.hookCd--;
            if (s.boost > 0) s.boost--;
            if (s.quiet > 0) s.quiet--;
            boolean ground = onGround(p);
            if (ground) {
                s.usedDouble = false;
                s.fuel = WING_FUEL;
                if (s.wings) fold(p, s);
            }
            if (s.dashSafe > 0) {
                s.dashSafe--;
                p.getWorld().spawnParticle(Particle.DUST, p.getLocation().add(0, 0.9, 0), 6, 0.2, 0.4, 0.2, 0,
                        new Particle.DustOptions(Color.fromRGB(trail.value()), 1.4f));
                ram(p, s);
            }
            if (s.wings && s.jump) fly(p, s);
            hud(p, s);
        }
    }

    private void fly(Player p, State s) {
        if (s.fuel > 0) {
            s.fuel--;
            if (s.fuel % 4 == 3) p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 7, 7, false, false, false));
            if (s.fuel % 2 == 0) wingDust(p);
            if (s.fuel % 8 == 0) p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 0.35f, 1.7f);
            if (s.fuel == 0) p.removePotionEffect(PotionEffectType.LEVITATION);
        } else if (fight.t % 5 == 0) { // spent: glide down for as long as jump is held
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 8, 0, false, false, false));
        }
    }

    private static void wingDust(Player p) {
        double yaw = Math.toRadians(p.getYaw());
        double rx = Math.cos(yaw), rz = Math.sin(yaw), bx = Math.sin(yaw) * 0.35, bz = -Math.cos(yaw) * 0.35;
        Location c = p.getLocation().add(bx, 1.25, bz);
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 1; i <= 3; i++) {
                p.getWorld().spawnParticle(Particle.END_ROD, c.getX() + rx * side * i * 0.35, c.getY() + (i == 2 ? 0.25 : 0.1),
                        c.getZ() + rz * side * i * 0.35, 1, 0, 0, 0, 0);
            }
        }
    }

    /** Dashing into the boss hurts it, once per dash. */
    private void ram(Player p, State s) {
        if (s.rammed || fight.body == null || !fight.body.isValid()) return;
        Location l = p.getLocation(), b = fight.pos;
        double reach = 0.35 * fight.scale + 1.1;
        if (Math.hypot(l.getX() - b.getX(), l.getZ() - b.getZ()) > reach) return;
        if (l.getY() + 1.8 < b.getY() || l.getY() > b.getY() + 1.9 * fight.scale) return;
        s.rammed = true;
        fight.hitBody(p, fight.body, 12);
        p.getWorld().spawnParticle(Particle.SWEEP_ATTACK, fight.chest(), 2, 0.4, 0.4, 0.4, 0);
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_SHIELD_BLOCK, 0.9f, 0.7f);
    }

    /** Shows something over the hotbar and keeps the ability readout from covering it for a moment. */
    void note(Player p, Component c) {
        State s = states.get(p.getUniqueId());
        if (s != null) {
            s.quiet = 25;
            s.hud = "";
        }
        Screen.bar(p, c);
    }

    private void hud(Player p, State s) {
        if (s.quiet > 0) return;
        int bars = (int) Math.ceil(s.fuel * 8.0 / WING_FUEL);
        String now = (s.dashCd <= 0) + "|" + bars + "|" + (s.hookCd <= 0) + "|" + (s.boost > 0);
        if (now.equals(s.hud) && ++s.hudAge < 30) return;
        s.hud = now;
        s.hudAge = 0;
        Screen.bar(p, Component.text("DASH ", s.dashCd <= 0 ? NamedTextColor.AQUA : NamedTextColor.DARK_GRAY)
                .append(Component.text("  WINGS ", NamedTextColor.WHITE))
                .append(Component.text("|".repeat(bars), NamedTextColor.YELLOW))
                .append(Component.text("|".repeat(8 - bars), NamedTextColor.DARK_GRAY))
                .append(Component.text("   HOOK", s.hookCd <= 0 ? NamedTextColor.GREEN : NamedTextColor.DARK_GRAY))
                .append(s.boost > 0 ? Component.text("   x1.75", NamedTextColor.GOLD) : Component.empty()));
    }
}
