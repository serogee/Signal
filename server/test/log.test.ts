import assert from 'node:assert/strict';
import { mkdtempSync, readdirSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import test from 'node:test';
import { ROOT } from '../src/firebase/connect.ts';
import { classifyLog, colorizeLogLine, fileLog, supportsColor, tagLog, tagText } from '../src/run/log.ts';
import { formatGitVersion, parseReleaseVersion, serverVersion } from '../src/run/version.ts';

test('tagText aligns [Brkt3], [V5], and [Server] prefixes and avoids double tagging', () => {
  const brkt = tagText('Brkt3', 'ENTRY BTCUSDT LONG 95000');
  const v5 = tagText('V5', 'ALMOST ETHUSDT SHORT 3200');
  const srv = tagText('Server', 'Stopping');

  assert.equal(brkt, '[Brkt3]  ENTRY BTCUSDT LONG 95000');
  assert.equal(v5, '[V5]     ALMOST ETHUSDT SHORT 3200');
  assert.equal(srv, '[Server] Stopping');

  assert.equal(brkt.indexOf('ENTRY'), v5.indexOf('ALMOST'));
  assert.equal(brkt.indexOf('ENTRY'), srv.indexOf('Stopping'));

  assert.equal(tagText('Server', brkt), brkt);
  assert.equal(tagText('V5', brkt), brkt);

  const lines: string[] = [];
  const wrapped = tagLog((line) => lines.push(line), 'Brkt3');
  wrapped('History of SOLUSDT: 12 trades in a year');
  wrapped('[V5]     Already tagged');
  assert.deepEqual(lines, ['[Brkt3]  History of SOLUSDT: 12 trades in a year', '[V5]     Already tagged']);
});

test('classifyLog maps entries, exits, routine noise, and problems by intensity', () => {
  assert.equal(classifyLog('ENTRY CATIUSDT SHORT 0.04839'), 'entry');
  assert.equal(classifyLog('PLACE POWRUSDT LONG 0.0436'), 'entry');
  assert.equal(classifyLog('TRIGGERED POWRUSDT LONG 0.0436'), 'entry');
  assert.equal(classifyLog('FORMING ARCUSDT SHORT 0.0494'), 'forming');
  assert.equal(classifyLog('MOVE POWRUSDT LONG 0.0437'), 'order');
  assert.equal(classifyLog('REMOVE POWRUSDT LONG 0.0437'), 'order');

  assert.equal(classifyLog('TAKE_PROFIT POWRUSDT LONG 0.0436 Target hit'), 'win');
  assert.equal(classifyLog('CLOSED PIPPINUSDT SHORT 0.02517 Target hit (not sent)'), 'win');
  assert.equal(classifyLog('STOP_LOSS POWRUSDT LONG 0.0436 Stop hit'), 'loss');
  assert.equal(classifyLog('CLOSED ENAUSDT SHORT 0.2841 Stop hit'), 'loss');

  assert.equal(classifyLog('ALMOST ESPORTSUSDT SHORT 0.0068 15m MACD is above 0 (not sent)'), 'muted');
  assert.equal(classifyLog('ENTRY CATIUSDT SHORT 0.04839 (not sent)'), 'muted');
  assert.equal(classifyLog('History of POWRUSDT: 80 trades in a year'), 'muted');
  assert.equal(classifyLog('Backtest synced through 2026-12-26'), 'muted');

  assert.equal(classifyLog('Problem: ARPAUSDT: Binance could not be reached'), 'warn');
  assert.equal(classifyLog("The clock of this computer is 3 seconds off. Using Binance's"), 'warn');
  assert.equal(classifyLog('takerBuyQuoteVolume missing on closed bar BTCUSDT @ 1000'), 'warn');
  assert.equal(classifyLog('No phone is signed in, so no alert was sent'), 'warn');

  assert.equal(classifyLog('The check failed: timeout'), 'error');
  assert.equal(classifyLog('Check failed: timeout'), 'error');
  assert.equal(classifyLog('Firebase did not answer: no answer in 30 seconds.'), 'error');
  assert.equal(classifyLog('Changes of config/settings could not be read: unavailable'), 'error');
  assert.equal(classifyLog('History of CATIUSDT failed: timeout'), 'error');
  assert.equal(classifyLog('OI lookup failed for CATIUSDT: 503'), 'error');

  assert.equal(classifyLog('Could not start: invalid memory. V5 keeps running'), 'fatal');
  assert.equal(classifyLog('Stopped: The server is already running on this computer.'), 'fatal');
  assert.equal(classifyLog('Connection failed, retrying...'), 'fatal');

  assert.equal(
    classifyLog('V-Signal server v0.6.3 (7e277bc) - Brkt3 and V5 started. Press Ctrl+C to stop'),
    'startup',
  );
  assert.equal(classifyLog('Connection restored (offline for 1m 39s)'), 'startup');
  assert.equal(classifyLog('Stopping'), 'shutdown');
});

test('fileLog writes plain text to disk while colorizing interactive console output', () => {
  const dir = mkdtempSync(join(tmpdir(), 'signal-log-test-'));
  try {
    const consoleLines: string[] = [];
    const log = fileLog(dir, { color: true, writeConsole: (line) => consoleLines.push(line) });
    tagLog(log, 'Brkt3')('ENTRY CATIUSDT SHORT 0.04839');
    tagLog(log, 'V5')('ALMOST POWRUSDT LONG 0.0436 (not sent)');
    log('V-Signal server v0.6.3 (7e277bc) - Brkt3 and V5 started. Press Ctrl+C to stop');

    assert.equal(consoleLines.length, 3);
    assert.ok(consoleLines[0].includes('\x1b[36m[Brkt3]'));
    assert.ok(consoleLines[0].includes('\x1b[38;5;117mENTRY CATIUSDT SHORT 0.04839'));
    assert.ok(consoleLines[1].includes('\x1b[95m[V5]'));
    assert.ok(consoleLines[1].includes('\x1b[90mALMOST POWRUSDT LONG 0.0436 (not sent)'));
    assert.ok(consoleLines[2].includes('[Server]'));

    const files = readdirSync(dir);
    assert.equal(files.length, 1);
    const saved = readFileSync(join(dir, files[0]), 'utf8');
    assert.ok(!saved.includes('\x1b['), 'log file must not contain ANSI escape codes');
    assert.ok(!saved.includes('\u00b7'), 'log file must not contain middle dot characters');
    assert.ok(saved.includes('[Brkt3]  ENTRY CATIUSDT SHORT 0.04839'));
    assert.ok(saved.includes('[V5]     ALMOST POWRUSDT LONG 0.0436 (not sent)'));
    assert.ok(saved.includes('[Server] V-Signal server v0.6.3 (7e277bc) - Brkt3 and V5 started.'));
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});

test('supportsColor respects TTY and NO_COLOR, and colorizeLogLine handles orange error tone', () => {
  assert.equal(supportsColor({ isTTY: true }, {}), true);
  assert.equal(supportsColor({ isTTY: false }, {}), false);
  assert.equal(supportsColor({ isTTY: true }, { NO_COLOR: '' }), false);
  assert.equal(supportsColor({ isTTY: true }, { NO_COLOR: '1' }), false);

  const colored = colorizeLogLine('12:00:00', tagText('Brkt3', 'Firebase did not answer: timeout'));
  assert.ok(colored.includes('\x1b[38;5;208mFirebase did not answer: timeout'));

  const disconnected = colorizeLogLine('12:01:00', tagText('Server', 'Connection failed, retrying...'));
  assert.ok(disconnected.includes('\x1b[1;31mConnection failed, retrying...'));

  const restored = colorizeLogLine('12:02:39', tagText('Server', 'Connection restored (offline for 1m 39s)'));
  assert.ok(restored.includes('\x1b[92mConnection restored (offline for 1m 39s)'));
});

test('version helpers resolve semver releases and git tags cleanly without middle dots', () => {
  assert.equal(parseReleaseVersion(['0.1.0.md', '0.6.3.md', '0.6.2.md', 'README.md']), 'v0.6.3');
  assert.equal(parseReleaseVersion(['0.10.0.md', '0.9.9.md']), 'v0.10.0');
  assert.equal(parseReleaseVersion(['notes.md']), null);

  assert.equal(formatGitVersion('v0.6.3', '7e277bc'), 'v0.6.3 (7e277bc)');
  assert.equal(formatGitVersion('v0.6.3-dirty', '7e277bc'), 'v0.6.3-dirty (7e277bc)');
  assert.equal(formatGitVersion('v0.6.3-2-ga296d46', 'a296d46'), 'v0.6.3-2-ga296d46');
  assert.equal(formatGitVersion('7e277bc', '7e277bc'), '7e277bc');

  const resolved = serverVersion(ROOT);
  assert.ok(resolved.length > 0 && resolved !== 'dev');
  assert.ok(!resolved.includes('\u00b7'));
});
