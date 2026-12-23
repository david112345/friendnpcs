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
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Who's this? The lights go out, dark figures stand round you holding phones, and yours starts buzzing. One text comes from someone who
 * can see you. The others come from his exes, who lie, and a liar always gets something about you wrong: your name, then what you're
 * holding, then where you're standing. Hit the figure the honest text points at and it's him. Everyone gets their own texts and their
 * own figures, which nobody else can see.
 *
 * Nearly beaten, he hides behind you, because the exes have his car. Stand in the headlights until he's tucked in, then get out.
 */
final class LastDerek extends LastPhase {

    /** A phone's colour: the thing the figure is holding and the words that point at it. */
    private enum Tint {
        PINK(BossBar.Color.PINK, NamedTextColor.LIGHT_PURPLE, Material.PINK_CONCRETE),
        BLUE(BossBar.Color.BLUE, NamedTextColor.AQUA, Material.LIGHT_BLUE_CONCRETE),
        YELLOW(BossBar.Color.YELLOW, NamedTextColor.YELLOW, Material.YELLOW_CONCRETE),
        GREEN(BossBar.Color.GREEN, NamedTextColor.GREEN, Material.LIME_CONCRETE);

        final BossBar.Color bar;
        final TextColor ink;
        final Material phone;

        Tint(BossBar.Color bar, TextColor ink, Material phone) {
            this.bar = bar;
            this.ink = ink;
            this.phone = phone;
        }
    }

    /** Something true about you, the same thing got wrong, and what to say about it once it's fooled you. */
    private record Fact(String kind, String yes, String no, String why) {
    }

    private static final int WIND = 18, LOCK = 11, RUN = 14, CAUGHT = 32, STUCK = 30, UP = 16;
    private static final double POOL = 2.7;

    private final Map<UUID, Inbox> boxes = new LinkedHashMap<>();
    private final List<String> girls;
    private boolean shown = true;   // he's standing there and you can hit him
    private int seen;               // ticks until he's gone again
    private boolean paying;

    LastDerek(BossFight f) {
        super(f);
        List<String> names = f.plugin.getConfig().getStringList("friends.derek.girlfriend-names");
        girls = names.isEmpty() ? List.of("Kayleigh", "Brianna", "Madison") : names;
    }

    @Override
    String title() {
        return "WHO'S THIS?";
    }

    @Override
    String subtitle() {
        return "find him in the dark. his exes lie.";
    }

    @Override
    void start() {
        f.contactDamage = 0;
        for (Entity e : f.adds) {
            f.w.spawnParticle(Particle.POOF, e.getLocation(), 10, 0.3, 0.3, 0.3, 0.02);
            e.remove();
        }
        f.adds.clear();
    }

    // ================================================================ how far along he is

    /** Below this the texts stop and the car comes. */
    private double endHp() {
        return f.maxHp / 12;
    }

    /** 0 sweet, 1 what you're doing, 2 where you're standing. */
    private int stage() {
        double left = (f.hp - endHp()) / (f.maxHp / 3 - endHp());
        return left > 0.62 ? 0 : left > 0.28 ? 1 : 2;
    }

    // ================================================================ the tick

    @Override
    void tick(int at) {
        List<LivingEntity> ts = owners();
        for (Inbox b : List.copyOf(boxes.values())) if (!ts.contains(b.who)) drop(b.who.getUniqueId());
        for (LivingEntity e : ts) boxes.computeIfAbsent(e.getUniqueId(), k -> new Inbox(e));
        for (Inbox b : boxes.values()) b.watch();
        if (fin >= 0) {
            finale();
            return;
        }
        if (at == 0) hide();
        if (seen > 0 && --seen == 0) hide();
        if (!shown) f.pos = f.center.clone().add(0, 13, 0); // out of the way, or a grapple would give him away
        if (f.hp <= endHp()) {
            if (seen <= 0) fin = 0;
            return;
        }
        for (Inbox b : boxes.values()) b.tick();
    }

    /** Who gets a phone and a lift home: the players, or the test dummy when it's on its own. */
    private List<LivingEntity> owners() {
        List<Player> ps = players();
        return ps.isEmpty() ? targets() : new ArrayList<>(ps);
    }

    private void hide() {
        if (shown) f.w.spawnParticle(Particle.LARGE_SMOKE, f.chest(), 20, 0.5, 0.9, 0.5, 0.02);
        show(false);
    }

    private void show(boolean on) {
        shown = on;
        f.dashing = false;
        f.overrideYaw = null;
        f.body.setInvisible(!on);
        f.body.setCustomNameVisible(on);
        f.body.setGlowing(on);
    }

    // ================================================================ getting hit

    /** Everything that lands on him or on one of the figures comes through here. */
    void struck(Player by, Entity what, double amount) {
        if (!what.equals(f.body)) {
            Inbox b = boxes.get(by.getUniqueId());
            if (b != null && fin < 0) b.struck(by, what, amount);
        } else if (!shown) {
            f.kit.note(by, Component.text("he's not there.", NamedTextColor.GRAY));
        } else if (fin < 0) {
            pay(by, amount * 0.35, what, endHp() * 0.97);
        } else if (!pay(by, amount * (dazed > 0 ? 0.6 : 0.3), what, endHp() * 0.12)) {
            f.kit.note(by, Component.text("no. let THEM hit him.", NamedTextColor.GRAY));
        }
    }

    /** Hurts him, but never past {@code floor}. False if nothing happened. */
    private boolean pay(Player by, double amount, Entity what, double floor) {
        double each = 0.85 * f.damageTaken * f.kit.power(by) * f.gear(by) * f.plugin.progress().dealing(by, f.friend.id);
        double most = floor <= 0 ? amount : Math.min(amount, (f.hp - floor) / each);
        if (most < 1) return false;
        double before = f.hp;
        paying = true;
        f.damage(by, most, what);
        paying = false;
        return f.hp < before;
    }

    @Override
    double dealt(Player by, Entity what) {
        return paying ? 1 : 0;
    }

    @Override
    String hint() {
        return "he's not there.";
    }

    @Override
    void release(Player p) {
        drop(p.getUniqueId());
        p.removePotionEffect(PotionEffectType.DARKNESS);
        p.resetPlayerTime();
    }

    private void drop(UUID id) {
        Inbox b = boxes.remove(id);
        if (b != null) b.close();
    }

    @Override
    void stop() {
        for (Inbox b : boxes.values()) b.close();
        boxes.clear();
        for (Entity e : car) e.remove();
        for (Entity e : light) e.remove();
        car.clear();
        light.clear();
    }

    // ================================================================ one person's phone

    /** One dark figure and the phone it's holding. */
    private final class Figure {
        final Mannequin e;
        final BlockDisplay phone;
        final Tint tint;
        final Player sees;
        Location at;
        String why; // how its text gave itself away, if it sent one

        Figure(Inbox b, Location at, Tint tint) {
            this.at = at;
            this.tint = tint;
            this.sees = b.p;
            this.e = f.w.spawn(at, Mannequin.class, m -> {
                NpcBody.markOwned(m, "boss:" + f.friend.id);
                m.setVisibleByDefault(sees == null);
                m.setInvisible(true);
                m.setDescription(null);
                m.setImmovable(true);
                m.setGravity(false);
                m.setCollidable(false);
                m.setSilent(true);
                m.setRemoveWhenFarAway(false);
                black(m.getEquipment());
                AttributeInstance sc = m.getAttribute(Attribute.SCALE);
                if (sc != null) sc.setBaseValue(f.scale);
            });
            this.phone = f.w.spawn(at, BlockDisplay.class, d -> {
                NpcBody.markOwned(d, "boss:" + f.friend.id);
                d.setVisibleByDefault(sees == null);
                d.setBlock(tint.phone.createBlockData());
                d.setBrightness(new Display.Brightness(15, 15));
                d.setGlowing(true);
                d.setGlowColorOverride(Color.fromRGB(tint.ink.value()));
                d.setTeleportDuration(1);
                d.setTransformation(new Transformation(new Vector3f(-0.18f, -0.3f, -0.03f), new AxisAngle4f(), new Vector3f(0.36f, 0.6f, 0.06f), new AxisAngle4f()));
            });
            f.extraBodies.add(e);
            if (sees != null) {
                sees.showEntity(f.plugin, e);
                sees.showEntity(f.plugin, phone);
            }
            face(b.who);
        }

        void face(LivingEntity who) {
            at.setYaw(BossFight.yawTo(at, who.getLocation()));
            at.setPitch(0);
            e.teleport(at);
            if (phone.isValid()) phone.teleport(at.clone().add(at.getDirection().multiply(0.95)).add(0, 1.3 * f.scale, 0));
        }

        /** Whoever it really was. */
        void unmask(Component name, NpcBody.Skin look, double size) {
            off();
            e.getEquipment().clear();
            e.setInvisible(false);
            e.customName(name);
            e.setCustomNameVisible(true);
            var profile = look.profile();
            if (profile != null) e.setProfile(profile);
            AttributeInstance sc = e.getAttribute(Attribute.SCALE);
            if (sc != null) sc.setBaseValue(size);
        }

        void off() {
            if (sees != null) sees.hideEntity(f.plugin, phone);
            phone.remove();
        }

        void gone(boolean puff) {
            if (puff && sees != null) sees.spawnParticle(Particle.LARGE_SMOKE, at.clone().add(0, f.scale, 0), 12, 0.3, 0.8, 0.3, 0.01);
            off();
            if (sees != null) sees.hideEntity(f.plugin, e);
            f.extraBodies.remove(e);
            e.remove();
        }
    }

    private static void black(EntityEquipment q) {
        q.setHelmet(new ItemStack(Material.BLACK_CONCRETE));
        q.setChestplate(dyed(Material.LEATHER_CHESTPLATE));
        q.setLeggings(dyed(Material.LEATHER_LEGGINGS));
        q.setBoots(dyed(Material.LEATHER_BOOTS));
    }

    private static ItemStack dyed(Material m) {
        ItemStack s = new ItemStack(m);
        LeatherArmorMeta meta = (LeatherArmorMeta) s.getItemMeta();
        meta.setColor(Color.BLACK);
        s.setItemMeta(meta);
        return s;
    }

    private enum State { READING, COMING, FOUND }

    private final class Inbox {
        final LivingEntity who;
        final Player p; // null for the test dummy: no phone
        final List<Figure> figures = new ArrayList<>();
        final List<Figure> senders = new ArrayList<>();
        final List<BossBar> bars = new ArrayList<>();
        final Set<String> used = new HashSet<>();
        final double[] moved = new double[40], turned = new double[40];
        Location was;
        int watched;
        Figure him;
        State state;
        int stage, clock, gap, deadline, since, round;
        Location from, to;
        boolean hit;

        Inbox(LivingEntity who) {
            this.who = who;
            this.p = who instanceof Player pl ? pl : null;
            Arrays.fill(moved, 0);
        }

        /** Remembers what they've been up to for the last two seconds. */
        void watch() {
            Location l = who.getLocation();
            if (was != null && was.getWorld() == l.getWorld()) {
                moved[watched % 40] = Math.hypot(l.getX() - was.getX(), l.getZ() - was.getZ());
                turned[watched % 40] = Math.abs(wrap(l.getYaw() - was.getYaw()));
            }
            was = l;
            watched++;
            if (p == null || state == State.FOUND || fin >= HEADLIGHTS) return;
            PotionEffect dark = p.getPotionEffect(PotionEffectType.DARKNESS);
            if (dark == null || dark.getDuration() < 45) p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 90, 0, false, false, false));
        }

        // ------------------------------------------------------------ a round

        private void open() {
            clear();
            stage = stage();
            clock = 0;
            gap = stage == 0 ? 24 : stage == 1 ? 19 : 16;
            state = State.READING;
            if (p != null && f.w.getEnvironment() == World.Environment.NORMAL) p.setPlayerTime(18000, false);
            List<Location> spots = spots(stage == 0 ? 3 : 4);
            List<Tint> tints = new ArrayList<>(List.of(Tint.values()));
            Collections.shuffle(tints);
            for (Location l : spots) figures.add(new Figure(this, l, tints.get(figures.size())));
            him = figures.getFirst();
            senders.addAll(figures.subList(0, Math.min(figures.size(), stage == 0 ? 2 : 3)));
            Collections.shuffle(senders);
            Collections.shuffle(figures);
            deadline = 12 + gap * (senders.size() - 1) + (stage == 0 ? 92 : stage == 1 ? 84 : 74);
            hear(who.getLocation(), Sound.BLOCK_COPPER_BULB_TURN_OFF, 1.4f, 0.6f);
        }

        void tick() {
            if (state == null) open();
            switch (state) {
                case READING -> reading();
                case COMING -> coming();
                case FOUND -> {
                    if (clock - since >= CAUGHT) open();
                }
            }
            clock++;
        }

        private void reading() {
            if (p != null && clock >= 12 && (clock - 12) % gap == 0 && (clock - 12) / gap < senders.size()) text(senders.get((clock - 12) / gap));
            if (p != null && round < 2 && clock % 20 == 0) {
                f.kit.note(p, Component.text(round == 0 ? "a liar always gets something about YOU wrong" : "the colour is the phone they mean", NamedTextColor.LIGHT_PURPLE));
            }
            if (clock % 4 == 0) for (BossBar b : bars) b.progress(Math.max(0, 1 - clock / (float) deadline));
            if (p != null && stage == 2 && clock % 24 == 0) p.playSound(p, Sound.ENTITY_WARDEN_HEARTBEAT, 1f, 0.8f);
            Vector look = who.getEyeLocation().getDirection().setY(0);
            if (look.lengthSquared() > 0.001) look.normalize();
            for (Figure g : figures) {
                Vector way = who.getLocation().toVector().subtract(g.at.toVector()).setY(0);
                double d = way.length();
                // they only come closer behind your back
                if (stage > 0 && d > 3 && look.dot(way) / d > -0.3) {
                    g.at.add(way.multiply((stage == 1 ? 0.035 : 0.055) / d));
                    if ((clock + figures.indexOf(g) * 5) % 14 == 0) hear(g.at, Sound.BLOCK_STONE_STEP, 0.9f, 0.6f);
                }
                g.face(who);
            }
            if (clock >= deadline) come(null, "left on read. he was " + place(him) + ".");
        }

        void struck(Player by, Entity what, double amount) {
            Figure g = null;
            for (Figure x : figures) if (x.e.equals(what)) g = x;
            if (g == null) return;
            if (state == State.COMING && g == him) {
                pay(by, amount * 0.4, what, endHp() * 0.97);
            } else if (state == State.READING) {
                if (g == him) found(by);
                else come(g, g.why == null ? "nobody even said that one." : g.why);
            }
        }

        // ------------------------------------------------------------ you got him

        private void found(Player by) {
            f.pos = him.at.clone();
            clear();
            show(true);
            f.overrideYaw = BossFight.yawTo(f.pos, by.getLocation());
            seen = CAUGHT - 3;
            state = State.FOUND;
            since = clock;
            round++;
            by.removePotionEffect(PotionEffectType.DARKNESS);
            f.w.spawnParticle(Particle.FLASH, f.chest(), 1, 0, 0, 0, 0, Color.WHITE);
            f.w.playSound(f.pos, Sound.BLOCK_COPPER_BULB_TURN_ON, 2f, 1.4f);
            f.w.playSound(f.pos, Sound.ENTITY_PLAYER_ATTACK_CRIT, 2f, 0.7f);
            pay(by, f.health() * 0.036 / 0.85, f.body, endHp() * 0.97);
            line(by, stage == 0 ? BossFight.pick("oh. hey.", "was it my MOM?", "...how'd you know") : stage == 1
                    ? BossFight.pick("who TOLD you", "it's not what it looks like", "okay she's a snitch") : BossFight.pick("stop reading those.", "that's not even my number", "who IS that??"));
        }

        // ------------------------------------------------------------ you didn't

        private void come(Figure wrong, String verdict) {
            state = State.COMING;
            since = clock;
            round++;
            hit = false;
            to = null;
            hideBars();
            for (Figure g : List.copyOf(figures)) {
                if (g == him) continue;
                if (g == wrong) {
                    g.unmask(Component.text(girl(), NamedTextColor.LIGHT_PURPLE), NpcBody.Skin.of(null), 1);
                    continue;
                }
                g.gone(true);
                figures.remove(g);
            }
            him.unmask(Component.text(f.friend.name(), f.color()).decorate(TextDecoration.BOLD), f.friend.look(), f.scale);
            if (p == null) return;
            bar(Component.text(verdict, NamedTextColor.RED), BossBar.Color.RED);
            if (wrong != null) p.playSound(p, Sound.ENTITY_VILLAGER_NO, 1f, 1.5f);
            line(p, stage == 2 ? BossFight.pick("don't turn around.", "you up?", "wrong one.") : BossFight.pick("new phone. who's this?", "you up?", "she's crazy btw", "wrong girl. it happens"));
        }

        /** Feet in the dark, faster and faster, then him. */
        private void coming() {
            int a = clock - since;
            if (a < WIND) {
                him.face(who);
                if (a % Math.max(2, 5 - a / 5) == 0) hear(him.at, Sound.ENTITY_RAVAGER_STEP, 1.6f, 1.1f + a * 0.04f);
                if (a == LOCK) {
                    from = him.at.clone();
                    Location aim = who.getLocation().add(f.kit.motion(who).setY(0).multiply(4));
                    aim.setY(Math.max(f.floorY, aim.getY() - 0.4));
                    to = aim.add(BossFight.unit(aim.toVector().subtract(from.toVector())).multiply(5));
                    f.inside(to);
                    hear(him.at, Sound.ENTITY_BREEZE_INHALE, 1.6f, 1.5f);
                }
                if (a >= LOCK) f.lineWarn(from.clone().add(0, 1.2, 0), to.clone().add(0, 1.2, 0), Color.fromRGB(0xFF3030));
            } else if (a < WIND + RUN) {
                him.at = BossFight.toward(him.at, to, 1.2);
                him.at.setYaw(BossFight.yawTo(from, to));
                him.e.teleport(him.at);
                BossFight.pose(him.e, true);
                Location l = who.getLocation();
                if (!hit && Math.hypot(l.getX() - him.at.getX(), l.getZ() - him.at.getZ()) < 1.3
                        && l.getY() + 1.8 > him.at.getY() && l.getY() < him.at.getY() + 1.8 * f.scale) {
                    hit = true;
                    if (f.hurt(who, 15)) {
                        who.setVelocity(BossFight.unit(to.toVector().subtract(from.toVector()).setY(0)).multiply(1.1).setY(0.4));
                        hear(l, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1.4f, 0.7f);
                    }
                }
            } else {
                BossFight.pose(him.e, false);
                if (a >= WIND + RUN + 14) open();
            }
        }

        // ------------------------------------------------------------ texts

        private void text(Figure g) {
            boolean lie = g != him;
            Fact fact = null;
            for (Fact x : facts(this, stage)) if (fact == null || used.contains(fact.kind)) fact = x;
            used.add(fact.kind);
            String her = girl();
            for (int i = 0; i < 9 && fact.no.contains(her); i++) her = girl(); // she knows her own name
            String sender = stage == 2 ? "Unknown" : stage == 1 ? her + BossFight.pick("", " 2", " (gym)", " new number", " DO NOT ANSWER") : lie ? her + " (ex)" : "Derek's mom";
            if (lie) g.why = fact.why;
            bar(Component.text(sender + "  ", NamedTextColor.GRAY)
                    .append(Component.text((lie ? fact.no : fact.yes) + " he's ", NamedTextColor.WHITE))
                    .append(Component.text(place(g), g.tint.ink, TextDecoration.BOLD)), g.tint.bar);
            buzz();
        }

        void buzz() {
            p.playSound(p, Sound.BLOCK_BEEHIVE_WORK, 1.6f, 1.7f);
            p.playSound(p, Sound.BLOCK_BEEHIVE_WORK, 1.6f, 1.9f);
            p.playSound(p, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 0.6f);
        }

        /** A notification at the top of the screen, out of the way of the fight. */
        void bar(Component text, BossBar.Color color) {
            BossBar b = BossBar.bossBar(text, 1f, color, BossBar.Overlay.PROGRESS);
            bars.add(b);
            p.showBossBar(b);
        }

        /** Where a figure is, going by the way they're facing right now. */
        private String place(Figure g) {
            double off = wrap(BossFight.yawTo(who.getLocation(), g.at) - who.getLocation().getYaw());
            return Math.abs(off) < 45 ? "in FRONT of you" : Math.abs(off) > 135 ? "BEHIND you" : off < 0 ? "on your LEFT" : "on your RIGHT";
        }

        /** Room for a few figures: in front, behind, left and right of them, as far as the arena lets us. */
        private List<Location> spots(int n) {
            List<Integer> turns = new ArrayList<>(List.of(0, 1, 2, 3));
            Collections.shuffle(turns);
            List<Location> out = new ArrayList<>();
            // measured from a step inside the wall: with your back to it there'd only be room for one, and nobody to lie
            Location mid = f.floorAt(who.getLocation());
            Vector off = mid.toVector().subtract(f.center.toVector()).setY(0);
            if (off.length() > f.radius - 4) mid = f.floorAt(f.center).add(off.normalize().multiply(f.radius - 4));
            for (int pass = 0; pass < 2 && out.size() < 2; pass++) {
                out.clear();
                for (int k : turns) {
                    if (out.size() >= n) break;
                    double a = Math.toRadians(who.getLocation().getYaw() + k * 90 + BossFight.rng().nextDouble(-14, 14));
                    Vector dir = new Vector(-Math.sin(a), 0, Math.cos(a));
                    for (double d = 7.5 - stage * 0.8; d >= 3; d -= 0.5) {
                        Location l = mid.clone().add(dir.clone().multiply(d));
                        if (Math.hypot(l.getX() - f.center.getX(), l.getZ() - f.center.getZ()) > f.radius - 1.2
                                || Math.hypot(l.getX() - who.getLocation().getX(), l.getZ() - who.getLocation().getZ()) < 3) continue;
                        if (pass == 0 && !l.clone().add(0, 0.6, 0).getBlock().isPassable()) continue;
                        out.add(l);
                        break;
                    }
                }
            }
            if (out.isEmpty()) out.add(f.floorAt(f.center));
            return out;
        }

        // ------------------------------------------------------------ tidying up

        void hear(Location at, Sound s, float vol, float pitch) {
            if (p != null) p.playSound(at, s, vol, pitch);
            else f.w.playSound(at, s, vol, pitch);
        }

        void hideBars() {
            if (p != null) for (BossBar b : bars) p.hideBossBar(b);
            bars.clear();
        }

        void clear() {
            hideBars();
            for (Figure g : figures) g.gone(true);
            figures.clear();
            senders.clear();
            used.clear();
            him = null;
        }

        void close() {
            clear();
            state = null;
        }
    }

    private static float wrap(float deg) {
        return Location.normalizeYaw(deg);
    }

    private void line(Player p, String s) {
        Friend.showFightLine(p, Component.text(f.friend.name(), f.color()), s);
    }

    // ================================================================ what they know about you

    private String girl() {
        return girls.get(BossFight.rng().nextInt(girls.size()));
    }

    /** Things that are true about someone this second, in a random order. */
    private List<Fact> facts(Inbox b, int stage) {
        List<Fact> l = new ArrayList<>();
        Player p = b.p;
        if (stage == 0) {
            String me = p.getName(), her = girl();
            while (her.equalsIgnoreCase(me)) her = girl() + "?";
            l.add(new Fact("name", BossFight.pick("hi " + me + " sweetie!", me + " hun, eat something.", "tell him to call me, " + me + "."),
                    BossFight.pick("hiii " + her + "!!", "omg " + her + " hey.", her + "?? miss u."), "she called you " + her + ". she lied."));
            return l;
        }
        double moved = Arrays.stream(b.moved).sum(), turned = Arrays.stream(b.turned).sum();
        String held = plain(p.getInventory().getItemInMainHand().getType()), other = held;
        while (other.equals(held)) other = BossFight.pick("fishing rod", "shovel", "bucket", "boat", "cake", "umbrella");
        String wrongHeld = "a " + other + "? you're not holding that. she lied.";
        if (stage == 1) {
            boolean empty = p.getInventory().getItemInMainHand().isEmpty();
            l.add(new Fact("held", empty ? "nothing in your hand? bold." : "cute " + held + " btw.", "cute " + other + " btw.", wrongHeld));
            ItemStack hat = p.getInventory().getHelmet();
            boolean bare = hat == null || hat.isEmpty();
            l.add(new Fact("hat", bare ? "no helmet? brave." : "love the helmet.", bare ? "love the helmet." : "no helmet? brave.", "she got your helmet wrong. she lied."));
            AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
            double hurt = p.getHealth() / (max == null ? 20 : max.getValue());
            if (hurt > 0.9) l.add(new Fact("hurt", "not a scratch on you.", "omg you're bleeding.", "you're not even hurt. she lied."));
            if (hurt < 0.6) l.add(new Fact("hurt", "omg you're bleeding.", "not a scratch on you.", "look at your hearts. she lied."));
            if (moved > 5) l.add(new Fact("move", "why are you running?", "why so still?", "you weren't standing still. she lied."));
            if (moved < 0.5) l.add(new Fact("move", "why so still?", "why are you running?", "you weren't running. she lied."));
        } else {
            int y = p.getLocation().getBlockY(), wrongY = y > 60 ? BossFight.rng().nextInt(-40, 12) : BossFight.rng().nextInt(180, 240);
            l.add(new Fact("y", (y > 90 ? "way up at y " : y < 40 ? "way down at y " : "you're at y ") + y + ".",
                    (wrongY < 40 ? "way down at y " : "way up at y ") + wrongY + ".", "y " + wrongY + "? you're at " + y + ". she lied."));
            int hearts = (int) Math.ceil(p.getHealth() / 2), wrongHearts = hearts > 5 ? hearts - 5 : hearts + 5;
            l.add(new Fact("hearts", hearts + (hearts == 1 ? " heart left." : " hearts left."), wrongHearts + (wrongHearts == 1 ? " heart left." : " hearts left."),
                    wrongHearts + " hearts? count them. she lied."));
            l.add(new Fact("held", held.equals("air") ? "nothing in your hand." : "put the " + held + " down.", "put the " + other + " down.", wrongHeld));
            Block under = p.getLocation().subtract(0, 0.3, 0).getBlock();
            if (under.getType().isSolid()) {
                String wrongFloor = BossFight.pick("a trampoline", "cake", "soul sand", "someone's bed");
                l.add(new Fact("floor", "standing on " + plain(under.getType()) + ".", "standing on " + wrongFloor + ".", wrongFloor + "? look down. she lied."));
            }
            Player near = null;
            for (Player o : players()) {
                if (!o.equals(p) && (near == null || o.getLocation().distanceSquared(p.getLocation()) < near.getLocation().distanceSquared(p.getLocation()))) near = o;
            }
            if (near == null) l.add(new Fact("alone", "you're all alone.", "aww you brought Cooper.", "Cooper isn't here. she lied."));
            else l.add(new Fact("alone", near.getName() + " can't see me.", "you're all alone.", near.getName() + " is right there. she lied."));
            if (turned > 200) l.add(new Fact("turn", "you keep looking around.", "you haven't turned around once.", "you did turn around. she lied."));
            if (turned < 15) l.add(new Fact("turn", "you haven't turned around once.", "you keep looking around.", "you hadn't even turned. she lied."));
            if (moved > 6) l.add(new Fact("move", "you keep moving.", "you're standing so still.", "you weren't still. she lied."));
            if (moved < 0.3) l.add(new Fact("move", "you're standing so still.", "you keep moving.", "you weren't moving. she lied."));
        }
        Collections.shuffle(l);
        return l;
    }

    /** "NETHERITE_SWORD" is a sword. Long block names lose their front. */
    private static String plain(Material m) {
        String s = m.getKey().getKey().replace('_', ' ');
        for (String tool : List.of("sword", "pickaxe", "axe", "shovel", "hoe", "spear")) if (s.endsWith(" " + tool)) return tool;
        String[] w = s.split(" ");
        return s.length() <= 18 || w.length < 3 ? s : w[w.length - 2] + " " + w[w.length - 1];
    }

    // ================================================================ look up

    private static final int HEADLIGHTS = 92, FIRST = 116;
    private static final double HIGH = 16, NOSE = 2.0;

    private final List<BlockDisplay> car = new ArrayList<>(), light = new ArrayList<>();
    private final Set<UUID> run = new HashSet<>();
    private int fin = -1, pass, k, dazed;
    private double carY;
    private float carYaw;
    private Location drop;
    private LivingEntity bait;
    private Player owed;
    private int owedFor;

    private void finale() {
        int a = fin++;
        if (a < FIRST) {
            phones(a);
            return;
        }
        if (owed != null) {
            // a car hits as hard whatever you're wearing. Their own swing may have just landed: keep trying
            double worn = 0.85 * f.gear(owed) * f.plugin.progress().dealing(owed, f.friend.id);
            if (pay(owed, endHp() * 0.56 / worn, f.body, 0) || --owedFor <= 0) owed = null;
        }
        if (f.ended) return;
        if (dazed > 0 && --dazed == 0) f.dashing = false;
        pass();
    }

    /** All the phones die but yours. It knows exactly where you are. Then the last text. */
    private void phones(int a) {
        if (a < HEADLIGHTS) f.pos = f.center.clone().add(0, 13, 0);
        for (Inbox b : boxes.values()) {
            if (a == 0) {
                b.clear();
                b.state = null;
                b.hear(b.who.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 1.4f, 0.6f);
            }
            if (b.p == null) continue;
            if (a == 14 || a == 30 || a == 46) {
                Fact fact = null;
                for (Fact x : facts(b, 2)) if (fact == null || b.used.contains(fact.kind)) fact = x;
                b.used.add(fact.kind);
                b.bar(Component.text("Unknown  ", NamedTextColor.GRAY).append(Component.text(fact.yes, NamedTextColor.WHITE)), BossBar.Color.WHITE);
                b.buzz();
            }
            if (a == 68) b.hideBars();
            if (a == 52 || a == 68 || a == 82) b.p.playSound(b.p, Sound.ENTITY_WARDEN_HEARTBEAT, 1.6f, 0.7f);
            if (a == HEADLIGHTS) {
                b.bar(Component.text("Derek's exes (" + girls.size() + ")  ", NamedTextColor.GRAY)
                        .append(Component.text("look up", NamedTextColor.WHITE, TextDecoration.BOLD)), BossBar.Color.WHITE);
                b.buzz();
                b.p.removePotionEffect(PotionEffectType.DARKNESS);
            }
        }
        if (a < HEADLIGHTS || owners().isEmpty()) return;
        LivingEntity tg = owners().getFirst();
        if (a == HEADLIGHTS) {
            drop = f.floorAt(tg.getLocation());
            carY = HIGH;
            carYaw = tg.getLocation().getYaw();
            build();
            f.pos = f.floorAt(behind(tg));
            f.inside(f.pos);
            show(true);
            f.w.playSound(drop, Sound.ENTITY_RAVAGER_ROAR, 2f, 0.5f);
        }
        follow(tg);
        if (a == HEADLIGHTS + 8) f.say("is that MY CAR??");
    }

    private void pass() {
        int wind = pass == 0 ? 60 : Math.max(34, 50 - pass * 5), fall = pass == 0 ? 22 : 19;
        if (k == 0 || k < wind && !owners().contains(bait)) {
            List<LivingEntity> ts = owners();
            if (ts.isEmpty()) return;
            bait = ts.get(pass % ts.size());
            k = 0;
            run.clear();
            if (pass == 0) for (Inbox b : boxes.values()) b.hideBars();
        }
        if (k < wind) {
            if (carY < HIGH) carY = Math.min(HIGH, carY + (HIGH - NOSE) / UP);
            follow(bait);
            if (bait instanceof Player p && k % 20 == 0 && k < 41) f.kit.note(p, Component.text("he's hiding behind you. let it hit HIM", NamedTextColor.YELLOW));
            if (k % 12 == 0) f.w.playSound(drop, Sound.ENTITY_RAVAGER_STEP, 2f, 0.5f + k * 0.012f);
        } else if (k == wind) {
            // the horn: from here on the light stays where it is, and so does he
            for (int i = 0; i < 2; i++) f.w.playSound(drop, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 3f, i == 0 ? 1.4f : 1.75f);
            f.w.playSound(drop, Sound.ENTITY_RAVAGER_ROAR, 2f, 0.9f);
            for (int i = 0; i < 2; i++) light.get(i).setBlock(Material.RED_STAINED_GLASS.createBlockData());
            move();
        } else if (k <= wind + fall) {
            double x = (k - wind) / (double) fall;
            carY = HIGH + (NOSE - HIGH) * x * x;
            move();
            runOver(carY - 1.5, carY + 3);
            if (k == wind + fall) land();
        } else {
            if (k % 3 == 0) f.w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, drop.clone().add(0, 3.6, 0), 1, 0.3, 0.2, 0.3, 0.02);
            if (k >= wind + fall + STUCK) {
                k = 0;
                pass++;
                for (int i = 0; i < 2; i++) light.get(i).setBlock(Material.YELLOW_STAINED_GLASS.createBlockData());
                return;
            }
        }
        if (k % 3 == 0 && k < wind + fall) f.ringParticles(drop, POOL, k < wind ? Color.fromRGB(0xFFF2A0) : Color.RED, 1.5f);
        k++;
    }

    private static Location behind(LivingEntity tg) {
        double yaw = Math.toRadians(tg.getLocation().getYaw());
        return tg.getLocation().add(Math.sin(yaw) * 1.5, 0, -Math.cos(yaw) * 1.5);
    }

    /** The light sits on you. He sits behind you, if you stay put long enough for him to catch up. */
    private void follow(LivingEntity tg) {
        drop = f.floorAt(tg.getLocation());
        f.inside(drop);
        if (dazed <= 0) {
            Location to = f.floorAt(behind(tg));
            f.glide(to, f.pos.distanceSquared(to) > 36 ? 0.7 : 0.3);
        }
        move();
    }

    private void runOver(double low, double high) {
        for (LivingEntity e : targets()) {
            Location l = e.getLocation();
            if (Math.hypot(l.getX() - drop.getX(), l.getZ() - drop.getZ()) > POOL || l.getY() > f.floorY + high || l.getY() + 1.8 < f.floorY + low) continue;
            if (!run.add(e.getUniqueId())) continue;
            if (f.hurt(e, 18)) e.setVelocity(BossFight.unit(l.toVector().subtract(drop.toVector()).setY(0)).multiply(0.7).setY(0.5));
        }
    }

    private void land() {
        f.w.spawnParticle(Particle.EXPLOSION_EMITTER, drop, 1);
        f.w.spawnParticle(Particle.LARGE_SMOKE, drop.clone().add(0, 1, 0), 30, 1.2, 0.6, 1.2, 0.05);
        f.w.playSound(drop, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.8f);
        f.w.playSound(drop, Sound.BLOCK_ANVIL_LAND, 2f, 0.5f);
        f.w.playSound(drop, Sound.BLOCK_GLASS_BREAK, 2f, 0.7f);
        if (Math.hypot(f.pos.getX() - drop.getX(), f.pos.getZ() - drop.getZ()) > POOL) {
            f.say(BossFight.pick("HA. she can't drive either", "you had ONE job", "not the BUMPER"));
            return;
        }
        dazed = STUCK;
        f.dashing = true; // flat on his face
        Vector out = BossFight.unit(f.pos.toVector().subtract(drop.toVector()).setY(0));
        f.pos = f.floorAt(drop.clone().add(out.multiply(2.4)));
        f.inside(f.pos);
        f.say(BossFight.pick("OW. okay. I deserved that", "NOT with my own CAR"));
        owed = bait instanceof Player p ? p : players().isEmpty() ? null : players().getFirst();
        owedFor = 12;
    }

    // ---------------------------------------------------------------- the car

    private void build() {
        for (CarModels.Box b : CarModels.mustang(Material.YELLOW_CONCRETE)) {
            car.add(block(b.m(), b.glow(), new Transformation(new Vector3f(b.x0(), b.y0(), b.z0()), new Quaternionf().rotateX((float) Math.toRadians(b.tiltDeg())),
                    new Vector3f(b.x1() - b.x0(), b.y1() - b.y0(), b.z1() - b.z0()), new Quaternionf())));
        }
        float side = (float) (POOL * 1.7); // two squares, one turned: near enough a circle
        for (int i = 0; i < 2; i++) {
            Quaternionf turn = new Quaternionf().rotateY((float) (i * Math.PI / 4));
            Vector3f corner = turn.transform(new Vector3f(-side / 2, 0.03f + i * 0.02f, -side / 2));
            light.add(block(Material.YELLOW_STAINED_GLASS, true, new Transformation(corner, turn, new Vector3f(side, 0.02f, side), new Quaternionf())));
        }
        for (int i = 0; i < 2; i++) light.add(block(Material.WHITE_STAINED_GLASS, true, beam(i)));
        move();
    }

    private BlockDisplay block(Material m, boolean bright, Transformation t) {
        return f.w.spawn(drop, BlockDisplay.class, d -> {
            NpcBody.markOwned(d, "boss:" + f.friend.id);
            d.setBlock(m.createBlockData());
            if (bright) d.setBrightness(new Display.Brightness(15, 15));
            d.setTeleportDuration(1);
            d.setTransformation(t);
        });
    }

    /** One headlight's beam, from the nose down to the floor. */
    private Transformation beam(int i) {
        float w = 0.4f, h = (float) Math.max(0.05, carY - NOSE);
        return new Transformation(new Vector3f((i == 0 ? -0.67f : 0.67f) - w / 2, 0.05f, 0.3f), new Quaternionf(), new Vector3f(w, h, w), new Quaternionf());
    }

    private void move() {
        Location at = drop.clone().add(0, carY, 0);
        at.setYaw(carYaw);
        at.setPitch(90);
        for (BlockDisplay d : car) d.teleport(at);
        Location floor = drop.clone();
        floor.setYaw(carYaw);
        floor.setPitch(0);
        for (int i = 0; i < light.size(); i++) {
            light.get(i).teleport(floor);
            if (i >= 2) light.get(i).setTransformation(beam(i - 2));
        }
    }
}
