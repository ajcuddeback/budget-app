import 'package:budget_owl/core/json/json.dart';
import 'package:decimal/decimal.dart';

import 'fixture_server.dart';
import 'net_worth_history_shape.dart' show shapeToday;

/// The value-entry and value-history routes (#102) as the demo household would see them on 20 August
/// 2026, **written by hand** and served through [FixtureServer.intercept]: *shape* fixtures, not
/// claims about the backend's arithmetic. Kept just far enough for a widget test to read what was
/// sent and see the list, the value now and the line move.
///
/// The household is the recording's own (a vehicle, a guitar under Other, a gold holding) plus two
/// homes under Property, so every kind has a tab. [unsupported] answers 404 on every route, as a
/// server a release behind does; [euroVilla] adds a third home valued in euros.
final class ValuesFake {
  ValuesFake({this.canWrite = true, this.unsupported = false, this.euroVilla = false}) {
    entries = {
      'ast-0001': [
        _entry('val-v2', '16500.0000', '2026-08-15'),
        _entry('val-v1', '15800.0000', '2026-02-01'),
      ],
      'ast-0003': [_entry('val-o1', '4200.0000', '2026-07-12')],
      'ast-0101': [
        _entry('val-h3', '410000.0000', '2026-05-02'),
        _entry('val-h2', '400000.0000', '2026-01-10'),
        _entry('val-h1', '380000.0000', '2025-06-01'),
      ],
      'ast-0102': [_entry('val-c1', '90000.0000', '2026-03-01')],
      if (euroVilla) 'ast-0103': [_entry('val-e1', '250000.0000', '2026-04-01', 'EUR')],
    };
  }

  final bool canWrite;
  final bool unsupported;
  final bool euroVilla;
  late Map<String, List<Map<String, Object?>>> entries;

  static const names = {
    'ast-0001': ('Subaru Outback', 'VEHICLE'),
    'ast-0003': ('1968 Gibson guitar', 'OTHER'),
    'ast-0101': ('Family home', 'PROPERTY'),
    'ast-0102': ('Holiday cabin', 'PROPERTY'),
    'ast-0103': ('Villa', 'PROPERTY'),
  };

  /// Answered once, to the next write.
  HistoryAnswer? refuseNext;

  /// The JSON body of every write received, in order.
  final List<Object?> bodies = [];

  /// Every `GET .../value-history` and `values/history` asked, as `kind-or-id range`.
  final List<String> asked = [];
  int _next = 10;

  static Map<String, Object?> _entry(String id, String value, String date, [String? currency]) => {
    'id': id,
    'value': value,
    'currency': currency ?? 'USD',
    'date': date,
    'source': 'MANUAL',
    'createdAt': '2026-08-01T09:00:00Z',
  };

  String _currency(String id) => entries[id]!.first['currency']! as String;

  List<Map<String, Object?>> _ascending(String id) =>
      [...entries[id]!]..sort((a, b) => (a['date']! as String).compareTo(b['date']! as String));

  /// The step line the server sends: a point at each change, and one at today.
  List<Map<String, Object?>> _points(String id) {
    final today = shapeToday.toIso8601String().substring(0, 10);
    final asc = _ascending(id);
    return [
      for (final e in asc) {'day': e['date'], 'value': e['value']},
      if (asc.last['date'] != today) {'day': today, 'value': asc.last['value']},
    ];
  }

  /// The sum of [ids] on each day any of them changes: an asset adds nothing before its first value.
  List<Map<String, Object?>> _total(List<String> ids) {
    final days = {
      for (final id in ids)
        for (final p in _points(id)) p['day']! as String,
    }.toList()..sort();
    return [
      for (final day in days)
        {
          'day': day,
          'value': [for (final id in ids) _valueOn(id, day)]
              .fold(Decimal.zero, (a, b) => a + b)
              .toStringAsFixed(4),
        },
    ];
  }

  Decimal _valueOn(String id, String day) {
    final held = _points(id).where((p) => (p['day']! as String).compareTo(day) <= 0);
    return held.isEmpty ? Decimal.zero : Decimal.parse(held.last['value']! as String);
  }

  Map<String, Object?> _series(String id) => {
    'assetId': id,
    'name': names[id]!.$1,
    'kind': names[id]!.$2,
    'currency': _currency(id),
    'points': _points(id),
  };

  HistoryAnswer? answer(String method, Uri uri, Object? body) {
    final s = uri.pathSegments;
    if (s.length < 3 || s[0] != 'api' || s[1] != 'assets') return null;
    final isKind = s.length == 4 && s[2] == 'values' && s[3] == 'history';
    final isHistory = s.length == 4 && s[3] == 'value-history';
    final isEntries = (s.length == 4 || s.length == 5) && s[3] == 'value-entries';
    if (!isKind && !isHistory && !isEntries) return null;
    if (unsupported) return (status: 404, body: {'code': 'not-found'});
    if (isKind) {
      final kind = uri.queryParameters['kind']!;
      asked.add('$kind ${uri.queryParameters['range']}');
      final ids = [
        for (final e in names.entries)
          if (e.value.$2 == kind && entries.containsKey(e.key)) e.key,
      ];
      return (
        status: 200,
        body: {
          'kind': kind,
          'currency': 'USD',
          'total': _total([
            for (final id in ids)
              if (_currency(id) == 'USD') id,
          ]),
          'series': [for (final id in ids) _series(id)],
        },
      );
    }
    final id = s[2];
    if (!entries.containsKey(id)) return (status: 404, body: {'code': 'not-found'});
    if (isHistory) {
      asked.add('$id ${uri.queryParameters['range']}');
      return (status: 200, body: _series(id));
    }
    if (method == 'GET') {
      return (
        status: 200,
        body: {
          'content': [for (final e in _newestFirst(id)) e],
          'totalElements': entries[id]!.length,
          'totalPages': 1,
          'number': 0,
          'size': 200,
        },
      );
    }
    bodies.add(body);
    if (!canWrite) return (status: 403, body: {'code': 'read-only-role'});
    final refusal = refuseNext;
    if (refusal != null) {
      refuseNext = null;
      return refusal;
    }
    if (method == 'POST') {
      final b = body! as Map<String, Object?>;
      final added = _entry(
        'val-n${_next++}',
        Decimal.parse(b['value']! as String).toStringAsFixed(4),
        b['date']! as String,
        _currency(id),
      );
      // The member's own entry for a day is replaced, as the server does.
      entries[id] = [
        for (final e in entries[id]!)
          if (e['date'] != added['date']) e,
        added,
      ];
      return (status: 201, body: added);
    }
    if (entries[id]!.length == 1) return (status: 409, body: {'code': 'asset-value-last'});
    entries[id] = [
      for (final e in entries[id]!)
        if (e['id'] != s[4]) e,
    ];
    return (status: 204, body: null);
  }

  List<Map<String, Object?>> _newestFirst(String id) => _ascending(id).reversed.toList();

  /// The asset list as this fake has it: the homes added, each value the latest entry, and only the
  /// kinds in [only] when given. Used as `FixtureServer.transform`.
  Object? Function(String path, Object? body) assets({Set<String>? only}) => (path, body) {
    if (path != '/api/assets' || body is! JsonMap) return null;
    final content = (body['content']! as List<Object?>).whereType<JsonMap>().toList();
    final vehicle = content.firstWhere((a) => a['kind'] == 'VEHICLE');
    JsonMap home(String id) => {
      ...vehicle,
      'id': id,
      'name': names[id]!.$1,
      'kind': names[id]!.$2,
      'currency': _currency(id),
      // Secures no loan: the copy of the vehicle has not got its car loan.
      'debtId': null,
      'debtName': null,
      'debtBalance': null,
      'debtCurrency': null,
      'equity': null,
      'equityReason': null,
    };
    final all = [...content, home('ast-0101'), home('ast-0102'), if (euroVilla) home('ast-0103')];
    return {
      ...body,
      'content': [
        for (final a in all)
          if (only == null || only.contains(a['kind']))
            if (entries[a['id']] case final list?)
              {
                ...a,
                'value': _newestFirst(a['id']! as String).first['value'],
                'valueAsOf': _newestFirst(a['id']! as String).first['date'],
                'version': list.length,
              }
            else
              a,
      ],
    };
  };

  void installOn(FixtureServer server, {Set<String>? only}) {
    server
      ..intercept = answer
      ..transform = assets(only: only);
  }
}
