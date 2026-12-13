import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import { GOAL_API } from '../../fixtures/goal-api.generated.js';
import { CHECK_IN_API } from '../../fixtures/check-in-api.generated.js';

/**
 * Screens for the slice 14 guide: do-your-weekly-check-in.
 *
 * Every figure comes out of the GENERATED check-in fixtures (`check-in-api.generated.ts`), which
 * `DemoFixtureIT` builds by answering the canvas's own week against the real application: a $550
 * target, $487 spent, $63 under, $480 next week or $543 rolled over, and the emergency fund going
 * from $2,340 to $2,403. Each answer here is the one the generator gave, in its order; the mock
 * refuses anything else, so a capture cannot show a figure the application did not compute.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner' });
});

test('@doc the weekly check-in, start to finish', async ({ page, doc }) => {
  doc.guide('do-your-weekly-check-in');
  // The generated week names the Emergency fund goal gen-0016, and the goals list calls it
  // gol-0002. The page matches them by id to know the goal is kept in an account, so the list is
  // answered here with the goal under the week's id.
  await page.route(/\/api\/goals(\?.*)?$/, (route) => {
    if (route.request().method() !== 'GET') return route.fallback();
    const list = structuredClone(GOAL_API['GET /api/goals']) as unknown as {
      content: Array<{ id: string }>;
    };
    for (const goal of list.content) if (goal.id === 'gol-0002') goal.id = 'gen-0016';
    return route.fulfill({ json: list });
  });

  // Home names the month: the demo's week 34, so the capture is the same every run.
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  await page.goto('/home');
  const prompt = page.getByRole('complementary', { name: 'Weekly check-in' });
  await expect(prompt).toBeVisible();
  await doc.capture(
    'prompt',
    'The Weekly check-in card at the top of Home: due Sunday, 3 charges waiting on a category, with a Start now button.',
    { highlight: prompt, step: 1 },
  );

  await prompt.getByRole('link', { name: 'Start now' }).click();
  const start = page.getByRole('button', { name: 'Start check-in' });
  await expect(start).toBeVisible();
  await doc.capture(
    'not-started',
    'Check-in for week 34, not started yet, with the Start check-in button.',
    { highlight: start, step: 2 },
  );

  await start.click();
  await expect(page.getByText('In progress')).toBeVisible();
  const whatsNew = page.locator('#step-whats-new');
  await page.getByRole('button', { name: 'Yes, prepaid' }).click();
  await expect(page.getByRole('button', { name: 'Yes, prepaid' })).toHaveAttribute(
    'aria-pressed',
    'true',
  );
  await doc.capture(
    'whats-new',
    "Step 1, What's new: under Needs you, a $126.00 charge from Mountain Strength Co, three times the usual gym bill, answered Yes, prepaid; under For your information, the Northwind Systems paycheck due Aug 20, not marked received yet, with a Mark received button.",
    { focus: whatsNew },
  );

  await whatsNew.getByRole('button', { name: 'Mark received' }).click();
  const receive = page.getByRole('dialog');
  const deposit = receive.getByLabel(/Add to /);
  await expect(deposit).toBeChecked();
  await doc.capture(
    'mark-received',
    'The window opened by Mark received: How did it arrive? with Add to Everyday Checking chosen and Use a deposit already recorded beside it, and the amount that arrived.',
    { highlight: deposit },
  );
  await receive.getByRole('button', { name: 'Cancel' }).click();

  const categorize = page.locator('#step-categorize');
  const blueBottle = page.locator('li', { hasText: 'SQ *BLUE BOTTLE' });
  await blueBottle.getByRole('combobox').selectOption({ label: 'Eating Out' });
  await blueBottle.getByRole('checkbox', { name: 'Always file this payee here' }).check();
  await expect(blueBottle.getByRole('checkbox')).toBeChecked();
  await page
    .locator('li', { hasText: 'Whole Foods' })
    .getByRole('combobox')
    .selectOption({ label: 'Groceries' });
  await page
    .locator('li', { hasText: 'UBER *TRIP' })
    .getByRole('combobox')
    .selectOption({ label: 'Transport' });
  await expect(page.getByText('Spent $558.99 so far this week')).toBeVisible();
  await doc.capture(
    'categorize',
    'Step 2, Categorize: three charges given a category, Always file this payee here ticked for SQ *BLUE BOTTLE, and the week in one line: spent $558.99 so far, with the repeating charge still to answer.',
    { focus: categorize },
  );

  const bills = page.locator('#step-bills');
  await page.getByRole('button', { name: 'Yes, map it' }).click();
  await expect(page.getByText(/Attached to Internet/)).toBeVisible();
  await doc.capture(
    'bills',
    'Step 3, Bills: a repeating $71.99 from COMCAST XFINITY mapped to the Internet bill, then the table of this month’s bills and $640.99 still to leave this month.',
    { focus: bills },
  );

  const nextWeek = page.locator('#step-next-week');
  await page.getByRole('radio', { name: /Emergency fund/ }).check();
  await expect(page.getByRole('radio', { name: /Emergency fund/ })).toBeChecked();
  // The optional From box appears under the chosen goal once the accounts have loaded (#88, #89).
  const from = page.locator('#surplus-from');
  await expect(from).toBeVisible();
  await doc.capture(
    'next-week',
    'Step 4, Next week: you came in $63.00 under, the surplus put towards Emergency fund ($2,340.00 → $2,403.00 of $6,000.00), and next week you can spend $480.00, about $68.57 a day.',
    { focus: nextWeek },
  );

  // The generated answers have no "From" variant, so the week is answered with the same
  // allocation, its answer now naming the account. The server fills in nothing else.
  const week = structuredClone(
    (CHECK_IN_API as Record<string, unknown>)[
      'PUT /api/check-ins/2026-W34/answers/alloc amount=63.00&choice=GOAL&goalId=gen-0016'
    ],
  ) as unknown as { steps: Array<{ items: Array<{ kind: string; answer?: Record<string, unknown> | null }> }> };
  for (const step of week.steps) {
    for (const item of step.items) {
      if (item.kind === 'ALLOCATION' && item.answer) item.answer.accountId = 'acc-0001';
    }
  }
  await page.route(/\/api\/check-ins\/2026-W34\/answers\/alloc$/, (route) =>
    route.request().method() === 'PUT' ? route.fulfill({ json: week }) : route.fallback(),
  );
  await from.selectOption({ label: 'Everyday Checking' });
  await expect(nextWeek).toContainText('from Everyday Checking');
  await doc.capture(
    'surplus-from',
    'Step 4, Next week, with Everyday Checking chosen in From under Emergency fund, and the line under the goal reading Records $63.00 set aside for Emergency fund today, from Everyday Checking.',
    { focus: nextWeek },
  );

  const finish = page.getByRole('button', { name: 'Finish check-in' });
  await doc.capture('finish', 'The Finish check-in button at the foot of Next week.', {
    highlight: finish,
    step: 3,
  });

  await finish.click();
  await expect(page.getByRole('heading', { name: 'Check-in done' })).toBeVisible();
  await doc.capture(
    'done',
    'Check-in done: filed 3 charges, remembered 1 payee, marked Gym prepaid, marked Internet paid and remembered the mapping, recorded $63.00 to Emergency fund, and next week $480.00.',
    { fullPage: true },
  );
});

test('@doc an overdue bill in the weekly check-in asks how it was paid', async ({ page, doc }) => {
  doc.guide('do-your-weekly-check-in');
  // The generated week has no overdue bill, so this one is added to the started week the server
  // generated: Council tax, due Aug 10 and still unpaid. Nothing else about the week changes.
  const week = structuredClone(
    (CHECK_IN_API as Record<string, unknown>)['PUT /api/check-ins/2026-W34'],
  ) as unknown as { steps: Array<{ step: string; items: Array<Record<string, unknown>> }> };
  week.steps
    .find((one) => one.step === 'WHATS_NEW')
    ?.items.unshift({
      itemKey: 'over.bil-0004.2026-08-10',
      kind: 'OVERDUE_BILL',
      question: true,
      transactionId: null,
      transactionVersion: null,
      date: null,
      amount: null,
      payeeName: null,
      accountId: null,
      accountName: null,
      accountLastFour: null,
      billId: 'bil-0004',
      billName: 'Council tax',
      dueDate: '2026-08-10',
      expected: { amount: '186.0000', currency: 'USD' },
      usual: null,
      multiple: null,
      skips: null,
      reason: null,
      suggestedBillId: null,
      suggestedDueDate: null,
      debtPrompt: null,
      ruleCategoryId: null,
      ruleCategoryName: null,
      preAnswer: null,
      answer: null,
    });
  await page.route(/\/api\/check-ins\/(current|2026-W34)$/, (route) =>
    route.request().method() === 'GET' ? route.fulfill({ json: week }) : route.fallback(),
  );
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  await page.goto('/check-in');
  const whatsNew = page.locator('#step-whats-new');
  await expect(whatsNew.getByText('Council tax', { exact: true })).toBeVisible();
  await whatsNew.getByRole('button', { name: 'Mark paid' }).click();
  await expect(whatsNew.getByLabel('Paid from')).toBeVisible();
  await doc.capture(
    'overdue-mark-paid',
    'Step 1, What’s new: the Council tax bill under Not marked paid, after Mark paid, with a Paid from list, a Record it button and a Use a transaction already recorded button.',
    { focus: whatsNew },
  );
});

test('@doc payee rules on the categories page', async ({ page, doc }) => {
  doc.guide('do-your-weekly-check-in');

  await page.goto('/categories');
  await page.getByRole('button', { name: /Show payee rules/ }).click();
  const rules = page.locator('section.card[aria-labelledby="payee-rules-heading"]');
  await expect(rules.getByText('files under Eating Out')).toBeVisible();
  await doc.capture(
    'payee-rules',
    'Payee rules on the Categories page: SQ *BLUE BOTTLE files under Eating Out, with a Remove button.',
    { focus: rules },
  );
});
