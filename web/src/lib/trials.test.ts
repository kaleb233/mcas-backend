import { beforeAll, describe, expect, it } from 'vitest';
import type { CatalogDto, SafetyReasonDto, ScheduleDto, TrialDayDto, TrialDto, TrialGroupDto, TrialPartDto, TrialResultDto } from '../api/types.gen';
import { reasonText } from '../features/challenges/parts';
import i18n from '../i18n';
import { de } from '../i18n/de';
import {
  currentOf,
  fitsPlan,
  hasEvenings,
  isCritical,
  isEnergyOnly,
  isOver,
  isOpen,
  lastDay,
  lengthOf,
  overOf,
  portionOf,
  resultWords,
  toleranceOf,
  TRIAL_KINDS,
  trialFacts,
  trialInput,
  trialName,
  triedFoods,
  triedMedications,
  valueOf,
  verdictsOf,
} from './trials';

const trial = (changes: Partial<TrialDto> = {}): TrialDto => ({
  id: 't1',
  kind: 'FOOD',
  foodItemId: 'f1',
  medicationDefId: null,
  title: null,
  dose: null,
  times: [],
  everyDays: 1,
  startDate: '2026-10-24',
  endDate: '2026-10-28',
  beginsAt: null,
  endsAt: null,
  amount: '1 Portion',
  time: '12:30',
  skippedDates: [],
  verdict: null,
  safetyConfirmedAt: null,
  held: false,
  comment: null,
  rev: 7,
  createdAt: 0,
  updatedAt: 0,
  ...changes,
});

const catalog = {
  foods: [{ id: 'f1', name: 'Tomate' }],
  medications: [{ id: 'm1', name: 'Famotidin', unit: 'mg' }],
} as unknown as CatalogDto;

const group = (result: TrialResultDto, changes: Partial<TrialGroupDto> = {}): TrialGroupDto => ({
  trials: [trial()],
  trialId: 't1',
  state: 'OVER',
  result,
  verdict: null,
  safety: { required: false, confirmed: false, reasons: [] },
  ...changes,
});

describe('trials', () => {
  beforeAll(() => i18n.changeLanguage('de'));
  const t = i18n.t;

  it('counts days including both ends, also over a change of the clocks', () => {
    expect(lastDay('2026-10-24', 5)).toBe('2026-10-28');
    expect(lastDay('2026-03-28', 3)).toBe('2026-03-30');
    expect(lengthOf('2026-10-24', '2026-10-28')).toBe(5);
    expect(lengthOf('2026-10-24', '2026-10-24')).toBe(1);
  });

  it('names what is tried', () => {
    expect(trialName(trial(), catalog, t, 'de')).toBe('Tomate');
    const medication = { foodItemId: null, medicationDefId: 'm1', amount: null, time: null };
    expect(trialName(trial({ ...medication, kind: 'DOSE', dose: 12.5 }), catalog, t, 'de')).toBe('Famotidin 12,5\u00a0mg');
    expect(trialName(trial({ ...medication, kind: 'OMIT' }), catalog, t, 'de')).toBe('Ohne Famotidin');
    expect(trialName(trial({ kind: 'HABIT', foodItemId: null, title: 'Spazieren am Abend' }), catalog, t, 'de')).toBe('Spazieren am Abend');
    expect(trialName(trial({ foodItemId: 'gone' }), catalog, t, 'de')).toBe('?');
  });

  it('says when and how much, as far as it is known', () => {
    expect(trialFacts(trial(), t, 'de')).toBe('5 Tage ab Sa., 24.10.26 · 1 Portion um 12:30');
    expect(trialFacts(trial({ endDate: '2026-10-24', amount: null, time: null }), t, 'de')).toBe('1 Tag am Sa., 24.10.26');
    const medication = { kind: 'MEDICATION', foodItemId: null, medicationDefId: 'm1', amount: null, time: null };
    expect(trialFacts(trial({ ...medication, times: ['08:00', '20:00'], everyDays: 3 }), t, 'de')).toBe('5 Tage ab Sa., 24.10.26 · 08:00, 20:00 · alle 3 Tage');
    expect(portionOf({ amount: null, time: '08:00' }, t)).toBe('um 08:00');
    expect(portionOf({ amount: '1 Birne', time: null }, t)).toBe('1 Birne');
  });

  it('puts a result into a few words, and never into more than the comparison says', () => {
    expect(resultWords(group({ outcome: 'WORSE', leading: ['ENERGY', 'THIRST'], trials: 1 }), t)).toBe('weniger Energie, mehr Durst');
    expect(resultWords(group({ outcome: 'BETTER', leading: ['NIGHT'], trials: 2 }), t)).toBe('bessere Nächte');
    // Whoever says only the energy is compared by it alone, and no sign leads.
    const energy = group({ outcome: 'NO_CLEAR_DIFFERENCE', signs: ['ENERGY'], trials: 1 });
    expect(resultWords(group({ outcome: 'WORSE', signs: ['ENERGY'], trials: 1 }), t)).toBe('weniger Energie');
    expect([resultWords(energy, t), isEnergyOnly(energy)]).toEqual(['Energie: kein klarer Unterschied', true]);
    expect(isEnergyOnly(group({ outcome: 'NO_CLEAR_DIFFERENCE', signs: ['ENERGY', 'THIRST', 'NIGHT', 'COMPLAINTS'], trials: 1 }))).toBe(false);
    expect(resultWords(group({ outcome: 'NO_CLEAR_DIFFERENCE', trials: 1 }), t)).toBe('kein klarer Unterschied');
    expect(resultWords(group({ outcome: 'NO_CLEAR_DIFFERENCE', clear: [{ sign: 'THIRST', worse: true }], trials: 1 }), t)).toBe('mehr Durst');
    expect(resultWords(group({ outcome: 'GAPS' }), t)).toBe('zu wenig eingetragen');
    expect(resultWords(group({ outcome: 'TOO_FEW_DAYS' }), t)).toBe('zu wenige Vergleichstage');
    expect(resultWords(group({ outcome: 'WAITING' }), t)).toBe('');
  });

  it('is about the trial that goes on, not about one planned after it', () => {
    const [planned, running, first] = [
      trial({ id: 't3', startDate: '2026-11-20', endDate: '2026-11-22' }),
      trial({ id: 't2', startDate: '2026-11-01', endDate: '2026-11-05' }),
      trial({ id: 't1', endDate: '2026-10-28' }),
    ];
    const groups = group({ outcome: 'RUNNING' }, { trials: [planned, running, first], trialId: 't2', state: 'RUNNING' });
    expect(currentOf(groups).id).toBe('t2');
    expect(overOf(groups, '2026-11-05').map((item) => item.id)).toEqual(['t1']);
    expect(overOf(groups, '2026-11-06').map((item) => item.id)).toEqual(['t2', 't1']);
    // Ended during its last day, it is over right then.
    const ended = { ...groups, trials: [planned, { ...running, endsAt: 1 }, first] };
    expect(overOf(ended, '2026-11-05').map((item) => item.id)).toEqual(['t2', 't1']);
    // One that does not begin is never over.
    const held = { ...groups, trials: [{ ...planned, held: true }, running, first] };
    expect(overOf(held, '2026-12-01').map((item) => item.id)).toEqual(['t2', 't1']);
  });

  it('knows whether a trial went on at the end of a day that is long past', () => {
    // The doctor's report may end within a trial that the person ended later.
    const ended = trial({ startDate: '2026-12-01', endDate: '2026-12-08', endsAt: 1 });
    expect(['2026-12-05', '2026-12-07', '2026-12-08', '2026-12-09'].map((day) => isOver(ended, day))).toEqual([false, false, true, true]);
    expect(['2026-12-08', '2026-12-09'].map((day) => isOver({ ...ended, endsAt: null }, day))).toEqual([false, true]);
  });

  const phase = (changes: Partial<ScheduleDto> = {}) => ({ medicationDefId: 'm1', startDate: '2026-01-01', endDate: null, countsUntil: 0, ...changes }) as ScheduleDto;

  it('knows which tried foods were eaten before a reaction', () => {
    const day = (id: string, timestamp: number | null, done = true): TrialDayDto => ({ trial: trial({ foodItemId: id }), date: '2026-10-24', number: 1, day: 1, days: 5, done, timestamp });
    const items = [day('oats', 1000), day('pear', null), day('later', 3000), day('before', 0), day('without', null, false), { ...day('meal', null), logged: true }, { ...day('none', 1500), trial: trial({ foodItemId: null }) }];
    expect(triedFoods(items, 500, 2000)).toEqual(['oats', 'pear']);
  });

  it('knows which medications are part of a trial right now', () => {
    const dose = trial({ id: 'd', kind: 'DOSE', foodItemId: null, medicationDefId: 'm1', dose: 40 });
    const running = group({ outcome: 'RUNNING' }, { trials: [dose], trialId: 'd', state: 'RUNNING' });
    const food = group({ outcome: 'RUNNING' }, { state: 'RUNNING' });
    expect(triedMedications([food, running, { ...running, state: 'HELD' }], [phase()]).map((item) => item.id)).toEqual(['d']);
    // Not taken at all any more: then it is not taken in another dose either. Something new needs no plan.
    expect(triedMedications([running], [phase({ medicationDefId: 'm2' })])).toEqual([]);
    const fresh = { ...running, trials: [{ ...dose, kind: 'MEDICATION' }] };
    expect(triedMedications([fresh], [])).toHaveLength(1);
  });

  it('says whether a trial goes with the plan on every one of its days', () => {
    const off = [phase({ endDate: '2026-11-10', countsUntil: new Date('2026-11-10T12:00').getTime() })];
    const fits = (kind: string, start: string, end: string) => fitsPlan(kind, 'm1', off, start, end);
    expect([fits('DOSE', '2026-11-05', '2026-11-09'), fits('OMIT', '2026-11-05', '2026-11-10'), fits('DOSE', '2026-11-20', '2026-11-20')]).toEqual([true, false, false]);
    expect([fits('MEDICATION', '2026-11-10', '2026-11-12'), fits('MEDICATION', '2026-11-09', '2026-11-12')]).toEqual([true, false]);
  });

  it('tells a reaction during the trial from one before it', () => {
    const reason: SafetyReasonDto = { kind: 'SEVERE_REACTION', date: '2026-10-25', time: 0, grade: 3, organSystems: [], delayMin: 90, episodeId: null, challengeId: null, trialId: 't1' };
    const critical = group({ outcome: 'RUNNING' }, { state: 'RUNNING', safety: { required: true, confirmed: false, reasons: [reason] } });
    expect(isCritical(critical, trial())).toBe(true);
    expect(isCritical(critical, trial({ id: 't2' }))).toBe(false);
  });

  it('says that a doctor has to know until the person has confirmed it, and no delay that nobody knows', () => {
    const safety = { required: true, confirmed: false, reasons: [] };
    expect(isOpen(group({ outcome: 'GAPS' }, { safety }))).toBe(true);
    expect(isOpen(group({ outcome: 'GAPS' }, { safety: { ...safety, confirmed: true } }))).toBe(false);
    const reason: SafetyReasonDto = { kind: 'SEVERE_REACTION', date: '2026-10-25', time: 0, grade: 3, organSystems: [], delayMin: 90, episodeId: null, challengeId: null };
    expect(reasonText(reason, t, 'de')).toBe('Reaktion Grad 3 am So., 25.10.26, 1 h 30 min danach');
    expect(reasonText({ ...reason, delayMin: null }, t, 'de')).toBe('Reaktion Grad 3 am So., 25.10.26');
    expect(reasonText({ ...reason, kind: 'TRIAL_REACTION', grade: 1, delayMin: null }, t, 'de')).toBe('Atemwege/Kreislauf am So., 25.10.26 während eines Versuchs');
  });

  it('maps only the verdicts about a food to a tolerance', () => {
    expect(TRIAL_KINDS.map((kind) => [kind, verdictsOf(kind).map(toleranceOf).filter(Boolean)])).toEqual([
      ['FOOD', ['SAFE', 'AVOID']],
      ['MEDICATION', []],
      ['DOSE', []],
      ['OMIT', []],
      ['HABIT', []],
    ]);
    expect(toleranceOf(null)).toBeNull();
  });

  it('has a text for every kind, sign and verdict', () => {
    for (const kind of TRIAL_KINDS) {
      for (const texts of [de.trials.kinds, de.trials.kindHints, de.trials.day.done, de.trials.day.not, de.trials.day.notToday, de.trials.day.notThatDay, de.trials.day.afterAll]) {
        expect(texts).toHaveProperty(kind);
      }
      for (const verdict of verdictsOf(kind)) expect(de.trials.verdicts).toHaveProperty(verdict);
      if (kind !== 'HABIT') expect(de.trials.alike).toHaveProperty(`${kind}_other`);
    }
    for (const outcome of ['WORSE', 'BETTER', 'NO_CLEAR_DIFFERENCE', 'GAPS', 'TOO_FEW_DAYS', 'TOO_LITTLE_HISTORY', 'WAITING', 'RUNNING']) {
      expect(de.trials.result.titles).toHaveProperty(outcome);
    }
    for (const state of ['PLANNED', 'HELD', 'RUNNING']) expect(de.trials.states).toHaveProperty(state);
    for (const kind of TRIAL_KINDS) expect(de.trials.day.endNow).toHaveProperty(kind);
    for (const kind of ['MEDICATION', 'DOSE', 'OMIT']) expect(de.trials.day.notYet).toHaveProperty(kind);
    for (const stage of ['stop', 'before', 'held']) expect(Object.keys(de.trials.safety)).toEqual(expect.arrayContaining([stage, `${stage}Text`]));
  });

  it('reads the values of a day, and sees whether the evenings were answered', () => {
    const day = { date: '2026-10-24', part: 'TRIAL', energy: -1, thirst: null, night: null, complaints: null };
    const part = (days: TrialPartDto['days']): TrialPartDto => ({ trialId: 't1', days, numbers: [], critical: [], others: [] });
    expect(valueOf('ENERGY', day)).toBe(-1);
    expect(hasEvenings(part([day]))).toBe(false);
    expect(hasEvenings(part([day, { ...day, complaints: 0 }]))).toBe(true);
  });

  it('keeps what a correction does not name', () => {
    expect(trialInput(trial({ verdict: 'UNCLEAR', skippedDates: ['2026-10-25'], times: ['08:00'], everyDays: 2 }), { comment: 'im Urlaub' })).toMatchObject({
      kind: 'FOOD',
      times: ['08:00'],
      everyDays: 2,
      foodItemId: 'f1',
      startDate: '2026-10-24',
      skippedDates: ['2026-10-25'],
      verdict: 'UNCLEAR',
      comment: 'im Urlaub',
      baseRev: 7,
    });
  });
});
