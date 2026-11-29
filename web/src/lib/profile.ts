import type {
  CatalogDto,
  ProfileDto,
  ProfileInput,
  ProfileIntoleranceDto,
  ProfileMedicationDto,
} from '../api/types.gen';

export const DIAGNOSIS_STATUSES = ['CONFIRMED', 'SUSPECTED'] as const;
export const INTOLERANCE_KINDS = ['DRUG', 'EXCIPIENT', 'FOOD', 'OTHER'] as const;
export const BLOOD_TYPES = ['0+', '0-', 'A+', 'A-', 'B+', 'B-', 'AB+', 'AB-'] as const;

const blank = (value: string | null | undefined) => (value ?? '').trim() === '';
const orNull = (value: string | null | undefined) => (blank(value) ? null : (value ?? '').trim());

export function inputOf(profile: ProfileDto): ProfileInput {
  return {
    name: profile.name,
    birthDate: profile.birthDate,
    bloodType: profile.bloodType,
    diagnoses: profile.diagnoses,
    intolerances: profile.intolerances,
    emergencyMeds: profile.emergencyMeds,
    contacts: profile.contacts,
    doctors: profile.doctors,
    emergencyPlan: profile.emergencyPlan,
    emergencyPlanAuthor: profile.emergencyPlanAuthor,
    emergencyPlanDate: profile.emergencyPlanDate,
    anesthesiaNotes: profile.anesthesiaNotes,
    notes: profile.notes,
    baseRev: profile.rev,
  };
}

/** Trims texts and drops list rows without their required field (an empty row someone added and left). */
export function cleanInput(input: ProfileInput): ProfileInput {
  return {
    ...input,
    name: orNull(input.name),
    birthDate: orNull(input.birthDate),
    bloodType: orNull(input.bloodType),
    diagnoses: input.diagnoses.filter((d) => !blank(d.text)).map((d) => ({ ...d, text: d.text.trim(), since: orNull(d.since) })),
    intolerances: input.intolerances
      .filter((i) => !blank(i.substance))
      .map((i) => ({ ...i, substance: i.substance.trim(), reaction: orNull(i.reaction) })),
    emergencyMeds: input.emergencyMeds
      .filter((m) => !blank(m.name))
      .map((m) => ({ ...m, name: m.name.trim(), dose: orNull(m.dose), instructions: orNull(m.instructions) })),
    contacts: input.contacts
      .filter((c) => !blank(c.name) || !blank(c.phone))
      .map((c) => ({ name: c.name.trim(), relation: orNull(c.relation), phone: c.phone.trim() })),
    doctors: input.doctors
      .filter((d) => !blank(d.name))
      .map((d) => ({ name: d.name.trim(), specialty: orNull(d.specialty), phone: orNull(d.phone), address: orNull(d.address) })),
    emergencyPlan: orNull(input.emergencyPlan),
    emergencyPlanAuthor: orNull(input.emergencyPlanAuthor),
    emergencyPlanDate: orNull(input.emergencyPlanDate),
    anesthesiaNotes: orNull(input.anesthesiaNotes),
    notes: orNull(input.notes),
  };
}

export function isDirty(saved: ProfileDto, draft: ProfileInput): boolean {
  const { baseRev: _ignored, ...current } = cleanInput(draft);
  const { baseRev: _alsoIgnored, ...stored } = cleanInput(inputOf(saved));
  return JSON.stringify(current) !== JSON.stringify(stored);
}

const KIND_ORDER: Record<string, number> = { DRUG: 0, EXCIPIENT: 0, OTHER: 1, FOOD: 2 };

/** Card and sheet order: severe drug/excipient reactions first, foods last. */
export function sortIntolerances(items: ProfileIntoleranceDto[]): ProfileIntoleranceDto[] {
  return [...items].sort(
    (a, b) => (KIND_ORDER[a.kind] ?? 1) - (KIND_ORDER[b.kind] ?? 1) || Number(b.severe) - Number(a.severe),
  );
}

/** What the small card lists under "drug intolerances"; foods and the rest are on the sheet. */
export function cardIntolerances(items: ProfileIntoleranceDto[]): ProfileIntoleranceDto[] {
  return sortIntolerances(items).filter((item) => item.kind === 'DRUG' || item.kind === 'EXCIPIENT');
}

/** Emergency medication of the catalogue not listed yet: name (and brand) only, never the logging default dose. */
export function emergencyMedsFromCatalog(catalog: CatalogDto, existing: ProfileMedicationDto[]): ProfileMedicationDto[] {
  const known = new Set(existing.map((m) => m.medicationDefId).filter(Boolean));
  return catalog.medications
    .filter((med) => med.kind === 'EMERGENCY' && med.isActive && !known.has(med.id))
    .map((med) => ({ medicationDefId: med.id, name: med.brand ? `${med.name} (${med.brand})` : med.name, dose: null, instructions: null }));
}

/** Foods the person marked "avoid", not listed yet – as food intolerances, not marked severe. */
export function intolerancesFromFoods(catalog: CatalogDto, existing: ProfileIntoleranceDto[]): ProfileIntoleranceDto[] {
  const known = new Set(existing.map((i) => i.substance.trim().toLowerCase()));
  return catalog.foods
    .filter((food) => food.tolerance === 'AVOID' && !known.has(food.name.trim().toLowerCase()))
    .map((food) => ({ substance: food.name, kind: 'FOOD', reaction: null, severe: false }));
}
