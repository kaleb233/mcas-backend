import { describe, expect, it } from 'vitest';
import { contrastText, energyColor, formatSg } from './colors';
import { dateRange, nightTimestamp, shiftDate, timestampAt } from './dates';
import { average, movingAverage, round } from './stats';

describe('stats', () => {
  it('moving average skips gaps and needs half a window of data', () => {
    const result = movingAverage([1, null, 3, 5, null, null, null, null, null], 4);
    expect(result[0]).toBeNull();
    expect(result[2]).toBe(2);
    expect(result[3]).toBe(3);
    expect(result[8]).toBeNull();
  });

  it('average ignores missing values', () => {
    expect(average([1, null, 2, undefined, 3])).toBe(2);
    expect(average([null])).toBeNull();
    expect(round(2.345, 2)).toBe(2.35);
  });
});

describe('dates', () => {
  it('shifts and enumerates ISO dates across month ends', () => {
    expect(shiftDate('2026-02-28', 1)).toBe('2026-03-01');
    expect(dateRange('2026-12-30', '2027-01-02')).toEqual(['2026-12-30', '2026-12-31', '2027-01-01', '2027-01-02']);
  });

  it('puts early-morning night wake-ups on the following day', () => {
    expect(nightTimestamp('2026-11-20', '03:15')).toBe(timestampAt('2026-11-21', '03:15'));
    expect(nightTimestamp('2026-11-20', '23:40')).toBe(timestampAt('2026-11-20', '23:40'));
  });
});

describe('colors', () => {
  it('maps energy levels like the app and clamps out-of-range values', () => {
    expect(energyColor(-3, false)).toBe('#C62828');
    expect(energyColor(3, true)).toBe('#81C784');
    expect(energyColor(9, false)).toBe('#2E7D32');
    expect(energyColor(null, false)).toBe('#E0E0E0');
  });

  it('picks readable text colours and formats SG with a decimal comma', () => {
    expect(contrastText('#2E7D32')).toBe('#ffffff');
    expect(contrastText('#FFE082')).toBe('rgba(0,0,0,0.8)');
    expect(formatSg(1.015)).toBe('1,015');
  });
});

describe('symptoms', () => {
  it('cycles severity mild → moderate → severe → off', async () => {
    const { nextSeverity } = await import('./symptoms');
    expect([0, 1, 2, 3].map(nextSeverity)).toEqual([1, 2, 3, 0]);
  });

  it('computes burden as the sum of the worst severity per organ system', async () => {
    const { burden } = await import('./symptoms');
    expect(
      burden([
        { organSystem: 'SKIN', severity: 2 },
        { organSystem: 'SKIN', severity: 3 },
        { organSystem: 'GI', severity: 1 },
      ]),
    ).toBe(4);
    expect(burden([])).toBe(0);
  });
});

describe('analysis', () => {
  it('labels analysis keys from the catalog and the dictionary', async () => {
    const { keyLabel } = await import('./analysis');
    const t = ((key: string) => `t:${key}`) as unknown as Parameters<typeof keyLabel>[2];
    const catalog = { foods: [{ id: 'f1', name: 'Tomate' }], tags: [{ id: 'g1', name: 'Stress' }] } as unknown as Parameters<typeof keyLabel>[1];
    expect(keyLabel('food:f1', catalog, t)).toBe('Tomate');
    expect(keyLabel('tag:g1', catalog, t)).toBe('Stress');
    expect(keyLabel('flag:histamine', catalog, t)).toBe('t:analysis.flags.histamine');
    expect(keyLabel('prep:LEFTOVER', catalog, t)).toBe('t:entry.preparations.LEFTOVER');
    expect(keyLabel('night:wakes', catalog, t)).toBe('t:analysis.days.features.NIGHT_WAKES');
  });

  it('formats latencies and percentages for people', async () => {
    const { formatMinutes, formatPercent } = await import('./analysis');
    expect(formatMinutes(42)).toBe('40 min');
    expect(formatMinutes(150)).toBe('2 h 30 min');
    expect(formatMinutes(181)).toBe('3 h');
    expect(formatPercent(0.183, 'de')).toBe('18\u00a0%');
    expect(formatPercent(0.034, 'en')).toBe('3.4%');
  });

  it('judges a change by whether up is good for that measure', async () => {
    const { trend } = await import('./analysis');
    expect(trend('energy', 1.2, 0.4)).toBe('better');
    expect(trend('reactions', 4, 2)).toBe('worse');
    expect(trend('burden', 1.0, 1.02)).toBe('same');
    expect(trend('fluid', null, 2000)).toBe('neutral');
  });

  it('places ratios on a log scale around 1', async () => {
    const { logPosition } = await import('./analysis');
    expect(logPosition(1)).toBeCloseTo(1 / 3, 5);
    expect(logPosition(0.01)).toBe(0);
    expect(logPosition(100)).toBe(1);
  });
});
