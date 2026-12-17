import { setTimeout as wait } from 'node:timers/promises';

/** How far the scan is that the app asked for. */
export interface ScanProgress {
  /** When the app asked. It tells the answers to two presses apart. */
  request: number;
  state: 'SCANNING' | 'DONE' | 'FAILED';
  done: number;
  /** 0 until the number of coins is known. */
  total: number;
}

/** Time between two writes, because a scan reads many coins a second. */
const GAP = 500;

/** Saves the newest progress. The ones that came in during a write are skipped, so an old one never comes last. */
export class ProgressWriter {
  private next: ScanProgress | null = null;
  private writing: Promise<void> | null = null;
  private readonly save: (progress: ScanProgress) => Promise<void>;
  private readonly failed: (error: unknown) => void;

  constructor(save: (progress: ScanProgress) => Promise<void>, failed: (error: unknown) => void) {
    this.save = save;
    this.failed = failed;
  }

  write(progress: ScanProgress): void {
    this.next = progress;
    this.writing ??= this.run().finally(() => (this.writing = null));
  }

  async idle(): Promise<void> {
    while (this.writing) await this.writing;
  }

  private async run(): Promise<void> {
    while (this.next) {
      const progress = this.next;
      this.next = null;
      await this.save(progress).catch(this.failed);
      if (progress.state === 'SCANNING') await wait(GAP);
    }
  }
}
