import type { Page, Route } from '@playwright/test';
import { DEBT_API } from '../../fixtures/debt-api.generated.js';
import { DEMO_DEBTS } from '../../fixtures/demo-data.js';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * **Follow the linked card** and **Remove from plan / Put back** (0.10.1, ADR-0092,
 * docs/features/debt-plan.md).
 *
 * The demo's Visa is a credit-card debt kept by hand; here it is named *Visa 8820*, the last four of
 * the demo's Travel Card, so the card is suggested. The figures are the demo's own, unchanged: the
 * dialog sets the card's balance beside the debt's and computes nothing. What the server answers to
 * a follow and an archive is stated here by hand, and states no figure the demo does not have.
 */

type Detail = { debt: Record<string, unknown> };

const VISA = 'deb-0001';
const FOLLOWED = 'deb-0100';

function visaDetail(over: Record<string, unknown> = {}): Detail {
  const detail = structuredClone(DEBT_API[`GET /api/debts/${VISA}`]) as Detail;
  Object.assign(detail.debt, { name: 'Visa 8820' }, over);
  return detail;
}

/** The card-backed debt the follow creates: the Travel Card's ledger, the Visa's terms. */
function followedDetail(): Detail {
  const detail = visaDetail({
    id: FOLLOWED,
    balance: '318.4400',
    accountId: 'acc-0003',
    balanceFromAccount: true,
    replacesDebtId: VISA,
    paymentCount: 0,
  });
  return detail;
}

function listWith(change: (debts: Array<Record<string, unknown>>) => void): unknown {
  const copy = structuredClone(DEMO_DEBTS) as unknown as { debts: Array<Record<string, unknown>> };
  change(copy.debts);
  return copy;
}

const emptyPage = { content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 };

async function serveHandKeptVisa(page: Page, archived = false): Promise<void> {
  await page.route('**/api/debts?*', (route: Route) => {
    const all = new URL(route.request().url()).searchParams.get('includeArchived') === 'true';
    return route.fulfill({
      json: listWith((debts) => {
        const visa = debts.find((debt) => debt.id === VISA);
        if (visa) {
          visa['name'] = 'Visa 8820';
          visa['archived'] = archived;
          if (archived) {
            visa['rung'] = null;
          }
        }
        if (archived && !all) {
          debts.splice(debts.indexOf(visa as Record<string, unknown>), 1);
        }
      }),
    });
  });
  await page.route(`**/api/debts/${VISA}`, (route: Route) =>
    route.fulfill({ json: visaDetail({ archived }) }),
  );
}

test.describe('follow the linked card, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
  });

  test('suggests the card, shows both balances, and opens the debt that follows it', async ({
    page,
    ui,
  }) => {
    await serveHandKeptVisa(page);
    let sent: unknown = null;
    await page.route(`**/api/debts/${VISA}/follow-card`, (route: Route) => {
      sent = route.request().postDataJSON();
      return route.fulfill({ status: 201, json: followedDetail() });
    });
    await page.route(`**/api/debts/${FOLLOWED}`, (route: Route) =>
      route.fulfill({ json: followedDetail() }),
    );
    await page.route(`**/api/debts/${FOLLOWED}/payments*`, (route: Route) =>
      route.fulfill({ json: emptyPage }),
    );

    await page.goto(`/debt-plan/${VISA}`);
    await expect(page.getByRole('heading', { level: 1, name: 'Visa 8820' })).toBeVisible();
    await expect(
      page.getByText('Travel Card is in your accounts. The plan can use its balance.'),
    ).toBeVisible();
    await ui.shot('follow-card-offer');

    await page.getByRole('button', { name: 'Follow the linked card' }).first().click();
    const dialog = page.getByRole('dialog', { name: 'Follow Travel Card?' });
    await expect(dialog).toBeVisible();
    await expect(dialog).toContainText(
      "The plan will use the card's $318.44 instead of $6,180.00.",
    );
    await expect(dialog).toContainText('archived with its history');
    await expect(dialog).toContainText('Not carried over:');
    await ui.a11y('follow-card-dialog');
    await ui.shot('follow-card-dialog');

    await dialog.getByRole('button', { name: 'Follow this card' }).click();
    await expect(page).toHaveURL(new RegExp(`/debt-plan/${FOLLOWED}`));
    await expect(
      page.getByText('The plan now follows the card. The old debt is archived with its history.'),
    ).toBeVisible();
    await expect(page.getByText('This took over from a debt kept by hand')).toBeVisible();
    expect(sent).toEqual({ accountId: 'acc-0003', version: 1 });
    await ui.shot('follow-card-done');
    ui.noErrors();
  });

  test('offers Follow this card on the card row on Accounts', async ({ page, ui }) => {
    await serveHandKeptVisa(page);
    await page.goto('/accounts');
    await page.getByRole('tab', { name: 'Credit cards' }).click();
    await expect(page.getByText('Visa 8820 in your debt plan is kept by hand.')).toBeVisible();
    const follow = page.getByRole('link', { name: /Follow this card/ });
    await expect(follow).toHaveAttribute('href', `/debt-plan/${VISA}?follow=acc-0003`);
    await ui.noOverflow();
    await ui.shot('follow-card-accounts-row');
  });
});

test.describe('remove from plan and put back, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
  });

  test('removes a debt from its row after a plain confirm', async ({ page, ui }) => {
    let archived = false;
    await page.route(`**/api/debts/deb-0003/archive`, (route: Route) => {
      archived = true;
      const detail = structuredClone(DEBT_API['GET /api/debts/deb-0003']) as Detail;
      detail.debt['archived'] = true;
      return route.fulfill({ json: detail });
    });

    await page.goto('/debt-plan');
    const row = page.locator('li.rung', { hasText: 'Student loan' });
    await row.getByText('More').click();
    await ui.shot('debt-remove-menu');
    await row.getByRole('button', { name: /Remove from plan/ }).click();

    const dialog = page.getByRole('dialog', { name: 'Remove Student loan from the plan?' });
    await expect(dialog).toContainText(
      'It leaves the plan and net worth. Its history is kept, and you can put it back.',
    );
    await ui.a11y('debt-remove-confirm');
    await ui.shot('debt-remove-confirm');
    await dialog.getByRole('button', { name: 'Remove from plan' }).click();
    await expect(page.getByText('Removed from the plan. Its history is kept.')).toBeVisible();
    expect(archived).toBe(true);
  });

  test('lists an archived debt behind Show 1 archived, with Put back', async ({ page, ui }) => {
    await serveHandKeptVisa(page, true);
    let putBack = false;
    await page.route(`**/api/debts/${VISA}/unarchive`, (route: Route) => {
      putBack = true;
      return route.fulfill({ json: visaDetail() });
    });

    await page.goto('/debt-plan');
    await page.getByRole('button', { name: 'Show 1 archived' }).click();
    const archived = page.getByRole('region', { name: 'Archived' });
    await expect(archived).toContainText('Visa 8820');
    await expect(archived).toContainText('Out of the plan and net worth.');
    await ui.noOverflow();
    await archived.scrollIntoViewIfNeeded();
    await ui.shot('debt-archived-list');

    await archived.getByRole('button', { name: /Put back/ }).click();
    await expect(page.getByText('Back in the plan.')).toBeVisible();
    expect(putBack).toBe(true);

    await page.goto(`/debt-plan/${VISA}`);
    await expect(
      page.getByText('Out of the plan and net worth. Its history is kept.'),
    ).toBeVisible();
    await ui.shot('debt-archived-detail');
    ui.noErrors();
  });
});

test.describe('the new debt actions, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner' });
  });

  test('the follow dialog reads correctly in the dark', async ({ page, ui }) => {
    await serveHandKeptVisa(page);
    await page.goto(`/debt-plan/${VISA}?follow=acc-0003`);
    const dialog = page.getByRole('dialog', { name: 'Follow Travel Card?' });
    await expect(dialog).toBeVisible();
    await ui.a11y('follow-card-dialog-dark');
    await ui.shot('follow-card-dialog-dark');
  });
});

test.describe('as a viewer', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'viewer' });
  });

  test('no Follow, no More, no Put back', async ({ page }) => {
    await serveHandKeptVisa(page, true);
    await page.goto('/debt-plan');
    await expect(page.locator('app-debt-more-menu')).toHaveCount(0);
    await page.getByRole('button', { name: 'Show 1 archived' }).click();
    await expect(page.getByRole('region', { name: 'Archived' })).toContainText('Visa 8820');
    await expect(page.getByRole('button', { name: /Put back/ })).toHaveCount(0);
  });
});
