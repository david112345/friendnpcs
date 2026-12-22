package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import org.bukkit.entity.Mannequin;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;

/**
 * One boss fight: a friend, an arena, and whoever is standing in it.
 *
 * The boss is a big flying copy of the friend. Its health is our own number (not the entity's),
 * shown in a boss bar. It has three phases (at 2/3 and 1/3 health), each adding moves. Every
 * attack is made of hazards that the engine moves and checks each tick: bullets, telegraphed
 * circles, shockwaves you jump over, beams, dashes. Nothing touches a block: bullets fly through
 * walls, explosions are particles. Damage mostly ignores armor enchantments (armor still helps a
 * bit), so dodging is what wins.
 */
abstract class BossFight {

    // ================================================================ setup

    protected final FriendNPCsPlugin plugin;
    protected final Bosses bosses;
    protected final Friend friend;
    protected final World w;
    protected final Location center;   // arena centre, on the floor
    protected final double radius;
    protected final double floorY;
    protected final UUID starter;

    protected LivingEntity body;
    protected Location pos;            // the boss's feet
    protected double scale = 1.7;
    protected double hp, maxHp;
    protected int phase = 1;
    protected long t;                  // ticks since the fight started
    protected int invuln;              // ticks of not taking damage (phase changes)
    protected boolean shielded;        // e.g. Derek behind his girlfriends
    protected double damageTaken = 1.0;// multiplier on damage the boss takes
    protected double contactDamage = 9;
    protected boolean dashing;
    protected boolean ended;

    private final BossBar bar;
    private final Set<UUID> fighters = new LinkedHashSet<>();
    private final Set<UUID> everFought = new LinkedHashSet<>();
    private final Set<UUID> watchers = new LinkedHashSet<>(); // everyone in the arena sees the bar, creative too
    final Map<UUID, Double> dealt = new HashMap<>();
    private final Map<UUID, Long> contactCd = new HashMap<>();
    private final Map<UUID, Long> hitCd = new HashMap<>();
    private final List<Hazard> hazards = new ArrayList<>();
    private final List<Hazard> newHazards = new ArrayList<>();
    protected final List<Entity> adds = new ArrayList<>();
    protected final List<Entity> extraBodies = new ArrayList<>();
    LivingEntity dummy; // admin test target

    private String move;
    private int moveAt, moveLen, rest = 40;
    private String lastMove;
    private UUID targetId;
    private long retargetAt;
    private long lastSwitchAt;
    private final Map<UUID, Double> threat = new HashMap<>();
    private int emptyTicks;
    protected int startCountdown = 100;
    protected Float overrideYaw = null;
    private long titleHoldUntilMs;
    private static boolean hurting;

    static boolean hurting() {
        return hurting;
    }

    int emptyGraceSeconds() {
        return Math.max(0, plugin.getConfig().getInt("bosses.empty-grace-seconds", 20));
    }

    private int emptyGraceTicks() {
        return emptyGraceSeconds() * 20;
    }

    /** Called every tick while waiting for challengers to re-enter during the grace window. */
    protected void onWaitingTick() {
    }

    protected BossFight(FriendNPCsPlugin plugin, Bosses bosses, Friend friend, Location center, double radius, UUID starter) {
        this.plugin = plugin;
        this.bosses = bosses;
        this.friend = friend;
        this.w = center.getWorld();
        this.center = center.clone();
        this.radius = radius;
        this.floorY = center.getY();
        this.starter = starter;
        this.pos = center.clone().add(0, 4, 0);
        this.bar = BossBar.bossBar(title(), 1f, barColor(), BossBar.Overlay.NOTCHED_10);
    }

    // ---------------------------------------------------------------- per boss

    /** e.g. "the Tryhard" */
    abstract String epithet();

    abstract TextColor color();

    abstract BossBar.Color barColor();

    /** The moves available in the current phase, as name, length in ticks, weight. */
    abstract List<Move> moves();

    /** One tick of a move: {@code at} counts up from 0 to the move's length. */
    abstract void step(String move, int at);

    /** Between moves. Default: hover near the target. */
    void idle() {
        LivingEntity tg = target();
        if (tg != null) hoverNear(tg, 6, 2.5, 0.22);
    }

    /** Called once when a new phase starts (2 or 3). */
    void onPhase(int phase) {
    }

    /** Every tick, whatever the move (passive effects). */
    void always() {
    }

    abstract String phaseLine(int phase);

    abstract String winLine();   // the boss beat you

    abstract String loseLine();  // you beat the boss

    record Move(String name, int ticks, int weight) {
    }

    Component title() {
        return Component.text(friend.name() + ", " + epithet(), color()).decorate(TextDecoration.BOLD);
    }

    // ================================================================ lifecycle

    double baseHealth() {
        return plugin.getConfig().getDouble("bosses.health", 2400);
    }

    protected void onBodySpawned() {
    }

    protected void onEnd(boolean won) {
    }

    void begin(List<Player> players) {
        for (Player p : players) join(p);
        double base = baseHealth();
        maxHp = base * (1 + 0.7 * Math.max(0, fighters.size() - 1));
        hp = maxHp;
        for (Player p : players) {
            p.showTitle(Title.title(title(), Component.text("get ready", NamedTextColor.GRAY),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(2500), Duration.ofMillis(800))));
            p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.8f, 1.2f);
        }
        titleHoldUntilMs = System.currentTimeMillis() + 1800L;
    }

    private void spawnBody() {
        pos = center.clone().add(0, 3, 0);
        body = createBody(pos);
        w.strikeLightningEffect(pos);
        w.spawnParticle(Particle.EXPLOSION_EMITTER, pos, 2);
        say(pick(openLines()));
        onBodySpawned();
    }

    /** Creates the boss's visible body entity. Override for non-mannequin bosses (e.g. giant Villager). */
    protected LivingEntity createBody(Location at) {
        return spawnLook(at, Component.text(friend.name(), color()).decorate(TextDecoration.BOLD), friend.look(), scale);
    }

    String[] openLines() {
        return new String[]{"you really wanna do this?"};
    }

    /** A big mannequin that looks like the friend and can be hit. */
    Mannequin spawnLook(Location at, Component name, NpcBody.Skin look, double s) {
        return w.spawn(at, Mannequin.class, m -> {
            NpcBody.markOwned(m, "boss:" + friend.id);
            m.customName(name);
            m.setCustomNameVisible(true);
            m.setDescription(null);
            m.setImmovable(true);
            m.setGravity(false);
            m.setSilent(true);
            m.setRemoveWhenFarAway(false);
            var profile = look.profile();
            if (profile != null) m.setProfile(profile);
            AttributeInstance sc = m.getAttribute(Attribute.SCALE);
            if (sc != null) sc.setBaseValue(s);
        });
    }

    boolean isBody(Entity e) {
        return e.equals(body) || extraBodies.contains(e);
    }

    /** Ends the fight. {@code won} = the players won. */
    void end(boolean won) {
        if (ended) return;
        ended = true;
        onEnd(won);
        for (Hazard h : hazards) h.remove();
        hazards.clear();
        for (Hazard h : newHazards) h.remove();
        newHazards.clear();
        for (Entity e : adds) if (e.isValid()) e.remove();
        adds.clear();
        for (Entity e : extraBodies) if (e.isValid()) e.remove();
        extraBodies.clear();
        Set<UUID> seen = new LinkedHashSet<>(everFought);
        seen.addAll(watchers);
        for (UUID id : seen) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.hideBossBar(bar);
        }
        watchers.clear();
        if (dummy != null && dummy.isValid()) dummy.remove();
        if (body != null && body.isValid()) {
            Location l = body.getLocation();
            if (won) {
                sayAt(l, loseLine());
                for (int i = 0; i < 3; i++) w.strikeLightningEffect(l);
                w.spawnParticle(Particle.EXPLOSION_EMITTER, l, 3, 1, 1, 1);
                w.spawnParticle(Particle.TOTEM_OF_UNDYING, l.clone().add(0, 1, 0), 150, 1, 1.5, 1, 0.5);
                w.playSound(l, Sound.UI_TOAST_CHALLENGE_COMPLETE, 2f, 1f);
            } else {
                sayAt(l, winLine());
                w.spawnParticle(Particle.POOF, l, 40, 0.6, 1, 0.6, 0.05);
            }
            body.remove();
        }
        bosses.fightEnded(this, won);
    }

    Set<UUID> everFought() {
        return everFought;
    }

    // ================================================================ the tick

    void tick() {
        if (ended) return;
        if (startCountdown > 0) {
            refreshFighters();
            if (fighters.isEmpty() && dummy == null) {
                handleEmptyArena(true);
                return;
            }
            if (emptyTicks > 0) {
                emptyTicks = 0;
                bar.name(title());
            }
            startCountdown--;
            if (startCountdown % 20 == 0 && startCountdown > 0) {
                for (Player p : players()) {
                    p.sendActionBar(Component.text(friend.name() + " shows up in " + startCountdown / 20 + "...", color()));
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1f, 0.6f);
                }
            }
            w.spawnParticle(Particle.PORTAL, center.clone().add(0, 3, 0), 30, 1, 1.5, 1, 0.3);
            if (startCountdown == 0) spawnBody();
            return;
        }
        if (body == null || !body.isValid()) {
            end(false);
            return;
        }
        t++;
        if (t % 10 == 0 || fighters.isEmpty() || emptyTicks > 0) refreshFighters();
        if (fighters.isEmpty() && (dummy == null || !dummy.isValid())) {
            handleEmptyArena(false);
            return;
        }
        if (emptyTicks > 0) {
            emptyTicks = 0;
            rest = 20;
            updateBarName();
            for (Entity e : adds) {
                if (e instanceof Mob m && m.isValid()) {
                    LivingEntity want = spreadAddTarget(m);
                    if (want != null) m.setTarget(want);
                }
            }
            say(pick("Back for more?", "Not done yet?", "Who's next?"));
        }
        if (t % 20 == 0) threat.replaceAll((k, v) -> v * 0.85);
        if (t % 40 == 0) {
            for (Entity e : adds) {
                if (e instanceof Mob m && m.isValid() && (m.getTarget() == null || !isFighter(m.getTarget()))) {
                    LivingEntity want = spreadAddTarget(m);
                    if (want != null) m.setTarget(want);
                }
            }
        }
        if (invuln > 0) invuln--;

        // phases
        double frac = hp / maxHp;
        if (phase == 1 && frac <= 2.0 / 3) startPhase(2);
        else if (phase == 2 && frac <= 1.0 / 3) startPhase(3);

        // moves
        if (invuln > 30) {
            pos = pos.clone().add(0, 0.03, 0);
        } else if (move == null) {
            idle();
            if (--rest <= 0) pickMove();
        } else {
            step(move, moveAt);
            moveAt++;
            if (moveAt >= moveLen) {
                move = null;
                dashing = false;
                rest = phase == 1 ? 30 : phase == 2 ? 22 : 14;
            }
        }
        always();

        // hazards (ones made while ticking join next tick)
        hazards.addAll(newHazards);
        newHazards.clear();
        for (Iterator<Hazard> it = hazards.iterator(); it.hasNext(); ) {
            Hazard h = it.next();
            boolean keep;
            try {
                keep = h.tick();
            } catch (Throwable ex) {
                keep = false;
            }
            if (!keep) {
                h.remove();
                it.remove();
            }
        }
        adds.removeIf(e -> !e.isValid());
        for (Entity e : adds) {
            if (e.getLocation().distanceSquared(center) > Math.pow(radius + 6, 2)) e.teleport(center.clone().add(0, 2, 0));
        }

        // body
        clampPos();
        LivingEntity tg = target();
        float yaw = overrideYaw != null ? overrideYaw : (tg != null ? yawTo(pos, tg.getLocation()) : body.getLocation().getYaw());
        Location to = pos.clone();
        to.setYaw(yaw);
        to.setPitch(0);
        body.teleport(to);
        contact();
        if (shielded && t % 4 == 0) {
            w.spawnParticle(Particle.ENCHANT, pos.clone().add(0, scale, 0), 20, 0.7 * scale, scale, 0.7 * scale, 0.6);
        }

        // bar
        bar.progress((float) Math.max(0, Math.min(1, hp / maxHp)));
        if (t % 20 == 0) {
            updateBarName();
        }
    }

    private void updateBarName() {
        bar.name(title().append(Component.text("  " + (int) Math.ceil(hp) + " / " + (int) maxHp
                + (shielded ? "  (shielded)" : ""), NamedTextColor.GRAY).decoration(TextDecoration.BOLD, false)));
    }

    private void handleEmptyArena(boolean countdown) {
        int grace = emptyGraceTicks();
        if (grace <= 0) {
            end(false);
            return;
        }
        if (emptyTicks == 0) {
            for (Hazard h : hazards) h.remove();
            hazards.clear();
            for (Hazard h : newHazards) h.remove();
            newHazards.clear();
            move = null;
            dashing = false;
            rest = 20;
            overrideYaw = null;
            targetId = null;
            for (Entity e : adds) {
                if (e instanceof Mob m && m.isValid()) m.setTarget(null);
            }
        }
        emptyTicks++;
        if (!countdown && body != null && body.isValid()) {
            glide(center.clone().add(0, 3.5 + Math.sin(emptyTicks / 15.0) * 0.4, 0), 0.25);
            clampPos();
            Player near = null;
            double best = Math.pow(radius + 36, 2);
            for (Player p : w.getPlayers()) {
                double d = p.getLocation().distanceSquared(center);
                if (d <= best) {
                    best = d;
                    near = p;
                }
            }
            float yaw = near != null ? yawTo(pos, near.getLocation()) : body.getLocation().getYaw();
            Location to = pos.clone();
            to.setYaw(yaw);
            to.setPitch(0);
            body.teleport(to);
            onWaitingTick();
            adds.removeIf(e -> !e.isValid());
            for (Entity e : adds) {
                if (e.getLocation().distanceSquared(center) > Math.pow(radius - 2, 2)) e.teleport(center.clone().add(0, 2, 0));
            }
        }
        if (emptyTicks % 20 == 1) {
            int secs = Math.max(1, (grace - emptyTicks + 19) / 20);
            bar.name(title().append(Component.text("  Waiting for challengers... " + secs + "s",
                    NamedTextColor.YELLOW).decoration(TextDecoration.BOLD, false)));
            double reach = Math.pow(radius + 36, 2);
            for (Player p : w.getPlayers()) {
                if (everFought.contains(p.getUniqueId()) || p.getLocation().distanceSquared(center) <= reach) {
                    p.showBossBar(bar);
                    if (!p.isDead()) {
                        p.sendActionBar(Component.text("Re-enter " + friend.name() + "'s arena within "
                                + secs + "s to continue the fight!", NamedTextColor.YELLOW));
                    }
                }
            }
        }
        if (emptyTicks >= grace) {
            end(false);
        }
    }

    private void pickMove() {
        List<Move> ms = moves();
        int total = 0;
        for (Move m : ms) if (!m.name().equals(lastMove) || ms.size() == 1) total += m.weight();
        int r = ThreadLocalRandom.current().nextInt(Math.max(1, total));
        for (Move m : ms) {
            if (m.name().equals(lastMove) && ms.size() > 1) continue;
            r -= m.weight();
            if (r < 0) {
                startMove(m);
                return;
            }
        }
        startMove(ms.get(0));
    }

    /** Forces a move now (used by scripts and the admin test command). */
    void startMove(Move m) {
        rotateTarget();
        move = m.name();
        lastMove = m.name();
        moveAt = 0;
        moveLen = m.ticks();
    }

    void forcePhase(int ph) {
        while (phase < ph) {
            hp = Math.min(hp, maxHp * (phase == 1 ? 0.66 : 0.33));
            startPhase(phase + 1);
        }
    }

    private void startPhase(int ph) {
        phase = ph;
        invuln = 50;
        move = null;
        rest = 50;
        for (Hazard h : hazards) h.remove();
        hazards.clear();
        for (Hazard h : newHazards) h.remove();
        newHazards.clear();
        w.playSound(pos, Sound.ENTITY_ENDER_DRAGON_GROWL, 2f, ph == 3 ? 0.7f : 1f);
        w.spawnParticle(Particle.SONIC_BOOM, pos.clone().add(0, scale, 0), 1);
        for (LivingEntity e : targets()) {
            Vector away = e.getLocation().toVector().subtract(pos.toVector()).setY(0);
            if (away.lengthSquared() < 0.01) away = new Vector(1, 0, 0);
            e.setVelocity(away.normalize().multiply(1.4).setY(0.5));
            if (e instanceof Player p) {
                p.showTitle(Title.title(Component.text(ph == 3 ? "ENRAGED" : "PHASE " + ph, color()),
                        Component.text(phaseLine(ph), NamedTextColor.GRAY),
                        Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(1500), Duration.ofMillis(500))));
            }
        }
        titleHoldUntilMs = System.currentTimeMillis() + 1800L;
        if (ph == 3) body.setGlowing(true);
        bar.color(ph == 3 ? BossBar.Color.RED : barColor());
        onPhase(ph);
    }

    // ================================================================ who's fighting

    boolean inArena(Location l) {
        if (l.getWorld() != w) return false;
        double dx = l.getX() - center.getX(), dz = l.getZ() - center.getZ();
        return dx * dx + dz * dz <= (radius + 4) * (radius + 4) && l.getY() > floorY - 4 && l.getY() < floorY + 28;
    }

    boolean canJoin(Player p) {
        return p != null && !p.isDead() && fightable(p) && inArena(p.getLocation());
    }

    void join(Player p) {
        bosses.markRecentFighter(p);
        if (fighters.add(p.getUniqueId())) {
            p.showBossBar(bar);
            if (everFought.add(p.getUniqueId()) && maxHp > 0) {
                // someone joined late: the boss gets tougher, never weaker
                double add = baseHealth() * 0.7;
                maxHp += add;
                hp += add;
            }
        }
        everFought.add(p.getUniqueId());
    }

    private void onFighterRemoved(UUID id, Player p) {
        threat.remove(id);
        if (p != null) bosses.markRecentFighter(p);
        if (id.equals(targetId)) {
            targetId = null;
            retargetAt = 0;
        }
        if (p != null) {
            for (Entity e : adds) {
                if (e instanceof Mob m && m.isValid() && p.equals(m.getTarget())) {
                    m.setTarget(spreadAddTarget(m));
                }
            }
        }
    }

    void leave(Player p, String why) {
        bosses.markRecentFighter(p);
        if (fighters.remove(p.getUniqueId())) {
            p.hideBossBar(bar);
            watchers.remove(p.getUniqueId());
            if (why != null) p.sendMessage(Component.text(why, NamedTextColor.GRAY));
        }
        onFighterRemoved(p.getUniqueId(), p);
    }

    void refreshFighters() {
        for (Iterator<UUID> it = fighters.iterator(); it.hasNext(); ) {
            UUID id = it.next();
            Player p = Bukkit.getPlayer(id);
            if (p == null || p.isDead() || !inArena(p.getLocation())) {
                it.remove();
                if (p != null && !p.isDead()) {
                    p.hideBossBar(bar);
                    p.sendMessage(Component.text("Beyond the chalk line, " + friend.name() + " waits.", NamedTextColor.GRAY));
                }
                onFighterRemoved(id, p);
            }
        }
        for (Player p : w.getPlayers()) {
            if (!p.isDead() && fightable(p) && inArena(p.getLocation())) join(p);
        }
        // anyone standing in the arena sees the bar, even in creative/spectator where the boss ignores them
        double graceReach = Math.pow(radius + 36, 2);
        for (Iterator<UUID> it = watchers.iterator(); it.hasNext(); ) {
            UUID id = it.next();
            Player p = Bukkit.getPlayer(id);
            boolean keepForGrace = emptyTicks > 0 && p != null && p.getWorld() == w
                    && (everFought.contains(id) || p.getLocation().distanceSquared(center) <= graceReach);
            if (p == null || (!inArena(p.getLocation()) && !keepForGrace)) {
                it.remove();
                if (p != null && !fighters.contains(id)) p.hideBossBar(bar);
            }
        }
        for (Player p : w.getPlayers()) {
            if (inArena(p.getLocation()) && watchers.add(p.getUniqueId())) p.showBossBar(bar);
        }
    }

    private static boolean fightable(Player p) {
        return p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE;
    }

    List<Player> players() {
        List<Player> l = new ArrayList<>();
        for (UUID id : fighters) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) l.add(p);
        }
        return l;
    }

    boolean isFighter(Entity e) {
        return fighters.contains(e.getUniqueId()) || (dummy != null && e.equals(dummy));
    }

    List<LivingEntity> targets() {
        List<LivingEntity> l = new ArrayList<>(players());
        if (dummy != null && dummy.isValid()) l.add(dummy);
        return l;
    }

    /** Threat-weighted rotating target: avoids locking onto one player in multiplayer. */
    LivingEntity target() {
        List<LivingEntity> ts = targets();
        if (ts.isEmpty()) return null;
        if (ts.size() == 1) {
            LivingEntity only = ts.get(0);
            targetId = only.getUniqueId();
            return only;
        }
        LivingEntity cur = null;
        for (LivingEntity e : ts) if (e.getUniqueId().equals(targetId)) cur = e;
        if (cur == null || t >= retargetAt) {
            cur = pickNextTarget(ts, cur == null ? null : cur.getUniqueId());
            targetId = cur.getUniqueId();
            retargetAt = t + 65;
            lastSwitchAt = t;
        }
        return cur;
    }

    private LivingEntity pickNextTarget(List<LivingEntity> ts, UUID exclude) {
        List<LivingEntity> pool = new ArrayList<>();
        for (LivingEntity e : ts) {
            if (exclude == null || !e.getUniqueId().equals(exclude)) pool.add(e);
        }
        if (pool.isEmpty()) pool = ts;
        double total = 0;
        double[] weights = new double[pool.size()];
        for (int i = 0; i < pool.size(); i++) {
            double wgt = 1.0 + Math.min(2.5, threat.getOrDefault(pool.get(i).getUniqueId(), 0.0) / 30.0);
            weights[i] = wgt;
            total += wgt;
        }
        double roll = ThreadLocalRandom.current().nextDouble(total);
        for (int i = 0; i < pool.size(); i++) {
            roll -= weights[i];
            if (roll <= 0) return pool.get(i);
        }
        return pool.get(pool.size() - 1);
    }

    void rotateTarget() {
        List<LivingEntity> ts = targets();
        if (ts.size() <= 1 || t < lastSwitchAt + 35) return;
        LivingEntity next = pickNextTarget(ts, targetId);
        targetId = next.getUniqueId();
        retargetAt = t + 65;
        lastSwitchAt = t;
    }

    protected void recordThreat(Player by, double amount) {
        if (by == null || amount <= 0) return;
        threat.merge(by.getUniqueId(), amount, Double::sum);
        if (targets().size() > 1 && !by.getUniqueId().equals(targetId) && t >= lastSwitchAt + 40) {
            double curThreat = targetId == null ? 0.0 : threat.getOrDefault(targetId, 0.0);
            if (threat.getOrDefault(by.getUniqueId(), 0.0) >= Math.max(12.0, curThreat * 1.35)) {
                targetId = by.getUniqueId();
                retargetAt = t + 70;
                lastSwitchAt = t;
                threat.replaceAll((k, v) -> v * 0.45);
            }
        }
    }

    LivingEntity pickTarget(int index) {
        List<LivingEntity> ts = targets();
        if (ts.isEmpty()) return null;
        return ts.get(Math.floorMod(index, ts.size()));
    }

    LivingEntity randomTarget() {
        List<LivingEntity> ts = targets();
        if (ts.isEmpty()) return null;
        return ts.get(rng().nextInt(ts.size()));
    }

    LivingEntity secondaryTarget() {
        List<LivingEntity> ts = targets();
        if (ts.isEmpty()) return null;
        if (ts.size() == 1) return target();
        List<LivingEntity> others = new ArrayList<>();
        for (LivingEntity e : ts) {
            if (!e.getUniqueId().equals(targetId)) others.add(e);
        }
        if (others.isEmpty()) return target();
        return others.get(Math.floorMod((int) (t / 60), others.size()));
    }

    LivingEntity nearestTarget(Location from) {
        LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (LivingEntity e : targets()) {
            if (e.getWorld() != from.getWorld()) continue;
            double d = e.getLocation().distanceSquared(from);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    LivingEntity spreadAddTarget(Mob mob) {
        List<LivingEntity> ts = targets();
        if (ts.isEmpty()) return null;
        if (ts.size() == 1) return ts.get(0);
        Map<UUID, Integer> counts = new HashMap<>();
        for (Entity e : adds) {
            if (e == mob || !(e instanceof Mob m) || !m.isValid()) continue;
            LivingEntity mt = m.getTarget();
            if (mt != null) counts.merge(mt.getUniqueId(), 1, Integer::sum);
        }
        Location from = mob.getLocation();
        LivingEntity best = null;
        int bestCount = Integer.MAX_VALUE;
        double bestDist = Double.MAX_VALUE;
        for (LivingEntity e : ts) {
            int c = counts.getOrDefault(e.getUniqueId(), 0);
            double d = e.getWorld() == from.getWorld() ? e.getLocation().distanceSquared(from) : Double.MAX_VALUE;
            if (c < bestCount || (c == bestCount && d < bestDist)) {
                bestCount = c;
                bestDist = d;
                best = e;
            }
        }
        return best;
    }

    // ================================================================ taking damage

    /** A fighter hit the boss for {@code amount}. */
    void damage(Player by, double amount, Entity hitWhat) {
        if (ended || body == null) return;
        long now = t;
        Long cd = hitCd.get(by.getUniqueId());
        if (cd != null && now < cd) return;
        hitCd.put(by.getUniqueId(), now + 4);
        if (invuln > 0 || shielded) {
            w.playSound(pos, Sound.BLOCK_ANVIL_LAND, 0.6f, 1.8f);
            by.sendActionBar(Component.text(shielded ? shieldHint() : friend.name() + " can't be hurt right now", NamedTextColor.GRAY));
            return;
        }
        double d = Math.max(1, amount) * damageTaken * (phase == 3 ? 0.85 : 1);
        hp -= d;
        dealt.merge(by.getUniqueId(), d, Double::sum);
        recordThreat(by, d);
        body.playHurtAnimation(0);
        w.playSound(pos, Sound.ENTITY_PLAYER_HURT, 1f, 0.7f);
        w.spawnParticle(Particle.DAMAGE_INDICATOR, pos.clone().add(0, scale * 1.2, 0), (int) Math.min(10, d / 2), 0.4, 0.4, 0.4, 0.1);
        if (hp <= 0) {
            hp = 0;
            end(true);
        }
    }

    /** Something of the boss's got hit (its body, or a clone / partner). */
    void hitBody(Player by, Entity what, double amount) {
        damage(by, amount, what);
    }

    String shieldHint() {
        return "Shielded! Deal with the others first.";
    }

    // ================================================================ hurting players

    /** Mostly true damage: armor points cut it by up to half; protection enchantments don't. */
    void hurt(LivingEntity e, double dmg) {
        if (e instanceof Player p && !fightable(p)) return;
        if (dmg <= 0 || e.isDead()) return;
        double armor = 0;
        AttributeInstance a = e.getAttribute(Attribute.ARMOR);
        if (a != null) armor = a.getValue();
        double mult = plugin.getConfig().getDouble("bosses.damage-multiplier", 1.0);
        double d = dmg * (1 - Math.min(0.5, armor / 40.0)) * mult * (phase == 3 ? 1.2 : 1);
        if (e instanceof Player p) {
            bosses.markRecentFighter(p);
            bosses.lastHitBy.put(p.getUniqueId(), friend.name() + ", " + epithet());
        }
        DamageSource src = DamageSource.builder(DamageType.SONIC_BOOM)
                .withCausingEntity(body).withDirectEntity(body).build();
        hurting = true;
        try {
            e.damage(d, src);
        } finally {
            hurting = false;
        }
    }

    private void contact() {
        double reach = 0.35 * scale + 0.55;
        double top = pos.getY() + 1.8 * scale;
        for (LivingEntity e : targets()) {
            Location l = e.getLocation();
            double dx = l.getX() - pos.getX(), dz = l.getZ() - pos.getZ();
            if (dx * dx + dz * dz > reach * reach) continue;
            if (l.getY() + 1.8 < pos.getY() || l.getY() > top) continue;
            Long cd = contactCd.get(e.getUniqueId());
            if (cd != null && t < cd) continue;
            contactCd.put(e.getUniqueId(), t + 15);
            hurt(e, contactDamage * (dashing ? 1.5 : 1));
            Vector away = new Vector(dx, 0, dz);
            if (away.lengthSquared() < 0.01) away = new Vector(0, 0, 1);
            e.setVelocity(away.normalize().multiply(dashing ? 1.3 : 0.8).setY(0.45));
        }
    }

    // ================================================================ movement

    void clampPos() {
        double dx = pos.getX() - center.getX(), dz = pos.getZ() - center.getZ();
        double d = Math.sqrt(dx * dx + dz * dz), max = radius - 1;
        if (d > max) {
            pos.setX(center.getX() + dx / d * max);
            pos.setZ(center.getZ() + dz / d * max);
        }
        if (pos.getY() < floorY) pos.setY(floorY);
        if (pos.getY() > floorY + 9) pos.setY(floorY + 9);
    }

    /** Moves toward a point at most {@code speed} blocks this tick. Returns true when there. */
    boolean glide(Location dest, double speed) {
        Vector v = dest.toVector().subtract(pos.toVector());
        double d = v.length();
        if (d <= speed) {
            pos = dest.clone();
            return true;
        }
        pos = pos.clone().add(v.multiply(speed / d));
        return false;
    }

    void hoverNear(LivingEntity tg, double dist, double height, double speed) {
        Location tl = tg.getLocation();
        Vector from = pos.toVector().subtract(tl.toVector()).setY(0);
        if (from.lengthSquared() < 0.01) from = new Vector(1, 0, 0);
        from.normalize();
        // circle around them slowly
        double ang = Math.toRadians(1.2);
        double x = from.getX() * Math.cos(ang) - from.getZ() * Math.sin(ang);
        double z = from.getX() * Math.sin(ang) + from.getZ() * Math.cos(ang);
        Location dest = tl.clone().add(x * dist, 0, z * dist);
        dest.setY(floorY + height + Math.sin(t / 15.0) * 0.4);
        glide(dest, speed);
    }

    Location eye() {
        return pos.clone().add(0, 1.5 * scale, 0);
    }

    Location chest() {
        return pos.clone().add(0, 1.0 * scale, 0);
    }

    static float yawTo(Location from, Location to) {
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** A random spot on the arena floor (within {@code margin} of the edge). */
    Location randomSpot(double margin) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double a = r.nextDouble(Math.PI * 2), d = Math.sqrt(r.nextDouble()) * (radius - margin);
        return center.clone().add(Math.cos(a) * d, 0, Math.sin(a) * d);
    }

    Location floorAt(Location l) {
        Location c = l.clone();
        c.setY(floorY);
        return c;
    }

    static Location bodyCenter(LivingEntity e) {
        return e.getLocation().add(0, e.getHeight() / 2, 0);
    }

    /** Where to aim at someone, leading them by their velocity. */
    Vector aim(Location from, LivingEntity tg, double speed, boolean lead) {
        Location at = bodyCenter(tg);
        if (lead) {
            double time = at.distance(from) / speed;
            Vector v = tg.getVelocity().clone().setY(0);
            at.add(v.multiply(Math.min(time, 25)));
        }
        Vector d = at.toVector().subtract(from.toVector());
        if (d.lengthSquared() < 0.001) d = new Vector(0, 0, 1);
        return d.normalize().multiply(speed);
    }

    // ================================================================ hazards

    interface Hazard {
        boolean tick();

        default void remove() {
        }
    }

    void add(Hazard h) {
        newHazards.add(h);
    }

    static ItemStack look(String model) {
        ItemStack s = new ItemStack(Material.PAPER);
        ItemMeta m = s.getItemMeta();
        m.setItemModel(model.contains(":") ? NamespacedKey.fromString(model) : NamespacedKey.minecraft(model));
        s.setItemMeta(m);
        return s;
    }

    /** A bullet. Moves in a straight line (plus optional homing / gravity); hurts the first target it touches. */
    final class Shot implements Hazard {
        Vector p, v;
        double r, dmg, homing, gravity;
        UUID homingTarget;
        int life;
        boolean pierce;
        ItemDisplay e;
        Consumer<Shot> onLand;
        Consumer<Shot> each;
        int age;

        Shot(Location from, Vector vel, double dmg, ItemStack item, double size, double r, int life) {
            this.p = from.toVector();
            this.v = vel.clone();
            this.dmg = dmg;
            this.r = r;
            this.life = life;
            if (item != null) {
                float s = (float) size;
                e = w.spawn(from, ItemDisplay.class, d -> {
                    NpcBody.markOwned(d, "boss:" + friend.id);
                    d.setItemStack(item);
                    d.setBillboard(Display.Billboard.CENTER);
                    d.setTeleportDuration(1);
                    d.setBrightness(new Display.Brightness(15, 15));
                    d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                            new Vector3f(s, s, s), new AxisAngle4f()));
                });
            }
        }

        Location loc() {
            return p.toLocation(w);
        }

        @Override
        public boolean tick() {
            age++;
            if (homing > 0) {
                LivingEntity tg = null;
                if (homingTarget != null) {
                    for (LivingEntity cand : targets()) {
                        if (cand.getUniqueId().equals(homingTarget)) {
                            tg = cand;
                            break;
                        }
                    }
                }
                if (tg == null) {
                    tg = nearestTarget(loc());
                    if (tg != null) homingTarget = tg.getUniqueId();
                }
                if (tg != null) {
                    double speed = v.length();
                    Vector want = bodyCenter(tg).toVector().subtract(p).normalize().multiply(speed);
                    v.add(want.subtract(v).multiply(homing));
                    if (v.lengthSquared() > 0.0001) v.normalize().multiply(speed);
                }
            }
            v.setY(v.getY() - gravity);
            p.add(v);
            if (each != null) each.accept(this);
            if (e != null && e.isValid()) e.teleport(loc());
            if (dmg > 0) {
                for (LivingEntity tg : targets()) {
                    Location c = bodyCenter(tg);
                    double hr = r + 0.4;
                    double dx = c.getX() - p.getX(), dz = c.getZ() - p.getZ();
                    double dy = Math.max(0, Math.abs(c.getY() - p.getY()) - 0.5); // the body is tall
                    if (dx * dx + dz * dz + dy * dy < hr * hr) {
                        hurt(tg, dmg);
                        if (!pierce) return false;
                    }
                }
            }
            if (p.getY() < floorY + 0.1 && v.getY() < 0) {
                if (onLand != null) onLand.accept(this);
                return false;
            }
            double dx = p.getX() - center.getX(), dz = p.getZ() - center.getZ();
            if (dx * dx + dz * dz > (radius + 3) * (radius + 3)) return false;
            return --life > 0;
        }

        @Override
        public void remove() {
            if (e != null) e.remove();
        }
    }

    Shot shoot(Location from, Vector vel, double dmg, String model, double size) {
        Shot s = new Shot(from, vel, dmg, model == null ? null : look(model), size, 0.25 + size * 0.25, 160);
        add(s);
        return s;
    }

    /** {@code n} bullets in a flat ring. */
    void ring(Location from, int n, double speed, double dmg, String model, double offsetDeg) {
        for (int i = 0; i < n; i++) {
            double a = Math.toRadians(offsetDeg + 360.0 * i / n);
            shoot(from, new Vector(Math.cos(a), 0, Math.sin(a)).multiply(speed), dmg, model, 0.6);
        }
    }

    /** {@code n} bullets fanned around a direction. */
    void fan(Location from, Vector dir, int n, double spreadDeg, double speed, double dmg, String model, double size) {
        Vector flat = dir.clone();
        for (int i = 0; i < n; i++) {
            double off = n == 1 ? 0 : -spreadDeg / 2 + spreadDeg * i / (n - 1);
            Vector v = flat.clone().rotateAroundY(Math.toRadians(off));
            shoot(from, v.normalize().multiply(speed), dmg, model, size);
        }
    }

    /** A circle on the floor that flashes for {@code warn} ticks, then hurts everyone in it. */
    void circle(Location c, double r, int warn, double dmg, Color color, Runnable after) {
        Location at = floorAt(c);
        add(new Hazard() {
            int age;

            @Override
            public boolean tick() {
                age++;
                if (age % 3 == 0 || age > warn - 6) ringParticles(at, r, color, age > warn - 6 ? 1.3f : 0.9f);
                if (age < warn) return true;
                w.spawnParticle(Particle.EXPLOSION, at.clone().add(0, 0.5, 0), Math.max(1, (int) r), r / 2, 0.2, r / 2);
                w.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.3f);
                for (LivingEntity e : targets()) {
                    Location l = e.getLocation();
                    double dx = l.getX() - at.getX(), dz = l.getZ() - at.getZ();
                    if (dx * dx + dz * dz <= r * r && l.getY() < floorY + 3.5) {
                        hurt(e, dmg);
                        e.setVelocity(e.getVelocity().setY(0.6));
                    }
                }
                if (after != null) after.run();
                return false;
            }
        });
    }

    void ringParticles(Location at, double r, Color color, float size) {
        int n = (int) Math.max(10, r * 9);
        Particle.DustOptions dust = new Particle.DustOptions(color, size);
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n;
            w.spawnParticle(Particle.DUST, at.getX() + Math.cos(a) * r, floorY + 0.15, at.getZ() + Math.sin(a) * r,
                    1, 0, 0, 0, 0, dust);
        }
    }

    /** A ring that rolls out along the floor. Jump over it. */
    void shockwave(Location c, double speed, double maxR, double dmg, Color color) {
        Location at = floorAt(c);
        Set<UUID> hit = new java.util.HashSet<>();
        add(new Hazard() {
            double r = 0.5;

            @Override
            public boolean tick() {
                r += speed;
                ringParticles(at, r, color, 1.6f);
                for (LivingEntity e : targets()) {
                    if (hit.contains(e.getUniqueId())) continue;
                    Location l = e.getLocation();
                    double d = Math.hypot(l.getX() - at.getX(), l.getZ() - at.getZ());
                    if (Math.abs(d - r) < 0.7 && l.getY() < floorY + 0.7) {
                        hit.add(e.getUniqueId());
                        hurt(e, dmg);
                        Vector away = new Vector(l.getX() - at.getX(), 0, l.getZ() - at.getZ());
                        if (away.lengthSquared() > 0.01) e.setVelocity(away.normalize().multiply(0.9).setY(0.5));
                    }
                }
                return r < maxR;
            }
        });
    }

    /** A beam from a point along a (possibly turning) direction. Thin warning first, then it fires. */
    void beam(Location origin, DoubleSupplier yawDeg, double len, int warn, int fire, double dmg, Color color) {
        add(new Hazard() {
            int age;

            @Override
            public boolean tick() {
                age++;
                double a = Math.toRadians(yawDeg.getAsDouble());
                Vector dir = new Vector(-Math.sin(a), 0, Math.cos(a));
                boolean live = age > warn;
                double step = live ? 0.5 : 1.0;
                if (live || age % 2 == 0) {
                    Particle.DustOptions dust = new Particle.DustOptions(color, live ? 2.2f : 0.7f);
                    for (double d = 0.5; d < len; d += step) {
                        Location l = origin.clone().add(dir.clone().multiply(d));
                        w.spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0, dust);
                    }
                }
                if (live) {
                    for (LivingEntity e : targets()) {
                        Vector rel = bodyCenter(e).toVector().subtract(origin.toVector());
                        double along = rel.dot(dir);
                        if (along < 0 || along > len) continue;
                        Vector off = rel.clone().subtract(dir.clone().multiply(along));
                        if (Math.abs(off.getY()) < 1.3 && Math.hypot(off.getX(), off.getZ()) < 0.9) hurt(e, dmg);
                    }
                    if (age == warn + 1) w.playSound(origin, Sound.ENTITY_GUARDIAN_ATTACK, 1.5f, 1.4f);
                }
                return age < warn + fire;
            }
        });
    }

    /** Particles along a line, as a warning. */
    void lineWarn(Location a, Location b, Color color) {
        Vector d = b.toVector().subtract(a.toVector());
        double len = d.length();
        if (len < 0.01) return;
        d.normalize();
        Particle.DustOptions dust = new Particle.DustOptions(color, 1.0f);
        for (double s = 0; s < len; s += 0.8) {
            w.spawnParticle(Particle.DUST, a.clone().add(d.clone().multiply(s)), 1, 0, 0, 0, 0, dust);
        }
    }

    /** A point on the arena edge, opposite a spot. */
    Location edgeOpposite(Location from, Location through) {
        Vector d = through.toVector().subtract(from.toVector()).setY(0);
        if (d.lengthSquared() < 0.01) d = new Vector(1, 0, 0);
        d.normalize();
        Location l = center.clone();
        // walk from the centre along d to the edge
        double best = radius - 1.5;
        l.add(d.multiply(best));
        l.setY(floorY + 1);
        return l;
    }

    // ================================================================ adds

    <T extends Mob> T summon(Class<T> type, Location at, String name, Consumer<T> setup) {
        T m = w.spawn(at, type, e -> {
            NpcBody.markOwned(e, "boss:" + friend.id);
            e.customName(Component.text(name, color()));
            e.setCustomNameVisible(true);
            e.setRemoveWhenFarAway(false);
            if (setup != null) setup.accept(e);
        });
        LivingEntity tg = spreadAddTarget(m);
        if (tg != null) m.setTarget(tg);
        w.spawnParticle(Particle.POOF, at, 15, 0.3, 0.5, 0.3, 0.02);
        adds.add(m);
        return m;
    }

    int addsAlive(Class<?> type) {
        int n = 0;
        for (Entity e : adds) if (e.isValid() && type.isInstance(e)) n++;
        return n;
    }

    // ================================================================ talking

    void say(String line) {
        if (body != null) sayAt(body.getLocation(), line);
    }

    void sayAt(Location where, String line) {
        if (line == null || line.isBlank()) return;
        Component speaker = Component.text(friend.name(), color());
        boolean hold = System.currentTimeMillis() < titleHoldUntilMs;
        Component barLine = hold
                ? speaker.decorate(TextDecoration.BOLD)
                        .append(Component.text(": ", NamedTextColor.GRAY).decoration(TextDecoration.BOLD, false))
                        .append(Component.text(line, NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false))
                : null;
        for (Player p : w.getPlayers()) {
            if (p.getLocation().distanceSquared(where) >= 60 * 60) continue;
            if (hold) p.sendActionBar(barLine);
            else Friend.showFightLine(p, speaker, line);
        }
    }

    static String pick(String... lines) {
        return lines[ThreadLocalRandom.current().nextInt(lines.length)];
    }

    static ThreadLocalRandom rng() {
        return ThreadLocalRandom.current();
    }

    void sound(Sound s, float vol, float pitch) {
        w.playSound(pos, s, vol, pitch);
    }
}
