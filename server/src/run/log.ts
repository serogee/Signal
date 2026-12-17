import { appendFileSync, mkdirSync, readdirSync, rmSync } from 'node:fs';
import { join } from 'node:path';
import type { Log } from './server.ts';

const KEEP_FILES = 14;

/** Prints each line and adds it to a file for the day. */
export function fileLog(folder: string): Log {
  mkdirSync(folder, { recursive: true });
  let today = '';
  return (text) => {
    const now = new Date();
    const two = (n: number) => String(n).padStart(2, '0');
    const day = `${now.getFullYear()}-${two(now.getMonth() + 1)}-${two(now.getDate())}`;
    const line = `${two(now.getHours())}:${two(now.getMinutes())}:${two(now.getSeconds())}  ${text}`;
    console.log(line);
    if (day !== today) {
      today = day;
      const files = readdirSync(folder).filter((name) => /^server-[\d-]+\.log$/.test(name));
      for (const name of files.sort().slice(0, -KEEP_FILES)) rmSync(join(folder, name));
    }
    appendFileSync(join(folder, `server-${day}.log`), `${line}\n`);
  };
}
