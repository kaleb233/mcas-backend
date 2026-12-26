import type { TFunction } from 'i18next';
import type { CatalogDto, ScheduleDto, TrialDayDto, TrialDayValuesDto, TrialDto, TrialGroupDto, TrialInput, TrialPartDto } from '../api/types.gen';
import { formatDateShort, shiftDate } from './dates';
import { isTaken, rhythmText } from './standing';

/** What can be tried (ADR 0025), in the order in which it is offered. */
export const TRIAL_KINDS = ['FOOD', 'MEDICATION', 'DOSE', 'OMIT', 'HABIT'] as const;
export type TrialKind = (typeof TRIAL_KINDS)[number];

export const ofMedication = (kind: string): boolean => kind === 'MEDICATION' || kind === 'DOSE' || kind === 'OMIT';

export const SIGNS = ['ENERGY', 'THIRST', 'NIGHT', 'COMPLAINTS'] as const;
export type Sign = (typeof SIGNS)[number];

/** Suggested lengths; two short trials tell more than one long one. */
export const LENGTHS = [3, 5, 7] as const;
export const MAX_DAYS = 90;

/** Verdicts of the person: whether a food is tolerated, or whether something helped. */
export const verdictsOf = (kind: string): readonly string[] =>
  kind === 'FOOD' ? ['TOLERATED', 'NOT_TOLERATED', 'UNCLEAR'] : ['BETTER', 'WORSE', 'NO_DIFFERENCE', 'UNCLEAR'];

export const VERDICT_COLORS: Record<string, string> = {
  TOLERATED: 'green',
  BETTER: 'green',
  NOT_TOLERATED: 'red',
  WORSE: 'red',
  NO_DIFFERENCE: 'gray',
  UNCLEAR: 'gray',
};

const TOLERANCE_OF_VERDICT: Record<string, string> = { TOLERATED: 'SAFE', NOT_TOLERATED: 'AVOID' };

/** What a verdict means for the food's tolerance; nothing if it is unclear. */
export const toleranceOf = (verdict: string | null | undefined): string | null => (verdict ? (TOLERANCE_OF_VERDICT[verdict] ?? null) : null);

/** The last day of a trial that lasts [days] from [start] on. */
export const lastDay = (start: string, days: number): string => shiftDate(start, days - 1);

/** How many days from [start] to [end], both included. */
export const lengthOf = (start: string, end: string): number => Math.round((Date.parse(end) - Date.parse(start)) / 86_400_000) + 1;

/** "Haferflocken", "Famotidin 40 mg", "Ohne Famotidin", "Spazieren am Abend" */
export function trialName(trial: Pick<TrialDto, 'kind' | 'foodItemId' | 'medicationDefId' | 'title' | 'dose'>, catalog: CatalogDto | undefined, t: TFunction, locale: string): string {
  if (trial.kind === 'HABIT') return trial.title ?? '?';
  if (trial.kind === 'FOOD') return catalog?.foods.find((food) => food.id === trial.foodItemId)?.name ?? '?';
  const medication = catalog?.medications.find((item) => item.id === trial.medicationDefId);
  const name = medication?.name ?? '?';
  if (trial.kind === 'OMIT') return t('trials.without', { name });
  // The number and its unit stay on one line.
  return trial.dose === null ? name : [name, [trial.dose.toLocaleString(locale), medication?.unit].filter(Boolean).join('\u00a0')].join(' ');
}

/** "1 Portion um 12:30", or as much of it as was said */
export function portionOf(trial: Pick<TrialDto, 'amount' | 'time'>, t: TFunction): string {
  if (trial.amount && trial.time) return t('trials.amountAt', { amount: trial.amount, time: trial.time });
  return trial.amount ?? (trial.time ? t('trials.at', { time: trial.time }) : '');
}

/** "5 Tage ab Sa., 24.10.26 · 1 Portion um 12:30", with a medication "… · 08:00, 20:00 · alle 3 Tage" */
export function trialFacts(trial: TrialDto, t: TFunction, locale: string): string {
  const days = t('trials.daysFrom', { count: lengthOf(trial.startDate, trial.endDate), date: formatDateShort(trial.startDate, locale) });
  return [days, portionOf(trial, t), trial.times.join(', '), rhythmText(trial.everyDays, t)].filter(Boolean).join(' · ');
}

/** The trial that the state of [group] is about: what goes on now comes before one that is planned after it. */
export const currentOf = (group: TrialGroupDto): TrialDto => group.trials.find((trial) => trial.id === group.trialId) ?? group.trials[0];

/** Whether [trial] was over on [day], or at its end: its last day had passed, or the person ended it on that one. */
export const isOver = (trial: TrialDto, day: string): boolean => trial.endDate < day || (trial.endDate === day && trial.endsAt !== null);

/** The trials of [group] that took place and are over on [today], the latest first. */
export const overOf = (group: TrialGroupDto, today: string): TrialDto[] => group.trials.filter((trial) => isOver(trial, today) && !trial.held);

/** The foods tried between [from] and [to] (epoch ms) without a meal that says so: some time of the day if it is not said when. */
export const triedFoods = (items: TrialDayDto[], from: number, to: number): string[] =>
  items.flatMap(({ trial, done, logged, timestamp }) =>
    trial.foodItemId !== null && done && !logged && (timestamp === null || (timestamp >= from && timestamp <= to)) ? [trial.foodItemId] : [],
  );

/** A severe reaction that no doctor knows about yet, as far as the person said. */
export const isOpen = (group: TrialGroupDto): boolean => group.safety.required && !group.safety.confirmed;

/** Whether something severe happened during [trial] itself, not just at some time with the same thing. */
export const isCritical = (group: TrialGroupDto, trial: TrialDto): boolean => group.safety.reasons.some((reason) => reason.trialId === trial.id);

/**
 * The medications that are being tried: what is taken now follows from them and from the regular medication, of which [running]
 * are the phases now. Another dose of it, or none, is only something as long as it is taken at all.
 */
export const triedMedications = (groups: TrialGroupDto[], running: ScheduleDto[]): TrialDto[] =>
  groups.filter((group) => group.state === 'RUNNING').map(currentOf).filter((trial) => appliesNow(trial, running));

export const appliesNow = (trial: TrialDto, running: ScheduleDto[]): boolean =>
  trial.medicationDefId !== null && (trial.kind === 'MEDICATION' || running.some((phase) => phase.medicationDefId === trial.medicationDefId));

/** Whether a trial of [kind] with a medication goes with the regular medication on every day from [start] to [end]. */
export function fitsPlan(kind: string, medicationId: string, schedules: ScheduleDto[], start: string, end: string): boolean {
  for (let day = start; day <= end; day = shiftDate(day, 1)) if (isTaken(schedules, medicationId, day) !== (kind !== 'MEDICATION')) return false;
  return true;
}

/** Whether only the energy was compared: there are no evening answers, or not enough of them yet to tell what is usual. */
export const isEnergyOnly = (group: TrialGroupDto): boolean => (group.result.signs ?? []).join() === 'ENERGY';

/** What the comparison says, in a few words for a list: "weniger Energie, mehr Durst"; empty while there is nothing to say. */
export function resultWords(group: TrialGroupDto, t: TFunction): string {
  const { outcome, leading = [], clear = [] } = group.result;
  if (outcome === 'WORSE' || outcome === 'BETTER') {
    const signs = leading.length > 0 ? leading : ['ENERGY'];
    return signs.map((sign) => t(`trials.${outcome === 'WORSE' ? 'worse' : 'better'}.${sign}`)).join(', ');
  }
  if (outcome === 'NO_CLEAR_DIFFERENCE') {
    if (clear.length > 0) return clear.map((item) => t(`trials.${item.worse ? 'worse' : 'better'}.${item.sign}`)).join(', ');
    return t(`trials.short.${isEnergyOnly(group) ? 'ENERGY_ONLY' : 'NO_CLEAR_DIFFERENCE'}`);
  }
  return outcome === 'GAPS' || outcome === 'TOO_FEW_DAYS' || outcome === 'TOO_LITTLE_HISTORY' ? t(`trials.short.${outcome}`) : '';
}

export function valueOf(sign: Sign, day: TrialDayValuesDto): number | null {
  return sign === 'ENERGY' ? day.energy : sign === 'THIRST' ? day.thirst : sign === 'NIGHT' ? day.night : day.complaints;
}

/** Whether anything was said about the evenings; without, only the energy is worth a row. */
export const hasEvenings = (part: TrialPartDto): boolean => part.days.some((day) => day.thirst !== null || day.night !== null || day.complaints !== null);

/** The full PUT body for [trial] with [changes]. */
export function trialInput(trial: TrialDto, changes: Partial<TrialInput>): TrialInput {
  return {
    kind: trial.kind,
    foodItemId: trial.foodItemId,
    medicationDefId: trial.medicationDefId,
    title: trial.title,
    dose: trial.dose,
    times: trial.times,
    everyDays: trial.everyDays,
    startDate: trial.startDate,
    endDate: trial.endDate,
    amount: trial.amount,
    time: trial.time,
    skippedDates: trial.skippedDates,
    verdict: trial.verdict,
    comment: trial.comment,
    baseRev: trial.rev,
    ...changes,
  };
}
