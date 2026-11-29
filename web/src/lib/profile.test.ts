import { describe, expect, it } from 'vitest';
import type { CatalogDto, ProfileDto, ProfileIntoleranceDto } from '../api/types.gen';
import { cardIntolerances, cleanInput, emergencyMedsFromCatalog, inputOf, intolerancesFromFoods, isDirty, sortIntolerances } from './profile';

const profile: ProfileDto = {
  name: 'Alex',
  birthDate: null,
  bloodType: null,
  diagnoses: [{ text: 'MCAS', status: 'SUSPECTED', since: null }],
  intolerances: [],
  emergencyMeds: [],
  contacts: [],
  doctors: [],
  emergencyPlan: null,
  emergencyPlanAuthor: null,
  emergencyPlanDate: null,
  anesthesiaNotes: null,
  notes: null,
  rev: 3,
  updatedAt: 1,
};

const intolerance = (substance: string, kind: string, severe = false): ProfileIntoleranceDto => ({ substance, kind, reaction: null, severe });

describe('profile helpers', () => {
  it('cleans empty rows and blank texts', () => {
    const input = {
      ...inputOf(profile),
      name: '  Alex  ',
      diagnoses: [...profile.diagnoses, { text: ' ', status: 'CONFIRMED', since: '' }],
      contacts: [{ name: 'Sam', relation: '', phone: ' 123 ' }, { name: '', relation: null, phone: '' }],
      notes: '   ',
    };
    const clean = cleanInput(input);
    expect(clean.name).toBe('Alex');
    expect(clean.diagnoses).toEqual(profile.diagnoses);
    expect(clean.contacts).toEqual([{ name: 'Sam', relation: null, phone: '123' }]);
    expect(clean.notes).toBeNull();
    expect(clean.baseRev).toBe(3);
  });

  it('notices unsaved changes, not whitespace', () => {
    expect(isDirty(profile, inputOf(profile))).toBe(false);
    expect(isDirty(profile, { ...inputOf(profile), name: 'Alex ' })).toBe(false);
    expect(isDirty(profile, { ...inputOf(profile), name: 'Sam' })).toBe(true);
  });

  it('orders intolerances: severe drugs and excipients first, foods last; the card shows drugs and excipients only', () => {
    const items = [intolerance('Tomate', 'FOOD', true), intolerance('Latex', 'OTHER'), intolerance('Mannitol', 'EXCIPIENT'), intolerance('Codein', 'DRUG', true)];
    expect(sortIntolerances(items).map((i) => i.substance)).toEqual(['Codein', 'Mannitol', 'Latex', 'Tomate']);
    expect(cardIntolerances(items).map((i) => i.substance)).toEqual(['Codein', 'Mannitol']);
  });

  it('takes names from the catalogue, never a dose', () => {
    const catalog = {
      medications: [
        { id: 'm1', name: 'Adrenalin', brand: 'Pen', kind: 'EMERGENCY', isActive: true, defaultDose: 0.3 },
        { id: 'm2', name: 'Cetirizin', brand: null, kind: 'H1', isActive: true, defaultDose: 10 },
        { id: 'm3', name: 'Alt', brand: null, kind: 'EMERGENCY', isActive: false, defaultDose: 1 },
      ],
      foods: [
        { id: 'f1', name: 'Tomate', tolerance: 'AVOID' },
        { id: 'f2', name: 'Reis', tolerance: 'SAFE' },
        { id: 'f3', name: 'Käse', tolerance: 'AVOID' },
      ],
    } as unknown as CatalogDto;
    expect(emergencyMedsFromCatalog(catalog, [])).toEqual([{ medicationDefId: 'm1', name: 'Adrenalin (Pen)', dose: null, instructions: null }]);
    expect(emergencyMedsFromCatalog(catalog, [{ medicationDefId: 'm1', name: 'x', dose: null, instructions: null }])).toEqual([]);
    expect(intolerancesFromFoods(catalog, [intolerance('tomate ', 'FOOD')])).toEqual([{ substance: 'Käse', kind: 'FOOD', reaction: null, severe: false }]);
  });
});
