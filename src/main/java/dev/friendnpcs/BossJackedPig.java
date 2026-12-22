package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Jacked Pig, the Unstoppable Bulk.
 * A Skeletron-style multi-stage boss (2.4x player height) guarded by two independent floating fists.
 * Smash the fists to shatter his guard; Stage 2 (or both fists broken) unleashes homing skulls and
 * deadlift quakes; Stage 3 adds enraged phantom barrages and relentless spinning chases.
 */
final class BossJackedPig extends BossFight {

    private static final Color CRIMSON = Color.fromRGB(0xFF2855);
    private static final Color PINK_DUST = Color.fromRGB(0xFF6B8B);
    private static final Color GOLD_DUST = Color.fromRGB(0xFFCC44);

    final boolean wild;
    private Fist left;
    private Fist right;
    private boolean spinning;
    private float spinYaw;
    private boolean armsBrokenAnnounced;
    private Location slamSpot1, slamSpot2;
    private final Map<UUID, Long> fistHitCd = new HashMap<>();
    private final Map<UUID, Long> fistDmgCd = new HashMap<>();

    private final class Fist {
        final String label;
        final double sideSign; // -1 left, +1 right
        double hp, maxHp;
        boolean alive = true;
        Location pos;
        Slime hitbox;
        BlockDisplay knuckle, wrap, plate;

        Fist(String label, double sideSign, double maxHp, Location start) {
            this.label = label;
            this.sideSign = sideSign;
            this.maxHp = maxHp;
            this.hp = maxHp;
            this.pos = start.clone();
            this.hitbox = w.spawn(start, Slime.class, s -> {
                NpcBody.markOwned(s, "boss:" + friend.id);
                s.setSize(3);
                s.setInvisible(true);
                s.setAI(false);
                s.setGravity(false);
                s.setSilent(true);
                s.setCollidable(false);
                s.setRemoveWhenFarAway(false);
                s.customName(nameComp());
                s.setCustomNameVisible(true);
            });
            extraBodies.add(this.hitbox);
            this.knuckle = spawnPart(start, Material.PINK_CONCRETE, -0.575f, -0.575f, -0.575f, 1.15f, 1.15f, 1.15f);
            this.wrap = spawnPart(start, Material.BLACK_CONCRETE, -0.60f, -0.78f, -0.60f, 1.20f, 0.40f, 1.20f);
            this.plate = spawnPart(start, Material.IRON_BLOCK, -0.45f, -0.45f, 0.42f, 0.90f, 0.90f, 0.35f);
        }

        private BlockDisplay spawnPart(Location at, Material mat, float tx, float ty, float tz, float sx, float sy, float sz) {
            return w.spawn(at, BlockDisplay.class, d -> {
                NpcBody.markOwned(d, "boss:" + friend.id);
                d.setBlock(mat.createBlockData());
                d.setTeleportDuration(2);
                d.setTransformation(new Transformation(new Vector3f(tx, ty, tz), new AxisAngle4f(),
                        new Vector3f(sx, sy, sz), new AxisAngle4f()));
            });
        }

        Component nameComp() {
            return Component.text(label + "  " + (int) Math.ceil(Math.max(0, hp)) + "/" + (int) maxHp,
                    JackedPig.PINK).decorate(TextDecoration.BOLD);
        }

        void sync(float yaw) {
            if (!alive) return;
            Location to = pos.clone();
            to.setYaw(yaw);
            to.setPitch(0);
            if (hitbox != null && hitbox.isValid()) {
                hitbox.teleport(to.clone().add(0, -0.7, 0));
            }
            if (knuckle != null && knuckle.isValid()) knuckle.teleport(to);
            if (wrap != null && wrap.isValid()) wrap.teleport(to);
            if (plate != null && plate.isValid()) plate.teleport(to);
        }

        void glideTo(Location dest, double speed) {
            if (!alive) return;
            Vector v = dest.toVector().subtract(pos.toVector());
            double d = v.length();
            if (d <= speed) pos = dest.clone();
            else pos = pos.clone().add(v.multiply(speed / d));
        }

        void shatter() {
            if (!alive) return;
            alive = false;
            hp = 0;
            w.spawnParticle(Particle.EXPLOSION_EMITTER, pos, 2, 0.5, 0.5, 0.5, 0);
            w.playSound(pos, Sound.ENTITY_IRON_GOLEM_DEATH, 1.5f, 0.7f);
            remove();
        }

        void remove() {
            if (hitbox != null) {
                extraBodies.remove(hitbox);
                if (hitbox.isValid()) hitbox.remove();
            }
            if (knuckle != null && knuckle.isValid()) knuckle.remove();
            if (wrap != null && wrap.isValid()) wrap.remove();
            if (plate != null && plate.isValid()) plate.remove();
        }
    }

    BossJackedPig(FriendNPCsPlugin plugin, Bosses bosses, Friend friend, Location center, double radius, UUID starter, boolean wild) {
        super(plugin, bosses, friend, center, radius, starter);
        this.wild = wild;
        this.scale = JackedPig.SCALE;
        this.contactDamage = 10;
        if (wild) this.startCountdown = 40;
    }

    @Override
    double baseHealth() {
        return plugin.getConfig().getDouble("jacked-pig.boss-health", 1800);
    }

    @Override
    boolean inArena(Location l) {
        if (!wild) return super.inArena(l);
        if (l.getWorld() != w) return false;
        double dx = l.getX() - center.getX(), dz = l.getZ() - center.getZ();
        return dx * dx + dz * dz <= (radius + 16) * (radius + 16) && Math.abs(l.getY() - floorY) <= 28;
    }

    @Override
    protected void onWaitingTick() {
        spinning = false;
        overrideYaw = null;
        restFists();
    }

    @Override
    Location floorAt(Location l) {
        if (!wild) return super.floorAt(l);
        int x = l.getBlockX(), z = l.getBlockZ();
        int top = l.getBlockY() + 3;
        int bot = l.getBlockY() - 8;
        for (int y = top; y >= bot; y--) {
            Block b = w.getBlockAt(x, y, z);
            if (b.getType().isSolid() && !w.getBlockAt(x, y + 1, z).getType().isSolid()) {
                Location out = l.clone();
                out.setY(y + 1.0);
                return out;
            }
        }
        return super.floorAt(l);
    }

    @Override
    protected void onBodySpawned() {
        int extraPlayers = Math.max(0, players().size() - 1);
        double fhp = plugin.getConfig().getDouble("jacked-pig.fist-health", 450) * (brawl != null ? 0.4 : 1) * (1.0 + 0.5 * extraPlayers) * healthScale();
        left = new Fist("Left Fist", -1.0, fhp, sideOffset(-1.0, 4.2, 2.2));
        right = new Fist("Right Fist", 1.0, fhp, sideOffset(1.0, 4.2, 2.2));
        w.playSound(pos, Sound.ENTITY_PIGLIN_BRUTE_ANGRY, 1.8f, 0.55f);
    }

    @Override
    protected void onEnd(boolean won) {
        overrideYaw = null;
        if (left != null) left.remove();
        if (right != null) right.remove();
        left = null;
        right = null;
    }

    private int fistsAlive() {
        int n = 0;
        if (left != null && left.alive) n++;
        if (right != null && right.alive) n++;
        return n;
    }

    private Location sideOffset(double sign, double sideDist, double yOff) {
        float yaw = overrideYaw != null ? overrideYaw : (body != null ? body.getLocation().getYaw() : 0f);
        double rad = Math.toRadians(yaw);
        // Right vector relative to facing yaw
        double rx = Math.cos(rad) * sign * sideDist;
        double rz = Math.sin(rad) * sign * sideDist;
        return pos.clone().add(rx, yOff, rz);
    }

    @Override
    String epithet() {
        return "the Unstoppable Bulk";
    }

    @Override
    TextColor color() {
        return JackedPig.PINK;
    }

    @Override
    BossBar.Color barColor() {
        return BossBar.Color.PINK;
    }

    @Override
    String[] openLines() {
        return new String[]{
                "OINK. WHO DARED DISTURB MY BULK?!",
                "Try getting past these paws, twig-arms!"
        };
    }

    @Override
    List<Move> moves() {
        if (fistsAlive() == 0) { // nothing left to throw but himself
            List<Move> m = new ArrayList<>(List.of(new Move("leap", 38 * 3, 1), new Move("cursed_skulls", 70, 1),
                    new Move("leap", 38 * 3, 1), new Move("deadlift_quake", 85, 1)));
            if (phase >= 3) m.add(new Move("phantom_barrage", 100, 1));
            else m.add(new Move("spin_chase", 80, 1));
            return m;
        }
        List<Move> m = new ArrayList<>(List.of(new Move("slap_combo", 85, 1), new Move("barbell_slam", 75, 1),
                new Move("plate_toss", 60, 1), new Move("spin_chase", 80, 1)));
        if (phase >= 2) m.add(1, new Move("cursed_skulls", 80, 1));
        if (phase >= 3) m.add(new Move("phantom_barrage", 100, 1));
        return m;
    }

    private Location leapTo, leapFrom;

    /** Crouch, jump, land on where you are. The floor remembers. */
    private void leap(int at) {
        int a = at % 38;
        LivingEntity tg = pickTarget(at / 38);
        if (at == 0) say(pick("LEG DAY!!", "BOX JUMPS!!", "NO ARMS. ALL QUADS."));
        if (a < 12) {
            glide(floorAt(pos), 0.6);
            leapFrom = pos.clone();
            leapTo = floorAt(tg.getLocation().add(kit.motion(tg).setY(0).multiply(8)));
            inside(leapTo);
            if (a % 3 == 0) w.spawnParticle(Particle.DUST_PLUME, pos, 6, 1, 0.1, 1, 0.02);
            return;
        }
        if (a == 12) {
            circle(leapTo, 3.2, 17, 10, PINK_DUST, null);
            sound(Sound.ENTITY_RAVAGER_ATTACK, 1.6f, 0.6f);
        }
        double k = Math.min(1, (a - 12) / 16.0);
        dashing = a < 29;
        if (a < 29) {
            pos = leapFrom.clone().add(leapTo.toVector().subtract(leapFrom.toVector()).multiply(k));
            pos.setY(pos.getY() + Math.sin(k * Math.PI) * 7);
        }
        if (a == 29) {
            shockwave(leapTo, 0.45, 11, 8, GOLD_DUST);
            if (phase >= 3) ring(leapTo.clone().add(0, 1, 0), 10, 0.4, 6, "iron_block", rng().nextDouble(36));
            sound(Sound.BLOCK_ANVIL_LAND, 1.8f, 0.5f);
        }
    }

    /** Hangs over you like something heavy about to be dropped. */
    @Override
    void hoverNear(LivingEntity tg, double dist, double height, double speed) {
        if (fistsAlive() == 0) { // grounded: stomps after you instead
            Location l = floorAt(tg.getLocation());
            Vector d = pos.toVector().subtract(l.toVector()).setY(0);
            if (d.lengthSquared() > 0.01) l.add(d.normalize().multiply(5));
            glide(l, 0.24);
            return;
        }
        Location l = tg.getLocation().add(Math.sin(t / 20.0) * 4.5, 0, Math.cos(t / 20.0) * 4.5);
        l.setY(l.getY() + 4.2 + Math.sin(t / 7.0) * 0.5);
        drift(l, 0.5);
    }

    @Override
    void lastStand(int at) {
        spinning = false;
        overrideYaw = null;
        restFists();
        leap((at - 25) % 114);
        if (at % 20 == 0) {
            LivingEntity tg = randomTarget();
            if (tg != null) fireSkullBurst(tg, 2);
        }
    }

    @Override
    void idle() {
        spinning = false;
        overrideYaw = null;
        LivingEntity tg = target();
        if (tg != null) hoverNear(tg, 7.5, 3.0, 0.22);
        restFists();
    }

    private void restFists() {
        double bob = Math.sin(t * 0.16) * 0.35;
        if (left != null && left.alive) left.glideTo(sideOffset(-1.0, 4.1, 2.2 + bob), 0.45);
        if (right != null && right.alive) right.glideTo(sideOffset(1.0, 4.1, 2.2 - bob), 0.45);
    }

    @Override
    void step(String move, int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        spinning = false;
        overrideYaw = null;
        switch (move) {
            case "slap_combo" -> {
                LivingEntity tg2 = secondaryTarget();
                if (tg2 == null) tg2 = tg;
                hoverNear(tg, 7.0, 2.8, 0.18);
                if (at == 0) say(pick("Watch the left hook — and the right cross!", "Two tickets to the gun show!"));
                if (fistsAlive() == 0) {
                    if (at % 18 == 6) fireSkullBurst(tg, 3);
                    return;
                }
                if (at < 20) {
                    if (left != null && left.alive) {
                        left.glideTo(sideOffset(-1.0, 5.2, 2.5), 0.5);
                        lineWarn(left.pos, bodyCenter(tg), CRIMSON);
                    }
                    if (right != null && right.alive) right.glideTo(sideOffset(1.0, 4.2, 2.6), 0.45);
                } else if (at < 42) {
                    if (left != null && left.alive) {
                        left.glideTo(bodyCenter(tg).add(0, 0.2, 0), 1.05);
                        fistContact(left, 9);
                    }
                    if (at == 20 && left != null && left.alive) sound(Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.5f, 0.6f);
                    if (right != null && right.alive) {
                        right.glideTo(sideOffset(1.0, 5.2, 2.5), 0.5);
                        lineWarn(right.pos, bodyCenter(tg2), CRIMSON);
                    }
                } else if (at < 66) {
                    if (left != null && left.alive) left.glideTo(sideOffset(-1.0, 4.1, 2.2), 0.5);
                    if (right != null && right.alive) {
                        right.glideTo(bodyCenter(tg2).add(0, 0.2, 0), 1.05);
                        fistContact(right, 9);
                    }
                    if (at == 42 && right != null && right.alive) sound(Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.5f, 0.65f);
                } else {
                    restFists();
                }
            }
            case "barbell_slam" -> {
                hoverNear(tg, 6.5, 3.2, 0.16);
                if (at == 0) {
                    if (targets().size() > 1) {
                        LivingEntity tg2 = secondaryTarget();
                        slamSpot1 = floorAt(tg.getLocation());
                        slamSpot2 = floorAt((tg2 != null ? tg2 : tg).getLocation());
                    } else {
                        slamSpot1 = floorAt(tg.getLocation().clone().add(-2.2, 0, 0));
                        slamSpot2 = floorAt(tg.getLocation().clone().add(2.2, 0, 0));
                    }
                    say(pick("DROP THE BAR!!", "Feel that gravity!"));
                }
                if (slamSpot1 == null || slamSpot2 == null) {
                    if (targets().size() > 1) {
                        LivingEntity tg2 = secondaryTarget();
                        slamSpot1 = floorAt(tg.getLocation());
                        slamSpot2 = floorAt((tg2 != null ? tg2 : tg).getLocation());
                    } else {
                        slamSpot1 = floorAt(tg.getLocation().clone().add(-2.2, 0, 0));
                        slamSpot2 = floorAt(tg.getLocation().clone().add(2.2, 0, 0));
                    }
                }
                Location spot1 = slamSpot1;
                Location spot2 = slamSpot2;
                if (at < 26) {
                    if (left != null && left.alive) left.glideTo(pos.clone().add(-2.5, 5.2, 0), 0.45);
                    if (right != null && right.alive) right.glideTo(pos.clone().add(2.5, 5.2, 0), 0.45);
                    if (at == 1) {
                        circle(spot1, 2.6, 25, 9, CRIMSON, () -> {
                            shockwave(spot1, 0.42, 8.5, 8, CRIMSON);
                            w.playSound(spot1, Sound.BLOCK_ANVIL_LAND, 1.5f, 0.6f);
                        });
                        circle(spot2, 2.6, 25, 9, CRIMSON, () -> {
                            shockwave(spot2, 0.42, 8.5, 8, CRIMSON);
                            w.playSound(spot2, Sound.BLOCK_ANVIL_LAND, 1.5f, 0.55f);
                        });
                    }
                } else if (at < 46) {
                    if (left != null && left.alive) {
                        left.glideTo(spot1.clone().add(0, 0.8, 0), 1.25);
                        fistContact(left, 10);
                    }
                    if (right != null && right.alive) {
                        right.glideTo(spot2.clone().add(0, 0.8, 0), 1.25);
                        fistContact(right, 10);
                    }
                } else {
                    restFists();
                }
            }
            case "spin_chase" -> {
                if (at == 0) {
                    spinYaw = body != null ? body.getLocation().getYaw() : 0f;
                    say(pick("SPIN CYCLE!!", "CARDIO TIME — RUN!!"));
                    sound(Sound.ENTITY_PIGLIN_BRUTE_ANGRY, 1.8f, 0.5f);
                }
                if (at < 60) {
                    spinning = true;
                    dashing = true;
                    spinYaw = (spinYaw + 38f) % 360f;
                    overrideYaw = spinYaw;
                    Location dest = tg.getLocation().clone();
                    dest.setY(Math.max(floorY + 0.5, tg.getLocation().getY() + 0.2));
                    glide(dest, phase >= 3 ? 0.46 : 0.40);
                    if (at % 4 == 0) {
                        w.spawnParticle(Particle.SWEEP_ATTACK, chest(), 2, 1.5, 0.8, 1.5, 0);
                        w.spawnParticle(Particle.FLAME, pos.clone().add(0, 1.6, 0), 10, 1.4, 0.9, 1.4, 0.04);
                        sound(Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.2f, 0.75f);
                    }
                    if (left != null && left.alive) {
                        left.glideTo(sideOffset(-1.0, 3.6, 1.8), 0.75);
                        fistContact(left, 8);
                    }
                    if (right != null && right.alive) {
                        right.glideTo(sideOffset(1.0, 3.6, 1.8), 0.75);
                        fistContact(right, 8);
                    }
                } else {
                    spinning = false;
                    dashing = false;
                    overrideYaw = null;
                    restFists();
                }
            }
            case "plate_toss" -> {
                hoverNear(tg, 8.0, 3.0, 0.16);
                if (at == 0) say(pick("Catch these 45s!", "Re-rack THIS!"));
                restFists();
                if (at == 14 || at == 32 || (phase >= 2 && at == 48)) {
                    int n = phase >= 3 ? 7 : 5;
                    LivingEntity tg2 = secondaryTarget();
                    if (tg2 == null) tg2 = tg;
                    if (left != null && left.alive) {
                        fan(left.pos, aim(left.pos, tg, 0.56, true), n, 58, 0.56, 7, "iron_block", 0.7);
                        sound(Sound.BLOCK_ANVIL_PLACE, 1.1f, 0.9f);
                    }
                    if (right != null && right.alive) {
                        fan(right.pos, aim(right.pos, tg2, 0.56, true), n, 58, 0.56, 7, "anvil", 0.7);
                        sound(Sound.BLOCK_ANVIL_PLACE, 1.1f, 0.8f);
                    }
                    if (fistsAlive() == 0) {
                        fan(chest(), aim(chest(), tg, 0.58, true), n + 2, 70, 0.58, 7, "iron_block", 0.75);
                        sound(Sound.BLOCK_ANVIL_PLACE, 1.2f, 0.75f);
                    }
                }
            }
            case "leap" -> {
                restFists();
                leap(at);
            }
            case "cursed_skulls" -> {
                hoverNear(tg, 8.5, 3.6, 0.15);
                restFists();
                if (at == 0) say(pick("No arms? No problem. Meet my spirit!", "Feel the wrath of a thousand deadlifts!"));
                if (at % 22 == 6 && at < 80) fireSkullBurst(tg, phase >= 3 ? 4 : 3);
            }
            case "deadlift_quake" -> {
                glide(center.clone().add(0, 3.2, 0), 0.28);
                restFists();
                if (at == 0) say(pick("THREE-PLATE DEADLIFT!!", "Watch the floor crack!"));
                if (at == 10 || at == 35 || at == 60) {
                    shockwave(floorAt(pos), phase >= 3 ? 0.48 : 0.40, radius + 1.0, 9, GOLD_DUST);
                    sound(Sound.BLOCK_ANVIL_LAND, 1.7f, 0.5f);
                }
                if (at == 20 || at == 50) {
                    List<LivingEntity> ts = targets();
                    int hits = Math.min(3, ts.size());
                    int startIdx = at == 20 ? 0 : 1;
                    for (int i = 0; i < hits; i++) {
                        LivingEntity target = ts.get(Math.floorMod(startIdx + i, ts.size()));
                        circle(floorAt(target.getLocation()), 2.8, 22, 9, PINK_DUST, null);
                    }
                }
            }
            case "phantom_barrage" -> {
                if (at == 0) {
                    say("MAX EFFORT!! NO SPOTTER!!");
                    double start = rng().nextDouble(90);
                    long t0 = t;
                    double dir = rng().nextBoolean() ? 1.0 : -1.0;
                    for (int i = 0; i < 4; i++) {
                        double base = start + i * 90.0;
                        beam(chest(), () -> base + dir * (t - t0) * 1.7, radius + 1.0, 26, 60, 7, CRIMSON);
                    }
                }
                if (at < 45) {
                    glide(center.clone().add(0, 2.8, 0), 0.25);
                    if (at % 15 == 10) fireSkullBurst(tg, 3);
                    restFists();
                } else {
                    spinning = true;
                    dashing = true;
                    spinYaw = (spinYaw + 42f) % 360f;
                    overrideYaw = spinYaw;
                    glide(tg.getLocation().clone().add(0, 0.4, 0), 0.45);
                    if (at % 5 == 0) {
                        w.spawnParticle(Particle.SWEEP_ATTACK, chest(), 2, 1.5, 0.8, 1.5, 0);
                        sound(Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.2f, 0.85f);
                    }
                    if (left != null && left.alive) fistContact(left, 9);
                    if (right != null && right.alive) fistContact(right, 9);
                }
            }
            default -> {
            }
        }
    }

    private void fireSkullBurst(LivingEntity tg, int count) {
        Location from = chest();
        boolean multi = targets().size() > 1;
        Vector base = aim(from, tg, 0.42, false);
        for (int i = 0; i < count; i++) {
            LivingEntity st = multi ? pickTarget(i) : tg;
            if (st == null) st = tg;
            double off = count == 1 ? 0 : -36 + 72.0 * i / (count - 1);
            Vector dir = multi ? aim(from, st, 0.42, false) : base;
            Vector v = dir.clone().rotateAroundY(Math.toRadians(off * (multi ? 0.35 : 1.0)));
            Shot s = shoot(from, v, 8, "piglin_head", 0.85);
            s.homing = 0.055;
            s.homingTarget = st.getUniqueId();
            s.life = 95;
            s.each = sh -> w.spawnParticle(Particle.DUST, sh.loc(), 1, 0.08, 0.08, 0.08, 0,
                    new Particle.DustOptions(CRIMSON, 1.1f));
        }
        sound(Sound.ENTITY_WITHER_SHOOT, 1.1f, 0.75f);
    }

    private void fistContact(Fist f, double dmg) {
        if (!f.alive) return;
        for (LivingEntity e : targets()) {
            if (e.getLocation().distanceSquared(f.pos) > 2.2 * 2.2) continue;
            Long cd = fistHitCd.get(e.getUniqueId());
            if (cd != null && t < cd) continue;
            fistHitCd.put(e.getUniqueId(), t + 14);
            if (!hurt(e, dmg)) continue;
            Vector away = e.getLocation().toVector().subtract(f.pos.toVector()).setY(0);
            if (away.lengthSquared() < 0.01) away = new Vector(1, 0, 0);
            e.setVelocity(away.normalize().multiply(1.0).setY(0.35));
        }
    }

    @Override
    void always() {
        float yaw = overrideYaw != null ? overrideYaw : (body != null ? body.getLocation().getYaw() : 0f);
        if (left != null && left.alive) left.sync(yaw);
        if (right != null && right.alive) right.sync(yaw);
        shielded = false;
        if (t % 8 == 0 && fistsAlive() > 0 && !spinning) {
            w.spawnParticle(Particle.DUST, chest(), 4, 0.9, 1.0, 0.9, 0,
                    new Particle.DustOptions(PINK_DUST, 1.1f));
        }
    }

    @Override
    void hitBody(Player by, Entity what, double amount) {
        if (left != null && left.alive && what.equals(left.hitbox)) {
            hitFist(by, left, amount);
            return;
        }
        if (right != null && right.alive && what.equals(right.hitbox)) {
            hitFist(by, right, amount);
            return;
        }
        int alive = fistsAlive();
        double mult;
        if (alive == 2) mult = spinning ? 0.65 : 0.20;
        else if (alive == 1) mult = spinning ? 0.85 : 0.45;
        else mult = spinning ? 1.2 : 1.0;
        damageTaken = mult;
        if (alive > 0 && !spinning) {
            kit.note(by, Component.text("Guard unbroken (" + alive + " fist" + (alive == 1 ? "" : "s")
                    + " left) \u2014 smash the fists!", JackedPig.PINK));
        }
        super.hitBody(by, what, amount);
    }

    private void hitFist(Player by, Fist f, double amount) {
        if (ended || !f.alive) return;
        Long cd = fistDmgCd.get(by.getUniqueId());
        if (cd != null && t < cd) return;
        fistDmgCd.put(by.getUniqueId(), t + 4);
        if (invuln > 0) {
            w.playSound(f.pos, Sound.BLOCK_ANVIL_LAND, 0.6f, 1.8f);
            kit.note(by, Component.text(friend.name() + " can't be hurt right now", NamedTextColor.GRAY));
            return;
        }
        double d = Math.max(1.0, amount) * kit.power(by) * gear(by);
        f.hp -= d;
        dealt.merge(by.getUniqueId(), d, Double::sum);
        recordThreat(by, d);
        w.playSound(f.pos, Sound.ENTITY_IRON_GOLEM_HURT, 1.1f, 0.85f);
        w.spawnParticle(Particle.DAMAGE_INDICATOR, f.pos, (int) Math.min(8, d / 2), 0.35, 0.35, 0.35, 0.1);
        if (f.hitbox != null && f.hitbox.isValid()) {
            f.hitbox.playHurtAnimation(0);
            f.hitbox.customName(f.nameComp());
        }
        if (f.hp <= 0) {
            f.shatter();
            say(f == left ? "MY LEFT HOOK!!" : "MY RIGHT CROSS!!");
            if (fistsAlive() == 0 && !armsBrokenAnnounced) {
                armsBrokenAnnounced = true;
                say("BOTH ARMS DOWN?! NOW FEEL THE NECK!!");
                w.playSound(pos, Sound.ENTITY_ENDER_DRAGON_GROWL, 1.8f, 0.75f);
            }
        }
    }

    @Override
    String phaseLine(int ph) {
        return ph == 2
                ? "Okay. Gloves off. Time for the heavy sets."
                : "NO MORE WARM-UPS. FULL PR MODE!!";
    }

    @Override
    String winLine() {
        return pick("Failed rep. Get back on the bench.", "Not even close, skinny.");
    }

    @Override
    String loseLine() {
        return "...Respect. You actually broke my guard. I'll be in the gym.";
    }
}
