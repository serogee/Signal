import type { Candle } from '../strategy/candles.ts';

// The address without /market accepts a connection but never sends anything.
const ADDRESS = 'wss://fstream.binance.com/market/stream';
const KEEP = 120;
const SILENT = 30_000;

interface Update {
  candle: Candle;
  /** Binance will not change this candle again. */
  final: boolean;
}

interface Message {
  data?: {
    s: string;
    k: {
      i: string;
      t: number;
      T: number;
      o: string;
      h: string;
      l: string;
      c: string;
      q: string;
      Q?: string;
      x: boolean;
    };
  };
}

export type CandleCloseListener = (symbol: string, interval: string, openTime: number) => void;

/**
 * Live candles that Binance sends by itself. They do not count as requests, so checks go on while the address
 * is busy or banned. This matters behind a VPN, where strangers share the address.
 */
export class CandleStream {
  private readonly updates = new Map<string, Update[]>();
  private readonly closeListeners = new Set<CandleCloseListener>();
  private socket: WebSocket | null = null;
  private timer: NodeJS.Timeout | null = null;
  private heardAt = 0;
  private attempts = 0;
  private requestId = 0;
  private readonly open: (address: string) => WebSocket;

  constructor(open = (address: string) => new WebSocket(address)) {
    this.open = open;
  }

  add(symbol: string, interval: string): void {
    const name = nameOf(symbol, interval);
    if (this.updates.has(name)) return;
    this.updates.set(name, []);
    if (!this.socket) this.connect();
    else if (this.socket.readyState === 1) this.send('SUBSCRIBE', [name]);
  }

  remove(symbol: string, interval: string): void {
    const name = nameOf(symbol, interval);
    if (!this.updates.delete(name)) return;
    if (this.socket?.readyState === 1) this.send('UNSUBSCRIBE', [name]);
  }

  close(): void {
    this.updates.clear();
    this.disconnect();
  }

  /** Subscribes to finalized kline close events (k.x === true) and returns an unsubscribe handle. */
  onCandleClose(listener: CandleCloseListener): () => void {
    this.closeListeners.add(listener);
    return () => {
      this.closeListeners.delete(listener);
    };
  }

  /**
   * The candles from [from] until [now], or null when the stream missed something and Binance must be asked.
   */
  since(symbol: string, interval: string, from: number, now: number): Candle[] | null {
    const all = this.updates.get(nameOf(symbol, interval)) ?? [];
    const found = all.filter((u) => u.candle.openTime >= from);
    const last = found.at(-1);
    if (!last || found[0].candle.openTime !== from) return null;
    const whole = found.every(
      (u, i) =>
        i === found.length - 1 || (u.final && u.candle.closeTime + 1 === found[i + 1].candle.openTime),
    );
    // Just after a close, the next candle may not have had a trade yet.
    const current = last.candle.closeTime >= now || (last.final && now - last.candle.closeTime < 10_000);
    return whole && current ? found.map((u) => u.candle) : null;
  }

  private connect(): void {
    const socket = this.open(ADDRESS);
    this.socket = socket;
    this.heardAt = Date.now();
    socket.onopen = () => {
      if (this.updates.size > 0) this.send('SUBSCRIBE', [...this.updates.keys()]);
    };
    socket.onmessage = ({ data }) => this.receive(String(data));
    socket.onerror = () => {};
    socket.onclose = () => {
      if (this.socket !== socket) return;
      this.disconnect();
      if (this.updates.size === 0) return;
      // 1, 2, 4 ... up to 60 seconds, because Binance limits new connections.
      this.timer = setTimeout(() => this.connect(), Math.min(60, 2 ** this.attempts++) * 1000);
      this.timer.unref();
    };
    this.timer = setInterval(() => {
      if (Date.now() - this.heardAt <= SILENT || this.updates.size === 0) return;
      this.disconnect();
      this.connect();
    }, 10_000);
    this.timer.unref();
  }

  private disconnect(): void {
    const { socket, timer } = this;
    this.socket = null;
    if (timer) clearTimeout(timer);
    socket?.close();
  }

  private send(method: string, params: string[]): void {
    this.socket!.send(JSON.stringify({ method, params, id: ++this.requestId }));
  }

  private receive(text: string): void {
    this.heardAt = Date.now();
    this.attempts = 0;
    const { data } = JSON.parse(text) as Message;
    const list = data?.k && this.updates.get(nameOf(data.s, data.k.i));
    if (!list) return;
    const { k } = data;
    const takerBuyQuoteVolume = k.Q !== undefined ? Number(k.Q) : undefined;
    const update: Update = {
      final: k.x,
      candle: {
        ...{ openTime: k.t, closeTime: k.T, open: +k.o, high: +k.h, low: +k.l, close: +k.c },
        quoteVolume: +k.q,
        ...(takerBuyQuoteVolume !== undefined && Number.isFinite(takerBuyQuoteVolume)
          ? { takerBuyQuoteVolume }
          : {}),
      },
    };
    const last = list.at(-1);
    if (last && last.candle.openTime > k.t) return;
    if (last?.candle.openTime === k.t) list.pop();
    list.push(update);
    if (list.length > KEEP) list.shift();
    if (k.x && this.closeListeners.size > 0) {
      for (const listener of [...this.closeListeners]) {
        try {
          listener(data.s, k.i, k.t);
        } catch {
          // Isolate listener errors so WebSocket candle ingestion never breaks.
        }
      }
    }
  }
}

const nameOf = (symbol: string, interval: string): string => `${symbol.toLowerCase()}@kline_${interval}`;
