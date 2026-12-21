package dev.friendnpcs.intro;

import dev.friendnpcs.FriendNPCsPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A tiny cutscene timeline: run things at given ticks, tick the actors, clean up at the end. */
public final class Scene extends BukkitRunnable {

    private static final Set<Scene> RUNNING = new HashSet<>();

    private final Map<Integer, List<Runnable>> cues = new HashMap<>();
    private final List<Actor> actors = new ArrayList<>();
    private final List<Runnable> everyTick = new ArrayList<>();
    private int t;
    private int endAt = 20 * 30;

    public Scene at(double seconds, Runnable r) {
        cues.computeIfAbsent((int) Math.round(seconds * 20), k -> new ArrayList<>()).add(r);
        return this;
    }

    public Scene everyTick(Runnable r) {
        everyTick.add(r);
        return this;
    }

    public Actor cast(Actor a) {
        actors.add(a);
        return a;
    }

    /** Cleanup time: any actor still standing is removed. */
    public Scene endAfter(double seconds) {
        endAt = (int) Math.round(seconds * 20);
        return this;
    }

    public void start() {
        RUNNING.add(this);
        runTaskTimer(FriendNPCsPlugin.get(), 1L, 1L);
    }

    /** Jump to the end, e.g. if something the scene depends on disappears. */
    public void finishNow() {
        t = endAt;
    }

    public int tick() {
        return t;
    }

    @Override
    public void run() {
        List<Runnable> now = cues.remove(t);
        try {
            if (now != null) for (Runnable r : now) r.run();
            for (Runnable r : everyTick) r.run();
            for (Actor a : actors) a.tick();
        } catch (RuntimeException e) {
            FriendNPCsPlugin.get().getLogger().warning("Intro scene error: " + e);
            t = endAt;
        }
        if (++t > endAt) stopScene();
    }

    private void stopScene() {
        cancel();
        for (Actor a : actors) if (a.valid()) a.remove();
        RUNNING.remove(this);
    }

    /** True while any cutscene (an intro) is playing. */
    public static boolean anyRunning() {
        return !RUNNING.isEmpty();
    }

    public static void stopAll() {
        for (Scene s : new ArrayList<>(RUNNING)) s.stopScene();
    }
}
