import type { Page } from '@playwright/test';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Home: `docs/features/dashboard.md`, *Redesign (A)*.
 *
 * The browser's clock is the demo instant, 20 August 2026, because the fixtures describe August
 * and Home reads the device's own month. What it pins:
 *
 * - `/` lands on Home, whose `h1` is the hero's one sentence restating What's left (ADR-0040);
 * - each card restates its endpoint's own figures, in reading order, and opens its page;
 * - Coming up lists paychecks as well as bills;
 * - a `VIEWER` sees the same cards and the questions, and nothing to press but help;
 * - a household with no accounts is welcomed with three steps, not empty cards;
 * - both themes, both viewports.
 *
 * Answering on Home (ADR-0085), its Undo and the account balance that follows are in
 * `needs-you.spec.ts`; the matched line is in `bank-pairs.spec.ts`.
 */
const DEMO_NOW = new Date('2026-08-20T12:00:00Z');
const DEMO_TODAY = '2026-08-20';
const COVERED = "You're covered for August, with $25.90 still free.";

async function open(page: Page, heading = COVERED): Promise<void> {
  await page.clock.setFixedTime(DEMO_NOW);
  await page.goto('/');
  await expect(page).toHaveURL(/\/home$/);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(heading);
}

const card = (page: Page, name: string) => page.getByRole('region', { name, exact: true });
const wide = (page: Page) => (page.viewportSize()?.width ?? 0) >= 768;

const CARDS = ['Needs you', 'Coming up', 'Envelopes', 'Spending by category', 'Goals and debt', 'Accounts'];

test.describe('home, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', today: DEMO_TODAY });
  });

  test('Home comes first in the navigation, at every width (#91)', async ({ page, ui }) => {
    await open(page);
    if (wide(page)) {
      // The sidebar (phase 1) names every place; Needs you carries its count.
      const nav = page.getByRole('navigation', { name: 'Main' });
      await expect(nav.getByRole('link').first()).toHaveText('Home');
      await expect(nav.getByRole('link', { name: /Needs you/ })).toBeVisible();
      return;
    }
    // The phone's bar: four places and More, on one row.
    const bar = page.getByRole('navigation', { name: 'Places' });
    await expect(bar.getByRole('link')).toHaveText(['Home', 'Transactions', 'Budget', 'Accounts']);
    const tops = await bar
      .locator(':scope > a, :scope > button')
      .evaluateAll((els) => els.map((el) => Math.round(el.getBoundingClientRect().top)));
    expect(new Set(tops).size).toBe(1);

    await bar.getByRole('button', { name: 'More' }).click();
    await expect(page.getByRole('dialog')).toBeVisible();
    await ui.shot('nav-more-open');
    expect(await ui.a11y('nav, More open')).toBe(0);
    ui.noErrors();
  });

  test('lands on Home and shows every card from the demo household', async ({ page, ui }) => {
    await open(page);

    // The hero: the summary's own figures, and no other.
    const main = page.getByRole('main');
    await expect(main.getByText('Good afternoon, Alex · Thursday, August 20')).toBeVisible();
    await expect(main.getByText('Bills, envelopes, debt payments and goals are already counted.')).toBeVisible();
    await expect(main.getByText('11 days to go.')).toBeVisible();
    await expect(main.getByRole('definition').filter({ hasText: '$3,640.00' })).toBeVisible();
    await expect(main.getByRole('definition').filter({ hasText: '$608.00 of $2,301.10' })).toBeVisible();
    await expect(page.getByRole('complementary', { name: 'Weekly check-in' }).getByRole('link', { name: 'Start now' })).toBeVisible();

    // Overdue first, then the next two weeks; paychecks too, signed in.
    const comingUp = card(page, 'Coming up').getByRole('listitem');
    await expect(comingUp).toHaveCount(5);
    await expect(comingUp.nth(0)).toContainText('Council tax');
    await expect(comingUp.nth(0)).toContainText('Overdue');
    await expect(comingUp.nth(1)).toContainText('Tomorrow');
    await expect(comingUp.filter({ hasText: 'Salary' })).toContainText('+$3,200.00');
    await expect(comingUp.filter({ hasText: 'Salary' })).toContainText('into Everyday Checking');
    await expect(card(page, 'Coming up').getByText('Council tax', { exact: true })).toHaveAttribute('dir', 'auto');

    await expect(card(page, 'Envelopes').getByRole('listitem').first()).toContainText('Over by $11.20');
    await expect(card(page, 'Envelopes').getByRole('link', { name: 'All 4' })).toHaveAttribute('href', '/budget');

    // The report's own figures: August so far, July's total, the rows in the server's order.
    const spending = card(page, 'Spending by category');
    await expect(spending).toContainText('$1,872.65 spent so far in August');
    await expect(spending).toContainText('July 2026: $1,943.10 in all');
    await expect(spending.getByRole('link', { name: '$92.15 needs a category (1)' })).toHaveAttribute(
      'href',
      '/transactions?filter=uncategorised',
    );

    const goalsDebt = card(page, 'Goals and debt');
    await expect(goalsDebt.getByRole('link', { name: /Japan/ })).toHaveAttribute('href', /^\/goals\/.+/);
    await expect(goalsDebt).toContainText('Reached');
    await expect(goalsDebt).toContainText('Debt-free April 2029');
    await expect(goalsDebt).toContainText('$26,480.00 owed across 3 debts');

    await expect(card(page, 'Accounts')).toContainText('$2,480.15');
    await expect(card(page, 'Accounts')).toContainText('By hand');
    await expect(card(page, 'Accounts')).not.toContainText(/total/i);

    await ui.shot('home');
    expect(await ui.a11y('home')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('reads in one order at every width: the hero, then the cards, left column first', async ({
    page,
  }) => {
    await open(page);
    const box = async (name: string) => (await card(page, name).boundingBox())!;
    const hero = (await page.getByRole('heading', { level: 1 }).boundingBox())!;
    const [needs, comingUp, spending, goals] = [
      await box('Needs you'),
      await box('Coming up'),
      await box('Spending by category'),
      await box('Goals and debt'),
    ];
    expect(hero.y).toBeLessThan(needs.y);
    expect(needs.y).toBeLessThan(comingUp.y);
    expect(comingUp.y).toBeLessThan(spending.y);
    if (wide(page)) {
      expect(goals.x).toBeGreaterThan(needs.x);
      expect(goals.y).toBeLessThan(comingUp.y);
    }
    // The DOM order is the visual order: no card is moved with CSS order.
    const headings = await page.locator('app-home-card h2').allTextContents();
    const at = (name: string) => headings.findIndex((h) => h.includes(name));
    for (const [before, after] of CARDS.slice(1).map((name, i) => [CARDS[i], name])) {
      expect(at(before)).toBeLessThan(at(after));
    }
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
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(COVERED);
    await spending.getByRole('button', { name: 'Try again' }).click();
    await expect(spending).toContainText('$1,872.65 spent so far in August');
  });

  test('opens a card’s own page from its heading', async ({ page }) => {
    await open(page);
    await card(page, 'Envelopes').getByRole('link', { name: 'Envelopes', exact: true }).click();
    await expect(page).toHaveURL(/\/budget$/);
  });
});

test.describe('home, as a viewer', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'viewer', today: DEMO_TODAY });
  });

  test('sees every card and the questions, with nothing to press but help', async ({ page, ui }) => {
    await open(page);

    for (const name of CARDS) {
      await expect(card(page, name)).toBeVisible();
    }
    await expect(card(page, 'Needs you').getByRole('listitem').first()).toBeVisible();
    const prompt = page.getByRole('complementary', { name: 'Weekly check-in' });
    await expect(prompt.getByRole('link', { name: 'Open' })).toBeVisible();
    // The update notice's Dismiss and the hero's help: Home offers a viewer nothing to write with.
    await expect(
      page
        .getByRole('main')
        .getByRole('button')
        .filter({ hasNotText: 'Dismiss' })
        .and(page.locator(':not(app-help-toggle *)')),
    ).toHaveCount(0);

    await ui.shot('home-viewer');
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
    await expect(card(page, 'Goals and debt')).toContainText('$26,480.00');

    await ui.shot('home-dark');
    expect(await ui.a11y('home, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the More menu stays legible', async ({ page, ui }) => {
    test.skip(wide(page), 'The sidebar has no More menu; it is the phone bar’s.');
    await open(page);
    await page.getByRole('navigation', { name: 'Places' }).getByRole('button', { name: 'More' }).click();
    await expect(page.getByRole('dialog')).toBeVisible();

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
    '/api/income': { content: [], total: zero, currency: 'USD' },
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

  test('welcomes them with three steps instead of empty cards', async ({ page, ui }) => {
    await open(page, 'Welcome, Alex');
    const steps = page.getByRole('main').getByRole('list').first().getByRole('listitem');
    await expect(steps).toHaveCount(3);
    await expect(steps.first().getByRole('link').first()).toHaveAttribute('href', /\/accounts/);
    await expect(page.getByText('Your numbers stay on your server.')).toBeVisible();
    await expect(card(page, 'Coming up')).toHaveCount(0);

    await ui.shot('home-welcome');
    expect(await ui.a11y('home, welcome')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('once an account exists, each card says it is empty and the debt line is gone', async ({
    page,
    ui,
  }) => {
    await page.route(
      (url) => url.pathname === '/api/accounts',
      (route) =>
        route.fulfill({
          json: {
            content: [
              {
                id: 'acc-new',
                name: 'Checking',
                type: 'CHECKING',
                currency: 'USD',
                openingBalance: '0.00',
                balance: '0.00',
                archived: false,
                lastFour: null,
                version: 0,
              },
            ],
            page: 0,
            size: 50,
            totalElements: 1,
            totalPages: 1,
          },
        }),
    );
    await open(page, 'Nothing planned for August yet.');

    await expect(page.getByRole('link', { name: 'Add a paycheck' })).toBeVisible();
    await expect(card(page, 'Coming up')).toContainText('Nothing due in the next two weeks');
    await expect(card(page, 'Envelopes')).toContainText('No envelopes for August');
    await expect(card(page, 'Envelopes').getByRole('link', { name: /^All/ })).toHaveCount(0);
    await expect(card(page, 'Spending by category')).toContainText('No spending yet in August');
    await expect(card(page, 'Goals and debt')).toContainText('No goals yet');
    await expect(card(page, 'Goals and debt')).not.toContainText('owed');

    await ui.shot('home-empty');
    expect(await ui.a11y('home, empty')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});
