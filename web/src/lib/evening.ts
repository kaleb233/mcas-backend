import type { DailyLogDto, DayUsualMealDto, UsualMealDto } from '../api/types.gen';
import { timestampAt, today } from './dates';

/** What the evening answer says about a day against the person's usual ones: -1 less or better, 0 as usual, 1 more or worse. */
export const RATING_FIELDS = ['thirst', 'nightRating', 'complaints'] as const;
export type RatingField = (typeof RATING_FIELDS)[number];
export type Ratings = Record<RatingField, number>;

/** For this long after a day the journal asks about it; what is entered later comes from memory, so it only offers to. */
const ASKING_DAYS = 3;
/** Before that, today has too much ahead of it to be summed up. */
const EVENING = '17:00';
const HOUR = 3_600_000;

export function isAnswered(log: DailyLogDto | null): boolean {
  return RATING_FIELDS.every((field) => log?.[field] != null);
}

/** Whether the journal asks how [date] was: today in the evening, and the days just before. */
export function isAsking(date: string, now: number): boolean {
  if (date === today()) return now >= timestampAt(date, EVENING);
  const days = (Date.parse(today()) - Date.parse(date)) / (24 * HOUR);
  return days > 0 && days <= ASKING_DAYS;
}

/** "Everything else as usual": what was said about the day already stays. */
export function asUsual(log: DailyLogDto | null): Ratings {
  return { thirst: log?.thirst ?? 0, nightRating: log?.nightRating ?? 0, complaints: log?.complaints ?? 0 };
}

/** Usual meals without an entry on the day. */
export function openMeals(usual: DayUsualMealDto[]): DayUsualMealDto[] {
  return usual.filter((item) => item.mealEntryId === null);
}

/** What "yes" enters: usual meals without an entry whose time has come, but not one that was taken out of this day. */
export function dueMeals(usual: DayUsualMealDto[], date: string, now: number): DayUsualMealDto[] {
  return openMeals(usual).filter((item) => !item.removed && timestampAt(date, item.meal.time) <= now);
}

/**
 * When a usual meal was eaten that is entered with one click: just now, up to two hours after its usual time; later than
 * that, or on another day, at its usual time (null: the server knows when that was).
 */
export function eatenAt(meal: UsualMealDto, date: string, now: number): number | null {
  return date === today() && now < timestampAt(date, meal.time) + 2 * HOUR ? now : null;
}

/** A random UUID. `crypto.randomUUID` is missing without HTTPS, which is how many reach their server at home. */
export function randomId(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = [...bytes].map((byte) => byte.toString(16).padStart(2, '0')).join('');
  return [hex.slice(0, 8), hex.slice(8, 12), hex.slice(12, 16), hex.slice(16, 20), hex.slice(20)].join('-');
}
