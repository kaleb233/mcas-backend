import dayjs from 'dayjs';
import { ISO } from './dates';

/** Sections of the doctor's report in print order; the header with the profile is always printed. */
export const REPORT_SECTIONS = ['summary', 'symptoms', 'reactions', 'medications', 'labs', 'triggers', 'foods', 'vitals', 'photos'] as const;
export type ReportSection = (typeof REPORT_SECTIONS)[number];

export const PERIOD_PRESETS = [1, 3, 6, 12] as const;

/** First day of a period of [months] months that ends on [to] (inclusive). */
export function periodFrom(to: string, months: number): string {
  return dayjs(to).subtract(months, 'month').add(1, 'day').format(ISO);
}

/** What the print tab shows. It stays in this browser (localStorage), never in the URL: browsers print the URL. */
export interface ReportJob {
  version: 1;
  from: string;
  to: string;
  sections: ReportSection[];
  photoIds: string[];
  /** Questions for the appointment; deleted on logout. */
  concerns: string;
  /** Free-text notes from the journal (reaction comments) – off by default. */
  includeNotes: boolean;
}

export const JOB_KEY = 'mcas.report.job';

type Store = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;

function storage(): Store | null {
  try {
    return window.localStorage;
  } catch {
    return null;
  }
}

export function defaultJob(today: string): ReportJob {
  return { version: 1, from: periodFrom(today, 3), to: today, sections: [...REPORT_SECTIONS], photoIds: [], concerns: '', includeNotes: false };
}

const isDate = (value: unknown): value is string => typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value);

export function loadJob(store: Store | null = storage()): ReportJob | null {
  try {
    const raw = store?.getItem(JOB_KEY);
    if (!raw) return null;
    const job = JSON.parse(raw) as Partial<ReportJob>;
    if (job.version !== 1 || !isDate(job.from) || !isDate(job.to) || !Array.isArray(job.sections) || !Array.isArray(job.photoIds)) return null;
    return {
      version: 1,
      from: job.from,
      to: job.to,
      sections: REPORT_SECTIONS.filter((section) => job.sections?.includes(section)),
      photoIds: job.photoIds.filter((id): id is string => typeof id === 'string'),
      concerns: typeof job.concerns === 'string' ? job.concerns : '',
      includeNotes: job.includeNotes === true,
    };
  } catch {
    return null;
  }
}

export function saveJob(job: ReportJob, store: Store | null = storage()): void {
  try {
    store?.setItem(JOB_KEY, JSON.stringify(job));
  } catch {
    // Private mode: the print tab then falls back to the defaults.
  }
}

/** On logout: the questions for the appointment are personal and must not survive in the browser. */
export function clearJob(store: Store | null = storage()): void {
  try {
    store?.removeItem(JOB_KEY);
  } catch {
    // ignore
  }
}

/** Shown items and how many did not fit – the card never cuts an entry in half and always says "+N". */
export function fitWhole<T>(items: T[], max: number): { shown: T[]; hidden: number } {
  return { shown: items.slice(0, max), hidden: Math.max(0, items.length - max) };
}

/** The PDF file name browsers suggest is the document title. */
export function reportTitle(prefix: string, from: string, to: string): string {
  return `${prefix} ${from} – ${to}`;
}
