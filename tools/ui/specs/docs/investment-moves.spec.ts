import type { Page } from '@playwright/test';
import { DEMO_API } from '../../fixtures/demo-data.js';
import { expect, test } from '../../helpers/doc-capture.js';
import { formDialog, openLedger, openRow, panelRow } from '../../helpers/ledger.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for the move-money-to-and-from-an-investment guide (#161). Renders against the demo
 * fixtures (ADR-0013); `moves: 'demo'` makes the brokerage's moves stateful, and the ledger gets the
 * month's transfer to the brokerage first, still needing a category. The frozen demo day, 20 August
 * 2026.
 */

const SOFI_ROW = {
  ...(DEMO_API['/api/transactions'] as { content: Record<string, unknown>[] }).content[0],
  id: 'txn-riverbank',
  date: '2026-08-19',
  amount: '-500.00',
  payeeId: null,
  payeeName: 'RIVERBANK INVEST',
  status: 'CLEARED',
};

async function withTheTransfer(page: Page) {
  const ledger = DEMO_API['/api/transactions'] as { content: unknown[]; totalElements: number };
  await page.route('**/api/transactions?**', async (route) => {
    if (route.request().method() !== 'GET') {
      return route.fallback();
    }
    return route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        ...ledger,
        content: [SOFI_ROW, ...ledger.content],
        totalElements: ledger.totalElements + 1,
      }),
    });
  });
}

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
});

test('@doc file a row as money moved to an investment', async ({ page, doc }) => {
  doc.guide('move-money-to-and-from-an-investment');
  await mockApi(page, { session: 'owner', investments: true, moves: 'demo' });
  await withTheTransfer(page);
  await openLedger(page, '/transactions', { clock: false });
  const panel = await openRow(page, /^RIVERBANK INVEST/);
  const whatWasIt = panelRow(panel, 'What was it?');
  await doc.capture(
    'row',
    'RIVERBANK INVEST, −$500.00 from Everyday Checking, open beside the list, with What was it? circled.',
    { highlight: whatWasIt, step: 1 },
  );

  await whatWasIt.click();
  const dialog = formDialog(page);
  await dialog.getByLabel('Category').selectOption('move:ast-0010');
  await doc.capture(
    'category',
    'The edit window with Retirement brokerage chosen in Category.',
    { highlight: dialog.getByLabel('Category'), step: 2 },
  );
});

test('@doc add money from the investment', async ({ page, doc }) => {
  doc.guide('move-money-to-and-from-an-investment');
  await mockApi(page, { session: 'owner', investments: true, moves: 'demo' });
  await page.goto('/assets/ast-0010/holdings');
  const button = page.getByRole('button', { name: 'Add or take out money' });
  await expect(button).toBeVisible();
  await doc.capture(
    'investment',
    'The Retirement brokerage page: its value, the sentence about money put in and taken out and how much it grew, and the Add or take out money button.',
    { highlight: button, step: 1 },
  );

  await button.click();
  const sheet = page.getByRole('dialog', { name: 'Move money: Retirement brokerage' });
  await sheet.getByLabel('Amount (USD)').fill('250.00');
  await doc.capture(
    'sheet',
    'The Move money window with Add money chosen, From Everyday Checking, 250.00 typed, and the note Its cash goes up or down by this.',
    { highlight: sheet.getByLabel('Amount (USD)'), step: 3 },
  );

  await sheet.getByRole('button', { name: 'Add money', exact: true }).click();
  await expect(page.getByText('Added $250.00 from Everyday Checking.')).toBeVisible();
  await expect(page.getByTestId('growth-line')).toContainText('you put in $750.00');
  await page.getByTestId('growth-line').click();
  await doc.capture(
    'moves',
    'The page after saving: the sentence now says $750.00 put in, and the list of money moved starts with the new $250.00 from Everyday Checking, each with Undo.',
    { highlight: page.getByTestId('moves') },
  );
});
