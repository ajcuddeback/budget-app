import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/** The demo household's day, which the generated reports are keyed to (as insights.spec.ts). */
const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

/**
 * Splits and tags (#96): `docs/features/transactions.md`, "Splits and tags".
 *
 * The rules worth holding on screen:
 *
 * - **A split row shows Split where its category would be**, then where the lines went.
 * - **Left to split is exact and live**, and Save waits for *Adds up*.
 * - **A tag's total is the server's**, across every page, and says when it mixes currencies.
 * - **Tags are managed on the Categories page**, and a `VIEWER` is offered nothing to change.
 */

test.describe('splits and tags, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
  });

  test('a split row says Split and its lines, and tagged rows carry their tags', async ({
    page,
    ui,
  }) => {
    await page.goto('/transactions');
    const metro = page.locator('.ledger-row').filter({ hasText: 'Metro Power' });

    await expect(metro.getByText('Split', { exact: true })).toBeVisible();
    await expect(metro.getByText('Utilities, Transport')).toBeVisible();
    // Every line has a category, so it is not in the work queue and has no Categorise.
    await expect(metro.getByText('Needs a category')).toHaveCount(0);
    await expect(metro.getByRole('button', { name: 'Add a category' })).toHaveCount(0);

    const transit = page.locator('.ledger-row').filter({ hasText: 'City Transit' });
    await expect(transit.getByText('reimbursable')).toBeVisible();
    await expect(transit.getByText('vacation-2027')).toBeVisible();

    await ui.shot('splits-ledger');
    expect(await ui.a11y('ledger with a split row and tags')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('editing a split row opens its lines, adding up', async ({ page, ui }) => {
    await page.goto('/transactions');
    const metro = page.locator('.ledger-row').filter({ hasText: 'Metro Power' });
    await metro.getByRole('button', { name: 'Edit' }).click();

    const dialog = page.getByRole('dialog');
    await expect(dialog.getByLabel('Amount 1')).toHaveValue('98.3');
    await expect(dialog.getByLabel('Amount 2')).toHaveValue('30');
    await expect(dialog.getByText('Adds up')).toBeVisible();
    await expect(dialog.getByRole('button', { name: 'Save' })).toBeEnabled();

    await ui.shot('splits-edit');
    expect(await ui.a11y('split editor, adding up')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('splitting a new one: Left to split moves, and Save waits for it', async ({ page, ui }) => {
    await page.goto('/transactions');
    await page.getByRole('button', { name: 'Record a transaction' }).click();
    const dialog = page.getByRole('dialog');

    await dialog.getByLabel('Amount', { exact: true }).fill('42.50');
    await dialog.getByRole('button', { name: 'Split', exact: true }).click();
    await dialog.getByLabel('Amount 1').fill('30');
    await dialog.getByLabel('Category 1').selectOption({ label: 'Groceries' });

    await expect(dialog.getByText('Left to split')).toBeVisible();
    await expect(dialog.getByText('$12.50')).toBeVisible();
    await expect(dialog.getByRole('button', { name: 'Save' })).toBeDisabled();

    await dialog.getByLabel('Tags', { exact: true }).fill('vacation-2027');
    await dialog.getByLabel('Tags', { exact: true }).press('Enter');
    await expect(dialog.getByRole('button', { name: 'Remove tag vacation-2027' })).toBeVisible();

    await ui.shot('splits-new-left-to-split');
    expect(await ui.a11y('split editor, not adding up yet')).toBe(0);
    await ui.noOverflow();

    await dialog.getByLabel('Amount 2').fill('12.50');
    await expect(dialog.getByText('Adds up')).toBeVisible();
    await expect(dialog.getByRole('button', { name: 'Save' })).toBeEnabled();
    ui.noErrors();
  });

  test('filtering by a tag says its total across every page', async ({ page, ui }) => {
    await page.goto('/transactions');
    await page.getByLabel('Tag', { exact: true }).selectOption({ label: 'vacation-2027' });

    const rows = page.locator('.ledger');
    await expect(rows.getByRole('listitem')).toHaveCount(2);
    await expect(page.getByText('Tagged vacation-2027, all pages:')).toBeVisible();
    await expect(page.locator('.tag-total').getByText('-$103.20')).toBeVisible();

    await ui.shot('splits-tag-filter');
    expect(await ui.a11y('ledger filtered by a tag')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the Categories page lists the tags, with rename, merge and delete', async ({
    page,
    ui,
  }) => {
    await page.goto('/categories');
    const tags = page.getByRole('region', { name: 'Tags' });

    await expect(tags.getByText('vacation-2027')).toBeVisible();
    await expect(tags.getByRole('link', { name: '2 transactions' })).toBeVisible();
    await expect(tags.getByRole('button', { name: 'Rename vacation-2027' })).toBeVisible();
    await expect(
      tags.getByRole('button', { name: 'Merge vacation-2027 into another tag' }),
    ).toBeVisible();

    await ui.shot('tags-section');
    expect(await ui.a11y('categories page, tags section')).toBe(0);
    await ui.noOverflow();

    await tags.getByRole('button', { name: 'Delete reimbursable' }).click();
    await expect(page.getByRole('dialog').getByText('No money moves.')).toBeVisible();
    await ui.shot('tags-delete-confirm');
    ui.noErrors();
  });

  test('Insights offers a Tag beside its range', async ({ page, ui }) => {
    // The generated reports are keyed to the demo household's day.
    await page.clock.setFixedTime(DEMO_NOW);
    await page.goto('/insights');

    await expect(page.getByLabel('Tag', { exact: true })).toBeVisible();
    await ui.shot('insights-tag-choice');
    expect(await ui.a11y('insights with a tag choice')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('tags, as a viewer', () => {
  test('a viewer reads tags and is offered nothing to change', async ({ page, ui }) => {
    await mockApi(page, { session: 'viewer' });
    await page.goto('/categories');
    const tags = page.getByRole('region', { name: 'Tags' });

    await expect(tags.getByText('vacation-2027')).toBeVisible();
    await expect(tags.getByRole('button')).toHaveCount(0);

    await ui.shot('tags-section-viewer');
    ui.noErrors();
  });
});

test.describe('splits and tags, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  });

  test('the split row, the split editor and the tags section stay legible', async ({
    page,
    ui,
  }) => {
    await page.goto('/transactions');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    const metro = page.locator('.ledger-row').filter({ hasText: 'Metro Power' });
    await expect(metro.getByText('Split', { exact: true })).toBeVisible();
    await ui.shot('splits-ledger-dark');
    expect(await ui.a11y('ledger with a split row and tags, in dark')).toBe(0);

    await page.getByRole('button', { name: 'Record a transaction' }).click();
    const dialog = page.getByRole('dialog');
    await dialog.getByLabel('Amount', { exact: true }).fill('42.50');
    await dialog.getByRole('button', { name: 'Split', exact: true }).click();
    await dialog.getByLabel('Amount 1').fill('30');
    await dialog.getByLabel('Tags', { exact: true }).fill('vacation-2027');
    await dialog.getByLabel('Tags', { exact: true }).press('Enter');
    await expect(dialog.getByText('Left to split')).toBeVisible();
    await ui.shot('splits-new-left-to-split-dark');
    expect(await ui.a11y('split editor, in dark')).toBe(0);
    await ui.noOverflow();
    await dialog.getByRole('button', { name: 'Cancel' }).click();

    await page.goto('/categories');
    await expect(
      page.getByRole('region', { name: 'Tags' }).getByText('vacation-2027'),
    ).toBeVisible();
    await ui.shot('tags-section-dark');
    expect(await ui.a11y('categories page, tags section, in dark')).toBe(0);
    ui.noErrors();
  });
});
