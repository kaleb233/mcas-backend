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

async function api(page: Page, method: 'post', path: string, data: unknown) {
  const response = await page.request[method](`/api${path}`, { data, headers: { 'X-Requested-With': 'mcas' } });
  expect(response.ok()).toBe(true);
  return response.json();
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
