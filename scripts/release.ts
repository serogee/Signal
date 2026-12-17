import { spawnSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import {
  appendFileSync,
  copyFileSync,
  existsSync,
  mkdirSync,
  readFileSync,
  statSync,
  writeFileSync,
} from 'node:fs';
import { homedir } from 'node:os';
import { delimiter, join } from 'node:path';
import { createInterface } from 'node:readline/promises';
import { gradle } from './app.ts';
import { GOOGLE_SERVICES, main, output, ROOT, run, step, Stopped } from './common.ts';

// npm run app:release -- --setup-key   once, makes the signing key
// npm run app:release -- 0.1.0         builds a signed app from main and publishes it on GitHub, with the
//                                      notes of releases/0.1.0.md

const ALIAS = 'signal';
const STORE = join(homedir(), '.android', 'signal-release.jks');
const PROPERTIES = join(process.env.GRADLE_USER_HOME || join(homedir(), '.gradle'), 'gradle.properties');
const NAMES = ['storeFile', 'storePassword', 'keyAlias', 'keyPassword'].map(
  (name) => `signal.signing.${name}`,
);

/** The signing settings in the Gradle file of this user, which no project has. */
function readSigning(): Map<string, string> {
  const lines = existsSync(PROPERTIES) ? readFileSync(PROPERTIES, 'utf8').split(/\r?\n/) : [];
  const pairs = lines
    .filter((line) => line.startsWith('signal.signing.'))
    .map((line) => line.split(/=(.*)/s));
  return new Map(pairs.map(([name, value]) => [name.trim(), value.trim()]));
}

function keytool(): string {
  const name = process.platform === 'win32' ? 'keytool.exe' : 'keytool';
  const folders = [
    process.env.JAVA_HOME && join(process.env.JAVA_HOME, 'bin'),
    ...(process.env.PATH ?? '').split(delimiter),
  ];
  const found = folders
    .map((folder) => folder && join(folder, name))
    .find((path) => path && existsSync(path));
  if (!found) throw new Stopped('keytool is missing. Install a JDK, or set JAVA_HOME.');
  return found;
}

/** keytool reads the password from the environment, so that no other program sees it on a command line. */
function runKeytool(password: string, args: string[]): string {
  const result = spawnSync(
    keytool(),
    [...args, '-keystore', STORE, '-alias', ALIAS, '-storepass:env', 'SIGNAL_KEY'],
    {
      encoding: 'utf8',
      env: { ...process.env, SIGNAL_KEY: password },
    },
  );
  if (result.status !== 0)
    throw new Stopped(`keytool failed. ${result.stdout ?? ''}${result.stderr ?? ''}`.trim());
  return result.stdout;
}

function printKey(password: string): void {
  const sha1 = /SHA1: ([0-9A-F:]{59})/.exec(runKeytool(password, ['-list', '-v']))?.[1];
  console.log(`\nKey:   ${STORE}\nSHA-1: ${sha1}\n`);
  console.log('Add this SHA-1 to the Android app in Firebase, and download google-services.json again.');
}

/** Makes the key once. A second one could not update an app that is already installed. */
function setupKey(): void {
  const old = readSigning();
  if (old.size > 0) {
    console.log('The signing key is already there, so nothing was changed.');
    checkKey();
    return printKey(old.get('signal.signing.storePassword')!);
  }
  if (existsSync(STORE))
    throw new Stopped(`${STORE} is already there without its password, so it was not replaced.`);

  step('Make the signing key');
  mkdirSync(join(homedir(), '.android'), { recursive: true });
  mkdirSync(join(PROPERTIES, '..'), { recursive: true });
  const password = randomBytes(24).toString('hex');
  const values = [STORE.replaceAll('\\', '/'), password, ALIAS, password];
  const settings = NAMES.map((name, i) => `${name}=${values[i]}`).join('\n');
  // The password is saved first, so that a key without one can never be left behind.
  appendFileSync(PROPERTIES, `\n# Signs the releases of V-Signal. Keep this private.\n${settings}\n`);
  const kind = ['-storetype', 'PKCS12', '-keyalg', 'RSA', '-keysize', '4096', '-validity', '10000'];
  runKeytool(password, ['-genkeypair', ...kind, '-dname', 'CN=V-Signal']);

  const day = new Date().toLocaleDateString('sv');
  const backup = join(homedir(), 'Documents', `V-Signal signing key backup ${day}`);
  mkdirSync(backup, { recursive: true });
  copyFileSync(STORE, join(backup, 'signal-release.jks'));
  writeFileSync(join(backup, 'gradle.properties'), `${settings}\n`);

  printKey(password);
  console.log(`\nA copy is in ${backup}`);
  console.log(
    'Also keep one outside this computer. Without the key, no release can update the installed app.',
  );
}

function checkKey(): void {
  const signing = readSigning();
  if (NAMES.some((name) => !signing.get(name)))
    throw new Stopped('The signing key is not set up. Run npm run app:release -- --setup-key');
  const store = signing.get('signal.signing.storeFile')!;
  if (!existsSync(store))
    throw new Stopped(`The signing key is missing. Restore it from your backup to ${store}`);
}

interface Version {
  name: string;
  code: number;
}

/** The same numbers as in the app: 1.2.3 is 10203. */
export function parseVersion(text: string): Version | null {
  const match = /^v?(0|[1-9]\d*)\.(0|[1-9]\d?)\.(0|[1-9]\d?)$/.exec(text);
  if (!match) return null;
  const [major, minor, patch] = match.slice(1).map(Number);
  return { name: `${major}.${minor}.${patch}`, code: major * 10_000 + minor * 100 + patch };
}

const git = (...args: string[]): string => {
  const text = output('git', args);
  if (text === null) throw new Stopped(`git ${args[0]} failed.`);
  return text;
};

/** Builds the signed app, and returns where it is. */
function build({ name, code }: Version): string {
  gradle(
    ':app:testDebugUnitTest',
    ':app:assembleRelease',
    `-Psignal.versionName=${name}`,
    `-Psignal.versionCode=${code}`,
  );
  const built = join(ROOT, 'android/app/build/outputs/apk/release/app-release.apk');
  if (!existsSync(built)) throw new Stopped('There is no signed app. Check the signing settings.');
  const folder = join(ROOT, '.local/releases');
  mkdirSync(folder, { recursive: true });
  const apk = join(folder, `v-signal-${name}.apk`);
  copyFileSync(built, apk);
  return apk;
}

async function release(version: Version): Promise<void> {
  const tag = `v${version.name}`;
  step('Check');
  if (output('gh', ['auth', 'status']) === null)
    throw new Stopped('Sign in to GitHub first with gh auth login');
  checkKey();
  if (!existsSync(GOOGLE_SERVICES)) throw new Stopped('Save google-services.json in android/app first.');
  const branch = git('branch', '--show-current');
  if (branch !== 'main') throw new Stopped(`Releases are made from main, and this is ${branch}.`);
  if (git('status', '--porcelain')) throw new Stopped('There are changes that are not committed.');
  git('fetch', '--quiet', '--tags', 'origin', 'main');
  if (git('rev-parse', 'HEAD') !== git('rev-parse', 'FETCH_HEAD'))
    throw new Stopped('main is different on GitHub. Pull or push first.');
  const versions = git('tag', '--list', 'v*')
    .split(/\s+/)
    .flatMap((text) => parseVersion(text) ?? []);
  const last = versions.sort((a, b) => b.code - a.code)[0];
  if (last && version.code <= last.code) throw new Stopped(`${version.name} is not above ${last.name}.`);

  const notesFile = `releases/${version.name}.md`;
  const notesPath = join(ROOT, notesFile);
  const notes = existsSync(notesPath) ? readFileSync(notesPath, 'utf8').trim() : '';
  if (!notes) throw new Stopped(`Write the release notes in ${notesFile} first.`);

  step('Test and build');
  const apk = build(version);

  step(`Ready to publish ${tag}`);
  console.log(`${notes}\n\n${apk}, ${(statSync(apk).size / 1e6).toFixed(1)} MB`);
  const questions = createInterface({ input: process.stdin, output: process.stdout });
  const answer = await questions.question(`Publish ${tag} on GitHub? (y/n) `);
  questions.close();
  if (!/^y(es)?$/i.test(answer.trim())) return console.log('Nothing was published.');

  run('git', ['tag', '-a', tag, '-m', tag]);
  run('git', ['push', 'origin', `refs/tags/${tag}`]);
  run('gh', ['release', 'create', tag, apk, '--verify-tag', '--title', tag, '--notes-file', notesPath]);
}

if (import.meta.main) {
  await main(async () => {
    const [first, second] = process.argv.slice(2);
    if (first === '--setup-key') return setupKey();
    const version = parseVersion((first === '--build' ? second : first) ?? '');
    if (!version || version.code === 0)
      throw new Stopped('Give a version, for example npm run app:release -- 0.1.0');
    if (first !== '--build') return release(version);
    // Only builds, to try a signed app before there is a release.
    checkKey();
    console.log(`\n${build(version)}`);
  });
}
