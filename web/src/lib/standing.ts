import dayjs from 'dayjs';
import type { TFunction } from 'i18next';
import type { ScheduleDto, StandingIntakeDto } from '../api/types.gen';
import { dateOf } from './dates';

/** Where a regular medication stands: taken now, off until a day or until further notice, starting later, or over. */
export type MedicationState = 'RUNNING' | 'PAUSED' | 'PLANNED' | 'ENDED';

export interface RegularMedication {
  medicationId: string;
  state: MedicationState;
  /** The phase it is about: the running one, the last one, or the first one planned. */
  phase: ScheduleDto;
  /** What starts later, the next one first. */
  planned: ScheduleDto[];
  /** All phases, the oldest first. */
  phases: ScheduleDto[];
  /** The version of the plan as shown here: what switching it off or on is based on. */
  rev: number;
}

export function regularMedication(phases: ScheduleDto[], today: string): RegularMedication {
  const sorted = [...phases].sort((a, b) => a.startDate.localeCompare(b.startDate));
  const planned = sorted.filter((phase) => phase.startDate > today);
  const begun = sorted.filter((phase) => phase.startDate <= today);
  const running = begun.find((phase) => isRunning(phase, today));
  const last = begun.at(-1);
  const off = last !== undefined && (last.paused || (last.countsUntil !== 0 && planned.length > 0));
  const state: MedicationState = running ? 'RUNNING' : off ? 'PAUSED' : planned.length > 0 ? 'PLANNED' : 'ENDED';
  const phase = running ?? (state === 'PLANNED' ? planned[0] : last) ?? sorted[0];
  return { medicationId: phase.medicationDefId, state, phase, planned, phases: sorted, rev: Math.max(...phases.map((item) => item.rev)) };
}

/** Taken on [today] and not switched off. */
export function isRunning(phase: ScheduleDto, today: string): boolean {
  return phase.startDate <= today && (phase.endDate === null || phase.endDate >= today) && !phase.countsUntil;
}

/** Whether [medicationId] is taken regularly on [day]: not any more on the one on which it was switched off. */
export function isTaken(schedules: ScheduleDto[], medicationId: string, day: string): boolean {
  return schedules.some(
    (phase) =>
      phase.medicationDefId === medicationId &&
      phase.startDate <= day &&
      (phase.endDate === null || phase.endDate >= day) &&
      (!phase.countsUntil || day < dateOf(phase.countsUntil)),
  );
}

/** The regular medications by state (running first) and name. */
export function regularMedications(schedules: ScheduleDto[], today: string, name: (id: string) => string): RegularMedication[] {
  const byMedication = new Map<string, ScheduleDto[]>();
  for (const phase of schedules) byMedication.set(phase.medicationDefId, [...(byMedication.get(phase.medicationDefId) ?? []), phase]);
  const order: MedicationState[] = ['RUNNING', 'PAUSED', 'PLANNED', 'ENDED'];
  return [...byMedication.values()]
    .map((phases) => regularMedication(phases, today))
    .sort((a, b) => order.indexOf(a.state) - order.indexOf(b.state) || name(a.medicationId).localeCompare(name(b.medicationId)));
}

/**
 * What is taken on [date] but counts with entries only and is not [known] to that day: without a word about it, it would look as if it had
 * never been set up.
 */
export function withoutEntry(items: RegularMedication[], date: string, known: Set<string | null>): RegularMedication[] {
  const due = (phase: ScheduleDto) => dayjs(date).diff(phase.startDate, 'day') % (phase.everyDays ?? 1) === 0;
  return items.filter((item) => item.state === 'RUNNING' && !item.phase.countsFrom && !known.has(item.medicationId) && due(item.phase));
}

/** What was switched off on [date]: from then on its intakes are missing, and nothing else in the day would say why. */
export function switchedOff(items: RegularMedication[], date: string): RegularMedication[] {
  return items.filter((item) => item.state === 'PAUSED' && Boolean(item.phase.countsUntil) && dateOf(item.phase.countsUntil!) === date);
}

type Plan = Pick<ScheduleDto, 'dose' | 'timesPerDay'> & { times?: string[]; everyDays?: number };

/** Whether two phases mean the same for the person taking it. */
export function samePlan(a: ScheduleDto, b: ScheduleDto): boolean {
  return a.dose === b.dose && a.timesPerDay === b.timesPerDay && (a.everyDays ?? 1) === (b.everyDays ?? 1) && (a.times ?? []).join() === (b.times ?? []).join();
}

/** "10 mg · 08:00, 22:00 · alle 2 Tage" */
export function planText(plan: Plan, unit: string, t: TFunction, locale: string): string {
  const times = plan.times ?? [];
  return (
    [
      plan.dose !== null ? `${plan.dose.toLocaleString(locale)} ${unit}`.trim() : '',
      times.length > 0 ? times.join(', ') : plan.timesPerDay !== null ? t('therapy.perDay', { value: plan.timesPerDay }) : '',
      rhythmText(plan.everyDays ?? 1, t),
    ]
      .filter(Boolean)
      .join(' · ') || '–'
  );
}

export function rhythmText(everyDays: number, t: TFunction): string {
  if (everyDays <= 1) return '';
  return everyDays === 7 ? t('therapy.weekly') : t('therapy.everyDays', { value: everyDays });
}

/** The planned intakes of a day, one line per medication in the order of their first intake. */
export function byMedication(intakes: StandingIntakeDto[]): { medicationId: string; intakes: StandingIntakeDto[] }[] {
  const lines = new Map<string, StandingIntakeDto[]>();
  for (const intake of [...intakes].sort((a, b) => a.timestamp - b.timestamp)) {
    lines.set(intake.medicationDefId, [...(lines.get(intake.medicationDefId) ?? []), intake]);
  }
  return [...lines.entries()].map(([medicationId, list]) => ({ medicationId, intakes: list }));
}

/** The planned intakes of a day by the time at which they are due, the earliest first. */
export function byTime(intakes: StandingIntakeDto[]): { time: string; timestamp: number; intakes: StandingIntakeDto[] }[] {
  const rows = new Map<string, StandingIntakeDto[]>();
  for (const intake of [...intakes].sort((a, b) => a.timestamp - b.timestamp)) rows.set(intake.time, [...(rows.get(intake.time) ?? []), intake]);
  return [...rows.entries()].map(([time, list]) => ({ time, timestamp: list[0].timestamp, intakes: list }));
}

/**
 * The planned intakes of a day or before a reaction, one line per medication and planned dose: that a dose was changed is
 * what the person looks for.
 */
export function byPlan(intakes: StandingIntakeDto[]): { medicationId: string; dose: number | null; intakes: StandingIntakeDto[] }[] {
  return byMedication(intakes).flatMap(({ medicationId, intakes: list }) =>
    [...new Set(list.map((intake) => intake.plannedDose))].map((dose) => ({ medicationId, dose, intakes: list.filter((intake) => intake.plannedDose === dose) })),
  );
}

/** Whether something was different: left out, or another dose than planned. */
export function isDifferent(intake: StandingIntakeDto): boolean {
  return !intake.taken || intake.dose !== intake.plannedDose;
}

const SAME_INTAKE_MS = 2 * 3_600_000;

/** The planned intake that an entry at [timestamp] may repeat: it counts already. */
export function countsAlready(intakes: StandingIntakeDto[], medicationId: string | null, timestamp: number): StandingIntakeDto | undefined {
  return intakes
    .filter((intake) => intake.medicationDefId === medicationId && intake.taken && Math.abs(intake.timestamp - timestamp) <= SAME_INTAKE_MS)
    .sort((a, b) => Math.abs(a.timestamp - timestamp) - Math.abs(b.timestamp - timestamp))[0];
}

/**
 * Whether a phase that ends on [end] can count without entries. One that is over before it is set up is told by its
 * entries; one that has counted keeps doing so, however long ago it ended.
 */
export function canCount(phase: ScheduleDto | undefined, end: string | null, today: string): boolean {
  return Boolean(phase?.countsFrom) || end === null || end >= today;
}

/**
 * The last day on which a medication can go on by itself: the end of what is taken now and planned after that; null if
 * that is open.
 */
export function latestResume(item: RegularMedication): string | null {
  const last = item.planned.at(-1) ?? (item.state === 'RUNNING' ? item.phase : undefined);
  return last?.endDate ?? null;
}

/**
 * From when on a medication counts without entries that is set up [now]: from the beginning of today, so that the day shows it at once.
 * What was [entered] today must not count twice: an entry may stand for an intake that is planned up to two hours later.
 */
export function countsSince(entered: number[], now: number): number {
  return Math.max(dayjs(now).startOf('day').valueOf(), ...entered.map((timestamp) => timestamp + SAME_INTAKE_MS + 1));
}

/** What the form shows after another medication was picked: a value that came along with the one before goes with it, a typed one stays. */
export function broughtAlong(current: number | string, before: number | null, next: number | null): number | string {
  return current === '' || current === before ? (next ?? '') : current;
}

/** Clock times as they are saved: valid ones, each once, sorted. */
export function cleanTimes(times: string[]): string[] {
  return [...new Set(times.filter((time) => /^([01]\d|2[0-3]):[0-5]\d$/.test(time)))].sort();
}

/** A time for the next intake in the form: the usual ones first, then the first free full hour. */
export function nextTime(times: string[]): string {
  const hours = [8, 22, 12, 18, ...Array.from({ length: 24 }, (_, hour) => hour)];
  const free = hours.map((hour) => `${String(hour).padStart(2, '0')}:00`).find((time) => !times.includes(time));
  return free ?? '';
}
