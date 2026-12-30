import type { Page } from '@playwright/test';
import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for see-how-much-of-your-limit-you-use (#64, #31). The mock's `cardUsage` option
 * (fixtures/card-usage.ts) gives the Travel Card its usage: 318.44 of a 5,000.00 limit. `full` has
 * it owing 4,718.44 and, with `payACard: 'demo'`, the Citi Gold with a 1,000.00 limit beside it.
 * The frozen day is 20 August 2026.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

async function open(page: Page, path: string, mode: 'demo' | 'full'): Promise<void> {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, {
    session: 'owner',
    cardUsage: mode,
    payACard: mode === 'full' ? 'demo' : 'unsupported',
  });
  await page.clock.setFixedTime(FROZEN);
  await page.goto(path);
}

test('@doc a card’s usage, the accounts list, and the usage notes', async ({ page, doc }) => {
  doc.guide('see-how-much-of-your-limit-you-use');
  await open(page, '/accounts/acc-0003/card', 'demo');
  await expect(page.getByText('$4,681.56 available')).toBeVisible();
  await doc.capture(
    'card',
    'The Travel Card’s figures: 6% used, $4,681.56 available, a short bar, and the notes in force.',
    { highlight: page.getByRole('meter', { name: 'Credit used' }), step: 2 },
  );

  await page.getByRole('button', { name: 'Usage notes' }).click();
  const notes = page.getByRole('dialog', { name: 'When to note card usage' });
  await expect(notes).toBeVisible();
  await doc.capture(
    'notes',
    'The Usage notes window: the switch, and the three levels at 30, 50 and 90.',
    { step: 4 },
  );
  await notes.getByRole('button', { name: 'Cancel' }).click();

  await open(page, '/accounts/acc-0003/card', 'full');
  await expect(page.getByText('Over 90% used. This is close to the limit.')).toBeVisible();
  await doc.capture(
    'high',
    'The Travel Card owing $4,718.44 of its $5,000.00 limit: 94% used, $281.56 available, and the note Over 90% used.',
    { highlight: page.getByText('Over 90% used. This is close to the limit.') },
  );

  await open(page, '/accounts', 'full');
  // The cards are on their own tab since 0.9.1.
  await page.getByRole('tab', { name: 'Credit cards' }).click();
  await expect(page.getByText(/Cards with a limit:/)).toBeVisible();
  await doc.capture(
    'accounts',
    'Credit cards on the Accounts screen: each card’s usage under its name, and all cards with a limit together.',
    { highlight: page.getByText(/Cards with a limit:/), step: 1 },
  );
});
