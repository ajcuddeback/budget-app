import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { App } from './app';
import { AuthService } from './core/auth.service';
import { CurrentUser } from './core/auth.models';

const OWNER: CurrentUser = {
  id: 'u1',
  email: 'alex@example.test',
  displayName: 'Alex',
  instanceAdmin: true,
  household: {
    householdId: 'h1',
    name: 'Rivera Household',
    baseCurrency: 'USD',
    role: 'OWNER',
    membershipId: 'm1',
    displayCurrency: null,
    locale: null,
  },
};

describe('App', () => {
  beforeEach(async () => {
    localStorage.clear();
    document.documentElement.removeAttribute('data-theme');
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
  });

  it('creates the app', () => {
    const fixture = TestBed.createComponent(App);
    expect(fixture.componentInstance).toBeTruthy();
  });

  it('names the product in the header', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('.brand')?.textContent).toContain('Budget Owl');
  });

  it('follows the device until a look is chosen, then stamps it for the tokens', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    expect(document.documentElement.hasAttribute('data-theme')).toBe(false);

    fixture.nativeElement.querySelector('button').click();
    await fixture.whenStable();

    expect(['light', 'dark']).toContain(document.documentElement.getAttribute('data-theme'));
  });

  it('toggles between light and dark', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    fixture.nativeElement.querySelector('button').click();
    await fixture.whenStable();
    const before = document.documentElement.getAttribute('data-theme');

    fixture.nativeElement.querySelector('button').click();
    await fixture.whenStable();

    expect(document.documentElement.getAttribute('data-theme')).not.toBe(before);
  });

  it('offers the operator screen to nobody but the instance administrator', async () => {
    const auth = TestBed.inject(AuthService);
    // Signed in, an OWNER of the household, and not the administrator: the two are different
    // axes (ADR-0029), and this is the one the operator menu follows.
    (auth as unknown as { current: { set(user: CurrentUser): void } }).current.set({
      ...OWNER,
      instanceAdmin: false,
    });

    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();

    const links = Array.from<HTMLAnchorElement>(
      fixture.nativeElement.querySelectorAll('nav a'),
    ).map((link) => link.textContent?.trim());
    expect(links).not.toContain('Admin');
    expect(fixture.nativeElement.querySelector('a[href="/admin"]')).toBeNull();
    // Hidden, not shown-and-refused: a menu that always refuses teaches people to ignore
    // refusals (admin-console.md). The API refuses it regardless.
    expect(links).toContain('Household');
  });

  describe('More (#91)', () => {
    async function signedIn() {
      const auth = TestBed.inject(AuthService);
      (auth as unknown as { current: { set(user: CurrentUser): void } }).current.set(OWNER);
      const fixture = TestBed.createComponent(App);
      await fixture.whenStable();
      const more = fixture.nativeElement.querySelector('nav details') as HTMLDetailsElement;
      return { fixture, more, summary: more.querySelector('summary') as HTMLElement };
    }

    it('starts shut, so the bar is one row', async () => {
      const { more } = await signedIn();

      expect(more.open).toBe(false);
    });

    it('shuts on Escape and gives focus back to More', async () => {
      const { more, summary } = await signedIn();
      more.open = true;
      more
        .querySelector('a')!
        .dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));

      expect(more.open).toBe(false);
      expect(document.activeElement).toBe(summary);
    });

    it('shuts on a click outside it and stays open on a click inside it', async () => {
      const { fixture, more } = await signedIn();
      more.open = true;

      more.querySelector('ul')!.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      expect(more.open).toBe(true);

      (fixture.nativeElement as HTMLElement)
        .querySelector('main')!
        .dispatchEvent(new MouseEvent('click', { bubbles: true }));
      expect(more.open).toBe(false);
    });

    it('shuts after a navigation', async () => {
      const { fixture, more } = await signedIn();
      more.open = true;

      await TestBed.inject(Router).navigateByUrl('/');
      await fixture.whenStable();

      expect(more.open).toBe(false);
    });
  });

  it('offers no household navigation to someone who is signed out', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();

    expect(fixture.nativeElement.querySelector('nav')).toBeNull();
    expect(fixture.nativeElement.textContent).not.toContain('Sign out');
  });

  it('lists Banks only where bank connections are switched on or already used', async () => {
    const auth = TestBed.inject(AuthService);
    (auth as unknown as { current: { set(user: CurrentUser): void } }).current.set(OWNER);
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(App);
    const links = () =>
      Array.from<HTMLAnchorElement>(fixture.nativeElement.querySelectorAll('nav a')).map((link) =>
        link.textContent?.trim(),
      );
    const off = { configured: true, acknowledgementVersion: 1, enabled: false };

    // Switched off in Admin and never used: not listed. Admin still has the switch.
    fixture.detectChanges();
    http
      .expectOne('/api/bank-connections/status')
      .flush({ ...off, acknowledged: false, needsYou: 0 });
    await fixture.whenStable();
    expect(links()).not.toContain('Banks');
    expect(links()).toContain('Admin');

    // Opening More reads it again: a bank question waiting means it is in use.
    const more = fixture.nativeElement.querySelector('nav details') as HTMLDetailsElement;
    more.open = true;
    more.dispatchEvent(new Event('toggle'));
    http
      .expectOne('/api/bank-connections/status')
      .flush({ ...off, acknowledged: false, needsYou: 1 });
    await fixture.whenStable();
    expect(links()).toContain('Banks');
  });

  it('lists no Banks on a server without bank connections', async () => {
    const auth = TestBed.inject(AuthService);
    (auth as unknown as { current: { set(user: CurrentUser): void } }).current.set(OWNER);
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    TestBed.inject(HttpTestingController)
      .expectOne('/api/bank-connections/status')
      .flush(null, { status: 404, statusText: 'Not Found' });
    await fixture.whenStable();
    const links = Array.from<HTMLAnchorElement>(
      fixture.nativeElement.querySelectorAll('nav a'),
    ).map((link) => link.textContent?.trim());
    expect(links).not.toContain('Banks');
  });

  it('offers navigation and sign out once signed in, and signing out asks the server', async () => {
    const auth = TestBed.inject(AuthService);
    const logout = vi.spyOn(auth, 'logout').mockResolvedValue();
    // Reaching the private state through the public path a login takes.
    (auth as unknown as { current: { set(user: CurrentUser): void } }).current.set(OWNER);

    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    TestBed.inject(HttpTestingController)
      .expectOne('/api/bank-connections/status')
      .flush({ configured: true, acknowledged: false, acknowledgementVersion: 1, needsYou: 0 });
    await fixture.whenStable();

    const links = Array.from<HTMLAnchorElement>(
      fixture.nativeElement.querySelectorAll('nav a'),
    ).map((link) => link.textContent?.trim());
    // The phone's four tabs, then More in the phone's order (#91).
    expect(links).toEqual([
      'Home',
      'Transactions',
      'Budget',
      'Accounts',
      'Check-in',
      'Planner',
      'Debt plan',
      'Goals',
      'Assets',
      'Envelopes',
      'Categories',
      'Insights',
      'Household',
      'Devices',
      'Banks',
      'Preferences',
      'Admin',
      "What's new",
    ]);
    const more = fixture.nativeElement.querySelector('nav details') as HTMLDetailsElement;
    expect(more.querySelector('summary')?.textContent?.trim()).toBe('More');
    expect(Array.from(more.querySelectorAll('a')).map((a) => a.textContent?.trim())).toContain(
      'Planner',
    );

    const signOut = Array.from<HTMLButtonElement>(
      fixture.nativeElement.querySelectorAll('button'),
    ).find((button) => button.textContent?.includes('Sign out'));
    signOut?.click();
    expect(logout).toHaveBeenCalled();
  });
});
