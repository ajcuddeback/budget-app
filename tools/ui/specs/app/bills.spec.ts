import { mockApi } from '../../helpers/mock-api.js';
import {
  DEMO_INCOME,
  DEMO_PERIOD_SUMMARY,
  DEMO_PERIOD_SUMMARY_SHORT,
} from '../../fixtures/demo-data.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * The Bills & Income screen: `docs/features/bills-and-income.md`, UI section.
 *
 * Six of these are the feature's rules rather than UI taste, and are here so a later redesign
 * cannot quietly drop them:
 *
 * - **What is LEFT stays on the page**, with its terms beneath it: below the month since the
 *   redesign (A), until Budget's *Still free* card carries it.
 * - **The tiles are the server's figures**, never a sum made in the browser.
 * - **A short month shows a negative figure.** Clamping it would hide exactly what somebody needs
 *   to know in the month they most need to know it.
 * - **A weekly bill is one row per payment**, each independently markable. A screen that rendered
 *   one row per bill would let a household tick off one Friday out of four and nothing else.
 * - **A bill paid for other than its planned amount shows both figures.** The difference is the
 *   useful number (ADR-0025) and one figure cannot carry it.
 * - **Overdue is shown without a job having run** (ADR-0032), so a marked-up date is enough.
 */

/**
 * The same month, for a household whose income does not cover its plan.
 *
 * <b>Both routes, not just the summary.</b> Overriding the headline alone produced a capture
 * saying "Income expected $1,800" above an Income block totalling $3,640 — a screenshot that
 * contradicts itself, which is a poor thing to leave in a repository whose user guide is captured
 * from these runs (ADR-0012).
 */
async function beShort(page: import('@playwright/test').Page): Promise<void> {
  await page.route('**/api/periods/*/summary', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(DEMO_PERIOD_SUMMARY_SHORT),
    }),
  );
  // Served outright rather than rewritten from the mock's own answer: the mock already holds
  // every /api/** route, so fetching through it returns nothing to rewrite.
  await page.route('**/api/income?*', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        content: [
          {
            ...DEMO_INCOME[0],
            amount: DEMO_PERIOD_SUMMARY_SHORT.income,
            paychecks: DEMO_INCOME[0].paychecks.map((one) => ({
              ...one,
              plannedAmount: DEMO_PERIOD_SUMMARY_SHORT.income,
            })),
            expectedForPeriod: DEMO_PERIOD_SUMMARY_SHORT.income,
          },
        ],
        total: DEMO_PERIOD_SUMMARY_SHORT.income,
        currency: 'USD',
      }),
    }),
  );
}

type Page = import('@playwright/test').Page;

/**
 * One bill's rows in a section, by the bill's name (Redesign A: a row per occurrence, so a weekly
 * bill has a row per Friday). Sections are regions: Still to pay (with Paid inside it), Paid, Not
 * due this month, Coming in. Matched on the row's exact name, never on a class.
 */
const rowsOf = (page: Page, section: string, name: string) =>
  page
    .getByRole('region', { name: section, exact: true })
    .getByRole('listitem')
    .filter({ has: page.getByText(name, { exact: true }) });

/** One income source's paycheck rows, under Coming in. */
const incomeNamed = (page: Page, name: string) => rowsOf(page, 'Coming in', name);

/** Opens a row's More, where every correction and the bill's or source's own controls are. */
async function openMore(page: Page, name: string): Promise<void> {
  await page
    .locator('summary')
    .filter({ hasText: `More for ${name}` })
    .first()
    .click();
}

test.describe('bills and income, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    // The fixtures live in August 2026: the page reads "this month" from the browser's clock.
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await mockApi(page, { session: 'owner' });
  });

  test('keeps what is left below the month, income less what is committed, in four parts', async ({
    page,
    ui,
  }) => {
    await page.goto('/bills');

    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();

    // 3,640 income − 2,301.10 bills − 700 set aside − 303 of debt minimums − 310 of goals = 25.90.
    // Committed regroups the same terms (ADR-0049): the car payment's 342 moves from Bills to Debt
    // payments, so Bills is 1,959.10 and Debt payments 303 + 342 = 645, and 3,614.10 in all.
    const whatsLeft = page.getByRole('region', { name: /What's left/ });
    await expect(whatsLeft).toContainText('$25.90');
    await expect(whatsLeft).toContainText('$3,640.00');
    await expect(whatsLeft).toContainText('$3,614.10');
    await expect(whatsLeft.getByRole('button', { name: /Bills \$1,959\.10/ })).toBeVisible();
    await expect(whatsLeft.getByRole('button', { name: /Envelopes \$700\.00/ })).toBeVisible();
    await expect(whatsLeft.getByRole('button', { name: /Debt payments \$645\.00/ })).toBeVisible();
    await expect(whatsLeft.getByRole('button', { name: /Goals \$310\.00/ })).toBeVisible();
    // The secondary line, not the headline.
    await expect(whatsLeft).toContainText('$608.00');

    await ui.shot('bills-overview');
    expect(await ui.a11y('bills and income, populated')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('opens a committed part to its items, the car loan named with its bill', async ({
    page,
    ui,
  }) => {
    await page.goto('/bills');

    const whatsLeft = page.getByRole('region', { name: /What's left/ });
    const debts = whatsLeft.getByRole('button', { name: /Debt payments/ });
    await debts.click();

    await expect(debts).toHaveAttribute('aria-expanded', 'true');
    await expect(whatsLeft).toContainText('Car loan · paid by Car payment');
    await expect(whatsLeft).toContainText('$185.00');
    await ui.shot('bills-committed-open');
    expect(await ui.a11y('bills, a committed part open')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('shows what was spent past the plan, and where, in two more lines (#108)', async ({
    page,
    ui,
  }) => {
    // 200 over Groceries, 30 from an archived envelope, 170 outside the plan: 400 more committed.
    const item = (id: string, name: string, spent: string, over: string, archived: boolean) => ({
      id,
      name,
      allocated: archived ? '0.0000' : '400.0000',
      spent,
      amount: over,
      archived,
    });
    await page.route('**/api/periods/*/summary', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          ...DEMO_PERIOD_SUMMARY,
          committed: '4014.1000',
          left: '-374.1000',
          overPlan: '230.0000',
          notInPlan: '170.0000',
          breakdown: {
            ...DEMO_PERIOD_SUMMARY.breakdown,
            overPlan: {
              amount: '230.0000',
              items: [
                item('env-1', 'Groceries', '600.0000', '200.0000', false),
                item('env-2', 'Old fund', '30.0000', '30.0000', true),
              ],
            },
            notInPlan: {
              amount: '170.0000',
              items: [
                {
                  transactionId: 'txn-9',
                  date: '2026-08-03',
                  payeeName: 'Hardware Hut',
                  accountName: 'Checking',
                  amount: '200.0000',
                },
              ],
              itemCount: 3,
              truncated: true,
              refunds: '0.0000',
              goalWithdrawals: '20.0000',
              notCounted: [],
            },
          },
        }),
      }),
    );
    await page.goto('/bills');

    const whatsLeft = page.getByRole('region', { name: /What's left/ });
    // One part is open at a time, so each is read and photographed in turn.
    await whatsLeft.getByRole('button', { name: /Spent past envelopes \$230\.00/ }).click();
    await expect(whatsLeft).toContainText('Groceries');
    await expect(whatsLeft).toContainText('Old fund');
    await expect(whatsLeft).toContainText('archived');
    await ui.shot('bills-spent-past-envelopes');
    await whatsLeft.getByRole('button', { name: /Spent outside your plan \$170\.00/ }).click();
    await expect(whatsLeft).toContainText('and 2 more');
    await expect(whatsLeft).toContainText('Less money taken from goals');
    await expect(whatsLeft).not.toContainText('Less refunds');
    await expect(whatsLeft).not.toContainText('Already covered');

    await ui.shot('bills-spent-past-plan');
    await page.evaluate(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await page.reload();
    await whatsLeft.getByRole('button', { name: /Spent past envelopes/ }).click();
    await ui.shot('bills-spent-past-envelopes-dark');
    await whatsLeft.getByRole('button', { name: /Spent outside your plan/ }).click();
    await ui.shot('bills-spent-past-plan-dark');
    expect(await ui.a11y('bills, spent past the plan')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('says why envelopes are $0 in a month before a repeat starts, and links to it', async ({
    page,
    ui,
  }) => {
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await page.goto('/bills');
    await page.getByRole('button', { name: /Previous month/ }).click();

    const whatsLeft = page.getByRole('region', { name: /What's left/ });
    await expect(whatsLeft).toContainText('No envelopes for July 2026.');
    await expect(
      whatsLeft.getByRole('link', { name: 'Groceries repeats from August 2026' }),
    ).toHaveAttribute('href', '/budget?period=2026-08');
    await expect(whatsLeft.getByRole('link', { name: 'Add one' })).toHaveAttribute(
      'href',
      '/budget?period=2026-07',
    );

    await ui.shot('bills-envelopes-repeat-later');
    expect(await ui.a11y('bills, envelopes repeat from a later month')).toBe(0);
    ui.noErrors();
  });

  test('shows a short month as negative rather than clamping it to zero', async ({ page, ui }) => {
    // The same month for a household whose income does not cover its plan.
    await beShort(page);
    await page.goto('/bills');

    const whatsLeft = page.getByRole('region', { name: /What's left/ });
    await expect(whatsLeft).toContainText('-$1,814.10');
    await expect(whatsLeft).toContainText(/short/i);

    await ui.shot('bills-short-month');
    expect(await ui.a11y('bills and income, a short month')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('shows the three figure tiles, each from the two reads', async ({ page, ui }) => {
    await page.goto('/bills');

    // Coming in is the income total, Bills this month the bills total, Still to pay `outstanding`
    // with what is overdue beneath it: each the server's own figure, none summed in the browser.
    // The tiles come first on the page; What's left, further down, repeats some of the figures.
    await expect(
      page.getByRole('definition').filter({ hasText: '$3,640.00' }).first(),
    ).toBeVisible();
    await expect(page.getByText(/^\s*\d+ of \d+ paychecks? received\s*$/)).toBeVisible();
    await expect(
      page.getByRole('definition').filter({ hasText: '$2,301.10' }).first(),
    ).toBeVisible();
    await expect(page.getByText(/^\s*\d+ of \d+ paid\s*$/)).toBeVisible();
    await expect(page.getByRole('definition').filter({ hasText: '$608.00' }).first()).toBeVisible();
    await expect(page.getByText('$186.00 overdue')).toBeVisible();

    await ui.shot('bills-tiles');
    ui.noErrors();
  });

  test('gives a weekly bill one row per payment, each markable on its own', async ({
    page,
    ui,
  }) => {
    await page.goto('/bills');

    // Four Fridays: two paid, two still to pay — and only the two left have Mark paid.
    const due = rowsOf(page, 'Still to pay', 'Cleaner').filter({
      has: page.getByRole('button', { name: /Mark paid/ }),
    });
    await expect(due).toHaveCount(2);
    await page.getByRole('button', { name: /Show all/ }).click();
    await expect(rowsOf(page, 'Paid', 'Cleaner')).toHaveCount(2);

    await ui.shot('bills-weekly-occurrences');
    expect(await ui.a11y('a weekly bill')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('shows both figures when a bill was paid for other than its plan', async ({ page, ui }) => {
    await page.goto('/bills');

    // Paid shows the latest three until Show all.
    const showAll = page.getByRole('button', { name: /Show all/ });
    if (await showAll.isVisible()) {
      await showAll.click();
    }
    const phone = rowsOf(page, 'Paid', 'Phone');
    // $163.10 paid against a $120 plan that allows $22 of variation, so the app says so rather
    // than letting it pass as ordinary.
    await expect(phone).toContainText('$163.10');
    await expect(phone).toContainText('$120.00');
    await expect(phone).toContainText('Paid');

    await ui.shot('bills-paid-a-surprise');
    ui.noErrors();
  });

  test('says a bill is overdue without anything having swept it', async ({ page, ui }) => {
    await page.goto('/bills');

    const council = rowsOf(page, 'Still to pay', 'Council tax');
    await expect(council).toHaveCount(1);
    await expect(council).toContainText(/Overdue/);
    await expect(council).toContainText(/days? late/);

    await ui.shot('bills-overdue');
    ui.noErrors();
  });

  test('lists a bill that falls in no part of this month, and says why', async ({ page, ui }) => {
    await page.goto('/bills');

    // An irregular bill projects nothing by definition, and a yearly one is simply elsewhere.
    // Both are still bills the household has, so hiding them would read as having lost them. The
    // irregular one is listed with the bills to pay, counted only once paid (#210).
    const vet = rowsOf(page, 'Still to pay', 'Vet');
    await expect(vet).toContainText('No set date · Not counted until paid');
    await expect(vet.getByRole('button', { name: /Mark paid/ })).toBeVisible();
    await expect(rowsOf(page, 'Not due this month', 'Vet')).toHaveCount(0);
    await expect(rowsOf(page, 'Not due this month', 'Car insurance')).toContainText(
      'Every year on April 30',
    );

    await ui.shot('bills-nothing-this-month');
    ui.noErrors();
  });

  test('keeps the corrections and the bill’s own controls behind More', async ({ page, ui }) => {
    await page.goto('/bills');

    const council = rowsOf(page, 'Still to pay', 'Council tax');
    await expect(council.getByRole('button', { name: 'Edit' })).toBeHidden();
    await openMore(page, 'Council tax');
    for (const name of [/Paid a different amount/, /Paid from another account/, /Skip/, 'Edit']) {
      await expect(council.getByRole('button', { name }).first()).toBeVisible();
    }

    await ui.shot('bills-row-more');
    expect(await ui.a11y('a bill row with More open')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('marks one occurrence paid and leaves the others alone', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/bills');

    // The first Cleaner row still to pay: the first Friday nobody has settled.
    const row = rowsOf(page, 'Still to pay', 'Cleaner')
      .filter({ has: page.getByRole('button', { name: /Mark paid/ }) })
      .first();
    // The full date is read out beside the name ("Aug 21, 2026"); the block shows day and month.
    const shown = await row.innerText();
    await row.getByRole('button', { name: /Mark paid/ }).click();

    // Cleaner remembers no account, so Mark paid asks where the money came from (#115): it always
    // records a payment or links one, and never just ticks.
    const choice = page.getByRole('dialog');
    await expect(choice).toContainText('Mark Cleaner paid');
    await ui.shot('bills-mark-paid-choice');
    expect(await ui.a11y('the Mark paid choice')).toBe(0);
    await choice.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
    await choice.getByRole('button', { name: 'Save' }).click();

    await expect
      .poll(() =>
        calls.some((call) => call.method === 'PUT' && call.path.includes('/occurrences/')),
      )
      .toBe(true);
    const recorded = calls.filter((call) => call.method === 'PUT');
    expect(recorded).toHaveLength(1);
    // The date on the row that was tapped — not the bill, and not the month. Read from the DOM
    // rather than hard-coded, so this asserts the mapping rather than a date in a fixture.
    const day = Number(/[A-Z][a-z]{2} (\d{1,2}), \d{4}/.exec(shown)?.[1]);
    expect(recorded[0].path).toMatch(new RegExp(`/occurrences/\\d{4}-\\d{2}-0?${day}$`));
    // "Today" is the browser's own date, read in the page: the server's clock is UTC.
    const today = await page.evaluate(() => {
      const now = new Date();
      return `${now.getFullYear()}-${`${now.getMonth() + 1}`.padStart(2, '0')}-${`${now.getDate()}`.padStart(2, '0')}`;
    });
    expect(recorded[0].body).toEqual({
      status: 'PAID',
      today,
      paidFromAccountId: 'acc-0001',
      requireTransaction: true,
    });

    await ui.shot('bills-marked-paid');
    ui.noErrors();
  });

  test('shows income as what the month actually holds, not a monthly average', async ({
    page,
    ui,
  }) => {
    await page.goto('/bills');

    // $220 twice in the month: two rows, each the paycheck it is. A single $220 would be
    // describing a different month from the one the household is in.
    const weekend = incomeNamed(page, 'Weekend work');
    await expect(weekend).toHaveCount(2);
    await expect(weekend.first()).toContainText('$220.00');

    await ui.shot('bills-income');
    expect(await ui.a11y('the income block')).toBe(0);
    ui.noErrors();
  });

  test('marks a paycheck received with what arrived, and can undo it', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/bills');

    const paycheck = incomeNamed(page, 'Salary').first();
    await paycheck.getByRole('button', { name: /^Mark received/ }).click();

    // Pre-filled with the plan figure: the number somebody is confirming or correcting.
    const dialog = page.getByRole('dialog');
    const amount = dialog.getByLabel('Amount that arrived');
    await expect(amount).toHaveValue('3200');
    await amount.fill('3150.00');
    await ui.shot('bills-paycheck-received-dialog');
    expect(await ui.a11y('the received dialog')).toBe(0);
    await dialog.getByRole('button', { name: 'Mark received', exact: true }).click();

    await expect
      .poll(() => calls.some((call) => call.method === 'PUT' && call.path.includes('/paychecks/')))
      .toBe(true);
    const put = calls.find((call) => call.method === 'PUT')!;
    expect(put.path).toMatch(/\/api\/income\/inc-0001\/paychecks\/\d{4}-\d{2}-28$/);
    // The source has an account, so the box opens ticked and the deposit is recorded (#87).
    expect(put.body).toEqual({
      receivedAmount: '3150.00',
      recordDeposit: true,
      requireDeposit: true,
    });

    // What arrived, with the plan it replaced beneath it, and the way back under More.
    await expect(paycheck).toContainText('Received');
    await expect(paycheck).toContainText('$3,150.00');
    await expect(paycheck).toContainText('$3,200.00');
    await openMore(page, 'Salary');
    await expect(paycheck.getByRole('button', { name: 'Undo' })).toBeVisible();
    await ui.shot('bills-paycheck-received');
    await ui.noOverflow();
    ui.noErrors();
  });

  test('takes hourly pay as a take-home rate and a range of hours', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/bills');

    await page.getByRole('button', { name: 'Add a paycheck' }).first().click();
    const dialog = page.getByRole('dialog');
    await dialog.getByLabel('Hourly').check();
    await dialog.getByLabel('Name').fill('Weekend shifts');
    await dialog.getByLabel('Take-home per hour').fill('18.50');
    await dialog.getByLabel('Fewest').fill('20');
    await dialog.getByLabel('Most').fill('40');
    await dialog.getByLabel('How often').selectOption('WEEKLY');
    await dialog.getByLabel('Day of the week').selectOption('FRIDAY');
    await ui.shot('bills-income-hourly-dialog');
    expect(await ui.a11y('the income dialog, hourly')).toBe(0);
    await dialog.getByRole('button', { name: 'Save' }).click();

    await expect.poll(() => calls.some((call) => call.method === 'POST')).toBe(true);
    const post = calls.find((call) => call.method === 'POST' && call.path === '/api/income')!;
    expect(post.body).toMatchObject({
      payKind: 'HOURLY',
      hourlyRate: '18.50',
      minHours: '20',
      maxHours: '40',
    });
    expect(post.body).not.toHaveProperty('amount');
    ui.noErrors();
  });

  test('asks from when a change to pay applies', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/bills');

    await openMore(page, 'Salary');
    await incomeNamed(page, 'Salary').first().getByRole('button', { name: 'Edit the whole schedule' }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog).not.toContainText('From when?');
    await dialog.getByLabel('Amount each time').fill('3400');
    await expect(dialog).toContainText('From when?');
    await dialog.getByLabel('From a date').check();
    await dialog.locator('#income-effective-from').fill('2026-09-01');
    await ui.shot('bills-income-from-when');
    expect(await ui.a11y('the income dialog, from when')).toBe(0);
    await dialog.getByRole('button', { name: 'Save' }).click();

    await expect.poll(() => calls.some((call) => call.method === 'PATCH')).toBe(true);
    expect(calls.find((call) => call.method === 'PATCH')!.body).toMatchObject({
      payKind: 'FIXED',
      amount: '3400',
      effectiveFrom: '2026-09-01',
    });
    ui.noErrors();
  });

  test("a paycheck's More says its own figures, and changes them from there", async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/bills');

    // Not received: the date's plan, opened on that figure, changed from that pay date.
    const paycheck = incomeNamed(page, 'Salary').first();
    await openMore(page, 'Salary');
    await expect(paycheck).toContainText('Planned $3,200.00');
    await expect(paycheck.getByRole('button', { name: 'Edit the whole schedule' })).toBeVisible();
    await ui.shot('bills-paycheck-more');
    await paycheck.getByRole('button', { name: 'Change the planned amount' }).click();
    const plan = page.getByRole('dialog');
    await expect(plan.getByLabel('Planned for this paycheck')).toHaveValue('3200');
    await expect(plan).toContainText('No money moves.');
    await plan.getByLabel('Planned for this paycheck').fill('3300');
    await ui.shot('bills-paycheck-planned-dialog');
    expect(await ui.a11y('the planned amount dialog')).toBe(0);
    await plan.getByRole('button', { name: 'Save' }).click();
    await expect.poll(() => calls.some((call) => call.method === 'PATCH')).toBe(true);
    const patch = calls.find((call) => call.method === 'PATCH')!.body;
    expect(patch).toMatchObject({
      amount: '3300',
      effectiveFrom: expect.stringMatching(/^\d{4}-\d{2}-28$/),
    });
    // The amount alone, so the server refuses to turn later hourly pay fixed.
    expect(patch).not.toHaveProperty('payKind');

    // Mark received: what arrived, opened on what was recorded rather than on the plan.
    await paycheck.getByRole('button', { name: /^Mark received/ }).click();
    const receive = page.getByRole('dialog');
    await receive.getByLabel('Amount that arrived').fill('3150.00');
    await receive.getByRole('button', { name: 'Mark received', exact: true }).click();
    await expect(page.getByRole('dialog')).toHaveCount(0);
    // The row's More may still be open from before; open it only if it is not.
    const more = paycheck.locator('details.row-more');
    if (!(await more.evaluate((details) => (details as HTMLDetailsElement).open))) {
      await openMore(page, 'Salary');
    }
    await expect(paycheck).toContainText('Received $3,150.00');
    await paycheck.getByRole('button', { name: 'Change the amount received' }).click();
    const again = page.getByRole('dialog');
    await expect(again.getByLabel('Amount that arrived')).toHaveValue('3150');
    await expect(again).toContainText('Prefilled with what you recorded.');
    await expect(again).toContainText('The deposit stays in its account.');
    await ui.shot('bills-paycheck-change-received');
    expect(await ui.a11y('the change received dialog')).toBe(0);
    // The amount alone: the deposit it recorded is amended where it is, never recorded again.
    await again.getByLabel('Amount that arrived').fill('3160.00');
    await again.getByRole('button', { name: 'Mark received', exact: true }).click();
    await expect.poll(() => calls.filter((call) => call.method === 'PUT').length).toBe(2);
    expect(calls.filter((call) => call.method === 'PUT')[1].body).toEqual({
      receivedAmount: '3160.00',
      requireDeposit: true,
    });
    ui.noErrors();
  });

  test('retires a source with the last day it counts', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/bills');

    await openMore(page, 'Weekend work');
    await incomeNamed(page, 'Weekend work').first().getByRole('button', { name: 'Retire' }).click();
    const dialog = page.getByRole('dialog');
    await dialog.getByLabel('Last day it counts').fill('2026-08-21');
    await ui.shot('bills-income-retire');
    expect(await ui.a11y('the retire dialog')).toBe(0);
    await dialog.getByRole('button', { name: 'Retire' }).click();

    await expect.poll(() => calls.some((call) => call.method === 'PATCH')).toBe(true);
    expect(calls.find((call) => call.method === 'PATCH')!.body).toMatchObject({
      active: false,
      endDate: '2026-08-21',
    });
    ui.noErrors();
  });

  test('says which section failed, and keeps the rest', async ({ page, ui }) => {
    await page.route('**/api/income?*', (route) =>
      route.fulfill({
        status: 500,
        contentType: 'application/problem+json',
        body: JSON.stringify({ status: 500, title: 'Internal Server Error' }),
      }),
    );
    await page.goto('/bills');

    await expect(page.getByRole('region', { name: 'Coming in' }).getByRole('alert')).toBeVisible();
    await expect(rowsOf(page, 'Still to pay', 'Council tax')).toHaveCount(1);

    await ui.shot('bills-income-failed');
    expect(await ui.a11y('bills, income failed to load')).toBe(0);
  });
  test('links to the envelopes screen rather than rebuilding it', async ({ page, ui }) => {
    await page.goto('/bills');

    const envelopes = page.getByRole('region', { name: /Envelopes/ });
    await expect(envelopes).toContainText('$700.00');
    await expect(envelopes.getByRole('link')).toHaveAttribute('href', '/budget');

    await ui.shot('bills-envelopes-block');
    ui.noErrors();
  });

  test('adds a bill without asking for anything the schedule does not use', async ({
    page,
    ui,
  }) => {
    await page.goto('/bills');

    await page
      .getByRole('button', { name: /Add a bill|Add your first bill/ })
      .first()
      .click();
    const dialog = page.getByRole('dialog');
    // Exact, because getByLabel matches a substring case-insensitively and would otherwise also
    // find the "The amount varies" checkbox — which has no inputmode and never would.
    const amount = dialog.getByLabel('Amount', { exact: true });
    await expect(amount).toHaveAttribute('inputmode', 'decimal');
    // Deliberately not type="number": that hands back a double (ADR-0006).
    await expect(amount).toHaveAttribute('type', 'text');

    // A monthly bill asks for a day of the month and for nothing a monthly bill cannot use:
    // sending a weekday with it is a 400, and a form that collected one would be unusable.
    await expect(dialog.getByLabel(/Day of the month/i)).toBeVisible();
    await expect(dialog.getByLabel(/Weekday/i)).toHaveCount(0);

    await ui.shot('bills-add-dialog');
    expect(await ui.a11y('the add-a-bill dialog')).toBe(0);
    ui.noErrors();
  });
});

test.describe('bills and income, as a viewer', () => {
  test('shows every figure and offers nothing to change', async ({ page, ui }) => {
    await mockApi(page, { session: 'viewer' });
    await page.goto('/bills');

    // A VIEWER reads a household's whole financial plan. It must not be able to alter one figure.
    await expect(page.locator('body')).toContainText('$25.90');
    await expect(page.getByRole('button', { name: /Mark paid/ })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Add a bill/ })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Add a paycheck|^Mark received/ })).toHaveCount(0);
    // Owed is a balance and reads the same for everybody; it is not part of the subtraction.
    await expect(page.getByRole('region', { name: 'Owed' })).toContainText('$26,480.00');

    await ui.shot('bills-viewer');
    expect(await ui.a11y('bills and income, as a viewer')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('bills and income, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner' });
  });

  test('reads correctly in the dark, including the figures that mean trouble', async ({
    page,
    ui,
  }) => {
    await page.goto('/bills');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');

    // The two places colour carries meaning. Both are marked by words as well — "Overdue", and
    // the sign — but a colour that contradicted them would still be worse than no colour.
    await expect(page.getByRole('region', { name: 'Still to pay' })).toContainText(/Overdue/);

    await ui.shot('bills-overview-dark');
    expect(await ui.a11y('bills and income, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('shows paychecks and the hourly form in the dark', async ({ page, ui }) => {
    await page.goto('/bills');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(incomeNamed(page, 'Salary')).toHaveCount(1);

    await page.getByRole('button', { name: 'Add a paycheck' }).first().click();
    await page.getByRole('dialog').getByLabel('Hourly').check();
    await ui.shot('bills-income-hourly-dialog-dark');
    expect(await ui.a11y('the hourly income dialog, dark')).toBe(0);
    ui.noErrors();
  });

  test('shows a short month in the dark without the colour reading as success', async ({
    page,
    ui,
  }) => {
    await beShort(page);
    await page.goto('/bills');

    const whatsLeft = page.getByRole('region', { name: /What's left/ });
    // -$1,814.10 since slice 11: the goals' $310.00 is the fifth term (goals.md, decision 2).
    await expect(whatsLeft).toContainText('-$1,814.10');

    await ui.shot('bills-short-month-dark');
    expect(await ui.a11y('bills and income, a short month in dark')).toBe(0);
    ui.noErrors();
  });
});
