import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * More screens for the guide sell-an-asset-or-part-of-a-holding (#103, #92): selling everything, the
 * Sold list on the Metals tab, and the refusal when your bank has matched the deposit. The refusal
 * is the server's answer, so the spec answers the undo with the same problem the server sends
 * (`asset-sale-settled`); the words on screen are the app's own.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 900 });
});

test('@doc sell everything, and the Sold list', async ({ page, doc }) => {
  doc.guide('sell-an-asset-or-part-of-a-holding');
  await mockApi(page, { session: 'owner' });
  await page.goto('/assets/ast-0003/entries');
  await page.getByRole('button', { name: 'Sell', exact: true }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel(/What you got/).fill('700');
  await dialog.getByLabel('Into').selectOption({ label: 'Everyday Checking' });
  await dialog.getByRole('button', { name: 'Sell', exact: true }).click();
  await expect(page.getByTestId('holding-now')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Sell', exact: true })).toHaveCount(0);
  await doc.capture(
    'sold-all',
    'The Buy and sell page after selling all of it: nothing held, no Sell button, the note that you have sold all of this, and the sale in the History.',
    { fullPage: true },
  );
});

test('@doc the Sold list on the Metals tab', async ({ page, doc }) => {
  doc.guide('sell-an-asset-or-part-of-a-holding');
  await mockApi(page, { session: 'owner', withHome: true, withSold: true });
  await page.goto('/assets');
  const sold = page.locator('section[aria-labelledby="assets-sold-PRECIOUS_METAL"]');
  await expect(sold).toContainText('Platinum coins');
  await sold.scrollIntoViewIfNeeded();
  await doc.capture(
    'sold-list',
    'The Sold list at the foot of the Metals tab: the platinum coins, whose name opens their Buy and sell page.',
    { focus: sold },
  );
});

test('@doc a sale your bank has matched cannot be undone', async ({ page, doc }) => {
  doc.guide('sell-an-asset-or-part-of-a-holding');
  await mockApi(page, { session: 'owner' });
  await page.route(/\/api\/assets\/ast-0003\/[a-z-]*entries\/[^/?]+(\?.*)?$/, (route) => {
    if (route.request().method() !== 'DELETE') return route.fallback();
    return route.fulfill({
      status: 409,
      contentType: 'application/problem+json',
      body: JSON.stringify({
        type: 'https://budgetowl.app/errors/asset-sale-settled',
        title: 'asset-sale-settled',
        status: 409,
        code: 'asset-sale-settled',
        correlationId: 'demo0000000000000000000000000004',
      }),
    });
  });
  await page.goto('/assets/ast-0003/entries');
  await page.getByRole('button', { name: 'Sell', exact: true }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('How much to sell').fill('5');
  await dialog.getByLabel(/What you got/).fill('150');
  await dialog.getByLabel('Into').selectOption({ label: 'Everyday Checking' });
  await dialog.getByRole('button', { name: 'Sell', exact: true }).click();
  await page.getByRole('button', { name: /^Undo sale\s+Sold 5/ }).click();
  await page
    .getByRole('dialog', { name: 'Undo this sale?' })
    .getByRole('button', { name: 'Undo sale' })
    .click();
  const refusal = page.getByText("The deposit is matched to your bank, so it can't be undone here.");
  await expect(refusal).toBeVisible();
  await doc.capture(
    'undo-refused',
    "The message after trying to undo a sale whose deposit your bank has matched: The deposit is matched to your bank, so it can't be undone here.",
    { highlight: refusal },
  );
});
