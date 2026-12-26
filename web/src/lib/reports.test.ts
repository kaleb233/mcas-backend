import { describe, expect, it } from 'vitest';
import { de } from '../i18n/de';
import { en } from '../i18n/en';
import { clearJob, defaultJob, fitWhole, JOB_KEY, loadJob, periodFrom, REPORT_SECTIONS, reportTitle, saveJob } from './reports';

function memoryStore() {
  const data = new Map<string, string>();
  return {
    getItem: (key: string) => data.get(key) ?? null,
    setItem: (key: string, value: string) => void data.set(key, value),
    removeItem: (key: string) => void data.delete(key),
    data,
  };
}

describe('report job', () => {
  it('counts presets back from the last day', () => {
    expect(periodFrom('2026-11-20', 3)).toBe('2026-08-21');
    expect(periodFrom('2026-03-31', 1)).toBe('2026-03-01');
    const job = defaultJob('2026-11-20');
    expect(job.from).toBe('2026-08-21');
    expect(job.sections).toEqual([...REPORT_SECTIONS]);
    expect(job.includeNotes).toBe(false);
    expect(job.photoIds).toEqual([]);
  });

  it('round-trips, drops unknown sections and survives broken or missing storage', () => {
    const store = memoryStore();
    saveJob({ ...defaultJob('2026-11-20'), sections: ['labs', 'summary'], photoIds: ['p1'], concerns: 'Frage' }, store);
    expect(loadJob(store)).toMatchObject({ sections: ['summary', 'labs'], photoIds: ['p1'], concerns: 'Frage' });
    store.setItem(JOB_KEY, JSON.stringify({ ...defaultJob('2026-11-20'), sections: ['summary', 'secret'] }));
    expect(loadJob(store)?.sections).toEqual(['summary']);
    store.setItem(JOB_KEY, JSON.stringify({ version: 2 }));
    expect(loadJob(store)).toBeNull();
    store.setItem(JOB_KEY, '{');
    expect(loadJob(store)).toBeNull();
    clearJob(store);
    expect(store.data.size).toBe(0);
    expect(loadJob(null)).toBeNull();
    const throwing = { getItem: () => { throw new Error('x'); }, setItem: () => { throw new Error('x'); }, removeItem: () => { throw new Error('x'); } };
    expect(() => saveJob(defaultJob('2026-11-20'), throwing)).not.toThrow();
    expect(() => clearJob(throwing)).not.toThrow();
  });

  it('keeps whole entries and counts the rest', () => {
    expect(fitWhole(['a', 'b', 'c'], 2)).toEqual({ shown: ['a', 'b'], hidden: 1 });
    expect(fitWhole(['a'], 2)).toEqual({ shown: ['a'], hidden: 0 });
    expect(reportTitle('Arztbericht', '2026-08-21', '2026-11-20')).toBe('Arztbericht 2026-08-21 – 2026-11-20');
  });
});

/** Report, profile, card and trials never judge with these words (ADR 0008, 0025). */
describe('wording', () => {
  const texts = (value: unknown): string[] =>
    typeof value === 'string' ? [value] : value && typeof value === 'object' ? Object.values(value).flatMap(texts) : [];

  it('has no verdict words in German', () => {
    const forbidden = /\b(positiv|negativ|normal|unauffällig|durch)\b/i;
    for (const text of [...texts(de.reports), ...texts(de.profile), ...texts(de.card), ...texts(de.trials)]) expect(text).not.toMatch(forbidden);
  });

  it('has no verdict words in English', () => {
    const forbidden = /\b(positive|negative|normal|unremarkable|caused by)\b/i;
    for (const text of [...texts(en.reports), ...texts(en.profile), ...texts(en.card), ...texts(en.trials)]) expect(text).not.toMatch(forbidden);
  });
});
