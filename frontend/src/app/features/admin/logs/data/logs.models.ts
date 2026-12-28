/**
 * Admin → Logs (docs/features/logs.md, ADR-0090): the server's own log, kept for a set number of
 * days, read by the instance administrator.
 *
 * **Everything here is untrusted text.** A message, a logger name or an exception summary is what
 * the server wrote, after redaction — the page renders it with interpolation and nothing else.
 * Levels and areas are typed as `string` where the server sends them, so a newer server's word is
 * shown as it came rather than breaking the page.
 */
import { MessageKey } from '../../../../core/i18n/messages';

export const LOG_LEVELS = ['ERROR', 'WARN', 'INFO', 'DEBUG', 'TRACE'] as const;
export type LogLevel = (typeof LOG_LEVELS)[number];

/**
 * What a level can be set to: Info (normal), or more detail for a while. Never quieter than Info —
 * the server refuses Warn and Error, so nobody can quieten the lines that say what they did.
 */
export const SETTABLE_LOG_LEVELS = ['INFO', 'DEBUG', 'TRACE'] as const;
export type SettableLogLevel = (typeof SETTABLE_LOG_LEVELS)[number];

/** The eight filter areas (rule 4), in the order the page offers them. */
export const LOG_AREAS = [
  'BANK_SYNC',
  'IMPORTS',
  'AUTH',
  'DEBT',
  'PLANNER',
  'WEB_REQUESTS',
  'OTHER',
  'FRAMEWORK',
] as const;
export type LogArea = (typeof LOG_AREAS)[number];

/** The time presets, newest end always now. `FORTNIGHT` is the server's own default. */
export const TIME_PRESETS = ['HOUR', 'DAY', 'FORTNIGHT', 'MONTH', 'QUARTER'] as const;
export type TimePreset = (typeof TIME_PRESETS)[number];

const PRESET_HOURS: Readonly<Record<TimePreset, number>> = {
  HOUR: 1,
  DAY: 24,
  FORTNIGHT: 14 * 24,
  MONTH: 30 * 24,
  QUARTER: 90 * 24,
};

/** The minimum-level choices. `ALL` sends no `level` at all. `TRACE` and above is everything. */
export const LEVEL_FILTERS = ['ALL', 'DEBUG', 'INFO', 'WARN', 'ERROR'] as const;
export type LevelFilter = (typeof LEVEL_FILTERS)[number];

/** What the API's `q` takes (1–100 characters). */
export const SEARCH_MAX_LENGTH = 100;

/** What the API's `correlationId` takes. Anything else is never put in a URL. */
const CORRELATION_ID = /^[A-Za-z0-9-]{1,64}$/;

export interface LogEntry {
  id: string;
  loggedAt: string;
  level: string;
  area: string;
  logger: string;
  thread: string;
  message: string;
  hasException: boolean;
  correlationId: string | null;
}

export interface LogEntryDetail extends LogEntry {
  exception: string | null;
  householdId: string | null;
}

export interface LogPage {
  content: LogEntry[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  from: string;
  to: string;
}

export interface LogLevelSetting {
  /** `APP` or one of the six named areas. */
  area: string;
  level: string;
  defaultLevel: string;
  /** When a `DEBUG` or `TRACE` setting falls back by itself; `null` for the others. */
  expiresAt: string | null;
  changedAt: string | null;
}

export interface LogStorage {
  rows: number;
  oldestAt: string | null;
  bytes: number;
  maxRows: number;
  droppedSinceStart: number;
}

/** One change to logging (who, what, when), newest first. Kept for a year by the server. */
export interface LogChange {
  occurredAt: string;
  /** `LOG_LEVEL_CHANGED`, `LOG_RETENTION_CHANGED` or `LOGS_DOWNLOADED`; a newer server may add one. */
  action: string;
  /** The account's name, or `null` once the account is gone. */
  actorName: string | null;
  byYou: boolean;
  area: string | null;
  level: string | null;
  expiresAt: string | null;
  retentionDays: number | null;
  format: string | null;
}

export interface LogSettings {
  retentionDays: number;
  minRetentionDays: number;
  maxRetentionDays: number;
  /** `APP` then the six areas, in that order, always. */
  levels: LogLevelSetting[];
  debugDurationsHours: number[];
  defaultDebugDurationHours: number;
  maxDebugDurationHours: number;
  storage: LogStorage;
  version: number;
  /** The newest changes to logging. Optional on the wire, so its absence reads as none. */
  changes?: LogChange[];
}

export interface UpdateLogSettingsRequest {
  retentionDays: number;
  version: number;
}

export interface SetLogLevelRequest {
  level: SettableLogLevel;
  /** Only for `DEBUG` and `TRACE`; the server ignores it otherwise. */
  durationHours?: number;
}

/** What the page's filters say. `correlationId` is set only by "Show everything from this request". */
export interface LogFilters {
  time: TimePreset;
  level: LevelFilter;
  area: LogArea | 'ALL';
  q: string;
  correlationId: string | null;
}

export const DEFAULT_FILTERS: LogFilters = {
  time: 'FORTNIGHT',
  level: 'ALL',
  area: 'ALL',
  q: '',
  correlationId: null,
};

/** One request's story: the widest range, and nothing else narrowing it. */
export function oneRequestFilters(correlationId: string): LogFilters {
  return { ...DEFAULT_FILTERS, time: 'QUARTER', correlationId };
}

/** The window a preset names, ending at `now`. Fixed when the filters change, so paging is stable. */
export function presetRange(preset: TimePreset, now: Date): { from: string; to: string } {
  const to = now.getTime();
  return {
    from: new Date(to - PRESET_HOURS[preset] * 3_600_000).toISOString(),
    to: new Date(to).toISOString(),
  };
}

/**
 * The documented query parameters for `GET /api/admin/logs` and `POST /export`, and nothing else.
 * An empty search and a correlation id the API would refuse are left out rather than sent.
 */
export function logQueryParams(
  filters: LogFilters,
  range: { from: string; to: string },
): Record<string, string> {
  const params: Record<string, string> = { from: range.from, to: range.to };
  if (filters.level !== 'ALL') {
    params['level'] = filters.level;
  }
  if (filters.area !== 'ALL') {
    params['area'] = filters.area;
  }
  const q = filters.q.trim().slice(0, SEARCH_MAX_LENGTH);
  if (q) {
    params['q'] = q;
  }
  if (filters.correlationId && CORRELATION_ID.test(filters.correlationId)) {
    params['correlationId'] = filters.correlationId;
  }
  return params;
}

export function isLogLevel(candidate: string): candidate is LogLevel {
  return (LOG_LEVELS as readonly string[]).includes(candidate);
}

/** One of the levels the picker offers; anything else shows as Info there. */
export function isSettableLogLevel(candidate: string): candidate is SettableLogLevel {
  return (SETTABLE_LOG_LEVELS as readonly string[]).includes(candidate);
}

/** What a change says, as a message key and the words it needs; `null` parts are filled by the page. */
export interface LogChangeWords {
  key: MessageKey;
  area: string | null;
  level: string | null;
  days: number | null;
}

/** The sentence for one change. An action or a shape this page does not know reads as a plain change. */
export function changeWords(change: LogChange): LogChangeWords {
  const none = { area: null, level: null, days: null };
  switch (change.action) {
    case 'LOG_LEVEL_CHANGED':
      if (change.area === null || change.level === null) {
        break;
      }
      return change.level === 'INFO'
        ? { ...none, key: 'logs.changes.levelNormal', area: change.area }
        : { ...none, key: 'logs.changes.level', area: change.area, level: change.level };
    case 'LOG_RETENTION_CHANGED':
      if (change.retentionDays === null) {
        break;
      }
      return { ...none, key: 'logs.changes.retention', days: change.retentionDays };
    case 'LOGS_DOWNLOADED':
      return {
        ...none,
        key: change.format === 'JSON' ? 'logs.changes.downloadJson' : 'logs.changes.downloadText',
      };
  }
  return { ...none, key: 'logs.changes.other' };
}

/** `DEBUG` and `TRACE` expire by themselves, so they are the two that take a duration. */
export function takesDuration(level: string): boolean {
  return level === 'DEBUG' || level === 'TRACE';
}

const LEVEL_NAME: Readonly<Record<string, MessageKey>> = {
  ERROR: 'logs.level.ERROR',
  WARN: 'logs.level.WARN',
  INFO: 'logs.level.INFO',
  DEBUG: 'logs.level.DEBUG',
  TRACE: 'logs.level.TRACE',
};

/** A level's word, or `null` for one a newer server sends: the page shows it as it came. */
export function levelKey(level: string): MessageKey | null {
  return Object.hasOwn(LEVEL_NAME, level) ? LEVEL_NAME[level] : null;
}

const AREA_NAME: Readonly<Record<string, MessageKey>> = {
  APP: 'logs.area.APP',
  BANK_SYNC: 'logs.area.BANK_SYNC',
  IMPORTS: 'logs.area.IMPORTS',
  AUTH: 'logs.area.AUTH',
  DEBT: 'logs.area.DEBT',
  PLANNER: 'logs.area.PLANNER',
  WEB_REQUESTS: 'logs.area.WEB_REQUESTS',
  OTHER: 'logs.area.OTHER',
  FRAMEWORK: 'logs.area.FRAMEWORK',
};

/** An area's label, or `null` for one a newer server sends. */
export function areaKey(area: string): MessageKey | null {
  return Object.hasOwn(AREA_NAME, area) ? AREA_NAME[area] : null;
}

/** Errors and warnings draw the eye; the rest are quiet. */
export function levelIsLoud(level: string): boolean {
  return level === 'ERROR' || level === 'WARN';
}

/** `budget-owl-logs-2026-12-27T09-00-00Z.txt` — built here, never taken from a response header. */
export function exportFileName(format: 'TEXT' | 'JSON', now: Date): string {
  const stamp = now
    .toISOString()
    .replace(/\.\d{3}Z$/, 'Z')
    .replace(/:/g, '-');
  return `budget-owl-logs-${stamp}.${format === 'JSON' ? 'json' : 'txt'}`;
}
