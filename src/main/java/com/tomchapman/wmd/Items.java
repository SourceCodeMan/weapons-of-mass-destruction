package com.tomchapman.wmd;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/** Builds every WMD item and holds the config-driven loot table. */
public final class Items {

    public enum Rarity {
        COMMON("Common", NamedTextColor.GREEN, Color.LIME),
        UNCOMMON("Uncommon", NamedTextColor.AQUA, Color.AQUA),
        RARE("Rare", NamedTextColor.GOLD, Color.ORANGE),
        LEGENDARY("LEGENDARY", NamedTextColor.RED, Color.RED);

        public final String label;
        public final NamedTextColor color;
        public final Color fireworkColor;

        Rarity(String label, NamedTextColor color, Color fireworkColor) {
            this.label = label;
            this.color = color;
            this.fireworkColor = fireworkColor;
        }
    }

    /** One entry in the loot table. The gift supplier may return several stacks. */
    public record WeaponDef(String id, String label, Rarity rarity, int weight,
                            Supplier<List<ItemStack>> gift) {
    }

    private final WMDPlugin plugin;
    private final List<WeaponDef> table = new ArrayList<>();
    private final Map<String, Supplier<List<ItemStack>>> byId = new LinkedHashMap<>();

    public Items(WMDPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    /** Rebuilds the loot table from config. Safe to call at runtime. */
    public void reload() {
        table.clear();
        byId.clear();

        def("sword", "⚔ The Annihilator", Rarity.COMMON, 18, () -> List.of(sword()));
        def("pickaxe", "⛏ World Eater", Rarity.COMMON, 18, () -> List.of(pickaxe()));
        def("bow", "➹ Artillery Bow", Rarity.COMMON, 13,
                () -> List.of(artilleryBow(), new ItemStack(Material.ARROW)));
        def("minigun", "✦ Minigun", Rarity.UNCOMMON, 12, () -> List.of(minigun()));
        def("rocket_launcher", "☄ Rocket Launcher", Rarity.UNCOMMON, 12,
                () -> List.of(rocketLauncher()));
        def("lava_gun", "❖ Lava Gun", Rarity.UNCOMMON, 10, () -> List.of(lavaGun()));
        def("zeus_staff", "⚡ Zeus Staff", Rarity.UNCOMMON, 10, () -> List.of(zeusStaff()));
        def("airstrike", "✈ Airstrike Beacon", Rarity.RARE, 8, () -> List.of(airstrikeBeacon()));
        def("tank_kit", "⚙ Tank Deployment Kit", Rarity.RARE, 6, () -> List.of(tankKit()));
        def("jet_kit", "✈ Fighter Jet Kit", Rarity.RARE, 6, () -> List.of(jetKit()));
        def("nuke", "☢ Tactical Nuke", Rarity.LEGENDARY, 3, () -> List.of(nuke()));

        // Reachable via /wmd weapon but never rolled.
        byId.put("cube", () -> List.of(cube()));
        byId.put("tank_cannon", () -> List.of(tankCannon()));
        byId.put("bomb_trigger", () -> List.of(bombTrigger()));

        if (table.isEmpty()) {
            plugin.getLogger().warning(
                    "Every weapon is disabled in config.yml — the cube has nothing to give!");
        }
    }

    private void def(String id, String label, Rarity rarity, int defaultWeight,
                     Supplier<List<ItemStack>> gift) {
        byId.put(id, gift); // always available to /wmd weapon, even when disabled
        if (!plugin.getConfig().getBoolean("weapons." + id + ".enabled", true)) {
            return;
        }
        int weight = Math.max(0,
                plugin.getConfig().getInt("weapons." + id + ".weight", defaultWeight));
        if (weight == 0) {
            return;
        }
        table.add(new WeaponDef(id, label, rarity, weight, gift));
    }

    public List<WeaponDef> table() {
        return table;
    }

    public Map<String, Supplier<List<ItemStack>>> byId() {
        return byId;
    }

    /**
     * Rolls a weapon this player is allowed to receive. Servers can revoke individual
     * items with the {@code wmd.weapon.<id>} permission. Returns null if the player may
     * receive nothing at all.
     */
    public WeaponDef roll(Player p) {
        List<WeaponDef> pool = new ArrayList<>();
        for (WeaponDef d : table) {
            if (p == null || p.hasPermission("wmd.weapon." + d.id())) {
                pool.add(d);
            }
        }
        if (pool.isEmpty()) {
            return null;
        }
        int total = pool.stream().mapToInt(WeaponDef::weight).sum();
        int pick = ThreadLocalRandom.current().nextInt(total);
        for (WeaponDef d : pool) {
            pick -= d.weight();
            if (pick < 0) {
                return d;
            }
        }
        return pool.get(pool.size() - 1);
    }

    // ------------------------------------------------------------------ items

    public ItemStack cube() {
        return base(Material.CRYING_OBSIDIAN, "cube",
                Component.text("☢ WEAPONS OF MASS DESTRUCTION ☢",
                        NamedTextColor.RED, TextDecoration.BOLD),
                List.of("Place it, power it with redstone,",
                        "then right-click for a mystery weapon.",
                        "Unlimited pulls. What could go wrong?"),
                null, true);
    }

    public ItemStack sword() {
        ItemStack s = base(Material.NETHERITE_SWORD, "sword",
                name("⚔ The Annihilator", Rarity.COMMON),
                List.of("Sharpness X. Fire Aspect. Looting V.", "Swing responsibly. Or don't."),
                Rarity.COMMON, false);
        ItemMeta m = s.getItemMeta();
        m.addEnchant(Enchantment.SHARPNESS, 10, true);
        m.addEnchant(Enchantment.FIRE_ASPECT, 2, true);
        m.addEnchant(Enchantment.LOOTING, 5, true);
        m.addEnchant(Enchantment.KNOCKBACK, 2, true);
        m.addEnchant(Enchantment.SWEEPING_EDGE, 5, true);
        m.addEnchant(Enchantment.UNBREAKING, 10, true);
        m.addEnchant(Enchantment.MENDING, 1, true);
        s.setItemMeta(m);
        return s;
    }

    public ItemStack pickaxe() {
        ItemStack s = base(Material.NETHERITE_PICKAXE, "pickaxe",
                name("⛏ World Eater", Rarity.COMMON),
                List.of("Efficiency X, Fortune V.", "Terrain is a suggestion."),
                Rarity.COMMON, false);
        ItemMeta m = s.getItemMeta();
        m.addEnchant(Enchantment.EFFICIENCY, 10, true);
        m.addEnchant(Enchantment.FORTUNE, 5, true);
        m.addEnchant(Enchantment.UNBREAKING, 10, true);
        m.addEnchant(Enchantment.MENDING, 1, true);
        s.setItemMeta(m);
        return s;
    }

    public ItemStack artilleryBow() {
        ItemStack s = base(Material.BOW, "artillery_bow",
                name("➹ Artillery Bow", Rarity.COMMON),
                List.of("Power X + Infinity.", "Every arrow lands like a mortar shell."),
                Rarity.COMMON, false);
        ItemMeta m = s.getItemMeta();
        m.addEnchant(Enchantment.POWER, 10, true);
        m.addEnchant(Enchantment.PUNCH, 3, true);
        m.addEnchant(Enchantment.FLAME, 1, true);
        m.addEnchant(Enchantment.INFINITY, 1, true);
        m.addEnchant(Enchantment.UNBREAKING, 10, true);
        s.setItemMeta(m);
        return s;
    }

    public ItemStack minigun() {
        return base(Material.BREEZE_ROD, "minigun",
                name("✦ Minigun", Rarity.UNCOMMON),
                List.of("Right-click: 6-round burst.", "Brrrrrt."),
                Rarity.UNCOMMON, true);
    }

    public ItemStack rocketLauncher() {
        return base(Material.BLAZE_ROD, "rocket_launcher",
                name("☄ Rocket Launcher", Rarity.UNCOMMON),
                List.of("Right-click: launch primed TNT", "wherever you're looking."),
                Rarity.UNCOMMON, true);
    }

    public ItemStack lavaGun() {
        return base(Material.BLAZE_POWDER, "lava_gun",
                name("❖ Lava Gun", Rarity.UNCOMMON),
                List.of("Right-click: fireball that sets", "the world on fire."),
                Rarity.UNCOMMON, true);
    }

    public ItemStack zeusStaff() {
        return base(Material.NETHER_STAR, "zeus_staff",
                name("⚡ Zeus Staff", Rarity.UNCOMMON),
                List.of("Right-click: smite whatever", "you're looking at. Thrice."),
                Rarity.UNCOMMON, true);
    }

    public ItemStack airstrikeBeacon() {
        return base(Material.RECOVERY_COMPASS, "airstrike",
                name("✈ Airstrike Beacon", Rarity.RARE),
                List.of("Right-click: paint a target.", "TNT rains from the sky 2.5s later."),
                Rarity.RARE, true);
    }

    public ItemStack tankKit() {
        return base(Material.MINECART, "tank_kit",
                name("⚙ Tank Deployment Kit", Rarity.RARE),
                List.of("Right-click the ground: deploys a", "drivable TANK that crushes trees.",
                        "Comes with a TNT cannon."),
                Rarity.RARE, true);
    }

    public ItemStack jetKit() {
        return base(Material.PHANTOM_MEMBRANE, "jet_kit",
                name("✈ Fighter Jet Kit", Rarity.RARE),
                List.of("Right-click the ground: deploys a", "flyable FIGHTER JET.",
                        "Comes with a bomb bay trigger."),
                Rarity.RARE, true);
    }

    public ItemStack nuke() {
        return base(Material.TNT, "nuke",
                name("☢ Tactical Nuke", Rarity.LEGENDARY),
                List.of("Right-click the ground to ARM.", "10 second countdown.", "RUN."),
                Rarity.LEGENDARY, true);
    }

    public ItemStack tankCannon() {
        return base(Material.COPPER_INGOT, "tank_cannon",
                name("⚙ Tank Cannon", Rarity.RARE),
                List.of("Right-click while riding the Tank", "to fire the main gun."),
                Rarity.RARE, true);
    }

    public ItemStack bombTrigger() {
        return base(Material.GUNPOWDER, "bomb_trigger",
                name("☄ Bomb Bay Trigger", Rarity.RARE),
                List.of("Right-click while flying the Jet", "(or elytra-gliding) to drop a bomb."),
                Rarity.RARE, true);
    }

    // ---------------------------------------------------------------- helpers

    private Component name(String text, Rarity rarity) {
        return Component.text(text, rarity.color, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false);
    }

    private ItemStack base(Material mat, String id, Component displayName,
                           List<String> lore, Rarity rarity, boolean glint) {
        ItemStack s = new ItemStack(mat);
        ItemMeta m = s.getItemMeta();
        m.displayName(displayName.decoration(TextDecoration.ITALIC, false));
        List<Component> loreComps = new ArrayList<>();
        for (String line : lore) {
            loreComps.add(Component.text(line, NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
        }
        if (rarity != null) {
            loreComps.add(Component.text(rarity.label, rarity.color, TextDecoration.BOLD)
                    .decoration(TextDecoration.ITALIC, false));
        }
        loreComps.add(Component.text("Weapons of Mass Destruction", TextColor.color(0x8B0000))
                .decoration(TextDecoration.ITALIC, true));
        m.lore(loreComps);
        if (glint) {
            m.setEnchantmentGlintOverride(true);
        }
        m.getPersistentDataContainer().set(plugin.keyItemId, PersistentDataType.STRING, id);
        s.setItemMeta(m);
        return s;
    }
}
