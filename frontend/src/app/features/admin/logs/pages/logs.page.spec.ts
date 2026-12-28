import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { apiErrorInterceptor, credentialsInterceptor } from '../../../../core/http.interceptors';
import { I18nService } from '../../../../core/i18n/i18n.service';
import { buttonNamed, settle } from '../../../../testing/helpers';
import { LogEntry, LogEntryDetail, LogPage, LogSettings } from '../data/logs.models';
import { LogsPage } from './logs.page';

const NOW = new Date('2026-12-27T09:00:00Z');

const SYNC: LogEntry = {
  id: 'e1',
  loggedAt: '2026-12-27T08:55:00Z',
  level: 'INFO',
  area: 'BANK_SYNC',
  logger: 'com.budgetowl.bank.service.BankSyncService',
  thread: 'bank-sync-1',
  message: 'bank sync link done runId=r1 fetched=12 written=10 skipped=2',
  hasException: false,
  correlationId: 'run-4f2c',
};

const REFUSED: LogEntry = {
  id: 'e2',
  loggedAt: '2026-12-27T08:40:00Z',
  level: 'WARN',
  area: 'IMPORTS',
  logger: 'com.budgetowl.imports.ImportService',
  thread: 'http-nio-8080-exec-3',
  message: 'import refused rows=3 reason=DATE_OUT_OF_RANGE',
  hasException: true,
  correlationId: null,
};

function page(
  content: LogEntry[],
  at = 0,
  totalPages = 1,
  totalElements = content.length,
): LogPage {
  return {
    content,
    page: at,
    size: 50,
    totalElements,
    totalPages,
    from: '2026-12-13T09:00:00Z',
    to: '2026-12-27T09:00:00Z',
  };
}

const SETTINGS: LogSettings = {
  retentionDays: 14,
  minRetentionDays: 1,
  maxRetentionDays: 90,
  levels: [
    { area: 'APP', level: 'INFO', defaultLevel: 'INFO', expiresAt: null, changedAt: null },
    {
      area: 'BANK_SYNC',
      level: 'DEBUG',
      defaultLevel: 'INFO',
      expiresAt: '2026-12-27T13:30:00Z',
      changedAt: '2026-12-27T09:30:00Z',
    },
    { area: 'IMPORTS', level: 'INFO', defaultLevel: 'INFO', expiresAt: null, changedAt: null },
  ],
  debugDurationsHours: [1, 4, 24],
  defaultDebugDurationHours: 24,
  maxDebugDurationHours: 72,
  storage: {
    rows: 1200,
    oldestAt: '2026-12-13T09:00:00Z',
    bytes: 532_480,
    maxRows: 200_000,
    droppedSinceStart: 0,
  },
  version: 3,
  changes: [
    {
      occurredAt: '2026-12-27T09:30:00Z',
      action: 'LOG_LEVEL_CHANGED',
      actorName: 'Ada',
      byYou: true,
      area: 'BANK_SYNC',
      level: 'DEBUG',
      expiresAt: '2026-12-27T13:30:00Z',
      retentionDays: null,
      format: null,
    },
    {
      occurredAt: '2026-12-26T18:00:00Z',
      action: 'LOGS_DOWNLOADED',
      actorName: null,
      byYou: false,
      area: null,
      level: null,
      expiresAt: null,
      retentionDays: null,
      format: 'JSON',
    },
    {
      occurredAt: '2026-12-26T17:00:00Z',
      action: 'LOG_RETENTION_CHANGED',
      actorName: 'Grace',
      byYou: false,
      area: null,
      level: null,
      expiresAt: null,
      retentionDays: 30,
      format: null,
    },
    {
      occurredAt: '2026-12-26T16:00:00Z',
      action: 'LOG_LEVEL_CHANGED',
      actorName: 'Grace',
      byYou: false,
      area: 'AUTH',
      level: 'INFO',
      expiresAt: null,
      retentionDays: null,
      format: null,
    },
    {
      occurredAt: '2026-12-26T15:00:00Z',
      action: 'SOMETHING_NEWER',
      actorName: 'Grace',
      byYou: false,
      area: null,
      level: null,
      expiresAt: null,
      retentionDays: null,
      format: null,
    },
  ],
};

describe('LogsPage', () => {
  let http: HttpTestingController;

  /** As the app runs it: the cookie on every call, and failures read as `ApiError`. */
  function configure(): void {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([credentialsInterceptor, apiErrorInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  }

  async function render(
    first: LogPage = page([SYNC, REFUSED]),
    settings: LogSettings = SETTINGS,
  ): Promise<ComponentFixture<LogsPage>> {
    configure();
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(LogsPage);
    listRequest().flush(first);
    http.expectOne('/api/admin/logs/settings').flush(settings);
    await settle(fixture);
    return fixture;
  }

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(NOW);
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  const listRequest = (): TestRequest => http.expectOne((r) => r.url === '/api/admin/logs');
  const root = (fixture: ComponentFixture<LogsPage>): HTMLElement =>
    fixture.nativeElement as HTMLElement;
  const text = (fixture: ComponentFixture<LogsPage>): string =>
    root(fixture).textContent?.replace(/\s+/g, ' ') ?? '';
  const select = (fixture: ComponentFixture<LogsPage>, id: string, value: string): void => {
    const element = root(fixture).querySelector<HTMLSelectElement>(`#${id}`);
    if (!element) throw new Error(`no #${id}`);
    element.value = value;
    element.dispatchEvent(new Event('change'));
  };
  /**
   * The filters wait 300ms for the person to stop typing. The clock is faked for `Date` only, so it
   * is moved on a second by hand for the wait to be seen as over: every window after this ends 1s
   * later than {@link NOW}.
   */
  const debounce = async (): Promise<void> => {
    vi.setSystemTime(new Date(Date.now() + 1000));
    await new Promise((resolve) => setTimeout(resolve, 350));
  };

  it('lists the last 14 days newest first, with each entry on one line', async () => {
    const fixture = await render();

    const page = text(fixture);
    expect(page).toContain('Entries: 2');
    expect(page).toContain('Bank sync');
    expect(page).toContain('Info');
    expect(page).toContain('bank sync link done runId=r1');
    expect(page).toContain('Warning');
    expect(page).toContain('Imports');
    const entries = root(fixture).querySelectorAll('.entry');
    expect(entries).toHaveLength(2);
    // Errors and warnings draw the eye; info is quiet.
    expect(entries[1].querySelector('.tag')?.classList.contains('tag-neutral')).toBe(false);
    expect(entries[0].querySelector('.tag')?.classList.contains('tag-neutral')).toBe(true);
    // One page only: no paging.
    expect(root(fixture).querySelector('nav.paging')).toBeNull();
  });

  it('asks for the last 14 days and nothing else at first', async () => {
    configure();
    TestBed.createComponent(LogsPage);
    const request = listRequest();
    const params = request.request.params;
    expect(params.keys().sort()).toEqual(['from', 'page', 'size', 'to']);
    expect(params.get('from')).toBe('2026-12-13T09:00:00.000Z');
    expect(params.get('to')).toBe('2026-12-27T09:00:00.000Z');
    expect(params.get('page')).toBe('0');
    expect(request.request.withCredentials).toBe(true);
    request.flush(page([]));
    http.expectOne('/api/admin/logs/settings').flush(SETTINGS);
  });

  it('says so when nothing was logged in the time', async () => {
    const fixture = await render(page([]));
    expect(text(fixture)).toContain('Nothing logged in this time.');
    expect(root(fixture).querySelectorAll('.entry')).toHaveLength(0);
  });

  it('says the list could not load, and tries again', async () => {
    configure();
    const fixture = TestBed.createComponent(LogsPage);
    listRequest().flush(null, { status: 500, statusText: 'Server Error' });
    http.expectOne('/api/admin/logs/settings').flush(SETTINGS);
    await settle(fixture);
    expect(text(fixture)).toContain("Couldn't load the logs. Try again.");

    buttonNamed(root(fixture), 'Try again').click();
    listRequest().flush(page([SYNC]));
    await settle(fixture);
    expect(text(fixture)).toContain('Entries: 1');
  });

  it('sends the chosen time, level, area and search', async () => {
    const fixture = await render();

    select(fixture, 'logs-filter-time', 'HOUR');
    select(fixture, 'logs-filter-level', 'WARN');
    select(fixture, 'logs-filter-area', 'BANK_SYNC');
    const search = root(fixture).querySelector<HTMLInputElement>('#logs-filter-q');
    if (!search) throw new Error('no search box');
    search.value = '  refused ';
    search.dispatchEvent(new Event('input'));
    await debounce();

    const request = listRequest();
    const params = request.request.params;
    expect(params.get('from')).toBe('2026-12-27T08:00:01.000Z');
    expect(params.get('level')).toBe('WARN');
    expect(params.get('area')).toBe('BANK_SYNC');
    expect(params.get('q')).toBe('refused');
    expect(params.get('page')).toBe('0');
    expect(params.has('correlationId')).toBe(false);
    request.flush(page([REFUSED]));
    await settle(fixture);
    expect(search.getAttribute('maxlength')).toBe('100');

    // Pressing Enter with nothing changed asks for nothing more.
    root(fixture).querySelector('form[role="search"]')?.dispatchEvent(new Event('submit'));
    await settle(fixture);
  });

  it('pages Newer and Older, keeping the same window', async () => {
    const fixture = await render(page([SYNC], 0, 3, 120));
    const newer = buttonNamed(root(fixture), 'Newer');
    expect(newer.disabled).toBe(true);

    buttonNamed(root(fixture), 'Older').click();
    const second = listRequest();
    expect(second.request.params.get('page')).toBe('1');
    expect(second.request.params.get('from')).toBe('2026-12-13T09:00:00.000Z');
    second.flush(page([REFUSED], 1, 3, 120));
    await settle(fixture);
    expect(buttonNamed(root(fixture), 'Newer').disabled).toBe(false);

    buttonNamed(root(fixture), 'Newer').click();
    const back = listRequest();
    expect(back.request.params.get('page')).toBe('0');
    back.flush(page([SYNC], 0, 3, 120));
    await settle(fixture);
  });

  it('opens an entry in full, and shows everything from its request', async () => {
    const fixture = await render();

    root(fixture).querySelectorAll<HTMLButtonElement>('.entry')[0].click();
    await settle(fixture);
    expect(root(fixture).querySelector('dialog')?.textContent).toContain('Loading');
    const detail: LogEntryDetail = { ...SYNC, exception: null, householdId: null };
    http.expectOne('/api/admin/logs/e1').flush(detail);
    await settle(fixture);

    const dialog = root(fixture).querySelector('dialog');
    const words = dialog?.textContent?.replace(/\s+/g, ' ') ?? '';
    expect(words).toContain('Log entry');
    expect(words).toContain('com.budgetowl.bank.service.BankSyncService');
    expect(words).toContain('bank-sync-1');
    expect(words).toContain('run-4f2c');
    expect(words).not.toContain('Error details');

    // Narrow the list first: showing a request clears every other filter.
    select(fixture, 'logs-filter-level', 'ERROR');
    await debounce();
    listRequest().flush(page([]));
    await settle(fixture);

    buttonNamed(dialog as HTMLElement, 'Show everything from this request').click();
    await settle(fixture);
    const request = listRequest();
    const params = request.request.params;
    expect(params.get('correlationId')).toBe('run-4f2c');
    expect(params.has('level')).toBe(false);
    expect(params.has('area')).toBe(false);
    expect(params.get('from')).toBe('2026-09-28T09:00:01.000Z');
    request.flush(page([SYNC]));
    await settle(fixture);

    expect(root(fixture).querySelector('dialog')).toBeNull();
    expect(text(fixture)).toContain('Showing one request');
    expect(root(fixture).querySelector<HTMLSelectElement>('#logs-filter-time')?.value).toBe(
      'QUARTER',
    );

    buttonNamed(root(fixture), 'Clear').click();
    const cleared = listRequest();
    expect(cleared.request.params.has('correlationId')).toBe(false);
    cleared.flush(page([SYNC, REFUSED]));
    await settle(fixture);
    expect(text(fixture)).not.toContain('Showing one request');
  });

  it('shows an entry\u2019s error details, and offers no request when it has none', async () => {
    const fixture = await render();

    root(fixture).querySelectorAll<HTMLButtonElement>('.entry')[1].click();
    http.expectOne('/api/admin/logs/e2').flush({
      ...REFUSED,
      exception: 'java.lang.IllegalStateException: date out of range\n\tat com.budgetowl.imports',
      householdId: null,
    });
    await settle(fixture);
    const dialog = root(fixture).querySelector('dialog') as HTMLElement;
    expect(dialog.textContent).toContain('Error details');
    expect(dialog.textContent).toContain('IllegalStateException');
    expect(dialog.textContent).toContain('None');
    expect(() => buttonNamed(dialog, 'Show everything')).toThrow();

    buttonNamed(dialog, 'Close').click();
    await settle(fixture);
    expect(root(fixture).querySelector('dialog')).toBeNull();
  });

  it('says when an entry could not be read', async () => {
    const fixture = await render();
    root(fixture).querySelectorAll<HTMLButtonElement>('.entry')[0].click();
    http.expectOne('/api/admin/logs/e1').flush(null, { status: 404, statusText: 'Not Found' });
    await settle(fixture);
    expect(root(fixture).querySelector('dialog [role="alert"]')).not.toBeNull();
  });

  describe('download', () => {
    let clicked: string[];

    beforeEach(() => {
      clicked = [];
      Object.assign(URL, {
        createObjectURL: vi.fn(() => 'blob:logs'),
        revokeObjectURL: vi.fn(),
      });
      vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
        this: HTMLAnchorElement,
      ) {
        clicked.push(this.download);
      });
    });

    afterEach(() => vi.restoreAllMocks());

    it('downloads what the filters show as a text file, and says when it was cut short', async () => {
      const fixture = await render();

      buttonNamed(root(fixture), 'Text file').click();
      const request = http.expectOne((r) => r.url === '/api/admin/logs/export');
      expect(request.request.method).toBe('POST');
      expect(request.request.params.get('format')).toBe('TEXT');
      expect(request.request.params.get('from')).toBe('2026-12-13T09:00:00.000Z');
      expect(request.request.responseType).toBe('blob');
      expect(buttonNamed(root(fixture), 'JSON file').disabled).toBe(false);
      request.flush(new Blob(['lines']), { headers: { 'X-Log-Export-Truncated': 'true' } });
      await settle(fixture);
      // The download is now a change to logging: the list is read again.
      http.expectOne('/api/admin/logs/settings').flush(SETTINGS);
      await settle(fixture);

      expect(clicked).toEqual(['budget-owl-logs-2026-12-27T09-00-00Z.txt']);
      expect(text(fixture)).toContain('Only the newest 5,000 entries were included.');
    });

    it('downloads JSON, and says nothing about a whole file', async () => {
      const fixture = await render();

      buttonNamed(root(fixture), 'JSON file').click();
      const request = http.expectOne((r) => r.url === '/api/admin/logs/export');
      expect(request.request.params.get('format')).toBe('JSON');
      request.flush(new Blob(['[]']));
      await settle(fixture);
      http.expectOne('/api/admin/logs/settings').flush(SETTINGS);
      await settle(fixture);

      expect(clicked).toEqual(['budget-owl-logs-2026-12-27T09-00-00Z.json']);
      expect(text(fixture)).not.toContain('Only the newest');
    });

    it('says another download is still running, and nothing failed', async () => {
      const fixture = await render();

      buttonNamed(root(fixture), 'Text file').click();
      http
        .expectOne((r) => r.url === '/api/admin/logs/export')
        .flush(new Blob([]), { status: 409, statusText: 'Conflict' });
      await settle(fixture);

      expect(clicked).toEqual([]);
      expect(text(fixture)).toContain('Another download is still running. Try again in a moment.');
      expect(text(fixture)).not.toContain("Couldn't download the logs.");
    });

    it('says when the download failed', async () => {
      const fixture = await render();

      buttonNamed(root(fixture), 'Text file').click();
      http
        .expectOne((r) => r.url === '/api/admin/logs/export')
        .flush(new Blob([]), { status: 500, statusText: 'Server Error' });
      await settle(fixture);

      expect(clicked).toEqual([]);
      expect(text(fixture)).toContain("Couldn't download the logs. Try again.");
    });
  });

  describe('log settings', () => {
    it('shows each area with its level, and how long Debug lasts', async () => {
      const fixture = await render();

      const words = text(fixture);
      expect(words).toContain('The whole app');
      expect(words).toMatch(/Debug until \S.*, then back to normal/);
      expect(words).toContain('1,200');
      expect(words).toContain('532.5 kB');
      expect(words).toContain('200,000');
      expect(words).not.toContain('Entries skipped while busy');
      // Apply only once a level is chosen.
      expect(() => buttonNamed(root(fixture), 'Apply')).toThrow();
      // Back to normal only where something is changed.
      expect(
        Array.from(root(fixture).querySelectorAll('button')).filter((b) =>
          b.textContent?.includes('Back to normal'),
        ),
      ).toHaveLength(1);
      // The order the API sent.
      const titles = Array.from(root(fixture).querySelectorAll('app-log-level-row .row-title')).map(
        (title) => title.textContent?.trim(),
      );
      expect(titles).toEqual(['The whole app', 'Bank sync', 'Imports']);
    });

    it('says how many entries were skipped, when there were any', async () => {
      const fixture = await render(page([]), {
        ...SETTINGS,
        storage: { ...SETTINGS.storage, droppedSinceStart: 42, oldestAt: null },
      });
      expect(text(fixture)).toContain('Entries skipped while busy');
      expect(text(fixture)).toContain('42');
      expect(text(fixture)).toContain('None yet');
    });

    it('turns an area up to Debug for the chosen hours', async () => {
      const fixture = await render();

      select(fixture, 'log-level-IMPORTS', 'DEBUG');
      await settle(fixture);
      const duration = root(fixture).querySelector<HTMLSelectElement>('#log-duration-IMPORTS');
      expect(duration).not.toBeNull();
      expect(Array.from(duration?.options ?? []).map((o) => o.textContent?.trim())).toEqual([
        '1 hour',
        '4 hours',
        '24 hours',
      ]);
      // The default is the server's.
      expect(duration?.selectedOptions[0].textContent?.trim()).toBe('24 hours');
      if (duration) {
        duration.selectedIndex = 1;
        duration.dispatchEvent(new Event('change'));
      }
      const row = root(fixture).querySelectorAll('app-log-level-row')[2] as HTMLElement;
      buttonNamed(row, 'Apply').click();

      const put = http.expectOne({ method: 'PUT', url: '/api/admin/logs/levels/IMPORTS' });
      expect(put.request.body).toEqual({ level: 'DEBUG', durationHours: 4 });
      put.flush(SETTINGS);
      await settle(fixture);
      expect(text(fixture)).toContain('Saved.');
    });

    it('offers Info, Debug and Trace only: nothing quieter than Info', async () => {
      const fixture = await render();
      const level = root(fixture).querySelector<HTMLSelectElement>('#log-level-APP');
      expect(Array.from(level?.options ?? []).map((o) => o.value)).toEqual([
        'INFO',
        'DEBUG',
        'TRACE',
      ]);
      expect(Array.from(level?.options ?? []).map((o) => o.textContent?.trim())).toEqual([
        'Info',
        'Debug',
        'Trace',
      ]);
    });

    it('sends no duration for Info, and says a refused save failed', async () => {
      const fixture = await render();
      select(fixture, 'log-level-BANK_SYNC', 'INFO');
      await settle(fixture);
      expect(root(fixture).querySelector('#log-duration-BANK_SYNC')).toBeNull();
      const row = root(fixture).querySelectorAll('app-log-level-row')[1] as HTMLElement;
      buttonNamed(row, 'Apply').click();
      const put = http.expectOne({ method: 'PUT', url: '/api/admin/logs/levels/BANK_SYNC' });
      expect(put.request.body).toEqual({ level: 'INFO' });
      put.flush(null, { status: 500, statusText: 'Server Error' });
      await settle(fixture);
      expect(text(fixture)).toContain("Couldn't save. Try again.");
    });

    it('lists the changes to logging: what, who and when, newest first', async () => {
      const fixture = await render();

      const items = Array.from(root(fixture).querySelectorAll('app-log-changes li')).map(
        (li) =>
          `${li.querySelector('.row-title')?.textContent?.trim()} | ${li.querySelector('time')?.textContent?.trim()}`,
      );
      expect(items).toHaveLength(5);
      expect(items[0]).toMatch(/^Bank sync set to Debug \| You · Dec 27, /);
      expect(items[1]).toMatch(/^Downloaded as a JSON file \| A removed account · Dec 26, /);
      expect(items[2]).toMatch(/^Logs kept for 30 days \| Grace · /);
      expect(items[3]).toMatch(/^Sign-in and accounts back to normal \| Grace · /);
      expect(items[4]).toMatch(/^A change to logging \| Grace · /);
      expect(text(fixture)).toContain('Changes to logging');
      expect(root(fixture).querySelector('app-log-changes time')?.getAttribute('datetime')).toBe(
        '2026-12-27T09:30:00Z',
      );
    });

    it('says there are no changes yet, and copes with a server that sends no list', async () => {
      const { changes: _unused, ...older } = SETTINGS;
      void _unused;
      const fixture = await render(page([]), older);

      expect(text(fixture)).toContain('No changes yet.');
    });

    it('puts an area back to normal', async () => {
      const fixture = await render();
      buttonNamed(root(fixture), 'Back to normal').click();
      const put = http.expectOne({ method: 'PUT', url: '/api/admin/logs/levels/BANK_SYNC' });
      expect(put.request.body).toEqual({ level: 'INFO' });
      put.flush({
        ...SETTINGS,
        levels: SETTINGS.levels.map((l) =>
          l.area === 'BANK_SYNC' ? { ...l, level: 'INFO', expiresAt: null } : l,
        ),
      });
      await settle(fixture);
      expect(text(fixture)).not.toContain('Debug until');
      expect(text(fixture)).not.toContain('Back to normal');
    });

    const days = (fixture: ComponentFixture<LogsPage>): HTMLInputElement => {
      const input = root(fixture).querySelector<HTMLInputElement>('#logs-retention-days');
      if (!input) throw new Error('no days box');
      return input;
    };

    it('saves how many days logs are kept, with the version it read', async () => {
      const fixture = await render();
      expect(days(fixture).value).toBe('14');

      days(fixture).value = '30';
      days(fixture).dispatchEvent(new Event('input'));
      buttonNamed(root(fixture), 'Save').click();
      const patch = http.expectOne({ method: 'PATCH', url: '/api/admin/logs/settings' });
      expect(patch.request.body).toEqual({ retentionDays: 30, version: 3 });
      patch.flush({ ...SETTINGS, retentionDays: 30, version: 4 });
      await settle(fixture);
      expect(text(fixture)).toContain('Saved. Logs are kept for 30 days.');
      expect(days(fixture).value).toBe('30');
    });

    it('refuses a number of days outside the limits before sending it', async () => {
      const fixture = await render();
      days(fixture).value = '91';
      days(fixture).dispatchEvent(new Event('input'));
      buttonNamed(root(fixture), 'Save').click();
      await settle(fixture);
      expect(text(fixture)).toContain('Enter a number of days from 1 to 90.');
      expect(days(fixture).getAttribute('aria-invalid')).toBe('true');

      days(fixture).value = '';
      days(fixture).dispatchEvent(new Event('input'));
      buttonNamed(root(fixture), 'Save').click();
      await settle(fixture);
      expect(text(fixture)).toContain('Enter a number of days from 1 to 90.');
    });

    it('shows the latest when somebody else saved first', async () => {
      const fixture = await render();
      days(fixture).value = '30';
      days(fixture).dispatchEvent(new Event('input'));
      buttonNamed(root(fixture), 'Save').click();
      http
        .expectOne({ method: 'PATCH', url: '/api/admin/logs/settings' })
        .flush({ status: 409, code: 'stale-version' }, { status: 409, statusText: 'Conflict' });
      await settle(fixture);
      http
        .expectOne('/api/admin/logs/settings')
        .flush({ ...SETTINGS, retentionDays: 7, version: 5 });
      await settle(fixture);

      expect(text(fixture)).toContain('Someone else changed this. The latest is shown.');
      expect(days(fixture).value).toBe('7');
    });

    it('says a save failed for any other reason', async () => {
      const fixture = await render();
      buttonNamed(root(fixture), 'Save').click();
      http
        .expectOne({ method: 'PATCH', url: '/api/admin/logs/settings' })
        .flush(null, { status: 500, statusText: 'Server Error' });
      await settle(fixture);
      expect(text(fixture)).toContain("Couldn't save. Try again.");
    });

    it('says the settings could not load, and tries again', async () => {
      configure();
      const fixture = TestBed.createComponent(LogsPage);
      listRequest().flush(page([]));
      http
        .expectOne('/api/admin/logs/settings')
        .flush(null, { status: 503, statusText: 'Unavailable' });
      await settle(fixture);
      expect(root(fixture).querySelector('[role="alert"]')).not.toBeNull();

      buttonNamed(root(fixture), 'Try again').click();
      http.expectOne('/api/admin/logs/settings').flush(SETTINGS);
      await settle(fixture);
      expect(text(fixture)).toContain('Keep logs for');
    });
  });
});
