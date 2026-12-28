import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import { detailPanel, formDialog } from '../../helpers/ledger.js';
import type { Page } from '@playwright/test';

/**
 * Screens for set-up-an-envelope and log-spend-in-an-envelope, on Budget's *This month*: the
 * envelopes are jars on cards, and a card opens the envelope's log in the shared sheet.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  // "This month" is the month the fixtures describe.
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  await mockApi(page, { session: 'owner' });
});

/** An envelope's card, a button named by what it says: "Groceries, $116.70 left, …". */
const jar = (page: Page, name: string) =>
  page.getByRole('button', { name: new RegExp(`^${name}, `) });

test('@doc the envelopes screen, and setting one up', async ({ page, doc }) => {
  doc.guide('set-up-an-envelope');

  await page.goto('/budget');
  await expect(page.getByRole('heading', { name: 'Budget', level: 1 })).toBeVisible();
  await doc.capture(
    'list',
    'Budget for August 2026: Still free this month, then the envelopes as jars, each with what is left, and New envelope circled at the top.',
    { fullPage: true, highlight: page.getByRole('button', { name: 'New envelope' }), step: 2 },
  );

  await page.getByRole('button', { name: 'New envelope' }).click();
  const dialog = formDialog(page);
  await dialog.getByLabel('Name').fill('Birthdays');
  await dialog.getByLabel('Amount').fill('60');
  await doc.capture('form', 'The Add an envelope window with a name, the month and an amount filled in.', {
    step: 3,
  });
});

test('@doc an envelope that repeats every month', async ({ page, doc }) => {
  doc.guide('set-up-an-envelope');

  await page.goto('/budget');
  await jar(page, 'Groceries').click();
  const sheet = detailPanel(page);
  await expect(sheet.getByText('Repeats every month')).toBeVisible();
  await doc.capture(
    'repeating',
    'The Groceries envelope open beside the jars: Repeats every month, with Log spend, Edit, Stop repeating, Archive and Delete under it, and the Every month chip on its jar.',
    { highlight: sheet.getByText('Repeats every month') },
  );

  await sheet.getByRole('button', { name: 'Edit', exact: true }).first().click();
  const later = formDialog(page).getByLabel('This month and later');
  await later.check();
  const months = formDialog(page).getByRole('group', { name: 'Change which months?' });
  await months.scrollIntoViewIfNeeded();
  await doc.capture(
    'change-which-months',
    'Editing Groceries: Change which months? with This month only and This month and later, the second chosen.',
    { highlight: months },
  );
  await formDialog(page).getByRole('button', { name: 'Cancel' }).click();

  await sheet.getByRole('button', { name: 'Stop repeating' }).click();
  await expect(formDialog(page)).toContainText('First month without it');
  await doc.capture(
    'stop-repeating',
    'The Stop repeating Groceries? window, with First month without it set to September 2026.',
  );
});

test('@doc logging spend and reading the log', async ({ page, doc }) => {
  doc.guide('log-spend-in-an-envelope');

  await page.goto('/budget');
  await jar(page, 'Groceries').click();
  const sheet = detailPanel(page);
  const log = sheet.getByRole('button', { name: 'Log spend' });
  await expect(log).toBeVisible();
  await doc.capture(
    'envelope',
    'The Groceries envelope open beside the jars: $116.70 left, Spent $283.30 of $400.00, and the Log spend button circled.',
    { highlight: log, step: 2 },
  );

  await log.click();
  const dialog = formDialog(page);
  await dialog.getByLabel('Amount').fill('18.40');
  await doc.capture('quick-add', 'The Log spend window with 18.40 typed into Amount and everything else empty.', {
    step: 3,
  });
  await dialog.getByLabel('Paid with').selectOption({ label: 'Everyday Checking' });
  await doc.capture(
    'paid-with',
    'The Paid with list under Amount, set to Everyday Checking, with Not from an account as the other choice.',
    { highlight: dialog.getByLabel('Paid with'), step: 4 },
  );
  await dialog.getByRole('button', { name: 'Cancel' }).click();

  await doc.capture(
    'log',
    'The Groceries envelope open: its buttons, then three entries, each marked either Typed or From a transaction, two of them Paid from Everyday Checking.',
    { focus: sheet },
  );
});

test('@doc an overspent envelope', async ({ page, doc }) => {
  doc.guide('log-spend-in-an-envelope');

  await page.goto('/budget');
  const overspent = jar(page, 'Eating Out');
  await expect(overspent).toContainText('Over by $11.20');
  await doc.capture(
    'overspent',
    'The Eating Out jar: Over by $11.20, Spent $41.20 of $30.00, its jar marked as over.',
    { focus: overspent },
  );
});
