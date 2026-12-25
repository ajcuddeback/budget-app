import type { Page } from '@playwright/test';
import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for the #96 guides: split-a-transaction-across-categories and tag-your-transactions,
 * plus the Tag choice on Insights (see-where-your-money-went).
 *
 * Everything renders from tools/ui/fixtures/demo-data.ts (ADR-0013). Metro Power ($128.30, Aug 15)
 * is the demo's split row; the Travel Card's two rows carry the demo's tags.
 */

const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

const row = (page: Page, payee: string) => page.locator('.ledger-row').filter({ hasText: payee });

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner' });
});

test('@doc splitting a transaction across categories', async ({ page, doc }) => {
  doc.guide('split-a-transaction-across-categories');

  await page.goto('/transactions');
  await expect(page.getByRole('heading', { name: 'Transactions', level: 1 })).toBeVisible();
  await doc.capture(
    'ledger-row',
    'The Metro Power transaction in the list, -$128.30 on Aug 15, 2026, with a Split label and then Utilities, Transport where its category would be.',
    { focus: row(page, 'Metro Power') },
  );

  await page.getByRole('button', { name: 'Record a transaction' }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.getByRole('heading', { name: 'Record a transaction' })).toBeVisible();
  await dialog.getByLabel('Amount', { exact: true }).fill('42.50');
  await dialog.getByLabel('Who it was with').fill('Greenfield Market');
  await doc.capture(
    'split-button',
    'The Record a transaction window with 42.50 entered, and the Split button beside Category circled.',
    { highlight: dialog.getByRole('button', { name: 'Split', exact: true }), step: 2 },
  );

  await dialog.getByRole('button', { name: 'Split', exact: true }).click();
  await expect(dialog.getByLabel('Amount 1')).toBeVisible();
  await doc.capture(
    'lines',
    'Split across categories: two empty lines, each with an amount and a category, and Left to split showing the whole $42.50.',
    { step: 3 },
  );

  await dialog.getByLabel('Amount 1').fill('30');
  await dialog.getByLabel('Category 1').selectOption({ label: 'Groceries' });
  await expect(dialog.getByText('Left to split')).toBeVisible();
  await doc.capture(
    'left-to-split',
    'The first line filled in as 30 for Groceries, Left to split showing $12.50, and Save greyed out.',
    { highlight: dialog.getByText('Left to split'), step: 4 },
  );

  await dialog.getByLabel('Amount 2').fill('12.50');
  await dialog.getByLabel('Category 2').selectOption({ label: 'Eating Out' });
  await expect(dialog.getByText('Adds up')).toBeVisible();
  await doc.capture(
    'adds-up',
    'Both lines filled in, 30 for Groceries and 12.50 for Eating Out, the figure now reading Adds up, and Save ready to select.',
    { highlight: dialog.getByText('Adds up'), step: 6 },
  );

  // Spending put in an envelope can't be split: choosing one takes the Split button away.
  await dialog.getByRole('button', { name: "Don't split" }).click();
  await dialog.getByLabel('Date').fill('2026-08-20');
  await dialog.getByLabel('Envelope').selectOption({ label: 'Groceries' });
  await expect(dialog.getByRole('button', { name: 'Split', exact: true })).toHaveCount(0);
  await dialog.getByLabel('Category', { exact: true }).evaluate((el) => el.scrollIntoView({ block: 'center' }));
  await doc.capture(
    'envelope',
    'The Category list with no Split button beside it, because Groceries is chosen under Envelope.',
    { highlight: dialog.getByLabel('Envelope'), step: 1 },
  );
  await dialog.getByRole('button', { name: 'Cancel' }).click();

  await row(page, 'Metro Power').getByRole('button', { name: 'Edit' }).click();
  await expect(page.getByRole('dialog').getByLabel('Amount 1')).toHaveValue('98.3');
  await doc.capture(
    'edit',
    'Editing Metro Power: its two lines, 98.3 for Bills → Utilities and 30 for Transport, adding up, with Add a line and Don\'t split below them.',
    { highlight: page.getByRole('dialog').getByRole('button', { name: "Don't split" }), step: 1 },
  );
});

test('@doc tagging transactions, and finding them again', async ({ page, doc }) => {
  test.setTimeout(90_000);
  doc.guide('tag-your-transactions');

  await page.goto('/transactions');
  await page.getByRole('button', { name: 'Record a transaction' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Amount', { exact: true }).fill('24.00');
  await dialog.getByLabel('Who it was with').fill('City Transit');
  const tags = dialog.getByLabel('Tags', { exact: true });
  await tags.fill('vacation-2027');
  await tags.press('Enter');
  await expect(dialog.getByRole('button', { name: 'Remove tag vacation-2027' })).toBeVisible();
  await tags.fill('reimb');
  await doc.capture(
    'field',
    'The Tags box in the Record a transaction window: vacation-2027 already added as a chip, and "reimb" being typed for the next one.',
    { highlight: tags, step: 3 },
  );

  // The message the guide quotes, held on screen rather than taken from the strings file.
  for (let n = 2; n <= 10; n++) {
    await tags.fill(`t${n}`);
    await tags.press('Enter');
  }
  await tags.fill('one-too-many');
  await tags.press('Enter');
  await expect(dialog.getByText('Up to 10 tags on a transaction.')).toBeVisible();
  await dialog.getByRole('button', { name: 'Cancel' }).click();

  await doc.capture(
    'ledger-rows',
    'The City Transit transaction in the list, -$62.00 on the Travel Card, with its two tags, reimbursable and vacation-2027, beside its name.',
    { focus: row(page, 'City Transit') },
  );

  await page.getByLabel('Tag', { exact: true }).selectOption({ label: 'vacation-2027' });
  await expect(page.getByText('Tagged vacation-2027, all pages:')).toBeVisible();
  await doc.capture(
    'filter',
    'The Transactions list narrowed to the two transactions tagged vacation-2027, with the total for that tag across all pages: -$103.20.',
    { fullPage: true, highlight: page.getByLabel('Tag', { exact: true }), step: 2 },
  );
});

test('@doc managing tags on the Categories page', async ({ page, doc }) => {
  doc.guide('tag-your-transactions');

  await page.goto('/categories');
  const tags = page.getByRole('region', { name: 'Tags' });
  await expect(tags.getByText('vacation-2027')).toBeVisible();
  await tags.scrollIntoViewIfNeeded();
  await doc.capture(
    'section',
    'The Tags section of the Categories page: reimbursable on 1 transaction and vacation-2027 on 2, each with Rename, Merge into and Delete.',
    { focus: tags },
  );

  await tags.getByRole('button', { name: 'Rename vacation-2027' }).click();
  await expect(page.getByRole('dialog')).toBeVisible();
  await doc.capture('rename', 'The Rename vacation-2027 window, with the tag\'s name in the Name box.', {
    step: 2,
  });
  await page.keyboard.press('Escape');

  await tags.getByRole('button', { name: 'Merge reimbursable into another tag' }).click();
  await expect(page.getByRole('dialog')).toBeVisible();
  await doc.capture(
    'merge',
    'The Merge reimbursable into window, with vacation-2027 chosen under Into and a line saying what merging does.',
    { step: 2 },
  );
  await page.keyboard.press('Escape');

  await tags.getByRole('button', { name: 'Delete reimbursable' }).click();
  await expect(page.getByRole('dialog').getByText('No money moves.')).toBeVisible();
  await doc.capture(
    'delete',
    'The confirmation for deleting the tag reimbursable, saying it comes off 1 transaction and no money moves.',
    { step: 2 },
  );
});

test('@doc a viewer sees tags but cannot change them', async ({ page, doc }) => {
  doc.guide('tag-your-transactions');
  await page.unrouteAll({ behavior: 'ignoreErrors' });
  await mockApi(page, { session: 'viewer' });

  await page.goto('/categories');
  const tags = page.getByRole('region', { name: 'Tags' });
  await expect(tags.getByText('vacation-2027')).toBeVisible();
  await expect(tags.getByRole('button')).toHaveCount(0);
  await doc.capture(
    'viewer',
    'The Tags section as a viewer sees it: the two tags and how many transactions each is on, with no buttons.',
    { focus: tags },
  );
});

test('@doc the Tag choice on Insights', async ({ page, doc }) => {
  doc.guide('see-where-your-money-went');
  await page.clock.setFixedTime(DEMO_NOW);
  await page.goto('/insights');
  await expect(page.getByRole('heading', { name: 'Insights', level: 1 })).toBeVisible();

  await doc.capture(
    'tag',
    'The Tag list above the two Insights cards, set to All transactions.',
    { highlight: page.getByLabel('Tag', { exact: true }), step: 1 },
  );
});
