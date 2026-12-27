import {
  HealthJob,
  failureReasonKey,
  jobNameKey,
  jobResultIsBad,
  jobResultKey,
  rowCountKey,
  warningKey,
} from './health.models';

const JOB: HealthJob = {
  key: 'NET_WORTH_HISTORY',
  everySeconds: 180,
  running: false,
  lastStartedAt: '2026-12-23T11:58:00Z',
  lastFinishedAt: '2026-12-23T11:58:01Z',
  lastResult: 'SUCCEEDED',
  lastSucceededAt: '2026-12-23T11:58:01Z',
  consecutiveFailures: 0,
};

describe('health labels', () => {
  it('names the jobs it knows, and a generic name for one a newer server adds', () => {
    expect(jobNameKey('NET_WORTH_HISTORY')).toBe('health.job.NET_WORTH_HISTORY');
    expect(jobNameKey('BANK_SYNC')).toBe('health.job.BANK_SYNC');
    expect(jobNameKey('INVESTMENT_PRICES')).toBe('health.job.INVESTMENT_PRICES');
    expect(jobNameKey('LOG_PURGE')).toBe('health.job.LOG_PURGE');
    expect(jobNameKey('SOMETHING_NEW')).toBe('health.job.unknown');
    expect(jobNameKey('__proto__')).toBe('health.job.unknown');
  });

  it('reads a run as running, not yet, or its result', () => {
    expect(jobResultKey(JOB)).toBe('health.result.SUCCEEDED');
    expect(jobResultKey({ ...JOB, running: true })).toBe('health.result.running');
    expect(jobResultKey({ ...JOB, lastResult: null })).toBe('health.result.notYet');
    expect(jobResultKey({ ...JOB, lastResult: 'SOMETHING_NEW' })).toBe('health.result.unknown');
  });

  it('draws the eye only to a run that failed, whole or in part', () => {
    expect(jobResultIsBad({ ...JOB, lastResult: 'FAILED' })).toBe(true);
    expect(jobResultIsBad({ ...JOB, lastResult: 'PARTLY_FAILED' })).toBe(true);
    expect(jobResultIsBad({ ...JOB, lastResult: 'SKIPPED' })).toBe(false);
    expect(jobResultIsBad({ ...JOB, lastResult: 'FAILED', running: true })).toBe(false);
  });

  it('words counts and cues it does not know rather than showing their codes', () => {
    expect(rowCountKey('TRANSACTIONS')).toBe('health.rows.TRANSACTIONS');
    expect(rowCountKey('NEW_TABLE')).toBe('health.rows.unknown');
    expect(warningKey('BACKUP_OLD')).toBe('health.warning.BACKUP_OLD');
    expect(warningKey('NEW_CUE')).toBe('health.warning.unknown');
  });

  it('words a failed attempt by its stage, and a stage it does not know generically', () => {
    expect(failureReasonKey('dump')).toBe('health.failure.dump');
    expect(failureReasonKey('rotation')).toBe('health.failure.rotation');
    expect(failureReasonKey('something-newer')).toBe('health.failure.unknown');
    expect(failureReasonKey('__proto__')).toBe('health.failure.unknown');
    expect(warningKey('BACKUP_FAILED')).toBe('health.warning.BACKUP_FAILED');
  });
});
