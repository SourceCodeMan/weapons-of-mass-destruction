package com.tomchapman.wmd;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/** Right-click behavior for every handheld weapon, plus projectile payloads. */
public final class WeaponListener implements Listener {

    private final WMDPlugin plugin;
    private final VehicleListener vehicles;

    public WeaponListener(WMDPlugin plugin, VehicleListener vehicles) {
        this.plugin = plugin;
        this.vehicles = vehicles;
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        String id = plugin.itemId(e.getItem());
        if (id == null) {
            return;
        }
        if (e.getHand() != EquipmentSlot.HAND) {
            // Weapons fire from the main hand. Without this, an off-hand nuke is placed as
            // ordinary TNT (and an off-hand tank kit as a minecart), silently wasting it.
            if (id.equals("nuke") || id.equals("tank_kit")) {
                e.setUseItemInHand(Event.Result.DENY);
                e.getPlayer().sendActionBar(Component.text(
                        "Hold it in your main hand to use it.", NamedTextColor.YELLOW));
            }
            return;
        }
        // Clicking the cube always rolls; never fire a weapon into it.
        if (a == Action.RIGHT_CLICK_BLOCK && plugin.isCube(e.getClickedBlock())) {
            return;
        }
        Player p = e.getPlayer();
        if (!p.hasPermission("wmd.use")) {
            return;
        }
        switch (id) {
            case "rocket_launcher" -> {
                e.setCancelled(true);
                fireRocket(p);
            }
            case "minigun" -> {
                e.setCancelled(true);
                fireMinigun(p);
            }
            case "lava_gun" -> {
                e.setCancelled(true);
                fireLavaGun(p);
            }
            case "zeus_staff" -> {
                e.setCancelled(true);
                fireZeus(p);
            }
            case "airstrike" -> {
                e.setCancelled(true);
                callAirstrike(p);
            }
            case "tank_cannon" -> {
                e.setCancelled(true);
                fireTankCannon(p);
            }
            case "bomb_trigger" -> {
                e.setCancelled(true);
                dropBomb(p);
            }
            case "nuke" -> {
                if (a == Action.RIGHT_CLICK_BLOCK) {
                    e.setCancelled(true);
                    armNuke(p, e.getClickedBlock(), e.getItem());
                } else {
                    p.sendActionBar(Component.text("☢ Click the ground to arm the nuke.",
                            NamedTextColor.RED));
                }
            }
            case "tank_kit" -> {
                if (a == Action.RIGHT_CLICK_BLOCK) {
                    e.setCancelled(true);
                    vehicles.deployTank(p,
                            e.getClickedBlock().getLocation().add(0.5, 1, 0.5), e.getItem());
                }
            }
            case "jet_kit" -> {
                if (a == Action.RIGHT_CLICK_BLOCK) {
                    e.setCancelled(true);
                    vehicles.deployJet(p,
                            e.getClickedBlock().getLocation().add(0.5, 1, 0.5), e.getItem());
                }
            }
            case "cube" -> {
                // Placing the cube item: let BlockPlaceEvent handle it.
            }
            default -> {
                // artillery_bow draws like a normal bow; EntityShootBowEvent tags the arrow.
            }
        }
    }

    // ---------------------------------------------------------------- weapons

    private void fireRocket(Player p) {
        if (!plugin.tryCooldownSeconds(p, "rocket",
                "weapons.rocket_launcher.cooldown-seconds", 1.2)) {
            return;
        }
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection();
        Location muzzle = eye.clone().add(dir.clone().multiply(1.2));
        p.getWorld().spawn(muzzle, TNTPrimed.class, tnt -> {
            tnt.setFuseTicks(40);
            tnt.setVelocity(dir.clone().multiply(1.7).add(new Vector(0, 0.18, 0)));
            tnt.setSource(p);
            plugin.markOrdnance(tnt);
        });
        p.getWorld().playSound(muzzle, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 0.7f);
        p.getWorld().playSound(muzzle, Sound.ENTITY_GENERIC_EXPLODE, 0.5f, 1.7f);
        plugin.safeParticle(p.getWorld(), Particle.FLAME, muzzle, 12, 0.1, 0.1, 0.1, 0.05);
        plugin.safeParticle(p.getWorld(), Particle.LARGE_SMOKE, muzzle, 8, 0.1, 0.1, 0.1, 0.02);
    }

    private void fireMinigun(Player p) {
        if (!plugin.tryCooldown(p, "minigun", 900)) {
            return;
        }
        int burst = Math.max(1, plugin.cfgI("weapons.minigun.burst", 6));
        double damage = plugin.cfgD("weapons.minigun.damage", 11.0);
        new BukkitRunnable() {
            int shots = 0;

            @Override
            public void run() {
                if (shots++ >= burst || !p.isOnline()
                        || !"minigun".equals(plugin.itemId(p.getInventory().getItemInMainHand()))) {
                    cancel();
                    return;
                }
                Location eye = p.getEyeLocation();
                ThreadLocalRandom r = ThreadLocalRandom.current();
                Vector dir = eye.getDirection()
                        .add(new Vector(r.nextDouble(-0.045, 0.045),
                                r.nextDouble(-0.045, 0.045), r.nextDouble(-0.045, 0.045)))
                        .normalize().multiply(4.2);
                Arrow bullet = p.launchProjectile(Arrow.class, dir);
                bullet.setDamage(damage);
                bullet.setCritical(true);
                bullet.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
                bullet.getPersistentDataContainer()
                        .set(plugin.keyBullet, PersistentDataType.BYTE, (byte) 1);
                p.getWorld().playSound(eye, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.8f, 1.9f);
                plugin.safeParticle(p.getWorld(), Particle.SMOKE,
                        eye.clone().add(eye.getDirection()), 3, 0.05, 0.05, 0.05, 0.01);
            }
        }.runTaskTimer(plugin, 0L, 2L);
    }

    private void fireLavaGun(Player p) {
        if (!plugin.tryCooldownSeconds(p, "lava", "weapons.lava_gun.cooldown-seconds", 0.7)) {
            return;
        }
        Fireball fb = p.launchProjectile(Fireball.class,
                p.getEyeLocation().getDirection().multiply(1.8));
        fb.setYield(plugin.power(plugin.cfgD("weapons.lava_gun.yield", 1.8)));
        fb.setIsIncendiary(plugin.allowFire());
        plugin.markOrdnance(fb);
        p.getWorld().playSound(p.getEyeLocation(), Sound.ITEM_FIRECHARGE_USE, 1f, 0.8f);
    }

    private void fireZeus(Player p) {
        if (!plugin.tryCooldownSeconds(p, "zeus", "weapons.zeus_staff.cooldown-seconds", 2.0)) {
            return;
        }
        RayTraceResult rt = p.rayTraceBlocks(90);
        Location target;
        if (rt != null && rt.getHitBlock() != null) {
            target = rt.getHitBlock().getLocation().add(0.5, 1, 0.5);
        } else {
            target = p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(40));
        }
        World w = p.getWorld();
        plugin.markOrdnance(w.strikeLightning(target));
        int extra = Math.max(0, plugin.cfgI("weapons.zeus_staff.strikes", 3) - 1);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 1; i <= extra; i++) {
            Location off = target.clone().add(r.nextDouble(-2.5, 2.5), 0, r.nextDouble(-2.5, 2.5));
            Bukkit.getScheduler().runTaskLater(plugin, 
                    () -> plugin.markOrdnance(w.strikeLightning(off)), i * 4L);
        }
        p.playSound(p.getLocation(), Sound.ITEM_TRIDENT_THUNDER, 1f, 1.2f);
    }

    private void callAirstrike(Player p) {
        RayTraceResult rt = p.rayTraceBlocks(90);
        if (rt == null || rt.getHitBlock() == null) {
            p.sendActionBar(Component.text("✈ Aim at the ground to paint a target.",
                    NamedTextColor.RED));
            return;
        }
        if (!plugin.protect.canAffectArea(p, rt.getHitBlock(), 4, 2)) {
            p.sendActionBar(Component.text("✈ Strike aborted — that area is protected.",
                    NamedTextColor.RED));
            return;
        }
        if (!plugin.tryCooldownSeconds(p, "airstrike", "weapons.airstrike.cooldown-seconds", 8)) {
            p.sendActionBar(Component.text("✈ Squadron rearming…", NamedTextColor.YELLOW));
            return;
        }
        Location target = rt.getHitBlock().getLocation().add(0.5, 1, 0.5);
        World w = target.getWorld();
        int bombs = Math.max(1, plugin.cfgI("weapons.airstrike.bombs", 14));
        p.sendActionBar(Component.text("✈ Airstrike inbound!", NamedTextColor.GOLD));
        w.playSound(target, Sound.BLOCK_BELL_USE, 2f, 0.6f);
        plugin.safeParticle(w, Particle.END_ROD, target, 30, 0.3, 0.8, 0.3, 0.02);

        new BukkitRunnable() {
            int tick = 0;

            @Override
            public void run() {
                if (tick < 5) { // marker smoke while the bombers approach
                    plugin.safeParticle(w, Particle.CAMPFIRE_COSY_SMOKE, target,
                            6, 0.3, 1.5, 0.3, 0.01);
                    tick++;
                    return;
                }
                cancel();
                w.playSound(target, Sound.ENTITY_ENDER_DRAGON_GROWL, 1.2f, 1.6f);
                ThreadLocalRandom r = ThreadLocalRandom.current();
                for (int i = 0; i < bombs; i++) {
                    Location column = target.clone()
                            .add(r.nextDouble(-3.5, 3.5), 0, r.nextDouble(-3.5, 3.5));
                    // Drop from below any canopy/roof so bombs reach the ground.
                    int height = 22;
                    for (int up = 3; up <= 23; up++) {
                        if (!column.clone().add(0, up, 0).getBlock().isPassable()) {
                            height = Math.max(3, up - 2);
                            break;
                        }
                    }
                    Location drop = column.clone()
                            .add(0, height + (height >= 22 ? r.nextDouble(4) : 0), 0);
                    int fuse = height + 28 + r.nextInt(12);
                    w.spawn(drop, TNTPrimed.class, tnt -> {
                        tnt.setFuseTicks(fuse);
                        tnt.setVelocity(new Vector(r.nextDouble(-0.05, 0.05), -0.5,
                                r.nextDouble(-0.05, 0.05)));
                        tnt.setSource(p);
                        plugin.markOrdnance(tnt);
                    });
                }
            }
        }.runTaskTimer(plugin, 10L, 8L);
    }

    private void fireTankCannon(Player p) {
        Entity v = p.getVehicle();
        boolean riding = v != null && v.getPersistentDataContainer()
                .has(plugin.keyTank, PersistentDataType.BYTE);
        if (!riding) {
            p.sendActionBar(Component.text("⚙ Board the Tank to fire the cannon.",
                    NamedTextColor.RED));
            return;
        }
        if (!plugin.tryCooldown(p, "cannon", 1500)) {
            return;
        }
        Vector dir = p.getEyeLocation().getDirection();
        Location muzzle = v.getLocation().add(0, 1.8, 0).add(dir.clone().multiply(2));
        p.getWorld().spawn(muzzle, TNTPrimed.class, tnt -> {
            tnt.setFuseTicks(30);
            tnt.setVelocity(dir.clone().multiply(1.5).add(new Vector(0, 0.15, 0)));
            tnt.setSource(p);
            plugin.markOrdnance(tnt);
        });
        p.getWorld().playSound(muzzle, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1.4f);
        plugin.safeParticle(p.getWorld(), Particle.FLAME, muzzle, 18, 0.15, 0.15, 0.15, 0.06);
        plugin.safeParticle(p.getWorld(), Particle.LARGE_SMOKE, muzzle, 10, 0.2, 0.2, 0.2, 0.03);
    }

    private void dropBomb(Player p) {
        Entity v = p.getVehicle();
        boolean onJet = v != null && v.getPersistentDataContainer()
                .has(plugin.keyJet, PersistentDataType.BYTE);
        if (!onJet && !p.isGliding()) {
            p.sendActionBar(Component.text(
                    "✈ Board the Fighter Jet (or elytra-glide) to drop bombs.",
                    NamedTextColor.RED));
            return;
        }
        if (!plugin.tryCooldown(p, "bomb", 800)) {
            return;
        }
        Entity carrier = onJet ? v : p;
        Location bay = carrier.getLocation().add(0, -1.2, 0);
        Vector vel = carrier.getVelocity().multiply(0.6).add(new Vector(0, -0.3, 0));
        p.getWorld().spawn(bay, TNTPrimed.class, tnt -> {
            tnt.setFuseTicks(70);
            tnt.setVelocity(vel);
            tnt.setSource(p);
            plugin.markOrdnance(tnt);
        });
        p.getWorld().playSound(bay, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.8f, 0.5f);
    }

    // ------------------------------------------------------------------- nuke

    private void armNuke(Player p, org.bukkit.block.Block clicked, ItemStack item) {
        double basePower = plugin.cfgD("weapons.nuke.power", 9.0);
        int radius = (int) Math.ceil(plugin.power(basePower));
        if (!plugin.protect.canAffectArea(p, clicked, radius, 3)) {
            p.sendActionBar(Component.text("☢ Launch aborted — that area is protected.",
                    NamedTextColor.RED));
            return;
        }
        Location center = clicked.getLocation().add(0.5, 1, 0.5);
        item.setAmount(item.getAmount() - 1);
        World w = center.getWorld();
        int countdown = Math.max(1, plugin.cfgI("weapons.nuke.countdown-seconds", 10));
        Bukkit.getServer().broadcast(WMDPlugin.PREFIX.append(Component.text(
                p.getName() + " ARMED A TACTICAL NUKE", NamedTextColor.RED,
                TextDecoration.BOLD)));
        new BukkitRunnable() {
            int remaining = countdown;

            @Override
            public void run() {
                if (remaining <= 0) {
                    cancel();
                    detonateNuke(p, w, center, basePower);
                    return;
                }
                float pitch = 0.6f + (countdown - remaining) * (1.2f / countdown);
                for (Player near : w.getNearbyPlayers(center, 100)) {
                    near.playSound(near.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, pitch);
                    near.showTitle(Title.title(
                            Component.text("☢ " + remaining + " ☢", NamedTextColor.RED,
                                    TextDecoration.BOLD),
                            Component.text("TACTICAL NUKE ARMED — RUN", NamedTextColor.GOLD),
                            Title.Times.times(Duration.ZERO, Duration.ofMillis(900),
                                    Duration.ofMillis(100))));
                }
                plugin.safeParticle(w, Particle.CAMPFIRE_COSY_SMOKE, center,
                        10, 0.2, 2.5, 0.2, 0.01);
                plugin.safeParticle(w, Particle.FLAME, center, 5, 0.3, 0.1, 0.3, 0.01);
                remaining--;
            }
        }.runTaskTimer(plugin, 0L, 20L);
    }

    private void detonateNuke(Player source, World w, Location c, double basePower) {
        w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 6f, 0.4f);
        w.playSound(c, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 6f, 0.5f);
        plugin.explode(w, c, basePower, source);
        plugin.safeParticle(w, Particle.EXPLOSION_EMITTER, c, 25, 5, 4, 5, 0);
        plugin.safeParticle(w, Particle.FLAME, c, 250, 6, 3, 6, 0.05);

        if (!plugin.getConfig().getBoolean("weapons.nuke.secondary-blasts", true)) {
            return;
        }
        // Rolling ring of secondary blasts, then the mushroom cap.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (int k = 0; k < 6; k++) {
                double ang = Math.toRadians(k * 60);
                plugin.explode(w, c.clone().add(Math.cos(ang) * 5, 1, Math.sin(ang) * 5),
                        basePower * 0.67, source);
            }
        }, 4L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            plugin.explode(w, c.clone().add(0, 7, 0), basePower * 0.55, source);
            for (int y = 0; y <= 12; y += 2) {
                plugin.safeParticle(w, Particle.CAMPFIRE_COSY_SMOKE, c.clone().add(0, y, 0),
                        10, 1.4, 0.5, 1.4, 0.01);
            }
        }, 9L);
    }

    // --------------------------------------------------------- config switches
    // Rockets, bombs and fireballs explode through vanilla code, so the switches in
    // config.yml have to be applied to their events rather than at a call of ours.

    @EventHandler(ignoreCancelled = true)
    public void onPrime(ExplosionPrimeEvent e) {
        if (e.getEntity() instanceof TNTPrimed && plugin.isOrdnance(e.getEntity())) {
            e.setRadius(plugin.power(e.getRadius()));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (!plugin.breakBlocks() && plugin.isOrdnance(e.getEntity())) {
            e.blockList().clear();
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (!plugin.allowFire() && e.getCause() == BlockIgniteEvent.IgniteCause.LIGHTNING
                && plugin.isOrdnance(e.getIgnitingEntity())) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------ projectiles

    @EventHandler
    public void onShootBow(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player)) {
            return;
        }
        if (!"artillery_bow".equals(plugin.itemId(e.getBow()))) {
            return;
        }
        e.getProjectile().getPersistentDataContainer()
                .set(plugin.keyBoomArrow, PersistentDataType.BYTE, (byte) 1);
    }

    @EventHandler
    public void onProjectileHit(ProjectileHitEvent e) {
        var pdc = e.getEntity().getPersistentDataContainer();
        if (pdc.has(plugin.keyBoomArrow, PersistentDataType.BYTE)) {
            Location loc = e.getEntity().getLocation();
            Entity source = e.getEntity().getShooter() instanceof Entity s ? s : null;
            e.getEntity().remove();
            plugin.explode(loc.getWorld(), loc, 2.4, source);
        } else if (pdc.has(plugin.keyBullet, PersistentDataType.BYTE)) {
            Location loc = e.getEntity().getLocation();
            plugin.safeParticle(loc.getWorld(), Particle.CRIT, loc, 8, 0.15, 0.15, 0.15, 0.1);
            e.getEntity().remove();
        }
    }
}
