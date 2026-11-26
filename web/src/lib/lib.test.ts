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
