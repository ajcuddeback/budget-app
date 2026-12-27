import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  buttonNamed,
  fakeAuth,
  settle,
  type,
} from '../../../testing/helpers';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { Goal, ProjectionReason } from '../data/goal.models';
import { GoalsService } from '../data/goals.service';
import { GoalsPage } from './goals.page';

/** The designs' Japan goal, looked at from August 2026. */
const JAPAN: Goal = {
  id: 'gol-0001',
  name: 'Japan',
  currency: 'GBP',
  targetAmount: '3500.0000',
  targetMonth: '2027-11',
  startingAmount: '0.0000',
  saved: '890.0000',
  remaining: '2610.0000',
  reached: false,
  overdue: false,
  accountId: null,
  thisPeriod: {
    period: '2026-08',
    planned: '110.0000',
    recorded: '0.0000',
    stillToCome: '110.0000',
  },
  monthlyContribution: '110.0000',
  projection: {
    projectedMonth: '2028-07',
    projectedReason: null,
    requiredMonthly: '163.13',
    requiredReason: null,
  },
  archived: false,
  createdAt: '2026-01-05T09:00:00Z',
  updatedAt: '2026-08-01T09:00:00Z',
  version: 4,
};

const FUND: Goal = {
  ...JAPAN,
  id: 'gol-0002',
  name: 'Emergency fund',
  targetMonth: null,
  targetAmount: '6000.0000',
  saved: '2340.0000',
  remaining: '3660.0000',
  monthlyContribution: '200.0000',
  projection: {
    projectedMonth: '2028-03',
    projectedReason: null,
    requiredMonthly: null,
    requiredReason: 'no-target-month',
  },
};

const ACCOUNTS = [
  { id: 'acc-ef', name: 'Emergency Fund', currency: 'GBP', archived: false },
  { id: 'acc-checking', name: 'Everyday Checking', currency: 'GBP', archived: false },
] as unknown as Account[];

const REASONS: readonly ProjectionReason[] = [
  'no-contribution',
  'beyond-horizon',
  'reached',
  'no-target-month',
  'target-month-passed',
  'not-reachable-by-target-month',
];

describe('GoalsPage', () => {
  const goalsService = {
    list: vi.fn(),
    create: vi.fn(),
    previewDraft: vi.fn(),
    contribute: vi.fn(),
    archive: vi.fn(),
  };
  const accountsService = { list: vi.fn() };

  async function render(
    options: { goals?: readonly Goal[]; role?: HouseholdRole; failWith?: number } = {},
  ): Promise<ComponentFixture<GoalsPage>> {
    for (const fn of [...Object.values(goalsService), accountsService.list]) {
      fn.mockReset();
    }
    const goals = options.goals ?? [JAPAN, FUND];
    goalsService.list.mockReturnValue(
      options.failWith
        ? throwError(() => new HttpErrorResponse({ status: options.failWith }))
        : of({
            content: [...goals],
            page: 0,
            size: 200,
            totalElements: goals.length,
            totalPages: 1,
          }),
    );
    accountsService.list.mockReturnValue(
      of({ content: ACCOUNTS, page: 0, size: 200, totalElements: ACCOUNTS.length, totalPages: 1 }),
    );

    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: fakeAuth({
            ...OWNER,
            household: { ...OWNER_MEMBERSHIP, baseCurrency: 'GBP', role: options.role ?? 'OWNER' },
          }),
        },
        { provide: GoalsService, useValue: goalsService },
        { provide: AccountsService, useValue: accountsService },
      ],
    });
    await TestBed.inject(I18nService).use('en-GB');
    const fixture = TestBed.createComponent(GoalsPage);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<GoalsPage>): HTMLElement =>
    fixture.nativeElement as HTMLElement;
  const text = (fixture: ComponentFixture<GoalsPage>): string => root(fixture).textContent ?? '';
  const fills = (fixture: ComponentFixture<GoalsPage>): string[] =>
    [...root(fixture).querySelectorAll<HTMLElement>('.goal-bar-fill')].map(
      (bar) => bar.style.inlineSize,
    );
  const lines = (fixture: ComponentFixture<GoalsPage>): string[] =>
    [...root(fixture).querySelectorAll('.goal-line')].map((line) => line.textContent?.trim() ?? '');

  it('shows saved of target, the meta line and the status chip on each card', async () => {
    const fixture = await render({ goals: [JAPAN] });

    expect(text(fixture)).toContain('£890.00');
    expect(text(fixture)).toContain('of £3,500.00');
    expect(text(fixture)).toContain('Target November 2027 · not kept in an account');
    // July 2028 is 8 months after November 2027: a comparison of months, not of money.
    expect(root(fixture).querySelector('.goal-chip')?.textContent?.trim()).toBe(
      'Behind by 8 months',
    );
  });

  it('names the account a goal is kept in, and says No date for a goal without one', async () => {
    const fixture = await render({ goals: [{ ...FUND, accountId: 'acc-ef' }] });

    expect(text(fixture)).toContain('No date · kept in Emergency Fund');
    expect(root(fixture).querySelector('.goal-chip')).toBeNull();
  });

  it('says one fact a line, in the server’s figures', async () => {
    const fixture = await render({ goals: [JAPAN, FUND] });

    expect(lines(fixture)).toEqual([
      '£163.13 a month gets you there.',
      "You're setting aside £110.00.",
      'At £200.00 a month, about March 2028.',
    ]);
  });

  it('renders a sentence for every reason code and never a blank', async () => {
    for (const reason of REASONS) {
      const fixture = await render({
        goals: [
          {
            ...JAPAN,
            reached: reason === 'reached',
            overdue: reason === 'target-month-passed',
            projection: {
              projectedMonth: null,
              projectedReason: reason,
              requiredMonthly: null,
              requiredReason: reason,
            },
          },
        ],
      });
      const said = lines(fixture);
      expect(said.length, reason).toBeGreaterThan(0);
      expect(
        said.every((line) => line.length > 0 && !line.includes('goals.')),
        reason,
      ).toBe(true);
    }
  });

  it('fills the bar past 100%, states the real figure and offers Mark as done', async () => {
    const fixture = await render({
      goals: [{ ...JAPAN, saved: '4000.0000', remaining: '-500.0000', reached: true }],
    });

    expect(fills(fixture)).toEqual(['100%']);
    expect(text(fixture)).toContain('£4,000.00');
    expect(text(fixture)).toContain('You made it.');
    expect(root(fixture).querySelector('.goal-chip')?.textContent?.trim()).toBe('Reached');
    expect(buttonNamed(root(fixture), 'Mark as done')).toBeTruthy();
    expect(() => buttonNamed(root(fixture), 'Set money aside')).toThrow();
  });

  it('marks a reached goal as done by archiving it, after asking', async () => {
    const reached = { ...JAPAN, saved: '3500.0000', reached: true };
    const fixture = await render({ goals: [reached] });
    goalsService.archive.mockReturnValue(of({ ...reached, archived: true }));

    buttonNamed(root(fixture), 'Mark as done').click();
    await settle(fixture);
    expect(text(fixture)).toContain('Mark Japan as done?');
    expect(goalsService.archive).not.toHaveBeenCalled();
    buttonNamed(root(fixture).querySelector('dialog') as HTMLElement, 'Mark as done').click();
    await settle(fixture);

    expect(goalsService.archive).toHaveBeenCalledWith('gol-0001');
    expect(text(fixture)).toContain('Marked as done.');
  });

  it('renders a negative figure as negative, with an empty bar', async () => {
    const fixture = await render({ goals: [{ ...JAPAN, saved: '-120.0000' }] });

    expect(fills(fixture)).toEqual(['0%']);
    expect(text(fixture)).toContain('-£120.00');
    expect(root(fixture).querySelector('.goal-saved.is-negative')).not.toBeNull();
  });

  it('keeps the bar out of the accessibility tree; the figure is its equivalent', async () => {
    const fixture = await render({ goals: [JAPAN] });

    expect(root(fixture).querySelector('.goal-bar')?.getAttribute('aria-hidden')).toBe('true');
    expect(root(fixture).querySelector('meter')).toBeNull();
  });

  it('opens the goal’s page from its name', async () => {
    const fixture = await render({ goals: [JAPAN] });

    const link = root(fixture).querySelector<HTMLAnchorElement>('[role="heading"] a');
    expect(link?.textContent?.trim()).toBe('Japan');
    expect(link?.getAttribute('href')).toBe('/goals/gol-0001');
  });

  it('says once that setting money aside moves it, and that goals come off what’s left', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('Setting money aside moves it.');
    expect(text(fixture)).toContain(
      "It records a transfer into the goal's account. Undo removes only that.",
    );
    expect(text(fixture)).toContain('comes off what');
  });

  it('offers New goal on an empty page, and never a $0 of $0 bar', async () => {
    const fixture = await render({ goals: [] });

    expect(text(fixture)).toContain('Nothing saved up for yet');
    expect(text(fixture)).toContain('A trip, a laptop, a rainy-day fund.');
    expect(buttonNamed(root(fixture), 'New goal')).toBeTruthy();
    expect(root(fixture).querySelector('.goal-bar')).toBeNull();
    expect(text(fixture)).not.toContain('Setting money aside moves it.');
  });

  it('says the page could not load, and offers Retry', async () => {
    goalsService.list.mockReset();
    const fixture = await render({ failWith: 500 });

    expect(buttonNamed(root(fixture), 'Try again')).toBeTruthy();
    expect(root(fixture).querySelector('.goal-card')).toBeNull();
  });

  it('gives a VIEWER every figure and not one control', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(text(fixture)).toContain('£890.00');
    expect(text(fixture)).toContain('£2,340.00');
    expect(root(fixture).querySelectorAll('.goal-card button')).toHaveLength(0);
    expect(text(fixture)).not.toContain('New goal');
  });

  it('groups by currency only when there is more than one, and totals nothing', async () => {
    const single = await render();
    expect(text(single)).not.toContain('Goals in');

    const fixture = await render({ goals: [JAPAN, { ...FUND, currency: 'EUR' }] });
    expect(text(fixture)).toContain('Goals in GBP');
    expect(text(fixture)).toContain('Goals in EUR');
    expect(text(fixture)).not.toMatch(/total saved/i);
  });

  it('keeps finished goals behind a toggle that counts them, in their own section', async () => {
    const fixture = await render({
      goals: [JAPAN, { ...FUND, archived: true }, { ...FUND, id: 'gol-9', archived: true }],
    });

    expect(text(fixture)).not.toContain('Emergency fund');
    buttonNamed(root(fixture), 'Show 2 finished goals').click();
    await settle(fixture);
    const finished = root(fixture).querySelector('#goals-archived');
    expect(finished?.textContent).toContain('Finished goals');
    expect(finished?.textContent).toContain('Emergency fund');
    expect(finished?.querySelectorAll('button')).toHaveLength(0);
  });

  it('says Show 1 finished goal for one', async () => {
    const fixture = await render({ goals: [JAPAN, { ...FUND, archived: true }] });

    expect(buttonNamed(root(fixture), 'Show 1 finished goal')).toBeTruthy();
  });

  it('sets money aside from a card with the goal page’s own body, then reads again', async () => {
    const fixture = await render({ goals: [{ ...FUND, accountId: 'acc-ef' }] });
    goalsService.contribute.mockReturnValue(of({}));

    buttonNamed(root(fixture), 'Set money aside').click();
    await settle(fixture);
    const dialog = root(fixture).querySelector('dialog') as HTMLElement;
    expect(dialog.textContent).toContain('Set money aside for Emergency fund');
    type(dialog, '#contribution-amount', '50');
    const from = dialog.querySelector<HTMLSelectElement>('#contribution-from');
    if (from) {
      from.value = 'acc-checking';
      from.dispatchEvent(new Event('change', { bubbles: true }));
    }
    dialog.querySelector<HTMLFormElement>('form')?.requestSubmit();
    await settle(fixture);

    // CLAUDE.md #13: "From" records the transfer into the goal's account on the server.
    expect(goalsService.contribute).toHaveBeenCalledWith('gol-0002', {
      amount: '50',
      date: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/) as unknown as string,
      fromAccountId: 'acc-checking',
    });
    expect(goalsService.list).toHaveBeenCalledTimes(2);
    expect(text(fixture)).toContain('Money set aside.');
  });

  it('takes some out from a card as a negative amount', async () => {
    const fixture = await render({ goals: [JAPAN] });
    goalsService.contribute.mockReturnValue(of({}));

    buttonNamed(root(fixture), 'Take some out').click();
    await settle(fixture);
    const dialog = root(fixture).querySelector('dialog') as HTMLElement;
    expect(dialog.textContent).toContain('Take money out of Japan');
    type(dialog, '#contribution-amount', '20');
    dialog.querySelector<HTMLFormElement>('form')?.requestSubmit();
    await settle(fixture);

    expect(goalsService.contribute).toHaveBeenCalledWith(
      'gol-0001',
      expect.objectContaining({ amount: '-20' }),
    );
    expect(text(fixture)).toContain('Money taken out.');
  });

  it('drops a preview answer that arrives after a newer question', async () => {
    const fixture = await render();
    const slow = new Subject<unknown>();
    const quick = new Subject<unknown>();
    goalsService.previewDraft.mockReturnValueOnce(slow).mockReturnValueOnce(quick);

    buttonNamed(root(fixture), 'New goal').click();
    await settle(fixture);
    type(root(fixture), '#goal-target', '3500');
    await new Promise((resolve) => setTimeout(resolve, 400));
    type(root(fixture), '#goal-monthly', '110');
    await new Promise((resolve) => setTimeout(resolve, 400));

    quick.next({
      ...JAPAN,
      projection: { ...JAPAN.projection, projectedMonth: '2029-01', requiredMonthly: null },
    });
    quick.complete();
    slow.next({ ...JAPAN, projection: { ...JAPAN.projection, projectedMonth: '2031-05' } });
    slow.complete();
    await settle(fixture);

    const status = root(fixture).querySelector('dialog [role="status"]')?.textContent ?? '';
    expect(status).toContain('January 2029');
    expect(status).not.toContain('May 2031');
  });

  it('never blocks saving when the preview fails', async () => {
    const fixture = await render();
    goalsService.previewDraft.mockReturnValue(of('not a projection'));
    goalsService.create.mockReturnValue(of(JAPAN));

    buttonNamed(root(fixture), 'New goal').click();
    await settle(fixture);
    type(root(fixture), '#goal-name', 'Japan');
    type(root(fixture), '#goal-target', '3500');
    await new Promise((resolve) => setTimeout(resolve, 400));
    await settle(fixture);
    expect(text(fixture)).toContain('The figures could not be worked out just now');

    root(fixture).querySelector<HTMLFormElement>('dialog form')?.requestSubmit();
    await settle(fixture);

    expect(goalsService.create).toHaveBeenCalledWith({ name: 'Japan', targetAmount: '3500' });
  });
});
