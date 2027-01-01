import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for the guide add-a-one-time-income-or-bill (#104). `oneTime: true` adds a Tax refund
 * (income, $840.00 on the 12th) and a Vet visit (bill, $180.00 on the 18th) to the current month, as
 * the server would list them in their own month only. The planner shots use `planner: 'demo'`.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 900 });
});

test('@doc add a one-time income', async ({ page, doc }) => {
  doc.guide('add-a-one-time-income-or-bill');
  await mockApi(page, { session: 'owner', oneTime: true });
  await page.goto('/bills');
  const add = page.getByRole('button', { name: 'Add a paycheck' }).first();
  await doc.capture('add-income-button', 'The Add button at the top of the Coming in card.', {
    highlight: add,
    step: 1,
  });
  await add.click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Name').fill('Tax refund');
  await dialog.getByLabel('How often').selectOption('ONE_TIME');
  await expect(dialog.getByLabel('Date', { exact: true })).toBeVisible();
  await expect(dialog.getByLabel('Hourly')).toHaveCount(0);
  await dialog.getByLabel('Amount each time').fill('840');
  await dialog.getByLabel('Date', { exact: true }).scrollIntoViewIfNeeded();
  await doc.capture(
    'income-form',
    'The Add an income source window with Tax refund, 840 and How often set to One time. One Date box replaces the day boxes, and there is no Hourly choice.',
    { focus: dialog },
  );
});

test('@doc add a one-time bill', async ({ page, doc }) => {
  doc.guide('add-a-one-time-income-or-bill');
  await mockApi(page, { session: 'owner', oneTime: true });
  await page.goto('/bills');
  await page.getByRole('button', { name: 'Add a bill' }).first().click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Name').fill('Car registration');
  await dialog.getByLabel('Amount', { exact: true }).fill('120');
  await dialog.getByLabel('How often').selectOption('ONE_TIME');
  await expect(dialog.getByLabel('Date', { exact: true })).toBeVisible();
  await dialog.getByLabel('Date', { exact: true }).scrollIntoViewIfNeeded();
  await doc.capture(
    'bill-form',
    'The Add a bill window with Car registration, 120 and How often set to One time, with a single Date box and the note that it counts in that month only.',
    { focus: dialog },
  );
});

test('@doc one-time items on the Budget page', async ({ page, doc }) => {
  doc.guide('add-a-one-time-income-or-bill');
  await mockApi(page, { session: 'owner', oneTime: true });
  await page.goto('/bills');
  const income = page.getByRole('region', { name: 'Coming in', exact: true });
  const refund = income.getByRole('listitem').filter({ hasText: 'Tax refund' }).first();
  // The tag and the "Once, on" line are under the row's More (Redesign A).
  await refund.locator('summary').filter({ hasText: 'More for Tax refund' }).click();
  await expect(refund.getByText('One time', { exact: true })).toBeVisible();
  await refund.scrollIntoViewIfNeeded();
  await doc.capture('income-row', 'The Tax refund in the Coming in card with More open: a One time tag and the line Once, on its date.', {
    highlight: refund,
    step: 1,
  });

  const vet = page
    .getByRole('region', { name: 'Your bills' })
    .getByRole('listitem')
    .filter({ hasText: 'Vet visit' })
    .first();
  await vet.locator('summary').filter({ hasText: 'More for Vet visit' }).click();
  await expect(vet.getByText('One time', { exact: true })).toBeVisible();
  await vet.scrollIntoViewIfNeeded();
  await doc.capture('bill-row', 'The Vet visit in Your bills with More open: a One time tag and the line Once, on its date.', {
    highlight: vet,
    step: 1,
  });
});

test('@doc mark a one-time income received', async ({ page, doc }) => {
  doc.guide('add-a-one-time-income-or-bill');
  await mockApi(page, { session: 'owner', oneTime: true });
  await page.goto('/bills');
  const refund = page
    .getByRole('region', { name: 'Coming in', exact: true })
    .getByRole('listitem')
    .filter({ hasText: 'Tax refund' })
    .first();
  const received = refund.getByRole('button', { name: /Mark received/ }).first();
  await expect(received).toBeVisible();
  await doc.capture('mark-received', 'The Tax refund with its Mark received button.', { highlight: received, step: 1 });
  await received.click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.getByLabel(/Add to Everyday Checking/)).toBeChecked();
  await doc.capture(
    'received-dialog',
    'The Tax refund window with Amount that arrived 840.00 and Add to Everyday Checking ticked.',
    { focus: dialog },
  );
  await dialog.getByRole('button', { name: 'Mark received', exact: true }).click();
  await expect(dialog).toHaveCount(0);
  const done = page
    .getByRole('region', { name: 'Coming in', exact: true })
    .getByRole('listitem')
    .filter({ hasText: 'Tax refund' })
    .first();
  // Undo and "In Everyday Checking" are under the paycheck's More (Redesign A).
  await done.locator('summary').filter({ hasText: 'More for Tax refund' }).click();
  await expect(done.getByRole('button', { name: 'Undo' })).toBeVisible();
  await done.scrollIntoViewIfNeeded();
  await doc.capture('received-row', 'The Tax refund paycheck, Received, with More open showing In Everyday Checking and an Undo button.', {
    highlight: done,
  });
});

test('@doc a one-time income in the weekly check-in', async ({ page, doc }) => {
  doc.guide('add-a-one-time-income-or-bill');
  await mockApi(page, { session: 'owner', oneTime: 'check-in' });
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  await page.goto('/check-in');
  await page.getByRole('button', { name: 'Start check-in' }).click();
  await expect(page.getByRole('button', { name: 'Start check-in' })).toHaveCount(0);
  const step = page.locator('#step-whats-new');
  // The tag is on the garage sale, which pays once; the regular paycheck beside it has none (#105).
  await expect(step.getByText('Garage sale')).toBeVisible();
  await expect(step.getByText('One time')).toHaveCount(1);
  const tag = step.getByText('One time');
  await expect(tag).toBeVisible();
  await tag.scrollIntoViewIfNeeded();
  await doc.capture('check-in', 'The check-in\'s What\'s new step, with a Garage sale income tagged One time under the regular paycheck from Northwind Systems.', {
    highlight: tag,
    step: 1,
  });
});

test('@doc try a one-time bonus in the Planner', async ({ page, doc }) => {
  doc.guide('add-a-one-time-income-or-bill');
  await mockApi(page, { session: 'owner', planner: 'demo' });
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  await page.goto('/planner/scn-0001');
  await page.locator('summary').filter({ hasText: /^Every figure for / }).click();
  const add = page.getByRole('region', { name: 'Income', exact: true }).getByRole('button', { name: 'Add income' });
  await expect(add).toBeVisible();
  await add.click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Name').fill('Bonus');
  await dialog.getByLabel('How often').selectOption('ONE_TIME');
  await expect(dialog.getByLabel('Date', { exact: true })).toBeVisible();
  await doc.capture(
    'planner',
    'The Add an income window in a Planner scenario, named Bonus, with How often set to One time and a single Date.',
    { focus: dialog },
  );
});

test('@doc two one-time incomes with the same name', async ({ page, doc }) => {
  doc.guide('add-a-one-time-income-or-bill');
  await mockApi(page, { session: 'owner', twoBonuses: true });
  await page.goto('/bills');
  const income = page.getByRole('region', { name: 'Coming in', exact: true });
  const bonuses = income.getByRole('listitem').filter({ hasText: /^\s*Bonus/ });
  await expect(bonuses).toHaveCount(2);
  await bonuses.first().scrollIntoViewIfNeeded();
  await doc.capture(
    'two-bonuses',
    'The Coming in card with two one-time sources both named Bonus, each showing its date under the name.',
    { highlight: bonuses.first(), step: 1 },
  );
});
