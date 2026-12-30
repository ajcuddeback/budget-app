import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';
import { openPlaces } from '../../helpers/nav.js';

/**
 * The weekly check-in: `docs/features/weekly-check-in.md`, UI section.
 *
 * Every figure comes from `tools/ui/fixtures/check-in-api.generated.ts`, which `DemoFixtureIT`
 * generates from the real backend by answering the canvas's own week. The canvas figures reconcile
 * (550 − 487 = 63, 480 + 63 = 543, 2,340 + 63 = 2,403), so this spec pins them: if the page shows
 * anything else, it is showing a number the application did not compute.
 *
 * What it also pins:
 *
 * - **Nothing is preselected in step 4**, although the canvas draws a tick.
 * - **The figure is the server's after every answer**, in a live region.
 * - **A phone shows one step at a time**, each ending by naming the next.
 * - **A `VIEWER` has no write control at all.**
 * - **Payees render in their own `dir="auto"` element.**
 */
test.describe('the weekly check-in, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
  });

  test('opens the current week, not started, with the items it would ask', async ({ page, ui }) => {
    await page.goto('/check-in');

    await expect(
      page.getByRole('heading', { level: 1, name: "Four small steps, then you're done" }),
    ).toBeVisible();
    await expect(page.getByText(/Sunday check-in · week 34 · /)).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Not started yet' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Start check-in' })).toBeVisible();
    // Not started: the items are shown, and nothing can be answered until it is.
    await expect(page.getByRole('button', { name: 'Leave it' })).toHaveCount(0);
    await expect((await openPlaces(page)).getByRole('link', { name: /^Check-in/ })).toHaveAttribute(
      'aria-current',
      'page',
    );

    await ui.shot('check-in-not-started');
    expect(await ui.a11y('check-in, not started')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('answers the canvas week and the figure settles to the canvas’s own', async ({
    page,
    ui,
    viewport,
  }) => {
    const phone = (viewport?.width ?? 1280) < 640;
    await page.goto('/check-in');
    await page.getByRole('button', { name: 'Start check-in' }).click();
    await expect(page.getByRole('button', { name: 'Start check-in' })).toHaveCount(0);
    await expect(page.getByText('Saved as you go. Stop any time.')).toBeVisible();

    // Step 1: the gym charge three times its usual size.
    await expect(page.getByText('Mountain Strength Co')).toHaveAttribute('dir', 'auto');
    await page.getByRole('button', { name: 'Yes, prepaid' }).click();
    await expect(page.getByRole('button', { name: 'Yes, prepaid' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    if (phone) {
      await page.getByRole('button', { name: 'Next: categorize' }).click();
    }

    // Step 2, in the generator's order: Blue Bottle remembered, Whole Foods, the ride.
    const blueBottle = page.locator('li', { hasText: 'SQ *BLUE BOTTLE' });
    await blueBottle.getByRole('combobox').selectOption({ label: 'Eating Out' });
    await expect(blueBottle.getByRole('button', { name: 'Eating Out' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    // The step's one switch replaces each filed row's answer; off again before the others are
    // filed, as the generated week answers only Blue Bottle both ways.
    const remember = page.getByRole('switch', { name: 'Remember these shops next time' });
    await remember.check();
    await expect(remember).toBeChecked();
    await remember.uncheck();
    await expect(remember).not.toBeChecked();
    await page
      .locator('li', { hasText: 'Whole Foods' })
      .getByRole('combobox')
      .selectOption({ label: 'Groceries' });
    await page
      .locator('li', { hasText: 'UBER *TRIP' })
      .getByRole('combobox')
      .selectOption({ label: 'Transport' });
    // The repeating Comcast charge is still unanswered, so it still counts as spending.
    await expect(page.getByText('Spent $558.99 so far this week')).toBeVisible();
    if (phone) {
      await ui.shot('check-in-phone-categorize');
      await page.getByRole('button', { name: 'Next: bills' }).click();
    }

    // Step 3: the repeating Comcast charge, mapped to Internet.
    await expect(page.getByText(/A repeating \$71\.99 has hit Northbank •4412/)).toBeVisible();
    await page.getByRole('button', { name: 'Yes, add it' }).click();
    await expect(page.getByText(/Attached to Internet/)).toBeVisible();
    await expect(page.locator('ul.bill-rows')).toBeVisible();
    if (!phone) {
      // Attached to its bill, the charge is the bill's, not spending: the canvas's own $487.
      await expect(page.getByText('Spent $487.00 so far this week')).toBeVisible();
    }
    if (phone) {
      await page.getByRole('button', { name: 'Next: next week' }).click();
    }

    // Step 4: $63 under, nothing preselected.
    await expect(page.getByText('You came in $63.00 under')).toBeVisible();
    const radios = page.getByRole('radio');
    await expect(radios).toHaveCount(3);
    for (const radio of await radios.all()) {
      await expect(radio).not.toBeChecked();
    }
    const figure = page.locator('[aria-live="polite"]');
    await expect(figure).toContainText('$480.00');
    await expect(figure).toContainText('About $68.57 a day');
    await expect(
      page.getByText('Emergency fund · $2,340.00 → $2,403.00 of $6,000.00'),
    ).toBeVisible();
    await expect(page.getByText('Weekly target becomes $543.00.')).toBeVisible();
    await expect(page.getByText(/Nightjar Budget moves no money/).first()).toBeVisible();

    await page.getByRole('radio', { name: /Emergency fund/ }).check();
    await expect(page.getByRole('radio', { name: /Emergency fund/ })).toBeChecked();
    await expect(figure).toContainText('$480.00');

    await ui.shot('check-in-answered');
    expect(await ui.a11y('check-in, every step answered')).toBe(0);
    await ui.noOverflow();

    await page.getByRole('button', { name: 'Finish check-in' }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Done for week 34.' })).toBeVisible();
    await expect(page.getByText('Filed 3 charges.')).toBeVisible();
    await expect(page.getByText('Marked Internet paid and remembered the mapping.')).toBeVisible();
    await expect(page.getByText('Recorded $63.00 to Emergency fund.')).toBeVisible();
    await expect(page.getByText('Next week: $480.00.')).toBeVisible();

    await ui.shot('check-in-completed');
    expect(await ui.a11y('check-in, completed')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('offers a From account under the goal chosen for the surplus (#88, #89)', async ({
    page,
    ui,
    viewport,
  }) => {
    const phone = (viewport?.width ?? 1280) < 640;
    // The week's goal is the goals list's Emergency fund, kept in acc-0002 (#94).
    await page.goto('/check-in');
    await page.getByRole('button', { name: 'Start check-in' }).click();
    await expect(page.getByRole('button', { name: 'Start check-in' })).toHaveCount(0);
    // Steps 1 to 3 as the canvas week answers them, so that step 4 is asked.
    await page.getByRole('button', { name: 'Yes, prepaid' }).click();
    if (phone) {
      await page.getByRole('button', { name: 'Next: categorize' }).click();
    }
    const blueBottle = page.locator('li', { hasText: 'SQ *BLUE BOTTLE' });
    await blueBottle.getByRole('combobox').selectOption({ label: 'Eating Out' });
    await page
      .locator('li', { hasText: 'Whole Foods' })
      .getByRole('combobox')
      .selectOption({ label: 'Groceries' });
    await page
      .locator('li', { hasText: 'UBER *TRIP' })
      .getByRole('combobox')
      .selectOption({ label: 'Transport' });
    // The repeating Comcast charge is still unanswered, so it still counts as spending.
    await expect(page.getByText('Spent $558.99 so far this week')).toBeVisible();
    if (phone) {
      await page.getByRole('button', { name: 'Next: bills' }).click();
    }
    await page.getByRole('button', { name: 'Yes, add it' }).click();
    await expect(page.getByText(/Attached to Internet/)).toBeVisible();
    if (phone) {
      await page.getByRole('button', { name: 'Next: next week' }).click();
    }

    await page.getByRole('radio', { name: /Emergency fund/ }).check();
    const from = page.getByLabel('From', { exact: true });
    await expect(from).toBeVisible();
    await expect(from).toContainText('Choose an account');
    await ui.shot('check-in-surplus-from');
    expect(await ui.a11y('check-in, the surplus From account')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('shows every step on one page on a wide screen, one per screen on a phone', async ({
    page,
    ui,
    viewport,
  }) => {
    const phone = (viewport?.width ?? 1280) < 640;
    await page.goto('/check-in');
    await page.getByRole('button', { name: 'Start check-in' }).click();

    const sections = page.locator('section.step');
    await expect(sections).toHaveCount(4);
    if (phone) {
      await expect(page.locator('section.step:visible')).toHaveCount(1);
      await expect(page.getByRole('button', { name: 'Next: categorize' })).toBeVisible();
    } else {
      await expect(page.locator('section.step:visible')).toHaveCount(4);
    }
    // The stepper on both, where the phone had a progress bar.
    await expect(page.getByRole('navigation', { name: 'Steps' })).toBeVisible();
    await expect(page.getByText(/Step 1 of 4 · What's new · \d done/)).toBeVisible();
    await ui.shot('check-in-draft');
    expect(await ui.a11y('check-in, a fresh draft')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('discards a draft after asking, and the week reads as not started', async ({
    page,
    ui,
    viewport,
  }) => {
    const phone = (viewport?.width ?? 1280) < 640;
    await page.goto('/check-in');
    await page.getByRole('button', { name: 'Start check-in' }).click();
    if (phone) {
      for (const next of ['Next: categorize', 'Next: bills', 'Next: next week']) {
        await page.getByRole('button', { name: next }).click();
      }
    }
    await page.getByRole('button', { name: 'Discard this draft' }).click();
    const dialog = page.getByRole('dialog', { name: 'Discard this check-in?' });
    await expect(dialog).toBeVisible();
    await ui.shot('check-in-discard');
    await dialog.getByRole('button', { name: 'Discard this draft' }).click();

    await expect(page.getByText('The draft was discarded.')).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Not started yet' })).toBeVisible();
    ui.noErrors();
  });

  test('puts the check-in prompt on Home', async ({ page, ui }) => {
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await page.goto('/home');
    const prompt = page.getByRole('complementary', { name: 'Weekly check-in' });
    await expect(prompt).toBeVisible();
    await expect(prompt).toContainText('3 charges waiting on a category.');
    await prompt.getByRole('link', { name: 'Start now' }).click();
    await expect(page).toHaveURL(/\/check-in$/);
    ui.noErrors();
  });

  test('links to the rules from the categories page', async ({ page, ui }) => {
    // #97: the payee rules are the rules, on their own screen.
    await page.goto('/categories');
    const link = page.getByRole('link', { name: 'Manage rules' });
    await expect(link).toBeVisible();
    await expect(link).toHaveAttribute('href', '/rules');
    ui.noErrors();
  });
});

test.describe('the weekly check-in, as a viewer', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'viewer' });
  });

  test('reads a draft with every answer and figure and no control', async ({ page, ui }) => {
    await page.goto('/check-in/2026-W34');
    await expect(page.locator('.stepper-line')).toBeVisible();
    await expect(page.getByText('You can read this check-in.')).toBeVisible();
    await expect(page.locator('[aria-live="polite"]')).toContainText('$480.00');
    for (const name of ['Start check-in', 'Finish check-in', 'Discard this draft', 'Leave it']) {
      await expect(page.getByRole('button', { name })).toHaveCount(0);
    }
    await expect(page.getByRole('combobox')).toHaveCount(0);
    for (const radio of await page.getByRole('radio').all()) {
      await expect(radio).toBeDisabled();
    }
    await ui.shot('check-in-viewer');
    expect(await ui.a11y('check-in, as a viewer')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('is pointed to the rules too, which it can read', async ({ page, ui }) => {
    // #97: a viewer's view of the rules themselves is in rules.spec.ts.
    await page.goto('/categories');
    await expect(page.getByRole('link', { name: 'Manage rules' })).toBeVisible();
    ui.noErrors();
  });
});

test.describe('the weekly check-in, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  });

  test('the steps, the choices and the figure stay legible', async ({ page, ui }) => {
    await page.goto('/check-in');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await page.getByRole('button', { name: 'Start check-in' }).click();
    await page.getByRole('button', { name: 'Yes, prepaid' }).click();
    await expect(page.getByRole('button', { name: 'Yes, prepaid' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    await ui.shot('check-in-draft-dark');
    expect(await ui.a11y('check-in, a draft in dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});
