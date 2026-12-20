import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { ROOT } from './common.ts';

/** Writes the approved alert tones into the app. Each note is [start, length, from Hz, to Hz], in seconds. */
const TONES: Record<string, [number, number, number, number][]> = {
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
  tone_pulse: [
    [0, 0.13, 587, 659],
    [0.16, 0.16, 659, 587],
  ],
  tone_low: [
    [0, 0.22, 294, 294],
    [0.28, 0.42, 220, 220],
  ],
  tone_sink: [
    [0, 0.18, 392, 392],
    [0.14, 0.2, 311, 311],
    [0.28, 0.34, 262, 262],
  ],
};

const RATE = 22_050;

interface BellTone {
  rate: number;
  seconds: number;
  peak: number;
  /** Start, length, Hz, how fast it fades, and loudness. */
  notes: [number, number, number, number, number][];
  /** How many times the note's Hz, and loudness. */
  parts: [number, number][];
}

/** Place order has a fuller tone: rising notes, each with higher parts that fade sooner, as in a bell. */
const RISE: BellTone = {
  rate: 44_100,
  seconds: 1.2,
  peak: 0.9,
  notes: [
    [0, 0.4, 784, 0.13, 0.8],
    [0.1, 0.4, 988, 0.13, 0.8],
    [0.2, 0.4, 1175, 0.13, 0.8],
    [0.3, 0.85, 1568, 0.26, 1],
  ],
  parts: [
    [1, 1],
    [2, 0.4],
    [4, 0.14],
  ],
};

/** Take profit hit uses a crisp bright harmonic triad that stands apart from Rise and Chime. */
const SPARKLE: BellTone = {
  rate: 44_100,
  seconds: 0.72,
  peak: 0.9,
  notes: [
    [0, 0.25, 1047, 0.11, 0.75],
    [0.09, 0.28, 1319, 0.12, 0.85],
    [0.18, 0.5, 1568, 0.22, 1],
  ],
  parts: [
    [1, 1],
    [2, 0.35],
    [4, 0.14],
  ],
};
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
  save(name, sound, RATE);
}
save('tone_rise', bell(RISE), RISE.rate);
save('tone_sparkle', bell(SPARKLE), SPARKLE.rate);

function bell({ rate, seconds, peak, notes, parts }: BellTone): Float64Array {
  const sound = new Float64Array(Math.ceil(seconds * rate));
  for (const [start, long, hz, fade, loud] of notes) {
    for (let i = 0; i < long * rate; i++) {
      const t = i / rate;
      let value = 0;
      for (const [times, part] of parts) {
        value += part * Math.sin(2 * Math.PI * hz * times * t) * Math.exp((-t * times ** 0.7) / fade);
      }
      // Soft edges, because a sudden start or end clicks.
      const edges = (0.5 - 0.5 * Math.cos(Math.PI * Math.min(1, t / 0.006))) * Math.min(1, (long - t) / 0.04);
      const index = Math.round(start * rate) + i;
      if (index < sound.length) sound[index] += value * edges * loud;
    }
  }
  const highest = sound.reduce((most, value) => Math.max(most, Math.abs(value)), 0);
  return sound.map((value) => (value / highest) * peak);
}

function save(name: string, sound: Float64Array, rate: number) {
  writeFileSync(join(folder, `${name}.wav`), wav(sound, rate));
  console.log(`${name}.wav, ${(sound.length / rate).toFixed(2)} s`);
}

/** 16 bits, one channel. */
function wav(sound: Float64Array, rate: number): Buffer {
  const file = Buffer.alloc(44 + sound.length * 2);
  file.write('RIFF', 0);
  file.writeUInt32LE(file.length - 8, 4);
  file.write('WAVEfmt ', 8);
  file.writeUInt32LE(16, 16);
  file.writeUInt16LE(1, 20);
  file.writeUInt16LE(1, 22);
  file.writeUInt32LE(rate, 24);
  file.writeUInt32LE(rate * 2, 28);
  file.writeUInt16LE(2, 32);
  file.writeUInt16LE(16, 34);
  file.write('data', 36);
  file.writeUInt32LE(sound.length * 2, 40);
  sound.forEach((value, i) =>
    file.writeInt16LE(Math.round(Math.max(-1, Math.min(1, value)) * 32_767), 44 + i * 2),
  );
  return file;
}
