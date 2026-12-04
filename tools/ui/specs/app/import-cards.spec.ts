import type { Page } from '@playwright/test';
import { DEMO_IMPORT_BATCH } from '../../fixtures/demo-data.js';
import {
  DEMO_IMPORT_CARD_RULES,
  DEMO_IMPORT_PREVIEW_QUESTIONS,
} from '../../fixtures/import-cards.js';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Same one or a new one, card payments in a statement, and the card's import rules
 * (`docs/features/file-import.md`, rule 13, #57 #65).
 *
 * The rules a redesign must not drop:
 *
 * - **A likely match shows the row it resembles** and answers Same one / New one / Skip, Skip
 *   chosen. Where the server does not offer Same one, it is not on screen.
 * - **A card question pre-selects the suggestion and never applies it unseen.** With none, the
 *   person picks; a split holds the commit until its parts add up exactly.
 * - **A viewer reads the rules and cannot remove one.**
 */

const OFX_FILE = {
  name: 'checking-aug.qfx',
  mimeType: 'application/octet-stream',
  buffer: Buffer.from('OFXHEADER:100\nDATA:OFXSGML\n<OFX></OFX>\n'),
};

const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

async function previewQuestions(page: Page): Promise<void> {
  await page.route('**/api/imports/preview', (route) =>
    route.fulfill({ status: 200, json: DEMO_IMPORT_PREVIEW_QUESTIONS }),
  );
  await page.goto('/import');
  await page.getByLabel('Account').selectOption({ label: 'Everyday Checking •4417' });
  await page.getByLabel('Statement file').setInputFiles(OFX_FILE);
  await page.getByRole('button', { name: 'Preview the import' }).click();
}

for (const theme of ['light', 'dark'] as const) {
  test.describe(`same one and card payments, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      await page.clock.setFixedTime(DEMO_NOW);
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
      await mockApi(page, { session: 'owner' });
    });

    test('asks about a likely match and a card, and sends the answers', async ({ page, ui }) => {
      await previewQuestions(page);

      const same = page.getByTestId('same-one-3');
      await expect(same).toContainText('Greenfield Market');
      await expect(same.getByRole('radio', { name: 'Skip' })).toBeChecked();
      // The recorded row is itself a statement line: Same one is not on offer.
      const noSame = page.getByTestId('same-one-5');
      await expect(noSame.getByRole('radio', { name: 'Same one' })).toHaveCount(0);
      await expect(noSame.getByRole('radio', { name: 'New one' })).toBeVisible();

      const suggested = page.getByTestId('card-question-11');
      await expect(suggested.getByRole('radio', { name: /Travel Card/ })).toBeChecked();
      await expect(suggested).toContainText('suggested');
      await expect(page.getByTestId('cards-truncated')).toBeVisible();

      // Nothing for row 12 is chosen, so the commit waits.
      const confirm = page.getByRole('button', { name: /^Import \d+ transactions/ });
      await expect(confirm).toBeDisabled();
      await expect(page.getByText('Answer 1 more to import.')).toBeVisible();
      await ui.shot(`import-questions-${theme}`);
      expect(await ui.a11y(`import questions, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await same.getByRole('radio', { name: 'Same one' }).check();
      await expect(same).toContainText('keeps its category and note');
      const split = page.getByTestId('card-question-12');
      await split.getByRole('radio', { name: 'Split across cards' }).check();
      await split.getByLabel('Amount for part 1').fill('100');
      await expect(split).toContainText('Left to assign: $50.00');
      await expect(confirm).toBeDisabled();
      await split.getByLabel('Amount for part 2').fill('50');
      await expect(split).toContainText('The parts add up.');
      await expect(confirm).toBeEnabled();
      await ui.shot(`import-split-${theme}`);
      expect(await ui.a11y(`import split, ${theme}`)).toBe(0);
      await ui.noOverflow();

      let sent: Record<string, unknown> | null = null;
      await page.route('**/api/imports', async (route) => {
        if (route.request().method() !== 'POST') {
          return route.fallback();
        }
        sent = route.request().postDataJSON() as Record<string, unknown>;
        return route.fulfill({
          status: 201,
          json: { ...DEMO_IMPORT_BATCH, adopted: 1, cardPayments: 2 },
        });
      });
      await confirm.click();
      await expect(page.getByTestId('done-adopted')).toContainText(
        "Matched to rows you'd recorded: 1",
      );
      await expect(page.getByTestId('done-cards')).toContainText('Card payments recorded: 2');

      expect(sent).toMatchObject({
        answers: [
          { row: 3, sameOne: 'SAME' },
          { row: 5, sameOne: 'SKIP' },
        ],
        cardPayments: [
          { row: 11, kind: 'CARD', cardAccountId: 'acc-0003' },
          {
            row: 12,
            kind: 'SPLIT',
            parts: [
              { cardAccountId: 'acc-0003', amount: '100' },
              { cardAccountId: 'acc-0006', amount: '50' },
            ],
          },
        ],
      });
      await ui.shot(`import-questions-done-${theme}`);
      ui.noErrors();
    });

    test('says plainly when an undo is blocked', async ({ page, ui }) => {
      await previewQuestions(page);
      await page
        .getByTestId('card-question-12')
        .getByRole('radio', { name: /Not a card/ })
        .check();
      await page.getByRole('button', { name: /^Import \d+ transactions/ }).click();
      await page.route('**/api/imports/*', (route) =>
        route.request().method() === 'DELETE'
          ? route.fulfill({
              status: 409,
              contentType: 'application/problem+json',
              json: { status: 409, code: 'import-undo-blocked', title: 'Blocked' },
            })
          : route.fallback(),
      );
      await page.getByRole('button', { name: 'Undo this import' }).click();
      await page
        .getByRole('dialog', { name: 'Undo this import?' })
        .getByRole('button', { name: 'Undo this import' })
        .click();
      await expect(page.getByTestId('undo-blocked').first()).toContainText(
        "Can't undo this import",
      );
      await ui.shot(`import-undo-blocked-${theme}`);
      expect(await ui.a11y(`undo blocked, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('a card’s import rules are listed and removable', async ({ page, ui }) => {
      let rules: unknown[] = [...DEMO_IMPORT_CARD_RULES];
      await page.route('**/api/accounts/acc-0003/import-card-rules**', (route) => {
        if (route.request().method() === 'DELETE') {
          const id = route.request().url().split('/').pop();
          rules = rules.filter((rule) => (rule as { id: string }).id !== id);
          return route.fulfill({ status: 204 });
        }
        return route.fulfill({
          status: 200,
          json: {
            content: rules,
            page: 0,
            size: 50,
            totalElements: rules.length,
            totalPages: 1,
          },
        });
      });
      await page.goto('/accounts/acc-0003/card');

      const section = page.getByTestId('card-rules');
      await expect(section).toContainText('TRAVEL CARD EPAYMENT');
      await ui.shot(`card-rules-${theme}`);
      expect(await ui.a11y(`card rules, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await section.getByRole('button', { name: /Remove TRAVEL CARD EPAYMENT/ }).click();
      await expect(section).not.toContainText('TRAVEL CARD EPAYMENT');
      await section.getByRole('button', { name: /Remove ONLINE PMT/ }).click();
      await expect(page.getByTestId('card-rules-empty')).toBeVisible();
      await ui.shot(`card-rules-empty-${theme}`);
      ui.noErrors();
    });

    test('a viewer reads the rules and cannot remove one', async ({ page, ui }) => {
      await mockApi(page, { session: 'viewer' });
      await page.route('**/api/accounts/acc-0003/import-card-rules**', (route) =>
        route.fulfill({
          status: 200,
          json: {
            content: DEMO_IMPORT_CARD_RULES,
            page: 0,
            size: 50,
            totalElements: 2,
            totalPages: 1,
          },
        }),
      );
      await page.goto('/accounts/acc-0003/card');
      const section = page.getByTestId('card-rules');
      await expect(section).toContainText('TRAVEL CARD EPAYMENT');
      await expect(section.getByRole('button')).toHaveCount(0);
      await ui.shot(`card-rules-viewer-${theme}`);
      ui.noErrors();
    });
  });
}
