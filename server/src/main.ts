import { runBotCheck, runBotSmoke } from './bot/cli.ts';
import { printConsoleError } from './run/log.ts';
import { printCheck, printScan } from './run/print.ts';
import { runServer, sendSample, stopServer } from './run/start.ts';

const COMMANDS: Record<string, (argument?: string) => Promise<void>> = {
  scan: printScan,
  check: printCheck,
  run: runServer,
  stop: stopServer,
  alert: sendSample,
  'bot-check': runBotCheck,
  'bot-smoke': runBotSmoke,
};

const [name = '', argument] = process.argv.slice(2);
try {
  if (!COMMANDS[name]) throw new Error(`Use one of: ${Object.keys(COMMANDS).join(', ')}`);
  await COMMANDS[name](argument);
} catch (error) {
  printConsoleError('Server', `Stopped: ${error instanceof Error ? error.message : error}`);
  process.exit(1);
}
