import { describe, expect, it } from 'vitest';
import { queryKeysFor } from './live';

describe('live updates', () => {
  it('refreshes the views a written table feeds, each once', () => {
    expect(queryKeysFor(['profile'])).toEqual([['profile'], ['reports']]);
    const keys = queryKeysFor(['drink_entries', 'meal_entries', 'food_items']) ?? [];
    expect(keys).toContainEqual(['day']);
    expect(keys).toContainEqual(['catalog']);
    expect(keys.filter((key) => JSON.stringify(key) === '["analysis"]')).toHaveLength(1);
  });

  it('refreshes everything for a table it does not know', () => {
    expect(queryKeysFor(['something_new'])).toBeNull();
  });
});
