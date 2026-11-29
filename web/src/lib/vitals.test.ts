import type { TFunction } from 'i18next';
import { describe, expect, it } from 'vitest';
import type { DayVitalsDto } from '../api/types.gen';
import {
  abortMinute,
  canContinue,
  cleanReadings,
  clearDraft,
  clockAt,
  DRAFT_KEY,
  DRAFT_VERSION,
  formatClock,
  formatSigned,
  formatVitals,
  hasAlarm,
  loadDraft,
  MINUTE,
  nextPlanned,
  passedMark,
  planned,
  primaryPosition,
  readingIssues,
  saveDraft,
  setReading,
  vitalIssue,
  wakeLockAvailable,
  type StandTestDraft,
} from './vitals';

const t = ((key: string, values?: Record<string, string>) =>
  `${key}${values ? `(${Object.values(values).join('/')})` : ''}`) as unknown as TFunction;

const day = (...positions: [string, number][]): { vitals: DayVitalsDto[] } => ({
  vitals: positions.map(([position, count]) => ({ position, heartRate: 60, systolic: null, diastolic: null, spo2: null, count, duringReaction: 0 })),
});

function memoryStore() {
  const data = new Map<string, string>();
  return {
    getItem: (key: string) => data.get(key) ?? null,
    setItem: (key: string, value: string) => void data.set(key, value),
    removeItem: (key: string) => void data.delete(key),
    data,
  };
}

describe('measurements', () => {
  it('formats only the values that are there', () => {
    expect(formatVitals({ heartRate: 72, systolic: 118, diastolic: 76, spo2: 98 }, t, 'de')).toBe(
      'vitals.fmtPulse(72) · vitals.fmtBp(118/76) · vitals.fmtSpo2(98)',
    );
    expect(formatVitals({ heartRate: 67.5 }, t, 'de')).toBe('vitals.fmtPulse(67,5)');
    expect(formatVitals({ systolic: 118, diastolic: null }, t, 'en')).toBe('');
    expect(formatSigned(30.5, 'de')).toBe('+30,5');
    expect(formatSigned(-4, 'en')).toBe('−4');
  });

  it('checks blood pressure pairs and that something was entered', () => {
    expect(vitalIssue({ heartRate: 70 })).toBeNull();
    expect(vitalIssue({})).toBe('vitals.needOne');
    expect(vitalIssue({ systolic: 120 })).toBe('vitals.bpPair');
    expect(vitalIssue({ systolic: 80, diastolic: 85 })).toBe('vitals.bpPair');
    expect(vitalIssue({ systolic: 120, diastolic: 80 })).toBeNull();
  });

  it('picks the position with the most days, ties go to sitting', () => {
    expect(primaryPosition([])).toBeNull();
    expect(primaryPosition([day(['SUPINE', 2]), day(['SUPINE', 1], ['SITTING', 1])])).toBe('SUPINE');
    expect(primaryPosition([day(['SUPINE', 1]), day(['SITTING', 1])])).toBe('SITTING');
    expect(primaryPosition([day(['SITTING', 0]), day(['STANDING', 1])])).toBe('STANDING');
  });
});

describe('stand test plan and readings', () => {
  it('follows the measurement plan', () => {
    expect(planned('SUPINE', 7)).toEqual({ heartRate: false, bloodPressure: false });
    expect(planned('SUPINE', 8)).toEqual({ heartRate: true, bloodPressure: true });
    expect(planned('SUPINE', 9)).toEqual({ heartRate: true, bloodPressure: false });
    expect(planned('STANDING', 0)).toEqual({ heartRate: false, bloodPressure: false });
    expect(planned('STANDING', 3)).toEqual({ heartRate: true, bloodPressure: true });
    expect(planned('STANDING', 4)).toEqual({ heartRate: true, bloodPressure: false });
    expect(nextPlanned('SUPINE', 2)).toBe(8);
    expect(nextPlanned('STANDING', 10)).toBeNull();
  });

  it('upserts minutes and drops empty ones', () => {
    let readings = setReading([], 'STANDING', 3, { heartRate: 100 });
    readings = setReading(readings, 'SUPINE', 10, { heartRate: 70 });
    readings = setReading(readings, 'STANDING', 3, { systolic: 115, diastolic: 80 });
    expect(readings.map((r) => `${r.phase}${r.minute}`)).toEqual(['SUPINE10', 'STANDING3']);
    expect(readings[1]).toMatchObject({ heartRate: 100, systolic: 115, diastolic: 80 });
    readings = setReading(readings, 'SUPINE', 10, { heartRate: null });
    expect(readings).toHaveLength(1);
  });

  it('cleans readings for the server and finds problems', () => {
    const readings = [
      { phase: 'STANDING', minute: 5, symptoms: ['NAUSEA', 'DIZZINESS'] },
      { phase: 'SUPINE', minute: 8, heartRate: 70, systolic: 120 },
      { phase: 'STANDING', minute: 6 },
    ];
    const clean = cleanReadings(readings);
    expect(clean.map((r) => `${r.phase}${r.minute}`)).toEqual(['SUPINE8', 'STANDING5']);
    expect(clean[1].symptoms).toEqual(['DIZZINESS', 'NAUSEA']);
    expect(clean[0]).toMatchObject({ diastolic: null, spo2: null, symptoms: [] });
    expect(readingIssues(clean).map((r) => r.minute)).toEqual([8]);
    expect(hasAlarm(clean)).toBe(false);
    expect(hasAlarm([{ phase: 'STANDING', minute: 2, symptoms: ['DYSPNEA'] }])).toBe(true);
  });
});

describe('guided clock', () => {
  const start = 1_800_000_000_000;

  it('derives phase and minute from absolute times', () => {
    expect(clockAt({ startedAt: start, standingAt: null }, start + 30_000)).toEqual({ stage: 'SUPINE', phase: 'SUPINE', elapsed: 30_000, minute: 0 });
    expect(clockAt({ startedAt: start, standingAt: null }, start + 8 * MINUTE + 5_000).minute).toBe(8);
    expect(clockAt({ startedAt: start, standingAt: null }, start + 12 * MINUTE)).toMatchObject({ stage: 'STAND_UP', minute: 10 });
    const standingAt = start + 11 * MINUTE;
    expect(clockAt({ startedAt: start, standingAt }, standingAt + 3 * MINUTE + 1)).toMatchObject({ stage: 'STANDING', phase: 'STANDING', minute: 3 });
    expect(clockAt({ startedAt: start, standingAt }, standingAt + 25 * MINUTE)).toMatchObject({ stage: 'DONE', minute: 10 });
    expect(clockAt({ startedAt: start, standingAt: null }, start - 5_000).elapsed).toBe(0);
  });

  it('beeps once after a jump over several minutes, not at the phase change', () => {
    const times = { startedAt: start, standingAt: null };
    const before = clockAt(times, start + 2 * MINUTE + 10_000);
    const sameMinute = clockAt(times, start + 2 * MINUTE + 40_000);
    const afterLock = clockAt(times, start + 6 * MINUTE + 1_000);
    expect(passedMark(null, before)).toBe(false);
    expect(passedMark(before, sameMinute)).toBe(false);
    expect(passedMark(sameMinute, afterLock)).toBe(true);
    const standing = clockAt({ startedAt: start, standingAt: start + 11 * MINUTE }, start + 11 * MINUTE + 1_000);
    expect(passedMark(clockAt(times, start + 11 * MINUTE), standing)).toBe(false);
    expect(abortMinute(standing)).toBe(0);
    expect(abortMinute(before)).toBeNull();
  });

  it('formats the clock', () => {
    expect(formatClock(0)).toBe('0:00');
    expect(formatClock(9 * MINUTE + 59_900)).toBe('9:59');
  });
});

describe('draft', () => {
  const draft: StandTestDraft = {
    version: DRAFT_VERSION,
    protocol: 'NASA_LEAN',
    date: '2026-11-20',
    startedAt: 1_800_000_000_000,
    standingAt: null,
    readings: [{ phase: 'SUPINE', minute: 8, heartRate: 70 }],
  };

  it('round-trips and rejects other versions or broken data', () => {
    const store = memoryStore();
    saveDraft(draft, store);
    expect(loadDraft(store)).toEqual(draft);
    store.setItem(DRAFT_KEY, JSON.stringify({ ...draft, version: 99 }));
    expect(loadDraft(store)).toBeNull();
    store.setItem(DRAFT_KEY, '{broken');
    expect(loadDraft(store)).toBeNull();
    clearDraft(store);
    expect(store.data.size).toBe(0);
  });

  it('survives a storage that throws', () => {
    const throwing = {
      getItem: () => {
        throw new Error('denied');
      },
      setItem: () => {
        throw new Error('full');
      },
      removeItem: () => {
        throw new Error('denied');
      },
    };
    expect(() => saveDraft(draft, throwing)).not.toThrow();
    expect(loadDraft(throwing)).toBeNull();
    expect(() => clearDraft(throwing)).not.toThrow();
    expect(loadDraft(null)).toBeNull();
  });

  it('can be continued only while its phase plausibly runs', () => {
    expect(canContinue(draft, draft.startedAt + 20 * MINUTE)).toBe(true);
    expect(canContinue(draft, draft.startedAt + 2 * 60 * MINUTE)).toBe(false);
    const standing = { ...draft, standingAt: draft.startedAt + 11 * MINUTE };
    expect(canContinue(standing, standing.standingAt + 12 * MINUTE)).toBe(true);
    expect(canContinue(standing, standing.standingAt + 16 * MINUTE)).toBe(false);
  });
});

describe('wake lock', () => {
  it('is only available in a secure context with the API', () => {
    expect(wakeLockAvailable({ isSecureContext: true, navigator: { wakeLock: {} } })).toBe(true);
    expect(wakeLockAvailable({ isSecureContext: false, navigator: { wakeLock: {} } })).toBe(false);
    expect(wakeLockAvailable({ isSecureContext: true, navigator: {} })).toBe(false);
  });
});
