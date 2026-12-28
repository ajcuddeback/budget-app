import 'dart:async';
import 'dart:io';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/storage/temp_files.dart';
import 'package:budget_owl/features/admin/domain/logs.dart';
import 'package:budget_owl/features/insights/data/csv_export.dart'
    show ShareOutcome, fileSharerProvider;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart' show Rect;

/// Admin → Logs (logs.md, ADR-0090): every route under `/api/admin/logs`, each refused by the
/// server with `403 not-instance-admin` for anybody but the instance administrator. Hiding the
/// screen is a courtesy; that refusal is the control.
///
/// **Log text is never cached.** The list and an entry are read fresh each time
/// ([CachedResource.cacheable] false): what the server logged is untrusted text, every query is a
/// different window, and nothing of it needs to outlive the screen. The settings are cached like
/// System health: levels, a retention figure and storage counts, never a log line.

/// The list's query: the filters, the page, and the instant the window is anchored at. Held here,
/// not in the screen, so an entry's "Show everything from this request" can set it.
final class LogQueryNotifier extends Notifier<LogQuery> {
  @override
  LogQuery build() => LogQuery(until: _now());

  DateTime _now() {
    final now = ref.read(clockProvider)().toUtc();
    // Whole seconds: the window the query names is the one a person would write down.
    return DateTime.utc(now.year, now.month, now.day, now.hour, now.minute, now.second);
  }

  /// New filters, read up to now, from the first page.
  void apply(LogQuery next) => state = next.copyWith(until: _now(), page: 0);

  /// Another page of the same window.
  void page(int index) => state = state.copyWith(page: index < 0 ? 0 : index);

  /// "Show everything from this request" (logs.md, UI): that id alone, the other filters cleared.
  void showRequest(String correlationId) {
    if (!isCorrelationId(correlationId)) return;
    state = state.oneRequest(correlationId);
  }

  /// The chip's Clear: every line in the window again, from the first page.
  void clearRequest() => apply(state.copyWith(correlationId: () => null));

  /// Pull to refresh: the same filters, read up to now.
  void reanchor() => apply(state);
}

final logQueryProvider = NotifierProvider.autoDispose<LogQueryNotifier, LogQuery>(
  LogQueryNotifier.new,
);

/// `GET /api/admin/logs?from&to&level&area&q&correlationId&page&size`.
final class LogsPageResource extends CachedResource<LogPage> {
  LogsPageResource(this.logQuery);

  final LogQuery logQuery;

  @override
  String get path => '/api/admin/logs';

  @override
  Map<String, String> get query => logQuery.toQuery();

  @override
  bool get cacheable => false;

  @override
  LogPage decode(JsonMap json) => LogPage.fromJson(json);
}

final logsPageProvider = NotifierProvider.autoDispose
    .family<LogsPageResource, Snapshot<LogPage>, LogQuery>(LogsPageResource.new);

/// `GET /api/admin/logs/{id}`: one entry in full, with its exception summary.
final class LogEntryResource extends CachedResource<LogEntry> {
  LogEntryResource(this.id);

  final String id;

  @override
  String get path => '/api/admin/logs/${Uri.encodeComponent(id)}';

  @override
  bool get cacheable => false;

  @override
  LogEntry decode(JsonMap json) => LogEntry.fromJson(json);
}

final logEntryProvider = NotifierProvider.autoDispose
    .family<LogEntryResource, Snapshot<LogEntry>, String>(LogEntryResource.new);

/// `GET /api/admin/logs/settings`: levels, retention and storage.
final class LogSettingsResource extends CachedResource<LogSettings> {
  @override
  String get path => '/api/admin/logs/settings';

  @override
  LogSettings decode(JsonMap json) => LogSettings.fromJson(json);
}

final logSettingsProvider =
    NotifierProvider.autoDispose<LogSettingsResource, Snapshot<LogSettings>>(
      LogSettingsResource.new,
    );

/// The two writes, each sent only when the last request reached the server and never queued.
/// Both answer with the settings, which are then read again so every block shows the server's copy.
final class LogsWriter {
  LogsWriter(this._ref);

  final Ref _ref;

  /// `PUT /api/admin/logs/levels/{area}`. [durationHours] goes only with `DEBUG` or `TRACE`; the
  /// server ignores it otherwise, and this does not send what would be ignored.
  Future<LogSettings> setLevel(String area, String level, {int? durationHours}) =>
      _send('PUT', '/api/admin/logs/levels/${Uri.encodeComponent(area)}', {
        'level': level,
        if (levelExpires(level) && durationHours != null) 'durationHours': durationHours,
      });

  /// "Back to normal": the area's own default level, as the server named it.
  Future<LogSettings> backToNormal(LogLevelSetting setting) =>
      setLevel(setting.area, setting.defaultLevel);

  /// `PATCH /api/admin/logs/settings` with the [version] the form was filled from. A `409` means
  /// somebody else saved first: the settings are read again before the refusal is rethrown, so the
  /// screen can show the latest with its stale sentence.
  Future<LogSettings> saveRetention(int days, {required int version}) async {
    try {
      return await _send('PATCH', '/api/admin/logs/settings', {
        'retentionDays': days,
        'version': version,
      });
    } on AppError catch (error) {
      if (error.status == 409) await _ref.read(logSettingsProvider.notifier).refresh();
      rethrow;
    }
  }

  Future<LogSettings> _send(String method, String path, Map<String, Object?> body) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    final answer = await api.write(method, path, body: body);
    final LogSettings saved;
    try {
      if (answer == null) throw const UnexpectedJson('no body');
      saved = LogSettings.fromJson(answer);
    } on Object {
      throw const AppError.unexpected();
    }
    await _ref.read(logSettingsProvider.notifier).refresh();
    return saved;
  }
}

final logsWriterProvider = Provider<LogsWriter>(LogsWriter.new);

/// What a download did: the share sheet's outcome, and whether the server left entries out.
typedef LogExportResult = ({ShareOutcome outcome, bool truncated});

/// Download (logs.md, UI): `POST /api/admin/logs/export` with the filters the list shows, handed
/// to the system share sheet — the same path Insights' CSV takes ([fileSharerProvider]).
///
/// - **A `POST` with no body**, because the server records the download and holds its one pass
///   while it runs (ADR-0090): a state change, which the browser's CSRF check has to cover. The
///   bearer transport carries no ambient credential and is exempt, so nothing CSRF-shaped is sent
///   here. Like every write, the API client refuses it until the version check has passed.
/// - **Through the app's API client**, so the bearer token goes in its header and nowhere else;
///   the URL carries the documented filters and `format` only.
/// - **The file is written to the temporary directory, shared, and deleted** after a share, a
///   dismissed sheet or a failure alike (`finally`), and swept with every other export
///   ([sweepExports]) if the app dies with the sheet open. Its bytes are never cached or logged.
/// - **Its name is the format and the instant only**: `budget-owl-logs-20261227-090000.txt`.
final class LogExporter {
  LogExporter(this._ref);

  final Ref _ref;

  /// A file of up to 5,000 entries can take a while for the server to write.
  static const Duration receiveTimeout = Duration(seconds: 60);

  Future<LogExportResult> export(LogQuery query, LogExportFormat format, {Rect? origin}) async {
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    final response = await api.exchange(
      'POST',
      '/api/admin/logs/export',
      query: {...query.filterQuery(), 'format': format.wire},
      // The file's own type, and the problem type an error answers with.
      headers: {'Accept': '${format.mimeType}, application/problem+json'},
      receiveTimeout: receiveTimeout,
    );
    final text = response.data ?? '';
    final truncated = response.headers.value('x-log-export-truncated')?.toLowerCase() == 'true';
    final name = logExportFileName(_ref.read(clockProvider)(), format);
    final temporary = await _ref.read(temporaryDirectoryProvider.future);
    final sharer = _ref.read(fileSharerProvider);
    await sharer.sweep(temporary);
    final folder = Directory('${temporary.path}/${TempFiles.exportFolder}');
    final file = File('${folder.path}/$name');
    ShareOutcome? outcome;
    try {
      await folder.create(recursive: true);
      await file.writeAsString(text, flush: true);
      outcome = await sharer.share(file, mimeType: format.mimeType, origin: origin);
      return (outcome: outcome, truncated: truncated);
    } finally {
      await _delete(file);
      try {
        if (folder.existsSync() && folder.listSync().isEmpty) await folder.delete();
      } on FileSystemException {
        // Another export's file is in it: that export deletes its own.
      }
      if (outcome != ShareOutcome.shared) await sharer.forget(name, temporary);
    }
  }
}

final logExporterProvider = Provider<LogExporter>(LogExporter.new);

/// `budget-owl-logs-<yyyymmdd>-<hhmmss>.<txt|json>`, in UTC: the instant only, nothing the log
/// says. [isExportName] recognises it, so a copy left behind is swept.
String logExportFileName(DateTime at, LogExportFormat format) {
  final u = at.toUtc();
  String two(int v) => v.toString().padLeft(2, '0');
  return 'budget-owl-logs-${u.year.toString().padLeft(4, '0')}${two(u.month)}${two(u.day)}'
      '-${two(u.hour)}${two(u.minute)}${two(u.second)}.${format.extension}';
}

Future<void> _delete(File file) async {
  try {
    if (file.existsSync()) await file.delete();
  } on FileSystemException {
    // Already gone: nothing of ours is left behind by trying.
  }
}
