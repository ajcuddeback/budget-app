import type { Page } from '@playwright/test';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * The Planner: `docs/features/planner.md`, UI section (#54, ADR-0061).
 *
 * What these hold in place, so a later redesign cannot quietly drop it:
 *
 * - **One month, real beside scenario**, opening on next month, with the difference said in words
 *   and a sign ("+$525.00 more left"), never by colour alone.
 * - **Every marker is a word**: Added, Changed, Removed, Needs a look.
 * - **A change sends money as a string** and, for an edit, only the field that differs.
 * - **Apply asks first**, shows the real value beside the new one, and sends the real item's
 *   version. A stale version and a gone target are each said in a few words.
 * - **A viewer sees every figure and no control that writes.**
 * - **A 429 keeps the figures on screen** and says when to try again.
 * - **The month first** (#91), then the next 12 months (#86), then the changes.
 * - **Redesign (A)**: the list names who made each scenario and chips the ones that need a look;
 *   on a desktop the open scenario sits beside it. The month's *still free*, real beside scenario
 *   with the server's difference, leads; every figure and every item of the month sits behind
 *   *Every figure for {month}*, opened here on arrival so the item specs below can reach them.
 *
 * Everything runs on the frozen demo day, 20 August 2026, so next month is September 2026. The
 * figures come from `fixtures/planner.ts`, a shape fixture; nothing here pins the application's
 * arithmetic (the backend's `ScenarioDifferenceIT` does).
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

async function open(page: Page, path: string): Promise<void> {
  await page.clock.setFixedTime(FROZEN);
  await page.goto(path);
  if (path.startsWith('/planner/')) {
    await page.getByText(/^Every figure for /).click();
  }
}

const region = (page: Page, name: string) => page.getByRole('region', { name, exact: true });
const dialog = (page: Page) => page.getByRole('dialog');
/** The one-month table; the 12-month run (#86) has a table of its own. */
const monthTable = (page: Page) =>
  page.getByRole('region', { name: /^Real and scenario figures for / }).getByRole('table');
/** The month's three tiles: Real budget, This scenario, Difference. */
const sides = (page: Page) => page.locator('app-side-by-side');
/** One row of the Changes list. */
const changeRow = (page: Page, name: string) =>
  region(page, 'Changes').getByRole('listitem').filter({ hasText: name });
const monthPicker = (page: Page) => page.getByRole('combobox', { name: 'Month', exact: true });

for (const theme of ['light', 'dark'] as const) {
  test.describe(`the planner, as an owner, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
    });

    test('lists the scenarios, and says how many changes need a look', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner');

      await expect(page.getByRole('heading', { name: 'What if…', level: 1 })).toBeVisible();
      await expect(page.getByRole('link', { name: /Pay Tesla off early/ })).toBeVisible();
      const row = page.getByRole('link', { name: /New job in March/ });
      await expect(row).toContainText('Sam Rivera · 6 changes');
      await expect(row).toContainText('2 need a look');
      await expect(page.getByText('Scenarios never change your real budget.')).toBeVisible();
      await expect(page.getByRole('button', { name: 'New scenario' })).toBeEnabled();

      await ui.shot(`planner-list-${theme}`);
      expect(await ui.a11y(`planner list, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('says what an empty planner is', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', planner: 'empty' });
      await open(page, '/planner');

      await expect(page.getByRole('heading', { name: 'Nothing to compare yet' })).toBeVisible();
      await expect(
        page.getByText('Try a cheaper flat, a new job or an extra debt payment.'),
      ).toBeVisible();
      await ui.shot(`planner-empty-${theme}`);
      expect(await ui.a11y(`planner empty, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('makes a scenario and opens it as the real plan', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner');

      await page.getByRole('button', { name: 'New scenario' }).click();
      await dialog(page).getByLabel('Name').fill('Raise in October');
      await ui.shot(`planner-new-dialog-${theme}`);
      await dialog(page).getByRole('button', { name: 'Save' }).click();

      await expect(page).toHaveURL(/\/planner\/scn-/);
      await expect(page.getByRole('heading', { name: 'Raise in October', level: 2 })).toBeVisible();
      expect(calls.find((c) => c.method === 'POST' && c.path === '/api/scenarios')?.body).toEqual({
        name: 'Raise in October',
      });
      // Nothing changed yet, so the scenario is the real plan.
      await expect(page.getByText('No changes yet. This matches your real plan.')).toBeVisible();
      await expect(sides(page)).toContainText('No change');

      await ui.shot(`planner-new-scenario-${theme}`);
      expect(await ui.a11y(`new scenario, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('says a name that is taken, in words', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner');

      await page.getByRole('button', { name: 'New scenario' }).click();
      await dialog(page).getByLabel('Name').fill('new job in march');
      await dialog(page).getByRole('button', { name: 'Save' }).click();

      await expect(dialog(page).getByRole('alert')).toContainText(
        'You already have a scenario with that name.',
      );
      await ui.shot(`planner-name-taken-${theme}`);
      expect(await ui.a11y(`name taken, ${theme}`)).toBe(0);
    });

    test('renames, duplicates and deletes, asking before it deletes', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner/scn-0001');

      await page.getByRole('button', { name: 'Rename Pay Tesla off early' }).click();
      await dialog(page).getByLabel('Name').fill('Tesla gone');
      await dialog(page).getByRole('button', { name: 'Save' }).click();
      await expect(page.getByRole('heading', { name: 'Tesla gone', level: 2 })).toBeVisible();
      expect(
        calls.find((c) => c.method === 'PATCH' && c.path.startsWith('/api/scenarios/'))?.body,
      ).toEqual({ name: 'Tesla gone', version: 0 });

      await page.getByRole('button', { name: 'Duplicate Tesla gone' }).click();
      await dialog(page).getByRole('button', { name: 'Save' }).click();
      await expect(page.getByRole('heading', { name: 'Tesla gone copy', level: 2 })).toBeVisible();
      await expect(page).toHaveURL(/\/planner\/scn-/);
      expect(
        calls.find((c) => c.method === 'POST' && c.path === '/api/scenarios')?.body,
      ).toMatchObject({ name: 'Tesla gone copy', copyOf: 'scn-0001' });

      await page.getByRole('button', { name: 'Delete Tesla gone copy' }).click();
      await expect(dialog(page)).toContainText("Your real budget isn't affected.");
      await ui.shot(`planner-delete-confirm-${theme}`);
      expect(await ui.a11y(`delete confirm, ${theme}`)).toBe(0);
      await dialog(page).getByRole('button', { name: 'Delete' }).click();
      await expect(page.getByText('Deleted.')).toBeVisible();
      await expect(page.getByRole('link', { name: /Tesla gone copy/ })).toHaveCount(0);
      ui.noErrors();
    });

    test('shows real, scenario and the difference, with a marker on every kind of line', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner/scn-0002');

      await expect(page.getByRole('heading', { name: 'New job in March', level: 2 })).toBeVisible();
      // Opens on next month.
      await expect(monthPicker(page)).toHaveValue('2026-09');
      // Still free, real beside scenario, and the server's difference.
      await expect(sides(page)).toContainText('$445.00');
      await expect(sides(page)).toContainText('$970.00');
      await expect(sides(page)).toContainText('+$525.00');
      await expect(sides(page)).toContainText('more still free');
      // Each change: its item, its kind, and one line from its fields.
      await expect(changeRow(page, 'Consulting')).toContainText('Added');
      await expect(changeRow(page, 'Groceries')).toContainText('Changed');
      await expect(changeRow(page, 'Gym')).toContainText('Removed');
      await expect(changeRow(page, 'Old streaming')).toContainText('Needs a look');

      const table = monthTable(page);
      const left = table.getByRole('row', { name: /What's left/ });
      await expect(left).toContainText('$445.00');
      await expect(left).toContainText('$970.00');
      // The server's difference, said with a sign and words.
      await expect(left).toContainText('+$525.00 more left');
      await expect(table.getByRole('row', { name: /^Income/ })).toContainText('+$900.00 more');

      const bills = region(page, 'Bills');
      await expect(bills.getByText('Car loan').locator('..').getByText('Added')).toBeVisible();
      // Rent changed in the real plan since: its line says what the Changes list says (#91).
      await expect(bills.getByText('Rent').locator('..').getByText('Needs a look')).toBeVisible();
      await expect(bills.getByText('Gym').locator('..').getByText('Removed')).toBeVisible();
      await expect(
        bills.getByText('Old streaming').locator('..').getByText('Needs a look'),
      ).toBeVisible();
      await expect(region(page, 'Income').getByText('Added')).toBeVisible();
      // One short line for the future-month rule.
      await expect(
        page.getByText('A debt your plan pays off before this month is left out, with its bill.'),
      ).toBeVisible();
      // A change whose real item moved says so, and keeps its value.
      await expect(
        page.getByText('Rent changed in your real plan. The scenario keeps its value.'),
      ).toBeVisible();

      await ui.shot(`planner-comparison-${theme}`);
      expect(await ui.a11y(`comparison, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('offers this month to 24 months ahead and re-reads the month picked', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner/scn-0002');
      const month = monthPicker(page);

      await expect(month.locator('option')).toHaveCount(25);
      await expect(month.locator('option').first()).toHaveText('August 2026');
      await expect(month.locator('option').last()).toHaveText('August 2028');

      await month.selectOption('2026-08');
      await expect
        .poll(() => calls.filter((c) => c.path.endsWith('/comparison')).length)
        .toBeGreaterThan(1);
      // This month carries no note: only a later month does.
      await expect(
        page.getByText('A debt your plan pays off before this month is left out, with its bill.'),
      ).toHaveCount(0);
      await ui.shot(`planner-this-month-${theme}`);
      ui.noErrors();
    });

    test('adds a bill, sending the amount as a string', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner/scn-0001');

      await region(page, 'Bills').getByRole('button', { name: 'Add a bill' }).click();
      await expect(dialog(page)).toContainText("Scenario: your real budget won't change.");
      await dialog(page).getByLabel('Name').fill('Streaming');
      await dialog(page).getByLabel('Amount', { exact: true }).fill('15.99');
      await dialog(page).getByLabel('Day of the month').selectOption('3');
      await ui.shot(`planner-add-bill-${theme}`);
      expect(await ui.a11y(`add bill, ${theme}`)).toBe(0);
      await ui.noOverflow();
      await dialog(page).getByRole('button', { name: 'Save' }).click();
      await expect(dialog(page)).toHaveCount(0);

      const post = calls.find((c) => c.method === 'POST' && c.path.endsWith('/changes'))!;
      expect(post.body).toEqual({
        kind: 'ADD',
        targetType: 'BILL',
        payload: {
          name: 'Streaming',
          expectedAmount: '15.99',
          schedule: { kind: 'MONTHLY', dayOfMonth: 3 },
        },
      });
      await expect(
        region(page, 'Bills').getByText('Streaming').locator('..').getByText('Added'),
      ).toBeVisible();
      await expect(changeRow(page, 'Streaming')).toContainText('Added');
      await expect(changeRow(page, 'Streaming')).toContainText('$15.99');
      ui.noErrors();
    });

    test('changes a bill with only the amount that differs, and says when nothing does', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner/scn-0001');

      await page.getByRole('button', { name: 'Edit Phone' }).click();
      await expect(dialog(page).getByLabel('Name')).toHaveValue('Phone');
      await dialog(page).getByRole('button', { name: 'Save' }).click();
      await expect(dialog(page).getByRole('alert')).toContainText('Change something first.');
      await ui.shot(`planner-edit-nothing-${theme}`);

      await dialog(page).getByLabel('Amount', { exact: true }).fill('140');
      await dialog(page).getByRole('button', { name: 'Save' }).click();
      await expect(dialog(page)).toHaveCount(0);

      const post = calls.find((c) => c.method === 'POST' && c.path.endsWith('/changes'))!;
      expect(post.body).toEqual({
        kind: 'EDIT',
        targetType: 'BILL',
        targetId: 'bil-0003',
        // From the date asked, today unless changed: the real bill's rule (#85).
        payload: { expectedAmount: '140', effectiveFrom: '2026-08-20' },
      });
      await expect(
        region(page, 'Bills').getByText('Phone').locator('..').getByText('Changed'),
      ).toBeVisible();
      await ui.shot(`planner-edit-done-${theme}`);
      ui.noErrors();
    });

    test('removes a bill from the scenario and puts it back', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner/scn-0001');

      await page.getByRole('button', { name: 'Remove Gym from this scenario' }).click();
      const gym = region(page, 'Bills').getByRole('listitem').filter({ hasText: 'Gym' });
      await expect(gym.getByText('Removed')).toBeVisible();
      expect(calls.find((c) => c.method === 'POST' && c.path.endsWith('/changes'))?.body).toEqual({
        kind: 'REMOVE',
        targetType: 'BILL',
        targetId: 'bil-0004',
        payload: {},
      });
      await ui.shot(`planner-removed-${theme}`);

      await gym.getByRole('button', { name: 'Put back' }).click();
      await expect(gym.getByText('Removed')).toHaveCount(0);
      expect(calls.some((c) => c.method === 'DELETE' && c.path.includes('/changes/'))).toBe(true);
      ui.noErrors();
    });

    test('changes the debt plan extra by replacing the change it already has', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner/scn-0001');

      await region(page, 'Debt plan')
        .getByRole('button', { name: 'Edit Extra each month' })
        .click();
      await expect(dialog(page).getByLabel('Extra each month')).toHaveValue('400');
      await dialog(page).getByLabel('Extra each month').fill('500');
      await dialog(page).getByRole('button', { name: 'Save' }).click();
      await expect(dialog(page)).toHaveCount(0);

      const patch = calls.find((c) => c.method === 'PATCH' && c.path.includes('/changes/'))!;
      expect(patch.body).toEqual({ payload: { extraAmount: '500' } });
      await expect(page.getByText('$500.00').first()).toBeVisible();
      await ui.shot(`planner-debt-extra-${theme}`);
      ui.noErrors();
    });

    test('adds an envelope for the month on screen, and income with its own schedule', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner/scn-0001');

      await region(page, 'Envelopes in September 2026')
        .getByRole('button', { name: 'Add an envelope' })
        .click();
      await expect(dialog(page)).toContainText('For September 2026.');
      await dialog(page).getByLabel('Name').fill('Gifts');
      await dialog(page).getByLabel('Amount', { exact: true }).fill('80');
      await dialog(page).getByRole('button', { name: 'Save' }).click();
      await expect(dialog(page)).toHaveCount(0);
      expect(calls.find((c) => c.method === 'POST' && c.path.endsWith('/changes'))?.body).toEqual({
        kind: 'ADD',
        targetType: 'ENVELOPE',
        payload: { name: 'Gifts', month: '2026-09', amount: '80' },
      });

      await region(page, 'Income').getByRole('button', { name: 'Add income' }).click();
      await expect(dialog(page).getByText('When it arrives')).toBeVisible();
      await ui.shot(`planner-add-income-${theme}`);
      expect(await ui.a11y(`add income, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('retires income with a last pay date', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner/scn-0001');

      await page.getByRole('button', { name: 'Remove Salary from this scenario' }).click();
      await expect(dialog(page)).toContainText('Retire income');
      await dialog(page).getByLabel('Last pay date').fill('2026-09-30');
      await ui.shot(`planner-retire-income-${theme}`);
      await dialog(page).getByRole('button', { name: 'Save' }).click();
      await expect(dialog(page)).toHaveCount(0);

      expect(calls.find((c) => c.method === 'POST' && c.path.endsWith('/changes'))?.body).toEqual({
        kind: 'REMOVE',
        targetType: 'INCOME',
        targetId: 'inc-0001',
        payload: { endDate: '2026-09-30' },
      });
      ui.noErrors();
    });

    test('asks before applying, shows real beside new, and sends the real version', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner/scn-0002');

      await page.getByRole('button', { name: 'Apply Rent to my budget' }).click();
      await expect(dialog(page)).toContainText('Change Rent in your real budget.');
      await expect(dialog(page)).toContainText('$1,450.00');
      await expect(dialog(page)).toContainText('$1,500.00');
      await ui.shot(`planner-apply-confirm-${theme}`);
      expect(await ui.a11y(`apply confirm, ${theme}`)).toBe(0);
      await ui.noOverflow();

      // Cancelling writes nothing.
      await dialog(page).getByRole('button', { name: 'Cancel' }).click();
      expect(calls.some((c) => c.path.endsWith('/apply'))).toBe(false);

      await page.getByRole('button', { name: 'Apply Rent to my budget' }).click();
      await dialog(page).getByRole('button', { name: 'Apply', exact: true }).click();

      await expect(page.getByText('Applied. Rent is now $1,500.00 in your budget.')).toBeVisible();
      const post = calls.find((c) => c.method === 'POST' && c.path.endsWith('/apply'))!;
      expect(post.body).toEqual({ targetVersion: 3, today: '2026-08-20' });
      // The change is consumed, and the real column has moved to meet the scenario's.
      await expect(changeRow(page, 'Rent')).toHaveCount(0);
      await ui.shot(`planner-applied-${theme}`);
      expect(await ui.a11y(`applied, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('says a removed bill takes its debt with it, and that applying keeps the debt', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'debt-bill' });
      await open(page, '/planner/scn-0001');

      // The line says so, and only that line.
      const car = page.locator('li.line').filter({ hasText: 'Car payment' });
      await expect(car).toContainText('Removed');
      await expect(car).toContainText("Its debt's minimum goes too, in this scenario only.");
      await expect(page.locator('li.line').filter({ hasText: 'Rent' })).not.toContainText(
        'minimum goes too',
      );
      await ui.shot(`planner-debt-removed-line-${theme}`);
      expect(await ui.a11y(`debt removed line, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await page.getByRole('button', { name: 'Apply Car payment to my budget' }).click();
      await expect(dialog(page)).toContainText(
        "Your real budget still counts Car loan's minimum. Pay it off or archive it there.",
      );
      await ui.shot(`planner-debt-removed-apply-${theme}`);
      expect(await ui.a11y(`debt removed apply, ${theme}`)).toBe(0);
      await ui.noOverflow();
      await dialog(page).getByRole('button', { name: 'Apply', exact: true }).click();
      expect(calls.find((c) => c.method === 'POST' && c.path.endsWith('/apply'))?.body).toEqual({
        targetVersion: 0,
        today: '2026-08-20',
      });
      ui.noErrors();
    });

    test('lists each goal with its monthly set-aside, says a pause, and sends a goal change as strings', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'goals' });
      await open(page, '/planner/scn-0001');

      const goals = region(page, 'Goals');
      await expect(goals).toContainText('A plan only. No money moves into or out of a goal.');
      const japan = goals.getByRole('listitem').filter({ hasText: 'Japan' });
      await expect(japan).toContainText('Changed');
      await expect(japan).toContainText('Real $110.00');
      await expect(japan).toContainText('Scenario $60.00');
      // Roof is paused two months on, so next month it is not yet.
      const roof = goals.getByRole('listitem').filter({ hasText: 'Roof' });
      await expect(roof).toContainText('Scenario $75.00');
      await expect(roof).not.toContainText('Paused from');
      await expect(roof).toContainText('Pauses from October 2026.');
      await expect(changeRow(page, 'Japan')).toContainText('$110.00 → $60.00 from September 2026');
      await expect(changeRow(page, 'Roof')).toContainText('Nothing set aside from October 2026');
      await ui.shot(`planner-goal-lines-${theme}`);
      expect(await ui.a11y(`goal lines, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await monthPicker(page).selectOption('2026-10');
      await expect(roof).toContainText('Scenario $0.00');
      await expect(roof).toContainText('Paused from October 2026.');
      await expect(roof).not.toContainText('Pauses from');
      await ui.shot(`planner-goal-paused-${theme}`);
      expect(await ui.a11y(`goal paused, ${theme}`)).toBe(0);
      await ui.noOverflow();

      // A goal has no Remove: only a month and an amount, and 0 pauses it.
      await expect(goals.getByRole('button', { name: /^Remove/ })).toHaveCount(0);
      await goals.getByRole('button', { name: 'Edit Japan' }).click();
      await expect(
        dialog(page).getByRole('heading', { name: "Change Japan's monthly amount" }),
      ).toBeVisible();
      await expect(dialog(page)).toContainText("Scenario: your real budget won't change.");
      await expect(dialog(page)).toContainText('Enter 0 to pause the goal from that month.');
      await dialog(page).getByLabel('Monthly amount').fill('0');
      await dialog(page).getByLabel('From', { exact: true }).selectOption('2026-11');
      await ui.shot(`planner-goal-dialog-${theme}`);
      expect(await ui.a11y(`goal dialog, ${theme}`)).toBe(0);
      await ui.noOverflow();
      await dialog(page).getByRole('button', { name: 'Save' }).click();
      await expect(dialog(page)).toHaveCount(0);

      const patch = calls.find((c) => c.method === 'PATCH' && c.path.includes('/changes/'))!;
      expect(patch.body).toEqual({ payload: { fromPeriod: '2026-11', monthlyAmount: '0' } });
      await expect(changeRow(page, 'Japan')).toContainText('Nothing set aside from November 2026');
      ui.noErrors();
    });

    test('asks before applying a goal change, and writes the plan step it showed', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'goals' });
      await open(page, '/planner/scn-0001');

      await page.getByRole('button', { name: 'Apply Japan to my budget' }).click();
      await expect(dialog(page)).toContainText("Change Japan's monthly amount from September 2026");
      await expect(dialog(page)).toContainText('$110.00');
      await expect(dialog(page)).toContainText('$60.00');
      await ui.shot(`planner-goal-apply-${theme}`);
      expect(await ui.a11y(`goal apply, ${theme}`)).toBe(0);
      await ui.noOverflow();
      await dialog(page).getByRole('button', { name: 'Apply', exact: true }).click();

      expect(calls.find((c) => c.method === 'POST' && c.path.endsWith('/apply'))?.body).toEqual({
        targetVersion: 2,
        today: '2026-08-20',
      });
      await expect(
        page.getByText('Applied. Japan is now $60.00 a month from September 2026.'),
      ).toBeVisible();
      // The real column moved to meet the scenario's.
      await expect(
        region(page, 'Goals').getByRole('listitem').filter({ hasText: 'Japan' }),
      ).toContainText('Real $60.00');
      ui.noErrors();
    });

    test('re-reads the real item when its version is stale, and asks again', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner/scn-0002');
      await page.route('**/api/scenarios/*/changes/*/apply', (route) =>
        route.fulfill({
          status: 409,
          contentType: 'application/problem+json',
          body: JSON.stringify({ status: 409, code: 'stale-version' }),
        }),
      );

      await page.getByRole('button', { name: 'Apply Rent to my budget' }).click();
      await dialog(page).getByRole('button', { name: 'Apply', exact: true }).click();

      await expect(dialog(page)).toContainText('Your real budget changed. Check the new values.');
      await expect(dialog(page).getByRole('button', { name: 'Apply', exact: true })).toBeEnabled();
      await ui.shot(`planner-apply-stale-${theme}`);
      expect(await ui.a11y(`apply stale, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('says a target that is gone, and does not offer to apply it again', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner/scn-0002');
      // A stale change cannot be applied at all: only removed.
      await expect(
        page.getByRole('button', { name: 'Apply Old streaming to my budget' }),
      ).toHaveCount(0);
      await expect(
        page.getByRole('button', { name: 'Undo change to Old streaming' }).first(),
      ).toBeVisible();

      await page.route('**/api/scenarios/*/changes/*/apply', (route) =>
        route.fulfill({
          status: 422,
          contentType: 'application/problem+json',
          body: JSON.stringify({ status: 422, code: 'scenario-change-not-applicable' }),
        }),
      );
      await page.getByRole('button', { name: 'Apply Rent to my budget' }).click();
      await dialog(page).getByRole('button', { name: 'Apply', exact: true }).click();

      await expect(dialog(page)).toContainText('This is gone from your real budget.');
      await expect(dialog(page).getByRole('button', { name: 'Apply', exact: true })).toBeDisabled();
      await ui.shot(`planner-apply-gone-${theme}`);
      expect(await ui.a11y(`apply gone, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('opens on the month, then the next 12 months, then the changes (#86, #91)', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', planner: 'demo' });
      await page.setViewportSize({ width: 1280, height: 720 });
      await open(page, '/planner/scn-0002');

      const headings = page.getByRole('heading', { level: 2 });
      await expect(headings).toHaveText([
        'New job in March',
        'September 2026',
        'Next 12 months',
        'Changes',
      ]);
      // At 1280 by 720 the month's figures are what is on screen first.
      await expect(sides(page)).toBeInViewport();

      const run = region(page, 'Next 12 months');
      await run.getByText('Show as a table').click();
      await expect(run.getByRole('row')).toHaveCount(13);
      await expect(run.getByRole('row').nth(1)).toContainText('September 2026');
      await expect(run.getByRole('row').nth(12)).toContainText('August 2027');
      await expect(run).toContainText('more left');
      // A chart with its words: each line says where it starts and ends.
      await expect(run.getByRole('img')).toBeVisible();
      await ui.shot(`planner-run-${theme}`);
      await run.scrollIntoViewIfNeeded();
      await ui.shot(`planner-run-table-${theme}`);
      expect(await ui.a11y(`planner run, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('keeps the figures and says when to try again on a 429', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', planner: 'demo' });
      await open(page, '/planner/scn-0002');
      await expect(monthTable(page)).toContainText('$970.00');

      await page.route('**/api/scenarios/*/comparison*', (route) =>
        route.fulfill({
          status: 429,
          contentType: 'application/problem+json',
          headers: { 'Retry-After': '42' },
          body: JSON.stringify({
            status: 429,
            code: 'rate-limited',
            params: { retryAfterSeconds: 42 },
          }),
        }),
      );
      await monthPicker(page).selectOption('2026-10');

      await expect(region(page, 'October 2026').getByRole('alert')).toContainText(
        'Too many attempts. Wait',
      );
      // The last good figures stay on screen, and there is a way to try again.
      await expect(monthTable(page)).toContainText('$970.00');
      await expect(page.getByRole('button', { name: 'Try again' })).toBeVisible();
      await ui.shot(`planner-rate-limited-${theme}`);
      expect(await ui.a11y(`rate limited, ${theme}`)).toBe(0);
      await ui.noOverflow();
    });
  });

  test.describe(`the planner, as a viewer, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
      await mockApi(page, { session: 'viewer', planner: 'demo' });
    });

    test('reads the list with no control that writes', async ({ page, ui }) => {
      await open(page, '/planner');

      await expect(page.getByRole('link', { name: /New job in March/ })).toBeVisible();
      for (const name of ['New scenario', /Rename/, /Duplicate/, /Delete/, /Add a change/]) {
        await expect(page.getByRole('button', { name })).toHaveCount(0);
      }
      await ui.shot(`planner-viewer-list-${theme}`);
      expect(await ui.a11y(`viewer list, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('reads the goal lines and can change none', async ({ page, ui }) => {
      await mockApi(page, { session: 'viewer', planner: 'goals' });
      await open(page, '/planner/scn-0001');

      await expect(region(page, 'Goals')).toContainText('Japan');
      await expect(region(page, 'Goals')).toContainText('Scenario $60.00');
      for (const name of [/^Add/, /^Edit/, /^Remove/, /^Undo/, /^Apply/, /^Rename/]) {
        await expect(page.getByRole('button', { name })).toHaveCount(0);
      }
      await ui.shot(`planner-viewer-goals-${theme}`);
      expect(await ui.a11y(`viewer goals, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('reads every figure and every change, and can change none', async ({ page, ui }) => {
      await open(page, '/planner/scn-0002');

      await expect(monthTable(page)).toContainText('+$525.00 more left');
      await expect(page.getByText('You can look, not change.')).toBeVisible();
      await expect(changeRow(page, 'Rent')).toBeVisible();
      for (const name of [
        /^Add/,
        /^Edit/,
        /^Remove/,
        /^Undo/,
        /^Apply/,
        /^Rename/,
        /^Duplicate/,
        /^Delete/,
        /^Put back/,
      ]) {
        await expect(page.getByRole('button', { name })).toHaveCount(0);
      }
      await ui.shot(`planner-viewer-scenario-${theme}`);
      expect(await ui.a11y(`viewer scenario, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });
  });
}
