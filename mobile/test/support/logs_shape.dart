import 'fixture_server.dart';

/// Admin → Logs (logs.md, API), **written by hand**: DemoFixtureIT has not recorded these routes
/// yet, so the shapes here follow logs.md's API section word for word. Install on a
/// [FixtureServer] with [LogsShape.install]; every request it answers is in [FixtureServer.served].
final class LogsShape {
  LogsShape({this.entries, this.totalPages = 1, this.page0Total});

  /// The list's rows; null serves [sampleEntries].
  List<Map<String, Object?>>? entries;
  int totalPages;
  int? page0Total;

  /// Answers the list with this status and problem instead, while set.
  int? listStatus;

  /// Answers `PATCH /settings` with `409 stale-version` once, and moves the stored copy on.
  bool staleOnce = false;

  /// What `export` answers with, and whether it says it left entries out.
  String exportBody = '2026-08-20T11:58:00Z INFO  BANK_SYNC bank sync link done fetched=3\n';
  bool exportTruncated = false;

  /// Answers the download with `409 log-export-busy` while set: another is still running.
  bool exportBusy = false;

  final List<Uri> listQueries = [];
  final List<Uri> exportQueries = [];

  /// Every method the download was asked with, a refused one included.
  final List<String> exportMethods = [];
  final List<({String method, String path, Object? body})> writes = [];

  late Map<String, Object?> settings = sampleSettings();

  void install(FixtureServer server) {
    server
      ..interceptText = (method, uri) {
        if (uri.path != '/api/admin/logs/export') return null;
        exportMethods.add(method);
        // A POST (ADR-0090, 0.8.2): a GET of it is no route, as on the server.
        if (method != 'POST') {
          return (
            status: 400,
            body: '{"code":"validation-failed"}',
            headers: {'content-type': 'application/problem+json'},
          );
        }
        exportQueries.add(uri);
        if (exportBusy) {
          return (
            status: 409,
            body: '{"code":"log-export-busy"}',
            headers: {'content-type': 'application/problem+json'},
          );
        }
        return (
          status: 200,
          body: exportBody,
          headers: {
            'content-type': uri.queryParameters['format'] == 'JSON'
                ? 'application/json'
                : 'text/plain',
            'content-disposition': 'attachment; filename="logs.txt"',
            if (exportTruncated) 'X-Log-Export-Truncated': 'true',
          },
        );
      }
      ..intercept = answer;
  }

  HistoryAnswer? answer(String method, Uri uri, Object? body) {
    final path = uri.path;
    if (!path.startsWith('/api/admin/logs')) return null;
    if (method == 'GET' && path == '/api/admin/logs') {
      listQueries.add(uri);
      if (listStatus case final int status) {
        return (status: status, body: {'code': status == 404 ? 'not-found' : 'internal-error'});
      }
      final rows = entries ?? sampleEntries;
      final page = int.tryParse(uri.queryParameters['page'] ?? '0') ?? 0;
      return (
        status: 200,
        body: {
          'content': rows,
          'page': page,
          'size': 50,
          'totalElements': page0Total ?? rows.length,
          'totalPages': totalPages,
          'from': uri.queryParameters['from'],
          'to': uri.queryParameters['to'],
        },
      );
    }
    if (method == 'GET' && path == '/api/admin/logs/settings') {
      return (status: 200, body: settings);
    }
    if (method == 'GET' && path.startsWith('/api/admin/logs/')) {
      final id = path.substring('/api/admin/logs/'.length);
      final row = (entries ?? sampleEntries).where((e) => e['id'] == id).firstOrNull;
      if (row == null) return (status: 404, body: {'code': 'not-found'});
      return (
        status: 200,
        body: {
          ...row,
          'exception': row['hasException'] == true
              ? 'java.lang.IllegalStateException: refused\n  at com.budgetowl.bank.Sync.run'
              : null,
          'householdId': null,
        },
      );
    }
    if (method == 'PATCH' && path == '/api/admin/logs/settings') {
      writes.add((method: method, path: path, body: body));
      if (staleOnce) {
        staleOnce = false;
        settings = {...settings, 'retentionDays': 21, 'version': (settings['version']! as int) + 1};
        return (status: 409, body: {'code': 'stale-version'});
      }
      final patch = body! as Map<String, Object?>;
      settings = {
        ...settings,
        'retentionDays': patch['retentionDays'],
        'version': (settings['version']! as int) + 1,
      };
      return (status: 200, body: settings);
    }
    if (method == 'PUT' && path.startsWith('/api/admin/logs/levels/')) {
      writes.add((method: method, path: path, body: body));
      final area = path.substring('/api/admin/logs/levels/'.length);
      final request = body! as Map<String, Object?>;
      final level = request['level']! as String;
      final expires = level == 'DEBUG' || level == 'TRACE';
      settings = {
        ...settings,
        'levels': [
          for (final row in (settings['levels']! as List<Object?>).cast<Map<String, Object?>>())
            if (row['area'] == area)
              {
                ...row,
                'level': level,
                'expiresAt': expires
                    ? DateTime.utc(
                        2026,
                        8,
                        20,
                        12 + (request['durationHours'] as int? ?? 24),
                      ).toIso8601String()
                    : null,
              }
            else
              row,
        ],
      };
      return (status: 200, body: settings);
    }
    return null;
  }
}

/// Three lines of one bank sync and one sign-in, newest first. Nothing in them names a person or
/// carries an amount, as nothing logged does.
final List<Map<String, Object?>> sampleEntries = [
  {
    'id': '0b9f1f4e-3a52-4a3c-9a41-6f2f0a6d1a01',
    'loggedAt': '2026-08-20T11:58:00Z',
    'level': 'WARN',
    'area': 'BANK_SYNC',
    'logger': 'com.budgetowl.bank.service.BankSyncService',
    'thread': 'bank-sync-1',
    'message': 'bank sync link refused reason=rate-limited',
    'hasException': true,
    'correlationId': '4f2c9a1e-sync-run',
  },
  {
    'id': '0b9f1f4e-3a52-4a3c-9a41-6f2f0a6d1a02',
    'loggedAt': '2026-08-20T11:57:00Z',
    'level': 'INFO',
    'area': 'BANK_SYNC',
    'logger': 'com.budgetowl.bank.service.BankSyncService',
    'thread': 'bank-sync-1',
    'message': 'bank sync link done fetched=3 pending=0 written=3 skipped=0',
    'hasException': false,
    'correlationId': '4f2c9a1e-sync-run',
  },
  {
    'id': '0b9f1f4e-3a52-4a3c-9a41-6f2f0a6d1a03',
    'loggedAt': '2026-08-20T11:50:00Z',
    'level': 'INFO',
    'area': 'AUTH',
    'logger': 'com.budgetowl.auth.AuthService',
    'thread': 'http-nio-8080-exec-2',
    'message': 'sign-in succeeded transport=bearer',
    'hasException': false,
    'correlationId': null,
  },
];

Map<String, Object?> sampleSettings() => {
  'retentionDays': 14,
  'minRetentionDays': 1,
  'maxRetentionDays': 90,
  'levels': [
    for (final area in ['APP', 'BANK_SYNC', 'IMPORTS', 'AUTH', 'DEBT', 'PLANNER', 'WEB_REQUESTS'])
      {
        'area': area,
        'level': area == 'IMPORTS' ? 'DEBUG' : 'INFO',
        'defaultLevel': 'INFO',
        'expiresAt': area == 'IMPORTS' ? '2026-08-20T14:30:00Z' : null,
        'changedAt': area == 'IMPORTS' ? '2026-08-20T10:30:00Z' : null,
      },
  ],
  'debugDurationsHours': [1, 4, 24],
  'defaultDebugDurationHours': 24,
  'maxDebugDurationHours': 72,
  'storage': {
    'rows': 1200,
    'oldestAt': '2026-08-06T09:00:00Z',
    'bytes': 532480,
    'maxRows': 200000,
    'droppedSinceStart': 0,
  },
  'version': 0,
  // Who changed logging, newest first: the server keeps these a year, apart from the log.
  'changes': [
    {
      'occurredAt': '2026-08-20T10:30:00Z',
      'action': 'LOG_LEVEL_CHANGED',
      'actorName': 'Ada',
      'byYou': true,
      'area': 'IMPORTS',
      'level': 'DEBUG',
      'expiresAt': '2026-08-20T14:30:00Z',
      'retentionDays': null,
      'format': null,
    },
    {
      'occurredAt': '2026-08-19T17:05:00Z',
      'action': 'LOGS_DOWNLOADED',
      'actorName': 'Ada',
      'byYou': true,
      'area': null,
      'level': null,
      'expiresAt': null,
      'retentionDays': null,
      'format': 'TEXT',
    },
    {
      'occurredAt': '2026-08-12T09:15:00Z',
      'action': 'LOG_RETENTION_CHANGED',
      'actorName': null,
      'byYou': false,
      'area': null,
      'level': null,
      'expiresAt': null,
      'retentionDays': 14,
      'format': null,
    },
  ],
};
