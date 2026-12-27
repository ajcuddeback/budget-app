import type { Page } from '@playwright/test';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * A card payment toward a planned extra (#172, `docs/features/debt-plan.md`, "A card payment
 * toward a planned extra"), the web half. What these hold in place:
 *
 * - **Pay a card offers one switch**, *Counts toward {Month}'s planned extra*, only for a card whose
 *   debt has one open that month; off by default, with the part pre-filled once it is on.
 * - **Needs you asks one question** about a card payment that landed by itself, in the same list
 *   as the bills', with *Yes, count it* and *No*.
 * - **The card's page says what a payment counts**, that it is a planning figure, and offers *Stop
 *   counting this* beside Undo.
 *
 * Everything runs on the frozen demo day, 20 August 2026, on shape fixtures
 * (`fixtures/card-extras.ts`); nothing here pins the application's arithmetic.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

const DEMO = {
  session: 'owner',
  payACard: 'demo',
  plannedExtras: 'demo',
  billMatches: 'demo',
  cardExtras: 'demo',
} as const;

async function open(page: Page, path: string, theme: 'light' | 'dark'): Promise<void> {
  await page.clock.setFixedTime(FROZEN);
  if (theme === 'dark') {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  }
  await page.goto(path);
}

for (const theme of ['light', 'dark'] as const) {
  test.describe(`card extra, ${theme}`, () => {
    test('Pay a card offers the planned extra, off until it is ticked', async ({ page, ui }) => {
      await mockApi(page, DEMO);
      await open(page, '/transactions', theme);

      await page.getByRole('button', { name: 'Pay a card' }).click();
      const dialog = page.getByRole('dialog');
      const toggle = dialog.getByLabel("Counts toward August 2026's planned extra");
      await expect(toggle).not.toBeChecked();
      await expect(dialog).toContainText('$300.00 of the $500.00 planned is unpaid.');
      await toggle.check();
      await expect(dialog.getByLabel('How much of this payment counts toward it')).toHaveValue(
        '300',
      );
      await toggle.scrollIntoViewIfNeeded();
      await ui.shot(`card-extra-pay-a-card-${theme}`);
      expect(await ui.a11y(`Pay a card with a planned extra, ${theme}`)).toBe(0);

      await dialog.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
      await dialog.getByRole('button', { name: 'Record payment' }).click();
      await expect(
        page.getByText("$300.00 counts toward August 2026's planned extra."),
      ).toBeVisible();
      await ui.noOverflow();
      ui.noErrors();
    });

    test('Needs you asks about a card payment, and Yes counts it', async ({ page, ui }) => {
      await mockApi(page, DEMO);
      await open(page, '/bank-connections/questions', theme);

      const item = page
        .getByRole('listitem')
        .filter({ hasText: "Count the extra $165.00 toward August 2026's planned extra?" });
      await expect(item).toContainText('Travel Card: $200.00 from Everyday Checking on');
      await expect(item.getByRole('button', { name: 'Yes, count it' })).toBeVisible();
      await expect(item.getByRole('button', { name: 'No', exact: true })).toBeVisible();
      await item.scrollIntoViewIfNeeded();
      await ui.shot(`card-extra-needs-you-${theme}`);
      expect(await ui.a11y(`Needs you with a card question, ${theme}`)).toBe(0);

      await item.getByRole('button', { name: 'Yes, count it' }).click();
      await expect(item).toHaveCount(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('the card page says what a payment counts, and stops counting it', async ({
      page,
      ui,
    }) => {
      await mockApi(page, DEMO);
      await open(page, '/bank-connections/questions', theme);
      await page.getByRole('button', { name: 'Yes, count it' }).click();
      await expect(page.getByRole('button', { name: 'Yes, count it' })).toHaveCount(0);

      await page.goto('/accounts/acc-0003/card');
      const counted = page.getByText("$165.00 counts toward August 2026's planned extra");
      await expect(counted).toBeVisible();
      await expect(page.getByText('A planning figure: no money moves.')).toBeVisible();
      await counted.scrollIntoViewIfNeeded();
      await ui.shot(`card-extra-card-page-${theme}`);
      expect(await ui.a11y(`card page with a counted payment, ${theme}`)).toBe(0);

      await page.getByRole('button', { name: /Stop counting the .* payment/ }).click();
      await expect(
        page.getByText('It no longer counts toward the planned extra. Nothing moved.'),
      ).toBeVisible();
      await expect(counted).toHaveCount(0);
      await ui.noOverflow();
      ui.noErrors();
    });
  });
}

test('a viewer reads the question and the count, and has no answers', async ({ page }) => {
  await mockApi(page, { ...DEMO, session: 'viewer' });
  await open(page, '/bank-connections/questions', 'light');

  await expect(
    page.getByText("Count the extra $165.00 toward August 2026's planned extra?"),
  ).toBeVisible();
  await expect(page.getByRole('button', { name: 'Yes, count it' })).toHaveCount(0);
});
