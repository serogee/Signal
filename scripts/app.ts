import { existsSync } from 'node:fs';
import { join } from 'node:path';
import { adbPath, androidSdk, GOOGLE_SERVICES, main, output, ROOT, run, step, Stopped } from './common.ts';

const ANDROID = join(ROOT, 'android');
const APP = 'io.github.serogee.signal';

function sdk(): string {
  const found = androidSdk();
  if (!found) throw new Stopped('The Android SDK is missing. Install Android Studio, or set ANDROID_HOME.');
  return found;
}

export function gradle(...tasks: string[]): void {
  const options = { cwd: ANDROID, env: { ...process.env, ANDROID_HOME: sdk() } };
  const args = [...tasks, '--console=plain'];
  // Windows starts a .bat file only through its own shell.
  if (process.platform === 'win32') run('cmd.exe', ['/c', '.\\gradlew.bat', ...args], options);
  else run('./gradlew', args, options);
}

/** npm run app:dev: builds the app as fast as a release, and opens it on the connected phone. */
function dev(): void {
  const adb = adbPath(sdk());
  const phones = (output(adb, ['devices']) ?? '').split('\n').filter((line) => /\tdevice\s*$/.test(line));
  if (phones.length === 0)
    throw new Stopped('No phone is connected. Turn on USB debugging, and accept the question on the phone.');
  if (phones.length > 1) throw new Stopped('More than one phone is connected. Leave only one.');
  if (!existsSync(GOOGLE_SERVICES))
    throw new Stopped('Save google-services.json in android/app first. See docs/SETUP.md');
  step('Build and install');
  gradle(':app:installPhone');
  // Android does this itself only later, while the phone is charging. Without it, the app still works.
  output(adb, ['shell', 'cmd', 'package', 'compile', '-m', 'speed', '-f', APP]);
  step('Open');
  run(adb, ['shell', 'am', 'start', '-n', `${APP}/.MainActivity`]);
}

const commands: Record<string, () => void> = {
  dev,
  /** npm run app:build: runs every check of the app, and builds the debug APK. */
  build: () => gradle(':app:verifyRoborazziDebug', ':app:lintDebug', ':app:assembleDebug'),
  /** npm run app:pictures: takes the screenshots again after a change that was approved. */
  pictures: () => gradle(':app:recordRoborazziDebug'),
};

if (import.meta.main) {
  await main(() => {
    const command = commands[process.argv[2] ?? ''];
    if (!command) throw new Stopped(`Use one of these: ${Object.keys(commands).join(', ')}`);
    command();
  });
}
