import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { AuthService } from '../../core/auth.service';
import {
  apiError,
  buttonNamed,
  dialogButton,
  fakeAuth,
  FakeAuth,
  OWNER,
  OWNER_MEMBERSHIP,
  settle,
} from '../../testing/helpers';
import { Device, MemberDevices } from './data/device.models';
import { summariseUserAgent } from './data/device-label';
import { DevicesService } from './data/devices.service';
import { DevicesPage } from './pages/devices.page';

const CHROME_LINUX =
  'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Safari/537.36';

const HERE: Device = {
  id: 's-here',
  kind: 'SESSION',
  label: CHROME_LINUX,
  createdAt: '2026-10-02T08:15:00Z',
  lastUsedAt: '2026-10-02T09:40:00Z',
  expiresAt: null,
  current: true,
};
const MAC: Device = {
  id: 's-mac',
  kind: 'SESSION',
  label:
    'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15',
  createdAt: '2026-09-30T19:02:00Z',
  lastUsedAt: null,
  expiresAt: null,
  current: false,
};
const PHONE: Device = {
  id: 't-phone',
  kind: 'BEARER',
  label: "Alex's Pixel",
  createdAt: '2026-08-14T10:00:00Z',
  lastUsedAt: '2026-10-02T06:30:00Z',
  expiresAt: null,
  current: false,
};

const SAM_PHONE: Device = {
  id: 't-sam-phone',
  kind: 'BEARER',
  label: "Sam's iPhone",
  createdAt: '2026-09-01T10:00:00Z',
  lastUsedAt: '2026-10-01T18:00:00Z',
  expiresAt: null,
  current: false,
};
const HOUSEHOLD: MemberDevices[] = [
  { memberId: 'm1', displayName: 'Alex Rivera', role: 'OWNER', devices: [HERE, MAC, PHONE] },
  { memberId: 'm2', displayName: 'Sam Rivera', role: 'MEMBER', devices: [SAM_PHONE] },
  { memberId: 'm3', displayName: 'Jo Rivera', role: 'VIEWER', devices: [] },
];

describe('summariseUserAgent', () => {
  it.each([
    [CHROME_LINUX, { browser: 'Chrome', system: 'Linux' }],
    [MAC.label, { browser: 'Safari', system: 'macOS' }],
    [
      'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/139.0 Safari/537.36 Edg/139.0',
      { browser: 'Edge', system: 'Windows' },
    ],
    [
      'Mozilla/5.0 (Windows NT 10.0) Chrome/139 Safari/537.36 OPR/110',
      { browser: 'Opera', system: 'Windows' },
    ],
    [
      'Mozilla/5.0 (X11; Linux x86_64; rv:130.0) Gecko/20100101 Firefox/130.0',
      { browser: 'Firefox', system: 'Linux' },
    ],
    [
      'Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 Chrome/139 Mobile Safari/537.36',
      { browser: 'Chrome', system: 'Android' },
    ],
    [
      'Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 Version/17.5 Mobile Safari/604.1',
      { browser: 'Safari', system: 'iOS' },
    ],
    ['Mozilla/5.0 (X11; CrOS x86_64) Chrome/139', { browser: 'Chrome', system: 'ChromeOS' }],
  ])('recognises %s', (agent, expected) => {
    expect(summariseUserAgent(agent)).toEqual(expected);
  });

  it('returns nothing rather than guess', () => {
    expect(summariseUserAgent('Web browser')).toBeNull();
    expect(summariseUserAgent("Alex's Pixel")).toBeNull();
    expect(summariseUserAgent('')).toBeNull();
  });
});

describe('DevicesService', () => {
  it('lists the page and revokes by encoded handle', () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const service = TestBed.inject(DevicesService);
    let devices: unknown;

    service.list().subscribe((d) => (devices = d));
    http
      .expectOne((r) => r.url === '/api/auth/devices')
      .flush({ content: [PHONE], page: 0, size: 200, totalElements: 1, totalPages: 1 });
    service.revoke('s-ab/c').subscribe();

    expect(devices).toEqual([PHONE]);
    expect(http.expectOne('/api/auth/devices/s-ab%2Fc').request.method).toBe('DELETE');
    http.verify();
  });

  it("lists the household's devices and revokes a member's by encoded handle", () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const service = TestBed.inject(DevicesService);
    let members: unknown;

    service.listHousehold().subscribe((m) => (members = m));
    http
      .expectOne((r) => r.url === '/api/households/current/devices')
      .flush({ content: HOUSEHOLD, page: 0, size: 200, totalElements: 3, totalPages: 1 });
    service.revokeForMember('t-a/b').subscribe();

    expect(members).toEqual(HOUSEHOLD);
    expect(http.expectOne('/api/households/current/devices/t-a%2Fb').request.method).toBe('DELETE');
    http.verify();
  });
});

describe('DevicesPage', () => {
  let auth: FakeAuth;
  const service = {
    list: vi.fn(),
    revoke: vi.fn(),
    listHousehold: vi.fn(),
    revokeForMember: vi.fn(),
  };

  async function render(user = OWNER, household: MemberDevices[] = [HOUSEHOLD[0]]) {
    auth = fakeAuth(user);
    Object.values(service).forEach((fn) => fn.mockReset());
    service.list.mockReturnValue(of([HERE, MAC, PHONE]));
    service.listHousehold.mockReturnValue(of(household));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
        { provide: DevicesService, useValue: service },
      ],
    });
    const fixture = TestBed.createComponent(DevicesPage);
    await settle(fixture);
    return fixture;
  }

  it('lists browsers in words a person recognises, marks this one, and calls a phone by its own name', async () => {
    const fixture = await render();
    const rows = Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('.rows > li'));

    expect(rows).toHaveLength(3);
    expect(rows[0].textContent).toContain('Chrome on Linux');
    expect(rows[0].textContent).toContain('This device');
    expect(rows[1].textContent).toContain('Safari on macOS');
    expect(rows[2].textContent).toContain("Alex's Pixel");
    expect(rows[2].textContent).toContain('Mobile app');
    expect(rows[1].textContent).not.toContain('Last used');
  });

  it('says so when nothing is signed in', async () => {
    const fixture = await render();
    fixture.componentInstance['devices'].set([]);
    await settle(fixture);

    expect(fixture.nativeElement.textContent).toContain('Nothing is signed in.');
  });

  it('signs another device out at once and says so', async () => {
    const fixture = await render();
    service.revoke.mockReturnValue(of(undefined));

    (
      fixture.nativeElement
        .querySelectorAll('.rows > li')[1]
        .querySelector('button') as HTMLButtonElement
    ).click();
    await settle(fixture);

    expect(service.revoke).toHaveBeenCalledWith('s-mac');
    expect(fixture.nativeElement.querySelectorAll('.rows > li')).toHaveLength(2);
    expect(fixture.nativeElement.textContent).toContain('That device has been signed out.');
    expect(fixture.nativeElement.querySelector('dialog')).toBeNull();
  });

  it('warns before signing out the browser in use, then ends the session', async () => {
    const fixture = await render();
    service.revoke.mockReturnValue(of(undefined));

    (
      fixture.nativeElement
        .querySelectorAll('.rows > li')[0]
        .querySelector('button') as HTMLButtonElement
    ).click();
    await settle(fixture);
    expect(fixture.nativeElement.querySelector('dialog').textContent).toContain(
      'Sign out of this browser?',
    );
    expect(service.revoke).not.toHaveBeenCalled();
    // Signing back in undoes it, so it is the ordinary button, not the warning one.
    expect(dialogButton(fixture.nativeElement, 'Sign out here').classList).toContain('btn-primary');
    expect(dialogButton(fixture.nativeElement, 'Sign out here').classList).not.toContain(
      'btn-danger',
    );

    dialogButton(fixture.nativeElement, 'Sign out here').click();
    await settle(fixture);

    expect(service.revoke).toHaveBeenCalledWith('s-here');
    expect(auth.sessionEnded).toHaveBeenCalled();
  });

  it('lets the user back out of signing themselves out', async () => {
    const fixture = await render();
    (
      fixture.nativeElement
        .querySelectorAll('.rows > li')[0]
        .querySelector('button') as HTMLButtonElement
    ).click();
    await settle(fixture);

    buttonNamed(fixture.nativeElement.querySelector('dialog'), 'Cancel').click();
    await settle(fixture);

    expect(fixture.nativeElement.querySelector('dialog')).toBeNull();
    expect(service.revoke).not.toHaveBeenCalled();
  });

  it('explains a failed revocation and keeps the device listed', async () => {
    const fixture = await render();
    service.revoke.mockReturnValue(throwError(() => apiError(404, 'not-found')));

    (
      fixture.nativeElement
        .querySelectorAll('.rows > li')[1]
        .querySelector('button') as HTMLButtonElement
    ).click();
    await settle(fixture);

    expect(fixture.nativeElement.querySelector('[role=alert]').textContent).toContain(
      'could not be found',
    );
    expect(fixture.nativeElement.querySelectorAll('.rows > li')).toHaveLength(3);
  });

  it('shows a failure to load, and retries', async () => {
    const fixture = await render();
    service.list.mockReturnValueOnce(throwError(() => apiError(500, 'internal-error')));
    fixture.componentInstance['load']();
    await settle(fixture);
    expect(fixture.nativeElement.querySelector('[role=alert]')).not.toBeNull();

    buttonNamed(fixture.nativeElement, 'Try again').click();
    await settle(fixture);

    expect(fixture.nativeElement.querySelectorAll('.rows > li')).toHaveLength(3);
  });

  describe('household devices', () => {
    const section = (root: HTMLElement) =>
      root.querySelector<HTMLElement>('[aria-labelledby=household-devices-heading]');

    it("shows an owner every other member's devices, by name, and not their own again", async () => {
      const fixture = await render(OWNER, HOUSEHOLD);
      const household = section(fixture.nativeElement)!;

      const headings = Array.from(household.querySelectorAll('h3')).map((h) =>
        h.textContent!.trim(),
      );
      expect(headings).toHaveLength(2);
      expect(headings[0]).toContain('Sam Rivera');
      expect(headings[0]).toContain('Member');
      expect(headings[1]).toContain('Jo Rivera');
      expect(household.textContent).toContain("Sam's iPhone");
      expect(household.textContent).toContain('Last used');
      expect(household.textContent).not.toContain('Alex Rivera');
      expect(household.textContent).not.toContain('This device');
    });

    it("signs a member's device out at once, without asking, and says so", async () => {
      const fixture = await render(OWNER, HOUSEHOLD);
      service.revokeForMember.mockReturnValue(of(undefined));

      section(fixture.nativeElement)!.querySelector<HTMLButtonElement>('.rows button')!.click();
      await settle(fixture);

      expect(service.revokeForMember).toHaveBeenCalledWith('t-sam-phone');
      expect(service.revoke).not.toHaveBeenCalled();
      expect(auth.sessionEnded).not.toHaveBeenCalled();
      const household = section(fixture.nativeElement)!;
      expect(household.textContent).not.toContain("Sam's iPhone");
      expect(household.textContent).toContain('That device has been signed out.');
    });

    it('explains a failed sign-out and keeps the device listed', async () => {
      const fixture = await render(OWNER, HOUSEHOLD);
      service.revokeForMember.mockReturnValue(throwError(() => apiError(404, 'not-found')));

      section(fixture.nativeElement)!.querySelector<HTMLButtonElement>('.rows button')!.click();
      await settle(fixture);

      const household = section(fixture.nativeElement)!;
      expect(household.querySelector('[role=alert]')!.textContent).toContain('could not be found');
      expect(household.textContent).toContain("Sam's iPhone");
    });

    it('says so when the owner is alone in the household', async () => {
      const fixture = await render();

      expect(section(fixture.nativeElement)!.textContent).toContain(
        'Nobody else is in the household yet.',
      );
    });

    it.each(['MEMBER', 'VIEWER'] as const)(
      'is neither shown to nor fetched for a %s',
      async (role) => {
        const fixture = await render({
          ...OWNER,
          instanceAdmin: false,
          household: { ...OWNER_MEMBERSHIP, role },
        });

        expect(section(fixture.nativeElement)).toBeNull();
        expect(service.listHousehold).not.toHaveBeenCalled();
        expect(fixture.nativeElement.querySelectorAll('.rows > li')).toHaveLength(3);
      },
    );
  });
});
