import assert from 'node:assert/strict';
import { test } from 'node:test';
import { claim, isRunning, stopRunning } from '../src/run/single.ts';

test('only one server runs, can be probed without stopping, and can be asked to stop', async () => {
  const pipe = process.platform === 'win32' ? '\\\\.\\pipe\\v-signal-test' : '\0v-signal-test';
  assert.equal(await isRunning(pipe), false);
  assert.equal(await stopRunning(pipe), false);
  let stops = 0;
  assert.equal(await claim(() => stops++, pipe), true);
  assert.equal(await isRunning(pipe), true);
  assert.equal(stops, 0);
  assert.equal(await claim(() => {}, pipe), false);
  assert.equal(await stopRunning(pipe), true);
  await new Promise((done) => setTimeout(done, 100));
  assert.equal(stops, 1);
});
