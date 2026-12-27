import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for the 0.8.0 guide match-bills-to-your-bank-statement (#163). Everything renders from
 * the fixtures (`fixtures/bill-matches.ts`, `fixtures/demo-data.ts`, ADR-0013): Phone's statement
 * name, two bills marked paid on their own, and one question about an amount out of range.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
});

test('@doc statement names: the bill form, Home and Needs you', async ({ page, doc }) => {
  doc.guide('match-bills-to-your-bank-statement');
  await mockApi(page, { session: 'owner', billMatches: 'demo' });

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
  const dialog = page.getByRole('dialog', { name: 'Edit bill' });
  const field = dialog.getByLabel('How it shows on your statement');
  await expect(dialog.getByText('Matches 3 recent rows, like METRO MOBILE 0715')).toBeVisible();
  await field.scrollIntoViewIfNeeded();
  await doc.capture(
    'form',
    'Editing the Phone bill: How it shows on your statement says METRO MOBILE, and under it, Matches 3 recent rows, like METRO MOBILE 0715, $121.30, Jul 15, 2026.',
    { highlight: field, step: 2 },
  );

  await dialog.getByText('More options').click();
  await doc.capture(
    'more',
    'More options opened under the statement name: Match when the name Contains this, Only in this account Any account, and Add another name.',
    { focus: dialog.locator('details') },
  );
  await dialog.getByRole('button', { name: 'Cancel' }).click();

  await page.goto('/home');
  const line = page.getByText('Budget Owl matched 2 things from your bank');
  await expect(line).toBeVisible();
  await doc.capture(
    'home-line',
    'Home, with one line under the check-in: Budget Owl matched 2 things from your bank, and Review.',
    { highlight: page.getByRole('link', { name: 'Review' }), step: 1 },
  );

  await page.getByRole('link', { name: 'Review' }).click();
  const review = page.getByRole('region', { name: 'Matched from your bank' });
  await expect(review.getByText('Marked Rent paid')).toBeVisible();
  await doc.capture(
    'review',
    'Matched from your bank on Needs you: Rent, $1,450.00 from Everyday Checking on Aug 3, and Cleaner, $40.00 on Aug 18, each with Undo.',
    { focus: review },
  );

  await page.goto('/check-in');
  const ask = page.getByRole('listitem').filter({ hasText: 'Phone: $184.60 on Aug 19, 2026' });
  await expect(ask).toBeVisible();
  await ask.scrollIntoViewIfNeeded();
  await doc.capture(
    'needs-you',
    'Under Needs you in the check-in: Phone, $184.60 on Aug 19, 2026. Usually $98.00 to $142.00. Is it this bill? With Mark paid and Not this bill.',
    { focus: ask },
  );
});
