import { spawn, spawnSync } from 'node:child_process';
import { existsSync, rmSync } from 'node:fs';
import { createConnection } from 'node:net';
import { join } from 'node:path';
import { setTimeout as wait } from 'node:timers/promises';
import { isRunning } from '../server/src/run/single.ts';
import { main, ROOT, run, SERVICE_ACCOUNT, step, Stopped } from './common.ts';

const SERVER = join(ROOT, 'server', 'src', 'main.ts');
const SELF = join(ROOT, 'scripts', 'server.ts');
const FIRESTORE = { host: '127.0.0.1', port: 8390 };

/** npm run server:dev: uses the local emulators, and starts again after each change of the code. */
async function dev(): Promise<void> {
  const reached = await new Promise((done) => {
    const socket = createConnection(FIRESTORE, () => done(true));
    socket.on('error', () => done(false));
    socket.unref();
  });
  if (!reached)
    throw new Stopped('Start the emulators first in another terminal: npm run firebase:emulators');
  run(process.execPath, ['--watch', SERVER, 'run'], {
    env: { ...process.env, FIRESTORE_EMULATOR_HOST: `${FIRESTORE.host}:${FIRESTORE.port}` },
  });
}

/**
 * Keeps the server running: restarts 10 seconds after an unexpected crash, and exits cleanly when stopped via
 * Ctrl+C or npm run server:stop.
 */
async function keep(): Promise<void> {
  let stopping = false;
  const onStop = () => {
    stopping = true;
  };
  process.on('SIGINT', onStop);
  process.on('SIGTERM', onStop);
  process.on('SIGHUP', onStop);
  try {
    for (;;) {
      const child = spawn(process.execPath, [SERVER, 'run'], { cwd: ROOT, stdio: 'inherit' });
      const { code, signal } = await new Promise<{ code: number | null; signal: NodeJS.Signals | null }>(
        (done) => child.on('exit', (exitCode, exitSignal) => done({ code: exitCode, signal: exitSignal })),
      );
      if (stopping || code === 0 || signal === 'SIGINT' || signal === 'SIGTERM' || signal === 'SIGHUP') {
        return;
      }
      await wait(10_000);
    }
  } finally {
    process.off('SIGINT', onStop);
    process.off('SIGTERM', onStop);
    process.off('SIGHUP', onStop);
  }
}

function shortcutPath(): string {
  if (process.platform !== 'win32') throw new Stopped('This command is only for Windows.');
  return join(process.env.APPDATA!, 'Microsoft/Windows/Start Menu/Programs/Startup', 'V-Signal server.lnk');
}

function findWindowsTerminal(): string | null {
  const result = spawnSync('where.exe', ['wt.exe'], { encoding: 'utf8' });
  if (result.status !== 0) return null;
  const first = result.stdout
    .split(/\r?\n/)
    .map((line) => line.trim())
    .find(Boolean);
  return first ?? null;
}

/** Runs PowerShell with values in the environment, so that no path has to be quoted. */
function powershell(script: string, values: Record<string, string>): void {
  const args = ['-NoProfile', '-NonInteractive', '-Command', `$ErrorActionPreference = 'Stop'; ${script}`];
  const { status, stderr } = spawnSync('powershell.exe', args, {
    env: { ...process.env, ...values },
    encoding: 'utf8',
  });
  if (status !== 0) throw new Stopped(`Windows refused: ${stderr.trim().split('\n')[0]}`);
}

function writeShortcut(shortcut: string): void {
  const wt = findWindowsTerminal();
  const target = wt ?? process.execPath;
  const args = wt
    ? `-w 0 new-tab --title "V-Signal Server" --suppressApplicationTitle -d "${ROOT}" -- "${process.execPath}" "${SELF}" keep`
    : `"${SELF}" keep`;
  powershell(
    `$s = (New-Object -ComObject WScript.Shell).CreateShortcut($env:LINK); $s.TargetPath = $env:TARGET; ` +
      `$s.Arguments = $env:RUN; $s.WorkingDirectory = $env:FOLDER; $s.Description = 'V-Signal server'; $s.Save()`,
    { LINK: shortcut, TARGET: target, RUN: args, FOLDER: ROOT },
  );
}

/** Enables Windows sign-in autostart (visible terminal) and opens the terminal if not already running. */
async function enableAutostart(): Promise<void> {
  const shortcut = shortcutPath();
  if (!existsSync(SERVICE_ACCOUNT)) throw new Stopped('Set up Firebase first. See docs/SETUP.md');
  step('Start with Windows');
  writeShortcut(shortcut);
  console.log('Autostart is ON. A visible V-Signal Server terminal opens when you sign in to Windows.');
  if (await isRunning()) {
    console.log('The server is already running.');
  } else {
    step('Start now');
    powershell('Start-Process -FilePath $env:LINK', { LINK: shortcut });
    console.log('Opened the V-Signal Server terminal. Logs are saved in .local/logs');
  }
  console.log('Press Ctrl+C in the terminal to stop the server, or run npm run server:autostart to toggle.');
}

/** Disables Windows sign-in autostart and stops any running server instance. */
function disableAutostart(): void {
  const shortcut = shortcutPath();
  rmSync(shortcut, { force: true });
  console.log('Autostart is OFF. The server will not start with Windows.');
  run(process.execPath, [SERVER, 'stop']);
}

async function printStatus(): Promise<void> {
  const shortcut = shortcutPath();
  const enabled = existsSync(shortcut);
  const running = await isRunning();
  console.log(`Autostart on Windows sign-in: ${enabled ? 'ON' : 'OFF'}`);
  console.log(`Server process: ${running ? 'RUNNING' : 'STOPPED'}`);
}

/**
 * npm run server:autostart [-- --on | --off | --status]
 * Smart toggle:
 * - Autostart OFF -> turns autostart ON and opens the server terminal (if not running).
 * - Autostart ON + server STOPPED (for example after Ctrl+C) -> keeps autostart ON and re-opens the terminal.
 * - Autostart ON + server RUNNING -> turns autostart OFF and stops the server.
 */
async function autostart(option?: string): Promise<void> {
  if (option === '--status') return printStatus();
  if (option === '--on') return enableAutostart();
  if (option === '--off') return disableAutostart();
  if (option !== undefined) throw new Stopped(`Unknown option: ${option}. Use --on, --off, or --status.`);

  const enabled = existsSync(shortcutPath());
  const running = await isRunning();
  if (enabled && running) {
    disableAutostart();
  } else {
    await enableAutostart();
  }
}

await main(async () => {
  const [command, option] = process.argv.slice(2);
  if (command === 'dev') await dev();
  else if (command === 'keep') await keep();
  else if (command === 'install') option === '--remove' ? disableAutostart() : await enableAutostart();
  else if (command === 'autostart') await autostart(option);
  else throw new Stopped('Use one of: dev, keep, install, autostart');
});
