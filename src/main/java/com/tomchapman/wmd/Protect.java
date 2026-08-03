package com.tomchapman.wmd;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * Routes plugin-driven block edits through the normal Bukkit events so land-claim and
 * region plugins (WorldGuard, GriefPrevention, Towny, CoreProtect…) can veto or log them.
 *
 * <p>Direct {@code setType}/{@code breakNaturally} calls are invisible to those plugins, which
 * is how a plugin ends up bulldozing a protected build. Everything destructive here goes
 * through {@link #canBuild} or {@link #breakAs} instead.
 */
public final class Protect {

    public enum Mode {
        /** Probe every affected block. Safest, most events. */
        FULL,
        /** Probe a representative subset (corners, edges, a strided grid). */
        SAMPLE,
        /** Trust everyone. Only sane on servers with no claims at all. */
        OFF;

        public static Mode parse(String s) {
            try {
                return valueOf(String.valueOf(s).trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                return SAMPLE;
            }
        }
    }

    /**
     * True while a synthetic probe event is being dispatched. This plugin's own listeners
     * check it so a probe never triggers real side effects.
     */
    private static boolean probing = false;

    public static boolean isProbing() {
        return probing;
    }

    private final WMDPlugin plugin;

    public Protect(WMDPlugin plugin) {
        this.plugin = plugin;
    }

    private Mode mode() {
        return Mode.parse(plugin.getConfig().getString("protection.mode", "sample"));
    }

    /** May this player modify this block? Asks other plugins via a cancellable place event. */
    public boolean canBuild(Player p, Block b) {
        if (mode() == Mode.OFF || p.hasPermission("wmd.bypass")) {
            return true;
        }
        probing = true;
        try {
            BlockState replaced = b.getState();
            BlockPlaceEvent ev = new BlockPlaceEvent(b, replaced,
                    b.getRelative(BlockFace.DOWN), new ItemStack(Material.STONE), p, true,
                    EquipmentSlot.HAND);
            Bukkit.getPluginManager().callEvent(ev);
            return !ev.isCancelled() && ev.canBuild();
        } catch (Throwable t) {
            // A misbehaving third-party listener must not hand out a free pass.
            plugin.getLogger().warning("Protection probe failed, denying: " + t);
            return false;
        } finally {
            probing = false;
        }
    }

    /**
     * Can this player affect a cuboid centred on {@code center}? Checks the centre, the
     * corners and (in FULL mode) every block, so a claim overlapping the blast is caught
     * before anything is destroyed.
     */
    public boolean canAffectArea(Player p, Block center, int radius, int height) {
        if (mode() == Mode.OFF || p.hasPermission("wmd.bypass")) {
            return true;
        }
        int step = mode() == Mode.FULL ? 1 : Math.max(2, radius);
        for (int dx = -radius; dx <= radius; dx += step) {
            for (int dz = -radius; dz <= radius; dz += step) {
                for (int dy = -1; dy <= height; dy += Math.max(1, step)) {
                    if (!canBuild(p, center.getRelative(dx, dy, dz))) {
                        return false;
                    }
                }
            }
        }
        return canBuild(p, center);
    }

    /** Breaks a block as if the player did it. Returns false if protection said no. */
    public boolean breakAs(Player p, Block b) {
        if (mode() == Mode.OFF || p.hasPermission("wmd.bypass")) {
            b.breakNaturally();
            return true;
        }
        probing = true;
        BlockBreakEvent ev = new BlockBreakEvent(b, p);
        try {
            Bukkit.getPluginManager().callEvent(ev);
        } catch (Throwable t) {
            plugin.getLogger().warning("Protection probe failed, denying: " + t);
            return false;
        } finally {
            probing = false;
        }
        if (ev.isCancelled()) {
            return false;
        }
        if (ev.isDropItems()) {
            b.breakNaturally();
        } else {
            b.setType(Material.AIR, false);
        }
        return true;
    }
}
