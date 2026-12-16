import { printCheck, printScan } from './run/print.ts';

const COMMANDS: Record<string, () => Promise<void>> = {
  scan: printScan,
  check: printCheck,
};

const command = COMMANDS[process.argv[2] ?? ''];
try {
  if (!command) throw new Error(`Use one of: ${Object.keys(COMMANDS).join(', ')}`);
  await command();
} catch (error) {
  console.error(`Stopped: ${error instanceof Error ? error.message : error}`);
  process.exitCode = 1;
}
