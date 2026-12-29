import { expect, test } from '../../helpers/doc-capture.js';
import { editRow, openLedger } from '../../helpers/ledger.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for the 0.7.0 guides file-new-rows-with-rules (#97) and turn-regular-charges-into-bills
 * (#98). Everything renders from the fixtures (`fixtures/rules.ts`, `fixtures/demo-data.ts`,
 * ADR-0013): three rules, the demo statement with two rows a rule files, and two steady charges.
 */

const OFX_FILE = {
  name: 'checking-august.qfx',
  mimeType: 'application/octet-stream',
  buffer: Buffer.from('OFXHEADER:100\n<OFX></OFX>\n'),
};

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
});

test('@doc rules: the list, a new rule, and applying one to past rows', async ({ page, doc }) => {
  doc.guide('file-new-rows-with-rules');
  await mockApi(page, { session: 'owner', rules: 'demo' });

  await page.goto('/categories');
  const link = page.getByRole('link', { name: 'Manage rules' });
  await link.scrollIntoViewIfNeeded();
  await doc.capture(
    'categories-link',
    'The Rules box at the foot of the Categories page, with its Manage rules button circled.',
    { highlight: link, step: 1 },
  );

  await link.click();
  await expect(page.getByRole('heading', { name: 'Rules', level: 1 })).toBeVisible();
  await doc.capture(
    'list',
    'The Rules page: Payee contains GREENFIELD files under Groceries and renames it to Greenfield Market; Payee starts with METRO POWER files under Utilities, only in Everyday Checking; Payee is exactly SQ *BLUE BOTTLE files under Eating Out, for amounts up to $20.00. Each has Edit and More actions, and says what it matched in the last 90 days.',
    { fullPage: true },
  );

  await page.getByRole('button', { name: 'Add a rule' }).click();
  const dialog = page.getByRole('dialog', { name: 'Add a rule' });
  await dialog.getByLabel('Payee is exactly').check();
  await dialog.getByLabel('Payee text').fill('CITY TRANSIT');
  await dialog.getByLabel('File under').selectOption({ label: 'Transport' });
  await dialog.getByLabel('Rename the payee to').fill('City Transit');
  await doc.capture(
    'form',
    'The Add a rule window: Payee is exactly chosen, CITY TRANSIT as the payee text, File under Transport, and Rename the payee to City Transit, with Only in this account and the amount range left empty.',
    { focus: dialog },
  );
  await dialog.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByText("Rule added. It's tried first.")).toBeVisible();

  const greenfield = page.locator('.rule').filter({ hasText: 'GREENFIELD' });
  await greenfield.locator('summary').filter({ hasText: 'More actions for' }).click();
  await greenfield.getByRole('button', { name: 'Apply to past rows' }).click();
  const apply = page.getByRole('dialog', { name: 'Apply to past rows?' });
  await expect(apply.getByText('GREENFIELD #22')).toBeVisible();
  await doc.capture(
    'apply',
    'The Apply to past rows? window: 3 rows still need a category and match this rule, listed with their dates, payees and amounts, and a note that rows you already filed are never changed.',
    { focus: apply },
  );

  await apply.getByRole('button', { name: 'File them' }).click();
  const done = page.getByRole('status').filter({ hasText: 'Past rows filed: 3.' });
  await expect(done).toBeVisible();
  await doc.capture('applied', 'Past rows filed: 3., with an Undo button beside it.', {
    highlight: done.getByRole('button', { name: 'Undo' }),
  });
});

test('@doc rules: create one from a transaction', async ({ page, doc }) => {
  doc.guide('file-new-rows-with-rules');
  await mockApi(page, { session: 'owner', rules: 'demo' });

  await openLedger(page);
  const edit = await editRow(page, /^Greenfield Market, minus \$92\.15/);
  const create = edit.getByRole('button', { name: 'Create a rule' });
  await create.scrollIntoViewIfNeeded();
  await doc.capture(
    'from-transaction',
    'Editing the Greenfield Market transaction, with the Create a rule button circled beside Save and Cancel.',
    { highlight: create },
  );

  await create.click();
  const form = page.getByRole('dialog', { name: 'Add a rule' });
  await expect(form.getByLabel('Payee text')).toHaveValue('Greenfield Market');
  await doc.capture(
    'from-transaction-form',
    "The Add a rule window filled in from the transaction: Payee is exactly Greenfield Market. This row has no category, so File under says Don't change the category.",
    { focus: form },
  );
});

test('@doc rules: what they do in an import', async ({ page, doc }) => {
  doc.guide('file-new-rows-with-rules');
  await mockApi(page, { session: 'owner', rules: 'demo' });

  await page.goto('/import');
  await page.getByLabel('Account').selectOption({ label: 'Everyday Checking •4417' });
  await page.getByLabel('Statement file').setInputFiles(OFX_FILE);
  await page.getByRole('button', { name: 'Preview the import' }).click();
  const ruled = page.getByTestId('import-rules');
  await expect(ruled).toBeVisible();
  await doc.capture(
    'import',
    'Filed by your rules in the import preview: Greenfield Market on Aug 21, 2026 goes to Groceries, renamed Greenfield Market, and Metro Power on Aug 27, 2026 goes to Utilities, each with a ticked box to keep it.',
    { focus: ruled },
  );
});

test('@doc looks like a bill', async ({ page, doc }) => {
  doc.guide('turn-regular-charges-into-bills');
  await mockApi(page, { session: 'owner', rules: 'demo' });

  await page.goto('/bills');
  const card = page.getByRole('region', { name: 'Looks like a bill' });
  await expect(card.getByText('STREAMFLIX.COM')).toBeVisible();
  await card.scrollIntoViewIfNeeded();
  await doc.capture(
    'card',
    'Looks like a bill on Budget: STREAMFLIX.COM, $15.49 monthly, next about Sep 3, 2026, seen 4 times in Everyday Checking; and PEAK FITNESS, $9.50 every two weeks, next about Aug 28, 2026, seen 5 times. Each has Add it, Already have it and Not a bill.',
    { focus: card },
  );

  await card.getByRole('button', { name: 'Add it' }).first().click();
  const form = page.getByRole('dialog', { name: 'Add a bill' });
  await expect(form.getByLabel('Name', { exact: true })).toHaveValue('STREAMFLIX.COM');
  await doc.capture(
    'add',
    'The Add a bill window filled in from the charge: STREAMFLIX.COM, 15.49, every month on day 3.',
    { focus: form },
  );
  await form.getByRole('button', { name: 'Cancel' }).click();

  await card.getByRole('button', { name: 'Already have it' }).first().click();
  const picker = card.getByLabel('Which bill is it?');
  await doc.capture(
    'have',
    'Already have it opened under STREAMFLIX.COM: a list of your bills to choose from, with Link it and Cancel.',
    { highlight: picker },
  );
  await card.getByRole('button', { name: 'Cancel' }).click();

  await card.getByRole('button', { name: 'Not a bill' }).first().click();
  const gone = card.getByRole('status');
  await expect(gone).toContainText("won't be suggested again");
  await doc.capture(
    'not-a-bill',
    "STREAMFLIX.COM won't be suggested again., with an Undo button beside it, above the remaining suggestion.",
    { focus: card },
  );
});

test('@doc rules: every kind in one place, changed and taken back', async ({ page, doc }) => {
  doc.guide('see-and-change-your-rules');
  await mockApi(page, { session: 'owner', rules: 'demo', billMatches: 'demo' });

  await page.goto('/home');
  const entry = page.getByRole('complementary').getByRole('link', { name: 'Rules' });
  await expect(entry).toBeVisible();
  await doc.capture(
    'menu',
    'The menu on the left, with Rules circled under Every week, after Check-in and Needs you.',
    { highlight: entry, step: 1 },
  );

  await entry.click();
  await expect(page.getByRole('heading', { name: 'Rules', level: 1 })).toBeVisible();
  await doc.capture(
    'page',
    'The Rules page in three sections. Give it a category: three rules, each with Edit and More actions, the first matched 4 rows in 90 days. It pays a bill: METRO MOBILE pays Phone, $110.00 to $130.00, and METRO AUTO FIN pays Car loan and can pay it down. Bank rows: PAYMENT THANK YOU, paid from an account Budget Owl doesn’t track.',
    { fullPage: true },
  );

  const bills = page.getByRole('region', { name: 'It pays a bill' });
  const phone = bills.locator('.rule').filter({ hasText: 'METRO MOBILE' });
  await phone.getByRole('button', { name: 'Edit' }).click();
  const dialog = page.getByRole('dialog', { name: 'How it shows on your statement' });
  await doc.capture(
    'bill-edit',
    'The How it shows on your statement window for the Phone bill: Payee contains chosen, METRO MOBILE as the payee text, and Any account.',
    { focus: dialog },
  );
  await dialog.getByRole('button', { name: 'Cancel' }).click();

  const bank = page.getByRole('region', { name: 'Bank rows' });
  await bank.getByRole('button', { name: 'Ask again' }).click();
  const ask = page.getByRole('dialog', { name: 'Ask about this row again?' });
  await doc.capture(
    'ask-again',
    'The Ask about this row again? window, saying Budget Owl tries to match the row again and asks in Needs you if it can’t, with Ask again and Cancel.',
    { focus: ask },
  );
});
