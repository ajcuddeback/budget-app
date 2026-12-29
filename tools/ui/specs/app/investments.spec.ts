import type { Page } from '@playwright/test';
import { mockApi, type MockSession } from '../../helpers/mock-api.js';
import { mockBank } from '../../helpers/mock-bank.js';
import { expect, test } from '../../helpers/ui-test.js';
import { openOptionalFeatures } from '../../helpers/nav.js';

/**
 * Investments valued from their holdings, the bank or a typed value: `docs/features/assets.md`,
 * *Investments* (#99), and `bank-connections.md` rule 32a.
 *
 * What these hold in place:
 *
 * - **Each holding shows its shares, its price with where the price came from, its value and its
 *   change**, and the investment's value is the sum the server worked out (never the page).
 * - **The page says no money moves** when holdings change, and **a bank-valued one says the bank
 *   sets its value**.
 * - **A VIEWER reads everything and has no control that writes.**
 * - **A brokerage can be tracked as an investment**, and a tracked one is listed on its connection.
 *
 * Every figure is from `investment-api.generated.ts`, which `DemoFixtureIT` generates from the
 * real application. Both viewports run.
 */

type Ui = Parameters<Parameters<typeof test>[2]>[0]['ui'];

async function check(ui: Ui, label: string) {
  await ui.shot(label);
  expect(await ui.a11y(label)).toBe(0);
  await ui.noOverflow();
  ui.noErrors();
}

async function open(page: Page, session: MockSession, investments: true | 'bank' = true) {
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  await mockApi(page, { session, investments });
  await page.goto('/assets/ast-0010/holdings');
  await expect(page.getByRole('heading', { name: 'Holdings', level: 1 })).toBeVisible();
}

test.describe('investment holdings', () => {
  test('lists what it holds, by type, with what each is worth', async ({ page, ui }) => {
    await open(page, 'owner');

    await expect(page.getByText('Retirement brokerage', { exact: true })).toBeVisible();
    await expect(page.getByTestId('invest-value')).toHaveText('$19,680.36');
    await expect(page.getByTestId('invest-source')).toHaveText('From what it holds');
    await expect(page.getByTestId('feed-note')).toContainText('ask your administrator');

    const byType = page.getByRole('region', { name: 'By type' });
    await expect(byType.getByRole('listitem')).toHaveCount(4);
    await expect(byType.getByText('Fund')).toBeVisible();

    const held = page.getByRole('region', { name: 'What it holds' });
    await expect(held.getByText('VTI', { exact: true }).first()).toBeVisible();
    await expect(held.getByText('$11,407.00')).toBeVisible();
    await expect(held.getByText(/closing price/)).toBeVisible();
    await expect(held.getByText('$1,250.00').first()).toBeVisible();
    await expect(page.getByText(/No money moves, so no account changes/).first()).toBeVisible();
    await expect(page.getByRole('button', { name: 'Add holding' })).toBeVisible();
    await check(ui, 'investment-holdings');

    await held.getByRole('button', { name: /Details VTI/ }).click();
    await expect(held.getByText('Bought 2.5', { exact: true })).toBeVisible();
    await expect(held.getByText('Owned before Mar 2, 2026', { exact: true })).toBeVisible();
    await expect(held.getByText('40 shares', { exact: true })).toBeVisible();
    await expect(held.getByRole('button', { name: 'Set price' })).toBeVisible();
    await check(ui, 'investment-holding-details');
  });

  test('a bank-valued investment says the bank sets its value', async ({ page, ui }) => {
    await open(page, 'owner', 'bank');
    await expect(page.getByTestId('bank-note')).toHaveText(
      'Your bank sets this value on every sync. The holdings show what it’s made of.',
    );
    await check(ui, 'investment-holdings-bank');
  });

  test('a viewer reads the holdings and has nothing that writes', async ({ page, ui }) => {
    await open(page, 'viewer');
    await expect(page.getByTestId('invest-value')).toHaveText('$19,680.36');
    await expect(page.getByRole('button', { name: 'Add holding' })).toHaveCount(0);

    const held = page.getByRole('region', { name: 'What it holds' });
    await held.getByRole('button', { name: /Details VTI/ }).click();
    await expect(held.getByText('Owned before Mar 2, 2026', { exact: true })).toBeVisible();
    await expect(held.getByRole('button', { name: /Delete/ })).toHaveCount(0);
    await expect(held.getByRole('button', { name: 'Set price' })).toHaveCount(0);
    await check(ui, 'investment-holdings-viewer');
  });

  test('the investment’s card, under Investments, opens its holdings', async ({ page, ui }) => {
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await mockApi(page, { session: 'owner', investments: true });
    await page.goto('/assets');
    await expect(page.getByRole('heading', { name: 'Investments' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Retirement brokerage' })).toBeVisible();
    await check(ui, 'investments-tab');
    await page.getByRole('link', { name: 'Retirement brokerage', exact: true }).click();
    await expect(page).toHaveURL(/\/assets\/ast-0010\/holdings/);
  });
});

test.describe('a brokerage tracked from the bank', () => {
  async function start(page: Page) {
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await mockApi(page, { session: 'owner', balanceCorrection: 'demo', investments: 'bank' });
    return mockBank(page, { investments: true });
  }

  test('is offered as an investment, and sends INVEST with the one chosen', async ({
    page,
    ui,
  }) => {
    const calls = await start(page);
    await page.goto('/bank-connections/bcn-1/accounts');
    await expect(page.getByRole('heading', { name: 'Link accounts' })).toBeVisible();
    const brokerage = page.locator('app-bank-link-card').filter({ hasText: 'Brokerage (2231)' });
    await brokerage.getByLabel('Use it as').selectOption('INVEST');
    await expect(brokerage.getByText(/Each sync records the bank’s balance/)).toBeVisible();
    await brokerage.getByLabel('Investment', { exact: true }).selectOption('ast-0010');
    await check(ui, 'bank-link-investment');
    await page.getByRole('button', { name: 'Save links' }).click();
    await expect(page.getByText('Saved.')).toBeVisible();

    const saved = calls.find((one) => one.path.endsWith('/links'))?.body as {
      links: Array<Record<string, unknown>>;
    };
    expect(saved.links).toContainEqual({
      accountKey: 'e'.repeat(64),
      action: 'INVEST',
      assetId: 'ast-0010',
    });
  });

  test('is listed on its connection, valued and not synced', async ({ page, ui }) => {
    await start(page);
    await page.goto('/bank-connections');
    // One list of the bank's accounts (#180); the brokerage is the row that says value only.
    const tracked = page
      .getByRole('list', { name: 'Accounts from this bank' })
      .getByRole('listitem')
      .filter({ hasText: 'Retirement brokerage' });
    await expect(tracked.getByText('Retirement brokerage').first()).toBeVisible();
    await expect(tracked.getByText('Linked · value only')).toBeVisible();
    await expect(tracked.getByText('1 of the bank’s holdings couldn’t be read.')).toBeVisible();
    await check(ui, 'bank-connection-investment');
  });
});

test('the administrator sees the investment prices switch, off by default', async ({
  page,
  ui,
}) => {
  await mockApi(page, { session: 'owner' });
  await page.goto('/admin');
  await openOptionalFeatures(page);
  await expect(page.getByRole('heading', { name: 'Investment prices' })).toBeVisible();
  await expect(page.getByTestId('security-prices-state')).toHaveText(
    'Off. This server looks nothing up.',
  );
  await expect(page.getByText(/api\.tiingo\.com sees your server’s IP address/)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Turn on investment prices' })).toBeVisible();
  await check(ui, 'admin-investment-prices');
});

test.describe('investments, in the dark theme', () => {
  test('the holdings and an open holding read in the dark', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await open(page, 'owner');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByTestId('invest-value')).toHaveText('$19,680.36');
    const held = page.getByRole('region', { name: 'What it holds' });
    await held.getByRole('button', { name: /Details VTI/ }).click();
    await expect(held.getByText('Owned before Mar 2, 2026', { exact: true })).toBeVisible();
    await check(ui, 'investment-holdings-dark');
  });

  test('a tracked brokerage on its connection reads in the dark', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await mockApi(page, { session: 'owner', balanceCorrection: 'demo', investments: 'bank' });
    await mockBank(page, { investments: true });
    await page.goto('/bank-connections');
    await expect(
      page
        .getByRole('list', { name: 'Accounts from this bank' })
        .getByRole('listitem')
        .filter({ hasText: 'Retirement brokerage' }),
    ).toBeVisible();
    await check(ui, 'bank-connection-investment-dark');
  });
});
