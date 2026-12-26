import { describe, expect, it } from 'vitest';
import type { ChallengeDto } from '../api/types.gen';
import {
  canApply,
  challengeInput,
  defaultRampUp,
  emptyStep,
  nextOpenStep,
  plannedEnd,
  stepDate,
  stepsValid,
  templateSteps,
  toleranceForVerdict,
} from './challenges';

const challenge = (changes: Partial<ChallengeDto> = {}): ChallengeDto => ({
  id: 'c1',
  foodItemId: 'f1',
  startDate: '2026-11-24',
  status: 'ACTIVE',
  observationHours: 72,
  steps: [emptyStep(0, '¼'), emptyStep(2, '½'), emptyStep(4, '1')],
  verdict: null,
  safetyConfirmedAt: null,
  comment: null,
  rev: 7,
  createdAt: 0,
  updatedAt: 0,
  ...changes,
});

describe('challenges', () => {
  it('templates leave time to observe between steps', () => {
    const steps = templateSteps('standard', (amount) => `#${amount}`);
    expect(steps.map((step) => step.dayOffset)).toEqual([0, 2, 4]);
    expect(steps.map((step) => step.amount)).toEqual(['#quarter', '#half', '#normal']);
    expect(templateSteps('careful', (a) => a)).toHaveLength(4);
    expect(templateSteps('single', (a) => a)).toHaveLength(1);
  });

  it('computes step dates across month ends', () => {
    expect(stepDate('2026-11-29', { dayOffset: 2 })).toBe('2026-12-01');
    expect(plannedEnd(challenge())).toBe('2026-12-01');
  });

  it('validates steps like the server', () => {
    expect(stepsValid([emptyStep(0, 'a'), emptyStep(2, 'b')])).toBe(true);
    expect(stepsValid([])).toBe(false);
    expect(stepsValid([emptyStep(2, 'a'), emptyStep(1, 'b')])).toBe(false);
    expect(stepsValid([emptyStep(0, ' ')])).toBe(false);
    expect(stepsValid([emptyStep(91, 'a')])).toBe(false);
    expect(stepsValid(Array.from({ length: 11 }, (_, i) => emptyStep(i, 'a')))).toBe(false);
  });

  it('maps verdicts to tolerances, never an unclear one', () => {
    expect(toleranceForVerdict('TOLERATED')).toBe('SAFE');
    expect(toleranceForVerdict('DOSE_DEPENDENT')).toBe('DOSE_DEPENDENT');
    expect(toleranceForVerdict('NOT_TOLERATED')).toBe('AVOID');
    expect(toleranceForVerdict('UNCLEAR')).toBeNull();
    expect(toleranceForVerdict(null)).toBeNull();
  });

  it('offers to apply only finished verdicts that differ from the catalog', () => {
    expect(canApply(challenge({ status: 'DONE', verdict: 'TOLERATED' }), 'UNKNOWN')).toBe(true);
    expect(canApply(challenge({ status: 'DONE', verdict: 'TOLERATED' }), 'SAFE')).toBe(false);
    expect(canApply(challenge({ status: 'ACTIVE', verdict: null }), 'UNKNOWN')).toBe(false);
    expect(canApply(challenge({ status: 'ABORTED', verdict: 'UNCLEAR' }), 'UNKNOWN')).toBe(false);
  });

  it('builds the full update with the current rev; that a doctor knows only if it is said now', () => {
    const input = challengeInput(challenge(), { status: 'DONE', verdict: 'TOLERATED', safetyConfirmed: true });
    expect(input.baseRev).toBe(7);
    expect(input.safetyConfirmed).toBe(true);
    expect(input.status).toBe('DONE');
    expect(input.steps).toHaveLength(3);
  });

  it('finds the next step without an exposure', () => {
    const next = nextOpenStep(challenge({ steps: [{ ...emptyStep(0, '¼'), mealEntryId: 'm1' }, emptyStep(2, '½')] }));
    expect(next?.index).toBe(1);
    expect(next?.date).toBe('2026-11-26');
    expect(nextOpenStep(challenge({ steps: [{ ...emptyStep(0, '¼'), outcome: 'NONE' }] }))).toBeNull();
  });

  it('suggests a ramp-up by medication kind', () => {
    expect(defaultRampUp('STABILIZER')).toBe(28);
    expect(defaultRampUp('H1')).toBe(7);
    expect(defaultRampUp(null)).toBe(0);
  });
});
