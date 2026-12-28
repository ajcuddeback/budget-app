import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';

/// Admin → System health (system-health.md, ADR-0070): `GET /api/admin/health`.
/// `HealthResponses.java` is the contract these mirror.
///
/// **No money, no secret, nothing that names the machine.** Sizes are bytes and counts are rows:
/// plain integers, because they are storage figures, not amounts (ADR-0006 is about money).
final class SystemHealth {
  const SystemHealth({
    required this.checkedAt,
    required this.version,
    required this.timeZone,
    required this.timeZoneChosen,
    required this.startedAt,
    required this.uptimeSeconds,
    required this.database,
    required this.backup,
    required this.jobs,
    required this.warnings,
    required this.backupStaleAfterHours,
    required this.diskFreeWarningPercent,
    this.schema,
    this.connectionsKeySource,
    this.connectionsKeyWarnings = const [],
  });

  factory SystemHealth.fromJson(JsonMap json) {
    final thresholds = json.object('thresholds');
    return SystemHealth(
      checkedAt: DateTime.parse(json.string('checkedAt')),
      version: json.string('version'),
      timeZone: json.string('timeZone'),
      timeZoneChosen: json.boolean('timeZoneChosen'),
      startedAt: DateTime.parse(json.string('startedAt')),
      uptimeSeconds: json.integer('uptimeSeconds'),
      schema: switch (json.objectOrNull('schema')) {
        null => null,
        final s => HealthSchema(
          version: s.string('version'),
          description: s.string('description'),
          appliedAt: _instant(s.stringOrNull('appliedAt')),
        ),
      },
      database: HealthDatabase.fromJson(json.object('database')),
      backup: HealthBackup.fromJson(json.object('backup')),
      jobs: [for (final job in json.objects('jobs')) HealthJob.fromJson(job)],
      warnings: [
        for (final w in json.objects('warnings'))
          HealthWarning(
            code: w.string('code'),
            job: w.stringOrNull('job'),
            at: _instant(w.stringOrNull('at')),
          ),
      ],
      backupStaleAfterHours: thresholds.integer('backupStaleAfterHours'),
      diskFreeWarningPercent: thresholds.integer('diskFreeWarningPercent'),
      connectionsKeySource: json.stringOrNull('connectionsKeySource'),
      connectionsKeyWarnings: json.containsKey('connectionsKeyWarnings')
          ? json.strings('connectionsKeyWarnings')
          : const [],
    );
  }

  final DateTime checkedAt;
  final String version;

  /// The zone "today" is read in (ADR-0053): `UTC` until somebody chooses one.
  final String timeZone;
  final bool timeZoneChosen;
  final DateTime startedAt;
  final int uptimeSeconds;

  /// The last migration as Flyway left it at start-up; null when it was not recorded.
  final HealthSchema? schema;

  /// Where the connections key came from (ADR-0077): `ENVIRONMENT`, `MANAGED` or `UNAVAILABLE`.
  /// Never the key. Null from a server older than 0.8.0.
  final String? connectionsKeySource;

  /// What is wrong with the key, if anything: `STORED_UNREADABLE`, `FILE_UNUSED` (ADR-0077).
  final List<String> connectionsKeyWarnings;
  final HealthDatabase database;
  final HealthBackup backup;
  final List<HealthJob> jobs;
  final List<HealthWarning> warnings;
  final int backupStaleAfterHours;
  final int diskFreeWarningPercent;
}

final class HealthSchema {
  const HealthSchema({required this.version, required this.description, this.appliedAt});

  final String version;
  final String description;
  final DateTime? appliedAt;
}

final class HealthDatabase {
  const HealthDatabase({
    required this.sizeBytes,
    required this.largestTables,
    required this.rowCounts,
    this.postgresVersion,
  });

  factory HealthDatabase.fromJson(JsonMap json) => HealthDatabase(
    sizeBytes: json.integer('sizeBytes'),
    postgresVersion: json.stringOrNull('postgresVersion'),
    largestTables: [
      for (final t in json.objects('largestTables'))
        (name: t.string('name'), sizeBytes: t.integer('sizeBytes')),
    ],
    rowCounts: [
      for (final c in json.objects('rowCounts'))
        (table: c.string('table'), rows: c.integer('rows')),
    ],
  );

  final int sizeBytes;
  final String? postgresVersion;
  final List<({String name, int sizeBytes})> largestTables;
  final List<({String table, int rows})> rowCounts;
}

/// Free and total bytes on one disk, as the last backup saw it.
typedef HealthDisk = ({int freeBytes, int totalBytes, int freePercent});

final class HealthBackup {
  const HealthBackup({
    required this.state,
    this.finishedAt,
    this.sizeBytes,
    this.encrypted,
    this.label,
    this.databaseDisk,
    this.backupDisk,
    this.lastFailure,
  });

  factory HealthBackup.fromJson(JsonMap json) => HealthBackup(
    state: json.string('state'),
    finishedAt: _instant(json.stringOrNull('finishedAt')),
    sizeBytes: json['sizeBytes'] == null ? null : json.integer('sizeBytes'),
    encrypted: json['encrypted'] == null ? null : json.boolean('encrypted'),
    label: json.stringOrNull('label'),
    databaseDisk: _disk(json.objectOrNull('databaseDisk')),
    backupDisk: _disk(json.objectOrNull('backupDisk')),
    lastFailure: switch (json.objectOrNull('lastFailure')) {
      null => null,
      final f => (failedAt: DateTime.parse(f.string('failedAt')), reason: f.string('reason')),
    },
  );

  /// `RECORDED`, `NONE` or `UNREADABLE`; anything else is read as unreadable.
  final String state;
  final DateTime? finishedAt;
  final int? sizeBytes;
  final bool? encrypted;
  final String? label;
  final HealthDisk? databaseDisk;
  final HealthDisk? backupDisk;

  /// The latest attempt, when it failed after the last good backup (ADR-0070): when, and the
  /// stage it stopped at as one fixed word. Null when there is none, or from an older server.
  final ({DateTime failedAt, String reason})? lastFailure;

  bool get recorded => state == 'RECORDED';
  bool get none => state == 'NONE';
}

final class HealthJob {
  const HealthJob({
    required this.key,
    required this.everySeconds,
    required this.running,
    this.lastFinishedAt,
    this.lastResult,
  });

  factory HealthJob.fromJson(JsonMap json) => HealthJob(
    key: json.string('key'),
    everySeconds: json.integer('everySeconds'),
    running: json.booleanOr('running', fallback: false),
    lastFinishedAt: _instant(json.stringOrNull('lastFinishedAt')),
    lastResult: json.stringOrNull('lastResult'),
  );

  final String key;
  final int everySeconds;
  final bool running;
  final DateTime? lastFinishedAt;

  /// `SUCCEEDED`, `PARTLY_FAILED`, `FAILED` or `SKIPPED`; null before the first run finishes.
  final String? lastResult;

  /// A run worth drawing the eye to.
  bool get bad => !running && (lastResult == 'FAILED' || lastResult == 'PARTLY_FAILED');
}

final class HealthWarning {
  const HealthWarning({required this.code, this.job, this.at});

  final String code;

  /// The job's key, for `JOB_FAILED` and `JOB_OVERDUE`.
  final String? job;

  /// When it happened, for `BACKUP_FAILED`.
  final DateTime? at;
}

/// A job's name. Jobs register themselves on the server, so a newer server can
/// list one this app has never heard of: it gets a generic name, never its raw key.
String jobName(AppLocalizations l, String key) => switch (key) {
  'METAL_PRICES' => l.health_job_METAL_PRICES,
  'METAL_PRICE_COMPRESSION' => l.health_job_METAL_PRICE_COMPRESSION,
  'NET_WORTH_HISTORY' => l.health_job_NET_WORTH_HISTORY,
  'IDEMPOTENCY_PURGE' => l.health_job_IDEMPOTENCY_PURGE,
  'BANK_SYNC' => l.health_job_BANK_SYNC,
  'INVESTMENT_PRICES' => l.health_job_INVESTMENT_PRICES,
  'HOUSE_PRICE_INDEX' => l.health_job_HOUSE_PRICE_INDEX,
  'VEHICLE_ESTIMATES' => l.health_job_VEHICLE_ESTIMATES,
  'NOTIFICATIONS' => l.health_job_NOTIFICATIONS,
  'LOG_PURGE' => l.health_job_LOG_PURGE,
  _ => l.health_job_unknown,
};

/// How the job's last run went; running and never-run are states of their own.
String jobResult(AppLocalizations l, HealthJob job) {
  if (job.running) return l.health_result_running;
  return switch (job.lastResult) {
    null => l.health_result_notYet,
    'SUCCEEDED' => l.health_result_SUCCEEDED,
    'PARTLY_FAILED' => l.health_result_PARTLY_FAILED,
    'FAILED' => l.health_result_FAILED,
    'SKIPPED' => l.health_result_SKIPPED,
    _ => l.health_result_unknown,
  };
}

String rowCountLabel(AppLocalizations l, String table) => switch (table) {
  'TRANSACTIONS' => l.health_rows_TRANSACTIONS,
  'DEBT_PAYMENTS' => l.health_rows_DEBT_PAYMENTS,
  'NET_WORTH_POINTS' => l.health_rows_NET_WORTH_POINTS,
  'METAL_PRICE_READINGS' => l.health_rows_METAL_PRICE_READINGS,
  'WEB_SESSIONS' => l.health_rows_WEB_SESSIONS,
  'PHONE_SIGN_INS' => l.health_rows_PHONE_SIGN_INS,
  _ => l.health_rows_unknown,
};

/// A cue's sentence, with its job's name, the backup age or the disk threshold filled in. A cue
/// this app does not know still says something is worth a look.
String warningText(
  AppLocalizations l,
  HealthWarning warning,
  SystemHealth health, {
  required String Function(int seconds) span,
  required String Function(DateTime at) dateTime,
}) {
  final job = warning.job == null ? '' : jobName(l, warning.job!);
  final percent = '${health.diskFreeWarningPercent}';
  final at = warning.at;
  return switch (warning.code) {
    'BACKUP_FAILED' => l.health_warning_BACKUP_FAILED(at == null ? '' : dateTime(at)),
    'NO_BACKUP_RECORD' => l.health_warning_NO_BACKUP_RECORD,
    'BACKUP_UNREADABLE' => l.health_warning_BACKUP_UNREADABLE,
    'BACKUP_OLD' => l.health_warning_BACKUP_OLD(span(health.backupStaleAfterHours * 3600)),
    'DATABASE_DISK_LOW' => l.health_warning_DATABASE_DISK_LOW(percent),
    'BACKUP_DISK_LOW' => l.health_warning_BACKUP_DISK_LOW(percent),
    'JOB_FAILED' => l.health_warning_JOB_FAILED(job),
    'JOB_OVERDUE' => l.health_warning_JOB_OVERDUE(job),
    _ => l.health_warning_unknown,
  };
}

/// Why a backup attempt stopped, from the script's stage word; a newer word still says something.
String failureReason(AppLocalizations l, String reason) => switch (reason) {
  'settings' => l.health_failure_settings,
  'database' => l.health_failure_database,
  'dump' => l.health_failure_dump,
  'check' => l.health_failure_check,
  'sign' => l.health_failure_sign,
  'rotation' => l.health_failure_rotation,
  _ => l.health_failure_unknown,
};

HealthDisk? _disk(JsonMap? json) => json == null
    ? null
    : (
        freeBytes: json.integer('freeBytes'),
        totalBytes: json.integer('totalBytes'),
        freePercent: json.integer('freePercent'),
      );

DateTime? _instant(String? wire) => wire == null ? null : DateTime.parse(wire);
