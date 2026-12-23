import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import { mockBank } from '../../helpers/mock-bank.js';

/**
 * Screens for the record-cash-back guide (#148). Renders against the demo fixtures (ADR-0013);
 * `cashBack: 'demo'` makes the Travel Card's cash back stateful, so a recorded credit shows on the
 * page. Runs on the frozen demo day, 20 August 2026.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
});

test('@doc record cash back', async ({ page, doc }) => {
  doc.guide('record-cash-back');
  await mockApi(page, { session: 'owner', cashBack: 'demo' });
  await page.goto('/accounts/acc-0003/card');
  const section = page.getByRole('region', { name: 'Cash back' });
  await expect(section.getByText('Earned in 2026')).toBeVisible();
  await section.scrollIntoViewIfNeeded();
  await doc.capture(
    'section',
    "The Travel Card's Cash back section: $74.68 earned in 2026, $131.20 in 2025, a 1.5% reward rate, about $1.55 estimated this month, and two cash backs with Undo.",
    { highlight: section.getByRole('button', { name: 'Record cash back' }), step: 2 },
  );

  await section.getByRole('button', { name: 'Record cash back' }).click();
  const dialog = page.getByRole('dialog', { name: 'Record cash back on Travel Card' });
  await dialog.getByLabel('Amount').fill('12.40');
  await doc.capture(
    'statement-credit',
    'The Record cash back on Travel Card window with 12.40 typed and Statement credit on this card chosen.',
    { highlight: dialog.getByLabel('Statement credit on this card'), step: 4 },
  );

  await dialog.getByLabel('Deposit into an account').check();
  await dialog.getByLabel('Paid into').selectOption({ label: 'Everyday Checking' });
  await doc.capture(
    'deposit',
    'The same window with Deposit into an account chosen and Everyday Checking picked under Paid into.',
    { highlight: dialog.getByLabel('Paid into'), step: 4 },
  );

  await dialog.getByLabel('Statement credit on this card').check();
  await dialog.getByRole('button', { name: 'Record cash back' }).click();
  await expect(section.getByText('Cash back of $12.40 recorded.')).toBeVisible();
  await section.scrollIntoViewIfNeeded();
  await doc.capture(
    'recorded',
    'The Cash back section after recording: Cash back of $12.40 recorded, $87.08 earned in 2026, and the new statement credit at the top of the list.',
  );
});

test('@doc use the bank row for cash back', async ({ page, doc }) => {
  doc.guide('record-cash-back');
  await mockApi(page, { session: 'owner', cashBack: 'demo' });
  await mockBank(page);
  await page.goto('/accounts/acc-0003/card');
  await page
    .getByRole('region', { name: 'Cash back' })
    .getByRole('button', { name: 'Record cash back' })
    .click();
  const dialog = page.getByRole('dialog', { name: 'Record cash back on Travel Card' });
  await dialog.getByLabel('Amount').fill('50');
  await dialog.getByLabel('Deposit into an account').check();
  await dialog.getByLabel('Paid into').selectOption({ label: 'Everyday Checking' });
  const offer = dialog.locator('app-bank-row-offer');
  await expect(offer).toContainText('from the bank on');
  await expect(offer.getByRole('radio').first()).toBeChecked();
  await offer.locator('fieldset').last().scrollIntoViewIfNeeded();
  await doc.capture(
    'bank-row',
    "The window offering Use the bank's row: $50.00 from the bank on Aug 19, 2026, chosen, or Record a new one.",
    { highlight: offer.locator('fieldset') },
  );
});

test('@doc set a reward rate', async ({ page, doc }) => {
  doc.guide('record-cash-back');
  await mockApi(page, { session: 'owner', cashBack: 'demo' });
  await page.goto('/accounts/acc-0003/card');
  await page
    .getByRole('region', { name: 'Cash back' })
    .getByRole('button', { name: 'Change reward rate' })
    .click();
  const dialog = page.getByRole('dialog', { name: 'Reward rate for Travel Card' });
  await expect(dialog.getByLabel('Cash back rate (%)')).toHaveValue('1.5');
  await doc.capture(
    'rate',
    'The Reward rate for Travel Card window, with 1.5 in Cash back rate (%).',
  );
});

test('@doc cash back in insights', async ({ page, doc }) => {
  doc.guide('record-cash-back');
  await mockApi(page, { session: 'owner', cashBack: 'demo' });
  await page.goto('/insights');
  const section = page.getByRole('region', { name: 'Cash back' });
  await expect(section.getByText('Earned in 2026')).toBeVisible();
  await section.scrollIntoViewIfNeeded();
  await doc.capture(
    'insights',
    'The Cash back card on Insights: $74.68 earned in 2026, $131.20 in 2025, and the Travel Card listed.',
    { highlight: section },
  );
});
