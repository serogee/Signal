import { spawn, spawnSync } from 'node:child_process';
import { existsSync, rmSync } from 'node:fs';
import { createConnection } from 'node:net';
import { join } from 'node:path';
import { setTimeout as wait } from 'node:timers/promises';
import { main, ROOT, run, SERVICE_ACCOUNT, step, Stopped } from './common.ts';

const SERVER = join(ROOT, 'server', 'src', 'main.ts');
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

/** Keeps the server running: it starts again 10 seconds after a crash, and ends when it was asked to stop. */
async function keep(): Promise<void> {
  for (;;) {
    const child = spawn(process.execPath, [SERVER, 'run'], { cwd: ROOT, stdio: 'inherit' });
    const code = await new Promise((done) => child.on('exit', done));
    if (code === 0) return;
    await wait(10_000);
  }
}

function shortcutPath(): string {
  if (process.platform !== 'win32') throw new Stopped('This command is only for Windows.');
  return join(process.env.APPDATA!, 'Microsoft/Windows/Start Menu/Programs/Startup', 'V-Signal server.lnk');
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

/** npm run server:install: starts the server now, and whenever this person signs in to Windows. */
function install(): void {
  const shortcut = shortcutPath();
  if (!existsSync(SERVICE_ACCOUNT)) throw new Stopped('Set up Firebase first. See docs/SETUP.md');
  step('Start with Windows');
  // conhost --headless runs it without a window.
  powershell(
    `$s = (New-Object -ComObject WScript.Shell).CreateShortcut($env:LINK); $s.TargetPath = 'conhost.exe'; ` +
      `$s.Arguments = $env:RUN; $s.WorkingDirectory = $env:FOLDER; $s.Description = 'V-Signal server'; $s.Save()`,
    {
      LINK: shortcut,
      RUN: `--headless "${process.execPath}" "${join(ROOT, 'scripts', 'server.ts')}" keep`,
      FOLDER: ROOT,
    },
  );
  console.log('The server starts when you sign in to Windows.');
  step('Start now');
  powershell('Start-Process -FilePath $env:LINK', { LINK: shortcut });
  console.log('It runs in the background. Its log is in .local/logs');
  console.log('To stop it: npm run server:stop. To undo this: npm run server:install -- --remove');
}

function remove(): void {
  const shortcut = shortcutPath();
  rmSync(shortcut, { force: true });
  console.log('The server does not start with Windows any more.');
  run(process.execPath, [SERVER, 'stop']);
}

await main(async () => {
  const [command, option] = process.argv.slice(2);
  if (command === 'dev') await dev();
  else if (command === 'keep') await keep();
  else if (command === 'install') option === '--remove' ? remove() : install();
  else throw new Stopped('Use one of: dev, keep, install');
});
