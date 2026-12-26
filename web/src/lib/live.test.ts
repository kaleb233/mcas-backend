import { describe, expect, it } from 'vitest';
import { createRevTracker, queryKeysFor } from './live';

describe('live updates', () => {
  it('refreshes the views a written table feeds, each once', () => {
    expect(queryKeysFor(['profile'])).toEqual([['profile'], ['reports']]);
    const keys = queryKeysFor(['drink_entries', 'meal_entries', 'food_items']) ?? [];
    expect(keys).toContainEqual(['day']);
    expect(keys).toContainEqual(['catalog']);
    expect(keys.filter((key) => JSON.stringify(key) === '["analysis"]')).toHaveLength(1);
  });

  it('refreshes the day, too, when a usual meal changes', () => {
    expect(queryKeysFor(['usual_meals'])).toEqual([['catalog'], ['day']]);
  });

  it('refreshes the days of a trial, what counts as eaten, and trials when a day is judged', () => {
    const keys = queryKeysFor(['trials']);
    for (const key of [['trials'], ['day'], ['timeline'], ['analysis']]) expect(keys).toContainEqual(key);
    expect(queryKeysFor(['daily_logs'])).toContainEqual(['trials']);
    expect(queryKeysFor(['medication_schedules'])).toContainEqual(['trials']);
  });

  it('refreshes everything for a table it does not know', () => {
    expect(queryKeysFor(['something_new'])).toBeNull();
  });

  it('refreshes after a reconnect only if changes were missed', () => {
    const revs = createRevTracker();
    expect(revs.ready(10)).toBe(false);
    revs.change(12);
    expect(revs.ready(12)).toBe(false);
    expect(revs.ready(15)).toBe(true);
    // After a restore the rev can go down; that is a change too.
    expect(revs.ready(3)).toBe(true);
  });
});
