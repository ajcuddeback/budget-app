import type { Page } from '@playwright/test';
import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for plan-an-extra-payment. The mock's `plannedExtras: 'demo'` option gives the Visa an
 * August row ($200 of $500 paid), a December row and a June row that has passed, plus a Let the
 * plan decide row for November. The frozen day is 20 August 2026.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

/** Called inside each test, after `doc` is requested, so the default mock does not override it. */
async function open(page: Page, path: string): Promise<void> {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner', plannedExtras: 'demo', plannedExtraLimits: true });
  await page.clock.setFixedTime(FROZEN);
  await page.goto(path);
}

const card = (page: Page) => page.getByRole('region', { name: 'Planned extra payments' });
const dialog = (page: Page) => page.getByRole('dialog');

test('@doc planned extras on a debt', async ({ page, doc }) => {
  doc.guide('plan-an-extra-payment');
  await open(page, '/debt-plan/deb-0001?tab=payments');
  await expect(card(page).getByRole('listitem')).toHaveCount(3);
  await doc.capture(
    'payments-tab',
    'The Payments tab of the Visa: a Planned extra payments card lists August 2026, December 2026 and June 2026, each with its amount and how much is paid.',
    { highlight: card(page), step: 1 },
  );

  await page.setViewportSize({ width: 1280, height: 960 });
  await card(page).getByRole('button', { name: 'Add a planned extra' }).click();
  await dialog(page).getByLabel('Which month').fill('2026-10');
  await dialog(page).getByLabel('Amount').fill('1000.00');
  await dialog(page).getByLabel('Note').fill('Bonus');
  await doc.capture(
    'add-on-debt',
    'The Add a planned extra payment window for the Visa, with the month October 2026, what the Visa owes then ($5,058.05 before this extra), an amount of 1000.00 and the note Bonus.',
    { highlight: dialog(page).getByLabel('Amount'), step: 2 },
  );
});

test('@doc a planned extra with a payment, and what it cannot do', async ({ page, doc }) => {
  doc.guide('plan-an-extra-payment');
  await open(page, '/debt-plan/deb-0001?tab=payments');
  await page.setViewportSize({ width: 1280, height: 960 });
  await card(page).getByRole('button', { name: 'Edit the planned extra for August 2026' }).click();
  await dialog(page).getByLabel('Amount').fill('100');
  await dialog(page).getByRole('button', { name: 'Save' }).click();
  await expect(dialog(page).getByRole('alert')).toBeVisible();
  await doc.capture(
    'pinned-edit',
    'The Change a planned extra payment window for August 2026: the month is fixed, a note says $200.00 is already paid, and a message says the amount can not be less than what is paid.',
    { highlight: dialog(page).getByRole('alert'), step: 1 },
  );
});

test('@doc deleting a planned extra', async ({ page, doc }) => {
  doc.guide('plan-an-extra-payment');
  await open(page, '/debt-plan/deb-0001?tab=payments');
  await card(page).getByRole('button', { name: 'Delete the planned extra for June 2026' }).click();
  await expect(dialog(page)).toContainText('Delete this planned extra?');
  await doc.capture(
    'delete-confirm',
    'The Delete this planned extra? window, with Delete and Cancel buttons.',
    { highlight: dialog(page).getByRole('button', { name: 'Delete' }), step: 1 },
  );
});

test('@doc planned extras on the Budget page', async ({ page, doc }) => {
  doc.guide('plan-an-extra-payment');
  await open(page, '/bills');
  const left = page.getByRole('region', { name: /What's left/ });
  await left.getByRole('button', { name: /Debt payments/ }).click();
  await expect(left.locator('#committed-debtPayments')).toContainText('Planned extra: Visa');
  await doc.capture(
    'budget-list',
    'The Debt payments line of What is left on the Budget page opened out, with a Planned extra: Visa row and an add button.',
    { highlight: left.getByRole('button', { name: 'Add a planned extra debt payment' }), step: 1 },
  );
  await doc.capture(
    'budget-row-buttons',
    'The Debt payments line opened out on the Budget page: the Planned extra: Visa row has an Edit and a Delete button at its right.',
    { highlight: left.getByRole('button', { name: /^Edit\. Planned extra: Visa/ }), step: 1 },
  );

  await page.setViewportSize({ width: 1280, height: 960 });
  await page.getByRole('button', { name: 'Add a planned extra debt payment' }).click();
  await expect(dialog(page)).toContainText('For August 2026.');
  await dialog(page).getByLabel('Amount').fill('250');
  await doc.capture(
    'budget-add',
    'The Add a planned extra payment window opened from the Budget page: Which debt is set to Let the plan decide (Visa now), a box shows the Visa still owes $5,552.94 before this extra, and the amount is 250.',
    { highlight: dialog(page).getByLabel('Which debt'), step: 1 },
  );
});

test('@doc what the plan does with planned extras', async ({ page, doc }) => {
  doc.guide('plan-an-extra-payment');
  await open(page, '/debt-plan');
  const list = page.getByRole('list', { name: 'Planned extras' });
  await expect(list).toBeVisible();
  await list.scrollIntoViewIfNeeded();
  await doc.capture(
    'plan-upcoming',
    "The Planned extras card on the Debt plan page: $500.00 to Visa for August 2026, $200.00 of $500.00 paid, with I've paid it; $300.00 to Visa for November 2026, Let the plan decide; $2,000.00 to Visa for December 2026.",
    { highlight: list, step: 1 },
  );
  await doc.capture(
    'plan-upcoming-buttons',
    'The Planned extras card on the Debt plan page. Each of August 2026, November 2026 (Let the plan decide) and December 2026 has a Change and a Delete button, with Change for November circled.',
    { highlight: list.getByRole('button', { name: 'Change the planned extra for November 2026' }), step: 1 },
  );
  const payExtra = page.getByRole('link', { name: 'Pay extra on Visa' });
  await payExtra.scrollIntoViewIfNeeded();
  await doc.capture(
    'plan-pay-extra',
    'The Visa row of the Debt plan page with a Pay extra on Visa link.',
    { highlight: payExtra, step: 1 },
  );
});

test('@doc logging a payment and Pay extra', async ({ page, doc }) => {
  doc.guide('plan-an-extra-payment');
  await open(page, '/debt-plan/deb-0001');
  await expect(page.getByRole('button', { name: 'Pay extra' })).toBeVisible();
  await doc.capture(
    'pay-extra-button',
    'The top of the Visa page with two buttons, Log a payment and Pay extra.',
    { highlight: page.getByRole('button', { name: 'Pay extra' }), step: 1 },
  );
  await page.getByRole('button', { name: 'Log a payment' }).first().click();
  const link = dialog(page).getByLabel("Counts toward August 2026's planned extra");
  await expect(link).toBeVisible();
  await doc.capture(
    'log-payment',
    'The Log a payment to Visa window with a checkbox, Counts toward August 2026\'s planned extra, left unticked.',
    { highlight: link, step: 1 },
  );
  await dialog(page).getByRole('button', { name: 'Cancel' }).click();

  await page.getByRole('button', { name: 'Pay extra' }).click();
  await expect(dialog(page)).toContainText('Pay extra on Visa');
  await doc.capture(
    'pay-extra',
    'The Pay extra on Visa window: the amount is filled with 300, what is left of the planned extra, and the box that counts it toward the planned extra is ticked.',
    { highlight: dialog(page).getByLabel('Amount paid'), step: 1 },
  );
  await dialog(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
  const takeIt = dialog(page).getByLabel('Take it out of Everyday Checking');
  await expect(takeIt).toBeChecked();
  await doc.capture(
    'pay-extra-take-it-out',
    'The Pay extra on Visa window with Everyday Checking chosen in Paid from, and the Take it out of Everyday Checking box under it, ticked.',
    { highlight: takeIt, step: 2 },
  );
});

test('@doc a viewer and planned extras', async ({ page, doc }) => {
  doc.guide('plan-an-extra-payment');
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'viewer', plannedExtras: 'demo' });
  await page.clock.setFixedTime(FROZEN);
  await page.goto('/debt-plan/deb-0001?tab=payments');
  await expect(card(page).getByRole('listitem')).toHaveCount(3);
  await doc.capture(
    'viewer',
    'The Planned extra payments card as a viewer sees it: the same rows, with no Add, Edit or Delete buttons.',
    { highlight: card(page), step: 1 },
  );
});

test('@doc the debt chart with planned extras', async ({ page, doc }) => {
  doc.guide('plan-an-extra-payment');
  await open(page, '/debt-plan/deb-0001');
  const chart = page.getByRole('img', { name: 'Balance over time' });
  await expect(chart).toBeVisible();
  await expect(page.getByText('In your plan, with planned extras', { exact: true })).toBeVisible();
  await doc.capture(
    'debt-chart-in-your-plan',
    'The Balance over time chart on the Visa page, with a third line, In your plan, with planned extras, and a note under the chart saying what it adds.',
    { highlight: page.locator('section', { has: chart }).last(), step: 1 },
  );
});

test('@doc the most a planned extra can be', async ({ page, doc }) => {
  doc.guide('plan-an-extra-payment');
  // Tall enough that the figures, the amount and what is said under it are all in one picture.
  await page.setViewportSize({ width: 1280, height: 960 });
  await mockApi(page, { session: 'owner', plannedExtras: 'demo', plannedExtraLimits: true });
  await page.clock.setFixedTime(FROZEN);
  await page.goto('/bills');
  await page.getByRole('button', { name: 'Add a planned extra debt payment' }).click();
  await expect(dialog(page)).toContainText('At most $5,552.94: that clears Visa that month.');
  await doc.capture(
    'limit-hint',
    'The Add a planned extra payment window with Let the plan decide chosen. Under Amount it says At most $5,552.94: that clears Visa that month. Below, a box shows Visa in August 2026 before this extra: owed at the start $6,180.00, interest $117.94, the plan pays $445.00, other planned extras $300.00, still owed $5,552.94.',
    { focus: dialog(page) },
  );
  await dialog(page).getByLabel('Which debt').selectOption('deb-0001');
  await dialog(page).getByLabel('Amount').fill('6000');
  await expect(dialog(page)).toContainText("That's more than is owed in August 2026.");
  await doc.capture(
    'over-balance',
    'The same window for the Visa with an amount of 6000. A message says it is more than is owed in August 2026 and to plan at most $5,552.94, and Save is greyed out.',
    { focus: dialog(page) },
  );
});
