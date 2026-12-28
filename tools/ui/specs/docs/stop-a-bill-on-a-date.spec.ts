import type { Page } from '@playwright/test';
import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for stop-a-bill-on-a-date, and the Planner's dated bill change in
 * try-changes-in-the-planner (#85). `adjustBills` ends Council tax in March 2027 and adds a swim
 * club that ended in June 2026; the default captures never see either.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

// Several captures and a dialog each: allow a shared, busy machine its time.
test.setTimeout(120_000);

/** Called inside each test, after `doc` is requested, so it replaces the default mock. */
async function setUp(page: Page): Promise<void> {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, {
    session: 'owner',
    adjustBills: (bills) => {
      const council = bills.find((bill) => bill.id === 'bil-0004');
      if (!council) return;
      council.endDate = '2027-03-31';
      council.ended = false;
      bills.push({
        ...structuredClone(council),
        id: 'bil-0097',
        name: 'Swim club',
        expectedAmount: '38.0000',
        endDate: '2026-06-30',
        ended: true,
        occurrences: [],
      });
    },
  });
  await page.clock.setFixedTime(FROZEN);
  await page.goto('/bills?period=2026-08');
}

const bills = (page: Page) => page.getByRole('region', { name: 'Your bills' });

test('@doc stopping a bill on a date', async ({ page, doc }) => {
  doc.guide('stop-a-bill-on-a-date');
  await setUp(page);

  // Council tax's row this month; its facts and its Edit are under the row's More (Redesign A).
  const council = bills(page)
    .getByRole('listitem')
    .filter({ has: page.getByText('Council tax', { exact: true }) })
    .first();
  const more = council.locator('summary').filter({ hasText: 'More for Council tax' });
  await more.click();
  await council.getByRole('button', { name: 'Edit', exact: true }).click();
  const dialog = page.getByRole('dialog');
  const end = dialog.getByLabel('Ends on (optional)');
  await end.fill('2027-06-30');
  await end.scrollIntoViewIfNeeded();
  await doc.capture(
    'ends-on',
    'The Edit bill window for Council tax, with Ends on set to 30 June 2027 under Starts on.',
    { highlight: end, step: 3 },
  );
  await dialog.getByRole('button', { name: 'Cancel' }).click();

  // The More stays open across the dialog: the end date is one of the bill's facts in it.
  await expect(council.getByText('Ends Mar 31, 2027')).toBeVisible();
  await council.scrollIntoViewIfNeeded();
  await doc.capture(
    'ends-line',
    'Council tax in Your bills with More open, saying Ends Mar 31, 2027 under how often it is due.',
    { highlight: council.getByText('Ends Mar 31, 2027') },
  );

  const ended = bills(page).getByRole('heading', { name: 'Ended bills' });
  await ended.scrollIntoViewIfNeeded();
  await doc.capture(
    'ended-bills',
    'The Ended bills list: Swim club, Ended Jun 30, 2026, with Edit and Delete buttons.',
    { highlight: bills(page).locator('#bill-bil-0097') },
  );
});

test('@doc planner: change a bill from a date', async ({ page, doc }) => {
  doc.guide('try-changes-in-the-planner');
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner', planner: 'demo' });
  await page.clock.setFixedTime(FROZEN);
  await page.goto('/planner/scn-0001');

  await page.locator('summary').filter({ hasText: /^Every figure for / }).click();
  await page.getByRole('button', { name: 'Edit Phone' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Amount', { exact: true }).fill('140');
  await dialog.getByLabel('Amount applies from').fill('2027-03-01');
  await dialog.getByLabel('Ends on (optional)').fill('2027-06-30');
  await dialog.getByLabel('Ends on (optional)').scrollIntoViewIfNeeded();
  await doc.capture(
    'bill-dated',
    'The Change a bill window for Phone in a scenario: Amount 140, Ends on 30 June 2027, and Amount applies from 1 March 2027.',
    { highlight: dialog.getByLabel('Amount applies from') },
  );
});
