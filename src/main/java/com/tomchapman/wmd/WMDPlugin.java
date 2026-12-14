package com.tomchapman.wmd;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public final class WMDPlugin extends JavaPlugin {

    // PDC keys.
    public NamespacedKey keyItemId;    // on items: which WMD item this is
    public NamespacedKey keyBullet;    // on arrows fired by the minigun
    public NamespacedKey keyBoomArrow; // on arrows fired by the artillery bow
    public NamespacedKey keyTank;      // on the tank camel
    public NamespacedKey keyJet;       // on the fighter jet ghast
    public NamespacedKey keyOrdnance;  // on our TNT, fireballs and lightning
    public NamespacedKey recipeKey;

    public Items items;
    public Protect protect;

    private final Map<String, Long> cooldowns = new HashMap<>();

    public static final Component PREFIX =
            Component.text("☢ WMD » ", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                    .decoration(TextDecoration.ITALIC, false);

    @Override
    public void onEnable() {
        saveDefaultConfig();

        keyItemId = new NamespacedKey(this, "item_id");
        keyBullet = new NamespacedKey(this, "bullet");
        keyBoomArrow = new NamespacedKey(this, "boom_arrow");
        keyTank = new NamespacedKey(this, "tank");
        keyJet = new NamespacedKey(this, "jet");
        keyOrdnance = new NamespacedKey(this, "ordnance");
        recipeKey = new NamespacedKey(this, "wmd_cube_recipe");

        items = new Items(this);
        protect = new Protect(this);

        registerRecipe();

        VehicleListener vehicles = new VehicleListener(this);
        Bukkit.getPluginManager().registerEvents(new CubeListener(this), this);
        Bukkit.getPluginManager().registerEvents(new WeaponListener(this, vehicles), this);
        Bukkit.getPluginManager().registerEvents(vehicles, this);

        getLogger().info("WMD cube online — " + items.table().size()
                + " weapons enabled, protection mode "
                + getConfig().getString("protection.mode", "sample")
                + ". Fighter jet available: " + (VehicleListener.jetType() != null));

        auditParticles();
        auditAttributes();
    }

    /**
     * Attributes by key instead of by constant: Minecraft dropped the "generic." prefix in
     * 1.21.2, so the constants don't exist on both sides of that rename. Null if unknown.
     */
    public static Attribute attribute(String name) {
        Attribute a = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(name));
        return a != null ? a : Registry.ATTRIBUTE.get(NamespacedKey.minecraft("generic." + name));
    }

    private void auditAttributes() {
        for (String name : List.of("max_health", "knockback_resistance", "movement_speed")) {
            if (attribute(name) == null) {
                getLogger().severe("Attribute " + name + " is missing on this server version"
                        + " — the Tank will deploy with default stats. Please report this.");
            }
        }
    }

    private void registerRecipe() {
        Bukkit.removeRecipe(recipeKey);
        if (!getConfig().getBoolean("cube.recipe-enabled", true)) {
            return;
        }
        // 4 TNT + 4 obsidian around a diamond block.
        ShapedRecipe recipe = new ShapedRecipe(recipeKey, items.cube());
        recipe.shape("TOT", "ODO", "TOT");
        recipe.setIngredient('T', Material.TNT);
        recipe.setIngredient('O', Material.OBSIDIAN);
        recipe.setIngredient('D', Material.DIAMOND_BLOCK);
        Bukkit.addRecipe(recipe);
    }

    /**
     * Minecraft occasionally starts requiring data for a particle that used to be
     * data-free (26.2 did this to FLASH), which throws mid-effect and aborts the whole
     * event handler. Warn loudly at boot instead of failing silently in the field.
     */
    private void auditParticles() {
        Particle[] used = {Particle.PORTAL, Particle.TOTEM_OF_UNDYING, Particle.FLAME,
                Particle.LARGE_SMOKE, Particle.SMOKE, Particle.CRIT,
                Particle.CAMPFIRE_COSY_SMOKE, Particle.EXPLOSION_EMITTER, Particle.END_ROD,
                Particle.EXPLOSION};
        for (Particle pt : used) {
            if (pt.getDataType() != Void.class) {
                getLogger().warning("Particle " + pt.name() + " requires data ("
                        + pt.getDataType().getSimpleName()
                        + ") on this server version — that effect is disabled.");
                brokenParticles.add(pt);
            }
        }
    }

    private final List<Particle> brokenParticles = new ArrayList<>();

    /** Spawns a particle unless this server version needs data we don't supply. */
    public void safeParticle(World w, Particle pt, Location loc, int count,
                             double dx, double dy, double dz, double speed) {
        if (brokenParticles.contains(pt)) {
            return;
        }
        w.spawnParticle(pt, loc, count, dx, dy, dz, speed);
    }

    // ---------------------------------------------------------------- config

    public double cfgD(String path, double def) {
        return getConfig().getDouble(path, def);
    }

    public int cfgI(String path, int def) {
        return getConfig().getInt(path, def);
    }

    public boolean breakBlocks() {
        return getConfig().getBoolean("explosions.break-blocks", true);
    }

    public boolean allowFire() {
        return getConfig().getBoolean("explosions.fire", true);
    }

    public float power(double base) {
        return (float) (base * getConfig().getDouble("explosions.power-scale", 1.0));
    }

    /** Explosion that respects the config switches and is attributed to the player. */
    public void explode(World w, Location at, double basePower, Entity source) {
        w.createExplosion(at, power(basePower), allowFire(), breakBlocks(), source);
    }

    /** Marks an entity as ours so the explosion and fire switches apply to what it does. */
    public void markOrdnance(Entity e) {
        e.getPersistentDataContainer().set(keyOrdnance, PersistentDataType.BYTE, (byte) 1);
    }

    public boolean isOrdnance(Entity e) {
        return e != null && e.getPersistentDataContainer().has(keyOrdnance, PersistentDataType.BYTE);
    }

    // ---------------------------------------------------------------- helpers

    /** WMD id stored on an item, or null. */
    public String itemId(ItemStack s) {
        if (s == null || !s.hasItemMeta()) {
            return null;
        }
        return s.getItemMeta().getPersistentDataContainer()
                .get(keyItemId, PersistentDataType.STRING);
    }

    public NamespacedKey cubeKey(Block b) {
        return new NamespacedKey(this, "cube_" + b.getX() + "_" + b.getY() + "_" + b.getZ());
    }

    public boolean isCube(Block b) {
        if (b == null || b.getType() != Material.CRYING_OBSIDIAN) {
            return false;
        }
        return b.getChunk().getPersistentDataContainer()
                .has(cubeKey(b), PersistentDataType.BYTE);
    }

    /** True if the action may run now; false (and no state change) while cooling down. */
    public boolean tryCooldown(Player p, String what, long ms) {
        long now = System.currentTimeMillis();
        String k = p.getUniqueId() + ":" + what;
        Long until = cooldowns.get(k);
        if (until != null && until > now) {
            return false;
        }
        cooldowns.put(k, now + ms);
        return true;
    }

    public boolean tryCooldownSeconds(Player p, String what, String path, double def) {
        return tryCooldown(p, what, (long) (cfgD(path, def) * 1000));
    }

    public void giveGift(Player p, List<ItemStack> gift, Location dropAt) {
        for (ItemStack s : gift) {
            for (ItemStack left : p.getInventory().addItem(s).values()) {
                dropAt.getWorld().dropItemNaturally(dropAt, left);
            }
        }
    }

    public void announce(Player p, Items.WeaponDef def) {
        Component what = Component.text(def.label(), def.rarity().color, TextDecoration.BOLD);
        boolean big = def.rarity() == Items.Rarity.RARE
                || def.rarity() == Items.Rarity.LEGENDARY;
        if (big && getConfig().getBoolean("cube.broadcast-rare", true)) {
            Bukkit.getServer().broadcast(PREFIX.append(
                    Component.text(p.getName() + " pulled ", NamedTextColor.GRAY)
                            .decoration(TextDecoration.BOLD, false)
                            .append(what).append(Component.text("!", NamedTextColor.GRAY)
                                    .decoration(TextDecoration.BOLD, false))));
        } else {
            p.sendMessage(PREFIX.append(
                    Component.text("You pulled ", NamedTextColor.GRAY)
                            .decoration(TextDecoration.BOLD, false)
                            .append(what)));
        }
    }

    // ---------------------------------------------------------------- command

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("wmd.admin")) {
                sender.sendMessage(PREFIX.append(Component.text("Nope.", NamedTextColor.GRAY)));
                return true;
            }
            reloadConfig();
            items.reload();
            registerRecipe();
            sender.sendMessage(PREFIX.append(Component.text(
                    "Config reloaded — " + items.table().size() + " weapons enabled.",
                    NamedTextColor.GRAY)));
            return true;
        }
        if (!sender.hasPermission("wmd.admin")) {
            sender.sendMessage(PREFIX.append(Component.text("Nope.", NamedTextColor.GRAY)));
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage(Component.text(
                    "/wmd give [player] [count] | /wmd weapon <id> [player] | /wmd items "
                            + "| /wmd reload", NamedTextColor.GRAY));
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "give" -> {
                Player target = resolveTarget(sender, args, 1);
                if (target == null) {
                    return true;
                }
                int count = 1;
                if (args.length >= 3) {
                    try {
                        count = Math.max(1, Math.min(64, Integer.parseInt(args[2])));
                    } catch (NumberFormatException ignored) {
                    }
                }
                ItemStack cube = items.cube();
                cube.setAmount(count);
                giveGift(target, List.of(cube), target.getLocation());
                sender.sendMessage(PREFIX.append(Component.text(
                        "Gave " + count + " WMD cube(s) to " + target.getName(),
                        NamedTextColor.GRAY)));
            }
            case "weapon" -> {
                if (args.length < 2) {
                    sender.sendMessage(Component.text("/wmd weapon <id> [player]",
                            NamedTextColor.GRAY));
                    return true;
                }
                Supplier<List<ItemStack>> gift = items.byId().get(args[1].toLowerCase());
                if (gift == null) {
                    sender.sendMessage(PREFIX.append(Component.text(
                            "Unknown id. Try /wmd items", NamedTextColor.GRAY)));
                    return true;
                }
                Player target = resolveTarget(sender, args, 2);
                if (target == null) {
                    return true;
                }
                giveGift(target, gift.get(), target.getLocation());
                sender.sendMessage(PREFIX.append(Component.text(
                        "Gave " + args[1].toLowerCase() + " to " + target.getName(),
                        NamedTextColor.GRAY)));
            }
            case "items" -> {
                if (items.table().isEmpty()) {
                    sender.sendMessage(PREFIX.append(Component.text(
                            "No weapons enabled — check config.yml.", NamedTextColor.RED)));
                    return true;
                }
                int total = items.table().stream().mapToInt(Items.WeaponDef::weight).sum();
                for (Items.WeaponDef d : items.table()) {
                    sender.sendMessage(Component.text(
                            String.format("%-16s %-10s %4.1f%%  ", d.id(), d.rarity().label,
                                    100.0 * d.weight() / total) + d.label(),
                            d.rarity().color));
                }
                sender.sendMessage(Component.text(
                        "extras: cube, tank_cannon, bomb_trigger", NamedTextColor.GRAY));
            }
            default -> sender.sendMessage(Component.text("/wmd help", NamedTextColor.GRAY));
        }
        return true;
    }

    private Player resolveTarget(CommandSender sender, String[] args, int idx) {
        if (args.length > idx) {
            Player t = Bukkit.getPlayerExact(args[idx]);
            if (t == null) {
                sender.sendMessage(PREFIX.append(Component.text(
                        "Player not online: " + args[idx], NamedTextColor.GRAY)));
            }
            return t;
        }
        if (sender instanceof Player p) {
            return p;
        }
        sender.sendMessage(PREFIX.append(Component.text(
                "Console must name a player.", NamedTextColor.GRAY)));
        return null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias,
                                      String[] args) {
        if (args.length == 1) {
            return List.of("give", "weapon", "items", "reload", "help");
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("weapon")) {
            return new ArrayList<>(items.byId().keySet());
        }
        return List.of();
    }
}
