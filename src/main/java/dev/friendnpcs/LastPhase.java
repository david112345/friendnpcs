package dev.friendnpcs;

import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * A boss's last third: one idea of their own that takes over the whole fight, instead of a third set of moves. The friend's harmless
 * habit, twisted. No two share a mechanic. While one runs, the engine still moves the body to {@code f.pos}, ticks hazards and
 * checks contact; it doesn't pick moves, follow campers or do a last stand.
 *
 * Runs in the friend's sky arena and in arenas players built themselves (any world, radius 10-24): scenery is display entities, never
 * blocks. {@code f.targets()} can hold a test dummy that isn't a player, and there can be several players.
 */
abstract class LastPhase {

    protected final BossFight f;

    LastPhase(BossFight f) {
        this.f = f;
    }

    /** The big words when it starts. */
    abstract String title();

    /** The small words under them: what's going on, in the friend's voice or as a hint at how to win. */
    abstract String subtitle();

    /** Once, when it starts (the boss can't be hurt for the first 50 ticks). */
    void start() {
    }

    /** Every tick after that, {@code at} counting up from 0. Move the boss by setting f.pos. */
    abstract void tick(int at);

    /** A fighter hit the boss, or an extra body of his. What to multiply the damage by; 0 = nothing happens and they see {@link #hint}. */
    double dealt(Player by, Entity what) {
        return 1;
    }

    String hint() {
        return "That did nothing.";
    }

    /** A fighter left, died or logged off: undo whatever was done to them. Also called for everyone at the end. */
    void release(Player p) {
    }

    /** It's over, however it ended (win, loss, empty arena, shutdown). Remove everything. Runs once. */
    void stop() {
    }

    // ---------------------------------------------------------------- handy

    protected List<Player> players() {
        return f.players();
    }

    protected List<LivingEntity> targets() {
        return f.targets();
    }
}
