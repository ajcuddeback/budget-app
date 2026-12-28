import type { Locator, Page } from '@playwright/test';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';
import { switchLook } from '../../helpers/nav.js';

/**
 * Planned extra payments and Pay extra: `docs/features/debt-plan.md`, "Planned extra payments and
 * Pay extra" (#68, ADR-0057).
 *
 * What these hold in place, so a later redesign cannot quietly drop it:
 *
 * - **The Payments tab lists a debt's rows** as month, amount and Not paid yet / Paid $x of $y,
 *   with a month that has passed shown as history and still deletable.
 * - **A row with payments counted toward it stays put**: month and debt are fixed, and the
 *   server's reason for refusing a lower amount is said in the sheet.
 * - **The link is optional and offered only when the payment's month has an unpaid planned extra.**
 *   A plain payment leaves it off; Pay extra turns it on. Nothing is sent unless it is linked.
 * - **A VIEWER reads every row and has no control at all**, absent rather than disabled-looking.
 * - **The Budget page lists the month's rows under Debt payments** and adds one for the month on
 *   screen, with Let the plan decide first and the debt it goes to now.
 * - **The plan lists the upcoming ones** and says what part of a month went to one.
 *
 * Everything runs on the frozen demo day, 20 August 2026, so "this month" is August. The figures
 * come from `fixtures/planned-extras.ts`, a shape fixture; nothing here pins the application's
 * arithmetic.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

async function open(page: Page, path: string): Promise<void> {
  await page.clock.setFixedTime(FROZEN);
  await page.goto(path);
}

const card = (page: Page) => page.getByRole('region', { name: 'Planned extra payments' });
const dialog = (page: Page) => page.getByRole('dialog');

/**
 * Visa's three rows, once the page has drawn them. The page says *Loading…* until all its reads
 * are back, and a count taken then is 0, the same as a card with no rows. Waits on what the person
 * reads, the three months in order, so nothing after this looks at a page still loading. A check
 * that something is *absent* proves nothing on a page that is still loading.
 */
async function loadedRows(page: Page): Promise<Locator> {
  const rows = card(page).getByRole('listitem');
  await expect(rows).toHaveText([/August 2026/, /December 2026/, /June 2026/]);
  return rows;
}

test.describe('a debt’s planned extras, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
  });

  test('lists the rows with how much of each is paid, and a past month as history', async ({
    page,
    ui,
  }) => {
    await open(page, '/debt-plan/deb-0001?tab=payments');

    const rows = await loadedRows(page);
    await expect(rows.nth(0)).toContainText('August 2026');
    await expect(rows.nth(0)).toContainText('Paid $200.00 of $500.00');
    await expect(rows.nth(1)).toContainText('December 2026');
    await expect(rows.nth(1)).toContainText('Not paid yet');
    await expect(rows.nth(1)).toContainText('Third paycheck');
    await expect(rows.nth(1)).toContainText('$2,000.00');
    await expect(rows.nth(2)).toContainText('June 2026');
    await expect(rows.nth(2)).toContainText('A month that has passed');
    // A month that has passed is deleted and never changed.
    await expect(rows.nth(2).getByRole('button', { name: /^Edit/ })).toHaveCount(0);
    await expect(rows.nth(2).getByRole('button', { name: /^Delete/ })).toHaveCount(1);

    // The payment that counts toward August's row says so in the history.
    await expect(
      page
        .locator("text=/Counts \\$200\\.00 toward August 2026's planned extra/ >> visible=true")
        .first(),
    ).toBeVisible();

    await ui.shot('planned-extras-payments-tab');
    expect(await ui.a11y('the Payments tab, planned extras')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('adds a row for this debt, with the amount as typed', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
    await open(page, '/debt-plan/deb-0001?tab=payments');

    await card(page).getByRole('button', { name: 'Add a planned extra' }).click();
    await expect(dialog(page)).toContainText('Add a planned extra payment');
    await expect(dialog(page)).toContainText('Extra money for Visa in one month');
    await dialog(page).getByLabel('Which month').fill('2027-01');
    await dialog(page).getByLabel('Amount').fill('1000.00');
    await dialog(page).getByLabel('Note').fill('Bonus');
    await ui.shot('planned-extras-add-dialog');
    expect(await ui.a11y('the add sheet')).toBe(0);
    await ui.noOverflow();

    await dialog(page).getByRole('button', { name: 'Save' }).click();
    await expect
      .poll(() =>
        calls.some((call) => call.method === 'POST' && call.path.endsWith('planned-extras')),
      )
      .toBe(true);
    const post = calls.find(
      (call) => call.method === 'POST' && call.path.endsWith('planned-extras'),
    )!;
    expect(post.body).toEqual({
      debtId: 'deb-0001',
      month: '2027-01',
      amount: '1000.00',
      note: 'Bonus',
    });
    await expect(page.getByText('Planned extra added.')).toBeVisible();
    await expect(card(page).getByRole('listitem')).toHaveCount(4);
    ui.noErrors();
  });

  test('draws the In your plan line on the debt chart, and says what it adds', async ({
    page,
    ui,
  }) => {
    await open(page, '/debt-plan/deb-0001');

    const chart = page.getByRole('img', { name: 'Balance over time' });
    await expect(chart).toBeVisible();
    const figure = page.locator('figure', { has: chart });
    await expect(figure.locator('.chart-legend')).toContainText(
      'In your plan, with planned extras',
    );
    const described = await chart.getAttribute('aria-describedby');
    await expect(page.locator(`#${described}`)).toContainText('In your plan, with planned extras');
    await expect(page.getByText('In your plan adds your planned extras')).toBeVisible();
    await ui.shot('planned-extras-in-your-plan');
    expect(await ui.a11y('the debt chart, in your plan')).toBe(0);
    await switchLook(page);
    await ui.shot('planned-extras-in-your-plan-dark');
    expect(await ui.a11y('the debt chart, in your plan, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('refuses a month in the past in the sheet, in the server’s words', async ({ page, ui }) => {
    await open(page, '/debt-plan/deb-0001?tab=payments');

    await card(page).getByRole('button', { name: 'Add a planned extra' }).click();
    await dialog(page).getByLabel('Which month').fill('2026-05');
    await dialog(page).getByLabel('Amount').fill('50');
    await dialog(page).getByRole('button', { name: 'Save' }).click();

    await expect(dialog(page).getByRole('alert')).toContainText('this month or a later one');
    await ui.shot('planned-extras-month-past');
    expect(await ui.a11y('the add sheet, refused')).toBe(0);
    ui.noErrors();
  });

  test('keeps a row with payments on its month and says why it cannot go lower', async ({
    page,
    ui,
  }) => {
    await open(page, '/debt-plan/deb-0001?tab=payments');

    await card(page)
      .getByRole('button', { name: 'Edit the planned extra for August 2026' })
      .click();
    await expect(dialog(page)).toContainText('Change a planned extra payment');
    await expect(dialog(page).getByLabel('Which month')).toBeDisabled();
    await expect(dialog(page)).toContainText('its month and debt are fixed');
    await expect(dialog(page)).toContainText('$200.00 is already paid toward this');

    await dialog(page).getByLabel('Amount').fill('100');
    await dialog(page).getByRole('button', { name: 'Save' }).click();
    await expect(dialog(page).getByRole('alert')).toContainText("can't be less than what is paid");

    await ui.shot('planned-extras-pinned-edit');
    expect(await ui.a11y('the change sheet, a row with payments')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('changes the amount of a row with only what changed', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
    await open(page, '/debt-plan/deb-0001?tab=payments');

    await card(page)
      .getByRole('button', { name: 'Edit the planned extra for December 2026' })
      .click();
    await dialog(page).getByLabel('Amount').fill('2500');
    await dialog(page).getByRole('button', { name: 'Save' }).click();

    await expect.poll(() => calls.some((call) => call.method === 'PATCH')).toBe(true);
    const patch = calls.find((call) => call.method === 'PATCH')!;
    expect(patch.path).toBe('/api/debt-plan/planned-extras/pe-0002');
    expect(patch.body).toEqual({ version: 0, amount: '2500' });
    await expect(card(page).getByRole('listitem').nth(1)).toContainText('$2,500.00');
    ui.noErrors();
  });

  test('deletes a row after asking, a month that has passed too', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
    await open(page, '/debt-plan/deb-0001?tab=payments');

    await card(page)
      .getByRole('button', { name: 'Delete the planned extra for June 2026' })
      .click();
    await expect(dialog(page)).toContainText('Delete this planned extra?');
    await ui.shot('planned-extras-delete-confirm');
    await dialog(page).getByRole('button', { name: 'Delete' }).click();

    await expect.poll(() => calls.some((call) => call.method === 'DELETE')).toBe(true);
    expect(calls.find((call) => call.method === 'DELETE')?.path).toBe(
      '/api/debt-plan/planned-extras/pe-0003',
    );
    await expect(card(page).getByRole('listitem')).toHaveCount(2);
    await expect(page.getByText(/Planned extra deleted/)).toBeVisible();
    ui.noErrors();
  });
});

test.describe('logging a payment and Pay extra', () => {
  test('offers the link on a plain payment and leaves it off, sending nothing unlinked', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
    await open(page, '/debt-plan/deb-0001');

    await page.getByRole('button', { name: 'Log a payment' }).first().click();
    await expect(dialog(page)).toContainText('Log a payment to Visa');
    const link = dialog(page).getByLabel("Counts toward August 2026's planned extra");
    await expect(link).not.toBeChecked();
    await expect(dialog(page)).toContainText('$300.00 of the $500.00 planned is unpaid');
    await expect(dialog(page).getByLabel('How much of this payment counts toward it')).toHaveCount(
      0,
    );

    await ui.shot('planned-extras-log-payment');
    expect(await ui.a11y('the log sheet, link offered')).toBe(0);
    await ui.noOverflow();

    await dialog(page).getByRole('button', { name: 'Record it' }).click();
    await expect
      .poll(() => calls.some((call) => call.method === 'POST' && call.path.endsWith('/payments')))
      .toBe(true);
    const post = calls.find((call) => call.method === 'POST' && call.path.endsWith('/payments'))!;
    expect(post.body).not.toHaveProperty('plannedExtraId');
    expect(post.body).not.toHaveProperty('plannedExtraPart');
    ui.noErrors();
  });

  test('Pay extra opens the same form, linked and pre-filled, and sends the part', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
    await open(page, '/debt-plan/deb-0001');

    await page.getByRole('button', { name: 'Pay extra' }).click();
    await expect(dialog(page)).toContainText('Pay extra on Visa');
    // What is left of the planned extra, never the regular $445.
    await expect(dialog(page).getByLabel('Amount paid')).toHaveValue('300');
    const link = dialog(page).getByLabel("Counts toward August 2026's planned extra");
    await expect(link).toBeChecked();

    const part = dialog(page).getByLabel('How much of this payment counts toward it');
    // What is left of the planned extra ($300.00), capped at the payment ($300).
    await expect(part).toHaveValue('300');

    await ui.shot('planned-extras-pay-extra');
    expect(await ui.a11y('Pay extra, linked')).toBe(0);
    await ui.noOverflow();

    await dialog(page).getByRole('button', { name: 'Record it' }).click();
    await expect
      .poll(() => calls.some((call) => call.method === 'POST' && call.path.endsWith('/payments')))
      .toBe(true);
    const post = calls.find((call) => call.method === 'POST' && call.path.endsWith('/payments'))!;
    expect(post.body).toMatchObject({
      amount: '300',
      plannedExtraId: 'pe-0001',
      plannedExtraPart: '300',
    });
    ui.noErrors();
  });

  test('sends no link when it is turned off', async ({ page }) => {
    const calls = await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
    await open(page, '/debt-plan/deb-0001');

    await page.getByRole('button', { name: 'Pay extra' }).click();
    await dialog(page).getByLabel('Amount paid').fill('445');
    await dialog(page).getByLabel("Counts toward August 2026's planned extra").uncheck();
    await dialog(page).getByRole('button', { name: 'Record it' }).click();

    await expect
      .poll(() => calls.some((call) => call.method === 'POST' && call.path.endsWith('/payments')))
      .toBe(true);
    const post = calls.find((call) => call.method === 'POST' && call.path.endsWith('/payments'))!;
    expect(post.body).not.toHaveProperty('plannedExtraId');
  });

  test('the schedule has a planned-extra column when a month carries one', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
    await open(page, '/debt-plan/deb-0001?tab=schedule');

    await page.locator('details.schedule-year').first().locator('summary').click();
    const table = page.locator('.schedule-table').first();
    await expect(table.getByRole('columnheader', { name: 'Planned extra' })).toBeVisible();
    await expect(table.locator('tbody tr', { hasText: 'December 2026' })).toContainText('$200.00');

    await ui.shot('planned-extras-schedule');
    expect(await ui.a11y('the schedule, planned extra column')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('a debt’s planned extras, as a viewer', () => {
  test('reads every row and has no control at all', async ({ page, ui }) => {
    await mockApi(page, { session: 'viewer', plannedExtras: 'demo' });
    await open(page, '/debt-plan/deb-0001?tab=payments');

    // Every row first: the checks for no control below would pass on *Loading…* too.
    await loadedRows(page);
    await expect(card(page).getByRole('button')).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Pay extra' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Log a payment' })).toHaveCount(0);

    await ui.shot('planned-extras-viewer');
    expect(await ui.a11y('the Payments tab, as a viewer')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('a server a release behind', () => {
  test('draws no In your plan line and no note about it', async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await open(page, '/debt-plan/deb-0001');
    await expect(page.getByRole('img', { name: 'Balance over time' })).toBeVisible();
    await expect(page.getByText('In your plan, with planned extras')).toHaveCount(0);
    await expect(page.getByText('The In your plan line')).toHaveCount(0);
  });

  test('draws no card and no error', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await open(page, '/debt-plan/deb-0001?tab=payments');

    await expect(page.getByRole('heading', { level: 1, name: 'Visa' })).toBeVisible();
    await expect(card(page)).toHaveCount(0);
    ui.noErrors();
  });
});

test.describe('the Budget page', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
  });

  test('lists the month’s planned extras under Debt payments', async ({ page, ui }) => {
    await open(page, '/bills');

    const left = page.getByRole('region', { name: /What's left/ });
    await left.getByRole('button', { name: /Debt payments/ }).click();
    const detail = left.locator('#committed-debtPayments');
    await expect(detail).toContainText('Planned extra: Visa');
    await expect(detail).toContainText('$500.00');
    await expect(
      left.getByRole('button', { name: 'Add a planned extra debt payment' }),
    ).toBeVisible();

    await ui.shot('planned-extras-budget');
    expect(await ui.a11y('the Budget page, planned extras')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('adds one for the month on screen, with Let the plan decide first', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
    await open(page, '/bills');

    await page.getByRole('button', { name: 'Add a planned extra debt payment' }).click();
    await expect(dialog(page)).toContainText('For August 2026.');
    const debt = dialog(page).getByLabel('Which debt');
    await expect(debt.locator('option').first()).toHaveText('Let the plan decide (Visa now)');
    await expect(debt).toHaveValue('');
    await dialog(page).getByLabel('Amount').fill('250');

    await ui.shot('planned-extras-budget-add');
    expect(await ui.a11y('the Budget add sheet')).toBe(0);
    await ui.noOverflow();

    await dialog(page).getByRole('button', { name: 'Save' }).click();
    await expect
      .poll(() =>
        calls.some((call) => call.method === 'POST' && call.path.endsWith('planned-extras')),
      )
      .toBe(true);
    const post = calls.find(
      (call) => call.method === 'POST' && call.path.endsWith('planned-extras'),
    )!;
    expect(post.body).toEqual({ month: '2026-08', amount: '250' });
    await expect(page.getByText('Planned extra added.')).toBeVisible();
    ui.noErrors();
  });

  test('offers no add for a viewer, nor for a month that has passed', async ({ page }) => {
    // Each "no add" is checked on a drawn page: on *Loading…* there is no button either.
    const month = page.getByRole('navigation', { name: 'Choose a month' }).getByRole('status');
    const debtPayments = page
      .getByRole('region', { name: /What's left/ })
      .getByRole('button', { name: /Debt payments/ });
    await open(page, '/bills');
    await page.getByRole('button', { name: /Previous month/ }).click();
    await expect(month).toHaveText('July 2026');
    await expect(debtPayments).toBeVisible();
    await expect(
      page.getByRole('button', { name: 'Add a planned extra debt payment' }),
    ).toHaveCount(0);

    await mockApi(page, { session: 'viewer', plannedExtras: 'demo' });
    await page.reload();
    await expect(month).toHaveText('August 2026');
    await expect(debtPayments).toBeVisible();
    await expect(
      page.getByRole('button', { name: 'Add a planned extra debt payment' }),
    ).toHaveCount(0);
  });
  test('changes or removes a month’s planned extra from its row (#124)', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
    await open(page, '/bills');

    const left = page.getByRole('region', { name: /What's left/ });
    await left.getByRole('button', { name: /Debt payments/ }).click();
    const detail = left.locator('#committed-debtPayments');
    await ui.shot('planned-extras-budget-controls');
    expect(await ui.a11y('the Budget page, planned extra controls')).toBe(0);
    await ui.noOverflow();

    // August's row has a payment counted toward it, so its month and debt are fixed.
    await detail.getByRole('button', { name: /^Edit\. Planned extra: Visa/ }).click();
    await expect(dialog(page).getByLabel('Which debt')).toBeDisabled();
    await expect(dialog(page).getByLabel('Which month')).toBeDisabled();
    await ui.shot('planned-extras-budget-edit');
    expect(await ui.a11y('the Budget edit sheet')).toBe(0);
    await dialog(page).getByLabel('Amount').fill('600');
    await dialog(page).getByRole('button', { name: 'Save' }).click();
    await expect(page.getByText('Planned extra saved.')).toBeVisible();
    expect(
      calls.find((call) => call.method === 'PATCH' && call.path.endsWith('pe-0001'))?.body,
    ).toEqual({ version: 0, amount: '600' });

    await detail.getByRole('button', { name: /^Delete\. Planned extra: Visa/ }).click();
    await expect(dialog(page)).toContainText('Delete this planned extra?');
    await dialog(page).getByRole('button', { name: 'Delete' }).click();
    await expect(page.getByText(/Planned extra deleted/)).toBeVisible();
    await expect(detail).not.toContainText('Planned extra: Visa');
    ui.noErrors();
  });

  test('gives a viewer no planned extra control', async ({ page }) => {
    await mockApi(page, { session: 'viewer', plannedExtras: 'demo' });
    await open(page, '/bills');
    const left = page.getByRole('region', { name: /What's left/ });
    await left.getByRole('button', { name: /Debt payments/ }).click();
    await expect(left.locator('#committed-debtPayments')).toContainText('Planned extra: Visa');
    await expect(left.locator('#committed-debtPayments').getByRole('button')).toHaveCount(0);
  });
});

test.describe('the debt plan', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
  });

  test('lists the upcoming planned extras and what part of a month went to one', async ({
    page,
    ui,
  }) => {
    await open(page, '/debt-plan');

    const list = page.getByRole('list', { name: 'Upcoming planned extras' });
    const rows = list.getByRole('listitem');
    // This month and later: the month that has passed is history on the debt's own page.
    await expect(rows).toHaveCount(3);
    await expect(rows.nth(0)).toContainText('August 2026');
    await expect(rows.nth(0)).toContainText('Paid $200.00 of $500.00');
    await expect(rows.nth(1)).toContainText('November 2026');
    await expect(rows.nth(1)).toContainText('Let the plan decide (Visa in November 2026)');
    await expect(rows.nth(2)).toContainText('December 2026');
    await expect(rows.nth(2)).toContainText('$2,000.00');
    await expect(page.locator('.paid-table')).toContainText('of which planned extra $200.00');

    await ui.shot('planned-extras-plan');
    expect(await ui.a11y('the debt plan, planned extras')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('edits and deletes a Let the plan decide row from the list (#124)', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
    await open(page, '/debt-plan');

    const rows = page.getByRole('list', { name: 'Upcoming planned extras' }).getByRole('listitem');
    await expect(rows).toHaveCount(3);
    await ui.shot('planned-extras-plan-controls');
    expect(await ui.a11y('the debt plan, planned extra controls')).toBe(0);
    await ui.noOverflow();

    await rows
      .nth(1)
      .getByRole('button', { name: /^Edit the planned extra/ })
      .click();
    await expect(dialog(page).getByLabel('Amount')).toHaveValue('300');
    await expect(dialog(page).getByLabel('Which debt')).toHaveValue('');
    await ui.shot('planned-extras-plan-edit');
    expect(await ui.a11y('the plan edit sheet')).toBe(0);
    await dialog(page).getByLabel('Amount').fill('350');
    await dialog(page).getByRole('button', { name: 'Save' }).click();
    await expect(page.getByText('Planned extra saved.')).toBeVisible();
    expect(
      calls.find((call) => call.method === 'PATCH' && call.path.endsWith('pe-0004'))?.body,
    ).toEqual({ version: 0, amount: '350' });

    await rows
      .nth(1)
      .getByRole('button', { name: /^Delete the planned extra/ })
      .click();
    await dialog(page).getByRole('button', { name: 'Delete' }).click();
    await expect(page.getByText(/Planned extra deleted/)).toBeVisible();
    await expect(rows).toHaveCount(2);
    ui.noErrors();
  });

  test('gives a viewer no planned extra control on the plan', async ({ page }) => {
    await mockApi(page, { session: 'viewer', plannedExtras: 'demo' });
    await open(page, '/debt-plan');
    const list = page.getByRole('list', { name: 'Upcoming planned extras' });
    await expect(list.getByRole('listitem')).toHaveCount(3);
    await expect(list.getByRole('button')).toHaveCount(0);
  });

  test('Pay extra on a debt opens the debt page’s form', async ({ page, ui }) => {
    await open(page, '/debt-plan');

    await page.getByRole('link', { name: 'Pay extra on Visa' }).click();

    await expect(page.getByRole('heading', { level: 1, name: 'Visa' })).toBeVisible();
    await expect(dialog(page)).toContainText('Pay extra on Visa');
    await expect(page).not.toHaveURL(/payExtra/);
    await ui.shot('planned-extras-plan-pay-extra');
    ui.noErrors();
  });

  test('offers no Pay extra to a viewer', async ({ page }) => {
    await mockApi(page, { session: 'viewer', plannedExtras: 'demo' });
    await open(page, '/debt-plan');

    await expect(page.getByRole('list', { name: 'Upcoming planned extras' })).toBeVisible();
    await expect(page.getByRole('link', { name: /^Pay extra on/ })).toHaveCount(0);
  });
});

test.describe('planned extras, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
  });

  test('the Payments tab reads correctly in the dark', async ({ page, ui }) => {
    await open(page, '/debt-plan/deb-0001?tab=payments');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await loadedRows(page);

    await ui.shot('planned-extras-payments-tab-dark');
    expect(await ui.a11y('the Payments tab, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('Pay extra reads correctly in the dark', async ({ page, ui }) => {
    await open(page, '/debt-plan/deb-0001');
    await page.getByRole('button', { name: 'Pay extra' }).click();
    await dialog(page).getByLabel('Amount paid').fill('445');

    await ui.shot('planned-extras-pay-extra-dark');
    expect(await ui.a11y('Pay extra, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the plan and the Budget page read correctly in the dark', async ({ page, ui }) => {
    await open(page, '/debt-plan');
    await expect(page.getByRole('list', { name: 'Upcoming planned extras' })).toBeVisible();
    await ui.shot('planned-extras-plan-dark');
    expect(await ui.a11y('the debt plan, dark')).toBe(0);
    await ui.noOverflow();

    await page.goto('/bills');
    await page
      .getByRole('region', { name: /What's left/ })
      .getByRole('button', { name: /Debt payments/ })
      .click();
    await ui.shot('planned-extras-budget-dark');
    expect(await ui.a11y('the Budget page, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

const figures = (page: Page) => dialog(page).locator('.figures');
/** The refusal is in the viewport, and not under the dialog's sticky buttons. */
async function expectRefusalSeen(page: Page): Promise<void> {
  const refusal = dialog(page).locator('.field-error');
  await expect(refusal).toBeInViewport({ ratio: 1 });
  await expect
    .poll(async () => {
      const said = await refusal.boundingBox();
      const buttons = await dialog(page).locator('.dialog-actions').boundingBox();
      return said !== null && buttons !== null && said.y + said.height <= buttons.y;
    })
    .toBe(true);
}
const addSheet = (page: Page) =>
  page.getByRole('button', { name: 'Add a planned extra debt payment' }).click();

test.describe('the ceiling on a planned extra (#128)', () => {
  test('hides a cleared debt, says the most, and refuses more', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', plannedExtras: 'demo', plannedExtraLimits: true });
    // The plan has cleared the Visa by January 2027, so it is not offered.
    await open(page, '/bills?period=2027-01');

    await addSheet(page);
    const debt = dialog(page).getByLabel('Which debt');
    await expect(debt.locator('option')).toHaveCount(3);
    await expect(debt.locator('option', { hasText: 'Visa' })).toHaveCount(0);

    await debt.selectOption('deb-0003');
    await expect(dialog(page)).toContainText(
      'At most $9,216.88: that clears Student loan that month.',
    );
    ui.noErrors();
  });

  test('left to the plan, is held to what the debt it pays owes and shows why', async ({
    page,
    ui,
  }) => {
    await mockApi(page, { session: 'owner', plannedExtras: 'demo', plannedExtraLimits: true });
    await open(page, '/bills');

    await addSheet(page);
    await expect(dialog(page)).toContainText('At most $5,552.94: that clears Visa that month.');
    await expect(figures(page)).toContainText('Visa in August 2026, before this extra');
    await expect(figures(page).locator('dl > div')).toHaveText([
      /Owed at the start of the month\s*\$6,180\.00/,
      /Interest that month\s*\+ \$117\.94/,
      /The plan pays \(minimum and plan extra\)\s*− \$445\.00/,
      /Your other planned extras\s*− \$300\.00/,
      /Still owed\s*\$5,552\.94/,
    ]);
    await ui.shot('planned-extras-figures');
    expect(await ui.a11y('the add sheet, with what is owed')).toBe(0);
    await ui.noOverflow();

    await dialog(page).getByLabel('Amount').fill('6000');
    await expect(dialog(page)).toContainText(
      "That's more than is owed in August 2026. Plan at most $5,552.94.",
    );
    await expectRefusalSeen(page);
    await expect(dialog(page).getByRole('button', { name: 'Save' })).toBeDisabled();
    await ui.shot('planned-extras-over-balance');
    expect(await ui.a11y('the add sheet, over the ceiling')).toBe(0);
    await ui.noOverflow();

    await dialog(page).getByLabel('Amount').fill('5552.94');
    await expect(dialog(page).getByRole('button', { name: 'Save' })).toBeEnabled();
    ui.noErrors();
  });

  test('reads correctly in the dark, over the ceiling', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner', plannedExtras: 'demo', plannedExtraLimits: true });
    await open(page, '/bills');

    await addSheet(page);
    await dialog(page).getByLabel('Which debt').selectOption('deb-0003');
    await expect(figures(page)).toContainText('Student loan in August 2026, before this extra');
    // No other planned extras for it, so that row is not there.
    await expect(figures(page)).not.toContainText('Your other planned extras');
    await dialog(page).getByLabel('Amount').fill('9600');
    await expect(dialog(page)).toContainText('Plan at most $9,568.19.');
    await expectRefusalSeen(page);
    await ui.shot('planned-extras-over-balance-dark');
    expect(await ui.a11y('the add sheet, over the ceiling, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('shows no breakdown from a server that sends no figures', async ({ page, ui }) => {
    await mockApi(page, {
      session: 'owner',
      plannedExtras: 'demo',
      plannedExtraLimits: 'no-figures',
    });
    await open(page, '/bills');

    await addSheet(page);
    await expect(dialog(page)).toContainText('At most $5,552.94');
    await expect(figures(page)).toHaveCount(0);
    ui.noErrors();
  });

  test('names the rung that owes in the month, with the month when it is later (#134)', async ({
    page,
    ui,
  }) => {
    await mockApi(page, { session: 'owner', plannedExtras: 'demo', plannedExtraLimits: true });
    await open(page, '/bills');

    await page.getByRole('button', { name: 'Add a planned extra debt payment' }).click();
    const first = dialog(page).getByLabel('Which debt').locator('option').first();
    // This month: today's rung, said as now.
    await expect(first).toHaveText('Let the plan decide (Visa now)');
    await ui.shot('planned-extras-pool-now');
    await dialog(page).getByRole('button', { name: 'Cancel' }).click();

    // A later month: the plan has cleared the Visa by then, so the next rung is named with the month.
    await open(page, '/bills?period=2027-01');
    await page.getByRole('button', { name: 'Add a planned extra debt payment' }).click();
    await expect(dialog(page)).toContainText('For January 2027.');
    await expect(dialog(page).getByLabel('Which debt').locator('option').first()).toHaveText(
      'Let the plan decide (Car loan in January 2027)',
    );
    await ui.shot('planned-extras-pool-later');
    expect(await ui.a11y('the add sheet, a later month')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('reads correctly in the dark, in a later month (#134)', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner', plannedExtras: 'demo', plannedExtraLimits: true });
    await open(page, '/bills?period=2027-01');

    await page.getByRole('button', { name: 'Add a planned extra debt payment' }).click();
    await expect(dialog(page).getByLabel('Which debt').locator('option').first()).toHaveText(
      'Let the plan decide (Car loan in January 2027)',
    );
    await ui.shot('planned-extras-pool-later-dark');
    expect(await ui.a11y('the add sheet, a later month, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('on a server a release behind offers every debt and no hint', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', plannedExtras: 'demo' });
    await open(page, '/bills');

    await page.getByRole('button', { name: 'Add a planned extra debt payment' }).click();
    await expect(dialog(page).getByLabel('Which debt').locator('option')).toHaveCount(4);
    await expect(dialog(page)).not.toContainText('At most');
    await dialog(page).getByLabel('Amount').fill('99999');
    await expect(dialog(page).getByRole('button', { name: 'Save' })).toBeEnabled();
    ui.noErrors();
  });
});
