import type { TFunction } from 'i18next';
import type { SymptomDefDto } from '../api/types.gen';

export const ORGAN_SYSTEMS = ['SKIN', 'GI', 'CARDIO', 'RESPIRATORY', 'NEURO', 'MUSCULOSKELETAL', 'GENERAL', 'OTHER'] as const;

export const ORGAN_COLORS: Record<string, string> = {
  SKIN: 'pink',
  GI: 'orange',
  CARDIO: 'red',
  RESPIRATORY: 'cyan',
  NEURO: 'violet',
  MUSCULOSKELETAL: 'yellow',
  GENERAL: 'gray',
  OTHER: 'gray',
};

export const GRADE_COLORS: Record<number, string> = { 1: 'yellow', 2: 'orange', 3: 'red', 4: 'grape' };

/** Organ systems where any reaction calls for medical supervision before re-testing. */
export const CRITICAL_ORGANS = new Set(['RESPIRATORY', 'CARDIO']);

/** Built-in symptoms show their localized name until the user renames them. */
export function symptomName(def: Pick<SymptomDefDto, 'name' | 'seedKey'> | undefined, t: TFunction): string {
  if (!def) return '?';
  if (def.name) return def.name;
  if (def.seedKey) return t(`symptoms.${def.seedKey}`, { defaultValue: def.seedKey });
  return '?';
}

/** 0 → 1 → 2 → 3 → 0: one tap per step in the quick symptom picker. */
export function nextSeverity(current: number): number {
  return current >= 3 ? 0 : current + 1;
}

/** Σ over organ systems of the highest severity, the same rule the server uses for the day burden. */
export function burden(entries: { organSystem: string; severity: number }[]): number {
  const max = new Map<string, number>();
  for (const entry of entries) max.set(entry.organSystem, Math.max(max.get(entry.organSystem) ?? 0, entry.severity));
  return [...max.values()].reduce((sum, value) => sum + value, 0);
}
