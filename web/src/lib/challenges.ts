import type { ChallengeDto, ChallengeInput, ChallengeStepDto } from '../api/types.gen';
import { shiftDate } from './dates';

/** Built-in templates: steps with time to observe in between; editable per challenge. */
export const TEMPLATES = {
  standard: [
    { dayOffset: 0, amount: 'quarter' },
    { dayOffset: 2, amount: 'half' },
    { dayOffset: 4, amount: 'normal' },
  ],
  careful: [
    { dayOffset: 0, amount: 'taste' },
    { dayOffset: 3, amount: 'small' },
    { dayOffset: 6, amount: 'half' },
    { dayOffset: 9, amount: 'normal' },
  ],
  single: [{ dayOffset: 0, amount: 'normal' }],
} as const;

export type TemplateKey = keyof typeof TEMPLATES;
export const TEMPLATE_KEYS = Object.keys(TEMPLATES) as TemplateKey[];

export const MAX_STEPS = 10;
export const MAX_OFFSET = 90;
export const OUTCOMES = ['NONE', 'MILD', 'REACTION', 'SEVERE', 'UNCLEAR'] as const;
export const VERDICTS = ['TOLERATED', 'DOSE_DEPENDENT', 'NOT_TOLERATED', 'UNCLEAR'] as const;

export function emptyStep(dayOffset: number, amount: string): ChallengeStepDto {
  return { dayOffset, amount, mealEntryId: null, time: null, outcome: null, note: null };
}

/** Steps of a template with localized amounts. */
export function templateSteps(key: TemplateKey, amountLabel: (amount: string) => string): ChallengeStepDto[] {
  return TEMPLATES[key].map((step) => emptyStep(step.dayOffset, amountLabel(step.amount)));
}

export function stepDate(startDate: string, step: { dayOffset: number }): string {
  return shiftDate(startDate, step.dayOffset);
}

/** Same rules as the server: 1–10 steps, days 0–90 in order, an amount for each. */
export function stepsValid(steps: ChallengeStepDto[]): boolean {
  if (steps.length === 0 || steps.length > MAX_STEPS) return false;
  return steps.every(
    (step, index) =>
      Number.isInteger(step.dayOffset) &&
      step.dayOffset >= 0 &&
      step.dayOffset <= MAX_OFFSET &&
      (index === 0 || step.dayOffset >= steps[index - 1].dayOffset) &&
      step.amount.trim().length > 0 &&
      step.amount.trim().length <= 100,
  );
}

/** UNCLEAR maps to nothing: an unclear test must not change the catalog. */
const TOLERANCE_OF_VERDICT: Record<string, string> = {
  TOLERATED: 'SAFE',
  DOSE_DEPENDENT: 'DOSE_DEPENDENT',
  NOT_TOLERATED: 'AVOID',
};

export function toleranceForVerdict(verdict: string | null | undefined): string | null {
  return verdict ? (TOLERANCE_OF_VERDICT[verdict] ?? null) : null;
}

/** A finished challenge whose verdict could still be copied into the food's tolerance. */
export function canApply(challenge: ChallengeDto, foodTolerance: string | undefined): boolean {
  const tolerance = toleranceForVerdict(challenge.verdict);
  return (challenge.status === 'DONE' || challenge.status === 'ABORTED') && tolerance !== null && tolerance !== foodTolerance;
}

/** The full PUT body for [challenge] with [changes]; the safety confirmation must be passed explicitly. */
export function challengeInput(challenge: ChallengeDto, safetyConfirmed: boolean, changes: Partial<ChallengeInput> = {}): ChallengeInput {
  return {
    foodItemId: challenge.foodItemId,
    startDate: challenge.startDate,
    status: challenge.status,
    observationHours: challenge.observationHours,
    steps: challenge.steps,
    verdict: challenge.verdict,
    safetyConfirmed,
    comment: challenge.comment,
    baseRev: challenge.rev,
    ...changes,
  };
}

/** First planned step without an exposure yet, for lists. */
export function nextOpenStep(challenge: ChallengeDto): { index: number; date: string; step: ChallengeStepDto } | null {
  const index = challenge.steps.findIndex((step) => step.mealEntryId === null && step.time === null && step.outcome === null);
  if (index < 0) return null;
  const step = challenge.steps[index];
  return { index, date: stepDate(challenge.startDate, step), step };
}

/** Last planned day plus the observation time (whole days), for bands in charts. */
export function plannedEnd(challenge: ChallengeDto): string {
  const last = challenge.steps.reduce((max, step) => Math.max(max, step.dayOffset), 0);
  return shiftDate(challenge.startDate, last + Math.ceil(challenge.observationHours / 24));
}

export const STATUS_COLORS: Record<string, string> = { PLANNED: 'gray', ACTIVE: 'blue', DONE: 'teal', ABORTED: 'orange' };
export const VERDICT_COLORS: Record<string, string> = { TOLERATED: 'green', DOSE_DEPENDENT: 'yellow', NOT_TOLERATED: 'red', UNCLEAR: 'gray' };
export const OUTCOME_COLORS: Record<string, string> = {
  NONE: 'teal',
  MILD: 'yellow',
  REACTION: 'red',
  SEVERE: 'red',
  UNCLEAR: 'gray',
  RUNNING: 'blue',
  NOT_LOGGED: 'gray',
  PLANNED: 'gray',
};
export const CHECK_COLORS: Record<string, string> = { OK: 'teal', WARN: 'orange', UNKNOWN: 'gray' };

/** Ramp-up days suggested for a new phase by medication kind; the user decides. */
export function defaultRampUp(kind: string | null | undefined): number {
  switch (kind) {
    case 'STABILIZER':
      return 28;
    case 'LEUKOTRIENE':
      return 14;
    case 'H1':
    case 'H2':
      return 7;
    default:
      return 0;
  }
}
