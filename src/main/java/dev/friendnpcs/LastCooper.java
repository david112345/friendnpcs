package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Cooper's done fighting. He'd just love a hand with the chores before it gets dark. There's a scarecrow (Gary) that only moves while
 * nobody is looking at it, and you can't look at it and at Cooper, or at it and the job, at once. He barely feels being hit until
 * you finish a chore; then he runs over to say thank you, wide open. Once the sun's down the lights keep cutting out, and in the dark
 * nobody's looking at anything. He never stops being nice about any of it.
 */
final class LastCooper extends LastPhase {

    private static final double SIGHT = Math.toRadians(57); // half of what fits on a screen, side to side
    private static final double DARK_SIGHT = 16;            // how far you see through the Darkness effect
    private static final double BLIND_SIGHT = 4.5;          // and with the lights out
    private static final int LAG = 5;                       // it waits this long after you look away: your screen is a little behind
    private static final double TALL = 1.2;
    private static final double GRAB = 16;
    private static final int OPEN = 95;
    private static final double BARELY = 0.12, WIDE_OPEN = 0.75;
    private static final int PATIENCE = 320;

    private enum Kind { LANTERN, PUMPKIN, BALE }

    private final List<Stalk> corn = new ArrayList<>();
    private final List<Scarecrow> crows = new ArrayList<>();
    private final List<Chore> chores = new ArrayList<>();
    private final List<BlockDisplay> lit = new ArrayList<>(); // lanterns you got going. They don't last
    private final Map<UUID, Scare> scares = new HashMap<>();
    private final Map<UUID, Integer> inCorn = new HashMap<>();
    private final Map<UUID, Integer> warned = new HashMap<>();
    private final Set<UUID> dusk = new HashSet<>();

    private int now;
    private double night;   // 0 to 1 as his health goes
    private int hour;       // night in thirds
    private double edge, drawnEdge;
    private int light = 12;
    private int lights = 90, off; // until they go, and until they're back
    private int open;       // he's here to say thank you
    private UUID proudOf;
    private int wait = 12;  // before he asks for something else
    private int deck;
    private int shift;      // who each scarecrow is after: they swap when a chore gets done
    private int quietUntil, tellUntil, comfort;
    private String hint = "";

    LastCooper(BossFight f) {
        super(f);
    }

    @Override
    String title() {
        return "JUST THE CHORES";
    }

    @Override
    String subtitle() {
        return "it moves when nobody's looking";
    }

    @Override
    String hint() {
        return hint;
    }

    // ================================================================ on and off

    @Override
    void start() {
        f.contactDamage = 0;
        f.faceTravel = false;
        f.pos = f.floorAt(f.pos);
        f.body.setGlowing(false); // he's not enraged. He's having a nice time
        if (f.body.getEquipment() != null) f.body.getEquipment().setItemInMainHand(new ItemStack(Material.WOODEN_HOE));
        edge = drawnEdge = f.radius - 1.2;
        plant();
        int n = targets().size() < 2 ? 1 : targets().size() < 4 ? 2 : 3;
        for (int i = 0; i < n; i++) crows.add(new Scarecrow(i));
        f.say("okay I don't wanna fight anymore. wanna help with chores?");
    }

    @Override
    void release(Player p) {
        UUID id = p.getUniqueId();
        Scare s = scares.remove(id);
        if (s != null) s.face.remove();
        chores.removeIf(c -> {
            if (c.who.equals(id)) c.remove();
            return c.who.equals(id);
        });
        inCorn.remove(id);
        if (dusk.remove(id)) {
            p.resetPlayerTime();
            p.removePotionEffect(PotionEffectType.DARKNESS);
            p.removePotionEffect(PotionEffectType.BLINDNESS);
        }
    }

    @Override
    void stop() {
        for (Stalk s : corn) s.e.remove();
        corn.clear();
        for (Scarecrow s : crows) s.remove();
        crows.clear();
        for (Chore c : chores) c.remove();
        chores.clear();
        for (BlockDisplay d : lit) d.remove();
        lit.clear();
        for (Scare s : scares.values()) s.face.remove();
        scares.clear();
    }

    // ================================================================ every tick

    @Override
    void tick(int at) {
        now = at;
        night = Math.max(night, Math.min(1, 1 - f.hp / (f.maxHp / 3)));
        field();
        cooper();
        for (Chore c : new ArrayList<>(chores)) {
            if (c.tick()) chores.remove(c);
        }
        if (chores.isEmpty() && open <= 0 && --wait <= 0) ask();
        for (Scarecrow s : new ArrayList<>(crows)) {
            s.tick();
            if (f.ended) return; // that was the last of them
        }
        scares.entrySet().removeIf(e -> !e.getValue().tick(Bukkit.getPlayer(e.getKey())));
        if (comfort > 0 && --comfort == 0) {
            f.say(BossFight.pick("that's just Gary. he's shy", "aw. he likes you!", "Gary's a hugger", "Gary! gentle!", "he does that to dad too"));
        }
    }

    /** The day going, and the corn coming in. */
    private void field() {
        int h = night < 0.34 ? 0 : night < 0.67 ? 1 : 2;
        if (h != hour) {
            hour = h;
            for (Player p : players()) p.playSound(p, Sound.AMBIENT_CAVE, 1.6f, h == 1 ? 0.8f : 0.6f);
            for (BlockDisplay d : lit) {
                d.setBrightness(new Display.Brightness(1, 1));
                f.w.spawnParticle(Particle.SMOKE, d.getLocation().add(0, 1.7, 0), 6, 0.1, 0.1, 0.1, 0.01);
                f.w.playSound(d.getLocation(), Sound.BLOCK_CANDLE_EXTINGUISH, 1.6f, 0.7f);
            }
            for (Scarecrow s : crows) s.dress();
            quietUntil = 0;
            chat(h == 1 ? "sun's going down. so pretty" : "almost done! stay for dinner");
        }
        double small = Math.max(7, f.radius * 0.62), big = f.radius - 1.2;
        double want = big + (Math.min(big, small) - big) * night;
        edge = Math.max(want, edge - 0.03);
        if (drawnEdge - edge > 0.3) {
            drawnEdge = edge;
            for (Stalk s : corn) s.e.teleport(s.spot());
            for (Player p : players()) p.playSound(p, Sound.BLOCK_AZALEA_LEAVES_BREAK, 0.8f, 0.5f);
        }
        int l = 12 - (int) Math.round(night * 9);
        if (l != light) {
            light = l;
            for (Stalk s : corn) s.e.setBrightness(new Display.Brightness(l, l));
        }
        lights();
        for (Player p : players()) {
            UUID id = p.getUniqueId();
            if (now % 20 == 0) {
                dusk.add(id);
                p.setPlayerTime(12600 + (long) (night * 5400), false);
                if (dark()) p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 70, 0, false, false, false));
            }
            if (!hidden(p)) {
                inCorn.remove(id);
                continue;
            }
            int n = inCorn.merge(id, 1, Integer::sum);
            if (n % 6 == 1) p.playSound(p, Sound.BLOCK_AZALEA_LEAVES_STEP, 1.4f, 0.6f);
            if (n == 8) f.kit.note(p, Component.text("Get out of the corn.", NamedTextColor.RED));
            if (n == 26) for (Scarecrow s : crows) if (s.found(p)) break;
            if (n > 26 + 60) inCorn.put(id, 9);
        }
    }

    /** Standing there staring at Gary stops working after sundown. */
    private void lights() {
        if (off > 0) {
            if (--off == 0) for (Player p : players()) p.playSound(p, Sound.BLOCK_COPPER_BULB_TURN_ON, 1.6f, 0.8f);
            return;
        }
        if (hour == 0 || open > 0) return;
        lights--;
        if (lights == 16 || lights == 11 || lights == 0) for (Player p : players()) p.playSound(p, Sound.BLOCK_COPPER_BULB_TURN_OFF, 1.6f, lights == 0 ? 0.6f : 1.4f);
        if (lights > 0) return;
        off = 24;
        lights = 170 - (int) (60 * night);
        for (Player p : players()) {
            dusk.add(p.getUniqueId());
            p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, off + 18, 0, false, false, false)); // the last 18 are it lifting
        }
        chat("whoops. lights do that", "it's fine. it comes back", "dad keeps meaning to fix that");
    }

    private boolean dark() {
        return night > 0.6;
    }

    /** Off in the corn, where nobody sees anything. */
    private boolean hidden(LivingEntity e) {
        return out(e.getLocation()) > edge + 1.5 && e.getLocation().getY() < f.floorY + 3.5;
    }

    private double out(Location l) {
        return Math.hypot(l.getX() - f.center.getX(), l.getZ() - f.center.getZ());
    }

    /** Pulls a spot in to at most {@code r} from the middle. */
    private Location within(Location l, double r) {
        double d = out(l);
        if (d <= r) return l;
        Vector v = l.toVector().subtract(f.center.toVector()).setY(0).multiply(r / d);
        return new Location(f.w, f.center.getX() + v.getX(), l.getY(), f.center.getZ() + v.getZ());
    }

    private static double flat(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    // ================================================================ Cooper

    private void cooper() {
        LivingEntity tg = f.target();
        if (tg == null) return;
        Location here = f.floorAt(f.pos);
        if (open > 0) {
            open--;
            Player p = proudOf == null ? null : Bukkit.getPlayer(proudOf);
            Location friend = f.floorAt((p != null && f.isFighter(p) ? p : tg).getLocation());
            double d = flat(here, friend);
            if (d > 2.9) here = BossFight.toward(here, friend, Math.min(0.5, d - 2.6));
            f.pos = within(here, edge - 1);
            f.pos.setY(f.floorY + Math.abs(Math.sin(open * 0.42)) * 0.6); // jumping up and down about it
            if (open % 7 == 0) f.w.spawnParticle(Particle.HAPPY_VILLAGER, f.chest(), 8, 0.7, 1, 0.7, 0);
            if (open % 24 == 20) f.sound(Sound.ENTITY_VILLAGER_CELEBRATE, 1.2f, 1.4f);
            if (open == 0) f.sound(Sound.ENTITY_VILLAGER_YES, 1f, 1.2f);
            return;
        }
        // he's always got something to do on the far side of you from Gary
        Scarecrow s = crows.stream().filter(c -> tg.equals(c.prey())).findFirst().orElse(null);
        if (s != null && s.out <= 0) {
            Vector away = tg.getLocation().toVector().subtract(s.at.toVector()).setY(0);
            Location to = within(f.floorAt(tg.getLocation()).add(BossFight.unit(away).multiply(6)), edge - 2.5);
            if (flat(to, tg.getLocation()) > 2.5) here = BossFight.toward(here, to, 0.15);
        }
        f.pos = within(here, edge - 1.5);
        if (now % 18 == 0) {
            f.body.swingMainHand();
            f.w.playSound(f.pos, Sound.ITEM_HOE_TILL, 0.6f, 0.8f);
            f.w.spawnParticle(Particle.BLOCK, f.pos.clone().add(0, 0.1, 0), 8, 0.5, 0, 0.5, 0, Material.DIRT.createBlockData());
        }
    }

    /** Something nice, if he hasn't just said something. */
    private void chat(String... lines) {
        if (now < quietUntil) return;
        quietUntil = now + 70;
        f.say(BossFight.pick(lines));
    }

    @Override
    double dealt(Player by, Entity what) {
        for (Scarecrow s : crows) {
            if (s.body.equals(what)) {
                s.shove(by);
                hint = "It's just straw.";
                return 0;
            }
        }
        Location eye = by.getEyeLocation();
        if (eye.getDirection().dot(BossFight.unit(f.chest().toVector().subtract(eye.toVector()))) < 0.6) {
            hint = "Look at him when you hit him.";
            return 0;
        }
        if (open > 0) {
            chat("haha ow", "you're so good at this", "best day ever", "dad's gonna love you", "we make a good team");
            return WIDE_OPEN;
        }
        if (now > tellUntil) {
            tellUntil = now + 60;
            f.kit.note(by, Component.text("He barely noticed. Do the chore.", NamedTextColor.GRAY));
        }
        chat("ow! haha. careful", "that tickles", "it's okay. you're just tired", "is that for me?");
        return BARELY;
    }

    // ================================================================ chores

    private void ask() {
        List<Player> all = players();
        if (all.isEmpty()) return;
        Collections.shuffle(all);
        for (Player p : all.subList(0, Math.min(3, all.size()))) {
            Chore c = new Chore(p, Kind.values()[deck++ % 3]);
            chores.add(c);
            Friend.showFightLine(p, Component.text(f.friend.name(), f.color()), switch (c.kind) {
                case LANTERN -> BossFight.pick("can you light that lantern?", "it's dark. get the light?", "I can't reach that lantern");
                case PUMPKIN -> BossFight.pick("that pumpkin's stuck. help?", "can you pull that pumpkin?", "dad wants that pumpkin");
                case BALE -> BossFight.pick("grab that bale for me?", "can you bring in the hay?", "last bale. I think. maybe");
            });
            p.playSound(c.at, Sound.ENTITY_VILLAGER_TRADE, 1.6f, 1.3f);
        }
        quietUntil = now + 60;
        wait = 14;
    }

    /** Somewhere in the open that means walking off from Cooper and turning your back on Gary. */
    private Location jobSpot(Player p, Location from, double far) {
        Location best = f.center, gary = null;
        for (Scarecrow s : crows) if (p.equals(s.prey()) && s.out <= 0) gary = s.at;
        double top = -1e9;
        for (int i = 0; i < 30; i++) {
            double a = BossFight.rng().nextDouble(Math.PI * 2), r = Math.sqrt(BossFight.rng().nextDouble()) * (edge - 2.6);
            Location l = f.center.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r);
            double score = -Math.abs(flat(l, from) - far) + Math.min(6, flat(l, f.pos)) * 0.5;
            if (gary != null) {
                Vector to = BossFight.unit(l.toVector().subtract(from.toVector()).setY(0)), his = BossFight.unit(gary.toVector().subtract(from.toVector()).setY(0));
                score -= to.dot(his) * 5;
            }
            for (Chore c : chores) if (flat(c.goal(), l) < 5) score -= 8;
            if (score > top) {
                top = score;
                best = l;
            }
        }
        best = best.clone();
        best.setYaw(BossFight.rng().nextInt(4) * 90);
        best.setPitch(0);
        return best;
    }

    private final class Chore {
        final UUID who;
        final Kind kind;
        final double need = 32 + 14 * night;
        final List<Entity> things = new ArrayList<>();
        final BlockDisplay main;
        final TextDisplay label;
        Location at, cart;
        boolean carried;
        double work;
        int age;

        Chore(Player p, Kind kind) {
            this.who = p.getUniqueId();
            this.kind = kind;
            at = jobSpot(p, p.getLocation(), kind == Kind.BALE ? 7 : 10);
            switch (kind) {
                case LANTERN -> {
                    things.add(block(at, Material.OAK_FENCE.createBlockData(), box(1, 1.4, 1, 0, 0, 0), light));
                    main = block(at, Material.LANTERN.createBlockData(), box(1.4, 1.4, 1.4, 0, 1.4, 0), 1);
                }
                case PUMPKIN -> {
                    BlockData b = (hour == 2 ? Material.CARVED_PUMPKIN : Material.PUMPKIN).createBlockData();
                    at.setYaw(BossFight.yawTo(at, p.getLocation()) + 180); // the face, if it's got one, is looking at you
                    main = block(at, b, box(1, 1, 1, 0, -0.6, 0), Math.max(5, light));
                }
                default -> {
                    main = block(at, Material.HAY_BLOCK.createBlockData(), box(1, 1, 1, 0, 0, 0), Math.max(5, light));
                    cart = jobSpot(p, at, 14);
                    things.add(block(cart, Material.SPRUCE_PLANKS.createBlockData(), box(2.2, 0.25, 1.6, 0, 0.3, 0), Math.max(5, light)));
                    for (int side = -1; side <= 1; side += 2) {
                        things.add(block(cart, Material.STRIPPED_DARK_OAK_LOG.createBlockData(), box(0.2, 0.7, 0.7, side * 1.15, 0, 0), Math.max(5, light)));
                    }
                }
            }
            things.add(main);
            label = f.w.spawn(at.clone().add(0, 2.5, 0), TextDisplay.class, d -> {
                NpcBody.markOwned(d, "boss:" + f.friend.id);
                d.setBillboard(Display.Billboard.CENTER);
                d.setSeeThrough(true);
                d.setShadowed(true);
                d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                d.setBrightness(new Display.Brightness(15, 15));
                d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(1.8f, 1.8f, 1.8f), new AxisAngle4f()));
            });
            things.add(label);
            name(p);
        }

        private void name(Player p) {
            Component what = Component.text(switch (kind) {
                case LANTERN -> "LIGHT IT";
                case PUMPKIN -> "PULL IT UP";
                case BALE -> carried ? "PUT IT HERE" : "GRAB IT";
            }, NamedTextColor.GOLD).decorate(TextDecoration.BOLD);
            label.text(players().size() < 2 ? what : Component.text(p.getName() + "\n", NamedTextColor.WHITE).append(what));
        }

        Location goal() {
            return (carried ? cart : at).clone();
        }

        /** True when it's over, done or not. */
        boolean tick() {
            Player p = Bukkit.getPlayer(who);
            if (p == null || !f.isFighter(p)) {
                remove();
                return true;
            }
            age++;
            if (age % 6 == 0) p.spawnParticle(Particle.WAX_ON, goal().add(0, 1.4, 0), 5, 0.3, 1, 0.3, 0);
            boolean near = Math.abs(p.getLocation().getY() - f.floorY) < 2.5 && flat(p.getLocation(), goal()) < (kind == Kind.BALE ? 2 : 2.9);
            if (kind == Kind.BALE) {
                if (carried) {
                    Location head = p.getLocation().add(0, 2.05, 0);
                    head.setPitch(0);
                    main.teleport(head);
                }
                if (near && !carried) {
                    carried = true;
                    main.setTeleportDuration(1);
                    label.teleport(cart.clone().add(0, 2.5, 0));
                    name(p);
                    p.playSound(p, Sound.BLOCK_GRASS_BREAK, 1.2f, 0.7f);
                } else if (near) work = need;
            } else if (near && busyWith(p)) {
                if (work++ % 7 == 0) {
                    f.w.playSound(at, kind == Kind.LANTERN ? Sound.ITEM_FLINTANDSTEEL_USE : Sound.BLOCK_ROOTED_DIRT_BREAK, 1f, 0.8f);
                    if (kind == Kind.LANTERN) f.w.spawnParticle(Particle.SMALL_FLAME, at.clone().add(0, 1.8, 0), 3, 0.15, 0.1, 0.15, 0.01);
                    else {
                        f.w.spawnParticle(Particle.BLOCK, at.clone().add(0, 0.2, 0), 10, 0.4, 0, 0.4, 0, Material.DIRT.createBlockData());
                        main.setInterpolationDelay(0);
                        main.setInterpolationDuration(5);
                        main.setTransformation(box(1, 1, 1, 0, -0.6 + 0.6 * work / need, 0));
                    }
                }
                int bars = (int) (work * 10 / need);
                if ((int) work % 3 == 0) {
                    f.kit.note(p, Component.text(kind == Kind.LANTERN ? "lighting it  " : "pulling  ", NamedTextColor.WHITE)
                            .append(Component.text("|".repeat(bars), NamedTextColor.GOLD)).append(Component.text("|".repeat(Math.max(0, 10 - bars)), NamedTextColor.DARK_GRAY)));
                }
            }
            if (work >= need) {
                finish(p);
                return true;
            }
            if (age > PATIENCE * (carried ? 2 : 1) && work == 0) {
                remove();
                quietUntil = 0;
                chat("it's okay! I'll get that one later", "no rush. there's lots more", "we've got all night!");
                wait = 16;
                return true;
            }
            return false;
        }

        /** You have to watch what you're doing, which means not watching anything else. */
        private boolean busyWith(Player p) {
            Location eye = p.getEyeLocation();
            Vector to = at.toVector().add(new Vector(0, kind == Kind.LANTERN ? 1.8 : 0.3, 0)).subtract(eye.toVector());
            return eye.getDirection().dot(BossFight.unit(to)) > 0.86;
        }

        private void finish(Player p) {
            if (kind == Kind.LANTERN) {
                main.setBrightness(new Display.Brightness(15, 15));
                things.get(0).teleport(at); // stays, with the light in it
                things.removeIf(e -> {
                    if (e instanceof BlockDisplay d) lit.add(d);
                    return e instanceof BlockDisplay;
                });
                while (lit.size() > 10) lit.remove(0).remove();
                f.w.spawnParticle(Particle.FLAME, at.clone().add(0, 1.8, 0), 25, 0.2, 0.2, 0.2, 0.06);
                f.w.playSound(at, Sound.ITEM_FIRECHARGE_USE, 1f, 1.3f);
            } else {
                f.w.spawnParticle(Particle.BLOCK, goal().add(0, 0.6, 0), 40, 0.5, 0.4, 0.5, 0, main.getBlock());
                f.w.playSound(goal(), kind == Kind.BALE ? Sound.BLOCK_GRASS_PLACE : Sound.BLOCK_PUMPKIN_CARVE, 1.4f, 0.7f);
            }
            remove();
            thank(p);
        }

        /** Whatever you were holding, you aren't now. */
        void drop(Location where) {
            if (!carried) return;
            carried = false;
            at = within(f.floorAt(where), edge - 2);
            at.setPitch(0);
            main.teleport(at);
            label.teleport(at.clone().add(0, 2.5, 0));
            Player p = Bukkit.getPlayer(who);
            if (p != null) name(p);
        }

        void remove() {
            for (Entity e : things) e.remove();
            things.clear();
        }
    }

    /** The one time he's not looking after himself. It sends Gary back out, too. */
    private void thank(Player p) {
        open = open > 0 ? Math.min(150, open + 50) : OPEN;
        proudOf = p.getUniqueId();
        wait = 14;
        shift++;
        quietUntil = now + 45;
        for (Scarecrow s : crows) s.goAway(32 - (int) (14 * night));
        for (Player each : players()) {
            Screen.title(each, Title.title(Component.text(each.equals(p) ? "YOU DID IT!!" : "ONE DOWN!!", f.color()).decorate(TextDecoration.BOLD),
                    Component.text("he's so proud. hit him!", NamedTextColor.WHITE),
                    Title.Times.times(Duration.ofMillis(50), Duration.ofMillis(1300), Duration.ofMillis(300))));
            each.playSound(each, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.3f);
        }
    }

    // ================================================================ who can see what

    /** Could anyone fighting see something standing here? */
    private boolean watched(Location feet, boolean low) {
        for (Player p : players()) if (sees(p, feet, low)) return true;
        return false;
    }

    private boolean sees(Player p, Location feet, boolean low) {
        if (p.isDead() || hidden(p) || out(feet) > edge + 0.6 && feet.getY() < f.floorY + 2) return false;
        Location eye = p.getEyeLocation();
        Vector look = eye.getDirection();
        BoundingBox cooper = f.body.getBoundingBox().shift(f.pos.toVector().subtract(f.body.getLocation().toVector())); // where he'll be this tick
        double far = off > 0 ? BLIND_SIGHT : p.hasPotionEffect(PotionEffectType.DARKNESS) ? DARK_SIGHT : 64;
        for (double up : low ? new double[]{0.4} : new double[]{1.65 * TALL, 0.8 * TALL}) {
            Vector to = feet.toVector().add(new Vector(0, up, 0)).subtract(eye.toVector());
            double d = to.length();
            if (d < 0.5) return true;
            if (d > far) continue;
            to.multiply(1 / d);
            if (Math.acos(Math.max(-1, Math.min(1, look.dot(to)))) > SIGHT + Math.atan(0.4 / d)) continue;
            if (cooper.rayTrace(eye.toVector(), to, d) != null) continue; // Cooper's a big lad
            if (f.w.rayTraceBlocks(eye, to, d, FluidCollisionMode.NEVER, true) == null) return true;
        }
        return false;
    }

    // ================================================================ Gary

    private final class Scarecrow {
        final int n;
        final Mannequin body;
        final BlockDisplay stake, bar;
        Location at;       // his feet, wherever his stake holds them
        int out;           // ticks until he's back
        private boolean seen, crawl;
        private int unseen, wind, hop, lastShove = -99;
        private float tilt = 50;
        private double stakeFor = -1;

        Scarecrow(int n) {
            this.n = n;
            double a = BossFight.rng().nextDouble(Math.PI * 2);
            LivingEntity prey = prey();
            if (prey != null) a = Math.atan2(f.center.getZ() - prey.getLocation().getZ(), f.center.getX() - prey.getLocation().getX()) + n * 0.6;
            at = f.center.clone().add(Math.cos(a) * (edge - 1), 0, Math.sin(a) * (edge - 1));
            body = f.w.spawn(at, Mannequin.class, m -> {
                NpcBody.markOwned(m, "boss:" + f.friend.id);
                m.setDescription(null);
                m.setImmovable(true);
                m.setGravity(false);
                m.setSilent(true);
                m.setCollidable(false);
                m.setRemoveWhenFarAway(false);
                var profile = f.friend.look().profile();
                if (profile != null) m.setProfile(profile);
                AttributeInstance sc = m.getAttribute(Attribute.SCALE);
                if (sc != null) sc.setBaseValue(TALL);
            });
            f.extraBodies.add(body); // so that hitting him does something
            BlockData wood = Material.STRIPPED_OAK_LOG.createBlockData();
            stake = block(at, wood, box(0.16, 1, 0.16, 0, 0, 0), 6);
            bar = block(at, wood, box(2, 0.13, 0.13, 0, 0, 0), 6);
            dress();
            put(at, f.center, 50);
        }

        void dress() {
            if (body.getEquipment() == null) return;
            body.getEquipment().setHelmet(new ItemStack(hour == 2 ? Material.JACK_O_LANTERN : Material.CARVED_PUMPKIN));
            if (hour > 0) body.getEquipment().setItemInMainHand(new ItemStack(hour == 2 ? Material.IRON_HOE : Material.SHEARS));
        }

        void remove() {
            f.extraBodies.remove(body);
            body.remove();
            stake.remove();
            bar.remove();
        }

        /** Whoever he's after this time. */
        LivingEntity prey() {
            return f.pickTarget(n + shift);
        }

        /** Puts him somewhere, looking at something, with enough stake under him to explain it. */
        private void put(Location feet, Location lookAt, float pitch) {
            at = feet.clone();
            at.setYaw(BossFight.yawTo(at, lookAt));
            at.setPitch(pitch);
            Pose pose = crawl ? Pose.SWIMMING : unseen > 0 && flat(at, lookAt) < 4.5 ? Pose.SNEAKING : Pose.STANDING;
            if (body.getPose() != pose) body.setPose(pose);
            body.teleport(at);
            Location foot = at.clone();
            foot.setY(f.floorY);
            foot.setPitch(0);
            double h = crawl ? -2 : at.getY() - f.floorY;
            if (Math.abs(h - stakeFor) > 0.05) {
                stakeFor = h;
                stake.setTransformation(crawl ? box(0.01, 0.01, 0.01, 0, 0, 0) : box(0.16, h + 1.6 * TALL, 0.16, 0, 0, -0.32));
                bar.setTransformation(crawl ? box(0.01, 0.01, 0.01, 0, 0, 0) : box(2, 0.13, 0.13, 0, h + 1.3 * TALL, -0.24));
            }
            stake.teleport(foot);
            bar.teleport(foot);
        }

        void goAway(int ticks) {
            if (out <= 0) f.w.spawnParticle(Particle.BLOCK, at.clone().add(0, 1.2, 0), 30, 0.3, 0.7, 0.3, 0, Material.HAY_BLOCK.createBlockData());
            out = Math.max(out, ticks);
            wind = unseen = 0;
            seen = false;
            Location under = at.clone();
            under.setY(f.floorY - 12);
            body.teleport(under);
            stake.teleport(under);
            bar.teleport(under);
        }

        void tick() {
            LivingEntity prey = prey();
            if (prey == null) return;
            if (out > 0) {
                if (--out == 0 && !comeBack(prey)) out = 4;
                return;
            }
            boolean was = seen;
            seen = watched(at, crawl);
            if (seen) {
                if (!was && unseen > 15) caught();
                unseen = wind = 0;
                return;
            }
            if (++unseen < LAG) return;
            if (unseen == LAG) {
                tilt = BossFight.rng().nextInt(-25, 40);
                crawl = hour == 2 && at.getY() < f.floorY + 0.5 && BossFight.rng().nextInt(3) == 0;
                if (hour > 0 && BossFight.rng().nextInt(5) < 2 && somewhereElse(prey)) return;
            }
            double d = flat(at, prey.getLocation()), up = Math.abs(prey.getLocation().getY() - at.getY());
            if (wind > 0 || d < 2.1 && up < 2.3) {
                if (off <= 0) wind(prey, d, up); // never while they can't see a thing
            } else if (--hop <= 0) {
                hop = 6;
                step(prey, 1);
            }
        }

        /** Blocks a second. */
        private double speed() {
            return 5 + 3.2 * night;
        }

        private double height(LivingEntity prey) {
            double y = prey.getLocation().getY() - f.floorY;
            boolean standing = Math.abs(f.kit.motion(prey).getY()) < 0.05;
            return y > 0.9 && standing ? Math.min(14, y) : 0;
        }

        /** A little closer, to where their back is. */
        private void step(LivingEntity prey, double hurry) {
            Vector look = prey.getLocation().getDirection().setY(0);
            Location goal = prey.getLocation().subtract(BossFight.unit(look).multiply(1.5));
            goal.setY(at.getY());
            double d = flat(at, goal);
            Location to = BossFight.toward(at, goal, speed() * hurry * (d > 10 ? 1.4 : 1) * 6 / 20);
            to.setY(f.floorY + height(prey));
            if (watched(to, crawl)) return; // not where they'd see him arrive
            put(to, prey.getEyeLocation(), hour == 0 && d > 9 ? 50 : tilt);
            f.w.playSound(at, Sound.ENTITY_CREAKING_STEP, 1.4f, 0.7f + BossFight.rng().nextFloat() * 0.2f);
            if (BossFight.rng().nextInt(4) == 0) f.w.playSound(at, BossFight.rng().nextBoolean() ? Sound.ENTITY_CREAKING_SWAY : Sound.BLOCK_AZALEA_LEAVES_BREAK, 1.3f, 0.6f);
        }

        /** Right behind them. They can hear it, and there's still time to turn round. */
        private void wind(LivingEntity prey, double d, double up) {
            if (d > 4.5 || up > 2.6) {
                wind = 0;
                return;
            }
            int full = 18 - (int) (3 * night);
            if (wind == 0) {
                f.w.playSound(at, Sound.ENTITY_PLAYER_BREATH, 1.8f, 0.5f);
                f.w.playSound(at, Sound.ENTITY_CREAKING_TWITCH, 1.4f, 0.6f);
                if (prey instanceof Player p && warned.merge(p.getUniqueId(), 1, Integer::sum) <= 3) {
                    f.kit.note(p, Component.text("behind you", NamedTextColor.RED).decorate(TextDecoration.ITALIC));
                }
            }
            if (wind == 9) f.w.playSound(at, Sound.ENTITY_PLAYER_BREATH, 1.8f, 0.8f);
            if (wind % 5 == 4 && d > 1.7) step(prey, 1.2);
            if (++wind > full) grab(prey);
        }

        private void grab(LivingEntity prey) {
            wind = 0;
            for (Chore c : new ArrayList<>(chores)) if (c.who.equals(prey.getUniqueId())) c.drop(prey.getLocation());
            boolean got = f.hurt(prey, GRAB);
            if (f.ended) return;
            goAway(got ? 50 : 40);
            for (Scarecrow s : crows) s.wind = 0; // one at a time
            if (!got || !(prey instanceof Player p) || p.isDead() || !f.isFighter(p)) return;
            Scare old = scares.put(p.getUniqueId(), new Scare(p));
            if (old != null) old.face.remove();
            comfort = 26;
        }

        /** Someone turned round, and there he was. */
        private void caught() {
            for (Player p : players()) {
                double d = p.getLocation().distance(at);
                if (d > 7 || !sees(p, at, crawl)) continue;
                p.playSound(at, Sound.ENTITY_CREAKING_FREEZE, 1.6f, 0.7f);
                if (d < 4) p.playSound(at, Sound.ENTITY_ENDERMAN_STARE, 0.5f, 1.5f);
            }
        }

        /** Hitting him knocks him over, not out. */
        void shove(Player by) {
            if (now - lastShove < 10 || out > 0) return;
            lastShove = now;
            wind = unseen = 0;
            Location to = within(at.clone().add(BossFight.unit(by.getLocation().getDirection().setY(0)).multiply(4.5)), edge - 0.5);
            to.setY(f.floorY);
            tilt = BossFight.rng().nextInt(20, 60);
            put(to, by.getEyeLocation(), tilt);
            f.w.spawnParticle(Particle.BLOCK, to.clone().add(0, 1.2, 0), 25, 0.3, 0.6, 0.3, 0, Material.HAY_BLOCK.createBlockData());
            f.w.playSound(at, Sound.BLOCK_GRASS_BREAK, 1.3f, 0.6f);
            f.w.playSound(at, Sound.ENTITY_CREAKING_SWAY, 1.3f, 1.2f);
        }

        /** Someone's wandered into the corn, where he lives. False if he's busy. */
        boolean found(Player p) {
            if (out > 0 || wind > 0) return false;
            crawl = false;
            unseen = LAG + 1;
            Location l = p.getLocation().subtract(BossFight.unit(p.getLocation().getDirection().setY(0)).multiply(1.4));
            l.setY(f.floorY);
            put(l, p.getEyeLocation(), 0);
            wind(p, 1.4, 0);
            return true;
        }

        /** At the edge of the corn, behind them if that can be helped. False if there's nowhere nobody's looking. */
        private boolean comeBack(LivingEntity prey) {
            Location best = null;
            double top = -1e9;
            crawl = false;
            Vector look = BossFight.unit(prey.getLocation().getDirection().setY(0));
            for (int i = 0; i < 20; i++) {
                double a = Math.PI * 2 * (i + BossFight.rng().nextDouble()) / 20;
                Location l = f.center.clone().add(Math.cos(a) * (edge - 0.3), 0, Math.sin(a) * (edge - 0.3));
                double near = 99;
                for (LivingEntity e : targets()) near = Math.min(near, flat(l, e.getLocation()));
                if (near < 7 || watched(l, false)) continue;
                double score = Math.min(12, near) * 0.3 - look.dot(BossFight.unit(l.toVector().subtract(prey.getLocation().toVector()).setY(0))) * 4;
                if (score > top) {
                    top = score;
                    best = l;
                }
            }
            if (best == null) return false;
            put(best, prey.getEyeLocation(), hour == 0 ? 50 : 0);
            f.w.playSound(at, Sound.ENTITY_CREAKING_UNFREEZE, 1.6f, 0.6f);
            return true;
        }

        /** Up a pole, over Cooper's shoulder, helping with your chore. Never anywhere close to anyone. */
        private boolean somewhereElse(LivingEntity prey) {
            Location l;
            switch (BossFight.rng().nextInt(3)) {
                case 0 -> {
                    double a = BossFight.rng().nextDouble(Math.PI * 2);
                    l = f.center.clone().add(Math.cos(a) * edge * 0.6, 3 + BossFight.rng().nextDouble(3), Math.sin(a) * edge * 0.6);
                }
                case 1 -> {
                    Vector away = BossFight.unit(f.pos.toVector().subtract(prey.getLocation().toVector()).setY(0));
                    l = f.floorAt(f.pos).add(away.clone().multiply(0.9)).add(new Vector(-away.getZ(), 0, away.getX()).multiply(0.8)).add(0, 1.5, 0);
                }
                default -> {
                    if (chores.isEmpty()) return false;
                    l = within(chores.getFirst().goal().add(1.1, 0, 0.6), edge - 0.5);
                    l.setY(f.floorY);
                }
            }
            for (LivingEntity e : targets()) if (flat(l, e.getLocation()) < 6) return false;
            if (!f.w.getBlockAt(l).isPassable() || !f.w.getBlockAt(l.clone().add(0, 1.5, 0)).isPassable() || watched(l, false)) return false;
            crawl = false;
            put(l, prey.getEyeLocation(), l.getY() > f.floorY + 1 ? 25 : tilt);
            f.w.playSound(at, Sound.ENTITY_CREAKING_SWAY, 1.6f, 0.5f);
            hop = 14;
            return true;
        }
    }

    // ================================================================ boo

    /** His face, in theirs, wherever they're looking. Only they see it. */
    private final class Scare {
        final ItemDisplay face;
        int age;

        Scare(Player p) {
            face = f.w.spawn(inFront(p, 2.4), ItemDisplay.class, d -> {
                NpcBody.markOwned(d, "boss:" + f.friend.id);
                d.setVisibleByDefault(false);
                d.setItemStack(new ItemStack(hour == 2 ? Material.JACK_O_LANTERN : Material.CARVED_PUMPKIN));
                d.setBrightness(new Display.Brightness(15, 15));
                d.setTeleportDuration(1);
                d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(1.5f, 1.5f, 1.5f), new AxisAngle4f()));
            });
            p.showEntity(f.plugin, face);
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 45, 0, false, false, false));
            dusk.add(p.getUniqueId());
            Location eye = p.getEyeLocation();
            p.spawnParticle(Particle.FLASH, eye.add(eye.getDirection()), 1, Color.fromRGB(0xFFB040));
            p.playSound(p, Sound.ENTITY_GOAT_SCREAMING_DEATH, 1.6f, 0.55f);
            p.playSound(p, Sound.ENTITY_FOX_SCREECH, 1.6f, 0.5f);
            p.playSound(p, Sound.ENTITY_GHAST_SCREAM, 1.4f, 0.6f);
            p.playSound(p, Sound.BLOCK_PUMPKIN_CARVE, 1.6f, 0.5f);
        }

        private Location inFront(Player p, double far) {
            Location eye = p.getEyeLocation();
            Vector look = eye.getDirection();
            Location l = eye.add(look.clone().multiply(far)).add(f.kit.motion(p));
            l.setDirection(look.multiply(-1));
            return l;
        }

        boolean tick(Player p) {
            if (p == null || ++age > 18) {
                face.remove();
                return false;
            }
            var r = BossFight.rng();
            Location l = inFront(p, Math.max(1.6, 2.4 - age * 0.4));
            double shake = 0.09;
            l.add(r.nextDouble(-shake, shake), r.nextDouble(-shake, shake) - Math.max(0, age - 13) * 0.35, r.nextDouble(-shake, shake));
            l.setYaw(l.getYaw() + r.nextInt(-12, 13));
            l.setPitch(l.getPitch() + r.nextInt(-10, 11));
            face.teleport(l);
            return true;
        }
    }

    // ================================================================ scenery

    private BlockDisplay block(Location at, BlockData what, Transformation shape, int light) {
        return f.w.spawn(at, BlockDisplay.class, d -> {
            NpcBody.markOwned(d, "boss:" + f.friend.id);
            d.setBlock(what);
            d.setTransformation(shape);
            d.setBrightness(new Display.Brightness(light, light));
        });
    }

    /** A block this big, standing centred on its spot and moved over by x, y, z. */
    private static Transformation box(double wide, double tall, double deep, double x, double y, double z) {
        return new Transformation(new Vector3f((float) (x - wide / 2), (float) y, (float) (z - deep / 2)), new AxisAngle4f(),
                new Vector3f((float) wide, (float) tall, (float) deep), new AxisAngle4f());
    }

    private final class Stalk {
        final BlockDisplay e;
        final double turn, back;
        final Transformation grown;

        Stalk(BlockData what, double turn, double back, double wide, double tall, double deep) {
            this.turn = turn;
            this.back = back;
            grown = box(wide, tall, deep, 0, -0.05, 0);
            e = block(spot(), what, box(wide, 0.01, deep, 0, -0.05, 0), light);
            e.setTeleportDuration(20);
        }

        Location spot() {
            Location l = f.center.clone().add(Math.cos(turn) * (edge + back), 0, Math.sin(turn) * (edge + back));
            l.setYaw(BossFight.yawTo(l, f.center));
            l.setPitch(0);
            return l;
        }
    }

    /** Rows of it all the way round: stalks in front, and behind them just dark. */
    private void plant() {
        var r = BossFight.rng();
        Ageable ripe = (Ageable) Material.WHEAT.createBlockData();
        ripe.setAge(ripe.getMaximumAge());
        double round = Math.PI * 2 * edge;
        int front = (int) Math.max(26, Math.min(46, round / 2.4)), rear = front * 2 / 3;
        for (int i = 0; i < front; i++) {
            boolean cane = i % 5 == 2;
            double wide = cane ? 2 : round / front * 1.15;
            corn.add(new Stalk(cane ? Material.SUGAR_CANE.createBlockData() : ripe, Math.PI * 2 * (i + r.nextDouble(-0.2, 0.2)) / front,
                    0.3 + r.nextDouble(0.7), wide, (cane ? 4.2 : 3.3) + r.nextDouble(0.9), wide));
        }
        for (int i = 0; i < rear; i++) {
            corn.add(new Stalk((i % 3 == 0 ? Material.HAY_BLOCK : Material.DRIED_KELP_BLOCK).createBlockData(), Math.PI * 2 * i / rear,
                    2 + r.nextDouble(0.5), round / rear * 1.2, 3.2 + r.nextDouble(1.8), 0.7));
        }
        f.add(new BossFight.Hazard() { // comes up while he's asking
            int age;

            @Override
            public boolean tick() {
                if (++age < 3) return true;
                for (Stalk s : corn) {
                    s.e.setInterpolationDelay(0);
                    s.e.setInterpolationDuration(40);
                    s.e.setTransformation(s.grown);
                }
                return false;
            }
        });
        f.w.playSound(f.center, Sound.BLOCK_AZALEA_LEAVES_BREAK, 2f, 0.5f);
    }
}
