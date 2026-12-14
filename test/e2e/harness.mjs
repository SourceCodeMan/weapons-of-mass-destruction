// Disposable Paper server + real client bots. Never points at an existing server directory.
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import mineflayer from 'mineflayer';

export const sleep = ms => new Promise(r => setTimeout(r, ms));

export async function until(fn, what, ms = 15000, step = 150) {
  const end = Date.now() + ms;
  let last;
  while (Date.now() < end) {
    last = await fn();
    if (last) return last;
    await sleep(step);
  }
  throw new Error(`timed out waiting for ${what}`);
}

export class PaperServer {
  constructor({ java, paper, plugins, port }) {
    Object.assign(this, { java, paper, plugins, port });
    this.dir = fs.mkdtempSync(path.join(os.tmpdir(), 'paper-e2e-'));
    this.log = [];
    fs.mkdirSync(path.join(this.dir, 'plugins'));
    fs.copyFileSync(paper, path.join(this.dir, 'paper.jar'));
    for (const p of plugins) fs.copyFileSync(p, path.join(this.dir, 'plugins', path.basename(p)));
    fs.writeFileSync(path.join(this.dir, 'eula.txt'), 'eula=true\n');
    fs.writeFileSync(path.join(this.dir, 'server.properties'), [
      'server-ip=127.0.0.1', `server-port=${port}`, 'online-mode=false', 'level-type=minecraft\\:flat',
      'generate-structures=false', 'spawn-protection=0', 'gamemode=survival', 'difficulty=peaceful',
      'spawn-monsters=false', 'spawn-animals=false', 'view-distance=4', 'simulation-distance=4',
      'enforce-secure-profile=false', 'enable-rcon=false', 'enable-query=false', 'max-players=5',
    ].join('\n') + '\n');
  }

  async start() {
    const from = this.log.length;
    this.proc = spawn(this.java, ['-Xms1G', '-Xmx2G', '-jar', 'paper.jar', '--nogui'], { cwd: this.dir });
    this.exited = new Promise(r => this.proc.once('exit', r));
    let buf = '';
    const take = d => {
      buf += d;
      const lines = buf.split(/\r?\n/);
      buf = lines.pop();
      this.log.push(...lines);
    };
    this.proc.stdout.on('data', take);
    this.proc.stderr.on('data', take);
    await until(() => {
      if (this.proc.exitCode !== null) throw new Error('server exited early:\n' + this.log.slice(-30).join('\n'));
      return this.log.slice(from).some(l => /Done \(/.test(l));
    }, 'server start', 300000, 500);
  }

  cmd(line) { this.proc.stdin.write(line + '\n'); }

  async ask(line, re, ms = 8000) {
    const from = this.log.length;
    this.cmd(line);
    return until(() => this.log.slice(from).map(l => l.match(re)).find(Boolean), `"${line}" -> ${re}`, ms);
  }

  async stop() {
    if (!this.proc || this.proc.exitCode !== null) return;
    const proc = this.proc;               // the timer must never hit a restarted server
    const stuck = setTimeout(() => proc.kill(), 60000);
    this.cmd('stop');
    await this.exited;
    clearTimeout(stuck);
  }

  problems() {
    return this.log.filter(l => /(ERROR|SEVERE)\]|Exception|Could not (load|pass)/.test(l));
  }

  destroy() { fs.rmSync(this.dir, { recursive: true, force: true, maxRetries: 10, retryDelay: 500 }); }
}

export async function join(server, username, version) {
  const bot = mineflayer.createBot({ host: '127.0.0.1', port: server.port, username, auth: 'offline', version, hideErrors: true });
  bot.chatLog = [];
  bot.on('messagestr', m => bot.chatLog.push(m));
  bot.on('error', e => bot.chatLog.push('CLIENT ERROR ' + e.message));
  bot.on('end', () => { bot.dropped = true; });
  bot.on('kicked', r => bot.chatLog.push('KICKED ' + JSON.stringify(r)));
  await new Promise((ok, bad) => {
    bot.once('spawn', ok);
    bot.once('end', r => bad(new Error('disconnected before spawn: ' + r + ' ' + bot.chatLog.join(' | '))));
    setTimeout(() => bad(new Error('no spawn in 60s ' + bot.chatLog.join(' | '))), 60000).unref();
  });
  await until(() => bot.blockAt(bot.entity.position.offset(0, -1, 0))?.name?.match(/grass|dirt/), 'terrain under the player', 20000);
  await sleep(2500);
  return bot;
}

export async function say(bot, command, re, ms = 6000) {
  const from = bot.chatLog.length;
  bot.chat(command);
  return until(() => bot.chatLog.slice(from).map(l => l.match(re)).find(Boolean), `${command} -> ${re}`, ms);
}

export const countItem = (bot, name) =>
  bot.inventory.items().filter(i => i.name === name).reduce((n, i) => n + i.count, 0);

// On a busy machine the server can reject a dig that finished a tick early, and mineflayer then waits forever.
export async function dig(bot, pos, tries = 3) {
  for (let i = 0; i < tries; i++) {
    const b = bot.blockAt(pos);
    if (!b || b.name === 'air') return;
    const done = bot.dig(b, true).then(() => true, () => false);
    if (await Promise.race([done, sleep(bot.digTime(b) + 5000).then(() => false)])) return;
    try { bot.stopDigging(); } catch { /* not digging */ }
    await sleep(500);
  }
  throw new Error('could not break ' + pos);
}
