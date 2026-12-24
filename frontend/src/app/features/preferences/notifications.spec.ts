import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { buttonNamed, settle } from '../../testing/helpers';
import { NotificationsSwitchComponent } from '../admin/components/notifications-switch.component';
import { NotificationSettingsComponent } from './components/notification-settings.component';
import { NotificationSettings } from './data/notifications.models';
import { NotificationsService } from './data/notifications.service';

const OFF: NotificationSettings = {
  available: false,
  instanceEnabled: false,
  keyConfigured: true,
  lanHosts: [],
  destination: null,
  billsDue: false,
  debtPaymentsDue: false,
  bankSync: false,
  systemHealth: false,
  systemHealthOffered: false,
  leadDays: 1,
  includeDetails: false,
  lastSuccessAt: null,
  lastFailureAt: null,
  lastFailure: null,
  lastFailureStatus: null,
  retryAfter: null,
  version: 0,
};

const READY: NotificationSettings = { ...OFF, available: true, instanceEnabled: true };

const SAVED: NotificationSettings = {
  ...READY,
  destination: { kind: 'NTFY', host: 'ntfy.example.org', tokenSaved: true },
  billsDue: true,
  debtPaymentsDue: true,
  bankSync: true,
  version: 1,
};

describe('NotificationSettingsComponent', () => {
  async function render(settings: NotificationSettings) {
    TestBed.configureTestingModule({});
    const fixture = TestBed.createComponent(NotificationSettingsComponent);
    fixture.componentRef.setInput('settings', settings);
    await settle(fixture);
    return fixture;
  }

  function type(root: HTMLElement, selector: string, value: string): void {
    const input = root.querySelector(selector) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  it('says the administrator has not turned notifications on, and offers no form', async () => {
    const fixture = await render(OFF);
    const root = fixture.nativeElement as HTMLElement;

    expect(root.textContent).toContain('Your administrator has not turned notifications on.');
    expect(root.querySelector('form')).toBeNull();
  });

  it('warns that the public ntfy.sh can read what is sent', async () => {
    const fixture = await render(READY);

    expect(fixture.nativeElement.textContent).toContain(
      'The public ntfy.sh can read what is sent to it.',
    );
  });

  it('sends an ntfy server, topic and token', async () => {
    const fixture = await render(READY);
    const saved = vi.fn();
    fixture.componentInstance.destinationSaved.subscribe(saved);
    const root = fixture.nativeElement as HTMLElement;

    type(root, '#notify-server', ' https://ntfy.example.org ');
    type(root, '#notify-topic', 'budget');
    type(root, '#notify-token', 'tk_abc');
    buttonNamed(root, 'Save where to send').click();

    expect(saved).toHaveBeenCalledWith({
      kind: 'NTFY',
      serverUrl: 'https://ntfy.example.org',
      topic: 'budget',
      token: 'tk_abc',
    });
  });

  it('will not send an ntfy destination without a topic', async () => {
    const fixture = await render(READY);
    const saved = vi.fn();
    fixture.componentInstance.destinationSaved.subscribe(saved);
    const root = fixture.nativeElement as HTMLElement;

    type(root, '#notify-server', 'https://ntfy.example.org');
    buttonNamed(root, 'Save where to send').click();

    expect(saved).not.toHaveBeenCalled();
  });

  it('shows a saved destination by its host only, and keeps the token only when asked', async () => {
    const fixture = await render(SAVED);
    const saved = vi.fn();
    fixture.componentInstance.destinationSaved.subscribe(saved);
    const root = fixture.nativeElement as HTMLElement;

    expect(root.textContent).toContain('Sending to ntfy at ntfy.example.org. Token saved.');
    buttonNamed(root, 'Change').click();
    await settle(fixture);
    expect((root.querySelector('#notify-server') as HTMLInputElement).value).toBe('');
    type(root, '#notify-server', 'https://ntfy.example.org');
    type(root, '#notify-topic', 'other');
    buttonNamed(root, 'Save where to send').click();

    expect(saved).toHaveBeenCalledWith({
      kind: 'NTFY',
      serverUrl: 'https://ntfy.example.org',
      topic: 'other',
      keepToken: true,
    });
  });

  it('sends the alert choices with the version it read', async () => {
    const fixture = await render(SAVED);
    const alerts = vi.fn();
    fixture.componentInstance.alertsSaved.subscribe(alerts);
    const root = fixture.nativeElement as HTMLElement;

    const details = Array.from(root.querySelectorAll('label')).find((label) =>
      label.textContent?.includes('Include names and amounts'),
    )!;
    (details.querySelector('input') as HTMLInputElement).click();
    buttonNamed(root, 'Save alerts').click();

    expect(alerts).toHaveBeenCalledWith({
      billsDue: true,
      debtPaymentsDue: true,
      bankSync: true,
      leadDays: 1,
      includeDetails: true,
      version: 1,
    });
  });

  it('offers System health only to the administrator', async () => {
    const member = await render(SAVED);
    expect(member.nativeElement.textContent).not.toContain('A System health job failed');

    TestBed.resetTestingModule();
    const admin = await render({ ...SAVED, systemHealthOffered: true });
    expect(admin.nativeElement.textContent).toContain('A System health job failed');
  });

  it('shows the last failure and when the next try is', async () => {
    const fixture = await render({
      ...SAVED,
      lastFailureAt: '2026-12-24T09:00:00Z',
      lastFailure: 'REJECTED',
      lastFailureStatus: 401,
      retryAfter: '2026-12-24T09:15:00Z',
    });

    const failing = fixture.nativeElement.querySelector('[data-testid="notifications-failing"]');
    expect(failing.textContent).toContain('The server said no (HTTP 401).');
    expect(failing.textContent).toContain('Trying again after');
  });

  it('tells a member whose address is not allowed to ask the administrator', async () => {
    const fixture = await render({
      ...SAVED,
      lastFailureAt: '2026-12-24T09:00:00Z',
      lastFailure: 'ADDRESS_REFUSED',
    });

    expect(fixture.nativeElement.textContent).toContain(
      'Ask your administrator to allow this address.',
    );
  });

  it('shows no list of home-network hosts to a member, who is not sent one', async () => {
    const fixture = await render(SAVED);

    expect(
      fixture.nativeElement.querySelector('[data-testid="notifications-lan-hosts"]'),
    ).toBeNull();
  });

  it('asks for a test', async () => {
    const fixture = await render(SAVED);
    const test = vi.fn();
    fixture.componentInstance.testRequested.subscribe(test);

    buttonNamed(fixture.nativeElement, 'Send a test').click();

    expect(test).toHaveBeenCalled();
  });
});

describe('NotificationsService', () => {
  it('acts on the caller’s own settings and never puts a secret in a URL', () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const service = TestBed.inject(NotificationsService);
    const http = TestBed.inject(HttpTestingController);

    service
      .setDestination({ kind: 'WEBHOOK', webhookUrl: 'https://hooks.example.org/k' })
      .subscribe();
    service.test().subscribe();

    const put = http.expectOne('/api/notification-settings/destination');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({
      kind: 'WEBHOOK',
      webhookUrl: 'https://hooks.example.org/k',
    });
    expect(http.expectOne('/api/notification-settings/test').request.method).toBe('POST');
    http.verify();
  });
});

describe('NotificationsSwitchComponent (Admin)', () => {
  async function render(lanHosts: string[]) {
    TestBed.configureTestingModule({});
    const fixture = TestBed.createComponent(NotificationsSwitchComponent);
    fixture.componentRef.setInput('enabled', true);
    fixture.componentRef.setInput('configured', true);
    fixture.componentRef.setInput('lanHosts', lanHosts);
    await settle(fixture);
    return fixture;
  }

  it('says only listed addresses on your own network can receive notifications', async () => {
    const fixture = await render([]);

    expect(fixture.nativeElement.textContent).toContain(
      'Only these addresses on your own network can receive notifications.',
    );
    expect(fixture.nativeElement.textContent).toContain('None listed.');
  });

  it('adds a host by sending the whole new list', async () => {
    const fixture = await render(['ntfy.lan']);
    const changed = vi.fn();
    fixture.componentInstance.changed.subscribe(changed);
    const root = fixture.nativeElement as HTMLElement;

    const input = root.querySelector('#notifications-lan-entry') as HTMLInputElement;
    input.value = ' 192.168.1.20:8080 ';
    input.dispatchEvent(new Event('input'));
    buttonNamed(root, 'Add').click();

    expect(changed).toHaveBeenCalledWith({
      notificationsLanHosts: ['ntfy.lan', '192.168.1.20:8080'],
    });
  });

  it('removes a host by sending the list without it', async () => {
    const fixture = await render(['ntfy.lan', '192.168.1.20:8080']);
    const changed = vi.fn();
    fixture.componentInstance.changed.subscribe(changed);
    const root = fixture.nativeElement as HTMLElement;

    (root.querySelector('[aria-label="Remove ntfy.lan"]') as HTMLButtonElement).click();

    expect(changed).toHaveBeenCalledWith({ notificationsLanHosts: ['192.168.1.20:8080'] });
  });

  it('offers no box once ten are listed', async () => {
    const fixture = await render(Array.from({ length: 10 }, (_, i) => `host${i}.lan`));

    expect(fixture.nativeElement.querySelector('#notifications-lan-entry')).toBeNull();
  });
});
