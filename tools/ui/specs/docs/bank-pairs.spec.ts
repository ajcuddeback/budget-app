import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import { mockBank } from '../../helpers/mock-bank.js';
import { DEMO_TRANSACTIONS } from '../../fixtures/demo-data.js';
import type { Page } from '@playwright/test';

/**
 * Screens for "How card payments and transfers are matched" (ADR-0082). The bank and every figure
 * are invented (`helpers/mock-bank.ts`, ADR-0013). Runs on the frozen demo day, 20 August 2026.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
});

async function stage(page: Page) {
  await mockApi(page, { session: 'owner' });
  await mockBank(page, { pairs: true });
}

test('@doc bank pairs', async ({ page, doc }) => {
  doc.guide('how-card-payments-and-transfers-are-matched');
  await stage(page);
  await page.goto('/');
  await expect(page.getByText('Nightjar Budget matched 1 thing from your bank')).toBeVisible();
  await doc.capture('home', 'Home, with the line Nightjar Budget matched 1 thing from your bank.', {
    highlight: page.getByRole('link', { name: 'Review' }),
    step: 1,
  });

  await page.getByRole('link', { name: 'Review' }).click();
  await expect(page.getByText('Matched from your bank')).toBeVisible();
  await doc.capture(
    'review',
    'Needs you, listing the $500.00 card payment from Everyday Checking with Undo.',
    { highlight: page.getByRole('button', { name: 'Undo' }), step: 2 },
  );

  await page.getByRole('button', { name: 'Choose the account' }).click();
  await doc.capture(
    'choose',
    'Which account paid this?, with Emergency Fund and Everyday Checking to choose from.',
    { highlight: page.getByRole('button', { name: /Emergency Fund ·/ }), step: 2 },
  );

  await doc.capture(
    'outside',
    "Paid from an account Nightjar Budget doesn't track?, with Yes, mark it and No.",
    { highlight: page.getByRole('button', { name: 'Yes, mark it' }), step: 1 },
  );
});

test('@doc bank pairs waiting', async ({ page, doc }) => {
  doc.guide('how-card-payments-and-transfers-are-matched');
  await stage(page);
  await page.route('**/api/transactions?*', (route) =>
    route.fulfill({
      json: {
        content: [
          {
            ...DEMO_TRANSACTIONS[0],
            id: 'txn-9331',
            accountId: 'acc-0003',
            accountName: 'Travel Card',
            date: '2026-08-19',
            amount: '40.00',
            payeeName: 'PAYMENT THANK YOU',
            status: 'CLEARED',
            synced: true,
          },
          ...DEMO_TRANSACTIONS.slice(0, 3),
        ],
        pageTotal: '0.00',
        pageTotalCurrency: 'USD',
        page: 0,
        size: 50,
        totalElements: 4,
        totalPages: 1,
      },
    }),
  );
  await page.goto('/transactions');
  await expect(page.getByText('Card payment · waiting for your bank account')).toBeVisible();
  await doc.capture(
    'waiting',
    'A Travel Card payment in Transactions, marked Card payment · waiting for your bank account.',
    { highlight: page.getByText('Card payment · waiting for your bank account') },
  );
});
