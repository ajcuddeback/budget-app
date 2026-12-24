import type { Page } from '@playwright/test';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Home: `docs/features/dashboard.md`.
 *
 * The browser's clock is the demo instant, 20 August 2026, because the fixtures describe August
 * and Home reads the device's own month. What it pins:
 *
 * - `/` lands on Home, and Home is first in the nav, which is the phone's four places and More;
 * - each card restates its endpoint's own figures and opens its page;
 * - a `VIEWER` sees the same cards, and the check-in button reads **Open**;
 * - every empty state, from a household that has set nothing up;
 * - both themes, both viewports.
 */
const DEMO_NOW = new Date('2026-08-20T12:00:00Z');
const DEMO_TODAY = '2026-08-20';

async function open(page: Page): Promise<void> {
  await page.clock.setFixedTime(DEMO_NOW);
  await page.goto('/');
  await expect(page).toHaveURL(/\/home$/);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('August 2026 · day 20 of 31');
}

const card = (page: Page, name: string) => page.getByRole('region', { name, exact: true });

const CARDS = [
  "What's left",
  'Spending by category',
  'Coming up',
  'Envelopes',
  'Accounts',
  'Goals',
  'Debt',
];

test.describe('home, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', today: DEMO_TODAY });
  });

  test('the bar is the phone\'s four places and More, on one row (#91)', async ({ page, ui }) => {
    await open(page);
    const nav = page.getByRole('navigation', { name: 'Main' });

    await expect(nav.getByRole('link')).toHaveText(['Home', 'Transactions', 'Budget', 'Accounts']);
    const tops = await nav
      .locator(':scope > a, :scope > details > summary')
      .evaluateAll((els) => els.map((el) => Math.round(el.getBoundingClientRect().top)));
    expect(new Set(tops).size).toBe(1);

    await nav.getByText('More', { exact: true }).click();
    await expect(nav.getByRole('link', { name: 'Planner' })).toBeVisible();
    await ui.shot('nav-more-open');
    expect(await ui.a11y('nav, More open')).toBe(0);

    await page.keyboard.press('Escape');
    await expect(nav.getByRole('link', { name: 'Planner' })).toBeHidden();

    await nav.getByText('More', { exact: true }).click();
    await nav.getByRole('link', { name: 'Check-in' }).click();
    await expect(page).toHaveURL(/\/check-in$/);
    await expect(nav.getByRole('link', { name: 'Check-in' })).toBeHidden();
    ui.noErrors();
  });

  test('lands on Home and shows every card from the demo household', async ({ page, ui }) => {
    await open(page);

    await expect(
      page.getByRole('navigation', { name: 'Main' }).getByRole('link').first(),
    ).toHaveText('Home');
    const prompt = page.getByRole('complementary', { name: 'Weekly check-in' });
    await expect(prompt).toContainText('3 charges waiting on a category.');
    await expect(prompt.getByRole('link', { name: 'Start now' })).toBeVisible();

    // The summary's own figures, as Bills & Income shows them.
    await expect(card(page, "What's left")).toContainText('$25.90');
    await expect(card(page, "What's left")).toContainText('$608.00 of $2,301.10 still to pay');
    // Overdue first, then the next two weeks, reaching into September.
    const comingUp = card(page, 'Coming up').getByRole('listitem');
    await expect(comingUp).toHaveCount(3);
    await expect(comingUp.nth(0)).toContainText('Council tax');
    await expect(comingUp.nth(0)).toContainText('Overdue');
    await expect(comingUp.nth(1)).toContainText('Tomorrow');
    await expect(card(page, 'Coming up').getByText('Council tax', { exact: true })).toHaveAttribute(
      'dir',
      'auto',
    );
    await expect(card(page, 'Envelopes').getByRole('listitem').first()).toContainText(
      'Over by $11.20',
    );
    // The report's own figures: August so far, July's total, the rows in the server's order.
    const spending = card(page, 'Spending by category');
    await expect(spending).toContainText('$1,872.65 spent so far in August 2026');
    await expect(spending).toContainText('July 2026: $1,943.10 in all');
    const spendingRows = spending.getByRole('list', {
      name: 'Spending by category in August 2026, largest first',
    });
    await expect(spendingRows.getByRole('listitem')).toHaveCount(4);
    await expect(spendingRows.getByRole('listitem').first()).toContainText('Bills');
    await expect(spendingRows.getByRole('listitem').first()).toContainText('$1,578.30');
    await expect(spendingRows.getByText('Bills', { exact: true })).toHaveAttribute('dir', 'auto');
    await expect(
      spending.getByRole('link', { name: '$92.15 needs a category (1)' }),
    ).toHaveAttribute('href', '/transactions?filter=uncategorised');
    await expect(spending.getByRole('link', { name: 'Spending by category' })).toHaveAttribute(
      'href',
      '/insights',
    );
    await expect(card(page, 'Accounts')).toContainText('$2,480.15');
    await expect(card(page, 'Accounts')).not.toContainText(/total/i);
    await expect(card(page, 'Goals').getByRole('link').nth(1)).toHaveAttribute(
      'href',
      /^\/goals\/.+/,
    );
    await expect(card(page, 'Debt')).toContainText('$26,480.00');
    await expect(card(page, 'Debt')).toContainText('owed · 3 debts');
    await expect(card(page, 'Debt')).toContainText('Debt-free April 2029');

    await ui.shot('home');
    expect(await ui.a11y('home')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test("puts Spending by category under What's left, in reading order, at every width", async ({
    page,
  }) => {
    await open(page);

    const box = async (name: string) => (await card(page, name).boundingBox())!;
    const [left, spending, comingUp, accounts] = [
      await box("What's left"),
      await box('Spending by category'),
      await box('Coming up'),
      await box('Accounts'),
    ];
    // Same column as What's left, directly below it, above Coming up.
    expect(spending.x).toBe(left.x);
    expect(left.y).toBeLessThan(spending.y);
    expect(spending.y).toBeLessThan(comingUp.y);
    const wide = (page.viewportSize()?.width ?? 0) >= 768;
    if (wide) expect(accounts.x).toBeGreaterThan(spending.x);

    // The DOM order is the visual order: no card is moved with CSS order.
    const headings = await page.locator('app-home-card h2').allTextContents();
    const at = (name: string) => headings.findIndex((h) => h.includes(name));
    expect(at("What's left")).toBeLessThan(at('Spending by category'));
    expect(at('Spending by category')).toBeLessThan(at('Coming up'));
  });

  test('shows six rows and a link to the rest, and names other currencies', async ({
    page,
    ui,
  }) => {
    const row = (id: string, name: string, spending: string) => ({
      categoryId: id,
      name,
      archived: false,
      spending,
      comparedSpending: '0.0000',
      change: null,
      share: '0.1000',
      direct: spending,
      children: [],
    });
    const categories = [
      'Bills',
      'Groceries',
      'Transport',
      'Eating Out',
      'Fuel',
      'Gifts',
      'Pets',
    ].map((name, index) => row(`c${index}`, name, `${700 - index * 100}.0000`));
    await page.route(
      (url) => url.pathname === '/api/reports/spending-by-category',
      (route) =>
        route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({
            from: '2026-08',
            to: '2026-08',
            comparedFrom: '2026-07',
            comparedTo: '2026-07',
            complete: false,
            baseCurrency: 'USD',
            currencies: [
              {
                currency: 'USD',
                spending: '2800.0000',
                comparedSpending: '0.0000',
                categories,
                uncategorised: { spending: '0.0000', count: 0 },
              },
              {
                currency: 'EUR',
                spending: '40.0000',
                comparedSpending: '0.0000',
                categories: [],
                uncategorised: { spending: '0.0000', count: 0 },
              },
            ],
          }),
        }),
    );
    await open(page);

    const spending = card(page, 'Spending by category');
    await expect(spending.getByRole('listitem')).toHaveCount(6);
    await expect(spending).not.toContainText('Pets');
    await expect(spending).not.toContainText('in all');
    await expect(spending).toContainText('and spending in 1 other currency');
    await expect(spending.getByRole('link', { name: 'All categories (7)' })).toHaveAttribute(
      'href',
      '/insights',
    );
    await ui.shot('home-spending-more');
    ui.noErrors();
  });

  test('fails the spending card alone and Try again recovers it', async ({ page }) => {
    let failures = 1;
    await page.route(
      (url) => url.pathname === '/api/reports/spending-by-category',
      (route) =>
        failures-- > 0
          ? route.fulfill({
              status: 500,
              contentType: 'application/problem+json',
              body: JSON.stringify({ title: 'Server error', status: 500 }),
            })
          : route.fallback(),
    );
    await open(page);

    const spending = card(page, 'Spending by category');
    await expect(spending).toContainText("Couldn't load this.");
    await expect(card(page, "What's left")).toContainText('$25.90');
    await spending.getByRole('button', { name: 'Try again' }).click();
    await expect(spending).toContainText('$1,872.65 spent so far in August 2026');
  });

  test('opens a card’s own page from its heading', async ({ page }) => {
    await open(page);
    await card(page, 'Envelopes').getByRole('link', { name: 'Envelopes', exact: true }).click();
    await expect(page).toHaveURL(/\/envelopes$/);
  });
});

test.describe('home, as a viewer', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'viewer', today: DEMO_TODAY });
  });

  test('sees every card, no write control, and a check-in to open', async ({ page, ui }) => {
    await open(page);

    for (const name of CARDS) {
      await expect(card(page, name)).toBeVisible();
    }
    const prompt = page.getByRole('complementary', { name: 'Weekly check-in' });
    await expect(prompt.getByRole('link', { name: 'Open' })).toBeVisible();
    // Only the update notice's Dismiss: Home itself offers a viewer nothing to write with.
    await expect(
      page.getByRole('main').getByRole('button').filter({ hasNotText: 'Dismiss' }),
    ).toHaveCount(0);

    ui.noErrors();
  });
});

test.describe('home, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', today: DEMO_TODAY });
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  });

  test('every card stays legible', async ({ page, ui }) => {
    await open(page);
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(card(page, 'Debt')).toContainText('$26,480.00');

    await ui.shot('home-dark');
    expect(await ui.a11y('home, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the More menu stays legible', async ({ page, ui }) => {
    await open(page);
    await page.getByRole('navigation', { name: 'Main' }).getByText('More', { exact: true }).click();

    await ui.shot('nav-more-open-dark');
    expect(await ui.a11y('nav, More open, dark')).toBe(0);
  });
});

/** A household that has set nothing up: every read answers, and answers empty. */
async function serveEmpty(page: Page): Promise<void> {
  const zero = '0.0000';
  const none = { content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 };
  const bodies: Record<string, unknown> = {
    '/api/bills': { content: [], total: zero, outstanding: zero, overdue: zero, currency: 'USD' },
    '/api/envelopes': {
      ...none,
      size: 200,
      totalAllocated: zero,
      totalSpent: zero,
      totalRemaining: zero,
      currency: 'USD',
    },
    '/api/reports/spending-by-category': {
      from: '2026-08',
      to: '2026-08',
      comparedFrom: '2026-07',
      comparedTo: '2026-07',
      complete: false,
      baseCurrency: 'USD',
      currencies: [
        {
          currency: 'USD',
          spending: zero,
          comparedSpending: zero,
          categories: [],
          uncategorised: { spending: zero, count: 0 },
        },
      ],
    },
    '/api/accounts': none,
    '/api/goals': none,
    '/api/debt-plan': {
      strategy: 'AVALANCHE',
      currency: 'USD',
      monthlyAmount: zero,
      extraAmount: zero,
      minimums: zero,
      freedAmount: zero,
      freedFrom: [],
      debtCount: 0,
      mixedCurrency: false,
      currencies: [],
      version: 0,
    },
    '/api/periods/2026-08/summary': {
      period: '2026-08',
      income: zero,
      bills: zero,
      billsOutstanding: zero,
      billsOverdue: zero,
      envelopesAllocated: zero,
      owed: zero,
      debtCount: 0,
      debtMinimums: zero,
      debtMinimumsNotInBills: zero,
      goalsSetAside: zero,
      goalsCounted: 0,
      debtPlanExtra: null,
      debtPlanExtraExceedsLeft: false,
      left: zero,
      currency: 'USD',
    },
  };
  await page.route(
    (url) => Object.hasOwn(bodies, url.pathname),
    (route) =>
      route.request().method() === 'GET'
        ? route.fulfill({
            status: 200,
            contentType: 'application/json',
            body: JSON.stringify(bodies[new URL(route.request().url()).pathname]),
          })
        : route.fallback(),
  );
}

test.describe('home, for a household that has set nothing up', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', today: DEMO_TODAY });
    await serveEmpty(page);
  });

  test('says so in each card and hides the debt card', async ({ page, ui }) => {
    await open(page);

    await expect(card(page, "What's left")).toContainText('Nothing planned for August 2026 yet');
    await expect(card(page, 'Coming up')).toContainText('Nothing due in the next two weeks');
    await expect(card(page, 'Envelopes')).toContainText('No envelopes for August 2026');
    await expect(card(page, 'Spending by category')).toContainText(
      'No spending yet in August 2026',
    );
    await expect(card(page, 'Accounts')).toContainText('No accounts yet');
    await expect(card(page, 'Goals')).toContainText('No goals yet');
    await expect(card(page, 'Debt')).toHaveCount(0);

    await ui.shot('home-empty');
    expect(await ui.a11y('home, empty')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});
