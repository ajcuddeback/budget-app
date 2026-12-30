import type { Locator, Page } from '@playwright/test';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * No empty track beside content at desktop widths (0.9.1, owner request #3): "I hate dashboards
 * that have empty space where a chart could clearly fill it out." Each two-column page is checked
 * at 1440 and 1280 wide, in the demo household, by the geometry of what a user perceives: the
 * cards, found by their headings. On a phone the same cards stack in one column, in reading order.
 *
 * What it pins, page by page (the feature docs say why):
 * - Home: the two columns end within a card's height of each other (Spending by category moved
 *   under Accounts, with this month against last drawn in it);
 * - Bills & income: *Paid so far* heads the right column, and the columns end together
 *   (Not due this month moved under Coming in);
 * - Debt plan: Your debts, in order spans both columns, under the chart and the side cards;
 * - Goals: an odd last goal spans the row, so no half-row is left empty;
 * - Settings: each column is its own stack, so no hole opens beside a tall card.
 */
const DEMO_NOW = new Date('2026-08-20T12:00:00Z');
const WIDTHS = [
  { width: 1440, height: 900 },
  { width: 1280, height: 800 },
];
/** Two columns "end together" when their bottoms are closer than this: well under one card. */
const EVEN = 260;

type Box = { x: number; y: number; width: number; height: number };

const region = (page: Page, name: string | RegExp) =>
  page.getByRole('region', { name, exact: typeof name === 'string' });

async function box(locator: Locator): Promise<Box> {
  await expect(locator).toBeVisible();
  const found = await locator.boundingBox();
  expect(found).not.toBeNull();
  return found!;
}

const bottom = (b: Box) => b.y + b.height;
const right = (b: Box) => b.x + b.width;
const phone = (page: Page) => (page.viewportSize()?.width ?? 0) < 768;

/** On a phone: one column, each card below the one before it. */
function stacked(...boxes: Box[]) {
  for (let i = 1; i < boxes.length; i++) {
    expect(Math.abs(boxes[i].x - boxes[0].x)).toBeLessThan(2);
    expect(boxes[i].y).toBeGreaterThanOrEqual(bottom(boxes[i - 1]));
  }
}

/** Runs `check` at each desktop width, or once at the phone's own size. */
async function atEachWidth(page: Page, url: string, check: (label: string) => Promise<void>) {
  if (phone(page)) {
    await page.goto(url);
    await check('phone');
    return;
  }
  for (const size of WIDTHS) {
    await page.setViewportSize(size);
    await page.goto(url);
    await check(String(size.width));
  }
}

test.describe('pages with two columns leave no empty track', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', today: '2026-08-20' });
    await page.clock.setFixedTime(DEMO_NOW);
  });

  test('Home: each band fills the width and its cards end together', async ({ page, ui }) => {
    await atEachWidth(page, '/home', async (label) => {
      const needs = await box(region(page, 'Needs you'));
      const goals = await box(region(page, 'Goals and debt'));
      const comingUp = await box(region(page, 'Coming up'));
      const envelopes = await box(region(page, 'Envelopes'));
      const spending = await box(region(page, 'Spending by category'));
      const accounts = await box(region(page, 'Accounts'));
      if (phone(page)) {
        stacked(needs, goals, comingUp, envelopes, spending, accounts);
      } else {
        // Needs you and Goals and debt share a band and end together.
        expect(Math.abs(goals.y - needs.y)).toBeLessThan(4);
        expect(Math.abs(bottom(goals) - bottom(needs))).toBeLessThan(4);
        // Every band reaches the same right edge: no empty track beside a short column.
        expect(Math.abs(right(goals) - right(comingUp))).toBeLessThan(2);
        expect(Math.abs(right(accounts) - right(comingUp))).toBeLessThan(2);
        expect(Math.abs(bottom(envelopes) - bottom(accounts))).toBeLessThan(4);
      }
      // The bars are drawn; the words above them carry the figures.
      await expect(region(page, 'Spending by category')).toContainText(
        'July 2026: $1,943.10 in all',
      );
      await expect(page.getByTestId('spending-versus')).toBeVisible();
      await ui.shot(`layout-home-${label}`);
    });
    ui.noErrors();
  });

  test('Bills: Paid so far heads the right column', async ({ page, ui }) => {
    await atEachWidth(page, '/bills', async (label) => {
      const due = await box(region(page, 'Still to pay'));
      const chart = region(page, 'Paid so far');
      const drawn = await box(chart);
      await expect(chart.getByRole('img')).toHaveAccessibleName(
        '4 of 8 bills paid in August 2026. $608.00 still to pay.',
      );
      const comingIn = await box(region(page, 'Coming in'));
      const notDue = await box(region(page, 'Not due this month'));
      if (phone(page)) {
        stacked(due, drawn, comingIn, notDue);
      } else {
        expect(drawn.x).toBeGreaterThan(right(due));
        expect(Math.abs(drawn.y - due.y)).toBeLessThan(4);
        expect(notDue.x).toBe(drawn.x);
        expect(Math.abs(bottom(due) - bottom(notDue))).toBeLessThan(EVEN);
      }
      await ui.shot(`layout-bills-${label}`);
    });
    expect(await ui.a11y('bills with Paid so far')).toBe(0);
    ui.noErrors();
  });

  test('Debt plan: the debts list spans both columns', async ({ page, ui }) => {
    await atEachWidth(page, '/debt-plan', async (label) => {
      const chart = await box(region(page, /Balance to zero/));
      const list = await box(region(page, 'Your debts, in order'));
      const interest = await box(region(page, 'Interest'));
      if (phone(page)) {
        stacked(chart, list, interest);
      } else {
        expect(interest.x).toBeGreaterThan(right(chart));
        expect(list.x).toBe(chart.x);
        expect(Math.abs(right(list) - right(interest))).toBeLessThan(2);
        expect(list.y).toBeGreaterThan(bottom(interest));
      }
      await ui.shot(`layout-debt-plan-${label}`);
    });
    ui.noErrors();
  });

  test('Goals: an odd last goal spans the row', async ({ page, ui }) => {
    await atEachWidth(page, '/goals', async (label) => {
      const card = (name: string) =>
        page.getByRole('listitem').filter({ has: page.getByRole('link', { name }) });
      const laptop = await box(card('New laptop'));
      const japan = await box(card('Japan'));
      const fund = await box(card('Emergency fund'));
      if (phone(page)) {
        stacked(laptop, japan, fund);
      } else {
        expect(fund.x).toBe(laptop.x);
        expect(Math.abs(right(fund) - right(japan))).toBeLessThan(2);
      }
      await ui.shot(`layout-goals-${label}`);
    });
    ui.noErrors();
  });

  test('Settings: no hole opens beside a tall card', async ({ page, ui }) => {
    await atEachWidth(page, '/preferences', async (label) => {
      const look = await box(region(page, 'Look and language'));
      const reminders = await box(region(page, 'Reminders and calendars'));
      const privacy = await box(region(page, 'Privacy and sign-in'));
      const about = await box(region(page, 'About'));
      if (phone(page)) {
        stacked(look, reminders, privacy, about);
      } else {
        expect(privacy.x).toBeGreaterThan(right(look));
        // Each card follows the one above it in its own column, a gap's width below it.
        expect(reminders.y - bottom(look)).toBeLessThan(48);
        expect(about.y - bottom(privacy)).toBeLessThan(48);
      }
      await ui.shot(`layout-settings-${label}`);
    });
    ui.noErrors();
  });
});
