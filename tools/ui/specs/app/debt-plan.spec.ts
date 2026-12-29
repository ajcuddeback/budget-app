import { DEMO_DEBT_SPLIT_ANSWERED, DEMO_DEBT_STATES } from '../../fixtures/demo-data.js';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * The second household, whose two debts exist to show the balance states.
 *
 * `GET /api/debts` is overridden per test rather than in the shared mock, so the demo figures the
 * guide captures cannot be perturbed by a state that only these checks need. The details
 * themselves are already served.
 */
async function serveBalanceStates(page: import('@playwright/test').Page): Promise<void> {
  await page.route('**/api/debts?*', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(DEMO_DEBT_STATES),
    }),
  );
  // Both of these debts carry `paymentCount: 0`, so their history is an empty page. Served here
  // because the shared mock holds details for them and not histories; it states no figure and
  // computes nothing, which is why it is safe to write by hand where a balance would not be.
  await page.route('**/api/debts/deb-900*/payments*', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 }),
    }),
  );
}

/**
 * The debt plan screen: `docs/features/debt-plan.md`, UI section.
 *
 * Deliberately asserts **structure and rules rather than particular figures**. The amounts come
 * from `tools/ui/fixtures/demo-data.ts`, whose derived values are generated from the real backend
 * solver; pinning them here would make this spec a second, hand-written copy of arithmetic it does
 * not do, and the first thing to go stale. What it does pin is what would otherwise render as a
 * lie:
 *
 * - **Both strategies are compared whichever is selected**, under More about this plan.
 * - **Every figure that is ours says Estimate** where it is shown.
 * - **The chart is readable without being seen.** A line a screen reader cannot use is a picture
 *   of somebody's money; axe would not catch that on its own, so the description is asserted.
 * - **The counted-once rule is on the page**, in the household's own language.
 * - **A `VIEWER` has no write control at all** — absent, not disabled-looking.
 * - **One row per debt, in order**, at desktop and at 390.
 */
test.describe('the debt plan, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
  });

  test('ranks the debts, draws both strategies, and says what each one is paying', async ({
    page,
    ui,
  }) => {
    await page.goto('/debt-plan');

    await expect(page.getByRole('heading', { level: 1, name: /Debt plan/ })).toBeVisible();

    // The plan card: the sentence, what is left, and Interest saved marked as an estimate.
    const plan = page.getByRole('region', { name: /^Debt-free by / });
    await expect(plan).toContainText('On this plan');
    await expect(plan).toContainText(/to go across \d+ debts\./);
    await expect(plan.getByText('Interest saved', { exact: true })).toBeVisible();
    await expect(plan.getByText('Estimate', { exact: true })).toBeVisible();

    // The chart, and the words that carry the same figures.
    const chart = page.getByRole('img', { name: 'Balance to zero' });
    await expect(chart).toBeVisible();
    const described = await chart.getAttribute('aria-describedby');
    expect(described).toBeTruthy();
    await expect(page.locator(`#${described}`)).toContainText(/Your plan:/);
    // Beside it, the same order at its minimums, as the server projected it.
    const card = page.getByRole('region', { name: /Balance to zero/ });
    await expect(card.locator('.chart-legend')).toContainText('Minimums only');
    await expect(card.locator('polyline.is-baseline')).toHaveCount(1);
    await card.getByRole('button', { name: 'Show as a table' }).click();
    await expect(card.getByRole('table')).toBeVisible();

    // Both named orders, whichever is in use, under More about this plan.
    await page.getByText('More about this plan').click();
    const comparison = page.getByRole('region', { name: /Highest rate first or smallest first/ });
    await expect(comparison).toContainText('Highest rate first');
    await expect(comparison).toContainText('Smallest first');
    await expect(comparison).toContainText(
      '18 months sooner and $2,769.40 less interest than with no extra.',
    );

    // The counted-once rule, which is the whole reason a minimum is not asked for twice.
    await expect(page.getByText(/counted once in Budget/i)).toBeVisible();

    // One row per debt, in order, each with its source in words and its progress.
    const list = page.getByRole('region', { name: 'Your debts, in order' });
    await expect(list.getByRole('heading', { level: 3, name: /Visa/ })).toBeVisible();
    await expect(list).toContainText('42.1% paid');
    await expect(list.getByText(/^By hand · /).first()).toBeVisible();

    // The Interest card: three figures, each an estimate.
    const interest = page.getByRole('region', { name: 'Interest', exact: true });
    await expect(interest.getByText('Estimate', { exact: true })).toHaveCount(3);

    await ui.shot('debt-plan-overview');
    expect(await ui.a11y('the debt plan, populated')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('offers the three orders of attack and says which is in use', async ({ page, ui }) => {
    await page.goto('/debt-plan');

    const orders = page.getByRole('group', { name: /Order of attack/ });
    await expect(orders.getByRole('button', { name: 'Highest rate first' })).toBeVisible();
    await expect(orders.getByRole('button', { name: 'Smallest first' })).toBeVisible();
    await expect(orders.getByRole('button', { name: 'My order' })).toBeVisible();
    // Pressed rather than merely coloured, so the selection is audible as well as visible.
    await expect(orders.getByRole('button', { pressed: true })).toHaveCount(1);

    await ui.shot('debt-plan-strategy');
    ui.noErrors();
  });

  test('lets the extra on top of the minimums be set', async ({ page, ui }) => {
    await page.goto('/debt-plan');

    await page.getByRole('button', { name: 'Change the extra' }).click();
    const amount = page.getByLabel('Extra towards debt each month');
    await expect(amount).toHaveAttribute('type', 'text');
    await expect(amount).toHaveAttribute('inputmode', 'decimal');
    // The extra the plan holds, not the total, written without the wire's trailing zeros.
    await expect(amount).toHaveValue('260');
    await expect(
      page.getByText('On top of your minimums. Minimums are always paid.'),
    ).toBeVisible();

    await ui.shot('debt-plan-extra-amount');
    expect(await ui.a11y('the extra, open for editing')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('opens a dialog whose amounts are text inputs with a decimal keypad', async ({
    page,
    ui,
  }) => {
    await page.goto('/debt-plan');
    await page.getByRole('button', { name: 'Add a debt' }).first().click();

    const dialog = page.getByRole('dialog');
    await expect(dialog).toBeVisible();

    // type="text" with inputmode="decimal", never type="number" (ADR-0006).
    const balance = dialog.getByLabel('Balance now');
    await expect(balance).toHaveAttribute('type', 'text');
    await expect(balance).toHaveAttribute('inputmode', 'decimal');
    await expect(dialog.getByLabel('Annual rate')).toHaveAttribute('inputmode', 'decimal');
    await dialog.getByLabel('Type').selectOption('MORTGAGE');
    await expect(dialog.getByLabel('Type')).toHaveValue('MORTGAGE');

    await ui.shot('debt-plan-add-a-debt');
    expect(await ui.a11y('the add-a-debt dialog')).toBe(0);
    ui.noErrors();
  });
});

test.describe('one debt, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
  });

  test('labels what it worked out, what you entered and what the plan assigned', async ({
    page,
    ui,
  }) => {
    await page.goto('/debt-plan/deb-0001?tab=terms');

    await expect(page.getByRole('heading', { level: 1, name: 'Visa' })).toBeVisible();

    const terms = page.getByRole('region', { name: 'Loan terms' });
    // Three labels, not two. A figure the app worked out must never be mistaken for one the
    // household asserted, and the count above the panel is derived from the cells themselves.
    await expect(terms).toContainText('entered');
    await expect(terms).toContainText('estimated');
    await expect(terms).toContainText('Estimated');
    await expect(terms).toContainText(/from your plan/i);
    // The balance is never solved, and the panel says so.
    await expect(terms).toContainText('The balance only changes when you confirm it');

    await ui.shot('debt-detail-terms');
    expect(await ui.a11y('one debt, terms and payments')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('draws the pace against the minimum, and says the second line is the comparison', async ({
    page,
    ui,
  }) => {
    await page.goto('/debt-plan/deb-0001');

    const chart = page.getByRole('img', { name: 'Balance over time' });
    await expect(chart).toBeVisible();
    // Two genuinely different lines here, unlike the plan's two strategies.
    await expect(page.locator('figure', { has: chart }).locator('.chart-legend')).toContainText(
      'At the minimum — the comparison',
    );

    const described = await chart.getAttribute('aria-describedby');
    expect(described).toBeTruthy();
    await expect(page.locator(`#${described}`)).toContainText('What you are paying:');

    await ui.shot('debt-detail-over-time');
    ui.noErrors();
  });

  test('puts the sections in tabs, under a header that stays', async ({ page, ui }) => {
    await page.goto('/debt-plan/deb-0001');

    const tabs = page.getByRole('tablist', { name: 'Sections of this debt' });
    await expect(tabs.getByRole('tab', { selected: true })).toHaveText('Overview');
    await expect(page.getByText(/owed · /).first()).toBeVisible();

    await tabs.getByRole('tab', { name: 'Overview' }).focus();
    await page.keyboard.press('ArrowRight');
    await expect(tabs.getByRole('tab', { name: 'Payments', selected: true })).toBeFocused();
    await expect(page).toHaveURL(/tab=payments/);
    await expect(page.getByRole('heading', { name: 'Payment history' })).toBeVisible();

    await ui.shot('debt-detail-payments');
    expect(await ui.a11y('one debt, payments tab')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('asks what a bill above the minimum carries before counting any of it', async ({
    page,
    ui,
  }) => {
    await serveBalanceStates(page);
    await page.goto('/debt-plan/deb-9003?tab=terms');

    await expect(page.getByText('What is the rest?')).toBeVisible();
    await expect(page.getByLabel('Escrow, each payment')).toBeVisible();

    await ui.shot('debt-detail-split-question');
    expect(await ui.a11y('the bill split question')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('says what an answered bill pays, and what the formula gives', async ({ page, ui }) => {
    await serveBalanceStates(page);
    await page.route('**/api/debts/deb-9003', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(DEMO_DEBT_SPLIT_ANSWERED),
      }),
    );
    await page.goto('/debt-plan/deb-9003?tab=terms');

    await expect(page.getByText('to the loan')).toBeVisible();
    await expect(page.getByText('What is the rest?')).toHaveCount(0);
    await expect(page.getByText(/^Formula: /)).toBeVisible();

    await ui.shot('debt-detail-split-answered');
    expect(await ui.a11y('the bill split, answered')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('shows interest saved and the schedule, one year at a time', async ({ page, ui }) => {
    await page.goto('/debt-plan/deb-0001?tab=schedule');

    await expect(page.getByRole('heading', { name: 'Interest: before and after' })).toBeVisible();
    const firstYear = page.locator('details.schedule-year').first();
    await firstYear.locator('summary').click();
    await expect(firstYear.locator('tbody tr').first()).toBeVisible();
    await firstYear.scrollIntoViewIfNeeded();

    await ui.shot('debt-detail-schedule');
    expect(await ui.a11y('the schedule, a year open')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('marks each debt’s payoff month on Balance to zero and lists the groups', async ({
    page,
    ui,
  }) => {
    await page.goto('/debt-plan');

    // Three payoffs, then the demo history's two milestones and Today (#73).
    await expect(page.locator('.chart-markers li')).toHaveCount(6);
    // The groups by type live under More about this plan.
    await page.getByText('More about this plan').click();
    await expect(page.getByRole('heading', { name: 'By type' })).toBeVisible();
    await page.getByRole('heading', { name: 'By type' }).scrollIntoViewIfNeeded();

    await ui.shot('debt-plan-groups');
    expect(await ui.a11y('the plan with markers and groups')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('says how every payment got here, and tells a correction from a payment', async ({
    page,
    ui,
  }) => {
    await page.goto('/debt-plan/deb-0001?tab=payments');

    const history = page.getByRole('region', { name: 'Payment history' });
    await expect(history).toContainText('You logged it');
    await expect(history).toContainText('Statement correction');
    // The rule the splits were computed under, where somebody reading them will meet it.
    await expect(history).toContainText('until a statement says otherwise');

    // Two rows share a date — a payment and the statement correction that followed it — and the
    // balance the newest one leaves is the balance the page leads with. The exact row order is
    // pinned in `debt-detail.page.spec.ts`, where both structures can be inspected at once; here
    // what matters is that the two halves of the screen agree.
    await expect(history).toContainText('$6,180.00');
    await expect(page.getByText('$6,180.00 owed')).toBeVisible();

    await ui.shot('debt-detail-history');
    await ui.noOverflow();
    ui.noErrors();
  });

  test('explains an empty history rather than showing an empty table', async ({ page, ui }) => {
    await page.goto('/debt-plan/deb-0002?tab=payments');

    await expect(page.getByRole('heading', { level: 1, name: 'Car loan' })).toBeVisible();
    await expect(page.getByText('Nothing recorded yet')).toBeVisible();

    await ui.shot('debt-detail-no-payments');
    expect(await ui.a11y('one debt with no payments')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('opens the payment sheet prefilled, with amounts as text inputs', async ({ page, ui }) => {
    await page.goto('/debt-plan/deb-0001');
    await page.getByRole('button', { name: 'Log a payment' }).first().click();

    const sheet = page.getByRole('dialog');
    await expect(sheet).toBeVisible();

    const amount = sheet.getByLabel('Amount paid');
    await expect(amount).toHaveAttribute('type', 'text');
    await expect(amount).toHaveAttribute('inputmode', 'decimal');
    // Prefilled with what the plan puts against this debt, with one tap for fifty more.
    await expect(amount).toHaveValue('445');
    await expect(sheet.getByRole('button', { name: /\$495\.00/ })).toBeVisible();
    // "Paid from" is not a transaction and not where the debt is held.
    await expect(sheet).toContainText('Nothing new is recorded in that account');

    await ui.shot('debt-detail-log-payment');
    expect(await ui.a11y('the log-a-payment sheet')).toBe(0);
    ui.noErrors();
  });

  test('offers Take it out of the account chosen, ticked, and hides it with none (#88)', async ({
    page,
    ui,
  }) => {
    await page.goto('/debt-plan/deb-0001');
    await page.getByRole('button', { name: 'Log a payment' }).first().click();
    const sheet = page.getByRole('dialog');

    await expect(sheet.getByRole('checkbox', { name: /Take it out of/ })).toHaveCount(0);
    const account = sheet.getByLabel('Paid from');
    await account.selectOption({ index: 1 });
    const take = sheet.getByRole('checkbox', { name: /Take it out of/ });
    await expect(take).toBeChecked();
    // The "Nothing new is recorded" hint would be untrue beside a ticked box, which says what it
    // does instead (0.8.2).
    await expect(sheet).toContainText('Records this payment leaving Everyday Checking.');
    await expect(sheet).not.toContainText('Nothing new is recorded in that account');

    await ui.shot('debt-detail-log-payment-take-out');
    expect(await ui.a11y('the log-a-payment sheet, taking it out of an account')).toBe(0);
    await ui.noOverflow();

    await take.uncheck();
    await expect(sheet).toContainText('Nothing new is recorded in that account');
    await account.selectOption({ index: 0 });
    await expect(sheet.getByRole('checkbox', { name: /Take it out of/ })).toHaveCount(0);
    ui.noErrors();
  });

  test('shows what the amount would record before it is recorded', async ({ page, ui }) => {
    await page.goto('/debt-plan/deb-0001');
    await page.getByRole('button', { name: 'Log a payment' }).first().click();

    const sheet = page.getByRole('dialog');
    // The server's own figures, built by the same code as logging, so they cannot disagree with
    // what gets stored. The demo Visa was paid on August 20 and the demo's today is August 20, so
    // August's interest is already charged (ADR-0043: once per debt per month): the whole $445
    // comes off $6,180.00, and the server says why.
    await expect(sheet).toContainText(
      '$0.00 interest · $445.00 principal · balance after $5,735.00',
    );
    await expect(sheet).toContainText("August 2026's was charged on an earlier payment");

    // One tap for fifty more asks again, immediately: still no interest, and all of it principal.
    await sheet.getByRole('button', { name: /\$495\.00/ }).click();
    await expect(sheet).toContainText('$0.00 interest · $495.00 principal');

    await ui.shot('debt-detail-payment-preview');
    expect(await ui.a11y('the log-a-payment sheet, with the split')).toBe(0);
    ui.noErrors();
  });

  test('still records a payment when the split cannot be worked out', async ({ page, ui }) => {
    await page.goto('/debt-plan/deb-0001');
    await page.getByRole('button', { name: 'Log a payment' }).first().click();

    const sheet = page.getByRole('dialog');
    await expect(sheet).toContainText('$0.00 interest');

    // An amount the generator has no answer for. The preview is a convenience and must never be
    // the thing that stops somebody recording what they paid.
    await sheet.getByLabel('Amount paid').fill('200.00');
    await expect(sheet).toContainText("Couldn't work out the split");
    await expect(sheet).not.toContainText('interest ·');
    await expect(sheet.getByRole('button', { name: 'Record it' })).toBeEnabled();

    await ui.shot('debt-detail-payment-preview-unavailable');
    expect(await ui.a11y('the sheet with no preview')).toBe(0);
    // No `noErrors()` here, and no console assertion either: this check *provokes* a refusal, and
    // the browser logs a failed request as a console error. What is under test is that the sheet
    // goes on working, which is asserted above.
  });

  test('steps between debts by id, never by a name in the URL', async ({ page, ui }) => {
    await page.goto('/debt-plan/deb-0001');

    // The switcher at desktop reads "2 Car loan"; the stepper on a phone reads "Next: Car loan".
    // Both are links to the same id, which is the thing being asserted.
    await page
      .getByRole('navigation', { name: 'Your debts' })
      .getByRole('link', { name: /Car loan/ })
      .click();
    await expect(page).toHaveURL(/\/debt-plan\/deb-0002$/);
    await expect(page.getByRole('heading', { level: 1, name: 'Car loan' })).toBeVisible();

    await ui.shot('debt-detail-switched');
    ui.noErrors();
  });
});

test.describe('one debt, as a viewer', () => {
  test('shows every figure and not one control', async ({ page, ui }) => {
    await mockApi(page, { session: 'viewer' });
    await page.goto('/debt-plan/deb-0001?tab=payments');

    await expect(page.getByRole('heading', { level: 1, name: 'Visa' })).toBeVisible();
    await expect(page.getByRole('region', { name: 'Payment history' })).toContainText(
      'You logged it',
    );

    await expect(page.getByRole('button', { name: 'Log a payment' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Edit terms' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Confirm/ })).toHaveCount(0);

    await ui.shot('debt-detail-viewer');
    expect(await ui.a11y('one debt, read-only')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('the household arranging its own order', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await page.goto('/debt-plan');
    await page
      .getByRole('group', { name: /Order of attack/ })
      .getByRole('button', { name: 'My order' })
      .click();
    await expect(page.getByRole('button', { name: 'My order', pressed: true })).toBeVisible();
    await page.getByText('More about this plan').click();
  });

  test('changes nothing until something is moved', async ({ page, ui }) => {
    // Choosing My order sends the order already on screen, so the plan it comes back with
    // is the one that was there: debt-free April 2029 and $2,880.41, exactly as under avalanche.
    const list = page.getByRole('region', { name: 'Your debts, in order' });
    await expect(list).toContainText('My order: debt-free April 2029, with $2,880.41 of interest');
    await expect(list).toContainText('Move a debt up or down');
    // The chart keys what happened, the plan in force, and the same order with no extra (#73).
    const chart = page.getByRole('region', { name: /Balance to zero/ });
    await expect(chart.locator('.chart-legend li')).toHaveText([
      'Actual',
      'Your plan',
      'Minimums only',
    ]);

    await ui.shot('debt-plan-own-order');
    expect(await ui.a11y('the plan under My order')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('names each move by debt and direction, with no up on the first rung', async ({
    page,
    ui,
  }) => {
    const list = page.getByRole('region', { name: 'Your debts, in order' });
    // Buttons, not a drag handle: every one reachable from a keyboard and named for a screen
    // reader. The visible label is inside the accessible name, so the two agree (WCAG 2.5.3).
    await expect(list.getByRole('button', { name: 'Move up: Visa' })).toHaveCount(0);
    await expect(list.getByRole('button', { name: 'Move down: Visa' })).toBeVisible();
    await expect(list.getByRole('button', { name: 'Move up: Student loan' })).toBeVisible();
    await expect(list.getByRole('button', { name: 'Move down: Student loan' })).toHaveCount(0);

    await ui.shot('debt-plan-move-controls');
    ui.noErrors();
  });

  test('recomputes every date from the order the household chose', async ({ page, ui }) => {
    const list = page.getByRole('region', { name: 'Your debts, in order' });

    // Visa, Car, Student → Student, Car, Visa. Three moves, and the server answers each one.
    await list.getByRole('button', { name: 'Move up: Student loan' }).click();
    await expect(page.getByRole('status').first()).toContainText('Student loan is now rung 2 of 3');
    await list.getByRole('button', { name: 'Move up: Student loan' }).click();
    await list.getByRole('button', { name: 'Move down: Visa' }).click();

    // Paying the 4.5% loan first costs $1,688 more and finishes two months later, and the page
    // says so — the figures are the server's, not a local reshuffle of the old ones.
    // $4,568.81 exactly: interest is rounded to the cent every month, so the total the server
    // sends is already a figure in cents and the page shows it as it is.
    await expect(list).toContainText('My order: debt-free June 2029, with $4,568.81 of interest');
    // And both cards still carry their own: the comparison is not a view of the choice.
    const comparison = page.getByRole('region', { name: /Highest rate first or smallest first/ });
    await expect(comparison).toContainText('$2,880.41');

    await ui.shot('debt-plan-own-order-reversed');
    expect(await ui.a11y('the plan after rearranging')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('a balance nobody has confirmed lately', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await serveBalanceStates(page);
  });

  test('marks an estimate as an estimate and says what it assumed', async ({ page, ui }) => {
    await page.goto('/debt-plan/deb-9001');

    await expect(page.getByRole('heading', { level: 1, name: 'Store card' })).toBeVisible();

    const balance = page.getByRole('region', { name: 'Balance now' });
    // $1,196.64 against an anchor of $1,240.00: the estimate takes the minimum off as well as
    // adding the interest, so it is LOWER than the figure it rolled forward from.
    await expect(balance).toContainText('$1,196.64');
    await expect(balance).toContainText('estimated — not confirmed');

    await page.getByRole('tab', { name: 'Terms' }).click();
    const terms = page.getByRole('region', { name: 'Loan terms' });
    await expect(terms).toContainText('assuming the minimum was paid and the interest in between');
    await expect(terms).toContainText('$1,240.00');

    await ui.shot('debt-detail-estimated');
    expect(await ui.a11y('a debt whose balance is an estimate')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('opens the sheet that turns an estimate into a figure somebody asserted', async ({
    page,
    ui,
  }) => {
    await page.goto('/debt-plan/deb-9001');
    await page.getByRole('button', { name: 'Confirm the balance' }).first().click();

    const sheet = page.getByRole('dialog');
    await expect(sheet).toBeVisible();
    await expect(sheet).toContainText('Is this still right?');
    await expect(sheet).toContainText('3 months of $45.00 payments');
    await expect(sheet).toContainText('Last confirmed: $1,240.00');
    // Confirm, correct, and the two quieter answers beneath.
    await expect(sheet.getByRole('button', { name: /Confirm \$1,196\.64/ })).toBeVisible();
    await expect(sheet.getByRole('button', { name: 'Correct it' })).toBeVisible();
    await expect(sheet.getByRole('button', { name: /Stop estimating/ })).toBeVisible();
    await expect(sheet.getByRole('button', { name: 'Log a payment instead' })).toBeVisible();

    await ui.shot('debt-detail-confirm-estimate');
    expect(await ui.a11y('the confirm-the-estimate sheet')).toBe(0);
    ui.noErrors();
  });

  test('opens a figure for correcting without a second sheet', async ({ page, ui }) => {
    await page.goto('/debt-plan/deb-9001');
    await page.getByRole('button', { name: 'Confirm the balance' }).first().click();
    await page.getByRole('dialog').getByRole('button', { name: 'Correct it' }).click();

    const sheet = page.getByRole('dialog');
    const figure = sheet.getByLabel('What the statement says');
    await expect(figure).toHaveAttribute('type', 'text');
    await expect(figure).toHaveAttribute('inputmode', 'decimal');
    await expect(figure).toHaveValue('1196.64');
    await expect(sheet).toContainText('recorded as a correction in the history');

    await ui.shot('debt-detail-correct-estimate');
    expect(await ui.a11y('correcting the estimate')).toBe(0);
    ui.noErrors();
  });

  test('stops extrapolating after a year and asks for a statement', async ({ page, ui }) => {
    await page.goto('/debt-plan/deb-9002');

    await expect(page.getByRole('heading', { level: 1, name: 'Old overdraft' })).toBeVisible();

    const balance = page.getByRole('region', { name: 'Balance now' });
    // The figure reverts to the anchor and comes back CONFIRMED; the staleness is the flag.
    await expect(balance).toContainText('$860.00');
    await expect(balance).toContainText('last confirmed over a year ago');

    // A payment that never covers the interest has no projection, so there is no line — and the
    // card says why rather than drawing an axis around an empty box.
    await expect(page.getByRole('img', { name: 'Balance over time' })).toHaveCount(0);
    await expect(page.getByText(/no line to draw/)).toBeVisible();
    // The header says the same in one line, whatever tab is open.
    await expect(page.getByText('$860.00 owed · Never, at this payment')).toBeVisible();

    await page.getByRole('tab', { name: 'Terms' }).click();
    const terms = page.getByRole('region', { name: 'Loan terms' });
    await expect(terms).toContainText('Estimated too long');
    await expect(terms).toContainText('Never, at this payment');

    await ui.shot('debt-detail-stale');
    expect(await ui.a11y('a balance that has gone stale')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('says on the plan which balances are estimates and which have gone stale', async ({
    page,
    ui,
  }) => {
    await page.goto('/debt-plan');

    const list = page.getByRole('region', { name: 'Your debts, in order' });
    await expect(list).toContainText('3 months assumed since you last confirmed it');
    await expect(list).toContainText('Estimated for over a year');
    await expect(list).toContainText('Check a statement');

    await ui.shot('debt-plan-balance-states');
    expect(await ui.a11y('the plan, with an estimate and a stale balance')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('the debt screens, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner' });
  });

  test('the plan reads correctly in the dark', async ({ page, ui }) => {
    await page.goto('/debt-plan');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByRole('img', { name: 'Balance to zero' })).toBeVisible();

    await ui.shot('debt-plan-dark');
    expect(await ui.a11y('the debt plan, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('one debt reads correctly in the dark, chart and splits included', async ({ page, ui }) => {
    await page.goto('/debt-plan/deb-0001');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByRole('img', { name: 'Balance over time' })).toBeVisible();

    await ui.shot('debt-detail-dark');
    expect(await ui.a11y('one debt, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('the debt plan, as a viewer', () => {
  test('shows every figure and not one control', async ({ page, ui }) => {
    await mockApi(page, { session: 'viewer' });
    await page.goto('/debt-plan');

    await expect(page.getByRole('heading', { level: 1, name: /Debt plan/ })).toBeVisible();
    await expect(page.getByRole('region', { name: /Balance to zero/ })).toBeVisible();

    // Absent, not disabled-looking: a control that is always on screen and always refused
    // teaches people to ignore refusals.
    await expect(page.getByRole('button', { name: 'Add a debt' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Use highest rate first/ })).toHaveCount(0);
    for (const name of [/Pay a card/, /Pay extra/, /^Change/, /Plan one/, /I've paid it/]) {
      await expect(page.getByRole('button', { name })).toHaveCount(0);
      await expect(page.getByRole('link', { name })).toHaveCount(0);
    }
    await expect(page.getByRole('group', { name: /Order of attack/ })).toHaveCount(0);
    await expect(page.getByText(/Your plan uses/)).toBeVisible();

    await ui.shot('debt-plan-viewer');
    expect(await ui.a11y('the debt plan, read-only')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('Balance to zero, with what actually happened (#73)', () => {
  const chartCard = (page: import('@playwright/test').Page) =>
    page.getByRole('region', { name: /Balance to zero/ });

  test('draws the Actual line, the Today marker and the milestones', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await page.goto('/debt-plan');

    const card = chartCard(page);
    await expect(card.locator('.chart-legend')).toContainText('Actual');
    // A solid line, and the projections after it.
    await expect(card.locator('polyline.tone-accent-2')).toHaveCount(1);
    await expect(card.locator('.chart-marker-label', { hasText: 'Today' })).toBeVisible();
    const listed = card.getByRole('list', { name: 'Today, milestones and payoffs' });
    await expect(listed).toContainText('Switched to snowball');
    await expect(listed).toContainText('Monthly total $645.00 → $745.00');
    await expect(listed).toContainText('Store card paid off');
    await expect(card).toContainText('Actual progress starts');

    // Paid each month, most recent first, under More about this plan.
    await page.getByText('More about this plan').click();
    const paid = page.getByRole('table', { name: /paid towards the plan/ });
    await expect(paid).toBeVisible();
    await expect(paid.locator('tbody tr')).not.toHaveCount(0);

    await ui.shot('debt-plan-actual');
    expect(await ui.a11y('the debt plan with actual progress')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('switches between a year and all of it', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await page.goto('/debt-plan');

    const card = chartCard(page);
    const ranges = card.getByRole('group', { name: 'Time range' });
    await expect(ranges.getByRole('button', { name: 'All' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    await ranges.getByRole('button', { name: '1 year' }).click();
    await expect(ranges.getByRole('button', { name: '1 year' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    await expect(card.locator('.chart-legend')).toContainText('Actual');
    await ui.noOverflow();
    ui.noErrors();
  });

  test('in the dark theme', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await page.goto('/debt-plan');

    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(chartCard(page).locator('.chart-legend')).toContainText('Actual');
    await ui.shot('debt-plan-actual-dark');
    expect(await ui.a11y('the debt plan with actual progress, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('with no history yet shows the projections and one hint', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', debtPlanHistory: 'empty' });
    await page.goto('/debt-plan');

    const card = chartCard(page);
    await expect(card).toContainText('The progress line appears once the plan has history');
    await expect(card.locator('.chart-legend')).not.toContainText('Actual');
    await expect(card.locator('polyline')).not.toHaveCount(0);
    await expect(page.getByRole('alert')).toHaveCount(0);
    await ui.shot('debt-plan-no-history');
    expect(await ui.a11y('the debt plan without history')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('a server a release behind keeps the old chart, with no error', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', debtPlanHistory: 'unsupported' });
    await page.goto('/debt-plan');

    const card = chartCard(page);
    await expect(card.locator('polyline')).not.toHaveCount(0);
    await expect(card.locator('.chart-legend')).not.toContainText('Actual');
    await expect(card.getByRole('group', { name: 'Time range' })).toHaveCount(0);
    await expect(card.getByRole('table')).toHaveCount(0);
    await expect(card.locator('.chart-marker-label', { hasText: 'Today' })).toHaveCount(0);
    await expect(page.getByRole('alert')).toHaveCount(0);
    await ui.shot('debt-plan-history-unsupported');
    await ui.noOverflow();
    // No ui.noErrors(): the browser itself logs the 404 this test provokes on purpose.
  });
});

test.describe('old statements on a debt (#73)', () => {
  test('lists the kept balances and adds an old statement', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await page.goto('/debt-plan/deb-0001?tab=payments');

    const kept = page.getByRole('region', { name: 'Kept balances' });
    await expect(kept).toBeVisible();
    await expect(kept.getByRole('button', { name: /Remove the old statement from/ })).toHaveCount(
      2,
    );
    await ui.shot('debt-detail-kept-balances');
    expect(await ui.a11y('one debt, kept balances')).toBe(0);
    await ui.noOverflow();

    await kept.getByRole('button', { name: 'Add an old statement' }).click();
    const sheet = page.getByRole('dialog', { name: /Add an old statement for Visa/ });
    await expect(sheet).toBeVisible();

    // Mirrors the server before it is asked.
    await sheet.getByLabel('Statement date').fill('2026-08-20');
    await sheet.getByLabel('Balance on that date').fill('-5');
    await sheet.getByRole('button', { name: 'Add statement' }).click();
    await expect(sheet).toContainText('must be before the current balance');
    await expect(sheet).toContainText('No minus sign');
    await ui.shot('debt-detail-old-statement-invalid');
    expect(await ui.a11y('the old statement sheet, invalid')).toBe(0);

    await sheet.getByLabel('Statement date').fill('2026-05-31');
    await sheet.getByLabel('Balance on that date').fill('6900.25');
    await sheet.getByRole('button', { name: 'Add statement' }).click();

    await expect(sheet).toBeHidden();
    await expect(page.getByText('Old statement added.')).toBeVisible();
    await expect(kept.getByRole('button', { name: /Remove the old statement from/ })).toHaveCount(
      3,
    );
    ui.noErrors();
  });

  test('asks before removing one', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await page.goto('/debt-plan/deb-0001?tab=payments');

    const kept = page.getByRole('region', { name: 'Kept balances' });
    await kept
      .getByRole('button', { name: /Remove the old statement from/ })
      .first()
      .click();
    const sheet = page.getByRole('dialog', { name: 'Remove this old statement?' });
    await expect(sheet).toBeVisible();
    await ui.shot('debt-detail-remove-statement');
    expect(await ui.a11y('the remove old statement sheet')).toBe(0);

    await sheet.getByRole('button', { name: 'Remove' }).click();
    await expect(sheet).toBeHidden();
    await expect(page.getByText('Old statement removed.')).toBeVisible();
    await expect(kept.getByRole('button', { name: /Remove the old statement from/ })).toHaveCount(
      1,
    );
    ui.noErrors();
  });

  test('in the dark theme', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await page.goto('/debt-plan/deb-0001?tab=payments');

    await page.getByRole('button', { name: 'Add an old statement' }).click();
    await expect(page.getByRole('dialog', { name: /Add an old statement/ })).toBeVisible();
    await ui.shot('debt-detail-old-statement-dark');
    expect(await ui.a11y('the old statement sheet, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('gives a viewer the list and neither Add nor Remove', async ({ page, ui }) => {
    await mockApi(page, { session: 'viewer' });
    await page.goto('/debt-plan/deb-0001?tab=payments');

    const kept = page.getByRole('region', { name: 'Kept balances' });
    await expect(kept).toContainText('Old statement');
    await expect(kept.getByRole('button')).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Add an old statement' })).toHaveCount(0);
    await ui.shot('debt-detail-kept-balances-viewer');
    await ui.noOverflow();
    ui.noErrors();
  });

  test('a server a release behind has no section, and no error', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', debtPlanHistory: 'unsupported' });
    await page.goto('/debt-plan/deb-0001?tab=payments');

    await expect(page.getByRole('heading', { name: 'Payment history' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Kept balances' })).toHaveCount(0);
    await expect(page.getByRole('alert')).toHaveCount(0);
    await ui.noOverflow();
  });
});
