# Weapons of Mass Destruction

**A redstone-powered mystery cube that hands out gloriously unbalanced weapons. Forever.**

Place the cube, wire it to redstone, right-click it. You get a random weapon — an over-enchanted
netherite sword, a TNT rocket launcher, a drivable tank, a flyable fighter jet, or if you're very
lucky, a tactical nuke. Then you do it again. There is no limit.

This plugin is not balanced. That is the entire point. Every weapon can be tuned or switched off
in `config.yml`, so you decide how much chaos your server can survive.

---

## How it works

1. **Craft the cube** (recipe below) and place it.
2. **Power it with redstone** — a lever, a torch, a button, anything. (Optional; see config.)
3. **Right-click** for a random weapon, with a charge-up, a firework, and a rarity announcement.
4. Repeat forever. Rare and legendary pulls are broadcast to the server.

## Recipe

```
T O T      T = TNT
O D O      O = obsidian
T O T      D = block of diamond
```

The cube is crying obsidian — blast resistant enough to survive what comes out of it. It unlocks
in the recipe book automatically, and the recipe can be disabled in `config.yml`.

## The arsenal

| Weapon | Rarity | What it does |
|---|---|---|
| ⚔ The Annihilator | Common | Netherite sword: Sharpness X, Fire Aspect II, Looting V, Sweeping V |
| ⛏ World Eater | Common | Netherite pickaxe: Efficiency X, Fortune V |
| ➹ Artillery Bow | Common | Power X + Infinity; every arrow explodes on impact |
| ✦ Minigun | Uncommon | Right-click for a six-round burst of high-damage tracers |
| ☄ Rocket Launcher | Uncommon | Fires primed TNT wherever you're looking |
| ❖ Lava Gun | Uncommon | Incendiary fireballs |
| ⚡ Zeus Staff | Uncommon | Triple lightning strike on whatever you're aiming at |
| ✈ Airstrike Beacon | Rare | Paint a target; TNT rains from the sky moments later |
| ⚙ Tank Deployment Kit | Rare | A drivable armored tank that flattens trees, plus a TNT cannon |
| ✈ Fighter Jet Kit | Rare | A flyable jet with a bomb bay trigger |
| ☢ Tactical Nuke | Legendary | Arm it, ten-second countdown, then a very large crater |

The Fighter Jet is built on happy ghasts (Minecraft 1.21.6+). On older servers that weapon
degrades gracefully: the kit isn't consumed and the player is told why.

## Commands

| Command | Description |
|---|---|
| `/wmd give [player] [count]` | Hand out cubes |
| `/wmd weapon <id> [player]` | Give a specific weapon directly |
| `/wmd items` | List weapon ids, rarities and current drop odds |
| `/wmd reload` | Reload `config.yml` |

Alias: `/womd`.

## Permissions

| Node | Default | Description |
|---|---|---|
| `wmd.use` | everyone | Use a placed cube and fire its weapons |
| `wmd.weapon.<id>` | everyone | Receive a specific weapon — revoke to remove it per-group |
| `wmd.admin` | op | All `/wmd` subcommands |
| `wmd.bypass` | op | Skip land-claim checks for block damage |

Revoking `wmd.weapon.nuke` from a group removes the nuke from *their* rolls only; the odds
redistribute automatically.

## Land claims and protection

Every explosion in this plugin goes through Minecraft's own explosion events, so WorldGuard,
GriefPrevention, Towny and friends already see and can block them.

Beyond that:

- The **nuke** and the **airstrike** check the target area first and refuse to fire into
  protected land — the nuke isn't consumed if it's refused.
- The **tank's** tree-crushing is attributed to the driver and routed through block-break
  events, so a tank stops at a claim border instead of eating through it.

`protection.mode` in `config.yml` is `full`, `sample` (default), or `off`.

For a hard guarantee, `explosions.break-blocks: false` keeps every weapon looking and feeling the
same while never damaging terrain — useful for minigame and PvP servers. `explosions.power-scale`
shrinks or grows every blast at once.

## Configuration

`config.yml` is fully commented and live-reloadable with `/wmd reload`. Highlights:

- Enable/disable any weapon; tune its drop weight
- Nuke power, countdown length, and secondary blasts
- Global switches for terrain damage, fire, and blast size
- Per-weapon cooldowns, minigun burst/damage, airstrike bomb count, tank health and crush limit
- Redstone requirement, cube cooldown, rare-pull broadcasts

## Compatibility

- **Paper 1.21 and newer** (play-tested on 1.21, 1.21.1, 1.21.4, 1.21.11 and 26.2). Should work on Spigot but is untested there.
- Java 21+
- No dependencies.

The Fighter Jet requires 1.21.6+ and is disabled automatically below that.

## Building

```bash
mvn -DskipTests package
```

Produces `target/WeaponsOfMassDestruction-<version>.jar`. Requires JDK 21.

## Automated play test

`test/e2e` starts a throwaway Paper server on 127.0.0.1 and plays the plugin as a brand-new player:
craft and power the cube, pull weapons, fire them, drive the tank, restart, and check land claims and
the `explosions.*` switches. `node run.mjs --jar <plugin.jar> --paper <paper.jar> --java <java>` runs
one version; `matrix.sh` runs several.

## License

MIT — see [LICENSE](LICENSE).
