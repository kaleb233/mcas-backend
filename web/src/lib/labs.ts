import dayjs from 'dayjs';
import type { TFunction } from 'i18next';
import type { LabResultDto, LabTestDto, TryptaseRuleDto } from '../api/types.gen';

export const LAB_CATEGORIES = ['MAST_CELL', 'IMMUNE', 'INFLAMMATION', 'BLOOD_COUNT', 'OTHER'] as const;
export const SPECIMENS = ['SERUM', 'PLASMA', 'WHOLE_BLOOD', 'URINE_24H', 'URINE_SPOT', 'OTHER'] as const;
export const LAB_CONTEXTS = ['BASELINE', 'ACUTE', 'ROUTINE'] as const;
export type LabContext = (typeof LAB_CONTEXTS)[number];

export const CATEGORY_COLORS: Record<string, string> = {
  MAST_CELL: 'grape',
  IMMUNE: 'indigo',
  INFLAMMATION: 'orange',
  BLOOD_COUNT: 'red',
  OTHER: 'gray',
};

export const CONTEXT_COLORS: Record<string, string> = { BASELINE: 'teal', ACUTE: 'red', ROUTINE: 'gray' };

/** "Met" asks for a look by a doctor; "not met" is no all-clear, so it stays neutral. */
export const OUTCOME_COLORS: Record<string, string> = {
  MET: 'orange',
  NOT_MET: 'gray',
  UNCLEAR: 'yellow',
  NO_BASELINE: 'gray',
  UNIT_NOT_COMPARABLE: 'gray',
  NO_VALUE: 'gray',
};

export const TIMING_COLORS: Record<string, string> = {
  EARLY: 'yellow',
  OPTIMAL: 'teal',
  WINDOW: 'teal',
  LATE: 'yellow',
  BEFORE_ONSET: 'yellow',
  UNKNOWN: 'gray',
};

const COMPARATOR_SYMBOLS: Record<string, string> = { '<': '<', '<=': '≤', '>': '>', '>=': '≥' };

/** Built-in tests show their localized name until the user renames them. */
export function labTestName(test: Pick<LabTestDto, 'name' | 'seedKey'> | undefined, t: TFunction): string {
  if (!test) return '?';
  if (test.name) return test.name;
  if (test.seedKey) return t(`labTests.${test.seedKey}`, { defaultValue: test.seedKey });
  return '?';
}

export function formatNumber(value: number, locale: string): string {
  return value.toLocaleString(locale, { maximumFractionDigits: 3 });
}

export function comparatorSymbol(comparator: string | null | undefined): string {
  return comparator ? (COMPARATOR_SYMBOLS[comparator] ?? comparator) : '';
}

/** "9,4", "< 1,0", "negativ". */
export function formatLabValue(result: Pick<LabResultDto, 'value' | 'comparator' | 'valueText'>, locale: string): string {
  if (result.value === null || result.value === undefined) return result.valueText ?? '';
  const prefix = result.comparator ? `${comparatorSymbol(result.comparator)} ` : '';
  return prefix + formatNumber(result.value, locale);
}

/** The reference as printed on the report; otherwise built from the numbers. */
export function formatReference(result: Pick<LabResultDto, 'refLow' | 'refHigh' | 'refText'>, locale: string): string {
  if (result.refText) return result.refText;
  if (result.refLow !== null && result.refHigh !== null) return `${formatNumber(result.refLow, locale)}–${formatNumber(result.refHigh, locale)}`;
  if (result.refHigh !== null) return `≤ ${formatNumber(result.refHigh, locale)}`;
  if (result.refLow !== null) return `≥ ${formatNumber(result.refLow, locale)}`;
  return '';
}

const NUMBER = String.raw`[+-]?\d+(?:[.,]\d+)?`;

export function parseDecimal(text: string): number | null {
  const trimmed = text.trim();
  if (!new RegExp(`^${NUMBER}$`).test(trimmed)) return null;
  return Number(trimmed.replace(',', '.'));
}

export interface ParsedValue {
  value: number | null;
  comparator: string | null;
  valueText: string | null;
}

/** "9,4" → number, "< 1,0" / "≥ 200" → number at a limit, anything else ("negativ") → text. */
export function parseValueInput(text: string): ParsedValue | null {
  const trimmed = text.trim();
  if (!trimmed) return null;
  const match = new RegExp(`^(<=|>=|≤|≥|<|>)?\\s*(${NUMBER})$`).exec(trimmed);
  if (!match) return { value: null, comparator: null, valueText: trimmed };
  const symbol = match[1];
  const comparator = symbol === '≤' ? '<=' : symbol === '≥' ? '>=' : (symbol ?? null);
  return { value: Number(match[2].replace(',', '.')), comparator, valueText: null };
}

/** For editing: the value as it would be typed. */
export function valueInput(result: Pick<LabResultDto, 'value' | 'comparator' | 'valueText'>, locale: string): string {
  return formatLabValue(result, locale);
}

export interface ParsedReference {
  refLow: number | null;
  refHigh: number | null;
  refText: string | null;
}

/**
 * Keeps the reference exactly as typed (refText) and reads bounds where it can, so values can be
 * flagged: "3–11", "3 - 11", "< 11,4", "≤ 5", "bis 5", "> 10", "ab 10".
 */
export function parseReferenceInput(text: string): ParsedReference {
  const trimmed = text.trim();
  if (!trimmed) return { refLow: null, refHigh: null, refText: null };
  const num = (value: string) => Number(value.replace(',', '.'));
  const range = new RegExp(`^(${NUMBER})\\s*(?:-|–|—|bis|to)\\s*(${NUMBER})$`, 'i').exec(trimmed);
  if (range) {
    const low = num(range[1]);
    const high = num(range[2]);
    if (low <= high) return { refLow: low, refHigh: high, refText: trimmed };
  }
  const upper = new RegExp(`^(?:<=|≤|<|bis|up to)\\s*(${NUMBER})$`, 'i').exec(trimmed);
  if (upper) return { refLow: null, refHigh: num(upper[1]), refText: trimmed };
  const lower = new RegExp(`^(?:>=|≥|>|ab|from)\\s*(${NUMBER})$`, 'i').exec(trimmed);
  if (lower) return { refLow: num(lower[1]), refHigh: null, refText: trimmed };
  return { refLow: null, refHigh: null, refText: trimmed };
}

export function referenceInput(result: Pick<LabResultDto, 'refLow' | 'refHigh' | 'refText'>, locale: string): string {
  return formatReference(result, locale);
}

/** HIGH/LOW against the value's own reference, like the server; values at a limit only when that settles it. */
export function flagOf(result: Pick<LabResultDto, 'value' | 'comparator' | 'refLow' | 'refHigh'>): 'HIGH' | 'LOW' | null {
  const { value, refLow: low, refHigh: high } = result;
  if (value === null) return null;
  switch (result.comparator) {
    case '<':
      return low !== null && value <= low ? 'LOW' : null;
    case '<=':
      return low !== null && value < low ? 'LOW' : null;
    case '>':
      return high !== null && value >= high ? 'HIGH' : null;
    case '>=':
      return high !== null && value > high ? 'HIGH' : null;
    default:
      if (high !== null && value > high) return 'HIGH';
      if (low !== null && value < low) return 'LOW';
      return null;
  }
}

/** Sampling time, or noon of the date when only the date is known. */
export function resultTime(result: Pick<LabResultDto, 'date' | 'timestamp'>): number {
  return result.timestamp ?? dayjs(`${result.date}T12:00`).valueOf();
}

export function newestFirst<T extends Pick<LabResultDto, 'date' | 'timestamp' | 'createdAt'>>(results: T[]): T[] {
  return [...results].sort((a, b) => resultTime(b) - resultTime(a) || b.createdAt - a.createdAt);
}

/** The latest value of a test, used to pre-fill unit and reference of the next one. */
export function latestOf(results: LabResultDto[], labTestId: string): LabResultDto | undefined {
  return newestFirst(results.filter((result) => result.labTestId === labTestId))[0];
}

/** "1,2 × 5,1 + 2 = 8,1" in the rule's unit; the offset is derived so other prefixes stay right. */
export function ruleFormula(rule: Pick<TryptaseRuleDto, 'baseline'>, locale: string): string {
  const baseline = rule.baseline;
  if (!baseline) return '';
  const offset = Number((baseline.threshold - 1.2 * baseline.value).toPrecision(6));
  const symbol = comparatorSymbol(baseline.thresholdComparator);
  const value = `${symbol ? `${symbol} ` : ''}${formatNumber(baseline.value, locale)}`;
  const threshold = `${symbol ? `${symbol} ` : ''}${formatNumber(baseline.threshold, locale)}`;
  return `${formatNumber(1.2, locale)} × ${value} + ${formatNumber(offset, locale)} = ${threshold}`;
}
