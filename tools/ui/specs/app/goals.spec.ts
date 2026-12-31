import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * The goals screens: `docs/features/goals.md`, UI section.
 *
 * Asserts **structure and rules rather than particular figures**: every amount and month comes from
 * `tools/ui/fixtures/goal-api.generated.ts`, which `DemoFixtureIT` generates from the real backend,
 * and pinning them here would make this spec a hand-written copy of arithmetic it does not do.
 * What it pins is what would otherwise render as a lie:
 *
 * - **Each card says saved "of" target**, never the canvas's slash, with one fact a line.
 * - **The status chip comes from comparing months**, and every goal has a line in words.
 * - **Setting money aside moves it**: the page says so once, under the cards.
 * - **The starting amount is labelled** and a withdrawal says so in words.
 * - **A `VIEWER` has no write control at all** — absent, not disabled.
 * - **The bar's dark-mode track** is the thing most likely to be wrong, so the dark theme is
 *   screenshotted at both viewports and read.
 */
test.describe('goals, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
  });

  test('lists each goal as a card: figure, bar, chip, one fact a line and its buttons', async ({
    page,
    ui,
  }) => {
    await page.goto('/goals');

    await expect(page.getByRole('heading', { level: 1, name: 'Goals' })).toBeVisible();
    await expect(page.getByText("Things you're saving up for, together.")).toBeVisible();
    await expect(page.getByRole('button', { name: 'New goal' })).toBeVisible();
    const japan = page
      .getByRole('listitem')
      .filter({ has: page.getByRole('link', { name: 'Japan' }) });
    await expect(japan.getByText(/^Target November 2027/)).toBeVisible();
    await expect(japan.getByText(/of \$3,500\.00/)).toBeVisible();
    await expect(japan.getByText(/a month gets you there\.$/)).toBeVisible();
    await expect(japan.getByText(/^(On track|Behind by \d+ months?)$/)).toBeVisible();
    await expect(japan.getByRole('button', { name: 'Set money aside' })).toBeVisible();
    await expect(japan.getByRole('button', { name: 'Take some out' })).toBeVisible();
    const laptop = page
      .getByRole('listitem')
      .filter({ has: page.getByRole('link', { name: 'New laptop' }) });
    await expect(laptop.getByText('You made it.')).toBeVisible();
    await expect(laptop.getByRole('button', { name: 'Mark as done' })).toBeVisible();
    await expect(page.getByText('Setting money aside moves it.')).toBeVisible();
    // A slash reads as a ratio; the card says "of".
    await expect(page.getByText(/\$890\.00 \/ \$3,500\.00/)).toHaveCount(0);
    // Goals is Plans' first tab at both viewports (decision 8).
    await expect(
      page.getByRole('navigation', { name: 'Plans pages' }).getByRole('link', { name: 'Goals' }),
    ).toHaveAttribute('aria-current', 'page');

    await ui.shot('goals-list');
    expect(await ui.a11y('goals, the list')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('keeps archived goals behind a toggle', async ({ page, ui }) => {
    await page.goto('/goals');
    await expect(page.getByText('Wedding gift')).toHaveCount(0);

    await page.getByRole('button', { name: /^Show \d+ finished goals?$/ }).click();

    await expect(page.getByRole('heading', { name: 'Finished goals' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Wedding gift' })).toBeVisible();
    await ui.shot('goals-archived');
    expect(await ui.a11y('goals, archived shown')).toBe(0);
    ui.noErrors();
  });

  test('adds a goal with the server’s preview as the figures settle', async ({ page, ui }) => {
    await page.goto('/goals');
    await page.getByRole('button', { name: 'New goal' }).click();
    const dialog = page.getByRole('dialog', { name: 'Add a goal' });
    await expect(dialog).toBeVisible();

    await dialog.getByLabel('What it is for').fill('New bike');
    await dialog.getByLabel('How much it needs').fill('900');
    await expect(dialog.getByText('No monthly amount set.')).toBeVisible();
    await dialog.getByLabel('Month you want it by (optional)').fill('2027-06');
    await expect(dialog.getByText(/a month gets you there by June 2027/)).toBeVisible();
    await dialog.getByLabel('Monthly amount (optional)').fill('75');
    await expect(dialog.getByText(/At \$75\.00 a month you reach it in/)).toBeVisible();

    await ui.shot('goals-add-dialog');
    expect(await ui.a11y('goals, the add dialog')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('sets money aside from a card, with the goal page’s own dialog', async ({ page, ui }) => {
    await page.goto('/goals');
    const fund = page
      .getByRole('listitem')
      .filter({ has: page.getByRole('link', { name: 'Emergency fund' }) });
    await fund.getByRole('button', { name: 'Set money aside' }).click();
    const dialog = page.getByRole('dialog', { name: 'Set money aside for Emergency fund' });

    await dialog.getByLabel('From').selectOption({ label: 'Everyday Checking' });
    await expect(dialog.getByText(/Also records the transfer into Emergency Fund/)).toBeVisible();
    await dialog.getByRole('button', { name: 'Set aside' }).click();
    await expect(page.getByText('Money set aside.')).toBeVisible();
    ui.noErrors();
  });

  test('shows one goal: progress, the plan with its scheduled step, and the history', async ({
    page,
    ui,
  }) => {
    await page.goto('/goals/gol-0001');

    await expect(page.getByRole('heading', { level: 1, name: 'Japan' })).toBeVisible();
    await expect(page.getByText('By November 2027', { exact: true })).toBeVisible();
    await expect(page.getByText(/a month from September 2026\./)).toBeVisible();
    await expect(page.getByRole('heading', { name: 'History' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Set money aside' })).toBeVisible();

    await ui.shot('goal-detail-japan');
    expect(await ui.a11y('one goal, Japan')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('labels the starting amount, the account’s balance and a withdrawal', async ({
    page,
    ui,
  }) => {
    await page.goto('/goals/gol-0002');

    await expect(page.getByText(/Already saved when you started tracking it/)).toBeVisible();
    await expect(page.getByText(/That is the account's balance, not this goal's\./)).toBeVisible();
    await expect(page.getByRole('row', { name: /Withdrawal/ })).toBeVisible();
    await expect(page.getByText(/No target month, so no monthly figure/)).toBeVisible();

    await ui.shot('goal-detail-fund');
    expect(await ui.a11y('one goal, the emergency fund')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('sets money aside, prefilled with what is still to come this month', async ({
    page,
    ui,
  }) => {
    await page.goto('/goals/gol-0001');
    await page.getByRole('button', { name: 'Set money aside' }).click();
    const dialog = page.getByRole('dialog', { name: 'Set money aside for Japan' });

    await expect(dialog.getByLabel('Amount')).toHaveValue('110');
    await expect(dialog.getByText(/still to come for August 2026/)).toBeVisible();
    await ui.shot('goal-set-aside');
    expect(await ui.a11y('goals, set money aside')).toBe(0);

    await dialog.getByRole('button', { name: 'Set aside' }).click();
    await expect(page.getByText('Money set aside.')).toBeVisible();
    ui.noErrors();
  });

  test('sets money aside From an account, recording the transfer into the goal’s', async ({
    page,
    ui,
  }) => {
    await page.goto('/goals/gol-0002');
    await page.getByRole('button', { name: 'Set money aside' }).click();
    const dialog = page.getByRole('dialog', { name: 'Set money aside for Emergency fund' });

    await dialog.getByLabel('From').selectOption({ label: 'Everyday Checking' });
    await expect(dialog.getByText(/Also records the transfer into Emergency Fund/)).toBeVisible();
    await expect(dialog.getByText(/Nothing is added to or taken from any account/)).toHaveCount(0);
    await ui.shot('goal-set-aside-from');
    expect(await ui.a11y('goals, set money aside from an account')).toBe(0);

    await dialog.getByLabel('From').selectOption({ label: 'Emergency Fund' });
    await expect(dialog.getByText(/already in Emergency Fund, so nothing moves/)).toBeVisible();
    ui.noErrors();
  });

  test('takes money out through its own dialog', async ({ page, ui }) => {
    await page.goto('/goals/gol-0002');
    await page.getByRole('button', { name: 'Take some out' }).click();
    const dialog = page.getByRole('dialog', { name: 'Take money out of Emergency fund' });

    await expect(dialog.getByLabel('Amount')).toHaveValue('');
    await dialog.getByLabel('Amount').fill('250');
    // Into (#89): the goal's own account by default, which records nothing more.
    await expect(dialog.getByLabel('Into')).toContainText('Not into an account');
    await expect(dialog.getByLabel('Into')).toHaveValue(/.+/);
    await ui.shot('goal-take-out');
    expect(await ui.a11y('goals, take money out')).toBe(0);
    ui.noErrors();
  });

  test('changes the monthly amount in the edit dialog, opened on it by the plan’s Change', async ({
    page,
    ui,
  }) => {
    await page.goto('/goals/gol-0001');
    await page.getByRole('button', { name: 'Change' }).click();
    const dialog = page.getByRole('dialog', { name: 'Edit goal' });
    const monthly = dialog.getByLabel('Monthly amount (optional)');

    await expect(monthly).toHaveValue('110');
    await expect(monthly).toBeFocused();
    // The later step is named, since a new amount from this month replaces it.
    await expect(
      dialog.getByText('$165.00 from September 2026 is planned.', { exact: false }),
    ).toBeVisible();
    await monthly.fill('165');
    await expect(dialog.getByText(/At \$165\.00 a month you reach it in/)).toBeVisible();
    await ui.shot('goal-edit-monthly');
    expect(await ui.a11y('goals, edit the monthly amount')).toBe(0);
    ui.noErrors();
  });

  test('edits a goal with the server’s preview', async ({ page, ui }) => {
    await page.goto('/goals/gol-0001');
    await page.getByRole('button', { name: 'Edit' }).click();
    const dialog = page.getByRole('dialog', { name: 'Edit goal' });

    await expect(dialog.getByLabel('How much it needs')).toHaveValue('3500');
    await expect(dialog.getByText(/a month gets you there by November 2027/)).toBeVisible();
    await dialog.getByLabel('How much it needs').fill('4000');
    await expect(dialog.getByText(/\$194\.38 a month gets you there/)).toBeVisible();
    await ui.shot('goal-edit-dialog');
    expect(await ui.a11y('goals, edit')).toBe(0);
    ui.noErrors();
  });

  test('shows the goals term on Bills & income', async ({ page, ui }) => {
    await page.goto('/bills');

    const left = page.getByRole('region', { name: "What's left this month" });
    await expect(left.getByRole('button', { name: /Goals/ })).toBeVisible();
    await expect(left.getByText(/Goals count the monthly plan/)).toBeVisible();
    await ui.shot('bills-goals-term');
    ui.noErrors();
  });
});

test.describe('goals, as a viewer', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'viewer' });
  });

  test('sees every figure and not one control', async ({ page, ui }) => {
    await page.goto('/goals');
    await expect(page.getByText(/of \$3,500\.00/)).toBeVisible();
    await expect(page.getByRole('button', { name: 'New goal' })).toHaveCount(0);
    for (const name of ['Set money aside', 'Take some out', 'Mark as done']) {
      await expect(page.getByRole('button', { name })).toHaveCount(0);
    }

    await page.goto('/goals/gol-0002');
    await expect(page.getByRole('heading', { name: 'History' })).toBeVisible();
    for (const name of ['Set money aside', 'Take some out', 'Edit', 'Change', 'Archive']) {
      await expect(page.getByRole('button', { name })).toHaveCount(0);
    }
    await ui.shot('goal-detail-viewer');
    expect(await ui.a11y('one goal, as a viewer')).toBe(0);
    ui.noErrors();
  });
});

test.describe('goals, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  });

  test('the bars, their tracks and the figures stay legible', async ({ page, ui }) => {
    await page.goto('/goals');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByRole('link', { name: 'Japan' })).toBeVisible();
    await ui.shot('goals-list-dark');
    expect(await ui.a11y('goals, list in dark')).toBe(0);
    await ui.noOverflow();

    await page.goto('/goals/gol-0002');
    await expect(page.getByRole('row', { name: /Withdrawal/ })).toBeVisible();
    await ui.shot('goal-detail-dark');
    expect(await ui.a11y('one goal in dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});
