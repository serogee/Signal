import { CURRENT, type Bigger } from './settings.ts';
import type { RemoveReason } from './strategy/follow.ts';
import type { Check } from './strategy/setup.ts';

/** Says what an indicator does now, such as "15m MACD is above 0". */
export function describeCheck(check: Check, bigger: Bigger): string {
  const { up } = check;
  switch (check.name) {
    case 'macd':
      return `${CURRENT} MACD is ${up ? 'above' : 'below'} 0`;
    case 'signal':
      return `${CURRENT} MACD is ${up ? 'above' : 'below'} its signal`;
    case 'biggerTrend':
      return `${bigger} Trend Magic is ${up ? 'up' : 'down'}`;
    case 'biggerMacd':
      return `${bigger} MACD is ${up ? 'above' : 'below'} 0`;
  }
}

export function describeReason(reason: RemoveReason, bigger: Bigger): string {
  switch (reason.kind) {
    case 'CHECK':
      return describeCheck(reason.check, bigger);
    case 'FLIPPED':
      return `${CURRENT} Trend Magic flipped`;
    case 'BLOCKED':
      return reason.text;
    case 'LEFT_LIST':
      return 'Left the coin list';
    case 'TIME_FRAME':
      return 'Time frame changed';
    case 'NO_DATA':
      return 'Not enough candles';
  }
}
