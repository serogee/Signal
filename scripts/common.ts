import { spawnSync, type SpawnSyncOptions } from 'node:child_process';
import { existsSync, mkdirSync, writeFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { join, resolve } from 'node:path';

export const ROOT = resolve(import.meta.dirname, '..');
export const LOCAL = join(ROOT, '.local');
export const SERVICE_ACCOUNT = join(LOCAL, 'keys', 'service-account.json');
export const GOOGLE_SERVICES = join(ROOT, 'android', 'app', 'google-services.json');

const isWindows = process.platform === 'win32';

/** A problem that the user can fix. It is printed as one line, without a stack trace. */
export class Stopped extends Error {}

export const step = (title: string): void => console.log(`\n== ${title}`);

/** Runs a script and ends every failure with one clear line. */
export async function main(script: () => void | Promise<void>): Promise<void> {
  try {
    await script();
  } catch (error) {
    if (!(error instanceof Stopped)) console.error(error);
    console.error(`\nStopped: ${error instanceof Error ? error.message : error}`);
    process.exitCode = 1;
    // Node on Windows can crash when it is told to stop at once. This only waits when something still runs.
    setTimeout(() => process.exit(), 200).unref();
  }
}

/** Runs a command in the terminal, and stops when it fails. */
export function run(command: string, args: string[], options: SpawnSyncOptions = {}): void {
  const result = spawnSync(command, args, { cwd: ROOT, stdio: 'inherit', ...options });
  if (result.error) throw new Stopped(`${command} could not start: ${result.error.message}`);
  if (result.status !== 0) throw new Stopped(`${command} ${args[0] ?? ''} failed.`);
}

/** Runs a tool from node_modules with this Node, which works the same on Windows and Linux. */
export const runTool = (entry: string, args: string[], options: SpawnSyncOptions = {}): void =>
  run(process.execPath, [join(ROOT, 'node_modules', entry), ...args], options);

/** Returns what a command prints, or null when it is missing or fails. */
export function output(command: string, args: string[]): string | null {
  const result = spawnSync(command, args, { cwd: ROOT, encoding: 'utf8' });
  return result.status === 0 ? `${result.stdout}${result.stderr}`.trim() : null;
}

/** Finds the Android SDK from ANDROID_HOME, or where Android Studio puts it. */
export function androidSdk(): string | null {
  const places = [
    process.env.ANDROID_HOME,
    process.env.ANDROID_SDK_ROOT,
    process.env.LOCALAPPDATA && join(process.env.LOCALAPPDATA, 'Android', 'Sdk'),
    join(homedir(), 'Android', 'Sdk'),
    join(homedir(), 'Library', 'Android', 'sdk'),
  ];
  return places.find((place) => place && existsSync(join(place, 'platforms'))) ?? null;
}

export const adbPath = (sdk: string): string => join(sdk, 'platform-tools', isWindows ? 'adb.exe' : 'adb');

const LOCAL_README = `# .local

Private and throwaway files for this computer. Git ignores everything in this folder.

| Folder      | Contents                                                   |
| ----------- | ---------------------------------------------------------- |
| \`keys/\`     | \`service-account.json\` from Firebase. Never share or paste |
| \`logs/\`     | Server logs                                                |
| \`emulator/\` | Saved data of the local Firebase emulators                 |
| \`notes/\`    | Anything else that should stay out of Git                  |
`;

/** Makes the private folder that a new clone does not have. */
export function makeLocalFolder(): void {
  for (const folder of ['keys', 'logs', 'emulator', 'notes']) {
    mkdirSync(join(LOCAL, folder), { recursive: true });
  }
  const readme = join(LOCAL, 'README.md');
  if (!existsSync(readme)) writeFileSync(readme, LOCAL_README);
}
