// End-to-end regression suite: plays Weapons of Mass Destruction as a new, non-op survival player.
// usage: node run.mjs --jar <WMD.jar> --paper <paper.jar> [--java java] [--client 1.21.4] [--port 25701]
//        [--extra viaversion.jar,viabackwards.jar] [--guard TestGuard.jar] [--only regex] [--keep]
import { parseArgs } from 'node:util';
import fs from 'node:fs';
import path from 'node:path';
import { Vec3 } from 'vec3';
import { PaperServer, join, sleep, until, countItem, dig } from './harness.mjs';

const { values: o } = parseArgs({ options: {
  jar: { type: 'string' }, paper: { type: 'string' }, java: { type: 'string', default: 'java' },
  client: { type: 'string' }, port: { type: 'string', default: '25701' }, extra: { type: 'string', default: '' },
  guard: { type: 'string' }, only: { type: 'string', default: '' }, keep: { type: 'boolean', default: false },
} });
const plugins = [o.jar, ...o.extra.split(',').filter(Boolean), ...(o.guard ? [o.guard] : [])];
const server = new PaperServer({ java: o.java, paper: o.paper, plugins, port: Number(o.port) });
const results = [];
let bot;
const NAME = 'NewKid', Y = -60;
const at = (x, z, y = Y) => new Vec3(x, y, z);
const eq = (got, want, what) => { if (got !== want) throw new Error(`${what}: expected ${want}, got ${got}`); };

async function check(name, fn) {
  if (o.only && !new RegExp(o.only).test(name)) return;
  try { const note = await fn(); results.push(true); console.log(`PASS  ${name}${note ? '  (' + note + ')' : ''}`); }
  catch (e) {
    results.push(false); console.log(`FAIL  ${name}\n      ${e.message.split('\n')[0]}`);
    if (bot?.dropped) { console.log('      client dropped: ' + server.log.filter(l => /lost connection|kicked/i.test(l)).at(-1)); bot = await join(server, NAME, o.client); }
  }
}
const goto = async (x, z, yaw = 0, pitch = 0, y = Y) => {
  server.cmd(`tp ${NAME} ${x}.5 ${y} ${z}.5 ${yaw} ${pitch}`);
  await until(() => bot.entity.position.distanceTo(new Vec3(x + 0.5, y, z + 0.5)) < 0.8, 'teleport');
  await sleep(500);
};
const clear = async () => { server.cmd(`clear ${NAME}`); await until(() => !bot.inventory.items().length, 'empty inventory'); };
const give = async (item, n) => { server.cmd(`give ${NAME} minecraft:${item} ${n}`); await until(() => countItem(bot, item) >= n, `${n} ${item}`); };
const heal = () => server.cmd(`effect give ${NAME} minecraft:resistance infinite 255 true`);
const weapon = async (id, item) => {
  await clear(); server.cmd(`wmd weapon ${id} ${NAME}`);
  const it = await until(() => bot.inventory.items().find(i => i.name === item), `${id} item`);
  await bot.equip(it, 'hand'); await sleep(300);
};
const set = (x, y, z, b) => server.cmd(`setblock ${x} ${y} ${z} minecraft:${b}`);
/** Number of `name` blocks in a box, as the client sees them. */
const countBlocks = (x1, y1, z1, x2, y2, z2, name) => {
  let n = 0;
  for (let x = x1; x <= x2; x++) for (let y = y1; y <= y2; y++) for (let z = z1; z <= z2; z++) if (bot.blockAt(new Vec3(x, y, z))?.name === name) n++;
  return n;
};
/** A dirt wall 12 blocks south (+z) of the shooter; returns how many blocks a shot removed. */
const wall = async (x, z) => {
  server.cmd(`fill ${x - 6} ${Y} ${z} ${x + 6} ${Y + 6} ${z + 2} minecraft:dirt`);
  await until(() => countBlocks(x - 6, Y, z, x + 6, Y + 6, z + 2, 'dirt') === 273, 'wall built', 8000);
};
const holes = (x, z) => 273 - countBlocks(x - 6, Y, z, x + 6, Y + 6, z + 2, 'dirt');
const entities = async type => {
  const m = await server.ask(`execute if entity @e[type=minecraft:${type}]`, /Test passed(?:, count: (\d+))?|Test failed/).catch(() => null);
  return m && !/failed/.test(m[0]) ? Number(m[1] ?? 1) : 0;
};
const setConfig = async edits => {
  const f = path.join(server.dir, 'plugins', 'WeaponsOfMassDestruction', 'config.yml');
  let s = fs.readFileSync(f, 'utf8');
  for (const [re, to] of edits) { if (!re.test(s)) throw new Error('config key missing ' + re); s = s.replace(re, to); }
  fs.writeFileSync(f, s);
  await server.ask('wmd reload', /Config reloaded/);
};
const breakBlocks = v => setConfig([[/break-blocks: (true|false)/, 'break-blocks: ' + v]]);

try {
  await server.start();
  for (const g of ['doDaylightCycle false', 'advance_time false', 'spawnRadius 0', 'respawn_radius 0', 'doFireTick false', 'fire_spread_radius_around_player 0', 'keepInventory true', 'keep_inventory true', 'sendCommandFeedback true']) server.cmd('gamerule ' + g);
  server.cmd(`setworldspawn 0 ${Y} 0`); server.cmd('forceload add -32 -32 130 120'); server.cmd('time set 1000');
  await sleep(3000);
  console.log(`# ${server.log.find(l => /This server is running Paper/.test(l))?.replace(/.*running /, '')}\n# ${plugins.map(p => p.replace(/.*[\\/]/, '')).join(', ')}\n# client ${o.client ?? 'auto'}`);
  const jet = server.log.some(l => /Fighter jet available: true/.test(l));
  await check('plugin enables with all 11 weapons and no warnings', async () => {
    if (!server.log.some(l => /WMD cube online .* 11 weapons enabled/.test(l))) throw new Error('no enable line');
    const w = server.log.find(l => /WeaponsOfMassDestruction\].*(WARN|requires data|changed on this server)/.test(l)); if (w) throw new Error(w);
    return 'fighter jet ' + (jet ? 'available' : 'unavailable');
  });
  bot = await join(server, NAME, o.client); heal();

  await check('craft the cube at a crafting table', async () => {
    set(2, Y, 0, 'crafting_table'); await goto(0, 0);
    await give('tnt', 4); await give('obsidian', 4); await give('diamond_block', 1);
    const w = await bot.openBlock(bot.blockAt(at(2, 0)));
    for (const [item, slots] of [['tnt', [1, 3, 7, 9]], ['obsidian', [2, 4, 6, 8]], ['diamond_block', [5]]]) {
      const src = w.slots.findIndex((s, i) => i >= w.inventoryStart && s?.name === item);
      await bot.clickWindow(src, 0, 0); for (const s of slots) await bot.clickWindow(s, 1, 0);
      if (w.selectedItem) await bot.clickWindow(src, 0, 0);
    }
    await until(() => w.slots[0]?.name === 'crying_obsidian', 'cube in the result slot', 5000);
    await bot.clickWindow(0, 0, 1); await sleep(300); bot.closeWindow(w);
    await until(() => countItem(bot, 'crying_obsidian') === 1, 'cube in inventory');
  });
  await check('place it; an unpowered cube gives nothing', async () => {
    await goto(3, 4);
    await bot.equip(bot.inventory.items().find(i => i.name === 'crying_obsidian'), 'hand');
    await bot.placeBlock(bot.blockAt(at(5, 4, Y - 1)), new Vec3(0, 1, 0)); await sleep(500);
    await bot.unequip('hand'); await clear();
    await bot.activateBlock(bot.blockAt(at(5, 4))); await sleep(1500);
    eq(bot.inventory.items().length, 0, 'items');
  });
  const pulls = new Map();
  await check('a powered cube gives a weapon every pull (12 pulls)', async () => {
    set(6, Y, 4, 'redstone_block'); await sleep(500);
    for (let i = 0; i < 12; i++) {
      await clear(); await bot.activateBlock(bot.blockAt(at(5, 4)));
      const it = await until(() => bot.inventory.items()[0], `pull ${i + 1}`, 4000);
      pulls.set(it.name, (pulls.get(it.name) ?? 0) + 1); await sleep(2700);
    }
    return [...pulls].map(([k, v]) => `${k} ${v}`).join(', ');
  });
  await check('clicking too fast does not give a second weapon', async () => {
    await clear();
    for (let i = 0; i < 4; i++) { await bot.activateBlock(bot.blockAt(at(5, 4))); await sleep(200); }
    await sleep(1500);
    const n = bot.inventory.items().filter(i => i.name !== 'arrow').length; eq(n, 1, 'weapons');
  });
  await check('cube still works after a server restart', async () => {
    bot.quit(); await server.stop(); await server.start(); await sleep(1500);
    bot = await join(server, NAME, o.client); heal(); await goto(3, 4); await clear();
    await bot.activateBlock(bot.blockAt(at(5, 4)));
    await until(() => bot.inventory.items()[0], 'a weapon after restart', 4000);
  });
  await check('breaking the cube gives the cube back', async () => {
    await clear(); await give('netherite_pickaxe', 1);
    await bot.equip(bot.inventory.items()[0], 'hand');
    await dig(bot, at(5, 4)); await sleep(500);
    server.cmd(`tp @e[type=minecraft:item,x=5,y=${Y},z=4,distance=..8] ${NAME}`);
    await until(() => countItem(bot, 'crying_obsidian') === 1, 'cube back', 6000);
  });
  await check('non-op cannot use admin commands', async () => {
    await clear(); bot.chat(`/wmd weapon nuke ${NAME}`); await sleep(1200);
    eq(bot.inventory.items().length, 0, 'items gained');
  });

  // Each weapon as a player fires it: look south at the wall and right-click.
  const shots = [['rocket_launcher', 'blaze_rod', 4500], ['lava_gun', 'blaze_powder', 2500], ['airstrike', 'recovery_compass', 8000]];
  for (const [id, item, wait] of shots) await check(`${id} fires and damages terrain`, async () => {
    await wall(40, 12); await goto(40, 0, 0, id === 'airstrike' ? 8 : 0); await weapon(id, item);
    bot.activateItem(); await sleep(wait);
    if (!holes(40, 12)) throw new Error('wall untouched');
  });
  await check('artillery bow arrows explode', async () => {
    await wall(40, 12); await goto(40, 0, 0, -3); await weapon('bow', 'bow');
    bot.activateItem(); await sleep(1300); bot.deactivateItem(); await sleep(2500);
    if (!holes(40, 12)) throw new Error('wall untouched');
  });
  await check('minigun hurts a target but not terrain', async () => {
    await wall(40, 12); await goto(40, 0); await weapon('minigun', 'breeze_rod');
    server.cmd(`summon minecraft:iron_golem 40.5 ${Y} 6.5 {NoAI:1b,Tags:["dummy"]}`); await sleep(800);
    bot.activateItem(); await sleep(2500);
    const hp = Number((await server.ask('data get entity @e[tag=dummy,limit=1] Health', /data: ([\d.]+)f/).catch(() => [0, 0]))[1]);
    server.cmd('kill @e[tag=dummy]');
    if (hp >= 100) throw new Error('golem unhurt'); eq(holes(40, 12), 0, 'wall damage');
    return `iron golem at ${hp}/100`;
  });
  await check('zeus staff strikes lightning', async () => {
    await wall(40, 12); await goto(40, 0); await weapon('zeus_staff', 'nether_star');
    server.cmd(`summon minecraft:creeper 40.5 ${Y} 11.5 {NoAI:1b,Tags:["rod"]}`); await sleep(600);
    bot.activateItem(); await sleep(1800);
    await server.ask('data get entity @e[tag=rod,limit=1] powered', /data: 1b|No entity/); server.cmd('kill @e[tag=rod]');
  });
  await check('tank deploys, can be boarded and its cannon fires', async () => {
    await wall(40, 24); await goto(40, 6, 0, 60); await weapon('tank_kit', 'minecart');
    await bot.activateBlock(bot.blockAt(at(40, 8, Y - 1)));
    await until(() => countItem(bot, 'copper_ingot') === 1, 'tank cannon', 4000); eq(countItem(bot, 'minecart'), 0, 'kit left');
    const camel = await until(() => Object.values(bot.entities).find(e => e.name === 'camel'), 'tank entity');
    await bot.equip(bot.inventory.items().find(i => i.name === 'copper_ingot'), 'hand');
    server.cmd(`ride ${NAME} mount @e[type=minecraft:camel,limit=1]`); await sleep(1000);
    await bot.look(Math.PI, 0.1, true); await sleep(300);
    const riding = !!bot.vehicle;
    bot.activateItem(); await sleep(350);
    const fired = await server.ask('execute if entity @e[type=minecraft:tnt]', /Test (passed|failed)/);
    await sleep(3500);
    server.cmd(`ride ${NAME} dismount`); server.cmd('kill @e[type=minecraft:camel]'); await sleep(500);
    if (fired[1] !== 'passed') throw new Error(`cannon did not fire (riding: ${riding}; ${bot.chatLog.slice(-2).join(' | ')})`);
  });
  await check('fighter jet kit works, or is refused without being used up on old versions', async () => {
    await goto(40, 0, 0, 60); await weapon('jet_kit', 'phantom_membrane');
    await bot.activateBlock(bot.blockAt(at(40, 2, Y - 1))); await sleep(1500);
    if (!jet) { eq(countItem(bot, 'phantom_membrane'), 1, 'kit kept'); return 'refused politely'; }
    eq(countItem(bot, 'gunpowder'), 1, 'bomb trigger');
    const n = await entities('happy_ghast'); server.cmd('kill @e[type=minecraft:happy_ghast]'); eq(n, 1, 'jets'); return 'deployed';
  });
  await check('nuke counts down, then leaves a crater', async () => {
    await goto(90, 90, 0, 60); await weapon('nuke', 'tnt');
    const g = bot.blockAt(at(90, 92, Y - 1)); await bot.activateBlock(g); await sleep(700);
    eq(countItem(bot, 'tnt'), 0, 'nukes left'); eq(bot.blockAt(at(90, 92, Y - 1)).name, 'grass_block', 'ground before the blast');
    await goto(60, 90); await sleep(13000); await goto(80, 90, 0, 0, Y + 2); server.cmd(`tp ${NAME} 78 ${Y + 2} 90`); await sleep(1000);
    if (bot.blockAt(at(90, 92, Y - 1))?.name === 'grass_block') throw new Error('no crater');
  });
  await check('a nuke held in the off hand cannot be placed and wasted as plain TNT', async () => {
    server.cmd(`fill 55 ${Y - 1} 85 65 ${Y - 1} 95 minecraft:grass_block`); await goto(60, 88, 0, 60); await weapon('nuke', 'tnt');
    await bot.equip(bot.inventory.items().find(i => i.name === 'tnt'), 'off-hand'); await sleep(400);
    await bot._client.write('block_place', { location: new Vec3(60, Y - 1, 90), direction: 1, hand: 1, cursorX: 0.5, cursorY: 1, cursorZ: 0.5, insideBlock: false, sequence: 900, worldBorderHit: false });
    await sleep(1200); const b = bot.blockAt(at(60, 90)).name; set(60, Y, 90, 'air'); eq(b, 'air', 'block where the nuke was clicked');
  });

  for (const [id, item, wait] of shots) await check(`break-blocks: false protects terrain from the ${id}`, async () => {
    await breakBlocks(false);
    try {
      await wall(40, 12); await goto(40, 0, 0, id === 'airstrike' ? 8 : 0); await weapon(id, item);
      const ground = countBlocks(34, Y - 1, 2, 46, Y - 1, 11, 'grass_block'); bot.activateItem(); await sleep(wait);
      eq(holes(40, 12) + ground - countBlocks(34, Y - 1, 2, 46, Y - 1, 11, 'grass_block'), 0, 'blocks destroyed');
    } finally { await breakBlocks(true); }
  });
  await check('explosions.fire: false stops the zeus staff from starting fires', async () => {
    await setConfig([[/fire: (true|false)/, 'fire: false']]);
    try {
      await wall(40, 12); await goto(40, 0); await weapon('zeus_staff', 'nether_star');
      let fire = 0;
      for (let i = 0; i < 4; i++) { bot.activateItem(); await sleep(2300); fire += countBlocks(33, Y, 5, 47, Y + 7, 20, 'fire'); }
      eq(fire, 0, 'fire blocks');
    } finally { await setConfig([[/fire: (true|false)/, 'fire: true']]); server.cmd(`fill 33 ${Y} 5 47 ${Y + 8} 20 minecraft:air`); }
  });
  if (o.guard) await check('claimed land refuses the nuke and does not use it up', async () => {
    await goto(105, 60, 0, 60); await weapon('nuke', 'tnt');
    await bot.activateBlock(bot.blockAt(at(105, 62, Y - 1))); await sleep(1200);
    eq(countItem(bot, 'tnt'), 1, 'nukes kept'); if (bot.blockAt(at(105, 62)).name !== 'air') throw new Error('nuke placed');
  });
  await check('no plugin errors in the server log', async () => {
    const i = server.log.findIndex(l => /(Exception|Error).*|Could not pass event/.test(l) && /wmd|WeaponsOfMass|NoSuch|Incompatible/i.test(l));
    if (i >= 0) throw new Error(server.log[i]);
  });
} catch (e) { results.push(false); console.log('ABORTED ' + e.stack); }
finally { bot?.quit(); await server.stop(); if (o.keep) console.log('kept ' + server.dir); else server.destroy(); }
const failed = results.filter(r => !r).length;
console.log(`\n${results.length - failed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
