import { expect, test } from '../../helpers/doc-capture.js';
import { showAccountTab } from '../../helpers/account-menu.js';

/**
 * Screens for the pay-a-credit-card guide (docs/features/money-flow.md, "Card items").
 *
 * The Travel Card from tools/ui/fixtures/demo-data.ts (ADR-0013): two August purchases unpaid, a
 * $5,000 limit, due on the 28th. The clock is frozen at 2026-08-20 so the ages read the same on
 * every run.
 */

const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

test.beforeEach(async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 720 });
    await page.clock.setFixedTime(DEMO_NOW);
});

test('@doc a card’s page, paying it, and logging interest', async ({ page, doc }) => {
    doc.guide('pay-a-credit-card');
    await page.goto('/accounts');
    await expect(page.getByRole('heading', { name: 'Accounts', level: 1 })).toBeVisible();
    await showAccountTab(page, 'Travel Card');
    await doc.capture('accounts', 'The Accounts screen’s Credit cards tab, where a card’s name opens its own page.', {
        highlight: page.getByRole('link', { name: 'Travel Card •8820' }),
        step: 1,
    });

    await page.getByRole('link', { name: 'Travel Card •8820' }).click();
    await expect(page.getByRole('heading', { name: 'Travel Card •8820', level: 1 })).toBeVisible();
    await doc.capture('card', 'The Travel Card’s page: what it owes against its limit, its unpaid items with their ages, and its payments.', {
        fullPage: true,
    });

    await doc.capture('bills', 'Bills paid with this card: the Phone bill, and what it comes to this month.', {
        highlight: page.getByRole('region', { name: 'Bills paid with this card' }),
    });

    await page.getByRole('button', { name: 'Pay from…' }).click();
    const pay = page.getByRole('dialog', { name: 'Pay Travel Card' });
    await expect(pay).toBeVisible();
    await pay.getByLabel('Pay from').selectOption({ label: 'Everyday Checking' });
    await pay.getByLabel('Amount').fill('80');
    await pay.evaluate((element: HTMLElement) => element.scrollTo(0, element.scrollHeight));
    await doc.capture('pay', 'The Pay window with $80 entered: the oldest item it covers in full is ticked for you.');

    await pay.getByRole('button', { name: 'Record payment' }).click();
    await expect(page.getByText('Payment of $80.00 recorded.')).toBeVisible();
    await doc.capture('paid', 'After paying: City Transit is paid, Corner Kitchen still owes what the $80 did not cover, and the payment is listed with Undo.', {
        fullPage: true,
    });

    await page.getByRole('button', { name: 'Log interest' }).click();
    const interest = page.getByRole('dialog', { name: 'Log interest on Travel Card' });
    await interest.getByLabel('Amount').fill('4.85');
    await doc.capture('interest', 'The Log interest window, with the amount from the statement.');
    await interest.getByRole('button', { name: 'Log it' }).click();
    await expect(page.getByText('Interest of $4.85 logged.')).toBeVisible();

    await page.getByRole('button', { name: 'Add to debt plan' }).click();
    const plan = page.getByRole('dialog', { name: 'Add Travel Card to your debt plan' });
    await plan.getByLabel('Minimum payment').fill('35');
    await doc.capture('add-to-plan', 'The Add to debt plan window. The APR comes from the card.');
});
