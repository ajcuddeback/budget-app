import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { apiError, buttonNamed, settle } from '../../testing/helpers';
import { CalendarFeedsSwitchComponent } from '../admin/components/calendar-feeds-switch.component';
import { CalendarLinkCardComponent } from './components/calendar-link-card.component';
import { CalendarFeeds } from './data/calendar-feed.models';
import { CalendarFeedService } from './data/calendar-feed.service';

const TOKEN = 'Tsu1eYrlYx3WF76ePTeZu7fBUAMV1bqUxmvpondWXoM';

describe('CalendarLinkCardComponent', () => {
  const service = {
    list: vi.fn(),
    create: vi.fn(),
    delete: vi.fn(),
  };

  async function render(feeds: CalendarFeeds) {
    service.list.mockReset().mockReturnValue(of(feeds));
    service.create.mockReset();
    service.delete.mockReset();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: CalendarFeedService, useValue: service },
      ],
    });
    const fixture = TestBed.createComponent(CalendarLinkCardComponent);
    await settle(fixture);
    return fixture;
  }

  function confirmDialog(root: HTMLElement): HTMLElement {
    const dialog = root.querySelector<HTMLElement>('dialog');
    if (!dialog) {
      throw new Error('no dialog open');
    }
    return dialog;
  }

  it('says the administrator has not turned links on, and offers nothing to press', async () => {
    const fixture = await render({ available: false, feeds: [] });
    const root = fixture.nativeElement as HTMLElement;

    expect(root.textContent).toContain('hasn’t turned calendar links on');
    expect(root.querySelector('button')).toBeNull();
  });

  it('says who can read a link before it is made, and makes one without amounts by default', async () => {
    const fixture = await render({ available: true, feeds: [] });
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Anyone who has the link can see what it shows');
    expect(root.textContent).toContain('Google, Apple or Microsoft keep a copy');
    service.create.mockReturnValue(
      of({
        id: 'f1',
        path: `/cal/${TOKEN}.ics`,
        createdAt: '2026-12-24T10:00:00Z',
        includeAmounts: false,
      }),
    );

    buttonNamed(root, 'Make a calendar link').click();
    await settle(fixture);

    expect(service.create).toHaveBeenCalledWith(false);
    const field = root.querySelector('#calendar-link') as HTMLTextAreaElement;
    expect(field.value).toBe(`${window.location.origin}/cal/${TOKEN}.ics`);
    expect(root.textContent).toContain('shown only now');
    expect(root.textContent).toContain('Google Calendar');
    expect(root.textContent).toContain('Left out');
  });

  it('warns before making a link on a server that is not using https', async () => {
    const fixture = await render({ available: true, feeds: [] });
    const root = fixture.nativeElement as HTMLElement;
    const warning = root.querySelector('[data-testid=calendar-plain-http]');

    // The test runner serves over http, so the warning must be there; on https it is not.
    expect(window.location.protocol).not.toBe('https:');
    expect(warning?.textContent).toContain('fetch this link unencrypted');
    expect(root.textContent).toContain('Changing your password or leaving the household');
  });

  it('sends include amounts when it is ticked', async () => {
    const fixture = await render({ available: true, feeds: [] });
    const root = fixture.nativeElement as HTMLElement;
    service.create.mockReturnValue(
      of({
        id: 'f1',
        path: `/cal/${TOKEN}.ics`,
        createdAt: '2026-12-24T10:00:00Z',
        includeAmounts: true,
      }),
    );
    const box = root.querySelector('#calendar-amounts') as HTMLInputElement;
    box.checked = true;
    box.dispatchEvent(new Event('change'));

    buttonNamed(root, 'Make a calendar link').click();
    await settle(fixture);

    expect(service.create).toHaveBeenCalledWith(true);
  });

  it('lists an existing link by its dates and never shows a token', async () => {
    const fixture = await render({
      available: true,
      feeds: [
        { id: 'f1', createdAt: '2026-12-01T10:00:00Z', lastUsedAt: null, includeAmounts: true },
      ],
    });
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('[data-testid=calendar-current]')).not.toBeNull();
    expect(root.textContent).toContain('Not yet');
    expect(root.textContent).toContain('Shown in titles');
    expect(root.querySelector('#calendar-link')).toBeNull();
  });

  it('asks before a new link replaces the old one', async () => {
    const fixture = await render({
      available: true,
      feeds: [
        { id: 'f1', createdAt: '2026-12-01T10:00:00Z', lastUsedAt: null, includeAmounts: false },
      ],
    });
    const root = fixture.nativeElement as HTMLElement;
    service.create.mockReturnValue(
      of({
        id: 'f2',
        path: `/cal/${TOKEN}.ics`,
        createdAt: '2026-12-24T10:00:00Z',
        includeAmounts: false,
      }),
    );

    buttonNamed(root, 'Make a new link').click();
    await settle(fixture);
    expect(service.create).not.toHaveBeenCalled();
    expect(confirmDialog(root).textContent).toContain('stops working');

    buttonNamed(confirmDialog(root), 'Make a new link').click();
    await settle(fixture);
    expect(service.create).toHaveBeenCalledWith(false);
  });

  it('turns a link off after asking, and says so', async () => {
    const fixture = await render({
      available: true,
      feeds: [
        { id: 'f1', createdAt: '2026-12-01T10:00:00Z', lastUsedAt: null, includeAmounts: false },
      ],
    });
    const root = fixture.nativeElement as HTMLElement;
    service.delete.mockReturnValue(of(undefined));

    buttonNamed(root, 'Turn off link').click();
    await settle(fixture);
    buttonNamed(confirmDialog(root), 'Turn off link').click();
    await settle(fixture);

    expect(service.delete).toHaveBeenCalledWith('f1');
    expect(root.textContent).toContain('Your calendar link is off.');
    expect(root.querySelector('[data-testid=calendar-current]')).toBeNull();
  });

  it('explains a refusal and shows no link', async () => {
    const fixture = await render({ available: true, feeds: [] });
    const root = fixture.nativeElement as HTMLElement;
    service.create.mockReturnValue(throwError(() => apiError(409, 'calendar-feeds-off')));

    buttonNamed(root, 'Make a calendar link').click();
    await settle(fixture);

    expect(root.querySelector('[role=alert]')?.textContent).toContain('aren’t turned on');
    expect(root.querySelector('#calendar-link')).toBeNull();
  });
});

describe('CalendarFeedService', () => {
  it('joins the server path to this browser’s own origin', () => {
    expect(CalendarFeedService.linkFor('/cal/x.ics', 'https://owl.example')).toBe(
      'https://owl.example/cal/x.ics',
    );
  });
});

describe('CalendarFeedsSwitchComponent', () => {
  async function render(enabled: boolean) {
    TestBed.configureTestingModule({});
    const fixture = TestBed.createComponent(CalendarFeedsSwitchComponent);
    fixture.componentRef.setInput('enabled', enabled);
    await settle(fixture);
    return fixture;
  }

  it('says that off ends every link, and asks to turn it on', async () => {
    const fixture = await render(false);
    const toggled = vi.fn();
    fixture.componentInstance.toggled.subscribe(toggled);
    const root = fixture.nativeElement as HTMLElement;

    expect(root.textContent).toContain('Off. No calendar link works.');
    expect(root.textContent).toContain('ends every link');
    buttonNamed(root, 'Turn on calendar links').click();

    expect(toggled).toHaveBeenCalledWith(true);
  });

  it('offers to turn it off when on', async () => {
    const fixture = await render(true);
    const toggled = vi.fn();
    fixture.componentInstance.toggled.subscribe(toggled);

    buttonNamed(fixture.nativeElement, 'Turn off calendar links').click();

    expect(toggled).toHaveBeenCalledWith(false);
  });
});
