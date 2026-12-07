import type { Page } from '@playwright/test';
import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for try-changes-in-the-planner. The mock's `planner: 'demo'` option gives two scenarios
 * (see `fixtures/planner.ts`). The frozen day is 20 August 2026, so next month is September 2026.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

async function open(page: Page, path: string): Promise<void> {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner', planner: 'demo' });
  await page.clock.setFixedTime(FROZEN);
  await page.goto(path);
}

const region = (page: Page, name: string) => page.getByRole('region', { name, exact: true });
const dialog = (page: Page) => page.getByRole('dialog');

test('@doc planner: make a scenario', async ({ page, doc }) => {
  doc.guide('try-changes-in-the-planner');
  await open(page, '/planner');
  await expect(page.getByRole('link', { name: 'New job in March' })).toBeVisible();
  await doc.capture('list', 'The Planner page: a list of two scenarios, Pay Tesla off early and New job in March, each with how many changes it has.', {
    highlight: page.getByRole('link', { name: 'Planner' }).first(),
    step: 1,
  });

  await page.getByRole('button', { name: 'New scenario' }).click();
  await dialog(page).getByLabel('Name').fill('Raise in October');
  await doc.capture('new', 'The New scenario window with the name Raise in October typed in.', {
    highlight: dialog(page).getByLabel('Name'),
    step: 2,
  });
  await dialog(page).getByRole('button', { name: 'Save' }).click();
  await expect(page.getByText('No changes yet. This matches your real plan.')).toBeVisible();
  await doc.capture('opened', 'The new scenario open for the first time: no changes yet, and Real and Scenario figures that are the same.', {});
});

test('@doc planner: compare a month', async ({ page, doc }) => {
  doc.guide('try-changes-in-the-planner');
  await open(page, '/planner/scn-0002');
  await expect(page.getByRole('table')).toContainText('+$525.00 more left');
  await doc.capture('comparison', 'The New job in March scenario: Real and Scenario figures for September 2026 side by side, and the difference.', { fullPage: true });
  await doc.capture('month', 'The Month box above the figures.', {
    highlight: page.getByRole('combobox', { name: 'Month', exact: true }),
    step: 1,
  });
  await doc.capture('figures', 'The table of Income, Committed and What\'s left, with Real, Scenario and Difference columns.', {
    highlight: page.getByRole('table'),
    step: 2,
  });
  const bills = region(page, 'Bills');
  await bills.scrollIntoViewIfNeeded();
  await doc.capture('markers', 'The Bills list with an Added, a Changed, a Removed and a Needs a look marker.', {
    highlight: bills,
    step: 3,
  });
});

test('@doc planner: add a change', async ({ page, doc }) => {
  doc.guide('try-changes-in-the-planner');
  await open(page, '/planner/scn-0001');
  const add = region(page, 'Bills').getByRole('button', { name: 'Add a bill' });
  await expect(add).toBeVisible();
  await doc.capture('add-button', 'The Add a bill button in the Bills list.', { highlight: add, step: 1 });
  await add.click();
  await dialog(page).getByLabel('Name').fill('Streaming');
  await dialog(page).getByLabel('Amount', { exact: true }).fill('15.99');
  await dialog(page).getByLabel('Day of the month').selectOption('3');
  await doc.capture('add-bill', 'The Add a bill window for a scenario, with Streaming, 15.99 and the 3rd of the month filled in.', {
    highlight: dialog(page).getByLabel('Name'),
    step: 2,
  });
  await dialog(page).getByRole('button', { name: 'Save' }).click();
  await expect(page.getByText('Add bill Streaming')).toBeVisible();
  await doc.capture('added', 'The scenario after saving: Streaming is in the Bills list marked Added, and in the Changes list.', {});
});

test('@doc planner: apply a change', async ({ page, doc }) => {
  doc.guide('try-changes-in-the-planner');
  await open(page, '/planner/scn-0002');
  const apply = page.getByRole('button', { name: 'Apply Rent to my budget' });
  await apply.scrollIntoViewIfNeeded();
  await doc.capture('apply-button', 'The Apply to my budget button beside the Rent change.', { highlight: apply, step: 1 });
  await apply.click();
  await expect(dialog(page)).toContainText('Change Rent in your real budget.');
  await doc.capture('apply-confirm', 'The Apply to my budget window showing Rent as 1,450.00 now and 1,500.00 after.', {
    highlight: dialog(page).getByRole('button', { name: 'Apply', exact: true }),
    step: 2,
  });
  await dialog(page).getByRole('button', { name: 'Apply', exact: true }).click();
  const done = page.getByText('Applied. Rent is now $1,500.00 in your budget.');
  await expect(done).toBeVisible();
  await done.scrollIntoViewIfNeeded();
  await doc.capture('applied', 'The message "Applied. Rent is now $1,500.00 in your budget." on the scenario page.', {
    highlight: done,
  });
});

test('@doc planner: a viewer', async ({ page, doc }) => {
  doc.guide('try-changes-in-the-planner');
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'viewer', planner: 'demo' });
  await page.clock.setFixedTime(FROZEN);
  await page.goto('/planner/scn-0002');
  const note = page.getByText('You can look, not change.');
  await expect(note).toBeVisible();
  await doc.capture('viewer', 'A scenario opened by a Viewer: the note "You can look, not change." and no buttons to change anything.', { highlight: note });
});

test('@doc planner: a month with overspending shows both lines', async ({ page, doc }) => {
  doc.guide('try-changes-in-the-planner');
  await open(page, '/planner/scn-0002');
  await expect(page.getByRole('table')).toContainText('+$525.00 more left');
  // The mock's real plan has no overspending, so this month's comparison is answered here:
  // the same figures, with the two ADR-0064 lines added to both sides.
  const real = { income: '3640.0000', billsExcludingDebts: '1959.1000', envelopesAllocated: '700.0000', debtPayments: '645.0000', goalsSetAside: '310.0000', overPlan: '60.0000', notInPlan: '108.4000', committed: '3782.5000', left: '-142.5000' };
  const scenario = { ...real, income: '4165.0000', left: '382.5000' };
  const difference = { income: '525.0000', billsExcludingDebts: '0.0000', envelopesAllocated: '0.0000', debtPayments: '0.0000', goalsSetAside: '0.0000', overPlan: '0.0000', notInPlan: '0.0000', committed: '0.0000', left: '525.0000' };
  await page.route(/\/api\/scenarios\/scn-0002\/comparison/, (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ month: '2026-09', currency: 'USD', real, scenario, difference, bills: [], income: [], envelopes: [], debtPlanExtra: { real: '0.0000', scenario: '0.0000', mark: null }, changes: [], note: null }),
    }),
  );
  await page.reload();
  await expect(page.getByRole('table')).toContainText('Spent');
  await doc.capture('overspent', 'The comparison table with two more rows, Spent past envelopes and Spent outside your plan, the same on both sides.', {
    highlight: page.getByRole('table'),
    step: 2,
  });
});
