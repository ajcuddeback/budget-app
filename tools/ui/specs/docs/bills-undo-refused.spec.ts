import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * The refusal for #92, for the guide mark-a-bill-paid: forgetting a payment that your bank has
 * matched. The refusal is the server's answer, so the spec answers the delete with the same problem
 * the server sends (`bill-payment-transaction-linked`); the words on screen are the app's own.
 */

test('@doc forgetting a payment your bank has matched is refused', async ({ page, doc }) => {
  doc.guide('mark-a-bill-paid');
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner' });
  await page.route(/\/api\/bills\/[^/]+\/occurrences\/[^/]+$/, (route) => {
    if (route.request().method() !== 'DELETE') return route.fallback();
    return route.fulfill({
      status: 409,
      contentType: 'application/problem+json',
      body: JSON.stringify({
        type: 'https://budgetowl.app/errors/bill-payment-transaction-linked',
        title: 'bill-payment-transaction-linked',
        status: 409,
        code: 'bill-payment-transaction-linked',
        correlationId: 'demo0000000000000000000000000004',
      }),
    });
  });
  await page.goto('/bills');
  // The first Cleaner week, paid: the last Cleaner row under Paid, which lists the latest first
  // and shows three until Show all (Redesign A). Forget is under the row's More.
  const paid = page.getByRole('region', { name: 'Paid', exact: true });
  await expect(paid).toBeVisible();
  const showAll = paid.getByRole('button', { name: /^Show all/ });
  if (await showAll.isVisible()) await showAll.click();
  const first = paid
    .getByRole('listitem')
    .filter({ has: page.getByText('Cleaner', { exact: true }) })
    .last();
  await first.locator('summary').filter({ hasText: 'More for Cleaner' }).click();
  await first.getByRole('button', { name: 'Forget' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Forget' }).click();
  const refusal = page.getByText("This payment is matched to your bank, so it can't be undone here.");
  await expect(refusal.first()).toBeVisible();
  await doc.capture(
    'forget-refused',
    "The message after trying to forget a payment your bank has matched: This payment is matched to your bank, so it can't be undone here.",
    { highlight: refusal.first() },
  );
});
