import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { ROOT } from './common.ts';

/** Writes the approved alert tones into the app. Each note is [start, length, from Hz, to Hz], in seconds. */
const TONES: Record<string, [number, number, number, number][]> = {
  tone_ping: [
    [0, 0.16, 1318, 1318],
    [0.17, 0.3, 1760, 1760],
  ],
  tone_drop: [
    [0, 0.16, 784, 784],
    [0.16, 0.34, 784, 440],
  ],
  tone_chime: [
    [0, 0.22, 659, 659],
    [0.13, 0.22, 784, 784],
    [0.26, 0.55, 1047, 1047],
  ],
  tone_tap: [[0, 0.12, 1046, 988]],
  tone_low: [
    [0, 0.22, 294, 294],
    [0.28, 0.42, 220, 220],
  ],
};

const RATE = 22_050;
const ATTACK = 0.012;
const SILENT = 0.0001;
const PEAK = 0.35;
/** The phone sets the volume, so the files use more of their range than the preview did. */
const GAIN = 2;

const folder = join(ROOT, 'android/app/src/main/res/raw');
mkdirSync(folder, { recursive: true });
for (const [name, notes] of Object.entries(TONES)) {
  const length = Math.max(...notes.map(([start, long]) => start + long)) + 0.03;
  const sound = new Float64Array(Math.ceil(length * RATE));
  for (const [start, long, from, to] of notes) {
    let phase = 0;
    for (let i = 0; i < long * RATE; i++) {
      const t = i / RATE;
      phase += (from * (to / from) ** (t / long)) / RATE;
      const triangle = 1 - 4 * Math.abs(((phase + 0.25) % 1) - 0.5);
      const level =
        t < ATTACK
          ? SILENT * (PEAK / SILENT) ** (t / ATTACK)
          : PEAK * (SILENT / PEAK) ** ((t - ATTACK) / (long - ATTACK));
      sound[Math.round(start * RATE) + i] += triangle * level * GAIN;
    }
  }
  writeFileSync(join(folder, `${name}.wav`), wav(sound));
  console.log(`${name}.wav, ${length.toFixed(2)} s`);
}

/** 16 bits, one channel. */
function wav(sound: Float64Array): Buffer {
  const file = Buffer.alloc(44 + sound.length * 2);
  file.write('RIFF', 0);
  file.writeUInt32LE(file.length - 8, 4);
  file.write('WAVEfmt ', 8);
  file.writeUInt32LE(16, 16);
  file.writeUInt16LE(1, 20);
  file.writeUInt16LE(1, 22);
  file.writeUInt32LE(RATE, 24);
  file.writeUInt32LE(RATE * 2, 28);
  file.writeUInt16LE(2, 32);
  file.writeUInt16LE(16, 34);
  file.write('data', 36);
  file.writeUInt32LE(sound.length * 2, 40);
  sound.forEach((value, i) =>
    file.writeInt16LE(Math.round(Math.max(-1, Math.min(1, value)) * 32_767), 44 + i * 2),
  );
  return file;
}
