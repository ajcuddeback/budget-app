import type { Page } from '@playwright/test';
import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for try-changes-in-the-planner. The mock's `planner: 'demo'` option gives two scenarios
 * (see `fixtures/planner.ts`). The frozen day is 20 August 2026, so next month is September 2026.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

async function open(page: Page, path: string, planner: 'demo' | 'demo-goals' | 'goals' | 'debt-bill' = 'demo'): Promise<void> {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner', planner });
  await page.clock.setFixedTime(FROZEN);
  await page.goto(path);
}

const region = (page: Page, name: string) => page.getByRole('region', { name, exact: true });
const dialog = (page: Page) => page.getByRole('dialog');
/** The one-month table, inside *Every figure for …*; the 12-month run (#86) has a table of its own. */
const monthTable = (page: Page) => page.getByRole('table', { name: /^Real and scenario figures for / });

/** Opens a folded `<details>` by the words of its summary, if it is not open already. */
async function unfold(page: Page, summary: string | RegExp): Promise<void> {
  const label = page.locator('summary').filter({ hasText: summary });
  const details = page.locator('details').filter({ has: label });
  if ((await details.getAttribute('open')) === null) {
    await label.click();
  }
}

/** *Every figure for {month}*: the month's table and its Bills, Income, Envelopes and Goals lists. */
const everyFigure = (page: Page) => unfold(page, /^Every figure for /);

test('@doc planner: make a scenario', async ({ page, doc }) => {
  doc.guide('try-changes-in-the-planner');
  await open(page, '/planner');
  await expect(page.getByRole('link', { name: /^New job in March/ })).toBeVisible();
  await doc.capture('list', 'The What if… page: a list of two scenarios, Pay the car off early and New job in March, each with how many changes it has, and the What if… tab highlighted.', {
    highlight: page.getByRole('navigation', { name: 'Plans pages' }).getByRole('link', { name: 'What if…' }),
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
  // `demo-goals` is the demo plus two goals, so the whole-page picture shows the Goals list.
  await open(page, '/planner/scn-0002', 'demo-goals');
  await everyFigure(page);
  await expect(monthTable(page)).toContainText('more left');
  await expect(region(page, 'Goals')).toContainText('Japan');
  await doc.capture('comparison', 'The New job in March scenario: the figures for September 2026, real beside scenario, then the next 12 months, then the Changes list.', { fullPage: true });
  await doc.capture('month', 'The Month box above the figures.', {
    highlight: page.getByRole('combobox', { name: 'Month', exact: true }),
    step: 1,
  });
  await doc.capture('figures', 'The table of Income, Committed and What\'s left, with Real, Scenario and Difference columns.', {
    highlight: monthTable(page),
    step: 2,
  });
  const bills = region(page, 'Bills');
  await bills.scrollIntoViewIfNeeded();
  await doc.capture('markers', 'The Bills list with Added, Removed and Needs a look markers.', {
    highlight: bills,
    step: 3,
  });
});

test('@doc planner: the next 12 months', async ({ page, doc }) => {
  doc.guide('try-changes-in-the-planner');
  await open(page, '/planner/scn-0002');
  const run = region(page, 'Next 12 months');
  await unfold(page, 'Show as a table');
  await expect(run.getByRole('row')).toHaveCount(13);
  await run.evaluate((card) => card.scrollIntoView({ block: 'start' }));
  await doc.capture('run', 'The Next 12 months card: a chart of What\'s left, scenario above real, and a row for each month from September 2026 to August 2027.', {
    highlight: run,
  });
});

test('@doc planner: add a change', async ({ page, doc }) => {
  doc.guide('try-changes-in-the-planner');
  await open(page, '/planner/scn-0001');
  await everyFigure(page);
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
  await expect(page.getByRole('button', { name: 'Apply Streaming to my budget' })).toBeVisible();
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
  await everyFigure(page);
  await expect(monthTable(page)).toContainText('+$525.00 more left');
  // The mock's real plan has no overspending, so this month's comparison is answered here:
  // the same figures, with the two ADR-0064 lines added to both sides.
  const real = { income: '3640.0000', billsExcludingDebts: '1959.1000', envelopesAllocated: '700.0000', debtPayments: '645.0000', goalsSetAside: '310.0000', overPlan: '60.0000', notInPlan: '143.4000', committed: '3817.5000', left: '-177.5000' };
  const scenario = { ...real, income: '4165.0000', left: '347.5000' };
  const difference = { income: '525.0000', billsExcludingDebts: '0.0000', envelopesAllocated: '0.0000', debtPayments: '0.0000', goalsSetAside: '0.0000', overPlan: '0.0000', notInPlan: '0.0000', committed: '0.0000', left: '525.0000' };
  await page.route(/\/api\/scenarios\/scn-0002\/comparison/, (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ month: '2026-09', currency: 'USD', real, scenario, difference, bills: [], income: [], envelopes: [], debtPlanExtra: { real: '0.0000', scenario: '0.0000', mark: null }, changes: [], note: null }),
    }),
  );
  await page.reload();
  await everyFigure(page);
  await expect(monthTable(page)).toContainText('Spent');
  await doc.capture('overspent', 'The comparison table with two more rows, Spent past envelopes and Spent outside your plan, the same on both sides.', {
    highlight: monthTable(page),
    step: 2,
  });
});

test('@doc planner: change or pause a goal', async ({ page, doc }) => {
  doc.guide('try-changes-in-the-planner');
  await open(page, '/planner/scn-0001', 'goals');
  await everyFigure(page);
  const goals = region(page, 'Goals');
  await expect(goals).toContainText('A plan only. No money moves into or out of a goal.');
  await goals.scrollIntoViewIfNeeded();
  await doc.capture('goals', 'The Goals list: Japan and Roof, each with what it sets aside this month, real beside scenario. Japan is marked Changed, and Roof is marked Changed too because its pause starts in a later month.', {
    highlight: goals,
  });
  await goals.getByRole('button', { name: 'Edit Roof' }).click();
  await dialog(page).getByLabel('From', { exact: true }).selectOption('2026-11');
  await dialog(page).getByLabel('Monthly amount').fill('0');
  await doc.capture('goal-dialog', 'The change window for the goal Roof, with the month November 2026 chosen under From and 0 in Monthly amount.', {
    highlight: dialog(page).getByLabel('Monthly amount'),
    step: 2,
  });
  await dialog(page).getByRole('button', { name: 'Save' }).click();
  await expect(dialog(page)).toHaveCount(0);
  await page.getByRole('combobox', { name: 'Month', exact: true }).selectOption('2026-11');
  await expect(goals.getByRole('listitem').filter({ hasText: 'Roof' })).toContainText('Paused from');
  await goals.scrollIntoViewIfNeeded();
  await doc.capture('goal-paused', 'The Goals list in November 2026: Roof shows 0 in the scenario and the words Paused from November 2026.', {
    highlight: goals.getByRole('listitem').filter({ hasText: 'Roof' }),
    step: 3,
  });
});

test('@doc planner: remove a bill that pays a debt', async ({ page, doc }) => {
  doc.guide('try-changes-in-the-planner');
  await open(page, '/planner/scn-0001', 'debt-bill');
  await everyFigure(page);
  const car = page.locator('li.line').filter({ hasText: 'Car payment' });
  await expect(car).toContainText("Its debt's minimum goes too, in this scenario only.");
  await car.scrollIntoViewIfNeeded();
  await doc.capture('debt-bill-removed', 'The Bills list with Car payment marked Removed and the note Its debt\'s minimum goes too, in this scenario only.', {
    highlight: car,
  });
  await page.getByRole('button', { name: 'Apply Car payment to my budget' }).click();
  await expect(dialog(page)).toContainText("Your real budget still counts Car loan's minimum.");
  await doc.capture('debt-bill-apply', 'The Apply to my budget window for Car payment, warning that your real budget still counts the Car loan\'s minimum.', {
    highlight: dialog(page),
  });
});
