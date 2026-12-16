import { existsSync } from 'node:fs';
import {
  adbPath,
  androidSdk,
  GOOGLE_SERVICES,
  main,
  makeLocalFolder,
  output,
  SERVICE_ACCOUNT,
} from './common.ts';
import { step, Stopped } from './common.ts';

interface Result {
  name: string;
  found: string | null;
  /** What to do when it is missing. */
  fix: string;
  /** Whether the server itself needs it. Everything else is for the app or for later. */
  required?: boolean;
}

function checks(): Result[] {
  const java = output('java', ['-version'])?.match(/version "(\d+)/)?.[1];
  const sdk = androidSdk();
  const phones = sdk && existsSync(adbPath(sdk)) ? output(adbPath(sdk), ['devices']) : null;
  const phone = phones?.split('\n').find((line) => line.trim().endsWith('device'));
  const file = (path: string) => (existsSync(path) ? 'found' : null);
  return [
    {
      name: 'Node 24 or newer',
      found: Number(process.versions.node.split('.')[0]) >= 24 ? process.versions.node : null,
      fix: 'Install it from https://nodejs.org',
      required: true,
    },
    {
      name: 'Java 21 or newer',
      found: java && Number(java) >= 21 ? java : null,
      fix: 'Install it from https://adoptium.net. The emulators and the app build need it',
    },
    { name: 'Android SDK', found: sdk, fix: 'Install Android Studio, or set ANDROID_HOME' },
    {
      name: 'Phone connected',
      found: phone?.split(/\s/)[0] ?? null,
      fix: 'Turn on USB debugging and connect it. Only app:dev needs it',
    },
    { name: 'GitHub CLI', found: output('gh', ['auth', 'token']) && 'signed in', fix: 'Run: gh auth login' },
    {
      name: 'Server key',
      found: file(SERVICE_ACCOUNT),
      fix: 'Save it as .local/keys/service-account.json. See phase 2 in docs/PLAN.md',
    },
    {
      name: 'App settings',
      found: file(GOOGLE_SERVICES),
      fix: 'Save it as android/app/google-services.json. See phase 2 in docs/PLAN.md',
    },
  ];
}

await main(() => {
  step('Private folder');
  makeLocalFolder();
  console.log('.local is ready');

  step('Tools and keys');
  const results = checks();
  for (const { name, found, fix } of results) {
    console.log(`${found ? 'ok     ' : 'missing'} ${name.padEnd(18)} ${found ?? fix}`);
  }
  if (results.some((r) => r.required && !r.found)) throw new Stopped('A required tool is missing.');
});
