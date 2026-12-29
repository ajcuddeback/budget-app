import type { Page } from '@playwright/test';
import { mockApi, type MockSession } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';
import { openOptionalFeatures } from '../../helpers/nav.js';

/**
 * A home following the house price index: `docs/features/assets.md`, *Home value from the house
 * price index* (#150, #63, ADR-0072).
 *
 * What these hold in place:
 *
 * - **A home's form offers to follow house prices** for a state or a metro area, from the value
 *   and date above, and a save starts it.
 * - **An estimate is said as one**, with its area and quarter.
 * - **Typing a new value clears the box**, so the screen says what a save will do.
 * - **The admin switch says what is downloaded, from whom, and that nothing is sent.**
 *
 * The home and the index are shape fixtures (`fixtures/home-index.ts`). Both viewports run, and
 * the card in the dark theme too.
 */

type Ui = Parameters<Parameters<typeof test>[2]>[0]['ui'];

async function check(ui: Ui, label: string) {
  await ui.shot(label);
  expect(await ui.a11y(label)).toBe(0);
  await ui.noOverflow();
  ui.noErrors();
}

async function open(page: Page, homeIndex: 'on' | 'following', session: MockSession = 'owner') {
  await page.clock.setFixedTime(new Date('2026-12-20T12:00:00Z'));
  await mockApi(page, { session, homeIndex, withHome: true });
  await page.goto('/assets');
  await expect(page.getByRole('link', { name: 'Maple Street house', exact: true })).toBeVisible();
}

test.describe('the house price index on a home', () => {
  test('a home starts following house prices from its edit form', async ({ page, ui }) => {
    await open(page, 'on');

    await page.getByRole('button', { name: /^Update the value\s+Maple Street house/ }).click();
    const dialog = page.getByRole('dialog', { name: 'Edit asset' });
    await expect(dialog.getByText('House price index', { exact: true })).toBeVisible();
    await dialog.getByLabel('Follow house prices in your area').check();
    await expect(dialog.getByText(/It starts from the value and date above/)).toBeVisible();
    await dialog.getByLabel('Place').selectOption({ label: 'Ohio' });
    await check(ui, 'home-index-form');

    await dialog.getByRole('button', { name: 'Save' }).click();
    await expect(dialog).toBeHidden();
    // The card says it is an estimate, in words and with its chip.
    const source = page.getByTestId('asset-ast-0005').getByTestId('source');
    await expect(source).toContainText(/Estimate · /);
    await expect(source.locator('app-chip')).toHaveText('Estimate');
    await check(ui, 'home-index-following');
  });

  test('a metro area lists the metros, and typing a value clears the box', async ({ page }) => {
    await open(page, 'following');

    await page.getByRole('button', { name: /^Update the value\s+Maple Street house/ }).click();
    const dialog = page.getByRole('dialog', { name: 'Edit asset' });
    const follow = dialog.getByLabel('Follow house prices in your area');
    await expect(follow).toBeChecked();
    await dialog.getByLabel('Area', { exact: true }).selectOption('METRO');
    await expect(
      dialog.getByLabel('Place').getByRole('option', { name: 'Columbus, OH' }),
    ).toBeAttached();

    await dialog.getByLabel('Value', { exact: true }).fill('450000');
    await expect(follow).not.toBeChecked();
  });

  test('a viewer reads the estimate and is offered no edit', async ({ page, ui }) => {
    await open(page, 'following', 'viewer');

    await expect(page.getByTestId('asset-ast-0005').getByTestId('source')).toContainText(
      /Estimate · /,
    );
    await expect(
      page.getByRole('button', { name: /^Update the value\s+Maple Street house/ }),
    ).toHaveCount(0);
    await check(ui, 'home-index-viewer');
  });
});

test.describe('the house price index, in the dark theme', () => {
  test('the card reads in the dark theme', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await open(page, 'following');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');

    await check(ui, 'home-index-following-dark');
  });
});

test.describe('the admin switch', () => {
  test('says what is downloaded, from whom, and that nothing is sent', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await page.goto('/admin');
    await openOptionalFeatures(page);
    const section = page.getByRole('region', { name: 'House price index' });
    await expect(section).toBeVisible();
    await expect(section).toContainText('Off. This server downloads nothing.');
    await expect(section).toContainText('Nothing about your household or your homes is sent.');

    await section.getByRole('button', { name: 'Turn on the house price index' }).click();
    await expect(section).toContainText('The house price index is on.');
    await check(ui, 'home-index-admin');
  });
});
