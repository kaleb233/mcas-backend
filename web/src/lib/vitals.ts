import type { TFunction } from 'i18next';
import type { DayVitalsDto, StandTestReadingDto } from '../api/types.gen';

/** Also the tie-break order for the primary position (same rule as the server). */
export const POSITIONS = ['SITTING', 'SUPINE', 'STANDING'] as const;
export type Position = (typeof POSITIONS)[number];

export const PROTOCOLS = ['NASA_LEAN', 'SCHELLONG'] as const;
export type Phase = 'SUPINE' | 'STANDING';

/** Fixed symptom codes of the stand test, in display order (never symptom entries). */
export const STAND_SYMPTOMS = [
  'DIZZINESS',
  'VISION',
  'PALPITATIONS',
  'NAUSEA',
  'SWEATING',
  'TREMOR',
  'HEAD_PRESSURE',
  'WEAKNESS',
  'FLUSH',
  'ACROCYANOSIS',
  'CHEST_PAIN',
  'DYSPNEA',
] as const;

/** End the test and show the emergency hint. */
export const ALARM_SYMPTOMS: readonly string[] = ['CHEST_PAIN', 'DYSPNEA'];

export const PHASE_MINUTES = 10;
export const MINUTE = 60_000;

/** Overall results that ask for a doctor are red, the pulse criterion orange; "not met" is no all-clear and stays neutral. */
export const OVERALL_COLORS: Record<string, string> = {
  MET: 'orange',
  UNCLEAR: 'yellow',
  HR_RISE_BP_INSUFFICIENT: 'yellow',
  HR_RISE_WITH_BP_DROP: 'red',
  BP_DROP: 'red',
  NOT_MET: 'gray',
  INCOMPLETE: 'gray',
  NOT_EVALUABLE: 'gray',
};

export interface VitalValues {
  heartRate?: number | null;
  systolic?: number | null;
  diastolic?: number | null;
  spo2?: number | null;
}

export function formatValue(value: number, locale: string): string {
  return new Intl.NumberFormat(locale, { maximumFractionDigits: 1 }).format(value);
}

/** "Puls 72 · RR 118/76 · SpO₂ 98 %" – parts without a value are left out. */
export function formatVitals(values: VitalValues, t: TFunction, locale: string): string {
  const parts: string[] = [];
  if (values.heartRate != null) parts.push(t('vitals.fmtPulse', { value: formatValue(values.heartRate, locale) }));
  if (values.systolic != null && values.diastolic != null) {
    parts.push(t('vitals.fmtBp', { sys: formatValue(values.systolic, locale), dia: formatValue(values.diastolic, locale) }));
  }
  if (values.spo2 != null) parts.push(t('vitals.fmtSpo2', { value: formatValue(values.spo2, locale) }));
  return parts.join(' · ');
}

/** "+30,5" / "−4" for differences. */
export function formatSigned(value: number, locale: string): string {
  const text = formatValue(Math.abs(value), locale);
  return value > 0 ? `+${text}` : value < 0 ? `−${text}` : text;
}

/** What is missing or wrong in a single measurement, as an i18n key (null = fine). */
export function vitalIssue(values: VitalValues): string | null {
  const hasBp = values.systolic != null || values.diastolic != null;
  if (hasBp && (values.systolic == null || values.diastolic == null || values.systolic <= values.diastolic)) return 'vitals.bpPair';
  if (values.heartRate == null && !hasBp && values.spo2 == null) return 'vitals.needOne';
  return null;
}

/** The position with the most days of resting values; ties go to sitting, then lying. */
export function primaryPosition(days: { vitals: DayVitalsDto[] }[]): Position | null {
  let best: Position | null = null;
  let bestCount = 0;
  for (const position of POSITIONS) {
    const count = days.filter((day) => day.vitals.some((v) => v.position === position && v.count > 0)).length;
    if (count > bestCount) {
      best = position;
      bestCount = count;
    }
  }
  return best;
}

export function restingOf(day: { vitals: DayVitalsDto[] } | undefined, position: string): DayVitalsDto | undefined {
  return day?.vitals.find((v) => v.position === position && v.count > 0);
}

// ---- Stand test ---------------------------------------------------------------------------

/** What the protocol asks for in a minute (pulse oximeter + cuff): supine pulse 8–10, pressure 8 and 10; standing pulse every minute, pressure 1, 3, 5, 10. */
export function planned(phase: Phase, minute: number): { heartRate: boolean; bloodPressure: boolean } {
  if (phase === 'SUPINE') return { heartRate: minute >= 8 && minute <= PHASE_MINUTES, bloodPressure: minute === 8 || minute === 10 };
  return { heartRate: minute >= 1 && minute <= PHASE_MINUTES, bloodPressure: [1, 3, 5, 10].includes(minute) };
}

/** The next minute with a planned measurement after [minute], or null. */
export function nextPlanned(phase: Phase, minute: number): number | null {
  for (let next = minute + 1; next <= PHASE_MINUTES; next++) {
    const plan = planned(phase, next);
    if (plan.heartRate || plan.bloodPressure) return next;
  }
  return null;
}

export function readingOf(readings: StandTestReadingDto[], phase: Phase, minute: number): StandTestReadingDto | undefined {
  return readings.find((r) => r.phase === phase && r.minute === minute);
}

export function isEmptyReading(reading: StandTestReadingDto): boolean {
  return reading.heartRate == null && reading.systolic == null && reading.diastolic == null && reading.spo2 == null && (reading.symptoms ?? []).length === 0;
}

/** Sets values of one minute (upsert); a minute without any value disappears. */
export function setReading(
  readings: StandTestReadingDto[],
  phase: Phase,
  minute: number,
  patch: Partial<Omit<StandTestReadingDto, 'phase' | 'minute'>>,
): StandTestReadingDto[] {
  const current = readingOf(readings, phase, minute) ?? { phase, minute };
  const next = { ...current, ...patch };
  const others = readings.filter((r) => !(r.phase === phase && r.minute === minute));
  return sortReadings(isEmptyReading(next) ? others : [...others, next]);
}

export function sortReadings(readings: StandTestReadingDto[]): StandTestReadingDto[] {
  return [...readings].sort((a, b) => (a.phase === b.phase ? a.minute - b.minute : a.phase === 'SUPINE' ? -1 : 1));
}

/** Readings as the server wants them: without empty minutes, symptoms in display order. */
export function cleanReadings(readings: StandTestReadingDto[]): StandTestReadingDto[] {
  return sortReadings(
    readings
      .filter((r) => !isEmptyReading(r))
      .map((r) => ({
        phase: r.phase,
        minute: r.minute,
        heartRate: r.heartRate ?? null,
        systolic: r.systolic ?? null,
        diastolic: r.diastolic ?? null,
        spo2: r.spo2 ?? null,
        symptoms: STAND_SYMPTOMS.filter((code) => (r.symptoms ?? []).includes(code)),
      })),
  );
}

/** Minutes with an incomplete or implausible blood pressure pair. */
export function readingIssues(readings: StandTestReadingDto[]): StandTestReadingDto[] {
  return readings.filter((r) => vitalIssue(r) === 'vitals.bpPair');
}

export function hasAlarm(readings: StandTestReadingDto[]): boolean {
  return readings.some((r) => (r.symptoms ?? []).some((code) => ALARM_SYMPTOMS.includes(code)));
}

// ---- Guided test clock ----------------------------------------------------------------------

export interface GuidedTimes {
  /** Start of the supine phase (epoch ms). */
  startedAt: number;
  /** When the person confirmed standing; null while lying. */
  standingAt: number | null;
}

export type GuidedStage = 'SUPINE' | 'STAND_UP' | 'STANDING' | 'DONE';

export interface ClockView {
  stage: GuidedStage;
  phase: Phase;
  /** Time since the start of the phase. */
  elapsed: number;
  /** Last minute mark passed in this phase (0 before the first), at most [PHASE_MINUTES]. */
  minute: number;
}

/**
 * Where the test stands at [now]. Always computed from absolute times, so a locked screen or a
 * throttled background tab only delays the display – the next render catches up.
 */
export function clockAt(times: GuidedTimes, now: number): ClockView {
  const lying = times.standingAt === null;
  const elapsed = Math.max(0, now - (lying ? times.startedAt : (times.standingAt as number)));
  const minute = Math.min(PHASE_MINUTES, Math.floor(elapsed / MINUTE));
  const over = elapsed >= PHASE_MINUTES * MINUTE;
  if (lying) return { stage: over ? 'STAND_UP' : 'SUPINE', phase: 'SUPINE', elapsed, minute };
  return { stage: over ? 'DONE' : 'STANDING', phase: 'STANDING', elapsed, minute };
}

/** One beep when a new minute mark was passed – also when several were skipped at once. */
export function passedMark(previous: ClockView | null, next: ClockView): boolean {
  return previous !== null && previous.phase === next.phase && next.minute > previous.minute;
}

export function formatClock(ms: number): string {
  const total = Math.floor(ms / 1000);
  return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, '0')}`;
}

/** Standing minute at an abort, or null while still lying. */
export function abortMinute(view: ClockView): number | null {
  return view.phase === 'STANDING' ? view.minute : null;
}

// ---- Draft of a guided test ------------------------------------------------------------------

export const DRAFT_KEY = 'mcas.standTest.draft';
export const DRAFT_VERSION = 1;

export interface StandTestDraft extends GuidedTimes {
  version: typeof DRAFT_VERSION;
  protocol: string;
  /** Local date of the start. */
  date: string;
  readings: StandTestReadingDto[];
}

type Store = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;

function storage(): Store | null {
  try {
    return window.localStorage;
  } catch {
    return null;
  }
}

export function saveDraft(draft: StandTestDraft, store: Store | null = storage()): void {
  try {
    store?.setItem(DRAFT_KEY, JSON.stringify(draft));
  } catch {
    // Private mode or full storage: the test still runs, it just cannot be resumed after a reload.
  }
}

export function loadDraft(store: Store | null = storage()): StandTestDraft | null {
  try {
    const raw = store?.getItem(DRAFT_KEY);
    if (!raw) return null;
    const draft = JSON.parse(raw) as Partial<StandTestDraft>;
    if (
      draft.version !== DRAFT_VERSION ||
      typeof draft.startedAt !== 'number' ||
      !(draft.standingAt === null || typeof draft.standingAt === 'number') ||
      typeof draft.protocol !== 'string' ||
      typeof draft.date !== 'string' ||
      !Array.isArray(draft.readings)
    ) {
      return null;
    }
    return draft as StandTestDraft;
  } catch {
    return null;
  }
}

export function clearDraft(store: Store | null = storage()): void {
  try {
    store?.removeItem(DRAFT_KEY);
  } catch {
    // ignore
  }
}

/** A draft can be continued while its phase is plausibly still running; otherwise it can only be saved as entered afterwards. */
export function canContinue(draft: GuidedTimes, now: number): boolean {
  return draft.standingAt === null ? now - draft.startedAt < 60 * MINUTE : now - draft.standingAt < (PHASE_MINUTES + 5) * MINUTE;
}

/** Wake Lock only exists in secure contexts (HTTPS or localhost); over plain HTTP the screen may lock. */
export function wakeLockAvailable(win: { isSecureContext: boolean; navigator: object }): boolean {
  return win.isSecureContext && 'wakeLock' in win.navigator;
}
