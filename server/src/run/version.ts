import { execFileSync } from 'node:child_process';
import { readdirSync } from 'node:fs';
import { join } from 'node:path';

/** Picks the highest vX.Y.Z version from release notes filenames (for example 0.6.3.md). */
export function parseReleaseVersion(files: string[]): string | null {
  let best: { label: string; parts: [number, number, number] } | null = null;
  for (const name of files) {
    const match = /^(\d+)\.(\d+)\.(\d+)\.md$/.exec(name);
    if (!match) continue;
    const parts: [number, number, number] = [Number(match[1]), Number(match[2]), Number(match[3])];
    if (
      !best ||
      parts[0] > best.parts[0] ||
      (parts[0] === best.parts[0] && parts[1] > best.parts[1]) ||
      (parts[0] === best.parts[0] && parts[1] === best.parts[1] && parts[2] > best.parts[2])
    ) {
      best = { label: `v${match[1]}.${match[2]}.${match[3]}`, parts };
    }
  }
  return best?.label ?? null;
}

/** Formats git describe and short commit hash into a single readable server version string. */
export function formatGitVersion(described: string, shortSha?: string): string {
  const clean = described.trim();
  const sha = shortSha?.trim();
  if (!clean) return sha || 'dev';
  if (!sha || clean === sha || clean.includes(`-g${sha}`)) return clean;
  return `${clean} (${sha})`;
}

/** Reads the server version from Git tags and commit hash, falling back to releases/*.md. */
export function serverVersion(rootDir: string): string {
  try {
    const described = execFileSync('git', ['describe', '--tags', '--always', '--dirty'], {
      cwd: rootDir,
      encoding: 'utf8',
      timeout: 1500,
      stdio: ['ignore', 'pipe', 'ignore'],
    }).trim();
    const sha = execFileSync('git', ['rev-parse', '--short', 'HEAD'], {
      cwd: rootDir,
      encoding: 'utf8',
      timeout: 1500,
      stdio: ['ignore', 'pipe', 'ignore'],
    }).trim();
    return formatGitVersion(described, sha);
  } catch {
    try {
      return parseReleaseVersion(readdirSync(join(rootDir, 'releases'))) ?? 'dev';
    } catch {
      return 'dev';
    }
  }
}
