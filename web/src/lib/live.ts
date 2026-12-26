import type { QueryKey } from '@tanstack/react-query';

/** Query keys the journal and its derived views use (same as the write hooks refresh). */
const ENTRY_KEYS: QueryKey[] = [['day'], ['days'], ['episodes'], ['timeline'], ['analysis'], ['overview'], ['challenges'], ['trials'], ['vitals']];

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
  // A day says which usual meals it has.
  usual_meals: [['catalog'], ['day']],
  lab_tests: [['catalog'], ['labs']],
  // The intakes of the standing medication are worked out from the phases, wherever a day is shown.
  medication_schedules: [['schedules'], ['day'], ['days'], ['timeline'], ['analysis'], ['challenges'], ['trials'], ['overview'], ['vitals']],
  intake_exceptions: [['day'], ['days'], ['timeline'], ['analysis'], ['challenges'], ['trials'], ['vitals']],
  food_challenges: [['challenges'], ['overview'], ['trials']],
  // What is tried counts as eaten or taken, and shows on its days.
  trials: [['trials'], ['day'], ['days'], ['timeline'], ['analysis'], ['challenges'], ['overview'], ['vitals']],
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

/**
 * Remembers the newest rev a stream reported. A `ready` with another rev after a reconnect (server restart, laptop
 * asleep, tab was hidden) means changes were missed while the stream was down: refresh everything.
 */
export function createRevTracker() {
  let last: number | null = null;
  return {
    /** True if changes were missed since the last event. */
    ready(rev: number): boolean {
      const missed = last !== null && rev !== last;
      last = rev;
      return missed;
    },
    change(rev: number) {
      last = rev;
    },
  };
}
