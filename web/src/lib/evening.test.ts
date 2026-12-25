import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { DailyLogDto, DayUsualMealDto } from '../api/types.gen';
import { timestampAt } from './dates';
import { asUsual, dueMeals, eatenAt, isAnswered, isAsking, openMeals, randomId } from './evening';

const TODAY = '2026-11-20';

const log = (changes: Partial<DailyLogDto> = {}): DailyLogDto => ({
  id: 'd',
  date: TODAY,
  weightMorningKg: null,
  weightEveningKg: null,
  energyLevel: 1,
  sleepStartTime: null,
  firstDrinkTime: null,
  urinVolumeMl: null,
  urinSG: null,
  comment: null,
  symptomFree: null,
  thirst: null,
  nightRating: null,
  complaints: null,
  rev: 5,
  createdAt: 0,
  updatedAt: 0,
  ...changes,
});

const usual = (name: string, time: string, changes: Partial<DayUsualMealDto> = {}): DayUsualMealDto => ({
  meal: { id: name, name, time, foodIds: ['f1'], size: 'LARGE', preparation: null, rev: 1, createdAt: 0, updatedAt: 0 },
  mealEntryId: null,
  removed: false,
  ...changes,
});

describe('the evening answer', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(timestampAt(TODAY, '20:30'));
  });
  afterEach(() => vi.useRealTimers());

  it('is there when all three questions are answered', () => {
    expect(isAnswered(null)).toBe(false);
    expect(isAnswered(log())).toBe(false);
    expect(isAnswered(log({ thirst: 1 }))).toBe(false);
    expect(isAnswered(log({ thirst: 0, nightRating: 0, complaints: 0 }))).toBe(true);
  });

  it('is asked for today in the evening, and for the three days before', () => {
    const asking = (...dates: string[]) => dates.map((date) => isAsking(date, Date.now()));
    expect(asking('2026-11-21', TODAY, '2026-11-17', '2026-11-16')).toEqual([false, true, true, false]);
    vi.setSystemTime(timestampAt(TODAY, '16:59'));
    expect(asking(TODAY, '2026-11-19')).toEqual([false, true]);
    // Across the end of summer time, when a day has 25 hours.
    vi.setSystemTime(timestampAt('2026-10-27', '09:00'));
    expect(asking('2026-10-26', '2026-10-24', '2026-10-23')).toEqual([true, true, false]);
  });

  it('keeps what was said before when everything else was as usual', () => {
    expect(asUsual(null)).toEqual({ thirst: 0, nightRating: 0, complaints: 0 });
    expect(asUsual(log({ thirst: 1, complaints: -1 }))).toEqual({ thirst: 1, nightRating: 0, complaints: -1 });
  });

  it('enters usual meals whose time has come, and none that was taken out of the day', () => {
    const meals = [usual('Frühstück', '08:00', { mealEntryId: 'e1' }), usual('Mittagessen', '12:30', { removed: true }), usual('Abendessen', '18:30'), usual('Snack', '21:00')];
    const names = (list: DayUsualMealDto[]) => list.map((item) => item.meal.name);
    expect(names(openMeals(meals))).toEqual(['Mittagessen', 'Abendessen', 'Snack']);
    expect(names(dueMeals(meals, TODAY, Date.now()))).toEqual(['Abendessen']);
    expect(names(dueMeals(meals, '2026-11-19', Date.now()))).toEqual(['Abendessen', 'Snack']);
  });

  it('takes a click for a meal eaten just now, and much later for one at its usual time', () => {
    const now = Date.now();
    const at = (time: string, date = TODAY) => eatenAt(usual('Mahlzeit', time).meal, date, now);
    expect(at('18:31')).toBe(now);
    // Null: at its usual time, which the server works out.
    expect(at('18:30')).toBeNull();
    // Earlier than usual, never in the future.
    expect(at('22:00')).toBe(now);
    expect(at('22:00', '2026-11-19')).toBeNull();
  });

  it('makes ids the server accepts', () => {
    const ids = Array.from({ length: 50 }, randomId);
    for (const id of ids) expect(id).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
    expect(new Set(ids).size).toBe(50);
  });
});
