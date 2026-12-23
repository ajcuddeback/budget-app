import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for the "where you went over, and tips" guide (#30, #31). Renders against the demo
 * fixtures (ADR-0013) with the advice route answered from `fixtures/advice.ts`. Runs on the frozen
 * demo day, 20 August 2026.
 */

test.beforeEach(async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 720 });
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
});

test('@doc where you went over', async ({ page, doc }) => {
    doc.guide('where-you-went-over-and-tips');
    await mockApi(page, { session: 'owner', advice: 'over', payACard: 'demo' });
    await page.goto('/bills');
    const block = page.getByRole('group', { name: 'Where the $177.50 over came from' });
    await expect(block).toContainText('came out of Everyday Checking');
    await block.scrollIntoViewIfNeeded();
    await doc.capture('over-by', 'Under What's left, where the $177.50 over came from: $120.00 out of Everyday Checking, which Emergency Fund could cover, and $57.50 on the Travel Card, due Aug 28.', {
        highlight: block,
    });

    const tips = page.getByRole('region', { name: 'Tips' });
    await tips.scrollIntoViewIfNeeded();
    await doc.capture('tip', 'A tip to pay the Travel Card $318.44 from Everyday Checking before Aug 28, with the sums under it and the Pay Travel Card and Dismiss buttons.', {
        highlight: tips.getByRole('link', { name: 'Pay Travel Card' }),
        step: 3,
    });

    await tips.getByRole('link', { name: 'Pay Travel Card' }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog.getByLabel('Amount')).toHaveValue('318.44');
    await doc.capture('pay', 'The Pay from window on the Travel Card, opened by the tip: Everyday Checking chosen and the whole balance filled in.');
});

test('@doc card spending past what is left', async ({ page, doc }) => {
    doc.guide('where-you-went-over-and-tips');
    await mockApi(page, { session: 'owner', advice: 'tips' });
    await page.goto('/bills');
    const tips = page.getByRole('region', { name: 'Tips' });
    await expect(tips).toContainText('card spending outside your plan');
    await tips.scrollIntoViewIfNeeded();
    await doc.capture('card-spending', 'Two tips: pay the Travel Card, and your card spending outside your plan ($62.00) is more than what\'s left ($25.90).', {
        highlight: tips.getByRole('button', { name: 'Dismiss this tip for everyone in the household' }).last(),
        step: 5,
    });
});
