package dev.friendnpcs;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.HorseJumpEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.LinkedHashMap;
import java.util.Map;

/** Everyone's cars: ticks them and routes clicks, punches and keys to the right one. */
public final class Cars implements Listener {

    private final Map<String, Car> cars = new LinkedHashMap<>();

    public Cars(FriendNPCsPlugin plugin) {
        for (CarModels.Spec s : CarModels.ALL) cars.put(s.friend(), new Car(plugin, s));
    }

    public static boolean isCar(Entity e) {
        String o = e == null ? null : NpcBody.ownerOf(e);
        return o != null && o.startsWith(Car.OWNER_PREFIX);
    }

    Car get(String friend) {
        return cars.get(friend);
    }

    public boolean has(String friend) {
        return cars.containsKey(friend);
    }

    public String carName(String friend) {
        Car c = cars.get(friend);
        return c == null ? null : c.spec.name();
    }

    public Items.Kind keyOf(String friend) {
        Car c = cars.get(friend);
        return c == null ? null : c.spec.key();
    }

    private Car of(Entity e) {
        if (e == null) return null;
        for (Car c : cars.values()) if (c.owns(e)) return c;
        return null;
    }

    private Car ridden(Player p) {
        Entity v = p.getVehicle();
        return v == null ? null : of(v);
    }

    public void tick() {
        for (Car c : cars.values()) c.tick();
    }

    public void despawn() {
        for (Car c : cars.values()) c.despawn();
    }

    public void despawnOne(String friend) {
        Car c = cars.get(friend);
        if (c != null) c.despawn();
    }

    public void setParking(String friend, org.bukkit.Location l) {
        Car c = cars.get(friend);
        if (c == null) return;
        c.setParking(l);
        c.respawnAtParking();
    }

    // ================================================================ events

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClickHorse(PlayerInteractEntityEvent e) {
        Car c = of(e.getRightClicked());
        if (c == null) return;
        e.setCancelled(true);
        if (e.getHand() == EquipmentSlot.HAND) c.tryMount(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        if (ridden(p) != null) return;
        Action a = e.getAction();
        boolean right = a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK;
        boolean left = a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK;
        for (Car c : cars.values()) {
            if (!c.looksAt(p, 4.5)) continue;
            if (right) {
                e.setCancelled(true);
                c.tryMount(p);
            } else if (left) {
                c.punched(p);
            }
            return;
        }
        if (!right) return;
        Items.Kind k = Items.kindOf(e.getItem());
        if (k == null) return;
        for (Car c : cars.values()) {
            if (c.spec.key() == k && c.enabled()) {
                e.setCancelled(true);
                c.summon(p);
                return;
            }
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        Entity v = e.getEntity();
        Car c = of(v);
        if (c != null) {
            e.setCancelled(true);
            if (e instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof Player p
                    && p.getVehicle() != c.horse()) {
                c.punched(p);
            }
            return;
        }
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && isCar(v.getVehicle())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onMount(EntityMountEvent e) {
        // Only we put things in a car.
        if (isCar(e.getMount()) && !(e.getEntity() instanceof Player) && !isCar(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onJump(HorseJumpEvent e) {
        if (isCar(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onInput(PlayerInputEvent e) {
        if (!e.getInput().isJump()) return;
        Car c = ridden(e.getPlayer());
        if (c != null) c.honk();
    }

    @EventHandler
    public void onLeash(PlayerLeashEntityEvent e) {
        if (isCar(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onInventory(InventoryOpenEvent e) {
        if (e.getInventory().getHolder() instanceof Entity en && isCar(en)) e.setCancelled(true);
    }
}
