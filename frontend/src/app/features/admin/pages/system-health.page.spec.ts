import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { I18nService } from '../../../core/i18n/i18n.service';
import { apiError, buttonNamed, settle } from '../../../testing/helpers';
import { AdminService } from '../data/admin.service';
import { SystemHealth } from '../data/health.models';
import { SystemHealthPage } from './system-health.page';

/** A healthy server: a backup from last night, roomy disks, every job worked or is off. */
const HEALTHY: SystemHealth = {
  checkedAt: '2026-12-23T12:00:00Z',
  version: '0.7.0',
  timeZone: 'Europe/London',
  timeZoneChosen: true,
  startedAt: '2026-12-21T08:00:00Z',
  uptimeSeconds: 187_200,
  schema: {
    version: '69',
    description: 'bank connections',
    appliedAt: '2026-12-14T12:00:00Z',
    appliedThisStart: 0,
  },
  database: {
    sizeBytes: 18_874_368,
    postgresVersion: '16.6',
    largestTables: [
      { name: 'transactions', sizeBytes: 4_194_304 },
      { name: 'metal_price_readings', sizeBytes: 1_572_864 },
    ],
    rowCounts: [
      { table: 'TRANSACTIONS', rows: 1284 },
      { table: 'WEB_SESSIONS', rows: 3 },
      { table: 'SOMETHING_NEWER', rows: 9 },
    ],
  },
  databaseDiskVisible: false,
  backup: {
    state: 'RECORDED',
    finishedAt: '2026-12-23T03:00:00Z',
    sizeBytes: 48_213_504,
    encrypted: true,
    label: null,
    databaseDisk: { freeBytes: 40_000_000_000, totalBytes: 100_000_000_000, freePercent: 40 },
    backupDisk: null,
  },
  jobs: [
    {
      key: 'METAL_PRICES',
      everySeconds: 300,
      running: false,
      lastStartedAt: '2026-12-23T11:58:00Z',
      lastFinishedAt: '2026-12-23T11:58:00Z',
      lastResult: 'SKIPPED',
      lastSucceededAt: '2026-12-23T11:58:00Z',
      consecutiveFailures: 0,
    },
    {
      key: 'A_JOB_FROM_LATER',
      everySeconds: 21_600,
      running: false,
      lastStartedAt: null,
      lastFinishedAt: null,
      lastResult: null,
      lastSucceededAt: null,
      consecutiveFailures: 0,
    },
  ],
  warnings: [],
  thresholds: { backupStaleAfterHours: 48, diskFreeWarningPercent: 10 },
};

describe('SystemHealthPage', () => {
  const admin = { health: vi.fn() };

  async function render(answer = of(HEALTHY)): Promise<ComponentFixture<SystemHealthPage>> {
    admin.health.mockReset();
    admin.health.mockReturnValue(answer);
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AdminService, useValue: admin },
      ],
    });
    await TestBed.inject(I18nService).use('en-GB');
    const fixture = TestBed.createComponent(SystemHealthPage);
    await settle(fixture);
    return fixture;
  }

  const text = (fixture: ComponentFixture<SystemHealthPage>): string =>
    (fixture.nativeElement as HTMLElement).textContent?.replace(/\s+/g, ' ') ?? '';

  it('shows the server, the last backup, the database and the jobs', async () => {
    const fixture = await render();

    const page = text(fixture);
    expect(page).toContain('Nothing needs a look right now.');
    expect(page).toContain('0.7.0');
    expect(page).toContain('Running for 2 days');
    expect(page).toContain('Europe/London');
    expect(page).toContain('Version 69');
    expect(page).toContain('48.2 MB');
    expect(page).toContain('40 GB free of 100 GB');
    expect(page).toContain('transactions');
    expect(page).toContain('4.2 MB');
    expect(page).toContain('Transactions');
    expect(page).toContain('1,284');
    expect(page).toContain('Live metal prices');
    expect(page).toContain('Every 5 minutes');
    expect(page).toContain('Off');
    // A disk the script could not read is said to be unknown, not guessed at.
    expect(page).toContain('Not recorded');
  });

  it.each([
    ['MANAGED', 'Kept by this server'],
    ['ENVIRONMENT', 'From the server’s settings file'],
    ['UNAVAILABLE', 'Unavailable. The server’s log says why'],
  ])('says where the connections key comes from (%s), and never the key', async (source, said) => {
    const fixture = await render(of({ ...HEALTHY, connectionsKeySource: source }));

    const fact = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-testid="health-connections-key"]',
    );
    expect(fact?.textContent).toContain('Connections key');
    expect(fact?.textContent).toContain(said);
  });

  it('warns under the key when stored rows need another key, or the key file is unused', async () => {
    const fixture = await render(
      of({
        ...HEALTHY,
        connectionsKeySource: 'ENVIRONMENT',
        connectionsKeyWarnings: ['STORED_UNREADABLE', 'FILE_UNUSED', 'SOMETHING_NEWER'],
      }),
    );

    const fact = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-testid="health-connections-key"]',
    );
    expect(fact?.textContent).toContain(
      'Some saved connections need a key this server doesn’t have.',
    );
    expect(fact?.textContent).toContain('The key in the settings file is used');
    expect(fact?.querySelectorAll('.key-warning')).toHaveLength(2);
  });

  it('says nothing about the key for a server that sends no source, or one it does not know', async () => {
    for (const health of [HEALTHY, { ...HEALTHY, connectionsKeySource: 'SOMEWHERE_NEW' }]) {
      const fixture = await render(of(health));
      expect(
        (fixture.nativeElement as HTMLElement).querySelector(
          '[data-testid="health-connections-key"]',
        ),
      ).toBeNull();
    }
  });

  it('names a job or a count it has never heard of without showing its raw key', async () => {
    const fixture = await render();

    const page = text(fixture);
    expect(page).toContain('A background job');
    expect(page).toContain('Not run yet');
    expect(page).toContain('Other rows');
    expect(page).not.toContain('A_JOB_FROM_LATER');
    expect(page).not.toContain('SOMETHING_NEWER');
  });

  it('words each cue the server gives, with its threshold or its job', async () => {
    const fixture = await render(
      of({
        ...HEALTHY,
        warnings: [
          { code: 'BACKUP_OLD', job: null },
          { code: 'DATABASE_DISK_LOW', job: null },
          { code: 'JOB_FAILED', job: 'NET_WORTH_HISTORY' },
          { code: 'A_CUE_FROM_A_NEWER_SERVER', job: null },
        ],
      }),
    );

    const page = text(fixture);
    expect(page).toContain('Worth a look');
    expect(page).toContain('The last backup is more than 2 days old.');
    expect(page).toContain("The database's disk had less than 10% free at the last backup.");
    expect(page).toContain('Net worth history did not finish its last run cleanly.');
    expect(page).toContain('Something on this server is worth a look.');
    expect(page).not.toContain('Nothing needs a look');
  });

  it('points at a failed backup at once, with when and at which stage', async () => {
    const fixture = await render(
      of({
        ...HEALTHY,
        backup: {
          ...HEALTHY.backup,
          lastFailure: { failedAt: '2026-12-23T03:00:40Z', reason: 'dump' },
        },
        warnings: [{ code: 'BACKUP_FAILED', job: null, at: '2026-12-23T03:00:40Z' }],
      }),
    );

    const page = text(fixture);
    expect(page).toContain('The last backup failed at');
    expect(page).toContain('Run deploy/backup.sh to see why.');
    expect(page).toContain('Last attempt');
    expect(page).toContain('The database could not be copied.');
    expect(page).not.toContain('Nothing needs a look');
  });

  it('shows no failed attempt when the server reports none, or predates the field', async () => {
    const fixture = await render();

    expect(text(fixture)).not.toContain('Last attempt');
  });

  it('says plainly when there is no backup record, and why disk space is missing', async () => {
    const fixture = await render(
      of({
        ...HEALTHY,
        backup: {
          state: 'NONE',
          finishedAt: null,
          sizeBytes: null,
          encrypted: null,
          label: null,
          databaseDisk: null,
          backupDisk: null,
        },
        warnings: [{ code: 'NO_BACKUP_RECORD', job: null }],
      }),
    );

    const page = text(fixture);
    expect(page).toContain('No backup record');
    expect(page).toContain("The app can't see the database's disk");
  });

  it('reads again on Refresh and changes nothing', async () => {
    const fixture = await render();

    buttonNamed(fixture.nativeElement, 'Refresh').click();
    await settle(fixture);

    expect(admin.health).toHaveBeenCalledTimes(2);
    // There is no other control on the page: nothing to switch, nothing to send.
    const buttons = (fixture.nativeElement as HTMLElement).querySelectorAll('button, input');
    expect(buttons.length).toBe(1);
  });

  it('shows a refusal translated, with a way to try again', async () => {
    const fixture = await render(throwError(() => apiError(403, 'not-instance-admin')));

    expect(text(fixture)).toContain('Only the instance administrator');
    expect(buttonNamed(fixture.nativeElement, 'Try again')).toBeTruthy();
  });

  it('holds no figure of anybody’s money', async () => {
    const fixture = await render();

    expect(text(fixture)).not.toMatch(/[$€£¥]/);
  });
});
