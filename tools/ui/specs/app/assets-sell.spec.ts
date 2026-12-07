import { mockApi, openAllMetals } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Sell, Add more and History for assets (#103): `docs/features/assets.md`, *Sell and Add more* and
 * *As built (web, #103)*.
 *
 * What these hold in place, so a later redesign cannot quietly drop it:
 *
 * - **Money that moves, moves an account, and the screen says which.** Choosing an account changes
 *   the note from "No money will move" to what will happen to the balance, and the sentence after a
 *   sale says "into Everyday Checking" or "No money moved".
 * - **The history says where the money went**: "Into" / "From" an account, or "No account changed".
 * - **A gain or a loss is stated, in words**, only when the server gives one.
 * - **Set what you paid** records a price and says it moves no money.
 * - **Undo and Delete say what happens to the account** before they do it.
 * - **A holding sold to zero, and a sold asset, are on the Sold list**; a sold asset can be undone.
 * - **A VIEWER reads all of it and has no control that writes.**
 *
 * Both viewports run (the config's `desktop` and `mobile` projects); the dark theme is its own
 * describe. Gold (`ast-0002`, 79.88 g) was owned before (no price) and sold 3 g with none; silver
 * (`ast-0003`, 20 oz) was bought for $500.00 out of Everyday Checking, so a sale of it reads a gain
 * or a loss. `withSold` adds a sold flat and sold-out platinum. See `fixtures/metal-history.ts` and
 * `fixtures/asset-sales.ts`: the harness keeps no balances, so what a sale does to an account is
 * the backend ITs' to assert.
 */
test.describe('a metal holding, as an owner', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'owner' });
        await openAllMetals(page);
    });

    test('shows Sell, Add more and the history with where the money went', async ({ page, ui }) => {
        await page.goto('/assets');
        await page.getByRole('link', { name: /Buy and sell\s+Gold sovereigns/ }).click();

        await expect(page.getByRole('heading', { level: 1, name: 'Buy and sell' })).toBeVisible();
        await expect(page.getByTestId('holding-now')).toHaveText('79.88 g');
        await expect(page.getByRole('button', { name: 'Sell', exact: true })).toBeVisible();
        await expect(page.getByRole('button', { name: 'Add more' })).toBeVisible();
        const rows = page.locator('ul.rows .row');
        await expect(rows).toHaveCount(2);
        await expect(rows.first()).toContainText('Sold 3 g');
        await expect(rows.first()).toContainText('No price recorded');
        await expect(rows.last()).toContainText(/Owned before/);
        await expect(rows.last().getByRole('button', { name: /Set what you paid/ })).toBeVisible();
        // The old Bought form on an existing holding is gone.
        await expect(page.getByLabel('Weight (grams)')).toHaveCount(0);
        await expect(page.getByText('Bought and sold')).toHaveCount(0);
        await expect(page.getByText('Holding', { exact: true })).toHaveCount(0);

        await ui.shot('holding-history');
        expect(await ui.a11y('holding, history')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('the Sell dialog says no money will move, until an account is chosen', async ({ page, ui }) => {
        await page.goto('/assets/ast-0003/entries');
        await page.getByRole('button', { name: 'Sell', exact: true }).click();
        const dialog = page.getByRole('dialog', { name: 'Sell Silver bars' });
        await expect(dialog).toBeVisible();

        await expect(dialog.getByLabel('How much to sell')).toBeVisible();
        await expect(dialog.getByText('Leave blank to sell all 20 troy oz.')).toBeVisible();
        await expect(dialog.getByTestId('money-note')).toHaveText(
            'No money will move. This records the sale only.',
        );
        await ui.shot('sell-dialog-no-account');
        expect(await ui.a11y('sell dialog, no account')).toBe(0);

        await dialog.getByLabel('Into').selectOption({ label: 'Everyday Checking' });
        await expect(dialog.getByTestId('money-note')).toHaveText(
            "The amount is added to this account's balance.",
        );
        // Open accounts in the asset's own currency only: not the euro account, not the archived one.
        await expect(dialog.getByLabel('Into').locator('option')).toHaveText([
            'No account',
            'Everyday Checking',
            'Emergency Fund',
            'Travel Card',
        ]);
        await ui.shot('sell-dialog-account');
        expect(await ui.a11y('sell dialog, account chosen')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('sells part into an account, says so, and states the gain', async ({ page, ui }) => {
        await page.goto('/assets/ast-0003/entries');
        await page.getByRole('button', { name: 'Sell', exact: true }).click();
        const dialog = page.getByRole('dialog');

        await dialog.getByLabel('How much to sell').fill('5');
        await dialog.getByLabel(/What you got/).fill('150');
        await dialog.getByLabel('Into').selectOption({ label: 'Everyday Checking' });
        await dialog.getByRole('button', { name: 'Sell', exact: true }).click();

        const notice = page.getByTestId('notice');
        await expect(notice).toContainText('Sold 5 troy oz for $150.00 into Everyday Checking.');
        await expect(notice).toContainText('Gain $25.00.');
        await expect(page.getByTestId('holding-now')).toHaveText('15 troy oz');
        const first = page.locator('ul.rows .row').first();
        await expect(first).toContainText('Received $150.00');
        await expect(first).toContainText('Into Everyday Checking');
        await expect(first.getByTestId('gain')).toHaveText('Gain $25.00.');
        await ui.shot('sold-into-account-with-gain');
        expect(await ui.a11y('holding, sold with a gain')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('states a loss as a loss, and a sale with no account as no money moved', async ({ page, ui }) => {
        await page.goto('/assets/ast-0003/entries');
        await page.getByRole('button', { name: 'Sell', exact: true }).click();
        const dialog = page.getByRole('dialog');

        await dialog.getByLabel('How much to sell').fill('5');
        await dialog.getByLabel(/What you got/).fill('100');
        await dialog.getByRole('button', { name: 'Sell', exact: true }).click();

        const notice = page.getByTestId('notice');
        await expect(notice).toContainText('Sold 5 troy oz for $100.00. No money moved.');
        await expect(notice).toContainText('Loss $25.00.');
        const first = page.locator('ul.rows .row').first();
        await expect(first).toContainText('No account changed');
        await expect(first.getByTestId('gain')).toHaveText('Loss $25.00.');
        await ui.shot('sold-no-account-loss');
        expect(await ui.a11y('holding, sold at a loss, no account')).toBe(0);
        ui.noErrors();
    });

    test('a sale that is too big is refused in the dialog, naming the date', async ({ page, ui }) => {
        await page.goto('/assets/ast-0002/entries');
        await page.getByRole('button', { name: 'Sell', exact: true }).click();
        const dialog = page.getByRole('dialog');

        await dialog.getByLabel('How much to sell').fill('500');
        await dialog.getByLabel(/What you got/).fill('9000');
        await dialog.getByRole('button', { name: 'Sell', exact: true }).click();

        await expect(dialog.getByRole('alert')).toContainText(/less than zero on .*\d{4}/);
        await expect(page.getByTestId('holding-now')).toHaveText('79.88 g');
        await ui.shot('sell-refused');
        expect(await ui.a11y('sell dialog, refused')).toBe(0);
        // No ui.noErrors(): the browser itself logs the 400 this test provokes on purpose.
    });

    test('does not take a date after today, or an amount that is not an amount', async ({ page, ui }) => {
        await page.goto('/assets/ast-0003/entries');
        await page.getByRole('button', { name: 'Sell', exact: true }).click();
        const dialog = page.getByRole('dialog');

        await dialog.getByLabel('Date sold').fill('2999-01-01');
        await dialog.getByLabel(/What you got/).fill('ten');
        await dialog.getByRole('button', { name: 'Sell', exact: true }).click();

        await expect(dialog.getByText('Choose today or an earlier date.')).toBeVisible();
        await expect(dialog.getByText(/Enter an amount using digits/)).toBeVisible();
        await expect(page.getByTestId('holding-now')).toHaveText('20 troy oz');
        await ui.shot('sell-invalid');
        expect(await ui.a11y('sell dialog, invalid')).toBe(0);
    });

    test('Add more takes what you paid and the account it came From', async ({ page, ui }) => {
        await page.goto('/assets/ast-0003/entries');
        await page.getByRole('button', { name: 'Add more' }).click();
        const dialog = page.getByRole('dialog', { name: 'Add more Silver bars' });

        await expect(dialog.getByTestId('money-note')).toHaveText(
            'No money will move. This records the purchase only.',
        );
        await dialog.getByLabel('How much to add').fill('2');
        await dialog.getByLabel(/What you paid/).fill('60');
        await dialog.getByLabel('From').selectOption({ label: 'Everyday Checking' });
        await expect(dialog.getByTestId('money-note')).toHaveText(
            "The amount is taken out of this account's balance.",
        );
        await ui.shot('add-more-dialog');
        expect(await ui.a11y('add more dialog')).toBe(0);
        await dialog.getByRole('button', { name: 'Add', exact: true }).click();

        await expect(page.getByTestId('notice')).toContainText(
            'Added 2 troy oz. $60.00 paid from Everyday Checking.',
        );
        await expect(page.getByTestId('holding-now')).toHaveText('22 troy oz');
        await expect(page.locator('ul.rows .row').first()).toContainText('From Everyday Checking');
        await ui.shot('add-more-done');
        expect(await ui.a11y('holding, added more')).toBe(0);
        ui.noErrors();
    });

    test('Set what you paid records a price and says it moves no money', async ({ page, ui }) => {
        await page.goto('/assets/ast-0002/entries');
        await page.getByRole('button', { name: /Set what you paid/ }).click();
        const dialog = page.getByRole('dialog', { name: 'What you paid' });

        await expect(dialog.getByTestId('money-note')).toHaveText(
            'This records the price only. No money moves.',
        );
        await expect(dialog.getByLabel('Into')).toHaveCount(0);
        await expect(dialog.getByLabel('From')).toHaveCount(0);
        await dialog.getByLabel(/What you paid/).fill('2500');
        await ui.shot('set-what-you-paid');
        expect(await ui.a11y('set what you paid dialog')).toBe(0);
        await dialog.getByRole('button', { name: 'Save' }).click();

        await expect(page.getByText('Saved. What you paid is recorded.')).toBeVisible();
        const opening = page.locator('ul.rows .row').last();
        await expect(opening).toContainText('Paid $2,500.00');
        await expect(opening).toContainText('No account changed');
        await expect(page.getByRole('button', { name: /Set what you paid/ })).toHaveCount(0);
        await ui.shot('set-what-you-paid-done');
        ui.noErrors();
    });

    test('Undo sale says the money comes back out of the account, then does it', async ({ page, ui }) => {
        await page.goto('/assets/ast-0003/entries');
        await page.getByRole('button', { name: 'Sell', exact: true }).click();
        const sell = page.getByRole('dialog');
        await sell.getByLabel('How much to sell').fill('5');
        await sell.getByLabel(/What you got/).fill('150');
        await sell.getByLabel('Into').selectOption({ label: 'Everyday Checking' });
        await sell.getByRole('button', { name: 'Sell', exact: true }).click();
        await expect(page.getByTestId('holding-now')).toHaveText('15 troy oz');

        await page.getByRole('button', { name: /^Undo sale\s+Sold 5/ }).click();
        const dialog = page.getByRole('dialog', { name: 'Undo this sale?' });
        await expect(dialog).toContainText(
            '5 troy oz is added back, and $150.00 comes out of Everyday Checking.',
        );
        await ui.shot('undo-sale-confirm');
        expect(await ui.a11y('undo sale confirm')).toBe(0);
        await dialog.getByRole('button', { name: 'Undo sale' }).click();

        await expect(page.getByTestId('notice')).toContainText('Sale undone. You now hold 20 troy oz.');
        await expect(page.getByTestId('holding-now')).toHaveText('20 troy oz');
        ui.noErrors();
    });

    test('Delete on a purchase says the money goes back into the account', async ({ page, ui }) => {
        await page.goto('/assets/ast-0003/entries');

        await page.getByRole('button', { name: /^Delete\s+Bought 20 troy oz/ }).click();
        const dialog = page.getByRole('dialog', { name: 'Delete this purchase?' });
        await expect(dialog).toContainText(
            '20 troy oz is removed, and $500.00 goes back into Everyday Checking.',
        );
        await ui.shot('delete-purchase-confirm');
        expect(await ui.a11y('delete purchase confirm')).toBe(0);
        await dialog.getByRole('button', { name: 'Delete' }).click();
        await expect(page.getByTestId('holding-now')).toHaveText('0 troy oz');
        ui.noErrors();
    });

    test('selling all leaves a holding at zero, on the Sold list, with no Sell', async ({ page, ui }) => {
        await page.goto('/assets/ast-0003/entries');
        await page.getByRole('button', { name: 'Sell', exact: true }).click();
        const dialog = page.getByRole('dialog');
        await dialog.getByLabel(/What you got/).fill('600');
        await dialog.getByLabel('Into').selectOption({ label: 'Emergency Fund' });
        await dialog.getByRole('button', { name: 'Sell', exact: true }).click();

        await expect(page.getByTestId('notice')).toContainText(
            'Sold 20 troy oz for $600.00 into Emergency Fund.',
        );
        await expect(page.getByTestId('holding-now')).toHaveText('0 troy oz');
        await expect(page.getByTestId('sold-note')).toContainText("You've sold all of this");
        await expect(page.getByRole('button', { name: 'Sell', exact: true })).toHaveCount(0);
        await expect(page.getByRole('button', { name: 'Add more' })).toBeVisible();
        await ui.shot('holding-sold-out');
        expect(await ui.a11y('holding, sold out')).toBe(0);

        await page.getByRole('link', { name: 'Assets' }).first().click();
        const sold = page.locator('section[aria-labelledby="assets-sold-PRECIOUS_METAL"]');
        await expect(sold).toContainText('Silver bars');
        ui.noErrors();
    });
});

test.describe('the Sold list and selling a whole asset, as an owner', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'owner', withHome: true, withSold: true });
        await openAllMetals(page);
    });

    test('Metals lists sold-out platinum under Sold, and keeps it out of the total', async ({ page, ui }) => {
        await page.goto('/assets');

        await expect(page.getByTestId('tab-total')).toContainText('$6,083.41');
        const sold = page.locator('section[aria-labelledby="assets-sold-PRECIOUS_METAL"]');
        await expect(sold.getByRole('heading', { name: 'Sold' })).toBeVisible();
        await expect(sold).toContainText('Platinum coins');
        // The name is the one link to its page; the row has no second button for it (#105).
        const name = sold.getByRole('link', { name: /Platinum coins\s+Buy and sell/ });
        await expect(name).toBeVisible();
        await expect(name).toHaveAttribute('href', '/assets/ast-0006/entries');
        // A metal's sale is undone in its history, not from the list.
        await expect(sold.getByRole('button')).toHaveCount(0);
        await expect(
            page.locator('section[aria-labelledby="assets-PRECIOUS_METAL"] .row-title', { hasText: 'Platinum coins' }),
        ).toHaveCount(0);
        await ui.shot('assets-sold-metals');
        expect(await ui.a11y('assets, sold metals')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('Property lists the sold flat with its date and amount, and Undo puts it back', async ({ page, ui }) => {
        await page.goto('/assets?tab=property');

        await expect(page.getByTestId('tab-total')).toContainText('$412,000.00');
        const sold = page.locator('section[aria-labelledby="assets-sold-PROPERTY"]');
        await expect(sold).toContainText('Elm Street flat');
        await expect(sold).toContainText(/Sold .* for \$265,000\.00/);
        await ui.shot('assets-sold-property');
        expect(await ui.a11y('assets, sold property')).toBe(0);
        await ui.noOverflow();

        await sold.getByRole('button', { name: /Undo sale/ }).click();
        const dialog = page.getByRole('dialog', { name: 'Undo this sale?' });
        await expect(dialog).toContainText(
            'Elm Street flat is back in your assets, and $265,000.00 comes out of Emergency Fund.',
        );
        await ui.shot('assets-undo-whole-sale');
        await dialog.getByRole('button', { name: 'Undo sale' }).click();

        await expect(page.getByText('Sale undone. Elm Street flat is back in your assets.')).toBeVisible();
        await expect(page.locator('section[aria-labelledby="assets-sold-PROPERTY"]')).toHaveCount(0);
        await expect(
            page.locator('section[aria-labelledby="assets-PROPERTY"] .row-title', { hasText: 'Elm Street flat' }),
        ).toBeVisible();
        ui.noErrors();
    });

    test('sells a house whole from its row, with no weight asked for', async ({ page, ui }) => {
        await page.goto('/assets?tab=property');
        await page.getByRole('button', { name: /^Sell\s+Maple Street house/ }).click();
        const dialog = page.getByRole('dialog', { name: 'Sell Maple Street house' });

        await expect(dialog.getByLabel('How much to sell')).toHaveCount(0);
        await expect(dialog.getByTestId('money-note')).toContainText('No money will move');
        await dialog.getByLabel(/What you got/).fill('430000');
        await dialog.getByLabel('Into').selectOption({ label: 'Everyday Checking' });
        await dialog.getByRole('button', { name: 'Sell', exact: true }).click();

        await expect(page.getByTestId('sold-notice')).toContainText(
            'Sold Maple Street house for $430,000.00 into Everyday Checking.',
        );
        const sold = page.locator('section[aria-labelledby="assets-sold-PROPERTY"]');
        await expect(sold).toContainText('Maple Street house');
        await expect(page.getByTestId('tab-total')).toHaveCount(0);
        await ui.shot('assets-sold-whole');
        expect(await ui.a11y('assets, sold a house')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('sells a house whole from its Value history page', async ({ page, ui }) => {
        await page.goto('/assets/ast-0005/values');
        await page.getByRole('button', { name: 'Sell', exact: true }).click();
        const dialog = page.getByRole('dialog', { name: 'Sell Maple Street house' });
        await dialog.getByLabel(/What you got/).fill('430000');
        await dialog.getByRole('button', { name: 'Sell', exact: true }).click();

        await expect(page.getByTestId('sold-notice')).toContainText('No money moved.');
        await expect(page.getByTestId('sold-note')).toContainText(/^Sold .* for \$430,000\.00$/);
        await expect(page.getByRole('button', { name: 'Undo sale' })).toBeVisible();
        await expect(page.getByRole('button', { name: 'Sell', exact: true })).toHaveCount(0);
        await ui.shot('value-history-sold');
        expect(await ui.a11y('value history, sold')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('adding a metal holding can say what you paid and where it came From', async ({ page, ui }) => {
        await page.goto('/assets');
        await page.getByRole('button', { name: 'Add an asset' }).first().click();
        const dialog = page.getByRole('dialog', { name: 'Add an asset' });
        await dialog.getByLabel('What it is').selectOption('PRECIOUS_METAL');
        await dialog.getByLabel('Name').fill('Krugerrands');
        await dialog.getByLabel('Metal').selectOption('GOLD');
        await dialog.getByLabel('Weight').fill('2');
        await dialog.getByLabel('Purity').fill('0.9167');

        await expect(dialog.getByLabel(/What you paid/)).toBeVisible();
        await expect(dialog.getByText('No money will move. This records the purchase only.')).toBeVisible();
        await dialog.getByLabel(/What you paid/).fill('3900');
        await dialog.getByLabel('From').selectOption({ label: 'Everyday Checking' });
        await expect(dialog.getByText("The amount is taken out of this account's balance.")).toBeVisible();
        await ui.shot('add-asset-paid-from');
        expect(await ui.a11y('add a metal holding, paid from')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });
});

test.describe('one open account in the currency is preselected (#105)', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'owner', withHome: true, oneUsdAccount: true });
        await openAllMetals(page);
    });

    test('Sell preselects Into, keeps No account, and says the money will move', async ({ page, ui }) => {
        await page.goto('/assets/ast-0003/entries');
        await page.getByRole('button', { name: 'Sell', exact: true }).click();
        const dialog = page.getByRole('dialog', { name: 'Sell Silver bars' });

        await expect(dialog.getByLabel('Into')).toHaveValue('acc-0001');
        await expect(dialog.getByTestId('money-note')).toHaveText(
            "The amount is added to this account's balance.",
        );
        await expect(dialog.getByLabel('Into').locator('option')).toHaveText([
            'No account',
            'Everyday Checking',
        ]);
        // One bracket, with the currency inside it.
        await expect(dialog.getByLabel('What you got (USD)')).toBeVisible();
        await ui.shot('sell-dialog-preselected');
        expect(await ui.a11y('sell dialog, account preselected')).toBe(0);
        await ui.noOverflow();

        await dialog.getByLabel('Into').selectOption({ label: 'No account' });
        await expect(dialog.getByTestId('money-note')).toHaveText(
            'No money will move. This records the sale only.',
        );
        ui.noErrors();
    });

    test('Add more: From follows the price until the person chooses', async ({ page, ui }) => {
        await page.goto('/assets/ast-0003/entries');
        await page.getByRole('button', { name: 'Add more' }).click();
        const dialog = page.getByRole('dialog', { name: 'Add more Silver bars' });

        // A blank price is No account, so nothing is refused for leaving it blank.
        await expect(dialog.getByLabel('From')).toHaveValue('');
        await expect(dialog.getByTestId('money-note')).toHaveText(
            'No money will move. This records the purchase only.',
        );
        await dialog.getByLabel('How much to add').fill('2');
        await dialog.getByLabel('What you paid, optional (USD)').fill('60');
        await expect(dialog.getByLabel('From')).toHaveValue('acc-0001');
        await expect(dialog.getByTestId('money-note')).toHaveText(
            "The amount is taken out of this account's balance.",
        );
        await ui.shot('add-more-dialog-preselected');
        expect(await ui.a11y('add more dialog, account follows the price')).toBe(0);
        await ui.noOverflow();

        await dialog.getByLabel('What you paid, optional (USD)').fill('');
        await expect(dialog.getByLabel('From')).toHaveValue('');
        // A From the person picked stays.
        await dialog.getByLabel('From').selectOption({ label: 'Everyday Checking' });
        await dialog.getByLabel('What you paid, optional (USD)').fill('60');
        await dialog.getByLabel('What you paid, optional (USD)').fill('');
        await expect(dialog.getByLabel('From')).toHaveValue('acc-0001');
        ui.noErrors();
    });

    test('a sale that is too big says so once, in the dialog', async ({ page, ui }) => {
        await page.goto('/assets/ast-0002/entries');
        await page.getByRole('button', { name: 'Sell', exact: true }).click();
        const dialog = page.getByRole('dialog');

        await dialog.getByLabel('How much to sell').fill('500');
        await dialog.getByLabel(/What you got/).fill('9000');
        await dialog.getByRole('button', { name: 'Sell', exact: true }).click();

        await expect(dialog.getByRole('alert')).toContainText(/less than zero on/);
        await expect(dialog.getByText('This value was not accepted')).toHaveCount(0);
        await ui.shot('sell-refused-once');
        expect(await ui.a11y('sell dialog, refused once')).toBe(0);
        // No ui.noErrors(): the browser itself logs the 400 this test provokes on purpose.
    });

    test('a home sold today drops to zero on its value line, and its name opens its history', async ({ page, ui }) => {
        await page.goto('/assets?tab=property');
        await page.getByRole('button', { name: /^Sell\s+Maple Street house/ }).click();
        const dialog = page.getByRole('dialog', { name: 'Sell Maple Street house' });
        await dialog.getByLabel(/What you got/).fill('430000');
        await dialog.getByRole('button', { name: 'Sell', exact: true }).click();
        await expect(page.getByTestId('sold-notice')).toContainText('Sold Maple Street house');

        const sold = page.locator('section[aria-labelledby="assets-sold-PROPERTY"]');
        const name = sold.getByRole('link', { name: /Maple Street house\s+Value history/ });
        await expect(name).toHaveAttribute('href', '/assets/ast-0005/values');
        // The one other control on the row is Undo sale: no second, similar button.
        await expect(
            sold.locator('li', { hasText: 'Maple Street house' }).getByRole('button'),
        ).toHaveText([/Undo sale/]);
        await ui.shot('assets-sold-name-link');
        expect(await ui.a11y('assets, sold row with a name link')).toBe(0);
        await ui.noOverflow();

        // The harness draws what the real server does (AssetSaleValueHistoryIT): nothing from today.
        const line = await page.evaluate(async () => {
            const response = await fetch('/api/assets/values/history?kind=PROPERTY&range=1m');
            const body = (await response.json()) as {
                series: { name: string; points: { value: string }[] }[];
            };
            return body.series.find((one) => one.name === 'Maple Street house')?.points.at(-1)?.value;
        });
        expect(line).toBe('0.0000');

        await name.click();
        await expect(page).toHaveURL(/\/assets\/ast-0005\/values$/);
        ui.noErrors();
    });
});

test.describe('history and the Sold list, as a viewer', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'viewer', withHome: true, withSold: true });
        await openAllMetals(page);
    });

    test('reads the history and the Sold list and has no control that writes', async ({ page, ui }) => {
        await page.goto('/assets/ast-0003/entries');
        await expect(page.getByTestId('holding-now')).toHaveText('20 troy oz');
        await expect(page.locator('ul.rows .row').first()).toContainText('Paid $500.00');
        await expect(page.locator('ul.rows .row').first()).toContainText('From Everyday Checking');
        await expect(page.getByRole('main').getByRole('button')).toHaveCount(0);
        await expect(page.locator('form')).toHaveCount(0);
        await ui.shot('holding-viewer');
        expect(await ui.a11y('holding, viewer')).toBe(0);

        await page.goto('/assets?tab=property');
        await expect(page.locator('section[aria-labelledby="assets-sold-PROPERTY"]')).toContainText(
            'Elm Street flat',
        );
        await expect(page.getByRole('button', { name: /Sell|Undo|Edit|Delete|Add an asset/ })).toHaveCount(0);
        await ui.shot('assets-sold-viewer');
        expect(await ui.a11y('assets, sold, viewer')).toBe(0);
        ui.noErrors();
    });
});

test.describe('sell, history and the Sold list, in the dark theme', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'owner', withHome: true, withSold: true });
        await openAllMetals(page);
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    });

    test('the holding, its dialogs and the Sold list stay legible', async ({ page, ui }) => {
        await page.goto('/assets/ast-0003/entries');
        await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
        await ui.shot('holding-history-dark');
        expect(await ui.a11y('holding, dark')).toBe(0);
        await ui.noOverflow();

        await page.getByRole('button', { name: 'Sell', exact: true }).click();
        const dialog = page.getByRole('dialog');
        await dialog.getByLabel('Into').selectOption({ label: 'Everyday Checking' });
        await ui.shot('sell-dialog-dark');
        expect(await ui.a11y('sell dialog, dark')).toBe(0);
        await dialog.getByLabel('How much to sell').fill('5');
        await dialog.getByLabel(/What you got/).fill('150');
        await dialog.getByRole('button', { name: 'Sell', exact: true }).click();
        await expect(page.getByTestId('notice')).toContainText('Gain $25.00.');
        await ui.shot('sold-with-gain-dark');
        expect(await ui.a11y('holding, sold, dark')).toBe(0);

        await page.getByRole('button', { name: /^Undo sale\s+Sold 5/ }).click();
        await ui.shot('undo-sale-confirm-dark');
        expect(await ui.a11y('undo sale confirm, dark')).toBe(0);
        await page.getByRole('button', { name: 'Cancel' }).click();

        await page.goto('/assets?tab=property');
        await expect(page.locator('section[aria-labelledby="assets-sold-PROPERTY"]')).toBeVisible();
        await ui.shot('assets-sold-property-dark');
        expect(await ui.a11y('assets, sold property, dark')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });
});
