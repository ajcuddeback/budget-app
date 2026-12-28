import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import {
  DEFAULT_FILTERS,
  areaKey,
  exportFileName,
  isLogLevel,
  levelIsLoud,
  levelKey,
  logQueryParams,
  oneRequestFilters,
  presetRange,
  takesDuration,
} from './logs.models';
import { LOG_PAGE_SIZE, LogsService } from './logs.service';

const RANGE = { from: '2026-12-13T09:00:00.000Z', to: '2026-12-27T09:00:00.000Z' };

describe('log filters', () => {
  it('sends the window and nothing else by default', () => {
    expect(logQueryParams(DEFAULT_FILTERS, RANGE)).toEqual(RANGE);
  });

  it('sends the level, the area, a trimmed search and a correlation id when set', () => {
    expect(
      logQueryParams(
        { time: 'DAY', level: 'WARN', area: 'BANK_SYNC', q: '  sync  ', correlationId: 'ab-12' },
        RANGE,
      ),
    ).toEqual({ ...RANGE, level: 'WARN', area: 'BANK_SYNC', q: 'sync', correlationId: 'ab-12' });
  });

  it('never sends a search longer than the API takes, or a correlation id it would refuse', () => {
    const params = logQueryParams(
      { ...DEFAULT_FILTERS, q: 'x'.repeat(150), correlationId: 'not/an id' },
      RANGE,
    );
    expect(params['q']).toHaveLength(100);
    expect(params).not.toHaveProperty('correlationId');
    expect(logQueryParams({ ...DEFAULT_FILTERS, q: '   ' }, RANGE)).not.toHaveProperty('q');
  });

  it('works out each preset back from now', () => {
    const now = new Date('2026-12-27T09:00:00Z');
    expect(presetRange('HOUR', now)).toEqual({
      from: '2026-12-27T08:00:00.000Z',
      to: '2026-12-27T09:00:00.000Z',
    });
    expect(presetRange('DAY', now).from).toBe('2026-12-26T09:00:00.000Z');
    expect(presetRange('FORTNIGHT', now).from).toBe('2026-12-13T09:00:00.000Z');
    expect(presetRange('MONTH', now).from).toBe('2026-11-27T09:00:00.000Z');
    expect(presetRange('QUARTER', now).from).toBe('2026-09-28T09:00:00.000Z');
  });

  it('shows one request across the widest window, with nothing else narrowing it', () => {
    expect(oneRequestFilters('4f2c')).toEqual({
      time: 'QUARTER',
      level: 'ALL',
      area: 'ALL',
      q: '',
      correlationId: '4f2c',
    });
  });
});

describe('log words', () => {
  it('names the levels and areas it knows, and leaves a newer one to be shown as it came', () => {
    expect(levelKey('WARN')).toBe('logs.level.WARN');
    expect(levelKey('FATAL')).toBeNull();
    expect(levelKey('__proto__')).toBeNull();
    expect(areaKey('APP')).toBe('logs.area.APP');
    expect(areaKey('FRAMEWORK')).toBe('logs.area.FRAMEWORK');
    expect(areaKey('SOMETHING_NEW')).toBeNull();
  });

  it('knows which levels expire and which draw the eye', () => {
    expect(takesDuration('DEBUG')).toBe(true);
    expect(takesDuration('TRACE')).toBe(true);
    expect(takesDuration('INFO')).toBe(false);
    expect(levelIsLoud('ERROR')).toBe(true);
    expect(levelIsLoud('WARN')).toBe(true);
    expect(levelIsLoud('INFO')).toBe(false);
    expect(isLogLevel('TRACE')).toBe(true);
    expect(isLogLevel('VERBOSE')).toBe(false);
  });

  it('names the file itself, safe for every file system', () => {
    const now = new Date('2026-12-27T09:00:14.123Z');
    expect(exportFileName('TEXT', now)).toBe('budget-owl-logs-2026-12-27T09-00-14Z.txt');
    expect(exportFileName('JSON', now)).toBe('budget-owl-logs-2026-12-27T09-00-14Z.json');
  });
});

describe('LogsService', () => {
  let service: LogsService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(LogsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('asks for a page with the filters, the page number and fifty a page', async () => {
    const answer = firstValueFrom(service.list({ ...RANGE, level: 'WARN' }, 2));
    const request = http.expectOne((r) => r.url === '/api/admin/logs');
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('level')).toBe('WARN');
    expect(request.request.params.get('from')).toBe(RANGE.from);
    expect(request.request.params.get('page')).toBe('2');
    expect(request.request.params.get('size')).toBe(String(LOG_PAGE_SIZE));
    request.flush({ content: [], page: 2, size: 50, totalElements: 0, totalPages: 0, ...RANGE });
    expect((await answer).page).toBe(2);
  });

  it('asks for one entry by its id, kept to a path segment', () => {
    void firstValueFrom(service.entry('a/b'));
    http.expectOne('/api/admin/logs/a%2Fb').flush({});
  });

  it('fetches the export as a blob and reads the truncated header', async () => {
    const answer = firstValueFrom(service.export(RANGE, 'JSON'));
    const request = http.expectOne((r) => r.url === '/api/admin/logs/export');
    // A POST with no body: it writes the audit trail, so it must be one CSRF covers.
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toBeNull();
    expect(request.request.params.get('format')).toBe('JSON');
    expect(request.request.params.get('from')).toBe(RANGE.from);
    expect(request.request.responseType).toBe('blob');
    request.flush(new Blob(['[]']), { headers: { 'X-Log-Export-Truncated': 'true' } });
    const result = await answer;
    expect(result.truncated).toBe(true);
    expect(result.file).toBeInstanceOf(Blob);
  });

  it('sends the CSRF token with the export, as the XSRF interceptor does for any write', () => {
    document.cookie = 'XSRF-TOKEN=fixture-token; path=/';
    try {
      void firstValueFrom(service.export(RANGE, 'TEXT'));
      const request = http.expectOne((r) => r.url === '/api/admin/logs/export');
      expect(request.request.headers.get('X-XSRF-TOKEN')).toBe('fixture-token');
      request.flush(new Blob(['line']));
    } finally {
      document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
    }
  });

  it('says an export without the header is whole', async () => {
    const answer = firstValueFrom(service.export(RANGE, 'TEXT'));
    http.expectOne((r) => r.url === '/api/admin/logs/export').flush(new Blob(['line']));
    expect((await answer).truncated).toBe(false);
  });

  it('reads and writes the settings and a level', () => {
    void firstValueFrom(service.settings());
    http.expectOne({ method: 'GET', url: '/api/admin/logs/settings' }).flush({});

    void firstValueFrom(service.updateSettings({ retentionDays: 30, version: 3 }));
    const patch = http.expectOne({ method: 'PATCH', url: '/api/admin/logs/settings' });
    expect(patch.request.body).toEqual({ retentionDays: 30, version: 3 });
    patch.flush({});

    void firstValueFrom(service.setLevel('BANK_SYNC', { level: 'DEBUG', durationHours: 4 }));
    const put = http.expectOne({ method: 'PUT', url: '/api/admin/logs/levels/BANK_SYNC' });
    expect(put.request.body).toEqual({ level: 'DEBUG', durationHours: 4 });
    put.flush({});
  });
});
