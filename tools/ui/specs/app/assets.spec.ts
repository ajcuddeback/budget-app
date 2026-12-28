import { mockApi, openAllMetals } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Assets, net worth, the debt page's equity line and the live-prices switch:
 * `docs/features/assets.md`, UI section.
 *
 * Every figure comes from `tools/ui/fixtures/asset-api.generated.ts`, which `DemoFixtureIT`
 * generates from the real backend. What is pinned here is what would otherwise render as a lie:
 * a value without its source, a live price without its age, an equity without its loan, a
 * `VIEWER` with a control.
 */
test.describe('assets, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await openAllMetals(page);
  });

  test('lists each asset by kind with its value, where it came from, and the equity', async ({
    page,
    ui,
  }) => {
    await page.goto('/assets');

    await expect(page.getByRole('heading', { level: 1, name: 'Assets' })).toBeVisible();
    // One tab per kind held (#101); Metals is first and open.
    await expect(page.getByRole('tab')).toHaveText(['Metals', 'Vehicles', 'Other']);
    await expect(page.getByRole('heading', { name: 'Precious metals' })).toBeVisible();
    await expect(page.getByText(/Spot \$2,341\.10\/oz/)).toBeVisible();
    await expect(page.getByText('79.88 g, purity 0.9167')).toBeVisible();
    await page.getByRole('tab', { name: 'Vehicles' }).click();
    await expect(page.getByRole('heading', { name: 'Vehicles' })).toBeVisible();
    await expect(
      page.getByText(/Equity \$5,850\.00 · owes \$10,650\.00 on Car loan/),
    ).toBeVisible();
    await expect(page.getByText('Updated August 2026')).toBeVisible();
    await expect(
      page
        .getByRole('navigation', { name: 'Accounts pages' })
        .getByRole('link', { name: 'Things you own' }),
    ).toHaveAttribute('aria-current', 'page');

    await ui.shot('assets-list');
    expect(await ui.a11y('assets, the list')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('adds a metal holding with the live price offered', async ({ page, ui }) => {
    await page.goto('/assets');
    await page.getByRole('button', { name: 'Add an asset' }).first().click();
    const dialog = page.getByRole('dialog', { name: 'Add an asset' });
    await expect(dialog).toBeVisible();

    await dialog.getByLabel('What it is').selectOption('PRECIOUS_METAL');
    await dialog.getByLabel('Name').fill('Krugerrands');
    await dialog.getByLabel('Metal').selectOption('GOLD');
    await dialog.getByLabel('Weight').fill('2');
    await dialog.getByLabel('Purity').fill('0.9167');
    await dialog.getByLabel('The live spot price').check();
    await expect(dialog.getByLabel('Value', { exact: true })).toHaveCount(0);

    await ui.shot('assets-add-metal');
    expect(await ui.a11y('assets, adding a metal holding')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('shows net worth, its parts, what is left out, and net worth over time', async ({
    page,
    ui,
  }) => {
    await page.goto('/net-worth');

    await expect(page.getByRole('heading', { level: 1, name: 'Net worth' })).toBeVisible();
    await expect(page.locator('.headline-amount')).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Not in this total' })).toBeVisible();
    await expect(page.getByText('Berlin Savings')).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Net worth over time' })).toBeVisible();
    await expect(page.getByRole('button', { name: '1 year' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    await expect(
      page.getByText(/History starts .*, when Car loan's balance was first recorded\./),
    ).toBeVisible();
    await expect(page.locator('table.trend-table tbody tr').first()).toBeVisible();

    await ui.shot('net-worth');
    expect(await ui.a11y('net worth')).toBe(0);

    await page.getByRole('button', { name: '3 months' }).click();
    await expect(page.getByRole('button', { name: '3 months' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    await expect(page.locator('table.trend-table tbody tr')).toHaveCount(4);
    await expect(page.getByText(/History starts/)).toHaveCount(0);
    await ui.shot('net-worth-3m');

    await page.getByRole('button', { name: 'All' }).click();
    await expect(page.locator('table.trend-table tbody tr').first()).toBeVisible();
    await ui.shot('net-worth-all');
    expect(await ui.a11y('net worth, all')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the car loan’s page states the equity in the car', async ({ page, ui }) => {
    await page.goto('/debt-plan/deb-0002');

    await expect(
      page.getByText(/Subaru Outback equity \$5,850\.00 · value \$16,500\.00, owed \$10,650\.00/),
    ).toBeVisible();

    await ui.shot('debt-detail-equity');
    expect(await ui.a11y('debt detail with equity')).toBe(0);
    ui.noErrors();
  });

  test("Home's Accounts card ends on net worth, and opens its history", async ({ page, ui }) => {
    // Home reads the device's month; the report fixtures are the demo's August.
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await page.goto('/home');

    // Phase 2: the net worth card became the Accounts card's last line; the chart is on its page.
    const accounts = page.getByRole('region', { name: 'Accounts', exact: true });
    const worth = accounts.getByRole('link', { name: /^Net worth/ });
    await expect(worth).toBeVisible();
    await worth.scrollIntoViewIfNeeded();
    await ui.shot('home-net-worth');
    expect(await ui.a11y('home, net worth line')).toBe(0);
    await ui.noOverflow();

    await worth.click();
    await expect(page).toHaveURL(/\/net-worth$/);
    await expect(page.getByRole('heading', { name: 'Net worth over time' })).toBeVisible();
    ui.noErrors();
  });

  test('the administrator sees what live prices would send, and where', async ({ page, ui }) => {
    await page.goto('/admin');

    await expect(page.getByRole('heading', { name: 'Live metal prices' })).toBeVisible();
    await expect(
      page.getByText(/your server asks api\.gold-api\.com for the spot price/),
    ).toBeVisible();
    await page.getByRole('button', { name: 'Turn on live metal prices' }).click();
    await expect(page.getByText(/Live metal prices are on\./)).toBeVisible();

    await ui.shot('admin-metal-prices');
    expect(await ui.a11y('admin, live metal prices')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('assets, as a viewer', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'viewer' });
  });

  test('every figure and no control', async ({ page, ui }) => {
    await page.goto('/assets?tab=vehicles');

    await expect(page.getByText(/Equity \$5,850\.00/)).toBeVisible();
    await expect(page.getByRole('button', { name: /Add an asset|Edit|Delete/ })).toHaveCount(0);
    await ui.shot('assets-viewer');
    ui.noErrors();
  });

  test('sees net worth over time', async ({ page, ui }) => {
    await page.goto('/net-worth');

    await expect(page.getByRole('heading', { name: 'Net worth over time' })).toBeVisible();
    await expect(page.locator('table.trend-table tbody tr').first()).toBeVisible();
    ui.noErrors();
  });
});

test.describe('assets, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  });

  test('the list, net worth and its chart stay legible', async ({ page, ui }) => {
    await page.goto('/assets?tab=vehicles');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByText(/Equity \$5,850\.00/)).toBeVisible();
    await ui.shot('assets-list-dark');
    expect(await ui.a11y('assets in dark')).toBe(0);
    await ui.noOverflow();

    await page.goto('/net-worth');
    await expect(page.locator('.headline-amount')).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Net worth over time' })).toBeVisible();
    await expect(page.locator('table.trend-table tbody tr').first()).toBeVisible();
    await ui.shot('net-worth-dark');
    expect(await ui.a11y('net worth in dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test("Home's net worth line stays legible", async ({ page, ui }) => {
    // Home reads the device's month; the report fixtures are the demo's August.
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await page.goto('/home');
    const accounts = page.getByRole('region', { name: 'Accounts', exact: true });
    await accounts.getByRole('link', { name: /^Net worth/ }).scrollIntoViewIfNeeded();
    await ui.shot('home-net-worth-dark');
    expect(await ui.a11y('home net worth in dark')).toBe(0);
    ui.noErrors();
  });
});

test.describe('net worth history, other states', () => {
  test('a net worth that crosses zero draws a labelled zero line', async ({ page, ui }) => {
    // Home reads the device's month; the report fixtures are the demo's August.
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await mockApi(page, { session: 'owner', netWorthHistory: 'below-zero' });
    await page.goto('/net-worth');

    await expect(page.getByRole('heading', { name: 'Net worth over time' })).toBeVisible();
    await expect(page.locator('.chart-zero')).toHaveCount(1);
    await expect(page.locator('.chart-y-label').filter({ hasText: '$0.00' })).toBeVisible();
    await ui.shot('net-worth-below-zero');
    expect(await ui.a11y('net worth below zero')).toBe(0);
    await ui.noOverflow();

    // Home has no chart since phase 2: Accounts' last line carries the figure and opens this page.
    await page.goto('/home');
    const worth = page
      .getByRole('region', { name: 'Accounts', exact: true })
      .getByRole('link', { name: /^Net worth/ });
    await expect(worth).toHaveAttribute('href', '/net-worth');
    await expect(page.getByRole('img', { name: /^Net worth over the past year: / })).toHaveCount(0);
    await worth.scrollIntoViewIfNeeded();
    await ui.shot('home-net-worth-below-zero');
    ui.noErrors();
  });

  test('the zero line stays legible in the dark theme', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', netWorthHistory: 'below-zero' });
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await page.goto('/net-worth');

    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.locator('.chart-zero')).toHaveCount(1);
    await ui.shot('net-worth-below-zero-dark');
    expect(await ui.a11y('net worth below zero in dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('a server a release behind hides the history without an error', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', netWorthHistory: 'unsupported' });
    await page.goto('/net-worth');

    await expect(page.locator('.headline-amount')).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Net worth over time' })).toHaveCount(0);
    await expect(page.getByRole('alert')).toHaveCount(0);

    // Net worth itself still reads, so Home's Accounts card keeps its last line.
    await page.goto('/home');
    await expect(
      page
        .getByRole('region', { name: 'Accounts', exact: true })
        .getByRole('link', { name: /^Net worth/ }),
    ).toBeVisible();
    await ui.shot('home-net-worth-no-history');
    // No ui.noErrors(): the browser itself logs the 404 this test provokes on purpose.
  });
});

/**
 * Folding the metals and their colours (#100): a household with many gold and silver holdings.
 * Both viewports run (the config's `desktop` and `mobile` projects); the dark theme is its own
 * describe. What is pinned: Metals over time comes before any holding, each metal is one folded
 * row with its count and total, and opening a row shows its holdings.
 */
for (const theme of ['light', 'dark'] as const) {
  test.describe(`assets, many metals, ${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      await mockApi(page, { session: 'owner', manyMetals: true });
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
    });

    test('Metals over time comes first and each metal folds', async ({ page, ui }) => {
      await page.goto('/assets');
      await expect(page.getByRole('heading', { name: 'Metals over time' })).toBeVisible();
      if (theme === 'dark') {
        await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
      }

      const gold = page.getByRole('button', { name: /^Gold 13 holdings/ });
      const silver = page.getByRole('button', { name: /^Silver 9 holdings/ });
      await expect(gold).toHaveAttribute('aria-expanded', 'false');
      await expect(silver).toHaveAttribute('aria-expanded', 'false');
      await expect(page.getByRole('button', { name: /^Platinum 1 holding/ })).toBeVisible();
      await expect(page.locator('.row-title', { hasText: 'Gold lot 1' })).toHaveCount(0);

      const chart = await page.getByRole('heading', { name: 'Metals over time' }).boundingBox();
      const row = await gold.boundingBox();
      expect(chart!.y).toBeLessThan(row!.y);

      await ui.shot(`assets-metals-folded-${theme}`);
      expect(await ui.a11y(`assets, metals folded, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await gold.focus();
      await page.keyboard.press('Enter');
      await expect(gold).toHaveAttribute('aria-expanded', 'true');
      await expect(page.locator('.row-title', { hasText: 'Gold lot 12' })).toBeVisible();
      await expect(silver).toHaveAttribute('aria-expanded', 'false');

      // The open state is remembered on this device.
      await page.reload();
      await expect(page.getByRole('button', { name: /^Gold 13 holdings/ })).toHaveAttribute(
        'aria-expanded',
        'true',
      );

      await ui.shot(`assets-metals-gold-open-${theme}`);
      expect(await ui.a11y(`assets, gold open, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });
  });
}
