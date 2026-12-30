import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { App } from './app';
import { AuthService } from './core/auth.service';
import { CurrentUser, HouseholdRole } from './core/auth.models';

@Component({ template: '' })
class Blank {}

function user(role: HouseholdRole, instanceAdmin = false): CurrentUser {
  return {
    id: 'u1',
    email: 'alex@example.test',
    displayName: 'Alex Rivera',
    instanceAdmin,
    household: {
      householdId: 'h1',
      name: 'Rivera Household',
      baseCurrency: 'USD',
      role,
      membershipId: 'm1',
      displayCurrency: null,
      locale: 'en-US',
    },
  };
}

interface Reads {
  needsYou?: number;
  enabled?: boolean;
  pairQuestions?: number;
  pairAsks?: number;
  pairWaiting?: number;
  billAsks?: number;
  cardExtras?: number;
  /** The server's summary; absent, it answers 404 as a server a release behind does. */
  summary?: Record<string, number>;
  weekStatus?: 'NOT_STARTED' | 'DRAFT' | 'COMPLETED';
  /** `GET /api/rules/summary`; absent, it answers 404 as a server a release behind does. */
  rules?: { listed: boolean; count: number };
}

/**
 * Answers the reads the shell makes for its badges, round by round: the summary first, then, on a
 * server without one, the bank and bill reads it adds up instead.
 */
async function answer(http: HttpTestingController, reads: Reads = {}): Promise<void> {
  for (let round = 0; round < 3; round++) {
    answerRound(http, reads);
    await new Promise((resolve) => setTimeout(resolve));
  }
}

function answerRound(http: HttpTestingController, reads: Reads): void {
  const many = (count = 0, make: (index: number) => object = (index) => ({ id: `${index}` })) =>
    Array.from({ length: count }, (_, index) => make(index));
  for (const one of http.match('/api/bank-connections/status')) {
    one.flush({
      configured: true,
      acknowledged: false,
      acknowledgementVersion: 1,
      needsYou: reads.needsYou ?? 0,
      enabled: reads.enabled ?? false,
    });
  }
  for (const one of http.match((request) => request.url === '/api/needs-you/summary')) {
    if (reads.summary) {
      one.flush(reads.summary);
    } else {
      one.flush({ code: 'request-rejected' }, { status: 404, statusText: 'Not Found' });
    }
  }
  // Kind 5, the bills kept by hand, from this month's bills and the accounts: none here.
  for (const one of http.match((request) => request.url === '/api/bills')) {
    one.flush({
      content: [],
      currency: 'USD',
      page: 0,
      size: 100,
      totalElements: 0,
      totalPages: 0,
    });
  }
  for (const one of http.match((request) => request.url === '/api/accounts')) {
    one.flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 0 });
  }
  for (const one of http.match('/api/bank-pairs')) {
    one.flush({
      paired: [],
      questions: many(reads.pairQuestions),
      waiting: [
        ...many(reads.pairAsks, () => ({ state: 'ASK' })),
        ...many(reads.pairWaiting, () => ({ state: 'WAITING' })),
      ],
    });
  }
  for (const one of http.match('/api/bill-matches')) {
    one.flush({
      asks: [],
      asksTotal: reads.billAsks ?? 0,
      marked: [],
      currency: 'USD',
      cardExtras: many(reads.cardExtras),
    });
  }
  for (const one of http.match('/api/rules/summary')) {
    if (reads.rules) {
      one.flush(reads.rules);
    } else {
      one.flush({ code: 'request-rejected' }, { status: 404, statusText: 'Not Found' });
    }
  }
  for (const one of http.match('/api/check-ins/current')) {
    one.flush({ status: reads.weekStatus ?? 'NOT_STARTED', weekEnd: '2026-08-23' });
  }
}

describe('App, the shell', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    localStorage.clear();
    document.documentElement.removeAttribute('data-theme');
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter([{ path: '**', component: Blank }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  async function signIn(
    who: CurrentUser,
    at = '/home',
    reads: Reads = {},
  ): Promise<ComponentFixture<App>> {
    const auth = TestBed.inject(AuthService);
    // Reaching the private state through the public path a login takes.
    (auth as unknown as { current: { set(user: CurrentUser): void } }).current.set(who);
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await go(fixture, at, reads);
    await answer(http, reads);
    await fixture.whenStable();
    return fixture;
  }

  async function go(fixture: ComponentFixture<App>, url: string, reads: Reads = {}): Promise<void> {
    await TestBed.inject(Router).navigateByUrl(url);
    await answer(http, reads);
    await fixture.whenStable();
  }

  const root = (fixture: ComponentFixture<App>) => fixture.nativeElement as HTMLElement;
  const texts = (elements: Iterable<Element>) =>
    Array.from(elements).map((element) => element.textContent?.replace(/\s+/g, ' ').trim());
  const sidebar = (fixture: ComponentFixture<App>) => root(fixture).querySelector('aside')!;
  const current = (fixture: ComponentFixture<App>, scope: Element) =>
    texts(scope.querySelectorAll('[aria-current="page"]'));

  describe('signed out', () => {
    it('shows the name and the look switch, and no places', async () => {
      const fixture = TestBed.createComponent(App);
      await fixture.whenStable();

      expect(root(fixture).querySelector('.brand')?.textContent).toContain('Nightjar Budget');
      expect(root(fixture).querySelector('nav')).toBeNull();
      expect(root(fixture).textContent).not.toContain('Sign out');
      http.expectNone('/api/bank-connections/status');
    });

    it('follows the device until a look is chosen, then the switch stamps and flips it', async () => {
      const fixture = TestBed.createComponent(App);
      await fixture.whenStable();
      expect(document.documentElement.hasAttribute('data-theme')).toBe(false);

      root(fixture).querySelector('button')!.click();
      await fixture.whenStable();
      const chosen = document.documentElement.getAttribute('data-theme');
      expect(['light', 'dark']).toContain(chosen);

      root(fixture).querySelector('button')!.click();
      await fixture.whenStable();
      expect(document.documentElement.getAttribute('data-theme')).not.toBe(chosen);
    });
  });

  it('lists the five places, then the two weekly ones, then Settings', async () => {
    const fixture = await signIn(user('OWNER'));

    const nav = sidebar(fixture).querySelector('nav')!;
    expect(texts(nav.querySelectorAll('ul')[0].querySelectorAll('a'))).toEqual([
      'Home',
      'Transactions',
      'Budget',
      'Accounts',
      'Plans',
    ]);
    expect(texts(nav.querySelectorAll('ul')[1].querySelectorAll('a > span:first-child'))).toEqual([
      'Check-in',
      'Needs you',
    ]);
    expect(nav.querySelector('a[href="/check-in"] .badge')?.textContent?.trim()).toBe('Sun');
    expect(texts(sidebar(fixture).querySelectorAll('.sidebar-foot a'))).toEqual(['Settings']);
    expect(current(fixture, sidebar(fixture))).toEqual(['Home']);
  });

  it('lists Rules after Needs you only where the server says it is useful (#196)', async () => {
    const without = await signIn(user('OWNER'), '/home', { rules: { listed: false, count: 0 } });
    expect(sidebar(without).querySelector('a[href="/rules"]')).toBeNull();
    without.destroy();

    const fixture = await signIn(user('OWNER'), '/rules', { rules: { listed: true, count: 2 } });
    const weekly = sidebar(fixture).querySelector('nav')!.querySelectorAll('ul')[1];
    expect(texts(weekly.querySelectorAll('a'))).toEqual(['Check-inSun', 'Needs you', 'Rules']);
    expect(current(fixture, sidebar(fixture))).toEqual(['Rules']);
    expect(root(fixture).querySelector('.app-bar-title')?.textContent?.trim()).toBe('Rules');
  });

  it.each([
    ['/bills', 'Budget', ['This month', 'Bills & income', 'Insights'], 'Bills & income'],
    ['/budget', 'Budget', ['This month', 'Bills & income', 'Insights'], 'This month'],
    ['/net-worth', 'Accounts', ['Accounts', 'Things you own', 'Net worth'], 'Net worth'],
    ['/planner', 'Plans', ['Goals', 'Debt plan', 'What if…'], 'What if…'],
    ['/household', 'Settings', ['Preferences', 'Household'], 'Household'],
  ])('at %s, %s is the place and its tabs are shown', async (url, place, tabs, tab) => {
    const fixture = await signIn(user('OWNER'), url);

    expect(current(fixture, sidebar(fixture))).toEqual([place]);
    const strip = root(fixture).querySelector('main nav')!;
    expect(strip.getAttribute('aria-label')).toBe(`${place} pages`);
    expect(texts(strip.querySelectorAll('a'))).toEqual(tabs);
    expect(current(fixture, strip)).toEqual([tab]);
  });

  it('shows no tabs on a page beneath a tab, such as a goal', async () => {
    const fixture = await signIn(user('OWNER'), '/goals/g1');

    expect(current(fixture, sidebar(fixture))).toEqual(['Plans']);
    expect(root(fixture).querySelector('main nav')).toBeNull();
  });

  it('offers Banks where bank connections are in use, and Admin to the administrator only', async () => {
    const member = await signIn(user('OWNER'), '/preferences', { enabled: true });
    expect(texts(root(member).querySelectorAll('main nav a'))).toEqual([
      'Preferences',
      'Household',
      'Banks',
    ]);
    member.destroy();

    const admin = await signIn(user('OWNER', true), '/preferences');
    expect(texts(root(admin).querySelectorAll('main nav a'))).toEqual([
      'Preferences',
      'Household',
      'Admin',
    ]);
  });

  describe('Needs you', () => {
    it('counts every card Needs you shows, and says so to a screen reader', async () => {
      const fixture = await signIn(user('OWNER'), '/home', {
        needsYou: 2,
        pairQuestions: 1,
        pairAsks: 1,
        pairWaiting: 3,
        billAsks: 2,
        cardExtras: 1,
      });

      // 2 "Same one?" + 1 pair question + 1 ask + 2 bill questions + 1 card extra. A card payment
      // still waiting for its other side is a label, not a question.
      const link = sidebar(fixture).querySelector<HTMLAnchorElement>('a[href="/needs-you"]')!;
      expect(link.getAttribute('aria-label')).toBe('Needs you, 7');
      expect(link.querySelector('.badge')?.textContent?.trim()).toBe('7');
      const inbox = root(fixture).querySelector('header a[href="/needs-you"]')!;
      expect(inbox.getAttribute('aria-label')).toBe('Needs you, 7');
    });

    it("reads the server's summary, kind by kind, where the server has one", async () => {
      const fixture = await signIn(user('OWNER'), '/home', {
        // The bank and bill reads would say 3; the summary is what the badge shows.
        needsYou: 3,
        summary: {
          billAsks: 1,
          cardExtraAsks: 0,
          cardPaymentAsks: 0,
          claimAsks: 0,
          heldAsks: 0,
          sameOne: 1,
          pairQuestions: 0,
          paidFromOutside: 0,
          billSuggestions: 2,
          uncategorised: 5,
          total: 5,
        },
      });

      const link = sidebar(fixture).querySelector<HTMLAnchorElement>('a[href="/needs-you"]')!;
      expect(link.getAttribute('aria-label')).toBe('Needs you, 5');
      expect(http.match('/api/bank-pairs')).toHaveLength(0);
    });

    it('shows no badge at zero, and a failed read counts as nothing', async () => {
      const auth = TestBed.inject(AuthService);
      (auth as unknown as { current: { set(user: CurrentUser): void } }).current.set(user('OWNER'));
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      await TestBed.inject(Router).navigateByUrl('/home');
      http
        .expectOne((request) => request.url === '/api/needs-you/summary')
        .flush(null, { status: 404, statusText: 'Not Found' });
      // The rest of the first round fails too: no status, and no bills for kind 5.
      for (const one of http.match((request) =>
        ['/api/bank-connections/status', '/api/bills', '/api/accounts'].includes(request.url),
      )) {
        // One read of kind 5's forkJoin failing cancels the others.
        if (!one.cancelled) {
          one.flush(null, { status: 500, statusText: 'Error' });
        }
      }
      await new Promise((resolve) => setTimeout(resolve));
      http.expectOne('/api/bank-pairs').flush(null, { status: 500, statusText: 'Error' });
      http.expectOne('/api/bill-matches').flush(null, { status: 404, statusText: 'Not Found' });
      await answer(http);
      await fixture.whenStable();

      const link = sidebar(fixture).querySelector('a[href="/needs-you"]')!;
      expect(link.getAttribute('aria-label')).toBe('Needs you');
      expect(link.querySelector('.badge')).toBeNull();
    });

    it('reads the count again when another place opens', async () => {
      const fixture = await signIn(user('OWNER'), '/home', { needsYou: 1 });

      await go(fixture, '/needs-you', { needsYou: 0 });

      expect(sidebar(fixture).querySelector('a[href="/needs-you"] .badge')).toBeNull();
      expect(current(fixture, sidebar(fixture))).toEqual(['Needs you']);
    });

    it('treats the old address as Needs you', async () => {
      const fixture = await signIn(user('OWNER'), '/bank-connections/questions');

      expect(current(fixture, sidebar(fixture))).toEqual(['Needs you']);
    });
  });

  it('hides the check-in day once the week is done', async () => {
    const fixture = await signIn(user('OWNER'), '/home', { weekStatus: 'COMPLETED' });

    expect(sidebar(fixture).querySelector('a[href="/check-in"] .badge')).toBeNull();
  });

  describe('the + button', () => {
    const plus = (fixture: ComponentFixture<App>) =>
      root(fixture).querySelector<HTMLAnchorElement>('a[aria-label="Add spending"]');

    it.each(['/home', '/transactions', '/budget', '/bills'])('is on %s', async (url) => {
      const fixture = await signIn(user('MEMBER'), url);

      expect(plus(fixture)?.getAttribute('href')).toBe('/transactions?do=add');
    });

    it.each(['/accounts', '/goals', '/preferences'])('is not on %s', async (url) => {
      const fixture = await signIn(user('MEMBER'), url);

      expect(plus(fixture)).toBeNull();
    });

    it('is never drawn for a viewer', async () => {
      const fixture = await signIn(user('VIEWER'), '/home');

      expect(plus(fixture)).toBeNull();
    });
  });

  describe('the member menu', () => {
    it('opens, shuts on Escape with focus back on its button, and signs out', async () => {
      const fixture = await signIn(user('OWNER'));
      const logout = vi.spyOn(TestBed.inject(AuthService), 'logout').mockResolvedValue();
      const button = sidebar(fixture).querySelector<HTMLButtonElement>('.member-button')!;
      expect(button.textContent).toContain('Alex Rivera');
      expect(button.textContent).toContain('Rivera Household');
      expect(button.querySelector('.initials')?.textContent?.trim()).toBe('AR');

      button.click();
      await fixture.whenStable();
      expect(button.getAttribute('aria-expanded')).toBe('true');
      expect(texts(sidebar(fixture).querySelectorAll('#member-menu li'))).toEqual([
        'Preferences',
        'Devices',
        'Sign out',
      ]);

      // The test DOM draws no sidebar below 64 rem, so it will not move focus; ask for it instead.
      const focus = vi.spyOn(button, 'focus');
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      await fixture.whenStable();
      expect(sidebar(fixture).querySelector('#member-menu')).toBeNull();
      expect(focus).toHaveBeenCalled();

      button.click();
      await fixture.whenStable();
      sidebar(fixture).querySelector<HTMLButtonElement>('#member-menu button')!.click();
      expect(logout).toHaveBeenCalled();
    });

    it('shuts on a click outside it and after a navigation', async () => {
      const fixture = await signIn(user('OWNER'));
      const button = sidebar(fixture).querySelector<HTMLButtonElement>('.member-button')!;

      button.click();
      await fixture.whenStable();
      root(fixture)
        .querySelector('main')!
        .dispatchEvent(new MouseEvent('click', { bubbles: true }));
      await fixture.whenStable();
      expect(sidebar(fixture).querySelector('#member-menu')).toBeNull();

      button.click();
      await fixture.whenStable();
      await go(fixture, '/transactions');
      expect(sidebar(fixture).querySelector('#member-menu')).toBeNull();
    });
  });

  it('names the current place in the app bar', async () => {
    const fixture = await signIn(user('OWNER'), '/insights');

    expect(root(fixture).querySelector('.app-bar-title')?.textContent?.trim()).toBe('Budget');
    expect(current(fixture, root(fixture).querySelector('.bottom-bar')!)).toEqual(['Budget']);
  });
});
