package com.tomchapman.wmd;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;

/** The cube itself: placing, breaking, and the gacha roll. */
public final class CubeListener implements Listener {

    private final WMDPlugin plugin;

    public CubeListener(WMDPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (plugin.getConfig().getBoolean("cube.recipe-enabled", true)) {
            e.getPlayer().discoverRecipe(plugin.recipeKey);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (Protect.isProbing()) {
            return; // synthetic permission probe, not a real placement
        }
        if (!"cube".equals(plugin.itemId(e.getItemInHand()))) {
            return;
        }
        Block b = e.getBlockPlaced();
        b.getChunk().getPersistentDataContainer()
                .set(plugin.cubeKey(b), PersistentDataType.BYTE, (byte) 1);
        e.getPlayer().sendMessage(WMDPlugin.PREFIX.append(Component.text(
                plugin.getConfig().getBoolean("cube.require-redstone", true)
                        ? "Cube placed. Feed it redstone power, then right-click it."
                        : "Cube placed. Right-click it for a weapon.",
                NamedTextColor.GRAY)));
        b.getWorld().playSound(b.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.7f, 0.6f);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (Protect.isProbing()) {
            return;
        }
        Block b = e.getBlock();
        if (!plugin.isCube(b)) {
            return;
        }
        b.getChunk().getPersistentDataContainer().remove(plugin.cubeKey(b));
        e.setDropItems(false);
        b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), plugin.items.cube());
    }

    @EventHandler
    public void onClick(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Block b = e.getClickedBlock();
        if (!plugin.isCube(b)) {
            return;
        }
        e.setCancelled(true);
        Player p = e.getPlayer();

        if (!p.hasPermission("wmd.use")) {
            p.sendActionBar(Component.text("You don't have permission to use this cube.",
                    NamedTextColor.RED));
            return;
        }
        if (plugin.getConfig().getBoolean("cube.require-redstone", true)
                && !(b.isBlockPowered() || b.isBlockIndirectlyPowered())) {
            p.sendActionBar(Component.text("⚡ No power! Feed the cube redstone.",
                    NamedTextColor.RED));
            b.getWorld().playSound(b.getLocation(),
                    Sound.BLOCK_REDSTONE_TORCH_BURNOUT, 1f, 0.7f);
            return;
        }
        if (!plugin.tryCooldownSeconds(p, "roll", "cube.cooldown-seconds", 2.5)) {
            p.sendActionBar(Component.text("⌛ Recharging…", NamedTextColor.YELLOW));
            return;
        }

        Location center = b.getLocation().add(0.5, 0.5, 0.5);
        b.getWorld().playSound(center, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1f, 1.4f);
        plugin.safeParticle(b.getWorld(), Particle.PORTAL, center, 60, 0.4, 0.4, 0.4, 0.6);

        // Short charge-up for drama, then the reveal.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!plugin.isCube(b) || !p.isOnline()) {
                return;
            }
            Items.WeaponDef def = plugin.items.roll(p);
            if (def == null) {
                p.sendMessage(WMDPlugin.PREFIX.append(Component.text(
                        "The cube has nothing it's allowed to give you.", NamedTextColor.GRAY)));
                return;
            }
            List<org.bukkit.inventory.ItemStack> gift = def.gift().get();

            Location top = b.getLocation().add(0.5, 1.2, 0.5);
            Firework fw = b.getWorld().spawn(top, Firework.class, f -> {
                FireworkMeta fm = f.getFireworkMeta();
                fm.addEffect(FireworkEffect.builder()
                        .with(FireworkEffect.Type.BALL_LARGE)
                        .withColor(def.rarity().fireworkColor)
                        .withFlicker().withTrail().build());
                fm.setPower(0);
                f.setFireworkMeta(fm);
            });
            Bukkit.getScheduler().runTaskLater(plugin, fw::detonate, 1L);

            b.getWorld().playSound(top, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.8f);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
            plugin.safeParticle(b.getWorld(), Particle.TOTEM_OF_UNDYING, top,
                    40, 0.4, 0.5, 0.4, 0.25);

            plugin.giveGift(p, gift, top);
            plugin.announce(p, def);
        }, 12L);
    }
}
