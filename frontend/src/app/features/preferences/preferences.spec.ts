import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { AuthService } from '../../core/auth.service';
import { ThemeService } from '../../core/theme.service';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  PASSPHRASE,
  apiError,
  buttonNamed,
  fakeAuth,
  FakeAuth,
  settle,
  type as typeInto,
} from '../../testing/helpers';
import { Device } from '../devices/data/device.models';
import { DevicesService } from '../devices/data/devices.service';
import { HouseholdService } from '../household/data/household.service';
import { ReleaseNotesService } from '../whats-new/data/release-notes.service';
import { PreferencesFormComponent } from './components/preferences-form.component';
import { PasswordService } from './data/password.service';
import { NotificationsService } from './data/notifications.service';
import { NotificationsPage } from './pages/notifications.page';
import { PreferencesPage } from './pages/preferences.page';

function choose(root: HTMLElement, id: string, value: string): void {
  const select = root.querySelector(id) as HTMLSelectElement;
  select.value = value;
  select.dispatchEvent(new Event('change'));
}

describe('PreferencesFormComponent', () => {
  async function render(displayCurrency: string | null, locale: string | null) {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(PreferencesFormComponent);
    fixture.componentRef.setInput('membership', { ...OWNER_MEMBERSHIP, displayCurrency, locale });
    fixture.componentRef.setInput('theme', 'system');
    await settle(fixture);
    return fixture;
  }

  it('starts from the saved preferences, with "follow" selected when there are none', async () => {
    const fixture = await render(null, null);
    const root = fixture.nativeElement as HTMLElement;

    expect((root.querySelector('#pref-currency') as HTMLSelectElement).value).toBe('');
    expect(
      (root.querySelector('#pref-currency') as HTMLSelectElement).options[0].textContent,
    ).toContain('Follow the household (USD)');
    expect((root.querySelector('#pref-locale') as HTMLSelectElement).value).toBe('');
    expect(root.textContent).toContain('Your household uses US Dollar.');
  });

  it('sends both fields as soon as one changes, with "follow" as null — a meaning, not a gap', async () => {
    const fixture = await render('EUR', 'de-DE');
    const saved = vi.fn();
    fixture.componentInstance.saved.subscribe(saved);
    const root = fixture.nativeElement as HTMLElement;

    choose(root, '#pref-currency', 'GBP');
    expect(saved).toHaveBeenLastCalledWith({ displayCurrency: 'GBP', locale: 'de-DE' });

    choose(root, '#pref-locale', '');
    expect(saved).toHaveBeenLastCalledWith({ displayCurrency: 'GBP', locale: null });

    choose(root, '#pref-currency', '');
    expect(saved).toHaveBeenLastCalledWith({ displayCurrency: null, locale: null });
  });

  it('keeps a saved locale that is not on the list, and shows locales by their own names', async () => {
    const fixture = await render(null, 'eo-001');
    const select = fixture.nativeElement.querySelector('#pref-locale') as HTMLSelectElement;

    expect(select.options[1].value).toBe('eo-001');
    expect(Array.from(select.options).some((o) => /Deutsch/.test(o.textContent ?? ''))).toBe(true);
  });

  it('keeps a choice made after the last one was sent, rather than snapping back to the saved one', async () => {
    const fixture = await render(null, null);
    const root = fixture.nativeElement as HTMLElement;

    choose(root, '#pref-currency', 'EUR');
    choose(root, '#pref-locale', 'de-DE');
    // The first save comes back with only the currency.
    fixture.componentRef.setInput('membership', { ...OWNER_MEMBERSHIP, displayCurrency: 'EUR' });
    await settle(fixture);

    expect((root.querySelector('#pref-locale') as HTMLSelectElement).value).toBe('de-DE');
  });

  it('will not send a malformed currency', async () => {
    const fixture = await render(null, null);
    const saved = vi.fn();
    fixture.componentInstance.saved.subscribe(saved);
    fixture.componentInstance.form.controls.displayCurrency.setValue('EURO');

    choose(fixture.nativeElement, '#pref-locale', 'de-DE');

    expect(saved).not.toHaveBeenCalled();
  });

  it('offers Light, Dark and Match device, with the current one chosen', async () => {
    const fixture = await render(null, null);
    const chosen = vi.fn();
    fixture.componentInstance.themeChosen.subscribe(chosen);
    const radios = [
      ...fixture.nativeElement.querySelectorAll('input[name=pref-theme]'),
    ] as HTMLInputElement[];

    expect(radios.map((radio) => radio.parentElement?.textContent?.trim())).toEqual([
      'Light',
      'Dark',
      'Match device',
    ]);
    expect(radios.map((radio) => radio.checked)).toEqual([false, false, true]);

    radios[1].click();

    expect(chosen).toHaveBeenCalledWith('dark');
  });
});

describe('PreferencesPage', () => {
  let auth: FakeAuth;
  const households = { updateOwnPreferences: vi.fn() };
  const passwords = { change: vi.fn() };
  const devices = { list: vi.fn() };
  const device = (current: boolean): Device => ({
    id: String(Math.random()),
    kind: current ? 'SESSION' : 'BEARER',
    label: 'x',
    createdAt: '2026-12-01T09:00:00Z',
    lastUsedAt: null,
    expiresAt: null,
    current,
  });

  async function render(user = OWNER, withDevices = true) {
    auth = fakeAuth(user);
    localStorage.clear();
    households.updateOwnPreferences.mockReset();
    passwords.change.mockReset();
    if (withDevices) {
      devices.list.mockReset().mockReturnValue(of([device(true), device(false), device(false)]));
    }
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
        { provide: HouseholdService, useValue: households },
        { provide: PasswordService, useValue: passwords },
        { provide: DevicesService, useValue: devices },
        {
          provide: ReleaseNotesService,
          useValue: { list: () => of([{ version: '0.9.0', date: '', whatsNew: [], fixed: [] }]) },
        },
      ],
    });
    const fixture = TestBed.createComponent(PreferencesPage);
    await settle(fixture);
    return fixture;
  }

  const text = (fixture: { nativeElement: HTMLElement }) =>
    fixture.nativeElement.textContent?.replace(/\s+/g, ' ') ?? '';

  it('shows the four cards, the person’s own name and nothing that was cut', async () => {
    const fixture = await render();
    const headings = [...fixture.nativeElement.querySelectorAll('h2')].map((h) =>
      (h as HTMLElement).textContent?.trim(),
    );

    expect(fixture.nativeElement.querySelector('h1').textContent).toContain('Settings');
    expect(text(fixture)).toContain(
      `Just for you, ${OWNER.displayName}. Others in your household choose their own.`,
    );
    // Two stacks of cards (0.9.1): the left column is read first, then the right.
    expect(headings).toEqual([
      'Look and language',
      'Reminders and calendars',
      'Privacy and sign-in',
      'About',
    ]);
    expect(text(fixture)).toContain('Nightjar Budget 0.9.0');
    expect(text(fixture)).toContain('Stored on your server only.');
    for (const cut of ['Week starts on', 'Hide amounts', 'Changed ', 'Updated ']) {
      expect(text(fixture)).not.toContain(cut);
    }
  });

  it('counts the other signed-in devices, and links to review them', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('This browser and 2 more');
    expect(fixture.nativeElement.querySelector('a[href="/devices"]').textContent.trim()).toBe(
      'Review',
    );
  });

  it('leaves the device count out when the list cannot be read', async () => {
    devices.list.mockImplementation(() => throwError(() => apiError(500, 'internal-error')));
    const fixture = await render(OWNER, false);

    expect(text(fixture)).toContain('Signed-in devices');
    expect(text(fixture)).not.toContain('This browser');
  });

  it('links to Notifications, the calendar feed and What’s new', async () => {
    const fixture = await render();
    const links = [...fixture.nativeElement.querySelectorAll('a')].map((a) =>
      (a as HTMLAnchorElement).getAttribute('href'),
    );

    expect(links).toEqual(
      expect.arrayContaining(['/preferences/notifications', '/preferences/calendar', '/whats-new']),
    );
  });

  it('saves a change straight away, re-reads the profile so the language applies, and confirms', async () => {
    const fixture = await render();
    households.updateOwnPreferences.mockReturnValue(of({}));

    choose(fixture.nativeElement, '#pref-locale', 'de-DE');
    await settle(fixture);

    expect(households.updateOwnPreferences).toHaveBeenCalledWith({
      displayCurrency: null,
      locale: 'de-DE',
    });
    expect(auth.refresh).toHaveBeenCalled();
    expect(text(fixture)).toContain('Preferences saved.');
  });

  it('sends a choice made during a save once that save is done, and only the latest', async () => {
    const fixture = await render();
    const first = new Subject<object>();
    households.updateOwnPreferences.mockReturnValueOnce(first).mockReturnValue(of({}));
    const root = fixture.nativeElement as HTMLElement;

    choose(root, '#pref-currency', 'EUR');
    choose(root, '#pref-locale', 'fr-FR');
    choose(root, '#pref-locale', 'de-DE');
    expect(households.updateOwnPreferences).toHaveBeenCalledTimes(1);

    first.next({});
    first.complete();
    await settle(fixture);

    expect(households.updateOwnPreferences).toHaveBeenCalledTimes(2);
    expect(households.updateOwnPreferences).toHaveBeenLastCalledWith({
      displayCurrency: 'EUR',
      locale: 'de-DE',
    });
  });

  it('explains a failure and does not claim it saved', async () => {
    const fixture = await render();
    households.updateOwnPreferences.mockReturnValue(
      throwError(() => apiError(400, 'validation-failed')),
    );

    choose(fixture.nativeElement, '#pref-locale', 'de-DE');
    await settle(fixture);

    expect(fixture.nativeElement.querySelector('[role=alert]')).not.toBeNull();
    expect(text(fixture)).not.toContain('Preferences saved.');
  });

  it('keeps the theme on this device and sends nothing', async () => {
    const fixture = await render();
    const theme = TestBed.inject(ThemeService);

    (fixture.nativeElement.querySelectorAll('input[name=pref-theme]')[1] as HTMLElement).click();
    await settle(fixture);

    expect(theme.choice()).toBe('dark');
    expect(localStorage.getItem('budget-owl.theme')).toBe('dark');
    expect(households.updateOwnPreferences).not.toHaveBeenCalled();
  });

  it('signs out of this device only', async () => {
    const fixture = await render();

    buttonNamed(fixture.nativeElement, 'Sign out').click();

    expect(auth.logout).toHaveBeenCalledWith();
  });

  describe('changing the password', () => {
    async function open() {
      const fixture = await render();
      buttonNamed(fixture.nativeElement, 'Change').click();
      await settle(fixture);
      return fixture;
    }

    function fill(root: HTMLElement, current = 'the old fixture passphrase'): void {
      typeInto(root, '#password-current', current);
      typeInto(root, '#password-new', PASSPHRASE);
    }

    it('sends both passwords once, then forgets the profile and asks to sign in again', async () => {
      const fixture = await open();
      passwords.change.mockReturnValue(of(undefined));

      fill(fixture.nativeElement);
      buttonNamed(fixture.nativeElement, 'Change password').click();
      await settle(fixture);

      expect(passwords.change).toHaveBeenCalledTimes(1);
      expect(passwords.change).toHaveBeenCalledWith({
        currentPassword: 'the old fixture passphrase',
        newPassword: PASSPHRASE,
      });
      expect(auth.passwordChanged).toHaveBeenCalled();
      expect(auth.logout).not.toHaveBeenCalled();
    });

    it('says the current password is wrong, clears both fields, and stays signed in', async () => {
      const fixture = await open();
      passwords.change.mockReturnValue(
        throwError(() => apiError(403, 'current-password-incorrect')),
      );

      fill(fixture.nativeElement, 'not it at all, sorry');
      buttonNamed(fixture.nativeElement, 'Change password').click();
      await settle(fixture);

      expect(fixture.nativeElement.querySelector('[role=alert]').textContent).toContain(
        'The current password is not right.',
      );
      expect(
        (fixture.nativeElement.querySelector('#password-current') as HTMLInputElement).value,
      ).toBe('');
      expect((fixture.nativeElement.querySelector('#password-new') as HTMLInputElement).value).toBe(
        '',
      );
      expect(auth.passwordChanged).not.toHaveBeenCalled();
      expect(auth.sessionEnded).not.toHaveBeenCalled();
    });

    it('holds a new password to the same rule as setup, before asking the server', async () => {
      const fixture = await open();

      typeInto(fixture.nativeElement, '#password-current', 'the old fixture passphrase');
      typeInto(fixture.nativeElement, '#password-new', 'too short');
      buttonNamed(fixture.nativeElement, 'Change password').click();
      await settle(fixture);

      expect(passwords.change).not.toHaveBeenCalled();
      expect(text(fixture)).toContain('At least 12 characters');
      expect(fixture.nativeElement.querySelector('#password-new-error').textContent).not.toBe('');
    });

    it('cannot be sent twice while the first is in flight', async () => {
      const fixture = await open();
      passwords.change.mockReturnValue(new Subject());

      fill(fixture.nativeElement);
      buttonNamed(fixture.nativeElement, 'Change password').click();
      await settle(fixture);
      fixture.nativeElement.querySelector('#password-new').form.dispatchEvent(new Event('submit'));

      expect(passwords.change).toHaveBeenCalledTimes(1);
      expect(buttonNamed(fixture.nativeElement, 'Changing password').disabled).toBe(true);
    });

    it('can be closed without sending anything', async () => {
      const fixture = await open();

      buttonNamed(fixture.nativeElement, 'Cancel').click();
      await settle(fixture);

      expect(fixture.nativeElement.querySelector('#password-current')).toBeNull();
      expect(passwords.change).not.toHaveBeenCalled();
    });
  });

  it('shows the invitation prompt for a user with no household', async () => {
    const fixture = await render({ ...OWNER, household: null });

    expect(text(fixture)).toContain('You are not part of a household yet');
    expect(fixture.nativeElement.querySelector('form')).toBeNull();
  });
});

describe('NotificationsPage', () => {
  async function render(settings: ReturnType<NotificationsService['settings']>) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: fakeAuth(OWNER) },
        { provide: NotificationsService, useValue: { settings: () => settings } },
      ],
    });
    const fixture = TestBed.createComponent(NotificationsPage);
    await settle(fixture);
    return fixture;
  }

  it('leads back to Preferences, and leaves the card out on a server without notifications', async () => {
    const fixture = await render(throwError(() => apiError(404, 'not-found')));

    expect(fixture.nativeElement.querySelector('h1').textContent).toContain('Notifications');
    expect(fixture.nativeElement.querySelector('a[href="/preferences"]').textContent.trim()).toBe(
      'Back to Preferences',
    );
    expect(fixture.nativeElement.querySelector('app-notification-settings')).toBeNull();
  });
});
