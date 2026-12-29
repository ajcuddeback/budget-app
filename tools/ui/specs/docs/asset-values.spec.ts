import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for the guide keep-the-value-of-your-home-or-car-over-time (#102, #180): the groups on
 * Things you own, and a Value history page. `withHome` adds the Maple Street house to
 * the demo's car (`ast-0001`) and guitar (`ast-0004`); each has several dated values
 * (`fixtures/asset-values.ts`). Adding and deleting run against the mock's own store.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 900 });
});

test('@doc the groups on Things you own', async ({ page, doc }) => {
  doc.guide('keep-the-value-of-your-home-or-car-over-time');
  await mockApi(page, { session: 'owner', withHome: true });
  await page.goto('/assets');
  const homes = page.locator('section.group').first();
  await expect(homes.getByRole('link', { name: 'Maple Street house', exact: true })).toBeVisible();
  await doc.capture('tabs', 'Things you own: the Home and vehicles group, with a card for the Maple Street house and one for the Subaru Outback.', {
    highlight: homes,
    step: 1,
  });

  const car = page.getByTestId('asset-ast-0001');
  await doc.capture(
    'vehicles',
    'The Subaru Outback’s card: its name opens its Value history; under it, Your value · Aug 15 and $16,500.00.',
    { focus: car },
  );
});

test('@doc a Value history page', async ({ page, doc }) => {
  doc.guide('keep-the-value-of-your-home-or-car-over-time');
  await mockApi(page, { session: 'owner', withHome: true });
  await page.goto('/assets');
  const link = page.getByRole('link', { name: '1968 Gibson guitar', exact: true });
  await expect(link).toBeVisible();
  await doc.capture('link', 'Everything else: the 1968 Gibson guitar’s card, whose name opens its Value history.', {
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
