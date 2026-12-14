package com.tomchapman.wmd;

import io.papermc.paper.event.entity.EntityMoveEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Camel;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.List;

/** Deploys and drives the Tank (armored camel) and the Fighter Jet (happy ghast). */
public final class VehicleListener implements Listener {

    private final WMDPlugin plugin;

    public VehicleListener(WMDPlugin plugin) {
        this.plugin = plugin;
    }

    /** HAPPY_GHAST is newer than the compile-time API; resolve at runtime. */
    public static EntityType jetType() {
        try {
            return EntityType.valueOf("HAPPY_GHAST");
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static Material harnessMaterial() {
        return Material.matchMaterial("WHITE_HARNESS");
    }

    public void deployTank(Player p, Location loc, ItemStack kit) {
        double health = Math.max(1, plugin.cfgD("weapons.tank_kit.health", 80));
        Camel tank = loc.getWorld().spawn(loc, Camel.class, c -> {
            c.setAdult();
            c.setTamed(true);
            c.setOwner(p);
            c.setPersistent(true);
            c.setRemoveWhenFarAway(false);
            c.customName(Component.text("⚙ TANK", NamedTextColor.GOLD, TextDecoration.BOLD));
            c.setCustomNameVisible(true);
            setBase(c, "max_health", health);
            c.setHealth(Math.min(health, c.getMaxHealth()));
            setBase(c, "knockback_resistance", 1.0);
            setBase(c, "movement_speed", 0.14);
            c.getPersistentDataContainer().set(plugin.keyTank, PersistentDataType.BYTE, (byte) 1);
        });
        kit.setAmount(kit.getAmount() - 1); // only once the tank really exists
        tank.getInventory().setSaddle(new ItemStack(Material.SADDLE));
        loc.getWorld().playSound(loc, Sound.BLOCK_ANVIL_LAND, 1f, 0.5f);
        plugin.giveGift(p, List.of(plugin.items.tankCannon()), loc);
        p.sendMessage(WMDPlugin.PREFIX.append(Component.text(
                "Tank deployed. Hop on, drive through trees, and right-click the "
                        + "Tank Cannon to fire.", NamedTextColor.GRAY)));
    }

    private static void setBase(LivingEntity e, String attribute, double value) {
        Attribute a = WMDPlugin.attribute(attribute);
        AttributeInstance inst = a == null ? null : e.getAttribute(a);
        if (inst != null) {
            inst.setBaseValue(value);
        }
    }

    public void deployJet(Player p, Location loc, ItemStack kit) {
        EntityType type = jetType();
        if (type == null) {
            p.sendMessage(WMDPlugin.PREFIX.append(Component.text(
                    "This server is too old for the Fighter Jet (needs happy ghasts). "
                            + "Kit not consumed.", NamedTextColor.RED)));
            return;
        }
        LivingEntity jet = (LivingEntity) loc.getWorld().spawnEntity(loc.clone().add(0, 1, 0), type);
        kit.setAmount(kit.getAmount() - 1);
        jet.customName(Component.text("✈ FIGHTER JET", NamedTextColor.AQUA, TextDecoration.BOLD));
        jet.setCustomNameVisible(true);
        jet.setPersistent(true);
        jet.setRemoveWhenFarAway(false);
        jet.getPersistentDataContainer().set(plugin.keyJet, PersistentDataType.BYTE, (byte) 1);

        Material harness = harnessMaterial();
        boolean equipped = false;
        if (harness != null) {
            try {
                jet.getEquipment().setItem(EquipmentSlot.BODY, new ItemStack(harness));
                ItemStack body = jet.getEquipment().getItem(EquipmentSlot.BODY);
                equipped = body != null && body.getType() == harness;
            } catch (Throwable ignored) {
            }
            if (!equipped) {
                loc.getWorld().dropItemNaturally(loc, new ItemStack(harness));
            }
        }
        loc.getWorld().playSound(loc, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.8f, 1.8f);
        plugin.giveGift(p, List.of(plugin.items.bombTrigger()), loc);
        p.sendMessage(WMDPlugin.PREFIX.append(Component.text(
                equipped
                        ? "Fighter Jet deployed. Climb aboard and steer with movement keys; "
                        + "right-click the Bomb Bay Trigger to drop bombs."
                        : "Fighter Jet deployed — right-click it with the dropped harness "
                        + "to saddle it, then climb aboard.", NamedTextColor.GRAY)));
    }

    /** The tank flattens logs and leaves while someone is driving it. */
    @EventHandler(ignoreCancelled = true)
    public void onTankMove(EntityMoveEvent e) {
        if (!e.hasChangedBlock()) {
            return;
        }
        LivingEntity le = e.getEntity();
        if (!(le instanceof Camel)) {
            return;
        }
        if (!le.getPersistentDataContainer().has(plugin.keyTank, PersistentDataType.BYTE)) {
            return;
        }
        int limit = plugin.cfgI("weapons.tank_kit.crush-limit", 48);
        if (limit <= 0) {
            return;
        }
        // Only a player driver crushes terrain — and the crushing is attributed to them,
        // so land-claim plugins can stop a tank at a claim border.
        Player driver = null;
        for (Entity passenger : le.getPassengers()) {
            if (passenger instanceof Player pl) {
                driver = pl;
                break;
            }
        }
        if (driver == null) {
            return;
        }

        Location to = e.getTo();
        Vector dir = to.getDirection().setY(0);
        int ox = (int) Math.round(dir.getX() * 1.5);
        int oz = (int) Math.round(dir.getZ() * 1.5);
        Block center = to.getBlock().getRelative(ox, 0, oz);

        int broken = 0;
        for (int dy = 0; dy <= 4 && broken < limit; dy++) {
            for (int dx = -2; dx <= 2 && broken < limit; dx++) {
                for (int dz = -2; dz <= 2 && broken < limit; dz++) {
                    Block b = center.getRelative(dx, dy, dz);
                    Material m = b.getType();
                    if ((Tag.LOGS.isTagged(m) || Tag.LEAVES.isTagged(m))
                            && plugin.protect.breakAs(driver, b)) {
                        broken++;
                    }
                }
            }
        }
        if (broken > 0) {
            to.getWorld().playSound(to, Sound.ENTITY_RAVAGER_STEP, 1f, 0.7f);
            if (broken > 4) {
                to.getWorld().playSound(to, Sound.BLOCK_BAMBOO_WOOD_BREAK, 1f, 0.6f);
            }
        }
    }
}
