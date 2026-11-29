import { describe, expect, it } from 'vitest';
import type { LabResultDto, TryptaseRuleDto } from '../api/types.gen';
import {
  flagOf,
  formatLabValue,
  formatReference,
  labTestName,
  latestOf,
  parseDecimal,
  parseReferenceInput,
  parseValueInput,
  ruleFormula,
} from './labs';

const result = (changes: Partial<LabResultDto> = {}): LabResultDto => ({
  id: 'r1',
  labTestId: 't1',
  date: '2026-11-02',
  timestamp: null,
  value: 5.1,
  comparator: null,
  valueText: null,
  unit: 'µg/l',
  refLow: null,
  refHigh: null,
  refText: null,
  context: 'ROUTINE',
  episodeId: null,
  attachmentId: null,
  comment: null,
  rev: 1,
  createdAt: 0,
  updatedAt: 0,
  ...changes,
});

describe('labs', () => {
  it('reads values as typed on a report', () => {
    expect(parseValueInput('9,4')).toEqual({ value: 9.4, comparator: null, valueText: null });
    expect(parseValueInput('< 1,0')).toEqual({ value: 1, comparator: '<', valueText: null });
    expect(parseValueInput('≥200')).toEqual({ value: 200, comparator: '>=', valueText: null });
    expect(parseValueInput('negativ')).toEqual({ value: null, comparator: null, valueText: 'negativ' });
    expect(parseValueInput('  ')).toBeNull();
    expect(parseDecimal('11,4')).toBe(11.4);
    expect(parseDecimal('11.4.2')).toBeNull();
  });

  it('keeps the reference text and reads bounds where it can', () => {
    expect(parseReferenceInput('3–11')).toEqual({ refLow: 3, refHigh: 11, refText: '3–11' });
    expect(parseReferenceInput('3 - 11,5')).toEqual({ refLow: 3, refHigh: 11.5, refText: '3 - 11,5' });
    expect(parseReferenceInput('< 11,4')).toEqual({ refLow: null, refHigh: 11.4, refText: '< 11,4' });
    expect(parseReferenceInput('bis 5')).toEqual({ refLow: null, refHigh: 5, refText: 'bis 5' });
    expect(parseReferenceInput('> 10')).toEqual({ refLow: 10, refHigh: null, refText: '> 10' });
    expect(parseReferenceInput('negativ')).toEqual({ refLow: null, refHigh: null, refText: 'negativ' });
    expect(parseReferenceInput('')).toEqual({ refLow: null, refHigh: null, refText: null });
  });

  it('formats values and references in the user locale', () => {
    expect(formatLabValue(result({ value: 9.4 }), 'de')).toBe('9,4');
    expect(formatLabValue(result({ value: 1, comparator: '<=' }), 'de')).toBe('≤ 1');
    expect(formatLabValue(result({ value: null, valueText: 'negativ' }), 'de')).toBe('negativ');
    expect(formatReference(result({ refLow: 3, refHigh: 11 }), 'en')).toBe('3–11');
    expect(formatReference(result({ refHigh: 11.4, refText: '< 11,4' }), 'en')).toBe('< 11,4');
  });

  it('flags like the server', () => {
    expect(flagOf(result({ value: 12, refHigh: 11.4 }))).toBe('HIGH');
    expect(flagOf(result({ value: 2, refLow: 3 }))).toBe('LOW');
    expect(flagOf(result({ value: 3, comparator: '<', refLow: 3 }))).toBe('LOW');
    expect(flagOf(result({ value: 4, comparator: '<', refLow: 3 }))).toBeNull();
    expect(flagOf(result({ value: 11.4, refHigh: 11.4 }))).toBeNull();
  });

  it('uses the newest value of a test for pre-filling', () => {
    const older = result({ id: 'a', date: '2026-10-01' });
    const newer = result({ id: 'b', date: '2026-11-01', timestamp: null });
    const other = result({ id: 'c', labTestId: 't2', date: '2026-12-01' });
    expect(latestOf([newer, older, other], 't1')?.id).toBe('b');
  });

  it('shows the tryptase formula with the numbers used', () => {
    const rule = {
      baseline: { threshold: 8.12, value: 5.1, thresholdComparator: null },
    } as unknown as TryptaseRuleDto;
    expect(ruleFormula(rule, 'de')).toBe('1,2 × 5,1 + 2 = 8,12');
    const limit = { baseline: { threshold: 3.2, value: 1, thresholdComparator: '<' } } as unknown as TryptaseRuleDto;
    expect(ruleFormula(limit, 'en')).toBe('1.2 × < 1 + 2 = < 3.2');
  });

  it('names built-in tests by their localized key', () => {
    const t = ((key: string) => `#${key}`) as never;
    expect(labTestName({ name: null, seedKey: 'tryptase' }, t)).toBe('#labTests.tryptase');
    expect(labTestName({ name: 'Ferritin', seedKey: null }, t)).toBe('Ferritin');
  });
});
