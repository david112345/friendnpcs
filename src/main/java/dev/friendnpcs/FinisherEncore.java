package dev.friendnpcs;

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
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * What happens between a finisher's last escalation and the kill. Usually the friend's own bit, where you get to
 * play along (and usually lose); sometimes nothing, straight to the kill. The {@link FinisherFever} rank screen is
 * shelved: nothing rolls it, it's only there for /friends finisher ... rank.
 */
final class FinisherEncore {

    enum Kind {
        NONE(0), OWN(192), RANK(FinisherFever.TICKS);

        final int ticks;

        Kind(int ticks) {
            this.ticks = ticks;
        }
    }

    private static final int LEN = Kind.OWN.ticks;

    private FinisherEncore() {
    }

    /** Never the rank screen: that's shelved, and only plays when it's asked for by name. Luke's is always the duel: you can win it. */
    static Kind pick(String friend, Kind last, Kind forced) {
        if (forced != null) return forced;
        if (friend.equals("luke")) return Kind.OWN;
        if (last == Kind.NONE) return Kind.OWN;
        return ThreadLocalRandom.current().nextInt(100) < 35 ? Kind.NONE : Kind.OWN;
    }

    static void play(Finishers.Scene s) {
        if (s.encore == Kind.RANK) {
            FinisherFever.play(s);
            return;
        }
        Bit b = new Bit(s);
        switch (s.f.id) {
            case "luke" -> b.quickDraw();
            case "alex" -> b.slots();
            case "derek" -> b.unread();
            case "cooper" -> b.tugOfWar();
            case HoneyKeeper.ID -> b.jar();
            case JackedPig.ID -> b.bench();
            default -> b.poll();
        }
    }

    /** One friend's bit, with the stage it's played on. */
    static final class Bit {
        final Finishers.Scene s;
        final Location home;
        final Vector front, right;
        final double lift;
        final List<Entity> props = new ArrayList<>();
        boolean jumping;

        Bit(Finishers.Scene s) {
            this(s, s.victim.getLocation());
            s.swings = 0;
            makeRoom();
        }

        /** Just the directions and the prop shop, for a scene that runs itself. */
        Bit(Finishers.Scene s, Location home) {
            this.s = s;
            this.home = home;
            double yaw = Math.toRadians(home.getYaw());
            front = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
            right = new Vector(-Math.cos(yaw), 0, -Math.sin(yaw));
            lift = s.clearHeadroom(home, 3) >= 3 ? 0.6 : 0;
        }

        /** The act before may have left someone standing on their head. They watch from the side instead. */
        private void makeRoom() {
            int n = 0;
            for (Entity e : s.owned) {
                if (!(e instanceof org.bukkit.entity.Mannequin) || !e.isValid() || e.getWorld() != home.getWorld()) continue;
                Location l = e.getLocation();
                double apart = Math.hypot(l.getX() - home.getX(), l.getZ() - home.getZ()) - e.getWidth() / 2;
                if (apart > 1.5 || l.getY() > home.getY() + 5 || l.getY() + e.getHeight() < home.getY() - 1) continue;
                double wide = 3.2 + e.getWidth() / 2 + n / 2 * 1.5;
                e.teleport(s.facing(at(4.5, n++ % 2 == 0 ? wide : -wide, 0)));
            }
        }

        ThreadLocalRandom rng() {
            return ThreadLocalRandom.current();
        }

        /** Clicks and jumps since last asked: how hard you're trying. */
        int effort() {
            int n = s.swings;
            s.swings = 0;
            boolean j = s.player != null && s.player.getCurrentInput().isJump();
            if (j && !jumping) n++;
            jumping = j;
            return n;
        }

        Location at(double fwd, double side, double up) {
            return home.clone().add(front.clone().multiply(fwd)).add(right.clone().multiply(side)).add(0, up, 0);
        }

        TextDisplay text(Location l, String t, TextColor c, float size) {
            TextDisplay d = l.getWorld().spawn(l, TextDisplay.class, e -> {
                e.setBillboard(Display.Billboard.CENTER);
                e.setBackgroundColor(Color.fromARGB(110, 0, 0, 0));
                e.setShadowed(true);
                e.setBrightness(new Display.Brightness(15, 15));
                e.setTeleportDuration(2);
                e.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(size), new AxisAngle4f()));
                e.text(Component.text(t, c, TextDecoration.BOLD));
            });
            s.own(d);
            props.add(d);
            return d;
        }

        BlockDisplay block(Location l, Material m, Vector3f from, Vector3f size) {
            Location flat = l.clone();
            flat.setYaw(home.getYaw());
            flat.setPitch(0);
            BlockDisplay d = l.getWorld().spawn(flat, BlockDisplay.class, e -> {
                e.setBlock(m.createBlockData());
                e.setTeleportDuration(2);
                e.setBrightness(new Display.Brightness(15, 15));
                e.setTransformation(new Transformation(from, new AxisAngle4f(), size, new AxisAngle4f()));
            });
            s.own(d);
            props.add(d);
            return d;
        }

        void bar(String name, BossBar.Color c, float at) {
            if (s.player == null) return;
            if (s.hype == null) {
                s.hype = BossBar.bossBar(Component.text(name), 0f, c, BossBar.Overlay.PROGRESS);
                s.player.showBossBar(s.hype);
            }
            s.hype.name(Component.text(name, NamedTextColor.WHITE, TextDecoration.BOLD));
            s.hype.progress(Math.max(0, Math.min(1, at)));
        }

        void clear() {
            for (Entity e : props) e.remove();
            s.owned.removeAll(props);
            props.clear();
            s.settle(home); // wherever they pushed themselves to, the last act expects them here
            s.hideHype();
            if (s.music != null) s.music.feverOver();
        }

        void run(boolean chorus, java.util.function.IntConsumer step) {
            if (chorus && s.music != null) s.music.fever();
            s.every(0, 1, LEN, i -> {
                if (i == LEN - 1) {
                    clear();
                    return;
                }
                step.accept(i);
            });
        }

        void hang() {
            s.suspendAt(home.clone().add(0, lift, 0));
        }

        // ================================================================ Luke: best of three, and he's beatable

        /** Three draws, two points to win. At 0-2 the last one's worth two, so it's never over early. */
        void quickDraw() {
            int round = 56, window = 18;
            int limit = Math.max(100, s.pluginRef.getConfig().getInt("retaliation.second-life-ms", 350));
            int[] you = {0}, luke = {0}, draw = {0}, won = {-1};
            boolean[] done = {false};
            long[] drawn = {0};
            TextDisplay sign = text(at(4, 0, 3), "FASTEST WINS", Finishers.Scene.NEON_CYAN, 2.2f);
            TextDisplay score = text(at(4, 0, 2.2), "YOU 0 - 0 LUKE", NamedTextColor.WHITE, 1.3f);
            TextDisplay stakes = text(at(4, 0, 1.6), "beat " + limit + "ms twice = second life", Finishers.Scene.TOXIC_LIME, 1f);
            s.sayFriend("1v1. click on DRAW. win and you live.");
            s.look(sign::getLocation, 14);
            run(false, i -> {
                hang();
                if (won[0] >= 0) {
                    if (i == won[0] + 24) s.secondLife(pickLine("my game froze. that doesn't count.", "ok so you're cheating. fine.", "that was my little brother playing."));
                    return;
                }
                if (i >= round * 3) {
                    if (i == round * 3) s.sayFriend(you[0] > 0 ? "2-1. ok that was close." : "gg. not even close.");
                    return;
                }
                int a = i % round;
                if (a == 0) {
                    draw[0] = 20 + rng().nextInt(17);
                    done[0] = false;
                    s.swings = 0;
                    sign.text(Component.text("wait for it...", NamedTextColor.GRAY));
                    if (i == round * 2) {
                        stakes.text(Component.text(luke[0] == 2 ? "LAST ONE. WORTH 2." : "LAST ONE", Finishers.Scene.ACID_YELLOW, TextDecoration.BOLD));
                        if (luke[0] == 2) s.sayFriend("fine. this one's worth two.");
                    }
                }
                if (done[0]) return;
                if (a < draw[0]) {
                    if (s.swings > 0) point(sign, score, you, luke, done, false, 1, "FALSE START", "too early. my point.");
                    else if (a % 6 == 0) s.sound(home, Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 0.7f);
                    return;
                }
                if (a == draw[0]) {
                    sign.text(Component.text("DRAW!!", Finishers.Scene.ACID_YELLOW, TextDecoration.BOLD));
                    s.impact("button");
                    s.swings = 0;
                    drawn[0] = System.nanoTime();
                    return;
                }
                if (s.swings > 0) {
                    // their screen heard about it late and we heard back late: neither is their fault
                    long lag = s.player == null ? 0 : Math.min(300, s.player.getPing());
                    long ms = Math.max(1, (s.swungAt - drawn[0]) / 1_000_000 - lag);
                    boolean fast = ms <= limit;
                    point(sign, score, you, luke, done, fast, fast && luke[0] == 2 ? 2 : 1, ms + "ms",
                            fast ? pickLine("what. no. lag.", "you're scripting.", "ok lucky.") : pickLine("I shot first on my screen", "too slow. my point", "are you on a laptop"));
                    if (you[0] >= 2) {
                        won[0] = i;
                        sign.text(Component.text(ms + "ms  YOU WIN", Finishers.Scene.TOXIC_LIME, TextDecoration.BOLD));
                        s.impact("cheer");
                        s.neonBurst(s.chest(), 3);
                    }
                } else if (a > draw[0] + window) point(sign, score, you, luke, done, false, 1, "AFK?", "hello? are you there");
            });
        }

        private String pickLine(String... l) {
            return l[rng().nextInt(l.length)];
        }

        private void point(TextDisplay sign, TextDisplay score, int[] you, int[] luke, boolean[] done, boolean yours, int worth, String big, String line) {
            done[0] = true;
            (yours ? you : luke)[0] += worth;
            sign.text(Component.text(big, yours ? Finishers.Scene.TOXIC_LIME : Finishers.Scene.HOT_PINK, TextDecoration.BOLD));
            score.text(Component.text("YOU " + you[0] + " - " + luke[0] + " LUKE", NamedTextColor.WHITE, TextDecoration.BOLD));
            if (yours) {
                s.beam(s.chest(), at(5, 1, 1.5), Particle.HAPPY_VILLAGER);
                s.impact("rankup");
            } else {
                s.beam(at(5, 1, 1.5), s.chest(), Particle.ELECTRIC_SPARK);
                s.glitchWhip(0, 0);
                s.impact("air_hit");
            }
            s.sayFriend(line);
        }

        // ================================================================ Alex: one pull

        void slots() {
            String[] sym = {"7", "\u2666", "\u2663", "BAR", "\u2660"};
            TextDisplay[] reel = new TextDisplay[3];
            for (int k = 0; k < 3; k++) reel[k] = text(at(3.6, (k - 1) * 1.5, 1.6), "7", Finishers.Scene.ACID_YELLOW, 4f);
            text(at(3.6, 0, 3.1), "HIT 7 7 7 AND YOU WALK", Finishers.Scene.TOXIC_LIME, 1.3f);
            TextDisplay hint = text(at(3.6, 0, 1), "click to stop a reel", NamedTextColor.GRAY, 1f);
            int[] stopped = {0};
            int[] since = {0};
            s.sayFriend("one spin. on the house. hit sevens and I let you go.");
            run(true, i -> {
                hang();
                for (int k = stopped[0]; k < 3; k++) {
                    if (i % 2 == 0) reel[k].text(Component.text(sym[(i / 2 + k * 2) % sym.length], NamedTextColor.WHITE, TextDecoration.BOLD));
                }
                if (stopped[0] < 3) {
                    since[0]++;
                    if (i % 3 == 0) s.sound(home, Sound.BLOCK_NOTE_BLOCK_HAT, 0.6f, 1.6f);
                    boolean clicked = effort() > 0;
                    if (i > 15 && since[0] > 10 && (clicked || since[0] > 45)) {
                        reel[stopped[0]++].text(Component.text("7", Finishers.Scene.ACID_YELLOW, TextDecoration.BOLD));
                        since[0] = 0;
                        s.impact("rankup");
                        s.neonBurst(at(3.6, (stopped[0] - 2) * 1.5, 2), 1.2);
                        if (stopped[0] == 2) s.sayFriend("oh? OH?");
                        if (stopped[0] == 3) {
                            hint.text(Component.text("JACKPOT", Finishers.Scene.TOXIC_LIME, TextDecoration.BOLD));
                            s.impact("cheer");
                            s.w.spawnParticle(Particle.ITEM, at(3, 0, 3), 60, 1, 0.3, 1, 0.2, new ItemStack(Material.EMERALD));
                        }
                    }
                    return;
                }
                since[0]++;
                if (since[0] == 26) { // ...and the last one slips a notch
                    s.silence(24);
                    s.sound(home, Sound.BLOCK_LEVER_CLICK, 1.5f, 0.5f);
                    reel[2].text(Component.text("\u2620", NamedTextColor.RED, TextDecoration.BOLD));
                    hint.text(Component.text("7  7  \u2620", NamedTextColor.RED, TextDecoration.BOLD));
                }
                if (since[0] == 40) {
                    s.impact("buzzer");
                    s.sayFriend(pickLine("ohhh. so close. that's how they get you.", "huh. must be a bad reel."));
                }
            });
        }

        // ================================================================ Derek: 99+ unread

        void unread() {
            String[] msgs = {"who is this", "Derek who??", "is she with you", "WHERE ARE YOU", "we need to talk", "k.", "seen 2:41am",
                    "tell her I said hi", "new phone who dis", "you up?", "I'm outside", "ANSWER ME"};
            List<TextDisplay> live = new ArrayList<>();
            int[] n = {0, 0};
            s.sayFriend("hold my phone for a sec. just block a few of them.");
            run(true, i -> {
                hang();
                int every = Math.max(3, 14 - i / 16);
                if (i % every == 0 && live.size() < 26) {
                    double a = rng().nextDouble(Math.PI * 2);
                    // mostly where they're already looking
                    if (s.player != null && rng().nextInt(3) > 0) a = Math.toRadians(s.player.getYaw() + 90) + rng().nextDouble(-0.7, 0.7);
                    double r = rng().nextDouble(2.6, 4);
                    live.add(text(home.clone().add(Math.cos(a) * r, rng().nextDouble(0.7, 3.2), Math.sin(a) * r),
                            msgs[rng().nextInt(msgs.length)], rng().nextBoolean() ? Finishers.Scene.HOT_PINK : Finishers.Scene.NEON_CYAN, 1.1f));
                    n[0] += 1 + i / 24;
                    s.sound(home, Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.6f + rng().nextFloat() * 0.3f);
                }
                if (effort() > 0 && s.player != null) {
                    TextDisplay hit = null;
                    double best = 0.9;
                    for (TextDisplay d : live) {
                        double dot = d.getLocation().toVector().subtract(s.player.getEyeLocation().toVector()).normalize().dot(s.player.getEyeLocation().getDirection());
                        if (dot > best) {
                            best = dot;
                            hit = d;
                        }
                    }
                    if (hit != null) {
                        s.w.spawnParticle(Particle.CRIT, hit.getLocation(), 14, 0.3, 0.2, 0.3, 0.2);
                        s.sound(hit.getLocation(), Sound.ENTITY_ITEM_BREAK, 1f, 1.3f);
                        live.remove(hit);
                        props.remove(hit);
                        s.owned.remove(hit);
                        hit.remove();
                        n[1]++;
                        n[0] += 2; // she got a new number
                    }
                }
                bar("UNREAD: " + n[0] + "   BLOCKED: " + n[1], BossBar.Color.PINK, i / (float) LEN);
                if (i == 150) s.sayFriend(n[1] > 5 ? "you blocked my MOM??" : "bro you're not even helping");
            });
        }

        // ================================================================ Cooper: you against a tractor

        void tugOfWar() {
            double[] rope = {0, 0};
            List<BlockDisplay> tractor = s.spawnCar(at(8, 0, 0), Material.GREEN_CONCRETE, Material.YELLOW_CONCRETE, home.getYaw());
            props.addAll(tractor);
            s.sayFriend("okay tug of war. you versus the tractor.");
            text(at(4, 0, 3.4), "CLICK AND JUMP TO PULL", Finishers.Scene.ACID_YELLOW, 1.3f);
            run(true, i -> {
                double engine = i < 70 ? 0.010 : i < 135 ? 0.016 : 0.06; // dad gets in
                rope[0] += engine - Math.min(2, effort()) * 0.05;
                rope[0] = Math.max(-0.35, Math.min(1, rope[0]));
                rope[1] += (rope[0] - rope[1]) * 0.25;
                double go = rope[1] * 2.6;
                s.suspendAt(at(go, 0, lift));
                s.moveCar(tractor, at(8 + go * 0.6, 0, 0), home.getYaw());
                s.beam(at(6.6 + go * 0.6, 0, 0.8), s.chest(), Particle.CRIT);
                if (i % 4 == 0) s.w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, at(8, 0, 1.6), 1, 0.1, 0.1, 0.1, 0.02);
                if (i % 10 == 0) s.sound(at(7, 0, 0), Sound.ENTITY_MINECART_RIDING, 0.5f, 0.6f + (float) Math.max(0, rope[1]) * 0.5f);
                bar("YOU  <<<            >>>  TRACTOR", BossBar.Color.YELLOW, (float) (rope[1] * 0.74 + 0.26));
                if (i == 70) s.sayFriend(rope[0] < 0.2 ? "wait you're actually strong" : "dad says that's embarrassing");
                if (i == 135) {
                    s.sayFriend("DAD. PUT IT IN SECOND.");
                    s.impact("slam");
                }
            });
        }

        // ================================================================ Landon: chat decides

        void poll() {
            String[] chat = {"L", "ratio", "bro is cooked", "who is this guy", "END HIM", "first", "W Landon", "this is so real", "do a flip", "mid", "he looks scared lol", "clip it"};
            double[] spare = {50};
            TextDisplay yes = text(at(3.4, -1.8, 2), "LET THEM GO", Finishers.Scene.TOXIC_LIME, 1.5f);
            TextDisplay no = text(at(3.4, 1.8, 2), "END THEM", Finishers.Scene.HOT_PINK, 1.5f);
            text(at(3.4, 0, 3.2), "LIVE POLL: look at one to vote", NamedTextColor.WHITE, 1.1f);
            List<TextDisplay> feed = new ArrayList<>();
            s.sayFriend("okay chat. what do we do with them.");
            run(false, i -> {
                hang();
                double pull = i < 120 ? 0 : (i - 120) * 0.06; // then the bots wake up
                if (s.player != null) {
                    Vector look = s.player.getEyeLocation().getDirection();
                    double a = yes.getLocation().toVector().subtract(s.player.getEyeLocation().toVector()).normalize().dot(look);
                    double b = no.getLocation().toVector().subtract(s.player.getEyeLocation().toVector()).normalize().dot(look);
                    if (a > 0.93) spare[0] += 0.45;
                    else if (b > 0.93) spare[0] -= 0.6;
                }
                spare[0] = Math.max(1, Math.min(97, spare[0] + rng().nextDouble(-0.8, 0.7) - pull));
                int v = (int) Math.round(spare[0]);
                if (i % 3 == 0) {
                    yes.text(Component.text("LET THEM GO  " + v + "%", Finishers.Scene.TOXIC_LIME, TextDecoration.BOLD));
                    no.text(Component.text("END THEM  " + (100 - v) + "%", Finishers.Scene.HOT_PINK, TextDecoration.BOLD));
                    s.actionBar("LIVE  " + String.format(java.util.Locale.ROOT, "%,d", 1200L + i * i * 9L) + " watching", NamedTextColor.RED);
                }
                if (i % 6 == 0) {
                    feed.add(text(at(3.2, rng().nextDouble(-3, 3), 0.4), chat[rng().nextInt(chat.length)], NamedTextColor.GRAY, 0.8f));
                    s.sound(home, Sound.ENTITY_CHICKEN_EGG, 0.4f, 1.8f);
                }
                if (i % 2 == 0) for (TextDisplay d : feed) if (d.isValid()) d.teleport(d.getLocation().add(0, 0.09, 0));
                while (feed.size() > 9) {
                    TextDisplay d = feed.remove(0);
                    props.remove(d);
                    s.owned.remove(d);
                    d.remove();
                }
                if (i == 118 && v > 60) s.sayFriend("wait no. chat. CHAT.");
                if (i == 150) {
                    s.silence(20);
                    s.sayFriend("99% said end it. I don't make the rules.");
                    spare[0] = 1;
                }
            });
        }

        // ================================================================ Honey Keeper: the jar

        void jar() {
            float side = 2.6f;
            for (int k = 0; k < 4; k++) {
                boolean x = k < 2;
                float o = (k % 2 == 0 ? -1 : 1) * side / 2;
                block(home, Material.GLASS, x ? new Vector3f(o - 0.05f, 0, -side / 2) : new Vector3f(-side / 2, 0, o - 0.05f),
                        x ? new Vector3f(0.1f, 3.2f, side) : new Vector3f(side, 3.2f, 0.1f));
            }
            BlockDisplay honey = block(home, Material.HONEY_BLOCK, new Vector3f(-side / 2 + 0.06f, 0, -side / 2 + 0.06f), new Vector3f(side - 0.12f, 0.05f, side - 0.12f));
            honey.setInterpolationDuration(3);
            double[] level = {0};
            s.sayFriend("In you go, sugar. Kick all you like.");
            run(false, i -> {
                s.suspendAt(home.clone().add(0, Math.min(0.5, level[0] * 0.25), 0));
                level[0] += 0.0145 + (i > 130 ? 0.02 : 0) - Math.min(2, effort()) * 0.045;
                level[0] = Math.max(0.05, Math.min(2.9, level[0]));
                if (i % 3 == 0) {
                    honey.setInterpolationDelay(0);
                    honey.setTransformation(new Transformation(new Vector3f(-side / 2 + 0.06f, 0, -side / 2 + 0.06f), new AxisAngle4f(),
                            new Vector3f(side - 0.12f, (float) level[0], side - 0.12f), new AxisAngle4f()));
                    s.w.spawnParticle(Particle.FALLING_HONEY, home.clone().add(0, 3.4, 0), 8, 0.7, 0.1, 0.7, 0);
                }
                if (i % 12 == 0) s.sound(home, Sound.BLOCK_HONEY_BLOCK_SLIDE, 1.2f, 0.7f + (float) level[0] * 0.25f);
                bar(level[0] < 1.6 ? "CLICK AND JUMP TO KICK" : "UP TO YOUR NECK", BossBar.Color.YELLOW, (float) (level[0] / 2.9));
                if (i == 130) s.sayFriend("Mmm. Both taps, girls.");
            });
        }

        // ================================================================ Jacked Pig: one more rep

        void bench() {
            float w = 3.6f;
            List<BlockDisplay> bar = new ArrayList<>();
            bar.add(block(home, Material.IRON_BLOCK, new Vector3f(-w / 2, -0.06f, -0.06f), new Vector3f(w, 0.12f, 0.12f)));
            for (int k = 0; k < 2; k++) bar.add(plate(k, 0));
            double[] y = {2.6, 0};
            int[] reps = {0};
            boolean[] low = {false};
            s.sayFriend("LAST SET! PUSH!!");
            run(true, i -> {
                hang();
                double weight = 0.030 + reps[0] * 0.012 + (i > 150 ? 0.09 : 0);
                y[1] = y[1] * 0.8 - weight + Math.min(2, effort()) * 0.17;
                y[0] = Math.max(1.25, Math.min(2.7, y[0] + y[1]));
                if (y[0] <= 1.26) y[1] = Math.max(0, y[1]);
                if (y[0] < 1.7) low[0] = true;
                if (low[0] && y[0] > 2.4) {
                    low[0] = false;
                    reps[0]++;
                    s.impact("rankup");
                    s.sayFriend(pickLine("LIGHTWEIGHT!!", "AGAIN!!", "THAT ONE DIDN'T COUNT!!", "ADD A PLATE!!"));
                    if (reps[0] < 6) for (int k = 0; k < 2; k++) bar.add(plate(k, reps[0]));
                }
                Location l = home.clone().add(0, y[0] + lift, 0);
                l.setYaw(home.getYaw());
                l.setPitch(0);
                for (BlockDisplay d : bar) d.teleport(l);
                bar(reps[0] + (reps[0] == 1 ? " REP" : " REPS") + "   CLICK AND JUMP TO PUSH", BossBar.Color.RED, (float) ((y[0] - 1.25) / 1.45));
                if (i == 150) {
                    s.sayFriend("SPOTTER'S GONE HOME!!");
                    s.impact("slam");
                }
            });
        }

        private BlockDisplay plate(int side, int n) {
            float x = 1.45f + n * 0.17f;
            return block(home, n % 2 == 0 ? Material.BLACK_CONCRETE : Material.RED_CONCRETE,
                    new Vector3f(side == 0 ? -x - 0.14f : x, -0.45f, -0.45f), new Vector3f(0.14f, 0.9f, 0.9f));
        }
    }
}
