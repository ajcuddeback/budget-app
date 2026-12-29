import { mockApi } from '../../helpers/mock-api.js';
import { mockBank } from '../../helpers/mock-bank.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Clear by default (#173, #174; `docs/guides/ux-clarity.md`).
 *
 * - A car with no estimate, and a home not following house prices while the index is on, each say
 *   one line on their row that opens the right form; a VIEWER sees neither.
 * - A bank-valued investment says the day of the bank's figure and, apart, when Budget Owl last
 *   checked with the bank.
 * - Bank connections says when the next automatic check is; on Accounts, the linked group says
 *   when it last and next checks, and the kept-by-hand group says no bank keeps them.
 *
 * Both viewports run; the dark theme is its own describe.
 */
test.beforeEach(async ({ page }) => {
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
});

test.describe('ways in to an estimate', () => {
  test('a car offers its estimate and opens the form with it ticked', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await page.goto('/assets');

    const prompt = page.getByRole('link', { name: /^Estimate the value\s+Subaru Outback/ });
    await expect(prompt).toBeVisible();
    await ui.shot('clarity-car-prompt');
    expect(await ui.a11y('car prompt')).toBe(0);
    await ui.noOverflow();

    await prompt.click();
    await expect(page.getByLabel('Estimate its value for me')).toBeChecked();
    await ui.shot('clarity-car-form');
    ui.noErrors();
  });

  test('a home offers house prices and its form says no address is sent', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', withHome: true, homeIndex: 'on' });
    await page.goto('/assets');

    const prompt = page.getByRole('button', { name: /^Follow house prices\s+Maple Street house/ });
    await expect(prompt).toBeVisible();
    await ui.shot('clarity-home-prompt');

    await prompt.click();
    const dialog = page.getByRole('dialog', { name: 'Edit asset' });
    await expect(dialog.getByLabel('Follow house prices in your area')).toBeChecked();
    // Word for word, on both clients.
    await expect(dialog.getByTestId('index-sends')).toHaveText(
      'Downloads a public price index. Sends nothing about your home.',
    );
    await ui.shot('clarity-home-form');
    expect(await ui.a11y('home form')).toBe(0);
    ui.noErrors();
  });

  test('a viewer is offered neither', async ({ page }) => {
    await mockApi(page, { session: 'viewer', withHome: true, homeIndex: 'on' });
    await page.goto('/assets');
    await expect(page.getByText('Subaru Outback').first()).toBeVisible();
    await expect(page.getByText('Maple Street house').first()).toBeVisible();
    await expect(page.getByText('Estimate the value')).toHaveCount(0);
    await expect(page.getByText('Follow house prices')).toHaveCount(0);
  });
});

test.describe('figures from the bank', () => {
  test('an investment says the day of its figure apart from the last check', async ({
    page,
    ui,
  }) => {
    await mockApi(page, { session: 'owner', investments: 'bank' });
    await page.goto('/assets/ast-0010/holdings');

    const lines = page.getByTestId('invest-source');
    await expect(lines.first()).toHaveText("Your bank's latest figure is from Aug 19, 2026");
    await expect(lines.nth(1)).toContainText('Checked with your bank today at');
    await expect(page.getByText('no money moved')).toHaveCount(0);
    await ui.shot('clarity-investment');
    ui.noErrors();
  });

  test('Bank connections says the next check, and accounts kept by hand say so', async ({
    page,
    ui,
  }) => {
    await mockApi(page, { session: 'owner', balanceCorrection: 'demo' });
    await mockBank(page, {});
    await page.goto('/bank-connections');
    await expect(page.getByTestId('bank-next-check')).toContainText('Next check');
    await expect(page.getByRole('heading', { name: 'Kept by hand' })).toBeVisible();
    await ui.shot('clarity-banks');

    await page.goto('/accounts');
    // The redesign (accounts.md, Redesign (A)) says it once per group rather than on every row.
    await expect(
      page
        .getByRole('region', { name: 'Kept by hand' })
        .getByText("These don't link to a bank. Add spending as you go, or import a statement."),
    ).toBeVisible();
    const linked = page.getByRole('region', { name: 'Linked to your bank' });
    await expect(linked.getByText(/Last check today at/)).toBeVisible();
    await expect(linked.getByText(/Next check around /)).toBeVisible();
    await ui.shot('clarity-accounts');
    expect(await ui.a11y('accounts with bank lines')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('in the dark theme', () => {
  test('the car prompt and the bank lines', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner' });
    await page.goto('/assets');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByRole('link', { name: /^Estimate the value/ })).toBeVisible();
    await ui.shot('clarity-car-prompt-dark');
    expect(await ui.a11y('car prompt, dark')).toBe(0);

    await mockBank(page, {});
    await page.goto('/accounts');
    await expect(
      page.getByRole('region', { name: 'Linked to your bank' }).getByText(/Last check today at/),
    ).toBeVisible();
    await ui.shot('clarity-accounts-dark');
    expect(await ui.a11y('accounts, dark')).toBe(0);
    ui.noErrors();
  });
});
