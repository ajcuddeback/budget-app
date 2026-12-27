import type { Page } from '@playwright/test';
import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for change-a-bill-or-debt-from-a-date. The mock's `scheduledTerms` option gives the
 * Phone bill one past amount change and the answered mortgage an escrow rise from January 2027.
 */

/**
 * Called inside each test, after `doc` is requested: the `doc` fixture installs the default mock
 * when it starts, and a mock installed in a beforeEach would run first and be overridden by it.
 */
async function setUp(page: Page): Promise<void> {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner', scheduledTerms: true });
}

async function openPhoneEdit(page: Page): Promise<void> {
  await page.goto('/bills?period=2026-08');
  // Paid shows the latest three until Show all, and Edit is under the row's More (Redesign A).
  await expect(page.getByRole('region', { name: 'Paid', exact: true })).toBeVisible();
  const showAll = page.getByRole('button', { name: /^Show all/ });
  if (await showAll.isVisible()) await showAll.click();
  const phone = page
    .getByRole('region', { name: 'Your bills' })
    .getByRole('listitem')
    .filter({ has: page.getByText('Phone', { exact: true }) })
    .first();
  await phone.locator('summary').filter({ hasText: 'More for Phone' }).click();
  await phone.getByRole('button', { name: 'Edit', exact: true }).click();
}

const scrollDialogToEnd = (page: Page) =>
  page.getByRole('dialog').evaluate((d) => d.scrollTo(0, d.scrollHeight));

async function serveMortgagePayments(page: Page): Promise<void> {
  await page.route('**/api/debts/deb-9003/payments*', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 }),
    }),
  );
}

test('@doc changing a bill from a date', async ({ page, doc }) => {
  doc.guide('change-a-bill-or-debt-from-a-date');
  await setUp(page);
  await openPhoneEdit(page);
  const dialog = page.getByRole('dialog');

  await dialog.getByLabel('Amount', { exact: true }).fill('130');
  await expect(dialog.getByLabel('From when?')).toBeVisible();
  await dialog.getByLabel('From when?').fill('2026-09-01');
  await scrollDialogToEnd(page);
  await doc.capture(
    'bill-from-when',
    'The Edit bill window after the amount was changed to 130: a From when? date box has appeared, set to 1 September 2026.',
    { highlight: dialog.getByLabel('From when?'), step: 2 },
  );

  await dialog.getByLabel('Amount', { exact: true }).fill('120');
  await scrollDialogToEnd(page);
  await doc.capture(
    'bill-amount-history',
    'The foot of the Edit bill window: Amount history lists a change from Jul 1, 2026 ($110.00 to $120.00) with a Remove button, and the start below it.',
    { highlight: dialog.getByRole('list', { name: 'Amount history' }), step: 1 },
  );
});

test('@doc a debt whose terms change over time', async ({ page, doc }) => {
  doc.guide('change-a-bill-or-debt-from-a-date');
  await setUp(page);
  await serveMortgagePayments(page);
  await page.goto('/debt-plan/deb-9003?tab=terms');
  await expect(page.locator('main')).toContainText('Changes from January 2027');
  await expect(
    page.getByRole('region', { name: 'Changes over time' }).getByRole('listitem'),
  ).toHaveCount(2);
  await doc.capture(
    'debt-changes-over-time',
    'The Terms tab of the Mortgage: Changes over time lists an escrow change from January 2027 with a Remove button, and the start below it.',
    { highlight: page.getByRole('region', { name: 'Changes over time' }), step: 1 },
  );

  await page.getByRole('button', { name: 'Edit terms' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Escrow, each payment').fill('700');
  await dialog.getByLabel('From which month?').fill('2027-02');
  await scrollDialogToEnd(page);
  await doc.capture(
    'debt-from-which-month',
    'The Edit terms window after the escrow was changed to 700: a From which month? box has appeared, set to February 2027.',
    { highlight: dialog.getByLabel('From which month?'), step: 2 },
  );
});
