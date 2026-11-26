import type { TFunction } from 'i18next';
import type { CatalogDto } from '../api/types.gen';

export const CATEGORIES = ['SUSPICIOUS', 'WATCH', 'NO_SIGNAL', 'NOT_ASSESSABLE', 'TOO_LITTLE_DATA'] as const;
export type Category = (typeof CATEGORIES)[number];

/** Status colours (critical / warning / neutral); always shown with an icon and a label. */
export const CATEGORY_COLORS: Record<Category, string> = {
  SUSPICIOUS: 'red',
  WATCH: 'yellow',
  NO_SIGNAL: 'gray',
  NOT_ASSESSABLE: 'gray',
  TOO_LITTLE_DATA: 'gray',
};

export const PRIMARY_WINDOWS = ['0-8', '0-2', '2-8', '0-24', '24-72'] as const;
export const SOURCES = ['symptoms', 'episodes', 'tags'] as const;

/** Display name of an analysis key such as "food:<id>", "tag:<id>", "flag:histamine", "prep:LEFTOVER". */
export function keyLabel(key: string, catalog: CatalogDto | undefined, t: TFunction): string {
  const separator = key.indexOf(':');
  const kind = key.slice(0, separator);
  const ref = key.slice(separator + 1);
  switch (kind) {
    case 'food':
      return catalog?.foods.find((food) => food.id === ref)?.name ?? '?';
    case 'tag':
      return catalog?.tags.find((tag) => tag.id === ref)?.name ?? '?';
    case 'flag':
      return t(`analysis.flags.${ref}`, { defaultValue: ref });
    case 'prep':
      return t(`entry.preparations.${ref}`, { defaultValue: ref });
    default:
      return t(`analysis.days.features.${kind === 'night' ? 'NIGHT_WAKES' : kind === 'sleep' ? 'LATE_BEDTIME' : 'LOW_FLUID'}`);
  }
}

export function formatNumber(value: number | null | undefined, locale: string, digits = 1): string {
  if (value === null || value === undefined || Number.isNaN(value)) return '–';
  return value.toLocaleString(locale, { maximumFractionDigits: digits, minimumFractionDigits: 0 });
}

export function formatPercent(value: number | null | undefined, locale: string): string {
  if (value === null || value === undefined) return '–';
  return value.toLocaleString(locale, { style: 'percent', maximumFractionDigits: value < 0.1 && value > 0 ? 1 : 0 });
}

/** "45 min", "3 h", "2 h 30 min". */
export function formatMinutes(minutes: number | null | undefined): string {
  if (minutes === null || minutes === undefined) return '–';
  const rounded = Math.round(minutes / 5) * 5;
  const hours = Math.floor(rounded / 60);
  const rest = rounded % 60;
  if (hours === 0) return `${rest} min`;
  return rest === 0 ? `${hours} h` : `${hours} h ${rest} min`;
}

/** Whether a rising value is good (energy, fluid), bad (reactions, burden, wake-ups) or neutral. */
const UP_IS_GOOD: Record<string, boolean | null> = { energy: true, fluid: true, reactions: false, burden: false, nightWakes: false };

export type Trend = 'better' | 'worse' | 'same' | 'neutral';

export function trend(key: string, current: number | null | undefined, previous: number | null | undefined): Trend {
  if (current === null || current === undefined || previous === null || previous === undefined) return 'neutral';
  const scale = Math.max(Math.abs(previous), 1);
  if (Math.abs(current - previous) / scale < 0.05) return 'same';
  const up = current > previous;
  const good = UP_IS_GOOD[key];
  if (good === null || good === undefined) return 'neutral';
  return up === good ? 'better' : 'worse';
}

/** Position on a log scale between [min] and [max] as a fraction 0…1 (clamped). */
export function logPosition(value: number, min = 0.25, max = 16): number {
  const clamped = Math.min(max, Math.max(min, value));
  return (Math.log(clamped) - Math.log(min)) / (Math.log(max) - Math.log(min));
}
