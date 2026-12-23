import 'fixture_server.dart';

/// `/api/debt-plan/planned-extras` as the demo household would see it on 20 August 2026, **written
/// by hand** (see [FixtureServer.plannedExtras]): a *shape* fixture, not a claim about the backend's
/// arithmetic — the twin of the web's `tools/ui/fixtures/planned-extras.ts`. Amounts are strings.
///
/// It is a small in-memory server: it lists with the `debtId`, `month` and `from` filters, creates,
/// patches (by version) and deletes, and records every write. A test that wants the server to
/// refuse sets [refuse] with a problem and the next write gets it.
final class PlannedExtrasShape {
  PlannedExtrasShape(List<Map<String, Object?>> rows) : rows = [...rows];

  /// The rows, oldest month first.
  final List<Map<String, Object?>> rows;

  /// Every write answered, as `METHOD /path` with its body.
  final List<({String method, String? id, Object? body})> writes = [];

  /// A problem the next write answers with, once: `(status, code, params)`.
  ({int status, String code, Map<String, Object?> params})? refuse;

  /// The limits the server answers for `(month, excludeId)` (#128), `Let the plan decide` first;
  /// null is a server a release behind (404), which is what every other test sees.
  List<Map<String, Object?>> Function(String month, String? excludeId)? limits;

  /// Every limits read, as `month` or `month excluding id`.
  final List<String> limitReads = [];

  int _next = 100;

  HistoryAnswer answer(String method, String? id, Uri uri, Object? body) {
    if (method == 'GET' && id == 'limits') {
      final month = uri.queryParameters['month']!;
      final exclude = uri.queryParameters['excludeId'];
      final make = limits;
      if (make == null) return (status: 404, body: {'code': 'not-found'});
      limitReads.add(exclude == null ? month : '$month excluding $exclude');
      return (status: 200, body: {'month': month, 'limits': make(month, exclude)});
    }
    if (method == 'GET') return (status: 200, body: _page(uri.queryParameters));
    writes.add((method: method, id: id, body: body));
    final refusal = refuse;
    if (refusal != null) {
      refuse = null;
      return (
        status: refusal.status,
        body: {'code': refusal.code, 'params': refusal.params, 'status': refusal.status},
      );
    }
    switch (method) {
      case 'POST':
        final sent = body! as Map<String, Object?>;
        final row = plannedExtraJson(
          id: 'pex-${_next++}',
          debtId: sent['debtId'] as String?,
          debtName: sent['debtId'] == 'deb-0001' ? 'Visa' : null,
          month: sent['month']! as String,
          amount: '${sent['amount']}.0000',
          note: sent['note'] as String?,
        );
        rows
          ..add(row)
          ..sort((a, b) => (a['month']! as String).compareTo(b['month']! as String));
        return (status: 201, body: row);
      case 'PATCH':
        final row = rows.firstWhere((r) => r['id'] == id);
        final sent = body! as Map<String, Object?>;
        for (final entry in sent.entries) {
          if (entry.key != 'version') row[entry.key] = entry.value;
        }
        row['version'] = (row['version']! as int) + 1;
        return (status: 200, body: row);
      case 'DELETE':
        rows.removeWhere((r) => r['id'] == id);
        return (status: 204, body: null);
    }
    return (status: 405, body: {'code': 'method-not-allowed'});
  }

  Map<String, Object?> _page(Map<String, String> query) {
    final debtId = query['debtId'];
    final from = query['from'];
    final month = query['month'];
    final content = [
      for (final row in rows)
        if ((debtId == null || row['debtId'] == debtId) &&
            (from == null || (row['month']! as String).compareTo(from) >= 0) &&
            (month == null || row['month'] == month))
          row,
    ];
    return {
      'content': content,
      'page': 0,
      'size': 100,
      'totalElements': content.length,
      'totalPages': 1,
    };
  }
}

/// One planned extra, with the server's own fields. `paid` and `remaining` default to unpaid.
Map<String, Object?> plannedExtraJson({
  required String id,
  required String month,
  required String amount,
  String? debtId = 'deb-0001',
  String? debtName = 'Visa',
  String paid = '0.0000',
  String? remaining,
  String? note,
  Map<String, Object?>? target,
  bool? notNeeded,
  int version = 0,
}) => {
  'id': id,
  'debtId': debtId,
  'debtName': debtName,
  'month': month,
  'currency': 'USD',
  'amount': amount,
  'note': note,
  'paid': paid,
  'remaining': remaining ?? (paid == '0.0000' ? amount : '0.0000'),
  'counted': amount,
  'target': target ?? {'debtId': debtId, 'name': debtName, 'reason': null},
  'notNeeded': ?notNeeded,
  'version': version,
};

/// The demo household's: December's third paycheck, this month part-paid, and one gone by.
List<Map<String, Object?>> demoPlannedExtras() => [
  plannedExtraJson(id: 'pex-1', month: '2026-06', amount: '100.0000', paid: '100.0000'),
  plannedExtraJson(
    id: 'pex-2',
    month: '2026-08',
    amount: '500.0000',
    paid: '200.0000',
    remaining: '300.0000',
    note: 'Tax refund',
  ),
  plannedExtraJson(id: 'pex-3', month: '2026-12', amount: '2000.0000'),
];

/// One entry of the limits answer.
/// How a limit's maximum is reached, as the server says it.
Map<String, Object?> figuresJson(
  String opening,
  String interest,
  String planPayment, [
  String otherExtras = '0.0000',
]) => {
  'opening': opening,
  'interest': interest,
  'planPayment': planPayment,
  'otherExtras': otherExtras,
};

Map<String, Object?> limitJson(
  String? debtId,
  String maximum, {
  String currency = 'USD',
  String? targetDebtId,
  String? targetName,
  Map<String, Object?>? figures,
}) => {
  'debtId': debtId,
  'currency': currency,
  'maximum': maximum,
  // Absent, as the server sends them, when no rung owes (#134).
  'targetDebtId': ?targetDebtId,
  'targetName': ?targetName,
  'figures': ?figures,
};
