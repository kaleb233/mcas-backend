import type { QueryKey } from '@tanstack/react-query';

/** Query keys the journal and its derived views use (same as the write hooks refresh). */
const ENTRY_KEYS: QueryKey[] = [['day'], ['days'], ['episodes'], ['timeline'], ['analysis'], ['overview'], ['challenges'], ['vitals']];

const KEYS_BY_TABLE: Record<string, QueryKey[]> = {
  drink_entries: ENTRY_KEYS,
  meal_entries: ENTRY_KEYS,
  medication_entries: ENTRY_KEYS,
  day_tags: ENTRY_KEYS,
  night_entries: ENTRY_KEYS,
  daily_logs: ENTRY_KEYS,
  symptom_entries: ENTRY_KEYS,
  episodes: ENTRY_KEYS,
  containers: [['catalog'], ['analysis']],
  food_items: [['catalog'], ['analysis']],
  tags: [['catalog'], ['analysis']],
  medication_defs: [['catalog'], ['analysis']],
  symptom_defs: [['catalog'], ['analysis']],
  lab_tests: [['catalog'], ['labs']],
  medication_schedules: [['schedules'], ['analysis'], ['challenges'], ['overview']],
  food_challenges: [['challenges'], ['overview']],
  lab_results: [['labs'], ['day']],
  attachments: [['attachments'], ['files'], ['day'], ['labs']],
  vital_entries: [['vitals'], ['day'], ['days'], ['timeline'], ['analysis']],
  stand_tests: [['vitals'], ['day']],
  profile: [['profile'], ['reports']],
};

/**
 * Queries to refresh after a live `change` event (written tables). An unknown table – a newer server – refreshes
 * everything (null).
 */
export function queryKeysFor(tables: string[]): QueryKey[] | null {
  const keys = new Map<string, QueryKey>();
  for (const table of tables) {
    const forTable = KEYS_BY_TABLE[table];
    if (!forTable) return null;
    for (const key of forTable) keys.set(JSON.stringify(key), key);
  }
  return [...keys.values()];
}
