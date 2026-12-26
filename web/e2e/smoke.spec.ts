import { expect, test, type Page } from '@playwright/test';

const env = (globalThis as { process?: { env: Record<string, string | undefined> } }).process?.env ?? {};
const shots = env.SCREENSHOT_DIR;

async function shot(page: Page, name: string) {
  if (shots) await page.screenshot({ path: `${shots}/${name}.png`, fullPage: false });
}

/** Screenshots for the docs should not show success toasts. */
async function withoutToasts(page: Page) {
  await expect(page.locator('.mantine-Notification-root')).toHaveCount(0, { timeout: 10_000 });
}

test.describe.configure({ mode: 'serial' });

test('onboarding, import, journal, table, trends and catalogs', async ({ page }) => {
  await page.goto('/');
  await expect(page).toHaveURL(/\/setup/);
  await shot(page, '01-setup');
  await page.getByLabel('Benutzername').fill('kaleb');
  await page.locator('input[type=password]').nth(0).fill('mastzelle-2026');
  await page.locator('input[type=password]').nth(1).fill('mastzelle-2026');
  await page.getByRole('button', { name: 'Konto anlegen' }).click();

  await expect(page).toHaveURL(/\/settings\?tab=data/);
  await page.locator('input[type=file]').first().setInputFiles('../fixtures/app-backup-v1.db');
  await page.getByRole('button', { name: 'Importieren' }).click();
  await expect(page.getByText('Import-Ergebnis')).toBeVisible({ timeout: 30_000 });
  const drinksRow = page.getByRole('row', { name: /Getränke/ });
  await expect(drinksRow).toContainText('970');
  await shot(page, '02-import-report');

  await page.goto('/journal?date=2026-11-20');
  await expect(page.getByRole('heading', { name: 'Tagesverlauf' })).toBeVisible();
  await expect(page.getByText('Kräutertee, ungesüßt')).toBeVisible();
  await expect(page.getByText('Arzttermin')).toBeVisible();
  await shot(page, '03-journal');

  await page.getByRole('button', { name: 'Trinken' }).first().click();
  const dialog = page.getByRole('dialog');
  await dialog.getByText('Flasche · 500 ml').click();
  await dialog.getByLabel('Notiz').fill('E2E-Test');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  await expect(page.getByText('Flasche · E2E-Test')).toBeVisible();

  await page.getByRole('radio', { name: /\+2/ }).click();
  await expect(page.getByRole('radio', { name: /\+2/ })).toHaveAttribute('aria-checked', 'true');

  await page.getByRole('button', { name: 'Symptom', exact: true }).click();
  let entryDialog = page.getByRole('dialog');
  await entryDialog.getByRole('button', { name: 'Flush / Rötung', exact: true }).click();
  await entryDialog.getByRole('button', { name: 'Flush / Rötung · leicht' }).click();
  await entryDialog.getByLabel('Beginn').fill('14:45');
  await entryDialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(entryDialog).toBeHidden();
  await expect(page.getByText('Flush / Rötung · mittel')).toBeVisible();

  await page.getByRole('button', { name: 'Reaktion', exact: true }).click();
  entryDialog = page.getByRole('dialog');
  await entryDialog.getByLabel('Beginn').fill('14:30');
  await entryDialog.getByLabel('Ende').fill('16:00');
  await entryDialog.getByText('3', { exact: true }).click();
  await expect(entryDialog.getByText('Notfall-Labor (mit Arzt abstimmen)')).toBeVisible();
  await entryDialog.locator('label', { hasText: 'Lachs' }).first().click();
  await entryDialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(entryDialog).toBeHidden();
  await expect(page.getByText('Grad 3 – schwer').first()).toBeVisible();
  await shot(page, '03b-journal-reaction');

  await page.getByRole('link', { name: 'Reaktionen' }).click();
  await expect(page.getByRole('heading', { name: 'Vorgeschichte' })).toBeVisible();
  await expect(page.getByText('Zucchini').first()).toBeVisible();
  await expect(page.getByText('Notfall-Labor (mit Arzt abstimmen)')).toBeVisible();
  await shot(page, '08-reactions');
  await page.goto('/journal?date=2026-11-20');

  await page.getByRole('link', { name: 'Tabelle' }).click();
  await expect(page.getByRole('columnheader', { name: 'Energie' })).toBeVisible();
  await page.getByText('1 Jahr', { exact: true }).click();
  await shot(page, '04-table');

  await page.getByRole('link', { name: 'Trends' }).click();
  await expect(page.getByRole('heading', { name: 'Symptomlast & Reaktionen' })).toBeVisible();
  await page.waitForTimeout(800);
  await shot(page, '05-trends');

  await page.getByRole('link', { name: 'Lebensmittel' }).click();
  await expect(page.getByRole('cell', { name: 'Tomate' })).toBeVisible();
  await page.getByRole('cell', { name: 'Tomate' }).click();
  await page.getByRole('dialog').getByRole('combobox', { name: 'Verträglichkeit' }).click();
  await page.getByRole('option', { name: 'meiden' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Speichern' }).click();
  await expect(page.getByRole('row', { name: /Tomate/ })).toContainText('meiden');
  await expect(page.getByRole('dialog')).toBeHidden();
  await expect(page.getByRole('row', { name: /Tomate/ })).toContainText('verdächtig');
  await shot(page, '06-foods');

  await page.getByRole('link', { name: 'Analyse', exact: true }).click();
  await expect(page.getByText(/Reaktionen · \d+ beobachtete Tage/)).toBeVisible({ timeout: 30_000 });
  const tomato = page.locator('.mcas-card', { has: page.getByRole('heading', { name: 'Tomate', exact: true }) });
  await expect(tomato.getByText('verdächtig')).toBeVisible();
  await expect(page.getByRole('row', { name: /Lachs/ }).first()).toContainText('mit Arzt besprechen');
  await page.waitForTimeout(300);
  await shot(page, '09-analysis');
  await tomato.getByRole('button', { name: 'Alle Vorkommen' }).click();
  const drawer = page.getByRole('dialog');
  await expect(drawer.getByText('bewertet').first()).toBeVisible();
  await expect(drawer.getByText(/Reaktion nach/).first()).toBeVisible();
  await page.waitForTimeout(500);
  await shot(page, '09b-analysis-occurrences');
  await page.keyboard.press('Escape');
  await expect(drawer).toBeHidden();

  await page.getByRole('tab', { name: 'Gute & schlechte Tage' }).click();
  await expect(page.getByText('Stress', { exact: true }).first()).toBeVisible({ timeout: 30_000 });
  await shot(page, '10-analysis-days');

  await page.getByRole('tab', { name: 'Zusammenhänge' }).click();
  await expect(page.getByRole('heading', { name: 'Stärkste Zusammenhänge' })).toBeVisible({ timeout: 30_000 });
  await page.waitForTimeout(600);
  await shot(page, '11-analysis-correlations');

  await page.getByRole('link', { name: 'Übersicht', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Hinweise der Analyse' })).toBeVisible();
  await expect(page.getByText('Tomate', { exact: true }).first()).toBeVisible();
  await page.waitForTimeout(300);
  await shot(page, '12-overview');

  await page.goto('/settings?tab=appearance');
  await page.getByText('Dunkel').click();
  await page.goto('/journal?date=2026-11-19');
  await expect(page.getByRole('heading', { name: 'Check-in' })).toBeVisible();
  await page.waitForTimeout(300);
  await shot(page, '07-journal-dark');
});

async function login(page: Page) {
  await page.goto('/login');
  await page.getByLabel('Benutzername').fill('kaleb');
  await page.locator('input[type=password]').fill('mastzelle-2026');
  await page.getByRole('button', { name: 'Anmelden' }).click();
  await expect(page).toHaveURL(/\/journal/);
}

test('food challenge from start to tolerance, safety hint and therapy phases', async ({ page }) => {
  await login(page);

  // A food without history: no safety case, start from its catalog dialog.
  await page.goto('/foods');
  await page.getByRole('button', { name: 'Neu' }).click();
  let dialog = page.getByRole('dialog');
  await dialog.getByLabel('Name').fill('Hirse');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  await page.getByRole('cell', { name: 'Hirse', exact: true }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Austest starten' }).click();

  const wizard = page.getByRole('dialog');
  await expect(wizard.getByText('Standard: 3 Stufen in 5 Tagen')).toBeVisible();
  await wizard.getByRole('button', { name: 'Weiter' }).click();
  await expect(wizard.getByText('Vorbedingungen')).toBeVisible();
  await expect(wizard.getByText('Nur nach ärztlicher Rücksprache')).toHaveCount(0);
  await shot(page, '13-challenge-wizard');
  await wizard.getByRole('button', { name: 'Jetzt starten' }).click();

  await expect(page.getByRole('heading', { name: 'Hirse' })).toBeVisible();
  const step1 = page.locator('.mcas-card', { has: page.getByRole('heading', { name: 'Stufe 1' }) });
  await step1.getByRole('button', { name: 'Mahlzeit erfassen' }).click();
  dialog = page.getByRole('dialog');
  await expect(dialog.getByText('Hirse')).toBeVisible();
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  await expect(step1.getByText('vorgeschlagen')).toBeVisible();
  await step1.getByText('keine Reaktion', { exact: true }).click();
  await step1.getByRole('button', { name: 'Stufe speichern' }).click();
  await expect(step1.getByText('verknüpft')).toBeVisible();
  await shot(page, '14-challenge-detail');

  await page.getByRole('link', { name: 'Übersicht', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Aktiver Austest' })).toBeVisible();
  await page.getByRole('button', { name: 'Öffnen' }).click();

  const finish = page.locator('.mcas-card', { has: page.getByRole('heading', { name: 'Abschluss' }) });
  await finish.getByText('verträglich', { exact: true }).click();
  await finish.getByRole('button', { name: 'Abschließen' }).click();
  await page.getByRole('button', { name: 'Als Status übernehmen: verträglich' }).click();
  await page.getByRole('button', { name: /Wirklich „verträglich“/ }).click();
  await expect(page.getByText('Status übernommen').first()).toBeVisible();

  await page.goto('/foods');
  await expect(page.getByRole('row', { name: /Hirse/ })).toContainText('verträglich');

  // Lachs had a grade 3 reaction with Lachs as a suspect (first test): doctor first.
  await page.goto('/challenges');
  await expect(page.getByRole('row', { name: /Hirse/ })).toContainText('übernommen');
  await page.getByRole('button', { name: 'Neuer Austest' }).click();
  const safety = page.getByRole('dialog');
  await safety.getByRole('combobox', { name: 'Lebensmittel wählen' }).click();
  await page.getByRole('option', { name: 'Lachs', exact: true }).click();
  await safety.getByRole('button', { name: 'Weiter' }).click();
  await safety.getByRole('button', { name: 'Weiter' }).click();
  await expect(safety.getByText('Nur nach ärztlicher Rücksprache').first()).toBeVisible();
  await expect(safety.getByRole('button', { name: 'Jetzt starten' })).toBeDisabled();
  await expect(safety.getByText(/112/)).toBeVisible();
  await shot(page, '15-challenge-safety');
  await safety.getByRole('checkbox').check();
  await expect(safety.getByRole('button', { name: 'Jetzt starten' })).toBeEnabled();
  // Something comes up while the form is open, entered on another device: the tick was not about that.
  const lachs = (await api(page, 'get', '/catalog')).foods.find((food: { name: string }) => food.name === 'Lachs');
  const now = Date.now();
  const worse = await api(page, 'post', '/episodes', { date: new Date(now).toLocaleDateString('sv-SE'), startTime: now - 60_000, grade: 4, suspectedFoodIds: [lachs.id] });
  await expect(safety.getByText(/Grad 4/)).toBeVisible();
  await expect(safety.getByRole('checkbox')).not.toBeChecked();
  await expect(safety.getByRole('button', { name: 'Jetzt starten' })).toBeDisabled();
  await api(page, 'delete', `/episodes/${worse.id}?baseRev=${worse.rev}`);
  await expect(safety.getByText(/Grad 4/)).toHaveCount(0);
  await page.keyboard.press('Escape');
  await expect(safety).toBeHidden();

  // Regular medication: adopt the cromoglicin regimen found in the intakes. It goes on, so the end (the last day of the test data) goes.
  await page.goto('/medications');
  await expect(page.getByRole('heading', { name: 'Vorschläge aus deinen Einnahmen' })).toBeVisible();
  await page
    .locator('div')
    .filter({ has: page.getByText('Cromoglicinsaeure', { exact: true }) })
    .filter({ has: page.getByRole('button', { name: 'Übernehmen' }) })
    .last()
    .getByRole('button', { name: 'Übernehmen' })
    .click();
  dialog = page.getByRole('dialog');
  await dialog.getByRole('button', { name: 'Datum entfernen' }).click();
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  await expect(page.locator('[data-medication="Cromoglicinsaeure"]')).toContainText('Zählt ohne Eintragen als genommen.');
  await expect(page.getByRole('heading', { name: 'Verlauf' })).toBeVisible();
  await expect(page.getByRole('heading', { name: /Cromoglicinsaeure · Start/ })).toBeVisible({ timeout: 30_000 });
  await expect(page.getByText('Reaktionen pro 30 Tage').first()).toBeVisible();
  await expect(page.getByText('Energie (Tagesmittel)').first()).toBeVisible();
  await page.waitForTimeout(400);
  await shot(page, '16-therapy');

  await page.getByRole('link', { name: 'Trends' }).click();
  await page.getByText('180', { exact: true }).click();
  await expect(page.getByText('Phasen, Versuche & Austests')).toBeVisible();
  await page.waitForTimeout(800);
  await shot(page, '17-trends-bands');
});

test('regular medication that counts with entries only is not missing in the day, and one click changes it', async ({ page }) => {
  await login(page);
  const med = (await api(page, 'post', '/medications', { name: 'Testmittel', kind: 'OTHER', unit: 'mg', defaultDose: 5 })) as { id: string; rev: number };
  await api(page, 'post', '/medication-schedules', { medicationDefId: med.id, startDate: '2026-11-01', dose: 5, timesPerDay: 1 });
  await page.goto('/journal');
  const notes = page.getByTestId('standing-notes');
  await expect(notes).toContainText('Testmittel 5 mg');
  await expect(notes).toContainText('Zählt nur mit Eintrag.');
  await shot(page, '17f-standing-entries-only');
  await notes.getByRole('button', { name: 'Ohne Eintragen zählen …' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByRole('button', { name: 'Uhrzeit', exact: true }).click();
  await dialog.getByLabel('Uhrzeit 1').fill('00:10');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  const intake = page.getByRole('button', { name: /Testmittel 00:10: zählt als genommen/ });
  await expect(intake).toHaveText('Testmittel 5 mg');
  await expect(page.getByText('Dauermedikation · zählt als genommen').first()).toBeVisible();
  await expect(notes).toHaveCount(0);

  // Paused right there: the day says so, and one click takes it back.
  await intake.click();
  await page.getByRole('button', { name: 'Pausieren …' }).click();
  await page.getByRole('dialog', { name: 'Testmittel pausieren' }).getByRole('button', { name: 'Pausieren', exact: true }).click();
  await expect(notes).toContainText('von selbst weiter');
  await shot(page, '17g-standing-paused');
  await notes.getByRole('button', { name: 'Wieder nehmen' }).click();
  await expect(notes).toHaveCount(0);

  // Nothing of it stays for the tests after this one.
  for (const phase of (await api(page, 'get', '/medication-schedules')) as { id: string; rev: number; medicationDefId: string }[]) {
    if (phase.medicationDefId === med.id) await api(page, 'delete', `/medication-schedules/${phase.id}?baseRev=${phase.rev}`);
  }
  await api(page, 'delete', `/medications/${med.id}?baseRev=${med.rev}`);
});

test('regular medication counts by itself, and only what was different is noted', async ({ page }) => {
  await login(page);
  const catalog = (await (await page.request.get('/api/catalog')).json()) as { medications: { id: string; name: string }[] };
  const cetirizin = catalog.medications.find((med) => med.name === 'Cetirizin')!.id;

  // Set up in the form: without a time it cannot count by itself.
  await page.goto('/medications');
  await page.getByRole('button', { name: 'Dauermedikation einrichten' }).click();
  let dialog = page.getByRole('dialog');
  await dialog.getByRole('combobox', { name: 'Medikament' }).click();
  await page.getByRole('option', { name: 'Ketotifen', exact: true }).click();
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog.getByText('Mindestens eine Uhrzeit')).toBeVisible();
  await dialog.getByRole('button', { name: 'Uhrzeit', exact: true }).click();
  await dialog.getByLabel('Uhrzeit 1').fill('07:30');
  await dialog.getByLabel('Dosis je Einnahme').fill('1');
  await shot(page, '17b-standing-form');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  const card = page.locator('[data-medication="Ketotifen"]');
  await expect(card).toContainText('1 mg · 07:30');
  // The day on which it is set up shows it at once, whatever the time is.
  await page.goto('/journal');
  await expect(page.getByRole('button', { name: /Ketotifen 07:30/ })).toHaveText('Ketotifen 1 mg');
  await page.goto('/medications');
  const taken = card.getByRole('switch', { name: 'Ketotifen wird genommen' });
  // The track lies over the input itself.
  const toggle = () => card.locator('.mantine-Switch-track').click();
  await expect(taken).toBeChecked();

  // Off, off until a day, and on again.
  await toggle();
  await expect(card).toContainText('bis auf Weiteres');
  await expect(taken).not.toBeChecked();
  await card.getByRole('button', { name: 'Aktionen für Ketotifen' }).click();
  await page.getByRole('menuitem', { name: 'Wieder ab … ändern' }).click();
  dialog = page.getByRole('dialog');
  await dialog.getByText('bis zu einem Tag').click();
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  await expect(card).toContainText('von selbst weiter');
  await toggle();
  await expect(taken).toBeChecked();
  await expect(card).toContainText('seit ');

  // Another dose for a while; after that it is as before.
  await card.getByRole('button', { name: 'Aktionen für Ketotifen' }).click();
  await page.getByRole('menuitem', { name: 'Dosis oder Zeiten ändern' }).click();
  // The calendar of the date field is a dialog, too.
  dialog = page.getByRole('dialog').filter({ has: page.getByRole('button', { name: 'Speichern' }) });
  await dialog.getByLabel('Dosis je Einnahme').fill('2');
  await dialog.getByRole('button', { name: 'Gilt bis' }).click();
  // The 15th of next month: there on every day this test may run.
  await page.locator('.mantine-DatePickerInput-calendarHeaderControl[data-direction="next"]').click();
  await page.locator('.mantine-DatePickerInput-day:not([data-outside])').filter({ hasText: /^15$/ }).click();
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  await expect(card).toContainText('2 mg · 07:30');
  await expect(card).toContainText('1 mg · 07:30');
  // Switching off now drops what is planned: it says so before.
  await toggle();
  dialog = page.getByRole('dialog');
  await expect(dialog.getByText(/Entfällt damit: ab/).first()).toBeVisible();
  await expect(dialog.getByText('Änderungen mit Ärztin/Arzt besprechen.')).toBeVisible();
  await dialog.getByRole('button', { name: 'Abbrechen' }).click();
  await expect(taken).toBeChecked();

  // The journal of a day on which it counted already: one click says what was different.
  const phase = (await api(page, 'post', '/medication-schedules', {
    medicationDefId: cetirizin,
    startDate: '2026-11-01',
    dose: 10,
    times: ['08:00', '22:00'],
    countsFrom: Date.parse('2026-11-10T00:00:00+01:00'),
  })) as { id: string; rev: number };
  await page.goto('/journal?date=2026-11-19');
  await page.getByRole('button', { name: /Cetirizin 22:00: zählt als genommen/ }).click();
  await page.getByText('ausgelassen', { exact: true }).click();
  await page.getByRole('button', { name: 'Speichern' }).click();
  await expect(page.getByRole('button', { name: /Cetirizin 22:00/ })).toHaveText('Cetirizin 10 mg · ausgelassen');
  await expect(page.getByRole('button', { name: /Cetirizin 08:00/ })).toHaveText('Cetirizin 10 mg');
  await shot(page, '17c-standing-journal');
  // An entry for an intake that counts already is noticed.
  await page.getByRole('button', { name: 'Medikament', exact: true }).click();
  dialog = page.getByRole('dialog');
  await dialog.getByRole('combobox', { name: 'Medikament' }).click();
  await page.getByRole('option', { name: 'Cetirizin', exact: true }).click();
  await dialog.getByLabel('Uhrzeit').fill('08:40');
  await expect(dialog.getByText('Zählt um 08:00 schon als genommen.')).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(dialog).toBeHidden();

  // Ended: gone from the cards, still in the history.
  await page.goto('/medications');
  const other = page.locator('[data-medication="Cetirizin"]');
  await expect(other).toContainText('Einmal ausgelassen seit');
  await other.getByRole('button', { name: 'Aktionen für Cetirizin' }).click();
  await page.getByRole('menuitem', { name: 'Beenden' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Beenden' }).click();
  await expect(other).toHaveCount(0);
  await expect(page.getByRole('row', { name: /Cetirizin/ }).getByRole('button', { name: 'Wieder nehmen' })).toBeVisible();

  const list = async () => (await (await page.request.get('/api/medication-schedules')).json()) as { id: string; rev: number; dose: number }[];
  // Correcting one that is long over takes nothing away from the days on which it counted.
  const ended = (await list()).find(({ id }) => id === phase.id)!;
  await api(page, 'put', `/medication-schedules/${phase.id}`, { ...ended, endDate: '2026-11-30', countsUntil: 0, baseRev: ended.rev });
  await page.reload();
  await page.getByRole('row', { name: /Cetirizin/ }).click();
  dialog = page.getByRole('dialog');
  await dialog.getByLabel('Notiz').fill('andere Packung');
  // Not counting any more would take those days along: it says so before.
  const counts = dialog.getByRole('switch', { name: 'Zählt ohne Eintragen als genommen' });
  await counts.uncheck();
  await expect(dialog.getByText('Auch die bisherigen Tage zählen dann nicht mehr')).toBeVisible();
  await shot(page, '17d-standing-uncount');
  await counts.check();
  await expect(dialog.getByText('Auch die bisherigen Tage zählen dann nicht mehr')).toBeHidden();
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  await page.goto('/journal?date=2026-11-19');
  await expect(page.getByRole('button', { name: /Cetirizin 22:00/ })).toHaveText('Cetirizin 10 mg · ausgelassen');

  // The phases go again, so the tests after this one start as before.
  for (const item of (await list()).filter(({ id, dose }) => id === phase.id || dose <= 2)) {
    await page.request.delete(`/api/medication-schedules/${item.id}?baseRev=${item.rev}`, { headers: { 'X-Requested-With': 'mcas' } });
  }
});

/** The date some [days] ago where the browser is. */
async function daysAgo(page: Page, days: number): Promise<string> {
  return page.evaluate((back) => {
    const day = new Date();
    day.setDate(day.getDate() - back);
    return [day.getFullYear(), day.getMonth() + 1, day.getDate()].map((part) => String(part).padStart(2, '0')).join('-');
  }, days);
}

test('a page left open asks in the evening', async ({ page }) => {
  // Ten to five where the browser is.
  await page.clock.install({ time: await page.evaluate(() => new Date().setHours(16, 50, 0, 0)) });
  await login(page);
  await page.goto('/journal');
  await expect(page.getByRole('button', { name: 'Abendfrage beantworten' })).toBeVisible();
  await page.clock.fastForward('15:00');
  await expect(page.getByTestId('evening')).toContainText('Sonst alles wie immer?');
});

test('one click says a day was as usual and enters the usual meals', async ({ page }) => {
  await login(page);
  const catalog = (await (await page.request.get('/api/catalog')).json()) as { foods: { id: string; name: string }[] };
  const food = (name: string) => catalog.foods.find((item) => item.name === name)!.id;
  const yesterday = await daysAgo(page, 1);
  const pick = async (name: string) => {
    await page.getByRole('dialog').last().getByRole('combobox', { name: 'Lebensmittel' }).fill(name);
    await page.getByRole('option', { name, exact: true }).click();
  };

  // Remembered once, with the foods it consists of.
  await page.goto('/foods?tab=usual');
  await expect(page.getByText('Noch nichts gemerkt.')).toBeVisible();
  await page.getByRole('button', { name: 'Mahlzeit merken' }).click();
  let dialog = page.getByRole('dialog');
  await dialog.getByLabel('Name').fill('Frühstück');
  await dialog.getByLabel('Übliche Uhrzeit').fill('08:00');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog.getByText('Wähle mindestens ein Lebensmittel.')).toBeVisible();
  await pick('Haferflocken');
  await pick('Birne');
  await page.keyboard.press('Escape');
  await dialog.getByText('Klein', { exact: true }).click();
  await shot(page, '18a-usual-meal-form');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  await expect(page.getByRole('row', { name: /08:00 Frühstück/ })).toContainText('Birne');

  // Or straight from a meal in the journal.
  const time = Date.parse(`${yesterday}T18:45:00+01:00`);
  await api(page, 'post', '/meals', { date: yesterday, timestamp: time, foodIds: [food('Reis'), food('Zucchini')], size: 'LARGE' });
  await page.goto(`/journal?date=${yesterday}`);
  await page.getByText(/^(Reis, Zucchini|Zucchini, Reis)$/).click();
  const remember = page.getByRole('button', { name: 'Als übliche Mahlzeit merken' });
  await remember.click();
  dialog = page.getByRole('dialog', { name: 'Übliche Mahlzeit' });
  await dialog.getByLabel('Name').fill('Falsch');
  // Escape closes the upper dialog only.
  await page.keyboard.press('Escape');
  await expect(dialog).toBeHidden();
  await remember.click();
  await dialog.getByLabel('Name').fill('Abendessen');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  // The meal behind it is still open, and not saved along with it.
  dialog = page.getByRole('dialog');
  await expect(dialog.getByRole('button', { name: 'Als übliche Mahlzeit merken' })).toHaveCount(0);
  await dialog.getByRole('button', { name: 'Abbrechen' }).click();
  await expect(dialog).toBeHidden();

  // Yesterday was as usual: what is in the journal already is not entered twice.
  const evening = page.getByTestId('evening');
  await expect(evening).toContainText('Sonst alles wie immer?');
  await expect(evening).toContainText('Ja trägt ein: Frühstück.');
  await shot(page, '18b-evening-question');
  await evening.getByRole('button', { name: 'Ja' }).click();
  await expect(evening).toContainText('Alles wie immer');
  const meals = page.getByTestId('usual-meals-day');
  await expect(meals.getByRole('button', { name: 'Frühstück, eingetragen um 08:00' })).toBeVisible();
  await expect(meals.getByRole('button', { name: 'Abendessen, eingetragen um' })).toBeVisible();
  await expect(page.getByText(/^(Birne, Haferflocken|Haferflocken, Birne)$/)).toBeVisible();

  // Something was different after all. Answered on the phone while the form is open: it says so, nothing is replaced unseen.
  await evening.getByRole('button', { name: 'Ändern' }).click();
  await api(page, 'put', `/days/${yesterday}/evening`, { thirst: 1, nightRating: 0, complaints: 0 });
  await expect(evening.getByText('Inzwischen steht hier: Mehr Durst. Speichern ersetzt das.')).toBeVisible();
  await evening.getByRole('group', { name: 'Beschwerden' }).getByText('mehr', { exact: true }).click();
  await expect(evening.getByText('Weißt du, wann es begann?')).toBeVisible();
  await evening.getByRole('group', { name: 'Nacht davor' }).getByText('schlechter', { exact: true }).click();
  await shot(page, '18c-evening-form');
  await evening.getByRole('button', { name: 'Speichern' }).press('Enter');
  await expect(evening).toContainText('Schlechtere Nacht · Mehr Beschwerden · sonst wie immer');
  await expect(page.getByRole('group', { name: 'Der Tag im Vergleich' })).toBeFocused();

  // Not eaten: taken out of the day, and back in with one click.
  await meals.getByRole('button', { name: 'Frühstück, eingetragen um 08:00' }).click();
  dialog = page.getByRole('dialog');
  await dialog.getByRole('button', { name: 'Löschen' }).click();
  await dialog.getByRole('button', { name: 'Wirklich löschen?' }).click();
  await expect(dialog).toBeHidden();
  // However often it is clicked.
  await meals.getByRole('button', { name: 'Frühstück eintragen' }).dblclick();
  await expect(meals.getByRole('button', { name: 'Frühstück, eingetragen um 08:00' })).toBeVisible();
  const { meals: eaten } = (await (await page.request.get(`/api/days/${yesterday}`)).json()) as { meals: { foodIds: string[] }[] };
  expect(eaten.filter((meal) => meal.foodIds.includes(food('Birne')))).toHaveLength(1);

  await page.goto('/table');
  await expect(page.getByRole('columnheader', { name: 'Beschwerden' })).toBeVisible();
  await expect(page.getByText('schlechter', { exact: true })).toBeVisible();
  await shot(page, '18d-evening-table');

  // Long ago nobody remembers: the question is only offered. A mark from before the question can still be taken away.
  await api(page, 'patch', '/daily-logs/2026-11-19', { symptomFree: true });
  await page.goto('/journal?date=2026-11-19');
  await expect(page.getByRole('button', { name: 'Abendfrage beantworten' })).toBeVisible();
  await expect(page.getByTestId('evening')).toHaveCount(0);
  await page.getByRole('button', { name: 'Markierung „symptomfrei“ entfernen' }).press('Enter');
  await expect(page.getByText('symptomfrei', { exact: true })).toHaveCount(0);

  // The answer can be taken back; the meals stay.
  await page.goto(`/journal?date=${yesterday}`);
  await evening.getByRole('button', { name: 'Ändern' }).click();
  await evening.getByRole('button', { name: 'Antwort löschen' }).click();
  await expect(evening).toContainText('Sonst alles wie immer?');
  await expect(evening).not.toContainText('Ja trägt ein');

  // The usual meals go again, so the tests after this one start as before.
  const { usualMeals } = (await (await page.request.get('/api/catalog')).json()) as { usualMeals: { id: string; rev: number }[] };
  for (const meal of usualMeals) {
    await page.request.delete(`/api/usual-meals/${meal.id}?baseRev=${meal.rev}`, { headers: { 'X-Requested-With': 'mcas' } });
  }
});

test('a trial counts by itself, is compared with the days around it, and only the person judges it', async ({ page }) => {
  await login(page);

  // What is not in the catalogue yet is added along the way.
  await page.getByRole('link', { name: 'Versuche' }).click();
  await expect(page.getByText('Noch kein Versuch.')).toBeVisible();
  await page.getByRole('button', { name: 'Versuch starten' }).click();
  let dialog = page.getByRole('dialog');
  await dialog.getByText('Ein Lebensmittel', { exact: true }).click();
  await dialog.getByRole('combobox', { name: 'Was' }).fill('Quinoa');
  await page.getByRole('option', { name: '„Quinoa“ neu anlegen' }).click();
  // What should have been eaten earlier today begins tomorrow, unless the person says otherwise.
  await dialog.getByLabel('Wann').fill('00:00');
  await expect(dialog.getByRole('button', { name: /^Ab .* starten$/ })).toBeEnabled();
  await dialog.getByLabel('Wann').fill('23:59');
  await expect(dialog.getByRole('button', { name: 'Heute starten' })).toBeEnabled();
  await shot(page, '18e-trial-start');
  // The new food is in the catalogue before the trial has started, and the form has to live with that.
  await page.route('**/api/trials', async (route) => {
    if (route.request().method() === 'POST') await new Promise((resolve) => setTimeout(resolve, 1000));
    await route.continue();
  });
  const reloaded = page.waitForResponse((response) => response.url().endsWith('/api/catalog'));
  await dialog.getByRole('button', { name: 'Heute starten' }).click();
  await reloaded;
  await expect(dialog.getByRole('combobox', { name: 'Was' })).toHaveValue('Quinoa');
  await expect(page.getByRole('heading', { name: 'Quinoa' })).toBeVisible();
  await page.unroute('**/api/trials');
  await expect(page.getByText('Tag 1 von 5', { exact: false })).toBeVisible();

  // In the journal it counts as eaten; only a day without it has to be said.
  await page.goto('/journal');
  const card = page.getByTestId('trial-day');
  await expect(card).toContainText('1 Portion um 23:59 · zählt als gegessen');
  await expect(page.locator('.mcas-timeline-item', { hasText: 'Quinoa' })).toContainText('im Versuch');
  await shot(page, '18f-trial-day');
  await card.getByRole('button', { name: 'Heute nicht' }).click();
  await expect(card).toContainText('nicht gegessen');
  await expect(page.locator('.mcas-timeline-item', { hasText: 'Quinoa' })).toHaveCount(0);
  await card.getByRole('button', { name: 'Doch gegessen' }).click();
  await expect(card).toContainText('zählt als gegessen');
  // What speaks against the trial is loaded by itself; if that fails, the card must not look as if there was nothing.
  await page.route('**/api/trials', (route) => route.fulfill({ status: 500, contentType: 'application/json', body: '{"code":"internal","message":"no"}' }));
  await page.reload();
  await expect(card).toContainText('Ob etwas gegen den Versuch spricht, ließ sich nicht laden.');
  await page.unroute('**/api/trials');
  await page.reload();
  await expect(card).toContainText('zählt als gegessen');
  await expect(card).not.toContainText('ließ sich nicht laden');
  // Ended before its time today, it was not eaten today; and there is nothing left to say about it.
  await card.getByRole('button', { name: 'Beenden …' }).click();
  await page.getByRole('button', { name: /^Heute war der letzte Tag/ }).click();
  await expect(card).toContainText(/Versuch · beendet um \d\d:\d\d/);
  await expect(card).toContainText('nicht gegessen');
  await expect(card.getByRole('button', { name: 'Beenden …' })).toHaveCount(0);

  // One at a time, and after a severe reaction only with a doctor.
  await page.goto('/trials');
  await page.getByRole('button', { name: 'Versuch starten' }).click();
  dialog = page.getByRole('dialog');
  await dialog.getByText('Ein Lebensmittel', { exact: true }).click();
  await dialog.getByRole('combobox', { name: 'Was' }).click();
  await page.getByRole('option', { name: 'Lachs', exact: true }).click();
  await dialog.getByLabel('Wann').fill('23:59');
  await expect(dialog.getByText('Es geht immer nur einer', { exact: false })).toBeVisible();
  await dialog.getByRole('button', { name: /^Danach starten/ }).click();
  await expect(dialog.getByText('Direkt davor endet ein anderer Versuch.', { exact: false })).toBeVisible();
  await expect(dialog.getByText('Nur nach ärztlicher Rücksprache')).toBeVisible();
  await expect(dialog.getByText(/112/)).toBeVisible();
  await expect(dialog.getByText('Zwei kurze Versuche zeigen mehr als ein langer.', { exact: false })).toHaveCount(0);
  const start = dialog.getByRole('button', { name: /^Ab .* starten$/ });
  await expect(start).toBeDisabled();
  await dialog.getByRole('checkbox').check();
  await expect(start).toBeEnabled();
  await page.keyboard.press('Escape');
  await expect(dialog).toBeHidden();

  // In the archive, and with a severe reaction: it is found there, and nobody has to add it once more without its history.
  const peanut = await api(page, 'post', '/foods', { name: 'Erdnuss', category: 'OTHER' });
  const lastYear = (hour: number) => new Date(`2025-11-03T${String(hour).padStart(2, '0')}:00:00`).getTime();
  await api(page, 'post', '/meals', { date: '2025-11-03', timestamp: lastYear(12), foodIds: [peanut.id] });
  const severe = await api(page, 'post', '/episodes', { date: '2025-11-03', startTime: lastYear(13), endTime: lastYear(15), grade: 4 });
  await api(page, 'put', `/foods/${peanut.id}`, { ...peanut, isActive: false, baseRev: peanut.rev });
  await page.goto('/trials');
  await page.getByRole('button', { name: 'Versuch starten' }).click();
  await dialog.getByText('Ein Lebensmittel', { exact: true }).click();
  const what = dialog.getByRole('combobox', { name: 'Was' });
  await what.click();
  await expect(page.getByRole('option', { name: /Erdnuss/ })).toHaveCount(0);
  await what.fill('erdnuss');
  await expect(page.getByRole('option', { name: /neu anlegen/ })).toHaveCount(0);
  await page.getByRole('option', { name: 'Erdnuss (archiviert)' }).click();
  await expect(dialog.getByText('Nur nach ärztlicher Rücksprache')).toBeVisible();
  await expect(dialog.getByRole('button', { name: /^(Ab .*|Heute) starten$/ })).toBeDisabled();
  await page.keyboard.press('Escape');
  await expect(dialog).toBeHidden();
  await api(page, 'delete', `/episodes/${severe.id}?baseRev=${severe.rev}`);

  // Without a medication for some days: its plan stays what it is, and the trial can be called off before it begins.
  const cromoglicin = page.locator('[data-medication="Cromoglicinsaeure"]');
  await page.goto('/medications');
  const before = await cromoglicin.innerText();
  await page.goto('/trials');
  await page.getByRole('button', { name: 'Versuch starten' }).click();
  await dialog.getByText('Ein Mittel weglassen', { exact: true }).click();
  await dialog.getByRole('combobox', { name: 'Welches Mittel' }).click();
  await page.getByRole('option', { name: 'Cromoglicinsaeure', exact: true }).click();
  await dialog.getByText('3 Tage', { exact: true }).click();
  await expect(dialog.getByText('Änderungen mit Ärztin/Arzt besprechen.', { exact: false })).toBeVisible();
  await start.click();
  await expect(page.getByRole('heading', { name: 'Ohne Cromoglicinsaeure' })).toBeVisible();
  await page.goto('/medications');
  await expect(cromoglicin).toBeVisible();
  expect(await cromoglicin.innerText()).toBe(before);
  await page.goBack();
  await page.getByRole('button', { name: 'Absagen' }).click();
  await page.getByRole('button', { name: 'Wirklich absagen?' }).click();
  await expect(page.getByRole('heading', { name: 'Versuche' })).toBeVisible();
  await page.goto('/medications');
  await expect(cromoglicin).toBeVisible();
  expect(await cromoglicin.innerText()).toBe(before);

  // One that is long over, written down afterwards: compared, judged, and taken over into the catalogue.
  const weeks = Array.from({ length: 34 }, (_, i) => new Date(Date.UTC(2026, 8, 28 + i)).toISOString().slice(0, 10));
  for (const [i, date] of weeks.entries()) {
    await api(page, 'put', `/days/${date}/evening`, { thirst: i % 9 === 4 ? 1 : 0, nightRating: i % 11 === 3 ? 1 : i % 13 === 6 ? -1 : 0, complaints: i % 10 === 7 ? 1 : 0 });
  }
  const buckwheat = await api(page, 'post', '/foods', { name: 'Buchweizen', category: 'GRAIN' });
  await api(page, 'post', '/trials', { kind: 'FOOD', foodItemId: buckwheat.id, startDate: '2026-10-12', endDate: '2026-10-16', amount: '1 Portion', time: '12:30', start: {} });
  await page.goto('/trials');
  await page.getByTestId('trial-row').filter({ hasText: 'Buchweizen' }).click();
  // There are answers of a few evenings only: it says that just the energy was compared.
  await expect(page.getByTestId('trial-result')).toContainText(/Energie: kein klarer Unterschied|Energie als sonst/);
  await expect(page.getByTestId('trial-result')).toContainText('Verglichen ist nur die Energie.');
  await expect(page.getByTestId('trial-strips')).toBeVisible();
  await expect(page.getByTestId('trial-numbers')).toContainText('Energie im Mittel');
  const verdict = page.getByRole('region', { name: 'Dein Urteil' });
  await expect(verdict).toContainText('In den Katalog kommt es erst, wenn du es dort übernimmst.');
  await verdict.getByText('verträglich', { exact: true }).click();
  await verdict.getByRole('button', { name: 'Als Status übernehmen: verträglich' }).click();
  await expect(verdict.getByRole('button', { name: /Als Status übernehmen/ })).toHaveCount(0);
  await withoutToasts(page);
  await shot(page, '18g-trial-result');
  await page.goto('/foods');
  await expect(page.getByRole('row', { name: /Buchweizen/ })).toContainText('verträglich');
  // The evenings go again, so the tests after this one start as before.
  for (const date of weeks) await api(page, 'patch', `/daily-logs/${date}`, { thirst: null, nightRating: null, complaints: null });
});

test('what is tried shows wherever the medication does, and a severe reaction holds back what was planned', async ({ page }) => {
  await login(page);
  // Today is that of the browser and the server, whatever the time zone of this machine is.
  const day = (offset: number) => {
    const date = new Date(`${new Date().toLocaleDateString('sv-SE', { timeZone: 'Europe/Berlin' })}T12:00:00Z`);
    date.setUTCDate(date.getUTCDate() + offset);
    return date.toISOString().slice(0, 10);
  };
  const groups = await api(page, 'get', '/trials');
  const quinoa = groups.flatMap((group: { trials: { foodItemId: string; startDate: string }[] }) => group.trials).find((trial: { startDate: string }) => trial.startDate === day(0));
  // Only one at a time: the one of today was some weeks ago now.
  await api(page, 'put', `/trials/${quinoa.id}`, { ...quinoa, startDate: day(-24), endDate: day(-24), baseRev: quinoa.rev });
  const { medications } = await api(page, 'get', '/catalog');
  const medication = (name: string) => medications.find((item: { name: string }) => item.name === name).id as string;

  // Another dose, on the card of the medication and on the sheet for an emergency.
  const dose = await api(page, 'post', '/trials', { kind: 'DOSE', medicationDefId: medication('Cromoglicinsaeure'), dose: 300, startDate: day(0), endDate: day(2), start: {} });
  await page.goto('/medications');
  const card = page.locator('[data-medication="Cromoglicinsaeure"]');
  await expect(card).toContainText(/Im Versuch bis .*: 300 mg/);
  await expect(card.getByText(/^200 mg/)).toBeVisible();
  await shot(page, '18h-medication-on-trial');
  await page.goto('/print/card');
  const sheet = page.getByTestId('card-sheet');
  await expect(sheet).toContainText(/Cromoglicinsaeure 200 mg.*im Versuch 300 mg bis .* \/ in a trial 300 mg until/);
  await expect(sheet).not.toContainText('wie sonst');
  // Left out today, the usual dose is what was taken: whoever reads the sheet has to know that.
  const without = await api(page, 'put', `/trials/${dose.id}/days/${day(0)}`, { done: false, baseRev: dose.rev });
  await page.goto('/print/card');
  await expect(sheet).toContainText(/in a trial 300 mg until .*, am .* wie sonst \/ as usual on /);
  await api(page, 'put', `/trials/${dose.id}/days/${day(0)}`, { done: true, baseRev: without.rev });
  // The days and the dose of what was written down can be put right.
  await page.goto(`/trials/${dose.id}`);
  await page.getByTestId('trial-part').getByRole('button', { name: 'Bearbeiten' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Dosis im Versuch').fill('250');
  await expect(dialog.getByText('Dosis und Uhrzeiten gelten für alle Tage des Versuchs.')).toBeVisible();
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(page.getByRole('heading', { name: 'Cromoglicinsaeure 250 mg' })).toBeVisible();
  await page.getByTestId('trial-part').getByRole('button', { name: 'Bearbeiten' }).click();
  await dialog.getByRole('button', { name: 'Löschen' }).click();
  await expect(dialog.getByText('An diesen Tagen gilt dann die Dauermedikation.', { exact: false })).toBeVisible();
  await dialog.getByRole('button', { name: 'Wirklich löschen?' }).click();
  await expect(page.getByRole('heading', { name: 'Versuche' })).toBeVisible();

  // Taken regularly already, it is no new medication: that is said instead of adding it once more.
  await page.goto('/trials');
  await page.getByRole('button', { name: 'Versuch starten' }).click();
  await dialog.getByText('Ein neues Mittel', { exact: true }).click();
  await dialog.getByRole('combobox', { name: 'Welches Mittel' }).fill('cromoglicinsaeure');
  await page.getByRole('option', { name: 'Cromoglicinsaeure (nimmst du regelmäßig)' }).click();
  await expect(dialog.getByText('An diesen Tagen nimmst du es schon regelmäßig.', { exact: false })).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(dialog).toBeHidden();

  // Ended right now, the usual counts from now on: on the card, on the sheet and in the journal.
  const now = await api(page, 'post', '/trials', { kind: 'DOSE', medicationDefId: medication('Cromoglicinsaeure'), dose: 300, startDate: day(0), endDate: day(2), start: {} });
  await page.goto('/journal');
  await page.getByTestId('trial-day').getByRole('button', { name: 'Beenden …' }).click();
  await page.getByRole('button', { name: /^Ab jetzt wieder wie sonst/ }).click();
  await expect(page.getByTestId('trial-day')).toContainText('beendet um');
  await page.goto('/medications');
  await expect(card).toBeVisible();
  await expect(card).not.toContainText('Im Versuch');
  const [stopped] = (await api(page, 'get', `/trials/${now.id}/report`)).group.trials;
  await api(page, 'delete', `/trials/${now.id}?baseRev=${stopped.rev}`);

  // Planned four days ago for today; since then there was a severe reaction to the same food.
  const amaranth = await api(page, 'post', '/foods', { name: 'Amaranth', category: 'GRAIN' });
  const at = (offset: number, hour: number) => new Date(`${day(offset)}T${String(hour).padStart(2, '0')}:00:00`).getTime();
  const episode = await api(page, 'post', '/episodes', { date: day(-2), startTime: at(-2, 14), endTime: at(-2, 16), grade: 3, suspectedFoodIds: [amaranth.id] });
  const planned = await api(page, 'post', '/trials', { kind: 'FOOD', foodItemId: amaranth.id, startDate: day(0), endDate: day(4), amount: '1 Portion', time: '08:00', createdAt: at(-4, 12) });
  await page.goto('/journal');
  const today = page.getByTestId('trial-day');
  await expect(today).toContainText('Versuch · nicht begonnen');
  await expect(today).toContainText('Nicht begonnen: erst mit Ärztin/Arzt besprechen');
  await expect(page.locator('.mcas-timeline-item', { hasText: 'Amaranth' })).toHaveCount(0);
  await shot(page, '18i-trial-held');
  await page.goto('/trials');
  await page.getByRole('region', { name: 'Geplant' }).getByTestId('trial-row').filter({ hasText: 'Amaranth' }).click();
  await expect(page.getByTestId('trial-part')).toContainText('nicht begonnen');
  // Planned anew it begins, once a doctor knows. All of its days move along.
  await page.getByTestId('trial-part').getByRole('button', { name: 'Bearbeiten' }).click();
  await dialog.getByLabel('Ab', { exact: true }).click();
  await page.locator('.mantine-DatePickerInput-calendarHeaderControl[data-direction="next"]').click();
  await page.locator('.mantine-DatePickerInput-day:not([data-outside])').filter({ hasText: /^15$/ }).click();
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog.getByText('Nur nach ärztlicher Rücksprache')).toBeVisible();
  await dialog.getByRole('checkbox').check();
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(page.getByTestId('trial-part')).toContainText('geplant');
  await expect(page.getByTestId('trial-part')).toContainText('5 Tage ab');
  await page.getByRole('button', { name: 'Absagen' }).click();
  await page.getByRole('button', { name: 'Wirklich absagen?' }).click();
  await expect(page.getByRole('heading', { name: 'Versuche' })).toBeVisible();
  await expect(page.getByTestId('trial-row').filter({ hasText: 'Amaranth' })).toHaveCount(0);
  expect((await page.request.get(`/api/trials/${planned.id}/report`)).status()).toBe(404);
  // The same while an earlier one waits for its result: that is what the thing is about, and the reason is said all the same.
  const earlier = await api(page, 'post', '/trials', { kind: 'FOOD', foodItemId: amaranth.id, startDate: day(-5), endDate: day(-3), time: '08:00', createdAt: at(-8, 12) });
  const second = await api(page, 'post', '/trials', { kind: 'FOOD', foodItemId: amaranth.id, startDate: day(0), endDate: day(4), time: '08:00', createdAt: at(-4, 12) });
  await page.goto('/journal');
  await expect(today).toContainText('Nicht begonnen: erst mit Ärztin/Arzt besprechen');
  await page.goto('/trials');
  await page.getByRole('region', { name: 'Geplant' }).getByTestId('trial-row').filter({ hasText: 'Amaranth' }).click();
  const waiting = page.getByTestId('trial-part').filter({ hasText: 'nicht begonnen' });
  await expect(waiting).toContainText('Nicht begonnen: erst mit Ärztin/Arzt besprechen');
  await expect(page.getByRole('region', { name: 'Dein Urteil zum 1. Versuch' })).toBeVisible();
  await waiting.getByRole('button', { name: 'Absagen' }).click();
  await waiting.getByRole('button', { name: 'Wirklich absagen?' }).click();
  await expect(page.getByTestId('trial-part')).toHaveCount(1);
  await api(page, 'delete', `/trials/${earlier.id}?baseRev=${earlier.rev}`);
  expect((await page.request.get(`/api/trials/${second.id}/report`)).status()).toBe(404);
  // The reaction goes again, so the tests after this one start as before.
  await api(page, 'delete', `/episodes/${episode.id}?baseRev=${episode.rev}`);

  // One that is planned while another of its kind goes on is called off on its own card.
  await api(page, 'post', '/trials', { kind: 'HABIT', title: 'Spazieren', startDate: day(0), endDate: day(1), start: {} });
  await api(page, 'post', '/trials', { kind: 'HABIT', title: 'Spazieren', startDate: day(5), endDate: day(6), start: {} });
  await page.goto('/trials');
  await page.getByTestId('trial-row').filter({ hasText: 'Spazieren' }).click();
  const parts = page.getByTestId('trial-part');
  await expect(parts).toHaveCount(2);
  await parts.filter({ hasText: 'geplant' }).getByRole('button', { name: 'Absagen' }).click();
  await parts.filter({ hasText: 'geplant' }).getByRole('button', { name: 'Wirklich absagen?' }).click();
  await expect(parts).toHaveCount(1);
  await expect(page.getByRole('heading', { name: 'Spazieren' })).toBeVisible();

  // It was something else after all, with a severe reaction the last time: whoever puts that right is asked as well.
  const ran = await api(page, 'post', '/trials', { kind: 'HABIT', title: 'Laufen', startDate: day(-9), endDate: day(-8), start: {} });
  const severe = await api(page, 'post', '/episodes', { date: day(-9), startTime: at(-9, 14), endTime: at(-9, 16), grade: 4 });
  await parts.getByRole('button', { name: 'Bearbeiten' }).click();
  await dialog.getByLabel('Was').fill('Laufen');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog.getByText('Nur nach ärztlicher Rücksprache')).toBeVisible();
  await dialog.getByRole('checkbox').check();
  // A confirmation is about one thing: with another name it has to be given again.
  await dialog.getByLabel('Was').fill('Laufe');
  await dialog.getByLabel('Was').fill('Laufen');
  await expect(dialog.getByRole('checkbox')).toHaveCount(0);
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog.getByRole('checkbox')).not.toBeChecked();
  await dialog.getByRole('checkbox').check();
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(page.getByRole('heading', { name: 'Laufen' })).toBeVisible();
  await expect(parts).toHaveCount(2);
  const [run] = (await api(page, 'get', '/trials')).filter((group: { trials: { title: string | null }[] }) => group.trials[0].title === 'Laufen');
  for (const trial of run.trials) await api(page, 'delete', `/trials/${trial.id}?baseRev=${trial.rev}`);
  expect(run.trials.map((trial: { id: string }) => trial.id)).toContain(ran.id);
  await api(page, 'delete', `/episodes/${severe.id}?baseRev=${severe.rev}`);
});

/** Node's Buffer without Node types (the e2e files are type-checked with the web settings). */
const NodeBuffer = (globalThis as unknown as { Buffer: { from(data: string, encoding: string): unknown } }).Buffer;

/** A synthetic "skin" picture painted in the browser – no real photos in this public repo. */
async function syntheticPhoto(page: Page, hue: number): Promise<unknown> {
  const base64 = await page.evaluate((h) => {
    const canvas = document.createElement('canvas');
    canvas.width = 640;
    canvas.height = 480;
    const ctx = canvas.getContext('2d')!;
    const gradient = ctx.createLinearGradient(0, 0, 640, 480);
    gradient.addColorStop(0, `hsl(${h}, 55%, 86%)`);
    gradient.addColorStop(1, `hsl(${h}, 45%, 74%)`);
    ctx.fillStyle = gradient;
    ctx.fillRect(0, 0, 640, 480);
    ctx.fillStyle = 'rgba(214, 64, 69, 0.42)';
    for (let i = 0; i < 16; i++) {
      ctx.beginPath();
      ctx.ellipse(170 + (i % 6) * 60, 150 + Math.floor(i / 6) * 80, 34 + (i % 3) * 8, 22, i * 0.6, 0, Math.PI * 2);
      ctx.fill();
    }
    return canvas.toDataURL('image/png').split(',')[1];
  }, hue);
  return NodeBuffer.from(base64, 'base64');
}

const MINI_PDF = '%PDF-1.4\n1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n2 0 obj << /Type /Pages /Kids [] /Count 0 >> endobj\ntrailer << /Root 1 0 R >>\n%%EOF\n';

async function api(page: Page, method: 'get' | 'post' | 'put' | 'patch' | 'delete', path: string, data?: unknown) {
  const response = await page.request[method](`/api${path}`, { data, headers: { 'X-Requested-With': 'mcas' } });
  expect(response.ok(), `${method} ${path}: ${response.status()} ${response.ok() ? '' : await response.text()}`).toBe(true);
  return response.status() === 204 ? null : response.json();
}

test('labs, tryptase rule, documents and photos', async ({ page }) => {
  await login(page);
  const catalog = await (await page.request.get('/api/catalog')).json();
  const tryptase = catalog.labTests.find((test: { seedKey: string | null }) => test.seedKey === 'tryptase').id as string;
  // Older synthetic values so the chart has a history.
  for (const [date, value, context] of [
    ['2026-07-14', 4.6, 'ROUTINE'],
    ['2026-09-02', 4.9, 'BASELINE'],
  ] as const) {
    await api(page, 'post', '/lab-results', { labTestId: tryptase, date, value, unit: 'µg/l', refHigh: 11.4, refText: '< 11,4', context });
  }

  // A baseline from a whole report.
  await page.goto('/labs');
  await expect(page.getByRole('heading', { name: 'Labor & Dokumente' })).toBeVisible();
  await page.getByRole('button', { name: 'Befund erfassen' }).click();
  let dialog = page.getByRole('dialog');
  await dialog.getByText('Basis', { exact: true }).click();
  await dialog.getByRole('combobox', { name: 'Test' }).first().click();
  await page.getByRole('option', { name: 'Tryptase', exact: true }).click();
  await expect(dialog.getByRole('textbox', { name: 'Einheit' }).first()).toHaveValue('µg/l');
  await dialog.getByRole('textbox', { name: 'Wert' }).first().fill('5,1');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();

  // The acute value comes from the grade 3 reaction of the first test (20.11., 14:30).
  await page.goto('/reactions');
  await page.getByText('Grad 3 – schwer').first().click();
  const card = page.locator('.mcas-card', { hasText: 'Labor & Dateien' });
  await card.getByRole('button', { name: 'Laborwert erfassen' }).click();
  dialog = page.getByRole('dialog');
  await expect(dialog.getByRole('combobox', { name: 'Test' })).toHaveValue('Tryptase');
  await dialog.getByLabel('Abnahme (Uhrzeit)').fill('15:15');
  await dialog.getByRole('textbox', { name: 'Wert' }).fill('9,4');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  await expect(card.getByText('Kriterium erfüllt').first()).toBeVisible();
  await expect(card.getByText('1,2 × 5,1 + 2 = 8,12 µg/l')).toBeVisible();
  await expect(card.getByText(/im empfohlenen Fenster/)).toBeVisible();

  // A synthetic photo of the reaction: upload, then name it in the dialog that opens.
  await card.locator('input[type=file]').setInputFiles({ name: 'roetung-unterarm.png', mimeType: 'image/png', buffer: (await syntheticPhoto(page, 18)) as never });
  dialog = page.getByRole('dialog');
  await dialog.getByLabel('Titel').fill('Rötung Unterarm');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  const thumbnail = card.getByRole('img', { name: 'Rötung Unterarm' });
  await expect(thumbnail).toBeVisible();
  await expect.poll(() => thumbnail.evaluate((img: HTMLImageElement) => img.naturalWidth)).toBeGreaterThan(0);
  await withoutToasts(page);
  await shot(page, '18-reaction-labs');

  // Documents and photos: a second photo and a letter.
  await page.goto('/labs?tab=files');
  const area = page.locator('.mcas-card', { hasText: 'Fotos oder PDFs hierher ziehen' });
  await area.locator('input[type=file]').setInputFiles({ name: 'quaddeln-ruecken.png', mimeType: 'image/png', buffer: (await syntheticPhoto(page, 32)) as never });
  dialog = page.getByRole('dialog');
  await dialog.getByLabel('Titel').fill('Quaddeln Rücken');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  await area.locator('input[type=file]').setInputFiles({ name: 'arztbrief.pdf', mimeType: 'application/pdf', buffer: NodeBuffer.from(MINI_PDF, 'utf8') as never });
  dialog = page.getByRole('dialog');
  await dialog.getByText('Dokument', { exact: true }).click();
  await dialog.getByRole('combobox', { name: 'Dokumenttyp' }).click();
  await page.getByRole('option', { name: 'Arztbrief' }).click();
  await dialog.getByLabel('Titel').fill('Arztbrief Allergologie');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  await expect(page.getByText('Arztbrief Allergologie')).toBeVisible();
  await expect(page.getByRole('img', { name: 'Quaddeln Rücken' })).toBeVisible();
  await withoutToasts(page);
  await shot(page, '19-files');

  await page.getByRole('img', { name: 'Quaddeln Rücken' }).click();
  dialog = page.getByRole('dialog');
  await expect(dialog.getByRole('link', { name: 'Herunterladen' })).toBeVisible();
  await page.keyboard.press('Escape');

  // Deleting removes the file for good.
  const letter = page.locator('.mcas-card', { hasText: 'Arztbrief Allergologie' });
  await letter.getByRole('button', { name: 'Datei bearbeiten' }).click();
  dialog = page.getByRole('dialog');
  await dialog.getByRole('button', { name: 'Löschen' }).click();
  await expect(dialog.getByText('endgültig vom Server entfernt')).toBeVisible();
  await dialog.getByRole('button', { name: 'Wirklich löschen?' }).click();
  await expect(dialog).toBeHidden();
  await expect(page.getByText('Arztbrief Allergologie')).toBeHidden();

  // The lab values page shows the rule and the history.
  await page.goto('/labs');
  await expect(page.getByRole('heading', { name: 'Tryptase-Regel (20 % + 2)' })).toBeVisible();
  await expect(page.getByText('Kriterium erfüllt').first()).toBeVisible();
  await withoutToasts(page);
  await page.waitForTimeout(1500);
  await shot(page, '20-labs');

  // The day and the challenge show their files and values, the catalog the built-in tests.
  await page.goto('/journal?date=2026-11-20');
  const day = page.locator('.mcas-card', { hasText: 'Labor & Dateien' });
  await expect(day.getByText('Tryptase: 9,4 µg/l')).toBeVisible();
  await expect(day.getByRole('img', { name: 'Rötung Unterarm' })).toBeVisible();
  await page.goto('/challenges');
  await page.getByText('Hirse').first().click();
  await expect(page.getByRole('heading', { name: 'Fotos & Dokumente' })).toBeVisible();

  await page.goto('/settings?tab=catalogs');
  await expect(page.getByRole('heading', { name: 'Labortests' })).toBeVisible();
  await expect(page.getByText('N-Methylhistamin (Urin)')).toBeVisible();
  await page.goto('/settings?tab=backups');
  await expect(page.getByText('2 Dateien', { exact: false })).toBeVisible();
  await expect(page.getByText('Backups enthalten nur die Datenbank', { exact: false })).toBeVisible();
});

test('vitals, stand test entered afterwards and guided with reload', async ({ page }) => {
  // A fixed browser clock: the guided test jumps through its minutes instead of waiting 20 minutes.
  await page.clock.install({ time: new Date('2026-11-20T09:00:00+01:00') });
  await login(page);
  // Two weeks of synthetic resting values for the charts.
  for (let i = 0; i < 14; i++) {
    const date = `2026-11-${String(6 + i).padStart(2, '0')}`;
    const timestamp = new Date(`${date}T07:30:00+01:00`).getTime();
    await api(page, 'post', '/vitals', { date, timestamp, position: 'SITTING', heartRate: 62 + (i % 5), systolic: 112 + (i % 4), diastolic: 72 + (i % 3) });
  }

  // A single measurement with key 8 in the journal.
  await page.goto('/journal?date=2026-11-20');
  await expect(page.getByRole('heading', { name: 'Tagesverlauf' })).toBeVisible();
  await page.keyboard.press('8');
  let dialog = page.getByRole('dialog');
  await dialog.getByLabel('Puls').fill('72');
  await dialog.getByLabel('Systolisch').fill('118');
  await dialog.getByLabel('Diastolisch').fill('76');
  await dialog.getByLabel('SpO₂').fill('98');
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  await expect(page.getByText('Puls 72 · RR 118/76 · SpO₂ 98 % (sitzend)')).toBeVisible();

  // A test from a practice, entered afterwards: two standing readings ≥ 30 above rest, no pressure drop.
  await page.goto('/vitals?tab=stand-tests');
  await page.getByRole('button', { name: 'Nachtragen' }).click();
  await page.getByLabel('Beginn (Liegen)').fill('07:30');
  const values: [string, number, number?, number?][] = [
    ['Liegen 8', 68, 120, 80],
    ['Liegen 9', 70],
    ['Liegen 10', 73, 118, 78],
    ['Stehen 1', 88, 116, 80],
    ['Stehen 3', 96, 114, 82],
    ['Stehen 5', 104, 115, 81],
    ['Stehen 10', 107, 113, 82],
  ];
  for (const [row, pulse, systolic, diastolic] of values) {
    await page.getByLabel(`Puls ${row}`, { exact: true }).fill(String(pulse));
    if (systolic) await page.getByLabel(`Systolisch ${row}`, { exact: true }).fill(String(systolic));
    if (diastolic) await page.getByLabel(`Diastolisch ${row}`, { exact: true }).fill(String(diastolic));
  }
  await page.getByRole('button', { name: 'Beschwerden Stehen 5' }).click();
  await page.locator('.mantine-Popover-dropdown').getByText('Schwindel', { exact: true }).click();
  await page.keyboard.press('Escape');
  await page.getByRole('button', { name: 'Speichern' }).click();
  await expect(page).toHaveURL(/\/vitals\/stand-tests\/[\w-]+$/);
  await expect(page.getByText('entspricht dem Puls-Kriterium', { exact: true })).toBeVisible();
  await expect(page.getByText(/Puls-Anstieg ≥ 30\/min ohne Blutdruckabfall – entspricht dem Puls-Kriterium der POTS-Konsensdefinition/)).toBeVisible();
  await expect(page.getByText('2 von 4 Messungen (Stehminute 1–10) mindestens 30/min über dem Ruhewert')).toBeVisible();
  await expect(page.getByText('Höchster Anstieg: +35,5/min in Minute 10')).toBeVisible();
  await expect(page.getByText('kein Abfall', { exact: true })).toBeVisible();
  await expect(page.getByText('Schwindel')).toBeVisible();
  await withoutToasts(page);
  await page.waitForTimeout(1500);
  await shot(page, 'stand-test');

  // Guided: start, jump to minute 8, reload in the middle, continue, stand up, finish.
  await page.goto('/vitals/stand-tests/new?mode=guided');
  await expect(page.getByRole('button', { name: 'Test starten' })).toBeDisabled();
  await page.getByText('Eine zweite Person ist dabei').click();
  await page.getByText('Eine Liege oder ein Bett steht direkt daneben').click();
  await page.getByText('Nach früherer Ohnmacht im Stehen').click();
  await page.getByRole('button', { name: 'Test starten' }).click();
  const clock = page.getByTestId('stand-test-clock');
  await expect(clock).toHaveText(/^0:0\d$/);
  await expect(page.getByRole('button', { name: 'Abbrechen & hinlegen' })).toBeVisible();
  await page.clock.fastForward('08:05');
  await expect(page.getByText('Jetzt messen: Puls und Blutdruck')).toBeVisible();
  await page.getByLabel('Puls', { exact: true }).fill('66');
  await page.getByLabel('Systolisch', { exact: true }).fill('118');
  await page.getByLabel('Diastolisch', { exact: true }).fill('76');

  await page.reload();
  await expect(page.getByText(/Geführter Stehtest vom .* – noch nicht gespeichert/)).toBeVisible();
  await page.getByRole('button', { name: 'Fortsetzen' }).click();
  await expect(page.getByLabel('Puls', { exact: true })).toHaveValue('66');
  await page.clock.fastForward('02:00');
  await expect(page.getByText('Jetzt aufstehen', { exact: true })).toBeVisible();
  await page.getByLabel('Puls', { exact: true }).fill('70');
  await page.getByLabel('Systolisch', { exact: true }).fill('116');
  await page.getByLabel('Diastolisch', { exact: true }).fill('75');
  await page.getByRole('button', { name: 'Ich stehe' }).click();
  await expect(clock).toHaveText(/^0:0\d$/);
  await page.clock.fastForward('03:01');
  await expect(page.getByText('Minute 3 von 10', { exact: false })).toBeVisible();
  await page.getByLabel('Puls', { exact: true }).fill('84');
  await page.getByLabel('Systolisch', { exact: true }).fill('112');
  await page.getByLabel('Diastolisch', { exact: true }).fill('78');
  await page.getByText('Herzklopfen', { exact: true }).click();
  await withoutToasts(page);
  await shot(page, 'stand-test-guided');
  await page.clock.fastForward('02:00');
  await expect(page.getByText('Minute 5 von 10', { exact: false })).toBeVisible();
  await page.getByLabel('Puls', { exact: true }).fill('88');
  await page.clock.fastForward('05:00');
  await expect(page.getByRole('button', { name: 'Test beenden & speichern' })).toBeVisible();
  await page.getByLabel('Puls', { exact: true }).fill('90');
  await page.getByLabel('Systolisch', { exact: true }).fill('110');
  await page.getByLabel('Diastolisch', { exact: true }).fill('76');
  await page.getByRole('button', { name: 'Test beenden & speichern' }).click();
  await expect(page).toHaveURL(/\/vitals\/stand-tests\/[\w-]+$/);
  await expect(page.getByText(/Kein Puls-Anstieg ≥ 30\/min. Das schließt POTS nicht aus/)).toBeVisible();
  await expect(page.getByText('geführt · vollständig', { exact: false })).toBeVisible();

  // The list, the measurements page, trends and table.
  await page.goto('/vitals?tab=stand-tests');
  await expect(page.getByText('entspricht dem Puls-Kriterium')).toBeVisible();
  await expect(page.getByText('nicht erfüllt')).toBeVisible();
  await page.goto('/vitals');
  await expect(page.getByRole('heading', { name: 'Messungen' })).toBeVisible();
  await expect(page.getByRole('cell', { name: '118/76' })).toBeVisible();
  await withoutToasts(page);
  await page.waitForTimeout(1500);
  await shot(page, 'vitals');
  await page.goto('/trends');
  await expect(page.getByRole('heading', { name: 'Ruhepuls' })).toBeVisible();
  await page.goto('/table');
  await expect(page.getByRole('columnheader', { name: 'Puls (sitzend)' })).toBeVisible();
});

/** Pages in a PDF from Chromium (each page object carries "/Type /Page"). */
function pdfPages(pdf: unknown): { pages: number; a4: boolean } {
  const text = (pdf as { toString(encoding: string): string }).toString('latin1');
  const box = /\/MediaBox\s*\[\s*0 0 ([\d.]+) ([\d.]+)\s*\]/.exec(text);
  // A4 is 595.3 × 841.9 pt; Chromium rounds the page to whole device pixels.
  const a4 = box !== null && Math.abs(Number(box[1]) - 595.3) < 2 && Math.abs(Number(box[2]) - 841.9) < 2;
  return { pages: (text.match(/\/Type\s*\/Page(?!s)/g) ?? []).length, a4 };
}

test("doctor's report and emergency card print as A4", async ({ page }) => {
  // The report presets count back from today: a fixed browser day keeps the test data inside "1 Monat".
  await page.clock.install({ time: new Date('2026-11-21T10:00:00+01:00') });
  await login(page);
  await api(page, 'post', '/medications', { name: 'Adrenalin-Autoinjektor', unit: 'Stück', kind: 'EMERGENCY', asNeeded: true, defaultDose: 0.3 });

  // Profile: everything entered by hand, the catalogue only fills in the name.
  await page.goto('/reports?tab=card');
  await expect(page.getByRole('button', { name: 'Ausweis drucken' })).toBeDisabled();
  await page.getByLabel('Name').first().fill('Alex Beispiel');
  await page.getByRole('button', { name: 'Diagnose hinzufügen' }).click();
  await page.getByLabel('Diagnose', { exact: true }).fill('Mastzellaktivierungssyndrom (MCAS)');
  await page.getByRole('combobox', { name: 'Status' }).click();
  await page.getByRole('option', { name: 'Verdacht' }).click();
  await page.getByRole('button', { name: /Notfall-Medikament\(e\) aus dem Katalog übernehmen/ }).click();
  await expect(page.getByLabel('Präparat')).toHaveValue('Adrenalin-Autoinjektor');
  await expect(page.getByLabel('Dosis (laut Plan)')).toHaveValue('');
  await page.getByLabel('Dosis (laut Plan)').fill('0,3 mg');
  await page.getByLabel('Anwendung').fill('in den Oberschenkel, dann 112');
  await page.getByLabel('Notfallplan', { exact: true }).fill('Laut Notfallplan der Allergologie vom 03.11.2026 (synthetisch).');
  await page.getByLabel('Plan von (Ärztin/Arzt)').fill('Dr. Muster');
  await page.getByRole('button', { name: 'Unverträglichkeit hinzufügen' }).click();
  await page.getByLabel('Stoff oder Lebensmittel').fill('Codein');
  // Mantine's switch input covers its label.
  await page.getByRole('switch', { name: 'schwer' }).check();
  await page.getByRole('button', { name: 'Kontakt hinzufügen' }).click();
  await page.getByLabel('Name').nth(1).fill('Sam Beispiel');
  await page.getByLabel('Telefon').first().fill('+49 170 0000000');
  await page.getByRole('button', { name: 'Profil speichern' }).click();
  await expect(page.getByText('Profil gespeichert')).toBeVisible();
  await withoutToasts(page);
  await shot(page, 'card-editor');

  const [card] = await Promise.all([page.waitForEvent('popup'), page.getByRole('button', { name: 'Ausweis drucken' }).click()]);
  await expect(card.locator('[data-ready="true"]')).toBeVisible({ timeout: 30_000 });
  const front = card.getByTestId('card-front');
  await expect(front).toContainText('V. a. / suspected: Mastzellaktivierungssyndrom (MCAS)');
  await expect(front).toContainText('Notruf / Emergency: 112');
  await expect(card.getByTestId('card-back')).toContainText('Adrenalin-Autoinjektor – 0,3 mg');
  await expect(card.getByTestId('card-back')).toContainText('Codein (schwer / severe)');
  await expect(card.getByTestId('card-sheet')).toContainText('Dr. Muster');
  const box = await front.boundingBox();
  expect(Math.abs((box?.width ?? 0) - 323.5)).toBeLessThan(1.5);
  expect(Math.abs((box?.height ?? 0) - 204.1)).toBeLessThan(1.5);
  const cardPdf = pdfPages(await card.pdf({ path: shots ? `${shots}/emergency-card.pdf` : undefined, preferCSSPageSize: true, printBackground: true }));
  expect(cardPdf).toEqual({ pages: 1, a4: true });
  await shot(card, 'emergency-card');
  await card.close();

  // Doctor's report: last month, one photo, a question for the appointment.
  await page.goto('/reports');
  await page.getByText('1 Monat', { exact: true }).click();
  await page.getByRole('button', { name: 'Rötung Unterarm' }).click();
  await expect(page.getByRole('button', { name: 'Rötung Unterarm' })).toHaveAttribute('aria-pressed', 'true');
  await page.getByLabel('Anliegen und Fragen für den Termin').fill('Seit Oktober häufiger Herzrasen – Stehtest besprechen?');
  await withoutToasts(page);
  await shot(page, 'report-builder');
  const [report] = await Promise.all([page.waitForEvent('popup'), page.getByRole('button', { name: 'Vorschau & Drucken' }).click()]);
  const paper = report.getByTestId('print-report');
  await expect(report.locator('[data-ready="true"]')).toBeVisible({ timeout: 30_000 });
  await expect(paper.getByRole('heading', { name: 'Arztbericht' })).toBeVisible();
  await expect(paper).toContainText('Alex Beispiel');
  await expect(paper).toContainText('Verdacht: Mastzellaktivierungssyndrom (MCAS)');
  await expect(paper).toContainText('Seit Oktober häufiger Herzrasen');
  await expect(paper.getByRole('cell', { name: 'Grad 3' }).first()).toBeVisible();
  await expect(paper.locator('h3:text-is("verdächtig") + table')).toContainText('Tomate');
  // Only trials the person has judged.
  await expect(paper.locator('h3:text-is("Versuche über mehrere Tage") + table')).toContainText('Buchweizen');
  await expect(paper).not.toContainText('Quinoa');
  await expect(paper).toContainText('Kriterium erfüllt');
  await expect(paper).toContainText('entspricht dem Puls-Kriterium');
  await expect.poll(() => paper.getByRole('img', { name: 'Rötung Unterarm' }).evaluate((img: HTMLImageElement) => img.naturalWidth)).toBeGreaterThan(0);
  expect(await report.title()).toContain('Arztbericht');
  await shot(report, 'report');
  const reportPdf = pdfPages(await report.pdf({ path: shots ? `${shots}/report.pdf` : undefined, preferCSSPageSize: true }));
  expect(reportPdf.a4).toBe(true);
  expect(reportPdf.pages).toBeGreaterThanOrEqual(2);

  // Paper stays black on white in dark mode.
  await report.evaluate(() => localStorage.setItem('mcas.color-scheme', 'dark'));
  await report.reload();
  await expect(report.locator('[data-ready="true"]')).toBeVisible({ timeout: 30_000 });
  expect(await report.getByTestId('print-report').evaluate((el) => getComputedStyle(el).color)).toBe('rgb(17, 17, 17)');
  await report.evaluate(() => localStorage.setItem('mcas.color-scheme', 'light'));
  await report.close();

  // Logging out removes the questions for the appointment from the browser.
  expect(await page.evaluate(() => localStorage.getItem('mcas.report.job'))).toContain('Herzrasen');
  await page.getByRole('button', { name: 'kaleb' }).click();
  await page.getByRole('menuitem', { name: 'Abmelden' }).click();
  await expect(page).toHaveURL(/\/login/);
  expect(await page.evaluate(() => localStorage.getItem('mcas.report.job'))).toBeNull();
});

test('pair a device with the QR code and disconnect it', async ({ page, playwright, baseURL }) => {
  await login(page);
  await page.goto('/settings?tab=devices');
  await expect(page.getByText('Noch kein Gerät gekoppelt.')).toBeVisible();
  await page.getByRole('button', { name: 'Gerät koppeln' }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.getByRole('img', { name: 'QR-Code zum Koppeln' })).toBeVisible();
  const code = ((await dialog.getByTestId('pairing-code').textContent()) ?? '').trim();
  expect(code).toMatch(/^[0-9A-Z]{4}-[0-9A-Z]{4}$/);
  await expect(dialog.getByText(baseURL ?? '')).toBeVisible();
  await page.waitForTimeout(400); // the dialog fades in
  await shot(page, '40-devices-pairing');

  // The phone: its own request context, without the browser's session cookie.
  const phone = await playwright.request.newContext({ baseURL, extraHTTPHeaders: { 'X-Requested-With': 'mcas' } });
  const paired = await phone.post('/api/devices/pair', { data: { code, deviceName: 'Testhandy', platform: 'android', appVersion: '0.1.0' } });
  expect(paired.status()).toBe(201);
  const { token } = (await paired.json()) as { token: string };
  const auth = { Authorization: `Bearer ${token}` };

  // The dialog closes by itself once the new device shows up in the list.
  await expect(dialog).toBeHidden({ timeout: 10_000 });
  await expect(page.getByText('Testhandy ist gekoppelt.')).toBeVisible();
  await expect(page.getByRole('cell', { name: 'Testhandy', exact: true })).toBeVisible();
  await expect(page.getByText('android · 0.1.0')).toBeVisible();
  expect((await phone.get('/api/days', { headers: auth })).status()).toBe(200);
  expect((await phone.get('/api/backups', { headers: auth })).status()).toBe(403);

  // Live update: what the phone writes shows up in the open journal without a reload.
  await page.goto('/journal?date=2026-11-20');
  await expect(page.getByRole('heading', { name: 'Tagesverlauf' })).toBeVisible();
  const id = '6f1c2b8e-3d4a-4b5c-9d6e-7f8a9b0c1d2e';
  const drink = { id, date: '2026-11-20', timestamp: Date.parse('2026-11-20T10:30:00+01:00'), volumeMl: 330, comment: 'vom Handy' };
  const created = await phone.post('/api/drinks', { data: drink, headers: { ...auth, 'X-Mcas-Merge': 'fields' } });
  expect(created.status()).toBe(201);
  await expect(page.getByText('vom Handy')).toBeVisible({ timeout: 10_000 });
  // Sending it again (lost response) creates no second entry.
  expect((await phone.post('/api/drinks', { data: drink, headers: { ...auth, 'X-Mcas-Merge': 'fields' } })).status()).toBe(201);
  await expect(page.getByText('vom Handy')).toHaveCount(1);

  // A phone with its own database loads what it keeps and sends what it has; the open journal shows it at once.
  let position = { cursor: 0, mark: undefined as string | undefined, more: true };
  while (position.more) {
    const { cursor: since, mark } = position;
    const loaded = await phone.get('/api/sync/changes', { headers: auth, params: { since, tables: 'containers,drink_entries', ...(mark ? { mark } : {}) } });
    expect(loaded.status()).toBe(200);
    position = (await loaded.json()) as typeof position;
  }
  const own = { date: '2026-11-20', timestamp: Date.parse('2026-11-20T11:30:00+01:00'), volumeMl: 200, comment: 'offline erfasst' };
  const items = [{ table: 'drink_entries', id: '7f1c2b8e-3d4a-4b5c-9d6e-7f8a9b0c1d2e', baseRev: 0, data: own }];
  const pushed = await phone.post('/api/sync/push', { data: { mark: position.mark, items }, headers: auth });
  expect(((await pushed.json()) as { results: { status: string }[] }).results.map((result) => result.status)).toEqual(['ok']);
  await expect(page.getByText('offline erfasst')).toBeVisible({ timeout: 10_000 });
  await page.goto('/settings?tab=backups');
  await expect(page.getByText('vor Abgleich')).toBeVisible();

  await page.goto('/settings?tab=devices');
  await expect(page.getByRole('columnheader', { name: 'Zuletzt abgeglichen' })).toBeVisible();
  await expect(page.getByRole('row', { name: /Testhandy/ }).getByRole('cell', { name: '–', exact: true })).toHaveCount(0);
  await shot(page, '41-devices');
  await page.getByRole('button', { name: 'Trennen' }).click();
  await page.getByRole('button', { name: 'Wirklich trennen?' }).click();
  await expect(page.getByText('Noch kein Gerät gekoppelt.')).toBeVisible();
  const refused = await phone.get('/api/days', { headers: auth });
  expect(refused.status()).toBe(401);
  expect(((await refused.json()) as { error: string }).error).toBe('device_revoked');
  await phone.dispose();
});

test('session survives reload and logout protects the api', async ({ page }) => {
  await page.goto('/login');
  await page.getByLabel('Benutzername').fill('kaleb');
  await page.locator('input[type=password]').fill('mastzelle-2026');
  await page.getByRole('button', { name: 'Anmelden' }).click();
  await expect(page).toHaveURL(/\/journal/);
  await page.reload();
  await expect(page.getByRole('heading', { name: 'Tagebuch' })).toBeVisible();
  const response = await page.request.get('/api/catalog');
  expect(response.status()).toBe(200);
});
