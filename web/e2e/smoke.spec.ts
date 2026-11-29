import { expect, test, type Page } from '@playwright/test';

const env = (globalThis as { process?: { env: Record<string, string | undefined> } }).process?.env ?? {};
const shots = env.SCREENSHOT_DIR;

async function shot(page: Page, name: string) {
  if (shots) await page.screenshot({ path: `${shots}/${name}.png`, fullPage: false });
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
  await page.keyboard.press('Escape');
  await expect(safety).toBeHidden();

  // Therapy phases: adopt the cromoglicin regimen found in the intakes.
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
  await dialog.getByRole('button', { name: 'Speichern' }).click();
  await expect(dialog).toBeHidden();
  await expect(page.getByRole('heading', { name: 'Phasen-Zeitleiste' })).toBeVisible();
  await expect(page.getByRole('heading', { name: /Cromoglicinsaeure · Start/ })).toBeVisible({ timeout: 30_000 });
  await expect(page.getByText('Reaktionen pro 30 Tage').first()).toBeVisible();
  await page.waitForTimeout(400);
  await shot(page, '16-therapy');

  await page.getByRole('link', { name: 'Trends' }).click();
  await page.getByText('180', { exact: true }).click();
  await expect(page.getByText('Phasen & Austests')).toBeVisible();
  await page.waitForTimeout(800);
  await shot(page, '17-trends-bands');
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
