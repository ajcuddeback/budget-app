import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:meta/meta.dart';

/// Admin → Logs (logs.md, ADR-0090): the server's own log, read by the instance administrator.
/// `LogResponses.java` is the contract these mirror.
///
/// **Every string in here is untrusted text.** A message, a logger name, an exception summary is
/// whatever the server's code logged, redacted at write time but never vetted for display: it is
/// drawn as plain `Text` and never parsed, linked or interpreted. No figure of money is in any of
/// these shapes, by construction: none is logged.

/// The levels, most severe first, as the API names them.
const List<String> logLevels = ['ERROR', 'WARN', 'INFO', 'DEBUG', 'TRACE'];

/// What a level can be set to: Info (normal), or more detail for a while. Never quieter than Info —
/// the server refuses Warn and Error, so nobody can quieten the lines that say what they did.
const List<String> settableLogLevels = ['INFO', 'DEBUG', 'TRACE'];

/// The areas the list filters by, in rule 4's order.
const List<String> logFilterAreas = [
  'BANK_SYNC',
  'IMPORTS',
  'AUTH',
  'DEBT',
  'PLANNER',
  'WEB_REQUESTS',
  'OTHER',
  'FRAMEWORK',
];

/// The levels that turn themselves back down, and so take a duration.
bool levelExpires(String level) => level == 'DEBUG' || level == 'TRACE';

/// One stored event, as the list sends it; [exception] and [householdId] only from
/// `GET /api/admin/logs/{id}`.
final class LogEntry {
  const LogEntry({
    required this.id,
    required this.loggedAt,
    required this.level,
    required this.area,
    required this.logger,
    required this.thread,
    required this.message,
    required this.hasException,
    this.correlationId,
    this.exception,
    this.householdId,
  });

  factory LogEntry.fromJson(JsonMap json) {
    final exception = json.stringOrNull('exception');
    return LogEntry(
      id: json.string('id'),
      loggedAt: DateTime.parse(json.string('loggedAt')),
      level: json.string('level'),
      area: json.string('area'),
      logger: json.stringOrNull('logger') ?? '',
      thread: json.stringOrNull('thread') ?? '',
      message: json.stringOrNull('message') ?? '',
      hasException: json.booleanOr('hasException', fallback: exception != null),
      correlationId: json.stringOrNull('correlationId'),
      exception: exception,
      householdId: json.stringOrNull('householdId'),
    );
  }

  final String id;
  final DateTime loggedAt;
  final String level;
  final String area;
  final String logger;
  final String thread;
  final String message;
  final bool hasException;
  final String? correlationId;
  final String? exception;
  final String? householdId;
}

/// `GET /api/admin/logs`: one page, newest first, and the window the server read.
final class LogPage {
  const LogPage({
    required this.content,
    required this.page,
    required this.totalElements,
    required this.totalPages,
  });

  factory LogPage.fromJson(JsonMap json) => LogPage(
    content: [for (final row in json.objects('content')) LogEntry.fromJson(row)],
    page: json.integerOr('page', fallback: 0),
    totalElements: json.integer('totalElements'),
    totalPages: json.integer('totalPages'),
  );

  final List<LogEntry> content;
  final int page;
  final int totalElements;
  final int totalPages;

  bool get hasNewer => page > 0;

  bool get hasOlder => page + 1 < totalPages;
}

/// One row of the Detail block: `APP` or one of the six areas.
final class LogLevelSetting {
  const LogLevelSetting({
    required this.area,
    required this.level,
    required this.defaultLevel,
    this.expiresAt,
    this.changedAt,
  });

  factory LogLevelSetting.fromJson(JsonMap json) => LogLevelSetting(
    area: json.string('area'),
    level: json.string('level'),
    defaultLevel: json.stringOrNull('defaultLevel') ?? 'INFO',
    expiresAt: _instant(json.stringOrNull('expiresAt')),
    changedAt: _instant(json.stringOrNull('changedAt')),
  );

  final String area;
  final String level;

  /// What "Back to normal" sets: `INFO` today, the server's to say.
  final String defaultLevel;

  /// When a `DEBUG` or `TRACE` turns itself back down; null for a level that does not expire.
  final DateTime? expiresAt;
  final DateTime? changedAt;

  bool get isNormal => level == defaultLevel;
}

/// The Storage block: plain counts and bytes, storage figures and never money (ADR-0006 is about
/// money).
final class LogStorage {
  const LogStorage({
    required this.rows,
    required this.bytes,
    required this.maxRows,
    required this.droppedSinceStart,
    this.oldestAt,
  });

  factory LogStorage.fromJson(JsonMap json) => LogStorage(
    rows: json.integer('rows'),
    oldestAt: _instant(json.stringOrNull('oldestAt')),
    bytes: json.integer('bytes'),
    maxRows: json.integer('maxRows'),
    droppedSinceStart: json.integerOr('droppedSinceStart', fallback: 0),
  );

  final int rows;
  final DateTime? oldestAt;
  final int bytes;
  final int maxRows;
  final int droppedSinceStart;
}

/// One change to logging (logs.md rule 10): who raised a level, changed how long logs are kept, or
/// downloaded them. The server keeps these apart from the log, for a year.
final class LogChange {
  const LogChange({
    required this.occurredAt,
    required this.action,
    required this.byYou,
    this.actorName,
    this.area,
    this.level,
    this.retentionDays,
    this.format,
  });

  factory LogChange.fromJson(JsonMap json) => LogChange(
    occurredAt: DateTime.parse(json.string('occurredAt')),
    action: json.string('action'),
    byYou: json['byYou'] == true,
    actorName: json.stringOrNull('actorName'),
    area: json.stringOrNull('area'),
    level: json.stringOrNull('level'),
    retentionDays: switch (json['retentionDays']) {
      final int days => days,
      _ => null,
    },
    format: json.stringOrNull('format'),
  );

  final DateTime occurredAt;

  /// `LOG_LEVEL_CHANGED`, `LOG_RETENTION_CHANGED` or `LOGS_DOWNLOADED`; a newer server may add one.
  final String action;
  final bool byYou;

  /// The account's name, or null once the account is gone.
  final String? actorName;
  final String? area;
  final String? level;
  final int? retentionDays;
  final String? format;
}

/// `GET /api/admin/logs/settings`. Bounds the server leaves out read as logs.md states them, so a
/// shape a release apart still works.
final class LogSettings {
  const LogSettings({
    required this.retentionDays,
    required this.minRetentionDays,
    required this.maxRetentionDays,
    required this.levels,
    required this.debugDurationsHours,
    required this.defaultDebugDurationHours,
    required this.maxDebugDurationHours,
    required this.storage,
    required this.version,
    this.changes = const [],
  });

  factory LogSettings.fromJson(JsonMap json) {
    final durations = switch (json['debugDurationsHours']) {
      final List<Object?> listed => [...listed.whereType<int>().where((h) => h > 0)],
      _ => const <int>[],
    };
    final offered = durations.isEmpty ? const [1, 4, 24] : durations;
    final fallback = offered.contains(24) ? 24 : offered.last;
    final chosen = json.integerOr('defaultDebugDurationHours', fallback: fallback);
    return LogSettings(
      retentionDays: json.integer('retentionDays'),
      minRetentionDays: json.integerOr('minRetentionDays', fallback: 1),
      maxRetentionDays: json.integerOr('maxRetentionDays', fallback: 90),
      levels: [for (final level in json.objects('levels')) LogLevelSetting.fromJson(level)],
      debugDurationsHours: offered,
      defaultDebugDurationHours: offered.contains(chosen) ? chosen : fallback,
      maxDebugDurationHours: json.integerOr('maxDebugDurationHours', fallback: 72),
      storage: LogStorage.fromJson(json.object('storage')),
      version: json.integer('version'),
      changes: [for (final change in json.objectsOrEmpty('changes')) LogChange.fromJson(change)],
    );
  }

  final int retentionDays;
  final int minRetentionDays;
  final int maxRetentionDays;

  /// `APP` then the six areas, in the server's order.
  final List<LogLevelSetting> levels;
  final List<int> debugDurationsHours;
  final int defaultDebugDurationHours;
  final int maxDebugDurationHours;
  final LogStorage storage;

  /// Sent back with a retention change; another one is `409 stale-version`.
  final int version;

  /// The newest changes to logging, newest first; none from a server that sends no list.
  final List<LogChange> changes;
}

/// The Time filter's choices, shortest first.
enum LogWindow {
  hour('HOUR', Duration(hours: 1)),
  day('DAY', Duration(hours: 24)),
  fortnight('FORTNIGHT', Duration(days: 14)),
  month('MONTH', Duration(days: 30)),
  quarter('QUARTER', Duration(days: 90));

  LogWindow(this.key, this.span);

  /// The web's key: `logs.filters.time.<key>`.
  final String key;
  final Duration span;
}

/// What `correlationId` accepts (logs.md, API): anything else is never sent.
final RegExp _correlationId = RegExp(r'^[A-Za-z0-9-]{1,64}$');

bool isCorrelationId(String value) => _correlationId.hasMatch(value);

/// The longest search the API takes.
const int logSearchMaxLength = 100;

/// The list's filters and page, **anchored** at [until]: every page of one query reads the same
/// window, so a line logged while somebody pages back cannot shift the next page by one. Applying
/// filters or refreshing anchors again at the clock.
@immutable
final class LogQuery {
  const LogQuery({
    required this.until,
    this.window = LogWindow.fortnight,
    this.level,
    this.area,
    this.search,
    this.correlationId,
    this.page = 0,
  });

  /// The web's page size.
  static const int pageSize = 50;

  final DateTime until;
  final LogWindow window;

  /// The lowest level shown; null is everything.
  final String? level;

  /// One of [logFilterAreas]; null is all.
  final String? area;
  final String? search;
  final String? correlationId;
  final int page;

  bool get filtered =>
      window != LogWindow.fortnight ||
      level != null ||
      area != null ||
      (search?.isNotEmpty ?? false) ||
      correlationId != null;

  /// The filters, set **only when set**, as both the list and the export take them. Never anything
  /// but the documented parameters.
  Map<String, String> filterQuery() {
    final to = until.toUtc();
    final q = search?.trim() ?? '';
    final id = correlationId;
    return {
      'from': to.subtract(window.span).toIso8601String(),
      'to': to.toIso8601String(),
      'level': ?level,
      'area': ?area,
      if (q.isNotEmpty) 'q': q.length > logSearchMaxLength ? q.substring(0, logSearchMaxLength) : q,
      if (id != null && isCorrelationId(id)) 'correlationId': id,
    };
  }

  Map<String, String> toQuery() => {...filterQuery(), 'page': '$page', 'size': '$pageSize'};

  /// "Show everything from this request": that request alone, the other filters cleared, over the
  /// widest window ending now, as on the web. A job's run can last minutes, and a narrower window
  /// could leave part of one request's story out.
  LogQuery oneRequest(String id, {DateTime? now}) =>
      LogQuery(until: now ?? DateTime.now(), window: LogWindow.quarter, correlationId: id);

  LogQuery copyWith({
    DateTime? until,
    LogWindow? window,
    String? Function()? level,
    String? Function()? area,
    String? Function()? search,
    String? Function()? correlationId,
    int? page,
  }) => LogQuery(
    until: until ?? this.until,
    window: window ?? this.window,
    level: level == null ? this.level : level(),
    area: area == null ? this.area : area(),
    search: search == null ? this.search : search(),
    correlationId: correlationId == null ? this.correlationId : correlationId(),
    // Any change to the filters goes back to page 0: page 3 of a different query is no page.
    page: page ?? 0,
  );

  @override
  bool operator ==(Object other) =>
      other is LogQuery &&
      other.until == until &&
      other.window == window &&
      other.level == level &&
      other.area == area &&
      other.search == search &&
      other.correlationId == correlationId &&
      other.page == page;

  @override
  int get hashCode => Object.hash(until, window, level, area, search, correlationId, page);
}

/// The export's two formats, as `format=` takes them.
enum LogExportFormat {
  text('TEXT', 'txt', 'text/plain'),
  json('JSON', 'json', 'application/json');

  LogExportFormat(this.wire, this.extension, this.mimeType);

  final String wire;
  final String extension;
  final String mimeType;
}

// ---- Words. A newer server's area or level still says something, never a blank.

String logAreaName(AppLocalizations l, String area) => switch (area) {
  'APP' => l.logs_area_APP,
  'BANK_SYNC' => l.logs_area_BANK_SYNC,
  'IMPORTS' => l.logs_area_IMPORTS,
  'AUTH' => l.logs_area_AUTH,
  'DEBT' => l.logs_area_DEBT,
  'PLANNER' => l.logs_area_PLANNER,
  'WEB_REQUESTS' => l.logs_area_WEB_REQUESTS,
  'FRAMEWORK' => l.logs_area_FRAMEWORK,
  _ => l.logs_area_OTHER,
};

/// A level's word. One this app has never heard of is shown as the server's own word: it is a
/// fixed upper-case name, not a sentence, and saying nothing would hide how severe the line is.
String logLevelName(AppLocalizations l, String level) => switch (level) {
  'ERROR' => l.logs_level_ERROR,
  'WARN' => l.logs_level_WARN,
  'INFO' => l.logs_level_INFO,
  'DEBUG' => l.logs_level_DEBUG,
  'TRACE' => l.logs_level_TRACE,
  _ => level,
};

/// The Level filter's words: the lowest level shown.
String logLevelFilterName(AppLocalizations l, String? level) => switch (level) {
  null => l.logs_filters_level_ALL,
  'DEBUG' => l.logs_filters_level_DEBUG,
  'INFO' => l.logs_filters_level_INFO,
  'WARN' => l.logs_filters_level_WARN,
  'ERROR' => l.logs_filters_level_ERROR,
  _ => logLevelName(l, level),
};

/// The levels the Level filter offers, after Everything: TRACE is what Everything already shows.
const List<String> logFilterLevels = ['DEBUG', 'INFO', 'WARN', 'ERROR'];

String logWindowName(AppLocalizations l, LogWindow window) => switch (window) {
  LogWindow.hour => l.logs_filters_time_HOUR,
  LogWindow.day => l.logs_filters_time_DAY,
  LogWindow.fortnight => l.logs_filters_time_FORTNIGHT,
  LogWindow.month => l.logs_filters_time_MONTH,
  LogWindow.quarter => l.logs_filters_time_QUARTER,
};

bool isSevere(String level) => level == 'ERROR' || level == 'WARN';

/// What a change did, in words: "Bank sync set to Debug". An action or a shape this app does not
/// know still says something.
String logChangeText(AppLocalizations l, LogChange change) {
  final area = change.area;
  final level = change.level;
  final days = change.retentionDays;
  return switch (change.action) {
    'LOG_LEVEL_CHANGED' when area != null && level == 'INFO' => l.logs_changes_levelNormal(
      logAreaName(l, area),
    ),
    'LOG_LEVEL_CHANGED' when area != null && level != null => l.logs_changes_level(
      logAreaName(l, area),
      logLevelName(l, level),
    ),
    'LOG_RETENTION_CHANGED' when days != null => l.logs_changes_retention('$days'),
    'LOGS_DOWNLOADED' when change.format == 'JSON' => l.logs_changes_downloadJson,
    'LOGS_DOWNLOADED' => l.logs_changes_downloadText,
    _ => l.logs_changes_other,
  };
}

/// Who made a change: "You", their name, or "A removed account".
String logChangeWho(AppLocalizations l, LogChange change) =>
    change.byYou ? l.logs_changes_you : (change.actorName ?? l.logs_changes_gone);

DateTime? _instant(String? wire) => wire == null ? null : DateTime.parse(wire);
