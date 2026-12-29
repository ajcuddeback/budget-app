import type { Page } from '@playwright/test';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * A bill ends on a date, and the Planner changes a bill from a date: `docs/features/
 * bills-and-income.md`, "A bill ends on a date", and `planner.md`, "Dated bill changes" (#85).
 *
 * What these hold in place, so a later redesign cannot quietly drop it:
 *
 * - **"Ends on" is on the bill form**, and sent only when it changed: an edit that leaves it says
 *   nothing, so it is never dropped. Emptying it removes it.
 * - **An end date before the start is said under the field**, before anything is sent.
 * - **A bill that ends says so on its row** (under the row's More), and once it has ended and has nothing in the month it
 *   moves to Ended bills, with Edit (to move or remove the end) and no Restore: it is not retired.
 * - **The Planner sends a bill amount with the date it applies from**, and an end date on its own.
 *
 * Council tax ends in March 2027, and a swim club ended in June 2026, both through `adjustBills` on
 * the demo household; the default captures never see either.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

async function withEnds(page: Page, session: 'owner' | 'viewer' = 'owner') {
  return mockApi(page, {
    session,
    adjustBills: (bills) => {
      const council = bills.find((bill) => bill.id === 'bil-0004');
      if (council) {
        council.endDate = '2027-03-31';
        council.ended = false;
      }
      if (council) {
        bills.push({
          ...structuredClone(council),
          id: 'bil-0097',
          name: 'Swim club',
          expectedAmount: '38.0000',
          endDate: '2026-06-30',
          ended: true,
          occurrences: [],
        });
      }
    },
  });
}

async function openBills(page: Page): Promise<void> {
  await page.clock.setFixedTime(FROZEN);
  await page.goto('/bills?period=2026-08');
}

const billsRegion = (page: Page) => page.getByRole('region', { name: 'Your bills' });
// Ended and retired bills sit in Not due this month, beside Coming in (0.9.1's even columns).
const notDueRegion = (page: Page) => page.getByRole('region', { name: 'Not due this month' });
const dialog = (page: Page) => page.getByRole('dialog');

/**
 * Council tax's row this month (Redesign A: a row per occurrence). Its facts — the schedule, and
 * "Ends …" — and its Edit are under the row's More, so they are read and pressed there.
 */
const councilRow = (page: Page) =>
  billsRegion(page)
    .getByRole('listitem')
    .filter({ has: page.getByText('Council tax', { exact: true }) })
    .first();

async function openCouncilMore(page: Page) {
  await councilRow(page).locator('summary').filter({ hasText: 'More for Council tax' }).click();
}

async function editCouncil(page: Page) {
  await openCouncilMore(page);
  await councilRow(page).getByRole('button', { name: 'Edit', exact: true }).click();
}

for (const theme of ['light', 'dark'] as const) {
  test.describe(`a bill end date, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
    });

    test('says when a bill ends, and lists an ended one apart, not retired', async ({
      page,
      ui,
    }) => {
      await withEnds(page);
      await openBills(page);

      // "Ends …" is one of the bill's facts under its row's More.
      await openCouncilMore(page);
      await expect(councilRow(page).getByText('Ends Mar 31, 2027')).toBeVisible();
      await expect(notDueRegion(page).getByRole('heading', { name: 'Ended bills' })).toBeVisible();
      const swim = notDueRegion(page).locator('#bill-bil-0097');
      await expect(swim).toContainText('Ended Jun 30, 2026');
      await expect(swim.getByRole('button', { name: /Edit/ })).toBeVisible();
      await expect(swim.getByRole('button', { name: 'Restore' })).toHaveCount(0);

      await swim.scrollIntoViewIfNeeded();
      await ui.shot(`bill-end-ended-list-${theme}`);
      expect(await ui.a11y('the bills list with an ended bill')).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('sets an end date from the form, and says an end before the start', async ({
      page,
      ui,
    }) => {
      const calls = await withEnds(page);
      await openBills(page);
      await editCouncil(page);

      const end = dialog(page).getByLabel('Ends on (optional)');
      await expect(end).toHaveValue('2027-03-31');
      await dialog(page).getByLabel('Starts on (optional)').fill('2027-04-01');
      await expect(dialog(page)).toContainText("A bill can't end before it starts.");
      await dialog(page).getByLabel('Starts on (optional)').fill('');
      await end.fill('2027-06-30');
      await end.scrollIntoViewIfNeeded();
      await ui.shot(`bill-end-form-${theme}`);
      expect(await ui.a11y('the bill form with an end date')).toBe(0);

      await dialog(page).getByRole('button', { name: 'Save' }).click();
      await expect
        .poll(() =>
          calls.some((call) => call.method === 'PATCH' && call.path === '/api/bills/bil-0004'),
        )
        .toBe(true);
      const patch = calls.find(
        (call) => call.method === 'PATCH' && call.path === '/api/bills/bil-0004',
      )!;
      expect(patch.body).toMatchObject({ endDate: '2027-06-30' });
      expect(patch.body).not.toHaveProperty('startDate');
      ui.noErrors();
    });

    test('an edit that leaves the end date sends nothing about it', async ({ page }) => {
      const calls = await withEnds(page);
      await openBills(page);
      await editCouncil(page);
      await dialog(page).getByLabel('Name').fill('Council tax band D');
      await dialog(page).getByRole('button', { name: 'Save' }).click();

      await expect.poll(() => calls.some((call) => call.method === 'PATCH')).toBe(true);
      const patch = calls.find((call) => call.method === 'PATCH')!;
      expect(patch.body).toMatchObject({ name: 'Council tax band D' });
      expect(patch.body).not.toHaveProperty('endDate');
    });

    test('a viewer sees the end and no Edit', async ({ page, ui }) => {
      await withEnds(page, 'viewer');
      await openBills(page);

      const swim = notDueRegion(page).locator('#bill-bil-0097');
      await expect(swim).toContainText('Ended Jun 30, 2026');
      await expect(swim.getByRole('button')).toHaveCount(0);
      await ui.shot(`bill-end-viewer-${theme}`);
      ui.noErrors();
    });
  });

  test.describe(`the planner changes a bill from a date, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
    });

    test('sends the amount with its date, and an end date on its own', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner', planner: 'demo' });
      await page.clock.setFixedTime(FROZEN);
      await page.goto('/planner/scn-0001');

      await page.getByText(/^Every figure for /).click();
      await page.getByRole('button', { name: 'Edit Phone' }).click();
      await dialog(page).getByLabel('Amount', { exact: true }).fill('140');
      await dialog(page).getByLabel('Amount applies from').fill('2027-03-01');
      await dialog(page).getByLabel('Ends on (optional)').fill('2027-06-30');
      await dialog(page).getByLabel('Ends on (optional)').scrollIntoViewIfNeeded();
      await ui.shot(`planner-bill-dated-${theme}`);
      expect(await ui.a11y('the planner bill change with dates')).toBe(0);
      await ui.noOverflow();
      await dialog(page).getByRole('button', { name: 'Save' }).click();
      await expect(dialog(page)).toHaveCount(0);

      const post = calls.find((c) => c.method === 'POST' && c.path.endsWith('/changes'))!;
      expect(post.body).toEqual({
        kind: 'EDIT',
        targetType: 'BILL',
        targetId: 'bil-0003',
        payload: { expectedAmount: '140', effectiveFrom: '2027-03-01', endDate: '2027-06-30' },
      });
      ui.noErrors();
    });
  });
}
