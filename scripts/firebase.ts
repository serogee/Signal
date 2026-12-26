import { applicationDefault, initializeApp } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { getSecurityRules } from 'firebase-admin/security-rules';
import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { LOCAL, main, ROOT, runTool, SERVICE_ACCOUNT, Stopped } from './common.ts';

const TOOLS = 'firebase-tools/lib/bin/firebase.js';
/** Firebase never connects a project whose name starts with "demo-" to the internet. */
const DEMO = ['--project', 'demo-signal'];

function connect(): void {
  if (!existsSync(SERVICE_ACCOUNT)) {
    throw new Stopped('The server key is missing. Save it as .local/keys/service-account.json');
  }
  const account = JSON.parse(readFileSync(SERVICE_ACCOUNT, 'utf8')) as { project_id?: unknown };
  if (typeof account.project_id !== 'string' || !account.project_id) {
    throw new Stopped('The server key in .local/keys/service-account.json is missing project_id.');
  }
  process.env.GOOGLE_APPLICATION_CREDENTIALS = SERVICE_ACCOUNT;
  initializeApp({ credential: applicationDefault(), projectId: account.project_id });
}

/** npm run firebase:deploy */
async function deploy(): Promise<void> {
  connect();
  const rules = readFileSync(join(ROOT, 'firebase', 'firestore.rules'), 'utf8');
  await getSecurityRules().releaseFirestoreRulesetFromSource(rules);
  console.log('The Firestore rules are published.');
}

/** npm run firebase:owner -- <email> */
async function owner(email?: string): Promise<void> {
  if (!email?.includes('@'))
    throw new Stopped('Add the Google address: npm run firebase:owner -- you@gmail.com');
  connect();
  const user = await getAuth()
    .getUserByEmail(email)
    .catch((error: { code?: string }) => {
      if (error.code !== 'auth/user-not-found') throw error;
      throw new Stopped(
        'This account is not known yet. Sign in to the app with it first, then run this again.',
      );
    });
  await getAuth().setCustomUserClaims(user.uid, { owner: true });
  console.log('This account now has access. Press Try again in the app.');
}

/** npm run firebase:emulators, with data that is kept between runs. */
function emulators(): void {
  const data = join(LOCAL, 'emulator', 'data');
  const keep = [...(existsSync(data) ? ['--import', data] : []), '--export-on-exit', data];
  runTool(TOOLS, ['emulators:start', ...DEMO, ...keep]);
}

/** npm run test:firebase */
function test(): void {
  const files = 'node --test --test-concurrency=1 "firebase/test/*.test.ts" "server/test-firebase/*.test.ts"';
  runTool(TOOLS, ['emulators:exec', ...DEMO, '--only', 'firestore,auth', files]);
}

await main(async () => {
  const [command, argument] = process.argv.slice(2);
  if (command === 'deploy') await deploy();
  else if (command === 'owner') await owner(argument);
  else if (command === 'emulators') emulators();
  else if (command === 'test') test();
  else throw new Stopped('Use one of: deploy, owner, emulators, test');
});
