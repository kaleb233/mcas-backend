import dayjs from 'dayjs';
import type { TFunction } from 'i18next';
import { describe, expect, it } from 'vitest';
import type { ScheduleDto, StandingIntakeDto } from '../api/types.gen';
import {
  broughtAlong,
  byMedication,
  byPlan,
  byTime,
  canCount,
  cleanTimes,
  countsAlready,
  countsSince,
  isDifferent,
  isTaken,
  latestResume,
  nextTime,
  planText,
  regularMedication,
  regularMedications,
  samePlan,
  switchedOff,
  withoutEntry,
} from './standing';

const phase = (changes: Partial<ScheduleDto> = {}): ScheduleDto => ({
  id: 'p1',
  medicationDefId: 'm1',
  startDate: '2026-11-01',
  endDate: null,
  dose: 10,
  timesPerDay: 1,
  rampUpDays: 0,
  comment: null,
  rev: 5,
  createdAt: 0,
  updatedAt: 0,
  times: ['22:00'],
  everyDays: 1,
  countsFrom: 1,
  countsUntil: 0,
  paused: false,
  ...changes,
});

const TODAY = '2026-11-20';
const state = (...phases: Partial<ScheduleDto>[]) => {
  const result = regularMedication(phases.map((changes, index) => phase({ id: `p${index + 1}`, rev: 5 + index, ...changes })), TODAY);
  return [result.state, result.phase.id, result.planned.map((item) => item.id), result.rev];
};

describe('where a regular medication stands', () => {
  it('runs, also on its last day, unless it was switched off', () => {
    expect(state({})).toEqual(['RUNNING', 'p1', [], 5]);
    expect(state({ endDate: TODAY })).toEqual(['RUNNING', 'p1', [], 5]);
    expect(state({ endDate: TODAY, countsUntil: 9, paused: true })).toEqual(['PAUSED', 'p1', [], 5]);
    expect(state({ endDate: TODAY, countsUntil: 9 })).toEqual(['ENDED', 'p1', [], 5]);
  });

  it('knows what comes next', () => {
    expect(state({ endDate: '2026-11-30' }, { startDate: '2026-12-01', dose: 20 })).toEqual(['RUNNING', 'p1', ['p2'], 6]);
    expect(state({ endDate: '2026-11-18', countsUntil: 9 }, { startDate: '2026-12-01' })).toEqual(['PAUSED', 'p1', ['p2'], 6]);
    expect(state({ startDate: '2026-12-05' }, { startDate: '2026-12-01' })).toEqual(['PLANNED', 'p2', ['p2', 'p1'], 6]);
    expect(state({ endDate: '2026-10-31' }, { startDate: '2026-12-01' })).toEqual(['PLANNED', 'p2', ['p2'], 6]);
  });

  it('ended when the last phase is over', () => {
    expect(state({ endDate: '2026-11-10' }, { startDate: '2026-11-11', endDate: '2026-11-19' })).toEqual(['ENDED', 'p2', [], 6]);
  });

  it('sorts by state and name', () => {
    const list = [phase({ id: 'a', medicationDefId: 'zinc' }), phase({ id: 'b', medicationDefId: 'aspirin' }), phase({ id: 'c', medicationDefId: 'alpha', endDate: '2026-11-02' })];
    expect(regularMedications(list, TODAY, (id) => id).map((item) => item.medicationId)).toEqual(['aspirin', 'zinc', 'alpha']);
  });
});

describe('plan and intakes', () => {
  it('is not taken regularly any more on the day it was switched off', () => {
    const off = [phase({ endDate: '2026-11-10', countsUntil: new Date('2026-11-10T12:00').getTime() }), phase({ id: 'p2', startDate: '2026-11-15' })];
    expect(['2026-10-31', '2026-11-01', '2026-11-09', '2026-11-10', '2026-11-12', '2026-11-15'].map((day) => isTaken(off, 'm1', day))).toEqual([false, true, true, false, false, true]);
    expect(isTaken(off, 'm2', '2026-11-05')).toBe(false);
  });

  it('compares two phases by what is taken', () => {
    expect(samePlan(phase(), phase({ id: 'p2', startDate: '2026-12-01', rampUpDays: 7 }))).toBe(true);
    for (const other of [{ dose: 5 }, { times: ['08:00'] }, { everyDays: 2 }, { timesPerDay: 3 }]) expect(samePlan(phase(), phase(other))).toBe(false);
  });

  const t = ((key: string, values?: { value: number }) => `${key}${values ? `(${values.value})` : ''}`) as unknown as TFunction;

  it('says dose, times and rhythm', () => {
    expect(planText(phase({ dose: 2.5, times: ['08:00', '22:00'] }), 'mg', t, 'de')).toBe('2,5 mg · 08:00, 22:00');
    expect(planText(phase({ times: [], timesPerDay: 4, everyDays: 2 }), 'mg', t, 'de')).toBe('10 mg · therapy.perDay(4) · therapy.everyDays(2)');
    expect(planText(phase({ dose: null, everyDays: 7 }), 'mg', t, 'de')).toBe('22:00 · therapy.weekly');
    expect(planText({ dose: null, timesPerDay: null }, 'mg', t, 'de')).toBe('–');
  });

  const intake = (medicationDefId: string, timestamp: number, changes: Partial<StandingIntakeDto> = {}): StandingIntakeDto => ({
    medicationDefId,
    scheduleId: 'p1',
    date: TODAY,
    time: '22:00',
    timestamp,
    taken: true,
    dose: 10,
    plannedDose: 10,
    notedTime: '22:00',
    rev: 0,
    ...changes,
  });
  const hour = 3_600_000;

  it('puts what is due at the same time into one row, the earliest first', () => {
    const rows = byTime([intake('b', 22 * hour, { time: '22:00' }), intake('a', 8 * hour, { time: '08:00' }), intake('a', 22 * hour, { time: '22:00' }), intake('b', 8 * hour, { time: '08:00' })]);
    expect(rows.map((row) => [row.time, row.timestamp, row.intakes.map((item) => item.medicationDefId)])).toEqual([
      ['08:00', 8 * hour, ['a', 'b']],
      ['22:00', 22 * hour, ['b', 'a']],
    ]);
  });

  it('has one line per medication', () => {
    const lines = byMedication([intake('b', 3 * hour), intake('a', 2 * hour), intake('b', hour)]);
    expect(lines.map((line) => [line.medicationId, line.intakes.map((item) => item.timestamp / hour)])).toEqual([
      ['b', [1, 3]],
      ['a', [2]],
    ]);
    expect([intake('a', 0), intake('a', 0, { taken: false, dose: null }), intake('a', 0, { dose: 5 })].map(isDifferent)).toEqual([false, true, true]);
  });

  it('notices an entry for an intake that counts already', () => {
    const intakes = [intake('a', 10 * hour), intake('a', 13 * hour), intake('b', 11 * hour), intake('a', 20 * hour, { taken: false })];
    expect(countsAlready(intakes, 'a', 12 * hour)?.timestamp).toBe(13 * hour);
    expect(countsAlready(intakes, 'a', 16 * hour)).toBeUndefined();
    expect(countsAlready(intakes, 'a', 20 * hour)).toBeUndefined();
    expect(countsAlready(intakes, null, 10 * hour)).toBeUndefined();
  });

  it('keeps what a phase has counted, however long ago it ended', () => {
    expect(canCount(phase(), '2026-11-10', TODAY)).toBe(true);
    // Set up for the past, or never counting: its entries tell about it.
    for (const other of [undefined, phase({ countsFrom: 0 })]) {
      expect(canCount(other, '2026-11-19', TODAY)).toBe(false);
      for (const end of [TODAY, '2026-12-01', null]) expect(canCount(other, end, TODAY)).toBe(true);
    }
  });

  it('names every planned dose before a reaction', () => {
    const lines = byPlan([intake('a', 10 * hour), intake('b', 11 * hour), intake('a', 34 * hour, { dose: 20, plannedDose: 20 }), intake('a', 58 * hour, { dose: 5, plannedDose: 20 })]);
    expect(lines.map((line) => [line.medicationId, line.dose, line.intakes.length])).toEqual([['a', 10, 1], ['a', 20, 2], ['b', 10, 1]]);
  });

  it('knows until when a medication can come back', () => {
    const latest = (...phases: Partial<ScheduleDto>[]) => latestResume(regularMedication(phases.map((changes, index) => phase({ id: `p${index}`, ...changes })), TODAY));
    expect(latest({})).toBeNull();
    expect(latest({ endDate: TODAY })).toBe(TODAY);
    // Another dose from tomorrow on: that goes on, so a pause may reach into it.
    expect(latest({ endDate: TODAY }, { startDate: '2026-11-21' })).toBeNull();
    expect(latest({ endDate: '2026-11-18', countsUntil: 5 }, { startDate: '2026-11-25', endDate: '2026-12-24' })).toBe('2026-12-24');
    expect(latest({ endDate: '2026-11-18', countsUntil: 5, paused: true })).toBeNull();
  });

  it('takes the usual dose of another medication, but never what was typed', () => {
    expect(broughtAlong('', null, 10)).toBe(10);
    expect(broughtAlong(10, 10, 200)).toBe(200);
    expect(broughtAlong(10, 10, null)).toBe('');
    expect(broughtAlong(7.5, 10, 200)).toBe(7.5);
  });

  it('cleans the times of the form', () => {
    expect(cleanTimes(['22:00', '', '08:00', '22:00', '25:00', '8:00'])).toEqual(['08:00', '22:00']);
    expect([[], ['08:00'], ['08:00', '22:00', '12:00', '18:00']].map(nextTime)).toEqual(['08:00', '22:00', '00:00']);
  });
});

describe('countsSince', () => {
  const at = (time: string) => dayjs(`2026-12-26T${time}`).valueOf();
  /** The planned times of the day that count by themselves when the medication is set up at ten to five. */
  const counting = (planned: string[], entered: string[]) => planned.filter((time) => at(time) >= countsSince(entered.map(at), at('16:50')));

  it('counts all of the day on which it is set up', () => {
    expect(counting(['00:00', '08:00', '22:00'], [])).toEqual(['00:00', '08:00', '22:00']);
  });

  it('does not count twice what was entered that day', () => {
    expect(counting(['08:00', '14:00', '22:00'], ['08:05'])).toEqual(['14:00', '22:00']);
    expect(counting(['08:00', '14:00', '22:00'], ['07:20', '14:10'])).toEqual(['22:00']);
    // Taken late, or early: it is that intake all the same.
    expect(counting(['08:00', '22:00'], ['11:00'])).toEqual(['22:00']);
    expect(counting(['08:00', '18:00'], ['16:00'])).toEqual([]);
  });
});

describe('withoutEntry', () => {
  const entries = (changes: Partial<ScheduleDto> = {}) => phase({ countsFrom: 0, times: [], ...changes });
  const missing = (phases: ScheduleDto[], known: string[] = []) =>
    withoutEntry(regularMedications(phases, '2026-11-20', (id) => id), '2026-11-20', new Set(known)).map((item) => item.medicationId);

  it('names what is taken but counts with entries only, until it is entered', () => {
    expect(missing([entries(), phase({ id: 'p2', medicationDefId: 'm2' })])).toEqual(['m1']);
    expect(missing([entries()], ['m1'])).toEqual([]);
  });

  it('says nothing about what is over, off or not due that day', () => {
    expect(missing([entries({ endDate: '2026-11-19' })])).toEqual([]);
    expect(missing([entries({ countsUntil: 5, paused: true })])).toEqual([]);
    expect(missing([entries({ startDate: '2026-11-21' })])).toEqual([]);
    expect(missing([entries({ startDate: '2026-11-19', everyDays: 2 })])).toEqual([]);
    expect(missing([entries({ startDate: '2026-11-18', everyDays: 2 })])).toEqual(['m1']);
  });
});

describe('switchedOff', () => {
  const at = (day: string) => dayjs(`${day}T09:00`).valueOf();
  const off = (phases: ScheduleDto[]) => switchedOff(regularMedications(phases, '2026-11-20', (id) => id), '2026-11-20').map((item) => item.medicationId);

  it('names what was paused that day, with or without a day to come back', () => {
    expect(off([phase({ endDate: '2026-11-20', countsUntil: at('2026-11-20'), paused: true })])).toEqual(['m1']);
    expect(off([phase({ endDate: '2026-11-20', countsUntil: at('2026-11-20') }), phase({ id: 'p2', startDate: '2026-11-27' })])).toEqual(['m1']);
  });

  it('says nothing about an earlier pause, about what has ended and about what is taken', () => {
    expect(off([phase({ endDate: '2026-11-12', countsUntil: at('2026-11-12'), paused: true })])).toEqual([]);
    expect(off([phase({ endDate: '2026-11-20', countsUntil: at('2026-11-20') })])).toEqual([]);
    expect(off([phase()])).toEqual([]);
  });
});
