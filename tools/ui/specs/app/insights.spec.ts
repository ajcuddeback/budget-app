import type { Page } from '@playwright/test';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Insights: `docs/features/reporting.md`, UI section.
 *
 * Every figure on this page is a GENERATED report, summed by the real application from the demo
 * ledger (`DemoFixtureIT`). So this spec asserts **structure and rules**, not particular figures:
 *
 * - the tiles, the bars and both category cards, both viewports, light and dark, with axe clean
 *   and no overflow;
 * - **a real table behind the bars**, one row per month; the bars themselves are hidden from
 *   assistive technology, and the unfinished month is said in words as well as hatched;
 * - "Compared with the month before" is about the **last complete** month, in amounts;
 * - the empty state and the currency switcher, from households of their own;
 * - a `VIEWER` sees exactly what an owner sees.
 *
 * The browser's clock is the demo instant, 20 August 2026: the page builds its ranges from the
 * device's own date, and the generated reports are for exactly the ranges asked on that day. A
 * range nobody generated is a loud 501 from the mock, which `ui.noErrors()` fails on.
 */
const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

async function open(page: Page): Promise<void> {
  await page.clock.setFixedTime(DEMO_NOW);
  await page.goto('/insights');
  await expect(page.getByRole('heading', { level: 1, name: 'Insights' })).toBeVisible();
}

const chartCard = (page: Page) => page.locator('section[aria-labelledby="insights-chart-heading"]');
const whereCard = (page: Page) => page.locator('section[aria-labelledby="insights-where-heading"]');
const comparedCard = (page: Page) =>
  page.locator('section[aria-labelledby="insights-compared-heading"]');

test.describe('insights, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
  });

  test('shows the tiles, the bars, where August went and July against June', async ({
    page,
    ui,
  }) => {
    await open(page);

    await expect(page.getByText('How your money moved over time.')).toBeVisible();
    await expect(page.getByTestId('insights-tile-kept')).toContainText('Kept a month, on average');
    await expect(page.getByTestId('insights-tile-so-far')).toContainText('August so far');
    await expect(page.getByRole('heading', { name: 'Coming in and going out' })).toBeVisible();
    await expect(chartCard(page).getByText("August isn't finished yet.")).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Where August went' })).toBeVisible();
    await expect(whereCard(page).getByText('Groceries')).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Compared with June' })).toBeVisible();
    await expect(
      comparedCard(page)
        .getByText(/(less|more) than June|Same as June/)
        .first(),
    ).toBeVisible();

    await ui.shot('insights');
    expect(await ui.a11y()).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  // redesign-a.md, decision 10: side by side when two fit (10 rem each), stacked when not, as the
  // phone app does. Both projects (1440 and Pixel 7's 412) fit two; a 320-wide window does not.
  test('puts the tiles side by side when two fit, and one under another when not', async ({
    page,
  }) => {
    await open(page);
    const kept = page.getByTestId('insights-tile-kept');
    const soFar = page.getByTestId('insights-tile-so-far');
    const top = async (tile: typeof kept) => (await tile.boundingBox())?.y ?? Number.NaN;

    expect(await top(soFar)).toBe(await top(kept));

    await page.setViewportSize({ width: 320, height: 800 });
    await expect.poll(async () => (await top(soFar)) > (await top(kept))).toBe(true);
  });

  test('keeps the bars out of the accessibility tree, and says the colours in words', async ({
    page,
    ui,
  }) => {
    await open(page);

    await expect(chartCard(page).locator('.bars')).toHaveAttribute('aria-hidden', 'true');
    await expect(chartCard(page).getByText('Coming in', { exact: true })).toBeVisible();
    await expect(chartCard(page).getByText('Going out', { exact: true })).toBeVisible();

    // For the person reading the screenshots: the chart with colour removed. The unfinished month
    // must still read as different (hatched), whatever the stylesheet says.
    await page.addStyleTag({ content: 'html { filter: grayscale(1); }' });
    await ui.shot('insights-greyscale');
    ui.noErrors();
  });

  test('has a real table behind the bars, one row per month', async ({ page, ui }) => {
    await open(page);

    await page.getByText('Show as a table').click();
    const table = chartCard(page).getByRole('table');
    await expect(table).toBeVisible();
    await expect(table.locator('caption')).toContainText('in USD');
    await expect(table.locator('tbody tr')).toHaveCount(12);
    await expect(table.getByRole('rowheader', { name: /August 2026 \(so far\)/ })).toBeVisible();

    await ui.shot('insights-figures');
    expect(await ui.a11y()).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('re-asks for six months when that range is pressed', async ({ page, ui }) => {
    await open(page);

    await page.getByRole('button', { name: '6 months' }).click();
    await expect(page.getByRole('button', { name: '6 months' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    await page.getByText('Show as a table').click();
    await expect(chartCard(page).locator('tbody tr')).toHaveCount(6);

    await ui.shot('insights-six-months');
    ui.noErrors();
  });

  test('opens a category to what is inside it', async ({ page, ui }) => {
    await open(page);

    await page.getByRole('button', { name: "Show what's in Bills" }).click();
    await expect(whereCard(page).getByText('Rent')).toBeVisible();

    await ui.shot('insights-children');
    expect(await ui.a11y()).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('downloads the figures as a CSV file named from the periods only', async ({ page, ui }) => {
    await open(page);

    await page.getByText('Show as a table').click();
    const download = page.waitForEvent('download');
    await page.getByRole('button', { name: /Download CSV of income and spending/ }).click();
    expect((await download).suggestedFilename()).toBe(
      'budget-owl-income-and-spending-2025-09-2026-08.csv',
    );
    ui.noErrors();
  });

  test('points the "needs a category" link at the ledger’s queue', async ({ page, ui }) => {
    await open(page);

    await whereCard(page)
      .getByRole('link', { name: /needs a category/ })
      .click();
    await expect(page).toHaveURL(/\/transactions\?filter=uncategorised$/);
    // The chip, not a row: a row's name also says "Needs a category".
    await expect(page.getByRole('button', { name: /^Needs a category( · \d+)?$/ })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    ui.noErrors();
  });
});

test.describe('insights, in the dark theme', () => {
  test('keeps the tiles, the bars and both cards legible', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner' });
    await open(page);
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');

    await ui.shot('insights-dark');
    expect(await ui.a11y()).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('insights, as a viewer', () => {
  test('shows every figure an owner sees', async ({ page, ui }) => {
    await mockApi(page, { session: 'viewer' });
    await open(page);

    await expect(page.getByRole('heading', { name: 'Coming in and going out' })).toBeVisible();
    await expect(page.getByRole('button', { name: /Download CSV/ }).first()).toBeVisible();

    await ui.shot('insights-viewer');
    ui.noErrors();
  });
});

test.describe('insights, with nothing recorded', () => {
  test('says so, rather than drawing empty bars and a zero average', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', reports: 'empty' });
    await open(page);

    await expect(page.getByTestId('insights-empty')).toHaveText(
      'Nothing to show yet. Insights fill in after a month.',
    );
    await expect(page.getByRole('heading', { name: 'Coming in and going out' })).toHaveCount(0);
    await expect(page.getByTestId('insights-tile-kept')).toHaveCount(0);

    await ui.shot('insights-empty');
    expect(await ui.a11y()).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('insights, with two currencies', () => {
  test('switches between two complete reports and never combines them', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', reports: 'two-currencies' });
    await open(page);

    const usd = page.getByRole('button', { name: 'USD', exact: true });
    await expect(usd).toHaveAttribute('aria-pressed', 'true');
    await page.getByRole('button', { name: 'EUR', exact: true }).click();
    await expect(page.getByRole('button', { name: 'EUR', exact: true })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    await expect(page.getByText(/€/).first()).toBeVisible();

    await ui.shot('insights-two-currencies');
    expect(await ui.a11y()).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});
