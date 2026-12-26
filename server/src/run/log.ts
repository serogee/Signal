import { appendFileSync, mkdirSync, readdirSync, rmSync } from 'node:fs';
import { join } from 'node:path';
import type { Log } from './server.ts';

const KEEP_FILES = 14;

export type LogTag = 'Brkt3' | 'V5' | 'Server';

export type LogTone =
  | 'fatal'
  | 'error'
  | 'warn'
  | 'win'
  | 'loss'
  | 'entry'
  | 'forming'
  | 'order'
  | 'muted'
  | 'startup'
  | 'shutdown'
  | 'plain';

const TAG_LABEL: Record<LogTag, string> = {
  Brkt3: '[Brkt3] ',
  V5: '[V5]    ',
  Server: '[Server]',
};

const TAG_RE = /^\[(Brkt3|V5|Server)\]\s*/;

const RESET = '\x1b[0m';
const DIM_GREY = '\x1b[90m';

const TAG_COLOR: Record<LogTag, string> = {
  Brkt3: '\x1b[36m',
  V5: '\x1b[95m',
  Server: '\x1b[2;37m',
};

const TONE_COLOR: Record<LogTone, string> = {
  fatal: '\x1b[1;31m',
  error: '\x1b[38;5;208m',
  warn: '\x1b[33m',
  win: '\x1b[92m',
  loss: '\x1b[91m',
  entry: '\x1b[38;5;117m',
  forming: '\x1b[96m',
  order: '\x1b[37m',
  muted: '\x1b[90m',
  startup: '\x1b[92m',
  shutdown: '\x1b[2;37m',
  plain: '',
};

export const hasLogTag = (text: string): boolean => TAG_RE.test(text);

/** Prepends a padded [Brkt3], [V5], or [Server] tag unless the line is already tagged. */
export function tagText(tag: LogTag, text: string): string {
  return hasLogTag(text) ? text : `${TAG_LABEL[tag]} ${text}`;
}

/** Returns a logger that automatically tags untagged lines with [Brkt3], [V5], or [Server]. */
export function tagLog(log: Log, tag: LogTag): Log {
  return (text) => log(tagText(tag, text));
}

/** Classifies a server log message by purpose and severity for console coloring. */
export function classifyLog(message: string): LogTone {
  if (/could not start|^Stopped:|^Connection failed\b/i.test(message)) return 'fatal';
  if (
    /check failed|Firebase did not answer|could not be read|could not be saved|backtest sync failed|backtest memory could not be loaded|history of .* failed|test alert failed|alert was not accepted|lookup failed/i.test(
      message,
    )
  ) {
    return 'error';
  }
  if (
    /^Problem:|clock of this computer|clock could not be read|missing on closed bar|No phone is signed in|stay in use|no longer has the app was removed/i.test(
      message,
    )
  ) {
    return 'warn';
  }
  if (/^TAKE_PROFIT\b|\bTarget hit\b/.test(message)) return 'win';
  if (/^STOP_LOSS\b|\bStop hit\b/.test(message)) return 'loss';
  if (
    /^ALMOST\b|\(not sent\)|^History of\b|backtest synced|^Reading the daily candles|^New list:|^NEW_LIST\b|^The app asked for/i.test(
      message,
    )
  ) {
    return 'muted';
  }
  if (/^(?:ENTRY|PLACE|TRIGGERED)\b/.test(message)) return 'entry';
  if (/^FORMING\b/.test(message)) return 'forming';
  if (/^(?:MOVE|REMOVE)\b/.test(message)) return 'order';
  if (/started\.|Upgraded legacy|^Connection restored\b/i.test(message)) return 'startup';
  if (/^Stopping\b/.test(message)) return 'shutdown';
  return 'plain';
}

export function supportsColor(
  stream: { isTTY?: boolean } = process.stdout,
  env: NodeJS.ProcessEnv = process.env,
): boolean {
  return Boolean(stream.isTTY) && env.NO_COLOR === undefined;
}

/** Formats a tagged log line with ANSI colors for interactive terminals. */
export function colorizeLogLine(timestamp: string | null, taggedBody: string): string {
  const match = TAG_RE.exec(taggedBody);
  const tsPart = timestamp ? `${DIM_GREY}${timestamp}${RESET}  ` : '';
  if (!match) {
    const tone = TONE_COLOR[classifyLog(taggedBody)];
    return `${tsPart}${tone ? `${tone}${taggedBody}${RESET}` : taggedBody}`;
  }
  const tag = match[1] as LogTag;
  const tagPrefix = match[0];
  const message = taggedBody.slice(tagPrefix.length);
  const coloredTag = `${TAG_COLOR[tag]}${tagPrefix}${RESET}`;
  const tone = TONE_COLOR[classifyLog(message)];
  const coloredMessage = tone ? `${tone}${message}${RESET}` : message;
  return `${tsPart}${coloredTag}${coloredMessage}`;
}

export function printConsole(tag: LogTag, text: string, color = supportsColor()): void {
  const tagged = tagText(tag, text);
  console.log(color ? colorizeLogLine(null, tagged) : tagged);
}

export function printConsoleError(tag: LogTag, text: string, color = supportsColor(process.stderr)): void {
  const tagged = tagText(tag, text);
  console.error(color ? colorizeLogLine(null, tagged) : tagged);
}

export interface FileLogOptions {
  color?: boolean;
  writeConsole?: (line: string) => void;
}

/** Prints each line (colored on TTY) and adds a plain-text line to the log file for the day. */
export function fileLog(folder: string, options: FileLogOptions = {}): Log {
  mkdirSync(folder, { recursive: true });
  const useColor = options.color ?? supportsColor();
  const writeConsole = options.writeConsole ?? console.log;
  let today = '';
  return (text) => {
    const now = new Date();
    const two = (n: number) => String(n).padStart(2, '0');
    const day = `${now.getFullYear()}-${two(now.getMonth() + 1)}-${two(now.getDate())}`;
    const timestamp = `${two(now.getHours())}:${two(now.getMinutes())}:${two(now.getSeconds())}`;
    const body = tagText('Server', text);
    const plainLine = `${timestamp}  ${body}`;
    writeConsole(useColor ? colorizeLogLine(timestamp, body) : plainLine);
    if (day !== today) {
      today = day;
      const files = readdirSync(folder).filter((name) => /^server-[\d-]+\.log$/.test(name));
      for (const name of files.sort().slice(0, -KEEP_FILES)) rmSync(join(folder, name));
    }
    appendFileSync(join(folder, `server-${day}.log`), `${plainLine}\n`);
  };
}
