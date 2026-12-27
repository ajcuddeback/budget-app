import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import { openOptionalFeatures } from '../../helpers/nav.js';

/**
 * Screens for add-your-bills-to-your-calendar (#153, ADR-0075): a member makes a private calendar
 * link in Preferences → Calendar feed, and the administrator's Calendar links switch in Admin. The link the
 * capture shows is the fixture's placeholder, never a real token.
 */

test('@doc a member makes a calendar link', async ({ page, doc }) => {
  doc.guide('add-your-bills-to-your-calendar');
  await mockApi(page, { session: 'owner' });

  await page.goto('/preferences/calendar');
  await expect(page.getByRole('heading', { name: 'Calendar feed', level: 1 })).toBeVisible();
  const card = page.getByRole('region', { name: 'Calendar link' });
  await expect(card.getByText('Anyone who has the link can see what it shows')).toBeVisible();
  const make = card.getByRole('button', { name: 'Make a calendar link' });
  await doc.capture(
    'none',
    'The Calendar link card on the Calendar feed page: who can read a link, the Include amounts tick box, and the Make a calendar link button.',
    { focus: card, highlight: make },
  );

  await make.click();
  const copy = card.getByRole('button', { name: 'Copy link' });
  await expect(copy).toBeVisible();
  await doc.capture(
    'made',
    'A new calendar link, shown once with a Copy link button and how to add it to Google, Apple, Outlook or an iPhone.',
    { focus: card, highlight: copy },
  );
});

test('@doc the administrator turns on calendar links', async ({ page, doc }) => {
  doc.guide('add-your-bills-to-your-calendar');
  await mockApi(page, { session: 'owner', adminSettings: { calendarFeedsEnabled: false } });

  await page.goto('/admin');
  await openOptionalFeatures(page);
  const section = page.locator('section[aria-labelledby="admin-calendar-feeds-heading"]');
  await expect(section).toBeVisible();
  await doc.capture(
    'admin-off',
    'The Calendar links part of Admin, switched off, saying what a link lets anyone who has it read.',
    { focus: section, highlight: section.getByRole('button', { name: 'Turn on calendar links' }) },
  );
});
