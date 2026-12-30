import type { Page } from '@playwright/test';
import { DEMO_API } from '../../fixtures/demo-data.js';
import { formDialog, openLedger, openRow, panelRow } from '../../helpers/ledger.js';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Money moved to and from an investment (#161, `docs/features/assets.md`, "Money in and out of an
 * investment", ADR-0079). What these hold in place:
 *
 * - **The investment says, in one sentence, what went in, what came out and what it grew by**, as
 *   worked out, and the sentence opens the moves with Undo.
 * - **One button opens one sheet** for Add money and Take money out, which says what happens to
 *   the value before saving.
 * - **A row is filed from its existing edit form**: the Category field offers "Moved to an
 *   investment", so no new control sits on every row.
 * - **A viewer reads the sentence and has nothing that moves money.**
 *
 * Both viewports, light and dark.
 */

const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

const SOFI_ROW = {
  ...(DEMO_API['/api/transactions'] as { content: Record<string, unknown>[] }).content[0],
  id: 'txn-riverbank',
  date: '2026-08-19',
  amount: '-500.00',
  payeeId: null,
  payeeName: 'RIVERBANK INVEST',
  status: 'CLEARED',
};

/** The demo ledger with the monthly transfer to the brokerage first, still needing a category. */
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

for (const theme of ['light', 'dark'] as const) {
  test.describe(`money in and out of an investment, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      await page.clock.setFixedTime(DEMO_NOW);
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
    });

    test('the investment says what went in and what it grew by, and moves money', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', investments: true, moves: 'demo' });
      await page.goto('/assets/ast-0010/holdings');
      await expect(page.getByRole('heading', { name: 'Holdings', level: 1 })).toBeVisible();

      const line = page.getByTestId('growth-line');
      await expect(line).toHaveText(
        'Since Jul 20, 2026 you put in $500.00, took out $100.00, and it grew $312.01 (worked out).',
      );
      await ui.shot(`investment-moves-line-${theme}`);
      await line.click();
      await expect(page.getByText('Added from Everyday Checking')).toBeVisible();
      await expect(page.getByText('Taken out to Everyday Checking')).toBeVisible();
      await ui.shot(`investment-moves-list-${theme}`);
      expect(await ui.a11y(`investment moves, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await page.getByRole('button', { name: 'Add or take out money' }).click();
      const sheet = page.getByRole('dialog', { name: 'Move money: Retirement brokerage' });
      await expect(sheet.getByLabel('Add money')).toBeChecked();
      await expect(sheet.getByTestId('move-value-rule')).toHaveText(
        'Its cash goes up or down by this.',
      );
      await sheet.getByLabel('Amount (USD)').fill('250.00');
      await ui.shot(`investment-move-sheet-${theme}`);
      expect(await ui.a11y(`move money sheet, ${theme}`)).toBe(0);
      await ui.noOverflow();
      await sheet.getByRole('button', { name: 'Add money', exact: true }).click();
      await expect(page.getByText('Added $250.00 from Everyday Checking.')).toBeVisible();
      ui.noErrors();
    });

    test('a row is filed as money moved from its edit form', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner', investments: true, moves: 'demo' });
      await withTheTransfer(page);
      await openLedger(page, '/transactions', { clock: false });
      // "What was it?" in the row's panel opens the edit form on its category.
      const panel = await openRow(page, 'RIVERBANK INVEST');
      await panelRow(panel, 'What was it?').click();

      const dialog = formDialog(page);
      const category = dialog.getByLabel('Category');
      await expect(category.locator('optgroup[label="Moved to an investment"]')).toHaveCount(1);
      await category.selectOption('move:ast-0010');
      await ui.shot(`investment-move-row-${theme}`);
      expect(await ui.a11y(`file a row as money moved, ${theme}`)).toBe(0);
      await dialog.getByRole('button', { name: 'Save' }).click();
      await expect(page.getByText("Saved. It's money moved, not spending or income.")).toBeVisible();
      expect(
        calls.some((call) => call.path === '/api/transactions/txn-riverbank/investment-move'),
      ).toBe(true);
      ui.noErrors();
    });

    test('a viewer reads the sentence and has nothing that moves money', async ({ page, ui }) => {
      await mockApi(page, { session: 'viewer', investments: true, moves: 'demo' });
      await page.goto('/assets/ast-0010/holdings');
      await expect(page.getByTestId('growth-line')).toBeVisible();
      await expect(page.getByRole('button', { name: 'Add or take out money' })).toHaveCount(0);
      await page.getByTestId('growth-line').click();
      await expect(page.getByRole('button', { name: /Undo/ })).toHaveCount(0);
      await ui.shot(`investment-moves-viewer-${theme}`);
      ui.noErrors();
    });
  });
}
