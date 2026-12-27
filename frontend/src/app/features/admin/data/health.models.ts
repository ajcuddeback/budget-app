/**
 * System health (docs/features/system-health.md, ADR-0070): `GET /api/admin/health`.
 * `HealthResponses.java` is the contract these mirror.
 *
 * **No money, no secret, nothing that names the machine.** Sizes are bytes and counts are rows —
 * plain numbers, which is fine because they are not amounts (ADR-0006 is about money).
 */
import { MessageKey } from '../../../core/i18n/messages';

export interface SystemHealth {
  checkedAt: string;
  version: string;
  /** The zone "today" is read in (ADR-0053). `UTC` until somebody chooses one. */
  timeZone: string;
  timeZoneChosen: boolean;
  startedAt: string;
  uptimeSeconds: number;
  /** The last migration, as Flyway left it at start-up. `null` when it was not recorded. */
  schema: HealthSchema | null;
  database: HealthDatabase;
  /** `false`: the api cannot see the database's disk; the backup record carries the figure. */
  databaseDiskVisible: boolean;
  backup: HealthBackup;
  jobs: HealthJob[];
  warnings: HealthWarning[];
  thresholds: { backupStaleAfterHours: number; diskFreeWarningPercent: number };
  /**
   * Where the connections key came from (ADR-0077): `ENVIRONMENT`, `MANAGED` or `UNAVAILABLE`.
   * Never the key. Absent from a server older than 0.8.0.
   */
  connectionsKeySource?: string;
  /** What is wrong with the key, if anything: `STORED_UNREADABLE`, `FILE_UNUSED` (ADR-0077). */
  connectionsKeyWarnings?: string[];
}

/** A key warning's words, or `null` for a code this client does not know. */
export function connectionsKeyWarningKey(code: string): MessageKey | null {
  switch (code) {
    case 'STORED_UNREADABLE':
      return 'bank.keyWarning.STORED_UNREADABLE';
    case 'FILE_UNUSED':
      return 'bank.keyWarning.FILE_UNUSED';
    default:
      return null;
  }
}

export interface HealthSchema {
  version: string;
  description: string;
  appliedAt: string | null;
  appliedThisStart: number;
}

export interface HealthDatabase {
  sizeBytes: number;
  postgresVersion: string | null;
  largestTables: { name: string; sizeBytes: number }[];
  rowCounts: { table: string; rows: number }[];
}

export interface HealthDisk {
  freeBytes: number;
  totalBytes: number;
  freePercent: number;
}

export interface HealthBackup {
  state: 'RECORDED' | 'NONE' | 'UNREADABLE' | string;
  finishedAt: string | null;
  sizeBytes: number | null;
  encrypted: boolean | null;
  label: string | null;
  databaseDisk: HealthDisk | null;
  backupDisk: HealthDisk | null;
  /**
   * The latest attempt, when it failed after the last good backup (ADR-0070). Absent from a server
   * that predates it.
   */
  lastFailure?: HealthFailure | null;
}

/** A backup attempt that did not finish: when, and at which stage — a fixed word, never a message. */
export interface HealthFailure {
  failedAt: string;
  reason: string;
}

export interface HealthJob {
  key: string;
  everySeconds: number;
  running: boolean;
  lastStartedAt: string | null;
  lastFinishedAt: string | null;
  lastResult: 'SUCCEEDED' | 'PARTLY_FAILED' | 'FAILED' | 'SKIPPED' | string | null;
  lastSucceededAt: string | null;
  consecutiveFailures: number;
}

export interface HealthWarning {
  code: string;
  /** The job's key, for `JOB_FAILED` and `JOB_OVERDUE`. */
  job: string | null;
  /** When it happened, for `BACKUP_FAILED`. Absent from a server that predates it. */
  at?: string | null;
}

const JOB_NAME: Readonly<Record<string, MessageKey>> = {
  METAL_PRICES: 'health.job.METAL_PRICES',
  METAL_PRICE_COMPRESSION: 'health.job.METAL_PRICE_COMPRESSION',
  NET_WORTH_HISTORY: 'health.job.NET_WORTH_HISTORY',
  IDEMPOTENCY_PURGE: 'health.job.IDEMPOTENCY_PURGE',
  BANK_SYNC: 'health.job.BANK_SYNC',
  INVESTMENT_PRICES: 'health.job.INVESTMENT_PRICES',
  VEHICLE_ESTIMATES: 'health.job.VEHICLE_ESTIMATES',
  NOTIFICATIONS: 'health.job.NOTIFICATIONS',
  LOG_PURGE: 'health.job.LOG_PURGE',
};

/**
 * Where the connections key came from, in words (ADR-0077); `null` for a server that sends none,
 * or a source this client does not know, so nothing is said rather than something wrong.
 */
export function connectionsKeySourceKey(source: string | undefined): MessageKey | null {
  switch (source) {
    case 'MANAGED':
      return 'health.connectionsKey.MANAGED';
    case 'ENVIRONMENT':
      return 'health.connectionsKey.ENVIRONMENT';
    case 'UNAVAILABLE':
      return 'health.connectionsKey.UNAVAILABLE';
    default:
      return null;
  }
}

/**
 * A job's name. A job registers itself on the server, so a newer server can list
 * one this client has never heard of: it gets a generic name, never a blank or a raw key.
 */
export function jobNameKey(key: string): MessageKey {
  return Object.hasOwn(JOB_NAME, key) ? JOB_NAME[key] : 'health.job.unknown';
}

const RESULT: Readonly<Record<string, MessageKey>> = {
  SUCCEEDED: 'health.result.SUCCEEDED',
  PARTLY_FAILED: 'health.result.PARTLY_FAILED',
  FAILED: 'health.result.FAILED',
  SKIPPED: 'health.result.SKIPPED',
};

/** How the job's last run went, in words; running and never-run are states of their own. */
export function jobResultKey(job: HealthJob): MessageKey {
  if (job.running) {
    return 'health.result.running';
  }
  if (job.lastResult === null) {
    return 'health.result.notYet';
  }
  return Object.hasOwn(RESULT, job.lastResult) ? RESULT[job.lastResult] : 'health.result.unknown';
}

/** A result worth drawing the eye to. */
export function jobResultIsBad(job: HealthJob): boolean {
  return !job.running && (job.lastResult === 'FAILED' || job.lastResult === 'PARTLY_FAILED');
}

const COUNTED: Readonly<Record<string, MessageKey>> = {
  TRANSACTIONS: 'health.rows.TRANSACTIONS',
  DEBT_PAYMENTS: 'health.rows.DEBT_PAYMENTS',
  NET_WORTH_POINTS: 'health.rows.NET_WORTH_POINTS',
  METAL_PRICE_READINGS: 'health.rows.METAL_PRICE_READINGS',
  WEB_SESSIONS: 'health.rows.WEB_SESSIONS',
  PHONE_SIGN_INS: 'health.rows.PHONE_SIGN_INS',
};

export function rowCountKey(table: string): MessageKey {
  return Object.hasOwn(COUNTED, table) ? COUNTED[table] : 'health.rows.unknown';
}

const WARNING: Readonly<Record<string, MessageKey>> = {
  BACKUP_FAILED: 'health.warning.BACKUP_FAILED',
  NO_BACKUP_RECORD: 'health.warning.NO_BACKUP_RECORD',
  BACKUP_UNREADABLE: 'health.warning.BACKUP_UNREADABLE',
  BACKUP_OLD: 'health.warning.BACKUP_OLD',
  DATABASE_DISK_LOW: 'health.warning.DATABASE_DISK_LOW',
  BACKUP_DISK_LOW: 'health.warning.BACKUP_DISK_LOW',
  JOB_FAILED: 'health.warning.JOB_FAILED',
  JOB_OVERDUE: 'health.warning.JOB_OVERDUE',
};

/** The sentence for a cue. One this client does not know still says something is worth a look. */
export function warningKey(code: string): MessageKey {
  return Object.hasOwn(WARNING, code) ? WARNING[code] : 'health.warning.unknown';
}

const FAILURE: Readonly<Record<string, MessageKey>> = {
  settings: 'health.failure.settings',
  database: 'health.failure.database',
  dump: 'health.failure.dump',
  check: 'health.failure.check',
  sign: 'health.failure.sign',
  rotation: 'health.failure.rotation',
};

/** Why a backup attempt stopped, from the script's stage word; a newer word still says something. */
export function failureReasonKey(reason: string): MessageKey {
  return Object.hasOwn(FAILURE, reason) ? FAILURE[reason] : 'health.failure.unknown';
}
