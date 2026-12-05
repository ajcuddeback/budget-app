import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for the guide keep-the-value-of-your-home-or-car-over-time (#101, #102): the tabs on the
 * Assets page, Value over time, and a Value history page. `withHome` adds the Maple Street house to
 * the demo's car (`ast-0001`) and guitar (`ast-0004`); each has several dated values
 * (`fixtures/asset-values.ts`). Adding and deleting run against the mock's own store.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 900 });
});

test('@doc the tabs and Value over time', async ({ page, doc }) => {
  doc.guide('keep-the-value-of-your-home-or-car-over-time');
  await mockApi(page, { session: 'owner', withHome: true });
  await page.goto('/assets');
  const tabs = page.getByRole('tablist');
  await expect(tabs).toBeVisible();
  await doc.capture('tabs', 'The Assets page with a tab for each kind you hold: Metals, Property, Vehicles and Other.', {
    highlight: tabs,
    step: 1,
  });

  await page.getByRole('tab', { name: 'Vehicles' }).click();
  await expect(page.getByRole('tab', { name: 'Vehicles' })).toHaveAttribute('aria-selected', 'true');
  await expect(page.getByTestId('tab-total')).toBeVisible();
  await doc.capture(
    'vehicles',
    'The Vehicles tab: the total, Value over time with a stepped line for the Subaru Outback, and the Subaru below with Value history, Sell, Edit and Delete.',
    { fullPage: true },
  );
});

test('@doc a Value history page', async ({ page, doc }) => {
  doc.guide('keep-the-value-of-your-home-or-car-over-time');
  await mockApi(page, { session: 'owner', withHome: true });
  await page.goto('/assets?tab=other');
  const link = page.getByRole('link', { name: /Value history\s+1968 Gibson guitar/ });
  await expect(link).toBeVisible();
  await doc.capture('link', 'The Other tab: the 1968 Gibson guitar with its Value history button.', {
    highlight: link,
    step: 1,
  });
  await link.click();
  await expect(page.getByTestId('value-now')).toHaveText('$4,200.00');
  await page.getByRole('button', { name: '1 year', exact: true }).click();
  await expect(page.getByRole('img', { name: '1968 Gibson guitar value over time' })).toBeVisible();
  await doc.capture(
    'page',
    'The Value history page for the guitar: $4,200.00 value now, a Sell button, a stepped chart, an Add a value form and the list of four values, newest first.',
    { fullPage: true },
  );

  await page.locator('#value-date').fill('2025-11-01');
  await page.locator('#value-amount').fill('3300');
  await doc.capture('add-form', 'The Add a value form with the date 11/01/2025 and 3300 typed in.', {
    focus: page.locator('section[aria-labelledby="values-add-heading"]'),
  });
  await page.getByRole('button', { name: 'Add value' }).click();
  await expect(page.getByText('Value added.')).toBeVisible();
  await expect(page.locator('ul.rows .row')).toHaveCount(5);
  await doc.capture('added', 'The message Value added, and the new value of $3,300.00 at the foot of the list. Value now is still $4,200.00.', {
    fullPage: true,
  });

  await page.getByRole('button', { name: /^Delete\s+\$3,300\.00/ }).click();
  const dialog = page.getByRole('dialog', { name: 'Delete this value?' });
  await expect(dialog).toBeVisible();
  await doc.capture('delete', 'The Delete this value window, naming the value and its date.', { focus: dialog });
  await dialog.getByRole('button', { name: 'Delete' }).click();
  await expect(page.getByText('Value deleted.')).toBeVisible();
});

test('@doc the last value is kept', async ({ page, doc }) => {
  doc.guide('keep-the-value-of-your-home-or-car-over-time');
  await mockApi(page, { session: 'owner', withHome: true });
  await page.goto('/assets/ast-0004/values');
  for (const value of ['$3,600.00', '$3,900.00', '$4,000.00']) {
    await page.getByRole('button', { name: new RegExp(`^Delete\\s+\\${value}`) }).click();
    await page.getByRole('dialog').getByRole('button', { name: 'Delete' }).click();
    await expect(page.getByRole('dialog')).toHaveCount(0);
  }
  await expect(page.locator('ul.rows .row')).toHaveCount(1);
  const hint = page.getByText('An asset keeps at least one value.');
  await expect(hint).toBeVisible();
  await doc.capture('last', 'The list with one value left: its Delete button is greyed out, with the note that an asset keeps at least one value.', {
    highlight: hint,
  });
});
