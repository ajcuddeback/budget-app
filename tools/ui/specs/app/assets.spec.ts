import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';
import { openOptionalFeatures } from '../../helpers/nav.js';

/**
 * Things you own, net worth, the debt page's equity line and the live-prices switch:
 * `docs/features/assets.md` and `docs/features/net-worth-history.md`, UI sections (#180).
 *
 * Every figure comes from `tools/ui/fixtures/asset-api.generated.ts`, which `DemoFixtureIT`
 * generates from the real backend. What is pinned here is what would otherwise render as a lie:
 * a value without its source, a live price without its age, an equity without its loan, a
 * `VIEWER` with a control.
 */
test.describe('assets, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
  });

  test('a card for each thing, in its group, with its value and where the value came from', async ({
    page,
    ui,
  }) => {
    await page.goto('/assets');

    await expect(page.getByRole('heading', { level: 1, name: 'Things you own' })).toBeVisible();
    await expect(page.getByTestId('assets-worth')).toHaveText(
      /^\s*Worth \$[\d,]+\.\d\d today\. It counts toward your net worth\.\s*$/,
    );
    await expect(page.locator('.group-name')).toHaveText([
      'Vehicles',
      'Precious metals',
      'Everything else',
    ]);
    const gold = page.getByTestId('asset-ast-0002');
    await expect(gold.getByText('79.88 g of gold')).toBeVisible();
    await expect(gold.getByTestId('source')).toHaveText(/^Live price · /);
    const car = page.getByTestId('asset-ast-0001');
    await expect(car.getByText('Vehicle · tied to the Car loan')).toBeVisible();
    await expect(car.getByTestId('source')).toHaveText(/Your value · Aug 15/);
    await expect(car.getByTestId('debt')).toContainText('Car loan still owed');
    await expect(car.getByTestId('debt')).toContainText(/Yours outright\s*\$5,850\.00/);
    await expect(car.getByRole('button', { name: /^Update the value/ })).toBeVisible();
    await expect(car.getByRole('link', { name: /^Estimate the value/ })).toBeVisible();
    // Things you own is the Accounts place's second tab (#180).
    await expect(
      page
        .getByRole('navigation', { name: 'Accounts pages' })
        .getByRole('link', { name: 'Things you own' }),
    ).toHaveAttribute('aria-current', 'page');

    await ui.shot('assets-list');
    expect(await ui.a11y('things you own, the list')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('charts first, a chip for each type, then each type folds with its subtotal (0.9.1)', async ({
    page,
    ui,
  }) => {
    await page.goto('/assets');

    const overview = page.getByTestId('assets-overview');
    await expect(overview.getByRole('heading', { name: 'Value over time' })).toBeVisible();
    await expect(overview.getByTestId('assets-by-type').getByRole('listitem')).toHaveCount(3);
    await expect(page.getByRole('heading', { name: 'Metals over time' })).toBeVisible();
    // Charts sit above every group.
    const chartTop = (await overview.boundingBox())!.y;
    const firstGroup = (await page.locator('section.group').first().boundingBox())!.y;
    expect(chartTop).toBeLessThan(firstGroup);

    const metals = page.getByRole('button', { name: /^Precious metals 2 things/ });
    await expect(metals).toHaveAttribute('aria-expanded', 'true');
    await expect(metals).toContainText('$6,083.41');
    await metals.click();
    await expect(metals).toHaveAttribute('aria-expanded', 'false');
    await expect(page.getByTestId('asset-ast-0002')).toBeHidden();

    await page
      .getByRole('navigation', { name: 'Go to a group' })
      .getByRole('button', { name: 'Precious metals' })
      .click();
    await expect(metals).toHaveAttribute('aria-expanded', 'true');
    await expect(page.getByTestId('asset-ast-0002')).toBeVisible();

    await page.evaluate(() => window.scrollTo(0, 0));
    await ui.shot('assets-overview');
    expect(await ui.a11y('things you own, charts first')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('adds a metal holding with the live price offered', async ({ page, ui }) => {
    await page.goto('/assets');
    await page.getByRole('button', { name: 'Add something' }).first().click();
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

  test('shows today in a hero, where the line started, the parts and what is left out', async ({
    page,
    ui,
  }) => {
    await page.goto('/net-worth');

    await expect(page.getByRole('heading', { level: 1, name: 'Net worth' })).toBeVisible();
    await expect(page.getByRole('heading', { name: /^Today, in / })).toBeVisible();
    await expect(page.getByTestId('net-worth-figure')).toBeVisible();
    await expect(page.getByTestId('net-worth-start')).toHaveText(/^On .+ it was .+\.$/);
    await expect(page.getByRole('button', { name: 'Year' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    await expect(page.getByTestId('part-accounts')).toContainText('In your accounts');
    await expect(page.getByTestId('part-assets')).toContainText('Things you own');
    await expect(page.getByTestId('part-debts')).toContainText('What you owe');
    await expect(page.getByTestId('not-in-total')).toContainText(
      "Berlin Savings isn't in this total.",
    );
    await expect(page.getByTestId('not-in-total')).toContainText(
      'Nightjar Budget never mixes currencies.',
    );
    // The chart is a picture; its points are a table on request.
    await expect(page.locator('table.trend-table')).toHaveCount(0);
    await page.getByRole('button', { name: 'Show as a table' }).click();
    await expect(page.locator('table.trend-table tbody tr').first()).toBeVisible();

    await ui.shot('net-worth');
    expect(await ui.a11y('net worth')).toBe(0);

    await page.getByRole('button', { name: '3 months' }).click();
    await expect(page.getByRole('button', { name: '3 months' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    await expect(page.locator('table.trend-table tbody tr')).toHaveCount(4);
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
    await expect(page.getByRole('heading', { level: 1, name: 'Net worth' })).toBeVisible();
    ui.noErrors();
  });

  test('the administrator sees what live prices would send, and where', async ({ page, ui }) => {
    await page.goto('/admin');
    await openOptionalFeatures(page);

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
    await page.goto('/assets');

    await expect(page.getByTestId('asset-ast-0001').getByTestId('debt')).toContainText(
      /Yours outright\s*\$5,850\.00/,
    );
    await expect(
      page.getByRole('button', {
        name: /Add something|Update the value|Follow house prices|I sold it|Delete/,
      }),
    ).toHaveCount(0);
    await expect(page.getByRole('link', { name: /Estimate the value|I sold it/ })).toHaveCount(0);
    await ui.shot('assets-viewer');
    ui.noErrors();
  });

  test('sees net worth over time', async ({ page, ui }) => {
    await page.goto('/net-worth');

    await expect(page.getByTestId('net-worth-start')).toBeVisible();
    await page.getByRole('button', { name: 'Show as a table' }).click();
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
    await page.goto('/assets');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByTestId('asset-ast-0001')).toBeVisible();
    await ui.shot('assets-list-dark');
    expect(await ui.a11y('assets in dark')).toBe(0);
    await ui.noOverflow();

    await page.goto('/net-worth');
    await expect(page.getByTestId('net-worth-figure')).toBeVisible();
    await page.getByRole('button', { name: 'Show as a table' }).click();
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

    await expect(page.getByTestId('net-worth-start')).toBeVisible();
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

    await expect(page.getByTestId('net-worth-figure')).toBeVisible();
    await expect(page.locator('app-line-chart')).toHaveCount(0);
    await expect(page.getByTestId('net-worth-start')).toHaveCount(0);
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
 * Many gold and silver holdings (#100, #180): Metals over time first, then the Precious metals
 * group, folded because it holds more than four (0.9.1). Both viewports run (the config's `desktop` and `mobile` projects); the dark theme is its
 * own describe.
 */
for (const theme of ['light', 'dark'] as const) {
  test.describe(`assets, many metals, ${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      await mockApi(page, { session: 'owner', manyMetals: true });
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
    });

    test('Metals over time first, the holdings folded under their heading until opened', async ({
      page,
      ui,
    }) => {
      await page.goto('/assets');
      await expect(page.getByRole('heading', { name: 'Metals over time' })).toBeVisible();
      if (theme === 'dark') {
        await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
      }
      // More than four holdings: the group starts folded, so the charts stay in reach (0.9.1).
      const metals = page.locator('#group-toggle-metals');
      await expect(metals).toHaveAttribute('aria-expanded', 'false');
      await expect(page.locator('.asset-link', { hasText: 'Gold lot 12' })).toBeHidden();
      await ui.shot(`assets-metals-folded-${theme}`);
      await metals.click();
      await expect(page.locator('.asset-link', { hasText: 'Gold lot 12' })).toBeVisible();
      await expect(page.getByRole('button', { name: /^Gold 13 holdings/ })).toHaveCount(0);

      await ui.shot(`assets-metals-${theme}`);
      expect(await ui.a11y(`assets, many metals, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });
  });
}
