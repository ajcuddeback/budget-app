import type { Page } from '@playwright/test';
import { DEMO_ACCOUNTS, DEMO_PROBLEMS } from '../../fixtures/demo-data.js';
import { mockApi } from '../../helpers/mock-api.js';
import { mockBank } from '../../helpers/mock-bank.js';
import { expect, test } from '../../helpers/ui-test.js';
import { accountMenu, openAccountMenu, showAccountTab } from '../../helpers/account-menu.js';

/**
 * The accounts screen: `docs/features/accounts.md`, UI section and *Redesign (A), 0.9.0*.
 *
 * Three of these assertions are the feature's rules rather than UI taste, and are here so a
 * later redesign cannot quietly drop them:
 *
 * - **Never totalled across currencies** (ADR-0022). The currency card shows the server's figure
 *   for the base currency and only names the accounts in another one. `noCrossCurrencyTotal`
 *   looks for the combined figure anywhere on the page, because the way this rule gets broken is
 *   somebody adding a "Total" row that looks tidy.
 * - **The empty state is a first run, not a fault.** It is the state most users see first and
 *   the one nobody screenshots, so it is checked in both viewports and in the dark theme.
 * - **A VIEWER is offered nothing to write.** No Add, no Check now, no row pills, no menus. The
 *   server refuses them anyway; the UI's job is not to offer a button that is going to be refused.
 */

/** The first-run answer: the same page shape, with nothing in it. */
const NO_ACCOUNTS = { content: [], page: 0, size: 200, totalElements: 0, totalPages: 0 };

/** Every active balance added up regardless of currency — the figure that must never appear. */
const FORBIDDEN_CROSS_CURRENCY_TOTAL = '9,481.71';

/** The server's `accounts` figure from `GET /api/net-worth`: the USD accounts, and only those. */
const USD_ACCOUNTS = '$8,281.71';

/** Answer `GET /api/accounts` with something other than the fixtures, leaving the rest mocked. */
async function serveAccounts(page: Page, body: unknown): Promise<void> {
  await page.route(
    (url) => url.pathname === '/api/accounts',
    (route) =>
      route.request().method() === 'GET'
        ? route.fulfill({
            status: 200,
            contentType: 'application/json',
            body: JSON.stringify(body),
          })
        : route.fallback(),
  );
}

/**
 * Nothing on the page adds two currencies together.
 *
 * Checked two ways, because either on its own is weak: the combined figure must not be printed,
 * and nothing may be labelled a total, except a foreign account's own line saying it is kept
 * apart from the base currency's totals.
 */
async function noCrossCurrencyTotal(page: Page): Promise<void> {
  const shown = await page.getByRole('main').innerText();
  expect(shown, 'a cross-currency total is on the page').not.toContain(
    FORBIDDEN_CROSS_CURRENCY_TOTAL,
  );
  expect(
    shown.replace(/kept apart from [A-Z]{3} totals/g, ''),
    'something is labelled as a total',
  ).not.toMatch(/total/i);
}

/** A type tab's panel, by the tab that names it (0.9.1). */
function panel(page: Page, name: string) {
  return page.getByRole('tabpanel', { name });
}

/** Opens a type tab. */
async function openTypeTab(page: Page, name: string): Promise<void> {
  await page.getByRole('tab', { name }).click();
  await expect(page.getByRole('tab', { name })).toHaveAttribute('aria-selected', 'true');
}

/** Below 64rem the page is one column, the currency card first and no mascot note. */
function isPhone(page: Page): boolean {
  return (page.viewportSize()?.width ?? 0) < 1024;
}

test.describe('accounts, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    // The fixtures' own day: a "By hand · August 20" chip reads with a year once the real
    // clock is in a later year.
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await mockApi(page, { session: 'owner' });
  });

  test('groups the accounts by how they stay up to date, and totals nothing across currencies', async ({
    page,
    ui,
  }) => {
    await page.goto('/accounts');

    await expect(page.getByRole('heading', { name: 'Accounts', level: 1 })).toBeVisible();
    await expect(
      page.getByText('Where your money sits, and how each one stays up to date.'),
    ).toBeVisible();
    await expect(page.getByRole('button', { name: 'Add an account' })).toBeVisible();

    // The type tabs: only those that hold something, the first open (accounts.md, Tabs by type).
    await expect(page.getByRole('tab')).toHaveText(['Cash & savings', 'Credit cards', 'Loans']);
    await expect(page.getByRole('tab', { name: 'Cash & savings' })).toHaveAttribute(
      'aria-selected',
      'true',
    );
    await expect(page.getByRole('tab', { name: 'Investments' })).toHaveCount(0);

    // A server with no bank connections: nothing is linked, so every row says By hand.
    const cash = panel(page, 'Cash & savings');
    await expect(cash.getByText('Current accounts, savings and cash.')).toBeVisible();
    await expect(cash.getByRole('listitem').filter({ hasText: /\$|€/ })).toHaveCount(3);
    // Name and digits composed, type named in words, balance in the account's own currency.
    await expect(cash.getByText('Everyday Checking •4417')).toBeVisible();
    await expect(cash.getByText('Current account', { exact: true })).toBeVisible();
    await expect(cash.getByText('Savings · in EUR, kept apart from USD totals')).toBeVisible();
    await expect(cash.getByText('€1,200.00')).toBeVisible();
    await expect(cash.getByRole('link', { name: /^Add spending\s/ })).toHaveCount(3);
    await expect(
      cash.getByRole('link', { name: /Import a statement\s+Everyday Checking/ }),
    ).toBeVisible();
    await expect(
      cash.getByRole('button', { name: /Update the balance\s+Emergency Fund/ }),
    ).toBeVisible();
    await expect(accountMenu(page, 'Berlin Savings')).toBeVisible();
    await expect(page.getByText('Travel Card •8820')).toBeHidden();
    // The card's own tab once it is chosen: what it owes, its terms, and Pay this card.
    // The By hand chips: dated where the account has a row, plain where it has none.
    const chips = (scope: ReturnType<typeof panel>) => scope.getByText(/^By hand( · .+)?$/);
    const cashChips = await chips(cash).allInnerTexts();

    await ui.shot('accounts-list');

    await openTypeTab(page, 'Credit cards');
    const cards = panel(page, 'Credit cards');
    await expect(cash).toBeHidden();
    await expect(cards.getByText('Credit card · you owe $318.44')).toBeVisible();
    await expect(cards.getByText('-$318.44')).toBeVisible();
    await expect(cards.getByText('Due on day 28 · 22.9% APR')).toBeVisible();
    await expect(cards.getByRole('link', { name: /Pay this card\s+Travel Card/ })).toBeVisible();
    const cardChips = await chips(cards).allInnerTexts();
    expect([...cashChips, ...cardChips].filter((chip) => chip === 'By hand')).toHaveLength(1);
    expect([...cashChips, ...cardChips].join('|')).toMatch(/By hand · August 20(, 2026)?/);
    expect([...cashChips, ...cardChips].join('|')).toMatch(/By hand · August 9(, 2026)?/);
    await ui.shot('accounts-cards');

    // Loans: the debts, what each costs a month, where its balance comes from, and the plan.
    await openTypeTab(page, 'Loans');
    const owed = panel(page, 'Loans');
    await expect(owed.getByRole('link', { name: 'Debt plan' })).toBeVisible();
    await expect(owed.getByRole('link', { name: 'Car loan', exact: true })).toBeVisible();
    await expect(owed.getByText('Ally · 6.4% · $342.00 a month')).toBeVisible();
    await expect(owed.getByText('$10,650.00')).toBeVisible();
    await expect(owed.getByText(/^By hand · /).first()).toBeVisible();
    await ui.shot('accounts-loans');
    expect(await ui.a11y('accounts, loans tab')).toBe(0);

    // The choice is kept for the session: back on the page, Loans is still open.
    await page.reload();
    await expect(page.getByRole('tab', { name: 'Loans' })).toHaveAttribute('aria-selected', 'true');
    await openTypeTab(page, 'Cash & savings');
    const hand = cash;

    // The currency card: the server's figure for dollars, the euro account only named.
    const currency = page.getByRole('region', { name: 'Accounts in USD' });
    await expect(currency.getByText(USD_ACCOUNTS)).toBeVisible();
    await expect(currency.getByText('Across 3 accounts.')).toBeVisible();
    await expect(
      currency.getByText("Berlin Savings is in another currency, so it's kept apart."),
    ).toBeVisible();
    await expect(
      currency.getByRole('link', { name: /Net worth, with what you own and owe/ }),
    ).toHaveAttribute('href', '/net-worth');
    // One card, for the base currency: a euro card beside it would invite adding the two.
    await expect(page.getByRole('region', { name: /^Accounts in / })).toHaveCount(1);
    // The old per-currency headings and subtotals are gone by design.
    await expect(page.getByRole('heading', { name: 'Euro (EUR)' })).toHaveCount(0);
    await expect(page.getByText(/Subtotal/)).toHaveCount(0);

    // Two columns on a wide screen, the currency card on the right with the mascot note under it;
    // one column on a phone, the currency card first and no mascot note.
    const mascot = page.getByRole('note').filter({ hasText: 'Linked or by hand?' });
    const cardBox = (await currency.boundingBox())!;
    const handBox = (await hand.boundingBox())!;
    if (isPhone(page)) {
      await expect(mascot).toBeHidden();
      expect(cardBox.y, 'the currency card comes first on a phone').toBeLessThan(handBox.y);
    } else {
      await expect(mascot).toBeVisible();
      expect(cardBox.x, 'the currency card sits right of the groups').toBeGreaterThan(
        handBox.x + handBox.width - 1,
      );
      expect(handBox.width, 'the groups take about two thirds').toBeGreaterThan(
        cardBox.width * 1.5,
      );
    }

    // The archived account is not among them until it is asked for.
    await expect(page.getByText('Old Joint Account •0041')).toHaveCount(0);

    await noCrossCurrencyTotal(page);

    expect(await ui.a11y('accounts, populated list')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('Add spending opens Add spending on that account', async ({ page, ui }) => {
    await page.goto('/accounts');
    await panel(page, 'Cash & savings')
      .getByRole('link', { name: /^Add spending\s+Emergency Fund/ })
      .click();

    const dialog = page.getByRole('dialog', { name: 'Add spending' });
    await expect(dialog).toBeVisible();
    await expect(dialog.getByLabel('Paid with')).toHaveValue('acc-0002');
    // ?do=add is dropped at once, so Back or a reload never opens the form again.
    await expect(page).not.toHaveURL(/do=add/);
    ui.noErrors();
  });

  test('a debt no bank sends is kept up in the open, from its own page', async ({ page, ui }) => {
    await page.goto('/accounts');
    await openTypeTab(page, 'Loans');
    const owed = panel(page, 'Loans');
    await owed.getByRole('link', { name: /^Update the balance\s+Car loan/ }).click();
    await expect(page).toHaveURL(/\/debt-plan\//);
    ui.noErrors();
  });

  test('the empty state is a first run: what to do, and one way to do it', async ({ page, ui }) => {
    await serveAccounts(page, NO_ACCOUNTS);
    await page.goto('/accounts');

    await expect(page.getByRole('heading', { name: 'No accounts yet' })).toBeVisible();
    await expect(page.getByText('Add one by hand, or link your bank to fill it in.')).toBeVisible();
    // One Add, in the empty card: the header's is not repeated above it.
    await expect(page.getByRole('button', { name: 'Add an account' })).toHaveCount(1);
    // This server has no bank connections, so linking one is not offered.
    await expect(page.getByRole('link', { name: 'Link a bank' })).toHaveCount(0);
    // A first run is not a fault: nothing here may be an alert or a zero-row list.
    await expect(page.getByRole('alert')).toHaveCount(0);
    // In the page itself: the desktop sidebar is a list of places.
    await expect(page.getByRole('main').getByRole('listitem')).toHaveCount(0);
    await noCrossCurrencyTotal(page);

    await ui.shot('accounts-empty');
    expect(await ui.a11y('accounts, empty')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the add dialog opens focused on the first field, and Escape returns focus to the button', async ({
    page,
    ui,
  }) => {
    await page.goto('/accounts');
    const opener = page.getByRole('button', { name: 'Add an account' });
    await opener.click();

    const dialog = page.getByRole('dialog', { name: 'Add an account' });
    await expect(dialog).toBeVisible();
    await expect(dialog.getByLabel('Name', { exact: true })).toBeFocused();
    // The household's base currency is the default, and it is a choice, never a conversion.
    await expect(dialog.getByLabel('Currency')).toHaveValue('USD');
    await expect(dialog.getByLabel('Type')).toHaveValue('CHECKING');
    await expect(dialog.getByText(/Nothing is ever converted behind your back/)).toBeVisible();

    await ui.shot('accounts-add-dialog');
    expect(await ui.a11y('accounts, add dialog')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();

    await page.keyboard.press('Escape');
    await expect(page.getByRole('dialog')).toHaveCount(0);
    await expect(opener).toBeFocused();
  });

  test('adds an account and says so, without converting anything', async ({ page, ui }) => {
    await page.goto('/accounts');
    await page.getByRole('button', { name: 'Add an account' }).click();

    const dialog = page.getByRole('dialog', { name: 'Add an account' });
    await dialog.getByLabel('Name', { exact: true }).fill('Holiday Fund');
    await dialog.getByLabel('Last four digits').fill('0190');
    await dialog.getByLabel('Type').selectOption('SAVINGS');
    // Below zero is a choice, so no keyboard needs a minus (#147); a typed one still works.
    await dialog.getByLabel('Opening balance').fill('-125.50');
    await expect(dialog.getByLabel('Opening balance')).toHaveValue('125.50');
    await expect(dialog.getByRole('radio', { name: 'Below zero (overdrawn)' })).toBeChecked();
    await dialog.getByRole('button', { name: 'Save account' }).click();

    await expect(page.getByText('Account added.')).toBeVisible();
    await expect(page.getByText('Holiday Fund •0190')).toBeVisible();
    await ui.shot('accounts-added');
    ui.noErrors();
  });

  test('the edit dialog opens on the account that was clicked, with its own figures', async ({
    page,
    ui,
  }) => {
    await page.goto('/accounts');
    // Edit is in the account's one menu; closing the dialog hands focus back to that menu.
    await showAccountTab(page, 'Travel Card');
    const opener = accountMenu(page, 'Travel Card');
    await opener.click();
    await page.getByRole('button', { name: /Edit\s+Travel Card/ }).click();

    const dialog = page.getByRole('dialog', { name: 'Edit account' });
    await expect(dialog.getByLabel('Name', { exact: true })).toHaveValue('Travel Card');
    await expect(dialog.getByLabel('Last four digits')).toHaveValue('8820');
    await expect(dialog.getByLabel('Type')).toHaveValue('CREDIT_CARD');
    // The string the server sent, unparsed — not a number that has been through a double. A card
    // is asked what it owed, so the figure shows without its sign, beside I owe this (#147).
    await expect(dialog.getByLabel('Owed when you started')).toHaveValue(
      DEMO_ACCOUNTS[2].openingBalance.replace(/^-/, ''),
    );
    await expect(dialog.getByRole('radio', { name: 'I owe this', exact: true })).toBeChecked();

    await ui.shot('accounts-edit-dialog');
    expect(await ui.a11y('accounts, edit dialog')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();

    await dialog.getByRole('button', { name: 'Cancel' }).click();
    await expect(page.getByRole('dialog')).toHaveCount(0);
    await expect(opener).toBeFocused();
  });

  test('archiving asks first and says what archiving does', async ({ page, ui }) => {
    await page.goto('/accounts');
    await openAccountMenu(page, 'Everyday Checking');
    await page.getByRole('button', { name: /Archive\s+Everyday Checking/ }).click();

    const confirm = page.getByRole('dialog', { name: 'Archive Everyday Checking?' });
    await expect(confirm).toBeVisible();
    await expect(confirm.getByText(/History is kept, but it leaves lists/)).toBeVisible();
    await ui.shot('accounts-archive-confirm');
    expect(await ui.a11y('accounts, archive confirm')).toBe(0);
    await ui.noOverflow();

    await confirm.getByRole('button', { name: 'Archive' }).click();
    await expect(page.getByText('That account has been archived.')).toBeVisible();
    const hand = panel(page, 'Cash & savings');
    await expect(hand.getByText('Emergency Fund', { exact: true }).first()).toBeVisible();
    await expect(hand.getByText('Everyday Checking •4417')).toHaveCount(0);
    await ui.shot('accounts-after-archive');
    ui.noErrors();
  });

  test('deleting asks first, says permanently, and offers archiving instead', async ({
    page,
    ui,
  }) => {
    await page.goto('/accounts');
    // Berlin Savings, because it is the one fixture account with no transactions — Delete is
    // offered only for an account with nothing to lose, and the server refuses the rest.
    await openAccountMenu(page, 'Berlin Savings');
    await page.getByRole('button', { name: /Delete\s+Berlin Savings/ }).click();

    const confirm = page.getByRole('dialog', { name: 'Delete Berlin Savings?' });
    await expect(confirm).toBeVisible();
    await expect(confirm.getByText(/Permanently/)).toBeVisible();
    await expect(confirm.getByText(/archive it instead/i)).toBeVisible();
    await ui.shot('accounts-delete-confirm');
    expect(await ui.a11y('accounts, delete confirm')).toBe(0);
    await ui.noOverflow();

    await confirm.getByRole('button', { name: 'Delete' }).click();
    await expect(page.getByText('That account has been deleted.')).toBeVisible();
    ui.noErrors();
  });

  test('a refused delete is explained beside the list and the list is left alone', async ({
    page,
    ui,
  }) => {
    await page.route(
      (url) => url.pathname === `/api/accounts/${DEMO_ACCOUNTS[3].id}`,
      (route) =>
        route.request().method() === 'DELETE'
          ? route.fulfill({
              status: 409,
              contentType: 'application/problem+json',
              body: JSON.stringify(DEMO_PROBLEMS.accountNotEmpty),
            })
          : route.fallback(),
    );
    await page.goto('/accounts');
    await openAccountMenu(page, 'Berlin Savings');
    await page.getByRole('button', { name: /Delete\s+Berlin Savings/ }).click();
    await page
      .getByRole('dialog', { name: 'Delete Berlin Savings?' })
      .getByRole('button', { name: 'Delete' })
      .click();

    await expect(page.getByRole('alert')).toContainText('Archive it instead');
    // Refused, so the row is still there: a failed write must not empty a list of money.
    // Scoped to the list, because the alert and the confirmation also name the account.
    await expect(
      panel(page, 'Cash & savings').getByRole('listitem').filter({ hasText: 'Berlin Savings' }),
    ).toHaveCount(1);
    await ui.shot('accounts-delete-refused');
    await ui.noOverflow();
  });

  test('reveals the archived accounts, muted, labelled, and counted in no figure', async ({
    page,
    ui,
  }) => {
    await page.goto('/accounts');

    const archived = page.getByRole('region', { name: 'Archived' });
    const toggle = archived.getByRole('button', { name: 'Show 1 archived' });
    await expect(toggle).toHaveAttribute('aria-expanded', 'false');
    await toggle.click();

    await expect(archived.getByText('Old Joint Account •0041')).toBeVisible();
    await expect(archived.getByText('Current account · Archived')).toBeVisible();
    // Still its own balance: archiving hides an account, it does not zero it.
    await expect(archived.getByText('$84.60')).toBeVisible();
    await expect(
      archived.getByRole('button', { name: /Bring back\s+Old Joint Account/ }),
    ).toBeVisible();
    // Revealing them moves no figure: the currency card still counts the three open dollar accounts.
    const currency = page.getByRole('region', { name: 'Accounts in USD' });
    await expect(currency.getByText(USD_ACCOUNTS)).toBeVisible();
    await expect(currency.getByText('Across 3 accounts.')).toBeVisible();
    // And it is not offered the open accounts' writes: no pills, only Bring back and Delete.
    await expect(archived.getByRole('link', { name: /^Import a statement/ })).toHaveCount(0);
    await expect(archived.locator('summary')).toHaveCount(0);
    await noCrossCurrencyTotal(page);

    await ui.shot('accounts-archived-shown');
    expect(await ui.a11y('accounts, archived shown')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('an account with history is offered no Delete, and a currency locked with the reason', async ({
    page,
    ui,
  }) => {
    // Straight from the fixtures now that they carry a ledger: Everyday Checking has
    // transactions (`empty: false`) and Berlin Savings has none. Both states are what the
    // server actually reports, rather than something this test arranges for itself.
    await page.goto('/accounts');

    // Delete would be refused, so it is not offered; archiving still is.
    await openAccountMenu(page, 'Everyday Checking');
    await expect(page.getByRole('button', { name: /Delete\s+Everyday Checking/ })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Archive\s+Everyday Checking/ })).toBeVisible();
    // The menu opens over the rows below rather than pushing them down.
    // Measured against the heading, so a scroll to bring the menu into view does not count.
    const heading = page.getByRole('heading', { name: 'Accounts', level: 1 });
    const below = page.getByRole('button', { name: 'Show 1 archived' });
    const gap = async () => (await below.boundingBox())!.y - (await heading.boundingBox())!.y;
    const before = await gap();
    await ui.shot('accounts-menu-open');
    expect(await ui.a11y('accounts, menu open')).toBe(0);
    await accountMenu(page, 'Everyday Checking').click();
    await expect(page.getByRole('button', { name: /Archive\s+Everyday Checking/ })).toBeHidden();
    expect(await gap(), 'opening the menu moved the rows').toBe(before);
    await openAccountMenu(page, 'Berlin Savings');
    await expect(page.getByRole('button', { name: /Delete\s+Berlin Savings/ })).toBeVisible();
    // One menu open at a time: opening Berlin's shut Everyday Checking's.
    await expect(page.getByRole('button', { name: /Archive\s+Everyday Checking/ })).toBeHidden();
    // Escape shuts it and hands focus back to its button.
    await page.keyboard.press('Escape');
    await expect(page.getByRole('button', { name: /Delete\s+Berlin Savings/ })).toBeHidden();
    await expect(accountMenu(page, 'Berlin Savings')).toBeFocused();

    await openAccountMenu(page, 'Everyday Checking');
    await page.getByRole('button', { name: /Edit\s+Everyday Checking/ }).click();
    const dialog = page.getByRole('dialog', { name: 'Edit account' });
    // Disabled with the reason beside it, never hidden: the person learns why.
    await expect(dialog.getByLabel('Currency')).toBeDisabled();
    await expect(
      dialog.getByText(/Currency can't change once there are transactions/),
    ).toBeVisible();

    await ui.shot('accounts-currency-locked');
    expect(await ui.a11y('accounts, currency locked')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('a concurrent edit stops and names what changed, rather than overwriting it', async ({
    page,
    ui,
  }) => {
    const theirs = {
      ...DEMO_ACCOUNTS[0],
      name: 'Everyday Current',
      openingBalance: '1700.00',
      balance: '2538.40',
      version: 9,
    };
    await page.route(
      (url) => url.pathname === `/api/accounts/${DEMO_ACCOUNTS[0].id}`,
      (route) => {
        const method = route.request().method();
        if (method === 'PATCH') {
          return route.fulfill({
            status: 409,
            contentType: 'application/problem+json',
            body: JSON.stringify(DEMO_PROBLEMS.staleVersion),
          });
        }
        if (method === 'GET') {
          return route.fulfill({
            status: 200,
            contentType: 'application/json',
            body: JSON.stringify(theirs),
          });
        }
        return route.fallback();
      },
    );
    await page.goto('/accounts');
    await openAccountMenu(page, 'Everyday Checking');
    await page.getByRole('button', { name: /Edit\s+Everyday Checking/ }).click();

    const dialog = page.getByRole('dialog', { name: 'Edit account' });
    await dialog.getByLabel('Name', { exact: true }).fill('Everyday Spending');
    await dialog.getByRole('button', { name: 'Save account' }).click();

    await expect(dialog.getByText('Somebody else saved first')).toBeVisible();
    await expect(dialog.getByText('Name: Everyday Current')).toBeVisible();
    await expect(dialog.getByText('Opening balance: $1,700.00')).toBeVisible();
    // Nothing may be saved while the conflict stands; the two ways out are explicit.
    await expect(dialog.getByRole('button', { name: 'Save account' })).toBeDisabled();
    await expect(dialog.getByRole('button', { name: 'Use theirs' })).toBeVisible();
    await expect(dialog.getByRole('button', { name: 'Keep mine and save' })).toBeVisible();

    await ui.shot('accounts-conflict');
    expect(await ui.a11y('accounts, stale version')).toBe(0);
    await ui.noOverflow();
  });
});

test.describe('accounts, as a viewer', () => {
  test.beforeEach(async ({ page }) => {
    // The fixtures' own day: a "By hand · August 20" chip reads with a year once the real
    // clock is in a later year.
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await mockApi(page, { session: 'viewer' });
  });

  test('shows every balance and offers nothing to write', async ({ page, ui }) => {
    await page.goto('/accounts');

    await expect(page.getByRole('heading', { name: 'Accounts', level: 1 })).toBeVisible();
    await expect(page.getByText('Everyday Checking •4417')).toBeVisible();
    await expect(
      page.getByRole('region', { name: 'Accounts in USD' }).getByText(USD_ACCOUNTS),
    ).toBeVisible();
    await expect(page.getByRole('tab', { name: 'Loans' })).toBeVisible();

    await expect(page.getByRole('button', { name: 'Add an account' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Check now' })).toHaveCount(0);
    await expect(page.locator('summary').filter({ hasText: 'More actions' })).toHaveCount(0);
    await expect(page.getByRole('link', { name: /^Pay this card/ })).toHaveCount(0);
    await expect(page.getByRole('link', { name: /^Import a statement/ })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /^Update the balance/ })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /^Edit/ })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /^Archive/ })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /^Delete/ })).toHaveCount(0);

    // They may still look at the archived ones; they may not bring one back.
    await page.getByRole('button', { name: 'Show 1 archived' }).click();
    await expect(page.getByText('Old Joint Account •0041')).toBeVisible();
    await expect(page.getByRole('button', { name: /^Bring back/ })).toHaveCount(0);
    await noCrossCurrencyTotal(page);

    await ui.shot('accounts-viewer');
    expect(await ui.a11y('accounts, viewer')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('is told why the empty screen is empty, rather than being offered a refused button', async ({
    page,
    ui,
  }) => {
    await serveAccounts(page, NO_ACCOUNTS);
    await page.goto('/accounts');

    await expect(page.getByRole('heading', { name: 'No accounts yet' })).toBeVisible();
    await expect(page.getByText(/your role in this household is read-only/i)).toBeVisible();
    await expect(page.getByRole('button', { name: /^Add/ })).toHaveCount(0);
    await expect(page.getByRole('link', { name: 'Link a bank' })).toHaveCount(0);

    await ui.shot('accounts-empty-viewer');
    expect(await ui.a11y('accounts, empty for a viewer')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

/**
 * With bank connections on (`mock-bank.ts`): Everyday Checking and Emergency Fund are linked to
 * Harbor Credit Union, and the Car loan is followed from the bank. The clock is the fixtures'.
 */
test.describe('accounts, linked to a bank', () => {
  test.beforeEach(async ({ page }) => {
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  });

  test('the three groups, each with its source, and Check now for the linked ones', async ({
    page,
    ui,
  }) => {
    await mockApi(page, {
      session: 'owner',
      // One debt's balance is ours, not the lender's: it keeps its Estimate chip.
      adjustDebts: (debts) => {
        const visa = debts.find((debt) => debt.name === 'Visa');
        if (visa) visa.balanceSource = 'ESTIMATED';
      },
    });
    await mockBank(page, { loanLinked: true });
    await page.goto('/accounts');

    // Linked and kept by hand share a tab; the bank's line and Check now go with the linked ones.
    const linked = panel(page, 'Cash & savings');
    await expect(
      linked.getByText('Updated about every 6 hours. Last check today at 6:00 AM.'),
    ).toBeVisible();
    await expect(linked.getByRole('button', { name: 'Check now' })).toBeEnabled();
    await expect(linked.getByText('Current account · Harbor Credit Union')).toBeVisible();
    await expect(linked.getByText('Matches your bank')).toBeVisible();
    await expect(
      linked.getByRole('button', { name: /Your bank says \$2,510\.15, which is \$30\.00 more\./ }),
    ).toBeVisible();
    // A linked row's source is the time the bank last answered; the hand-kept one says By hand.
    const checking = linked.getByRole('listitem').filter({ hasText: 'Everyday Checking' });
    await expect(checking.getByText(/^By hand/)).toHaveCount(0);
    const berlin = linked.getByRole('listitem').filter({ hasText: 'Berlin Savings' });
    await expect(berlin.getByText(/^By hand/)).toBeVisible();
    await ui.shot('accounts-linked');

    await openTypeTab(page, 'Loans');
    const car = panel(page, 'Loans').getByRole('listitem').filter({ hasText: 'Car loan' });
    await expect(car.getByText('Bank', { exact: true })).toBeVisible();
    // A card debt with no card account behind it is on Credit cards, and keeps its Estimate.
    await openTypeTab(page, 'Credit cards');
    await expect(panel(page, 'Credit cards').getByText('Travel Card •8820')).toBeVisible();
    const visa = panel(page, 'Credit cards').getByRole('listitem').filter({ hasText: 'Visa' });
    await expect(visa.getByText('Estimate', { exact: true })).toBeVisible();
    await expect(visa.getByText(/^By hand · /)).toBeVisible();

    await noCrossCurrencyTotal(page);
    expect(await ui.a11y('accounts, linked to a bank')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('a viewer reads the linked accounts and is offered no Check now, pill or menu', async ({
    page,
    ui,
  }) => {
    await mockApi(page, { session: 'viewer' });
    await mockBank(page, {});
    await page.goto('/accounts');

    await expect(
      panel(page, 'Cash & savings').getByText('Updated about every 6 hours.'),
    ).toBeVisible();
    await expect(page.getByText('Matches your bank')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Check now' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Add an account' })).toHaveCount(0);
    await expect(page.locator('summary').filter({ hasText: 'More actions' })).toHaveCount(0);
    await expect(
      page.getByRole('link', { name: /^(Pay this card|Import a statement)/ }),
    ).toHaveCount(0);
    await expect(page.getByRole('button', { name: /^Update the balance/ })).toHaveCount(0);

    await ui.shot('accounts-linked-viewer');
    expect(await ui.a11y('accounts, linked, viewer')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('a first run with bank connections on offers to link one', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await mockBank(page, { connection: 'none' });
    await serveAccounts(page, NO_ACCOUNTS);
    await page.goto('/accounts');

    await expect(page.getByRole('heading', { name: 'No accounts yet' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Add an account' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Link a bank' })).toHaveAttribute(
      'href',
      '/bank-connections',
    );
    await expect(page.getByRole('alert')).toHaveCount(0);

    await ui.shot('accounts-empty-bank');
    expect(await ui.a11y('accounts, empty with bank')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('accounts, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await mockApi(page, { session: 'owner' });
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  });

  test('the groups, the chips and the archived rows stay legible', async ({ page, ui }) => {
    await mockBank(page, { loanLinked: true });
    await page.goto('/accounts');
    await expect(page.getByText('Everyday Checking •4417')).toBeVisible();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByRole('tablist', { name: 'Accounts by type' })).toBeVisible();

    await page.getByRole('button', { name: 'Show 1 archived' }).click();
    await expect(page.getByText('Old Joint Account •0041')).toBeVisible();

    await ui.shot('accounts-list-dark');
    expect(await ui.a11y('accounts, list in dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the add dialog and the delete confirmation stay legible', async ({ page, ui }) => {
    await page.goto('/accounts');
    await page.getByRole('button', { name: 'Add an account' }).click();
    await expect(page.getByRole('dialog', { name: 'Add an account' })).toBeVisible();
    await ui.shot('accounts-add-dialog-dark');
    expect(await ui.a11y('accounts, add dialog in dark')).toBe(0);

    await page.keyboard.press('Escape');
    await openAccountMenu(page, 'Berlin Savings');
    await page.getByRole('button', { name: /Delete\s+Berlin Savings/ }).click();
    await expect(page.getByRole('dialog', { name: 'Delete Berlin Savings?' })).toBeVisible();
    await ui.shot('accounts-delete-confirm-dark');
    expect(await ui.a11y('accounts, delete confirm in dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the empty state is a welcome in the dark too, not a void', async ({ page, ui }) => {
    await serveAccounts(page, NO_ACCOUNTS);
    await page.goto('/accounts');

    await expect(page.getByRole('heading', { name: 'No accounts yet' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Add an account' })).toBeVisible();
    await ui.shot('accounts-empty-dark');
    expect(await ui.a11y('accounts, empty in dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});
