import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import { detailPanel, formDialog } from '../../helpers/ledger.js';

/**
 * The refusal for #92, for the guide log-spend-in-an-envelope: deleting an entry whose payment your
 * bank has matched. The refusal is the server's answer, so the spec answers the delete with the same
 * problem the server sends (`envelope-entry-transaction-linked`); the words on screen are the app's own.
 */

test('@doc deleting an envelope entry your bank has matched is refused', async ({ page, doc }) => {
  doc.guide('log-spend-in-an-envelope');
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner' });
  await page.route(/\/api\/envelopes\/[^/]+\/entries\/[^/?]+(\?.*)?$/, (route) => {
    if (route.request().method() !== 'DELETE') return route.fallback();
    return route.fulfill({
      status: 409,
      contentType: 'application/problem+json',
      body: JSON.stringify({
        type: 'https://budgetowl.app/errors/envelope-entry-transaction-linked',
        title: 'envelope-entry-transaction-linked',
        status: 409,
        code: 'envelope-entry-transaction-linked',
        correlationId: 'demo0000000000000000000000000004',
      }),
    });
  });
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  await page.goto('/budget');
  await page.getByRole('button', { name: /^Groceries, / }).click();
  // The second entry: its own Delete, not the envelope's.
  await detailPanel(page)
    .getByRole('listitem')
    .nth(1)
    .getByRole('button', { name: 'Delete', exact: true })
    .click();
  await formDialog(page).getByRole('button', { name: 'Delete' }).click();
  const refusal = page.getByText("This entry is matched to your bank, so it can't be removed here.");
  await expect(refusal.first()).toBeVisible();
  await refusal.first().scrollIntoViewIfNeeded();
  await doc.capture(
    'delete-refused',
    "The message after trying to delete an envelope entry your bank has matched: This entry is matched to your bank, so it can't be removed here.",
    { highlight: refusal.first() },
  );
});
