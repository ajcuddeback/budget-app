import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import {
    DEMO_TRANSACTIONS,
    DEMO_PERIOD_SUMMARY,
    DEMO_PERIOD_SUMMARY_OVERSPENT,
    DEMO_PERIOD_SUMMARY_SHORT,
    DEMO_PERIOD_SUMMARY_WITH_EXTRA,
} from '../../fixtures/demo-data.js';
import type { Page } from '@playwright/test';

/**
 * Screens for the slice 7 guides: see-whats-left-this-month, add-a-bill, mark-a-bill-paid and
 * add-your-income.
 *
 * The page opens on the CURRENT month and the mock projects each schedule into it, so the dates
 * in these shots move with the calendar while the cases stay put: a weekly bill with a row per
 * week, an overdue one, one paid for more than was budgeted, an irregular one and a retired one.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner' });
});

const bill = (page: Page, name: string) => page.locator('.bill').filter({ hasText: name });

const whatsLeft = (page: Page) =>
  page.locator('section').filter({ hasText: "What's left this month" }).first();

test('@doc the bills page, and the figure it leads with', async ({ page, doc }) => {
  doc.guide('see-whats-left-this-month');

  await page.goto('/bills');
  await expect(page.getByRole('heading', { name: 'Bills & income', level: 1 })).toBeVisible();

  await doc.capture(
    'page',
    'The Budget page: the month picker, what is left this month, income, bills and envelopes.',
    { fullPage: true },
  );

  await doc.capture(
    'whats-left',
    'The What’s left this month card: one figure, with income expected, committed this month and its four parts, and still to pay beneath it.',
    { focus: whatsLeft(page) },
  );

  await whatsLeft(page).getByRole('button', { name: /Debt payments/ }).click();
  await doc.capture(
    'debt-payments',
    'Debt payments opened: the car loan paid by the Car payment bill, the student loan and Visa at their minimums.',
    { focus: whatsLeft(page) },
  );
  await whatsLeft(page).getByRole('button', { name: /Debt payments/ }).click();

  await doc.capture(
    'month',
    'The month picker at the top of the page, with Previous month and Next month either side of the month name.',
    { highlight: page.getByRole('navigation', { name: 'Choose a month' }), step: 2 },
  );

  await doc.capture(
    'envelopes',
    'The Envelopes card at the foot of the page: what is set aside this month, and an Open envelopes button.',
    { focus: page.locator('section').filter({ hasText: 'Set aside this month' }).first() },
  );

  // Slice 10 added a fourth term to the subtraction and this card beside it. Captured here
  // because the guide has to explain a figure that moved under a reader who saw it last month.
  await doc.capture(
    'owed',
    'The Owed card: owed in all, the minimums a month, how many debts, and the note saying which part of the minimums comes off what is left.',
    { focus: page.locator('section.card').filter({ hasText: 'Owed in all' }).first() },
  );
});

test('@doc the bills page in a month that does not add up', async ({ page, doc }) => {
  doc.guide('see-whats-left-this-month');

  // Registered after the mock, so it wins: the same household in a month where the income does
  // not cover the plan. A screen that clamped this to zero would hide exactly what matters.
  await page.route('**/api/periods/*/summary', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(DEMO_PERIOD_SUMMARY_SHORT),
    }),
  );

  await page.goto('/bills');
  await expect(page.getByText('short this month')).toBeVisible();
  await doc.capture(
    'short',
    'The same card showing a negative figure labelled short this month, with a note under it.',
    { focus: whatsLeft(page) },
  );
});

test('@doc the debt plan\'s extra is its own row of the debt payments', async ({ page, doc }) => {
  doc.guide('see-whats-left-this-month');

  await page.route('**/api/periods/*/summary', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(DEMO_PERIOD_SUMMARY_WITH_EXTRA),
    }),
  );

  await page.goto('/bills');
  await whatsLeft(page).getByRole('button', { name: /Debt payments/ }).click();
  await expect(page.getByText('Debt plan extra')).toBeVisible();
  await doc.capture(
    'plan-extra',
    'Debt payments opened: the car loan, the student loan and Visa, and Debt plan extra $20.00 as its own row.',
    { focus: whatsLeft(page) },
  );
});

test('@doc a committed part at zero says why', async ({ page, doc }) => {
  doc.guide('see-whats-left-this-month');

  // The same household with its two planned goals gone: what remains is one goal already reached
  // and one archived. The goals' $310.00 comes back to what is left, and the line says why.
  const goals = Number(DEMO_PERIOD_SUMMARY.goalsSetAside);
  const noGoals = {
    ...DEMO_PERIOD_SUMMARY,
    goalsSetAside: '0.0000',
    left: (Number(DEMO_PERIOD_SUMMARY.left) + goals).toFixed(4),
    committed: (Number(DEMO_PERIOD_SUMMARY.committed) - goals).toFixed(4),
    breakdown: {
      ...DEMO_PERIOD_SUMMARY.breakdown,
      goals: {
        amount: '0.0000',
        items: [],
        notCounted: [
          { id: 'gol-0003', name: 'New laptop', reason: 'NOTHING_THIS_MONTH' },
          { id: 'gol-0004', name: 'Wedding gift', reason: 'ARCHIVED' },
        ],
      },
    },
  };
  await page.route('**/api/periods/*/summary', (route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(noGoals) }),
  );

  await page.goto('/bills');
  await expect(page.getByText('Nothing counts here this month:')).toBeVisible();
  await doc.capture(
    'zero-why',
    'Goals at $0.00, with Nothing counts here this month: New laptop, nothing planned for this month, and Wedding gift, archived.',
    { focus: whatsLeft(page) },
  );
});

test('@doc envelopes at zero in a month before a repeat starts', async ({ page, doc }) => {
  doc.guide('see-whats-left-this-month');
  // July is the month before the demo's repeating Groceries envelope starts.
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));

  await page.goto('/bills');
  await page.getByRole('button', { name: /Previous month/ }).click();
  await expect(page.getByText('No envelopes for July 2026.')).toBeVisible();
  await doc.capture(
    'envelopes-zero',
    'July 2026, with Envelopes at $0.00 and No envelopes for July 2026., then Groceries repeats from August 2026 and Add one.',
    {
      focus: whatsLeft(page),
      highlight: page.getByRole('link', { name: 'Groceries repeats from August 2026' }),
    },
  );
});

test('@doc the bills page as a viewer', async ({ page, doc }) => {
  doc.guide('see-whats-left-this-month');
  await mockApi(page, { session: 'viewer' });

  await page.goto('/bills');
  await expect(page.getByRole('heading', { name: 'Bills & income', level: 1 })).toBeVisible();
  await doc.capture(
    'viewer',
    'The page for someone whose role is Viewer: every figure and every bill, and nothing to click.',
    { fullPage: true },
  );
});

test('@doc adding a bill', async ({ page, doc }) => {
  doc.guide('add-a-bill');

  await page.goto('/bills');
  await doc.capture('bills-block', 'The Your bills card, with its totals and the Add a bill button.', {
    highlight: page.getByRole('button', { name: 'Add a bill' }),
    step: 2,
  });

  await page.getByRole('button', { name: 'Add a bill' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Name').fill('Season ticket');
  await dialog.getByLabel('Amount', { exact: true }).fill('94');
  await doc.capture(
    'form',
    'The Add a bill window with a name and an amount filled in, and When it is due beneath them.',
    { step: 3 },
  );

  const schedule = dialog.getByRole('group', { name: 'When it is due' });
  await dialog.getByLabel('How often').selectOption('MONTHLY');
  await dialog.getByLabel('Day of the month').selectOption('5');
  await doc.capture(
    'monthly',
    'When it is due set to Every month, with Day of the month set to 5 and a note about shorter months.',
    { highlight: schedule, step: 5 },
  );

  await doc.capture(
    'starts-on',
    'Starts on, under When it is due, left empty for a bill you already pay.',
    { highlight: dialog.getByLabel('Starts on (optional)'), step: 6 },
  );

  await dialog.getByLabel('How often').selectOption('FORTNIGHTLY');
  await dialog.getByLabel('First payment').fill('2026-12-24');
  await doc.capture(
    'fortnightly',
    'When it is due set to Every other week, with First payment 24 December 2026 and Day of the week set to Thursday from it.',
    { highlight: schedule },
  );

  await dialog.getByLabel('How often').selectOption('IRREGULAR');
  await doc.capture(
    'irregular',
    'When it is due set to Irregular, with a note that it has no set date and you record each payment as it happens.',
    { highlight: schedule },
  );

  await dialog.getByLabel('How often').selectOption('MONTHLY');
  await dialog.getByLabel('Day of the month').selectOption('5');
  const paidFrom = dialog.getByLabel('Paid from');
  await paidFrom.selectOption({ label: 'Travel Card' });
  await doc.capture('paid-from', 'Paid from, with Travel Card chosen.', {
    highlight: paidFrom,
    step: 7,
  });
  const payUrl = dialog.getByLabel('Where to pay (optional)');
  await payUrl.fill('https://www.example.com/pay');
  await doc.capture('pay-url', 'Where to pay, with an https web address typed in.', {
    highlight: payUrl,
  });

  await dialog.getByLabel('This bill pays off a debt').check();
  await dialog.getByLabel('Type').selectOption('CAR_LOAN');
  await dialog.getByLabel('Balance now').fill('9800');
  await dialog.getByLabel('Annual rate').fill('5.9');
  const debtChoice = dialog.locator('.debt-choice');
  await doc.capture(
    'pays-off-debt',
    'This bill pays off a debt ticked, with Create the debt now chosen: the name from the bill, a car loan of $9,800 at 5.9%.',
    { highlight: debtChoice },
  );
  await dialog.getByLabel('Link a debt you already have').check();
  await doc.capture(
    'link-debt',
    'Link a debt you already have, with Which debt listing the debts no bill pays yet.',
    { highlight: debtChoice },
  );
  await dialog.getByLabel('This bill pays off a debt').uncheck();

  await dialog.getByLabel('The amount varies').check();
  await doc.capture('varies', 'The amount varies ticked, with a Give or take box underneath it.', {
    highlight: dialog.getByLabel('Give or take'),
    step: 10,
  });
});

test('@doc retiring, restoring and deleting a bill', async ({ page, doc }) => {
  doc.guide('add-a-bill');

  await page.goto('/bills');
  // Phone is fully paid this month, so it sits behind the Paid line.
  await page.getByRole('button', { name: /^Paid \(\d+\)/ }).click();
  const phone = bill(page, 'Phone');
  await doc.capture(
    'bill-actions',
    'The Phone bill, with Edit, Retire and Delete beside its name and budgeted amount.',
    { highlight: phone.getByRole('button', { name: 'Retire' }), step: 2 },
  );

  await phone.getByRole('button', { name: 'Retire' }).click();
  await doc.capture(
    'retire-confirm',
    'The Retire Phone? window, saying it stops being listed in new months and keeps what you have recorded.',
    { step: 3 },
  );
  await page.getByRole('button', { name: 'Cancel' }).click();

  const retired = page.locator('.row.retired').filter({ hasText: 'Old gym' });
  await doc.capture(
    'retired-list',
    'The Retired bills list at the foot of the Your bills card, with a Restore button.',
    { highlight: retired.getByRole('button', { name: 'Restore' }) },
  );

  await bill(page, 'Council tax').getByRole('button', { name: 'Delete' }).click();
  await doc.capture(
    'delete-confirm',
    'The Delete Council tax? window, saying your transactions are kept because a bill is a plan, not a payment.',
    {},
  );
});

test('@doc marking a bill paid', async ({ page, doc }) => {
  doc.guide('mark-a-bill-paid');

  await page.goto('/bills');
  const cleaner = bill(page, 'Cleaner');
  await doc.capture(
    'weekly',
    'The Cleaner bill: one row for each week of the month, each with its own date, status and Mark paid button.',
    { highlight: cleaner, step: 2 },
  );

  const third = cleaner.locator('.occurrence').nth(2);
  await doc.capture('mark-paid', 'The third week of the Cleaner bill, with its Mark paid button ringed.', {
    highlight: third.getByRole('button', { name: 'Mark paid' }),
    step: 3,
  });

  // The Cleaner has no account of its own and nothing is remembered yet, so Mark paid asks.
  await third.getByRole('button', { name: 'Mark paid' }).click();
  const ask = page.getByRole('dialog');
  await expect(ask.getByRole('heading', { name: /^Mark Cleaner paid$/ })).toBeVisible();
  await doc.capture(
    'ask-how',
    'The Mark Cleaner paid window: the amount and due date, a Paid from list, and the buttons Record it, Use a transaction already recorded and Cancel.',
    { focus: ask },
  );

  await ask.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
  await doc.capture(
    'ask-how-chosen',
    'The same window with Everyday Checking chosen in Paid from.',
    { highlight: ask.getByLabel('Paid from'), focus: ask, step: 1 },
  );

  await ask.getByRole('button', { name: 'Record it' }).click();
  await expect(page.getByText('Marked paid.')).toBeVisible();
  await doc.capture('banner', 'A banner at the top of the page reading Marked paid.', {
    focus: page.locator('.alert-success'),
  });
  await expect(cleaner.getByRole('button', { name: 'Mark paid' })).toHaveCount(1);
  await doc.capture(
    'marked',
    'The Cleaner bill with the third week now tagged Paid and You recorded this, and no Mark paid button left on that row.',
    { highlight: cleaner.locator('.occurrence').nth(2), step: 4 },
  );

  // The account is remembered, but the bill has none of its own, so the window opens again with
  // the last-used account already chosen, and Record it confirms.
  await cleaner.locator('.occurrence').nth(3).getByRole('button', { name: 'Mark paid' }).click();
  const again = page.getByRole('dialog');
  await expect(again.getByLabel('Paid from')).toHaveValue('acc-0001');
  await doc.capture(
    'ask-how-remembered',
    'The window opened again for the next Friday, with Everyday Checking already chosen in Paid from and Record it ready.',
    { focus: again },
  );
  await again.getByRole('button', { name: 'Record it' }).click();
  await expect(page.getByText('Marked paid.')).toBeVisible();
});

test('@doc Mark paid is one tap when the bill has an account', async ({ page, doc }) => {
  doc.guide('mark-a-bill-paid');
  await mockApi(page, {
    session: 'owner',
    adjustBills: (bills) => {
      for (const one of bills) {
        if (one.name === 'Cleaner') {
          one.paidFromAccountId = 'acc-0001';
          one.paidFromAccountName = 'Everyday Checking';
        }
      }
    },
  });
  await page.goto('/bills');
  const cleaner = bill(page, 'Cleaner');
  await cleaner.locator('.occurrence').nth(2).getByRole('button', { name: 'Mark paid' }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await expect(page.getByText('Marked paid.')).toBeVisible();
  await doc.capture(
    'one-tap',
    'The Cleaner bill after one tap on Mark paid: a banner reading Marked paid, and the row tagged Paid from Everyday Checking.',
    { focus: cleaner },
  );
});

test('@doc Mark paid with no account to pay from', async ({ page, doc }) => {
  doc.guide('mark-a-bill-paid');
  await page.route(/\/api\/accounts(\?.*)?$/, (route) =>
    route.request().method() === 'GET'
      ? route.fulfill({
          json: { content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 },
        })
      : route.fallback(),
  );
  await page.goto('/bills');
  const cleaner = bill(page, 'Cleaner');
  await cleaner.locator('.occurrence').nth(2).getByRole('button', { name: 'Mark paid' }).click();
  const ask = page.getByRole('dialog');
  await expect(ask.getByText('Add an account to record this payment.')).toBeVisible();
  await doc.capture(
    'no-account',
    'The Mark Cleaner paid window with no accounts: the line Add an account to record this payment with an Add an account link, and no Record it button.',
    { focus: ask },
  );
  await ask.getByRole('button', { name: 'Cancel' }).click();
  const row = cleaner.locator('.occurrence').nth(2);
  await row.getByText('Correct this').click();
  await row.getByRole('button', { name: 'Paid a different amount…' }).click();
  const different = page.getByRole('dialog');
  await expect(different.getByText('Add an account to record this payment.')).toBeVisible();
  await doc.capture(
    'different-no-account',
    'The What did you pay for Cleaner? window with no accounts: the same Add an account line, and Record it dimmed.',
    { focus: different },
  );
});

test('@doc Paid, no transaction on an older bill', async ({ page, doc }) => {
  doc.guide('mark-a-bill-paid');
  await mockApi(page, {
    session: 'owner',
    adjustBills: (bills) => {
      for (const one of bills) {
        if (one.name === 'Cleaner') {
          const row = one.occurrences[0];
          Object.assign(row, {
            status: 'PAID',
            actualAmount: row.expectedAmount,
            paidDate: row.dueDate,
            recorded: true,
            paidWithoutTransaction: true,
          });
        }
      }
    },
  });
  await page.goto('/bills');
  const row = bill(page, 'Cleaner').locator('.occurrence').first();
  await expect(row.getByText('Paid, no transaction')).toBeVisible();
  await doc.capture(
    'paid-no-transaction',
    'The first Cleaner row tagged Paid and Paid, no transaction, with a Link a transaction button beside it.',
    { highlight: row.getByRole('button', { name: /Link a transaction/ }), focus: row, step: 1 },
  );
  await row.getByRole('button', { name: /Link a transaction/ }).click();
  await expect(page.getByRole('dialog')).toBeVisible();
  await doc.capture(
    'link-a-transaction',
    'The Use a transaction already recorded window opened from Link a transaction, listing recent payments with a Use this one button each.',
    { step: 2 },
  );
});

test('@doc correcting what was recorded against a bill', async ({ page, doc }) => {
  doc.guide('mark-a-bill-paid');

  await page.goto('/bills');
  const cleaner = bill(page, 'Cleaner');
  const first = cleaner.locator('.occurrence').first();

  await doc.capture('correct-this', 'The first Cleaner row, with Correct this beneath it.', {
    highlight: first.getByText('Correct this'),
    step: 6,
  });

  const unpaid = cleaner.locator('.occurrence').nth(2);
  await unpaid.getByText('Correct this').click();
  await doc.capture(
    'correct-due',
    'Correct this opened on a row still to pay, showing Paid a different amount, Paid from another account, Use a transaction already recorded and Skip.',
    { focus: unpaid },
  );
  await unpaid.getByText('Correct this').click();

  await first.getByText('Correct this').click();
  await doc.capture(
    'correct-open',
    'Correct this opened, showing Paid a different amount, Skip, Mark as due and Forget.',
    {},
  );

  await first.getByRole('button', { name: 'Paid a different amount…' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Amount paid').fill('45.00');
  await doc.capture(
    'other-amount',
    'The What did you pay for Cleaner? window, with Amount paid and Date paid.',
    { step: 7 },
  );
  await dialog.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
  await doc.capture(
    'paid-from',
    'The Paid from list in the same window, set to Everyday Checking.',
    { highlight: dialog.getByLabel('Paid from'), step: 9 },
  );
  await dialog.getByRole('button', { name: 'Cancel' }).click();

  // Correct this is a <details> and stays open across the dialog, so clicking the summary again
  // would collapse it and hide Forget.
  await first.getByRole('button', { name: 'Forget' }).click();
  await doc.capture(
    'forget-confirm',
    'The Forget what was recorded? window, explaining it is not the same as marking the bill due.',
    {},
  );
});

test('@doc a bill paid from an account', async ({ page, doc }) => {
  doc.guide('mark-a-bill-paid');

  await page.goto('/bills');
  // Fully paid bills are folded into the Paid line.
  await page.getByRole('button', { name: /^Paid \(\d+\)/ }).click();
  const rent = page.locator('.bill').filter({ has: page.locator('.row-title', { hasText: /^Rent$/ }) });
  await doc.capture(
    'paid-from-row',
    'The Rent row tagged Paid, with Paid from Everyday Checking beside the date it was paid.',
    { highlight: rent.getByRole('link', { name: 'Paid from Everyday Checking' }), focus: rent },
  );

  const car = bill(page, 'Car payment').first();
  await doc.capture('pay-at', 'The Car payment bill with Pay at ally.com under its name.', {
    highlight: car.getByRole('link', { name: /Pay at ally\.com/ }),
    focus: car,
  });

  const filter = page.getByLabel('Show bills paid from');
  await filter.selectOption({ label: 'Travel Card' });
  await expect(page.getByText('On Travel Card: Phone')).toBeVisible();
  await doc.capture(
    'by-account',
    'Show bills paid from set to Travel Card, with what its bills come to this month underneath.',
    { highlight: filter, focus: page.locator('.account-filter') },
  );
});

test('@doc skipping a bill this month', async ({ page, doc }) => {
  doc.guide('mark-a-bill-paid');

  await page.goto('/bills');
  const cleaner = bill(page, 'Cleaner');
  const last = cleaner.locator('.occurrence').last();
  await last.getByText('Correct this').click();
  await last.getByRole('button', { name: 'Skip' }).click();
  await expect(page.getByText('Skipped for this month.')).toBeVisible();
  await doc.capture('skipped', 'The last row of the Cleaner bill, now tagged Skipped and You recorded this.', {
    highlight: cleaner.locator('.occurrence').last(),
  });
});

test('@doc a bill that is overdue, and one paid for more than budgeted', async ({ page, doc }) => {
  doc.guide('mark-a-bill-paid');

  await page.goto('/bills');
  await doc.capture('overdue', 'The Council tax bill, its row tagged Due and Overdue.', {
    focus: bill(page, 'Council tax'),
  });

  await page.getByRole('button', { name: /^Paid \(\d+\)/ }).click();
  await doc.capture(
    'surprising',
    'The Phone bill row showing Budgeted and Paid side by side, tagged Not what was budgeted.',
    { focus: bill(page, 'Phone') },
  );

  await doc.capture('totals', 'The three totals above the bills list: bills this month, still to pay and overdue.', {
    focus: page.locator('section').filter({ hasText: 'Your bills' }).first().locator('.terms'),
  });

  const vet = bill(page, 'Vet');
  await doc.capture('irregular', 'The Vet bill, with no dates of its own and a Record a payment button.', {
    highlight: vet.getByRole('button', { name: 'Record a payment' }),
    step: 2,
  });

  await vet.getByRole('button', { name: 'Record a payment' }).click();
  await doc.capture(
    'irregular-form',
    'The Record a payment for Vet window, asking for the date it was due, the amount paid and the date paid.',
    { step: 3 },
  );
});

test('@doc adding an income source on the bills page', async ({ page, doc }) => {
  doc.guide('add-your-income');

  await page.goto('/bills');
  await doc.capture(
    'income-block',
    'The Income card: what is expected this month, each source, and the Add an income source button.',
    { highlight: page.getByRole('button', { name: 'Add an income source' }), step: 2 },
  );

  await page.getByRole('button', { name: 'Add an income source' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Name').fill('Pension');
  await dialog.getByLabel('Amount each time').fill('410');
  await dialog.getByLabel('How often').selectOption('MONTHLY');
  await dialog.getByLabel('Day of the month').selectOption('12');
  await doc.capture(
    'form',
    'The Add an income source window with a name, an amount each time, when it arrives and the account it lands in.',
    { step: 3 },
  );
  await dialog.getByRole('button', { name: 'Cancel' }).click();

  await page.getByRole('button', { name: 'Add an income source' }).click();
  await dialog.getByLabel('Hourly').check();
  await dialog.getByLabel('Name').fill('Weekend shifts');
  await dialog.getByLabel('Take-home per hour').fill('18.50');
  await dialog.getByLabel('Fewest').fill('20');
  await dialog.getByLabel('Most').fill('40');
  await doc.capture(
    'hourly',
    'The Add an income source window set to Hourly, with take-home per hour and the fewest and most hours a week.',
    { step: 4 },
  );
  await dialog.getByRole('button', { name: 'Cancel' }).click();

  const weekend = page.locator('.row').filter({ hasText: 'Weekend work' }).first();
  await doc.capture(
    'arrivals',
    'The Weekend work income source with a row per paycheck: one received, one still planned with a Received button.',
    { focus: weekend },
  );

  await weekend.locator('.paycheck').nth(1).getByRole('button', { name: 'Received' }).click();
  await expect(page.getByRole('dialog').getByText('This income has no account.')).toBeVisible();
  await doc.capture(
    'received-no-account',
    'The window that marks a Weekend work paycheck received, for a source with no account: This income has no account. Use a deposit already recorded, and a Deposit list.',
    { focus: page.getByRole('dialog') },
  );
  await page.getByRole('dialog').getByRole('button', { name: 'Cancel' }).click();

  // A deposit near the pay date for Use a deposit already recorded to offer, nothing suggested.
  await page.route(/\/deposit-candidates/, async (route) => {
    const payDate = new URL(route.request().url()).pathname.split('/')[5];
    const northwind = DEMO_TRANSACTIONS.find((row) => row.payeeName === 'Northwind Systems')!;
    return route.fulfill({
      json: {
        currency: 'USD',
        transactions: [
          {
            id: 'txn-5100',
            accountId: northwind.accountId,
            accountName: northwind.accountName,
            date: payDate,
            amount: northwind.amount,
            currency: northwind.currency,
            payeeName: northwind.payeeName,
            daysFromDue: 0,
            suggestedBy: null,
          },
        ],
        truncated: false,
        debtPrompt: false,
        existingPayment: null,
      },
    });
  });

  const salary = page.locator('.row').filter({ hasText: 'Salary' }).first();
  await salary.locator('.paycheck').first().getByRole('button', { name: 'Received' }).click();
  const received = page.getByRole('dialog');
  const deposit = received.getByLabel('Add to Everyday Checking');
  await expect(deposit).toBeChecked();
  await doc.capture(
    'add-to-account',
    'The window that marks the Salary paycheck received, asking How did it arrive? with Add to Everyday Checking chosen, and Use a deposit already recorded beside it.',
    { focus: received, highlight: deposit },
  );

  await received.getByLabel('Use a deposit already recorded').check();
  await expect(received.getByLabel('Deposit', { exact: true })).toBeVisible();
  await received.getByLabel('Deposit', { exact: true }).selectOption({ index: 1 });
  await doc.capture(
    'use-deposit',
    'The same window with Use a deposit already recorded chosen: a Deposit list showing the Northwind Systems deposit, and no Amount that arrived box.',
    { focus: received },
  );

  await received.getByLabel('Add to Everyday Checking').check();
  await received.getByLabel('Amount that arrived').fill('3150.00');
  await doc.capture(
    'received',
    'The same window back on Add to Everyday Checking, with 3150.00 typed over the plan in Amount that arrived.',
    { focus: received },
  );
  await received.getByRole('button', { name: 'Received', exact: true }).click();
  await expect(salary.getByText('In Everyday Checking')).toBeVisible();
  await doc.capture(
    'received-row',
    'The Salary paycheck tagged Received, showing the plan and what arrived, with In Everyday Checking and an Undo button.',
    { focus: salary },
  );

  await page
    .locator('.row')
    .filter({ hasText: 'Salary' })
    .first()
    .getByRole('button', { name: 'Edit' })
    .click();
  const edit = page.getByRole('dialog');
  await edit.getByLabel('Amount each time').fill('3400');
  await edit.getByLabel('From a date').check();
  await edit.locator('#income-effective-from').fill('2026-09-01');
  await doc.capture(
    'from-when',
    'The Edit income source window after changing the amount, asking From when? with a date chosen.',
  );
  await edit.getByRole('button', { name: 'Cancel' }).click();

  await weekend.getByRole('button', { name: 'Retire' }).click();
  await doc.capture(
    'retire',
    'The Retire window, asking for the last day the income source counts.',
  );
  await page.getByRole('dialog').getByRole('button', { name: 'Cancel' }).click();

  await doc.capture(
    'retired',
    'The Retired income sources list, with a Restore button beside the one that is retired.',
    { focus: page.locator('.row.retired').filter({ hasText: 'Old retainer' }) },
  );
});

test('@doc spending past the plan lowers what is left, and says where', async ({ page, doc }) => {
  doc.guide('see-whats-left-this-month');

  await page.route('**/api/periods/*/summary', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(DEMO_PERIOD_SUMMARY_OVERSPENT),
    }),
  );

  await page.goto('/bills');
  await expect(page.getByRole('button', { name: /Spent past envelopes/ })).toBeVisible();
  await doc.capture(
    'overspent',
    'The What’s left card after overspending: the usual four parts, then Spent past envelopes and Spent outside your plan, and a smaller figure.',
    { focus: whatsLeft(page) },
  );

  await whatsLeft(page).getByRole('button', { name: /Spent past envelopes/ }).click();
  await doc.capture(
    'over-envelopes',
    'Spent past envelopes opened: Groceries, spent $460.00 of $400.00, and $60.00 over.',
    { focus: whatsLeft(page) },
  );
  await whatsLeft(page).getByRole('button', { name: /Spent past envelopes/ }).click();

  await whatsLeft(page).getByRole('button', { name: /Spent outside your plan/ }).click();
  await doc.capture(
    'outside-plan',
    'Spent outside your plan opened: two transactions with their date, payee and account, and 2 more, then less money taken from goals.',
    { focus: whatsLeft(page) },
  );
});
