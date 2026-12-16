import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screen for the guide mark-a-bill-paid: a bill that pays a debt asks before it marks paid, with
 * the box "Also record this against Car loan" ticked. The Car payment bill is the demo's
 * debt-linked bill.
 */

test('@doc mark paid on a bill that pays a debt shows the debt box', async ({ page, doc }) => {
  doc.guide('mark-a-bill-paid');
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner' });
  await page.goto('/bills');

  await page
    .getByRole('region', { name: 'Your bills' })
    .getByRole('listitem')
    .filter({ hasText: 'Car payment' })
    .first()
    .getByRole('button', { name: /Mark paid/ })
    .first()
    .click();
  const dialog = page.getByRole('dialog');
  await expect(dialog).toContainText('Mark Car payment paid');
  await dialog.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
  const box = dialog.getByLabel('Also record this against Car loan');
  await expect(box).toBeChecked();
  await doc.capture(
    'debt-box',
    'The Mark Car payment paid window with Everyday Checking chosen in Paid from, and the box Also record this against Car loan ticked.',
    { focus: dialog, highlight: box },
  );
});
