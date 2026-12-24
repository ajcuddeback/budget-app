import type { Page } from '@playwright/test';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Over by, named by account, and the tips: `docs/features/money-flow.md`, "Over by" and "Tips"
 * (#30, #31), the web half.
 *
 * What these hold in place:
 *
 * - **Over by sits under What's left** on Bills & Income and on Home, names each account, says what
 *   could cover a bank account's share and when a card is due, and says it moves no money.
 * - **Each tip shows its arithmetic.** Pay opens Pay from on the card's page with the tip's account
 *   and the whole balance; nothing is paid until the person saves. Dismiss hides it.
 * - **Home writes nothing**: its tips offer Pay and no Dismiss. A viewer is offered neither.
 * - **A server a release behind** answers 404, and every page reads as it did.
 *
 * Runs on the frozen demo day, 20 August 2026.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

async function at(page: Page, path: string): Promise<void> {
  await page.clock.setFixedTime(FROZEN);
  await page.goto(path);
}

type Ui = Parameters<Parameters<typeof test>[2]>[0]['ui'];

async function overBy(page: Page, ui: Ui, tag: string): Promise<void> {
  await at(page, '/bills');
  const block = page.getByRole('group', { name: 'Where the $177.50 over came from' });
  await expect(block).toContainText('$120.00 more than planned came out of Everyday Checking.');
  await expect(block).toContainText(
    'You could cover it from Emergency Fund, which holds $6,120.00.',
  );
  await expect(block).toContainText(
    '$57.50 more than planned is on Travel Card, due Aug 28, 2026.',
  );
  await expect(block).toContainText('Nothing here moves money.');
  await block.scrollIntoViewIfNeeded();
  await ui.shot(`advice-over-by-${tag}`);
  expect(await ui.a11y(`Over by on Bills & Income, ${tag}`)).toBe(0);
  await ui.noOverflow();

  const tips = page.getByRole('region', { name: 'Tips' });
  await expect(tips).toContainText(
    'Pay Travel Card $318.44 from Everyday Checking before Aug 28, 2026 to avoid about $6.00 of interest.',
  );
  await expect(tips).toContainText('$318.44 × 22.9% a year ÷ 365 × 30 days carried: about $6.00.');
  await expect(tips).toContainText('Paid today, it still never drops below $961.71.');
  await tips.scrollIntoViewIfNeeded();
  await ui.shot(`advice-tips-bills-${tag}`);
  expect(await ui.a11y(`tips on Bills & Income, ${tag}`)).toBe(0);
  ui.noErrors();
}

test.describe('Over by and tips, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', advice: 'over', payACard: 'demo' });
  });

  test('Bills & Income names where the month went over, and shows the tip', async ({
    page,
    ui,
  }) => {
    await overBy(page, ui, 'light');
  });

  test('Pay opens Pay from on the card, from the tip’s account, the whole balance ticked', async ({
    page,
    ui,
  }) => {
    await at(page, '/bills');
    await page
      .getByRole('region', { name: 'Tips' })
      .getByRole('link', { name: 'Pay Travel Card' })
      .click();
    const dialog = page.getByRole('dialog');
    await expect(dialog).toBeVisible();
    await expect(dialog.getByLabel('Pay from')).toHaveValue('acc-0001');
    await expect(dialog.getByLabel('Amount')).toHaveValue('318.44');
    await ui.shot('advice-pay-from-tip');
    expect(await ui.a11y('Pay from, opened by a tip')).toBe(0);
    ui.noErrors();
  });

  test('the card’s page shows its own share and tip, and dismisses it', async ({ page, ui }) => {
    await at(page, '/accounts/acc-0003/card');
    const section = page.getByRole('region', { name: 'Tips' });
    await expect(section).toContainText('$57.50 more than planned is on Travel Card');
    await expect(section).toContainText('Pay Travel Card $318.44 from Everyday Checking');
    await section.scrollIntoViewIfNeeded();
    await ui.shot('advice-card');
    expect(await ui.a11y('tips on the card page')).toBe(0);
    await ui.noOverflow();

    await section
      .getByRole('button', { name: 'Dismiss this tip for everyone in the household' })
      .click();
    await expect(page.getByText('Tip dismissed.')).toBeVisible();
    await expect(section).not.toContainText('Pay Travel Card $318.44');
    ui.noErrors();
  });
});

test.describe('Tips when the month is not over', () => {
  test('Bills & Income lists both tips and dismisses one', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', advice: 'tips' });
    await at(page, '/bills');
    const tips = page.getByRole('region', { name: 'Tips' });
    await expect(tips).toContainText(
      "Your card spending outside your plan ($62.00) is more than what's left ($25.90).",
    );
    await expect(tips).toContainText('Travel Card: $62.00 this month');
    await expect(page.getByRole('group', { name: /over came from/ })).toHaveCount(0);
    await tips.scrollIntoViewIfNeeded();
    await ui.shot('advice-tips-not-over');

    await tips
      .getByRole('listitem')
      .filter({ hasText: 'card spending outside your plan' })
      .getByRole('button', { name: 'Dismiss this tip for everyone in the household' })
      .click();
    await expect(page.getByText('Tip dismissed.')).toBeVisible();
    await expect(tips).not.toContainText('card spending outside your plan');
    ui.noErrors();
  });

  test('Home shows the tips with Pay and no Dismiss', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', advice: 'tips' });
    await at(page, '/');
    const card = page.getByRole('region', { name: 'Tips' });
    await expect(card).toContainText('Pay Travel Card $318.44 from Everyday Checking');
    await expect(card.getByRole('link', { name: 'Pay Travel Card' })).toHaveAttribute(
      'href',
      '/accounts/acc-0003/card?pay=acc-0001',
    );
    await expect(card.getByRole('button', { name: /Dismiss/ })).toHaveCount(0);
    await card.scrollIntoViewIfNeeded();
    await ui.shot('advice-home');
    expect(await ui.a11y('tips on Home')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('Over by and tips, in the dark theme', () => {
  test('reads correctly in the dark', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner', advice: 'over' });
    await overBy(page, ui, 'dark');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
  });
});

test.describe('Over by and tips, as a viewer and on an older server', () => {
  test('offers a viewer the figures and neither Pay nor Dismiss', async ({ page }) => {
    await mockApi(page, { session: 'viewer', advice: 'over' });
    await at(page, '/bills');
    const tips = page.getByRole('region', { name: 'Tips' });
    await expect(tips).toContainText('Pay Travel Card $318.44');
    await expect(tips.getByRole('link', { name: 'Pay Travel Card' })).toHaveCount(0);
    await expect(tips.getByRole('button', { name: /Dismiss/ })).toHaveCount(0);
  });

  test('a server a release behind shows every page as it was', async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await at(page, '/bills');
    await expect(page.getByRole('heading', { name: "What's left", level: 2 })).toBeVisible();
    await expect(page.getByRole('region', { name: 'Tips' })).toHaveCount(0);
    await expect(page.getByRole('group', { name: /over came from/ })).toHaveCount(0);
  });
});
