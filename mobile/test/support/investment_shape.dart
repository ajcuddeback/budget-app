import 'package:budget_owl/core/json/json.dart';

import 'asset_values_shape.dart';
import 'fixture_server.dart';

/// An investment's holdings routes (#99) as the demo household would see them on 20 August 2026,
/// **written by hand** and served through [FixtureServer.intercept]: *shape* fixtures, not claims
/// about the backend's arithmetic. The figures are the ones `DemoFixtureIT` generates for the web
/// harness (`tools/ui/fixtures/investment-api.generated.ts`), copied so the two clients are checked
/// against one household.
///
/// The recording's own assets come through, plus "Retirement brokerage" (`ast-0201`): VTI, BND and
/// AAPL with a cash line. [bank] makes it valued by the bank; [unsupported] answers 404 on every
/// holdings route, as a server a release behind does; [empty] holds nothing yet.
final class InvestmentFake {
  InvestmentFake({
    this.canWrite = true,
    this.bank = false,
    this.unsupported = false,
    this.empty = false,
    this.feedOn = false,
    this.moves = false,
    this.bankCheck,
    this.bankValueAsOf = '2026-08-20',
    ValuesFake? values,
  }) : values = values ?? ValuesFake(canWrite: canWrite);

  static const id = 'ast-0201';

  final bool canWrite;
  final bool bank;
  final bool unsupported;
  final bool empty;
  final bool feedOn;

  /// The investment's `bankCheck` (#174); none, as a server a release behind sends.
  final Map<String, Object?>? bankCheck;

  /// The day of the bank's figure, for a bank-valued investment.
  final String bankValueAsOf;

  /// Answers `/api/assets/{id}/moves` (#161) with two moves and a growth line; without it the
  /// route answers 404, as a server a release behind does.
  final bool moves;
  final ValuesFake values;

  /// Answered once, to the next write.
  HistoryAnswer? refuseNext;

  /// `METHOD path` and body of every write received, in order.
  final List<(String, Object?)> writes = [];

  /// Every holdings range asked.
  final List<String> ranges = [];

  static Map<String, Object?> _price(String price, String date, String source) => {
    'price': price,
    'currency': 'USD',
    'date': date,
    'source': source,
  };

  List<Map<String, Object?>> get _positions => empty
      ? const []
      : [
          {
            'id': 'pos-0003',
            'symbol': 'AAPL',
            'name': null,
            'type': 'STOCK',
            'source': bank ? 'BANK' : 'MANUAL',
            'quantity': '12.00000000',
            'price': _price('224.5300', '2026-08-19', bank ? 'BANK' : 'FEED'),
            'value': '2694.3600',
            'change': '146.7600',
            'priced': true,
            'version': 1,
          },
          {
            'id': 'pos-0002',
            'symbol': 'BND',
            'name': 'Vanguard Total Bond Market',
            'type': 'BOND',
            'source': bank ? 'BANK' : 'MANUAL',
            'quantity': '60.00000000',
            'price': _price('72.1500', '2026-03-02', bank ? 'BANK' : 'MANUAL'),
            'value': '4329.0000',
            'change': '0.0000',
            'priced': true,
            'version': 1,
          },
          {
            'id': 'pos-0001',
            'symbol': 'VTI',
            'name': 'Vanguard Total Stock Market',
            'type': 'FUND',
            'source': bank ? 'BANK' : 'MANUAL',
            'quantity': '42.50000000',
            'price': _price('268.4000', '2026-08-19', bank ? 'BANK' : 'MANUAL'),
            'value': '11407.0000',
            'change': '565.2500',
            'priced': true,
            'version': 2,
          },
        ];

  Map<String, Object?> get holdings => {
    'assetId': id,
    'currency': 'USD',
    'range': '1m',
    'positions': _positions,
    'cash': empty
        ? null
        : {
            'id': 'pos-0004',
            'symbol': null,
            'name': null,
            'type': 'CASH',
            'source': bank ? 'BANK' : 'MANUAL',
            'quantity': '1250.00000000',
            'price': null,
            'value': '1250.0000',
            'change': '0.0000',
            'priced': true,
            'version': 1,
          },
    'allocation': empty
        ? const <Object?>[]
        : [
            {'type': 'STOCK', 'value': '2694.3600', 'share': '0.1369'},
            {'type': 'BOND', 'value': '4329.0000', 'share': '0.2200'},
            {'type': 'FUND', 'value': '11407.0000', 'share': '0.5796'},
            {'type': 'CASH', 'value': '1250.0000', 'share': '0.0635'},
          ],
    'total': empty ? '0.0000' : '19680.3600',
    'unpriced': 0,
    'bankLinked': bank,
  };

  /// VTI's entries: typed, or for a bank-valued investment, the bank's (#90).
  Map<String, List<Map<String, Object?>>> get _entries => {
    'pos-0001': [
      {
        'id': 'ive-2',
        'kind': 'BOUGHT',
        'date': '2026-06-03',
        'quantity': '2.50000000',
        'source': bank ? 'BANK' : 'MANUAL',
        'opening': false,
        'createdAt': '2026-08-20T12:00:00Z',
      },
      {
        'id': 'ive-1',
        'kind': 'BOUGHT',
        'date': '2026-03-02',
        'quantity': '40.00000000',
        'source': bank ? 'BANK' : 'MANUAL',
        'opening': true,
        'createdAt': '2026-08-20T12:00:00Z',
      },
    ],
  };

  static Map<String, Object?> _move(String moveId, String kind, String amount) => {
    'id': moveId,
    'assetId': id,
    'transactionId': 'txn-$moveId',
    'kind': kind,
    'date': '2026-08-10',
    'amount': amount,
    'currency': 'USD',
    'accountId': 'acc-0001',
    'accountName': 'Everyday Checking',
    'recordedTransaction': true,
    'filedBy': 'PERSON',
    'fromBank': false,
    'valueRule': 'CASH_LINE',
    'valueChanged': true,
  };

  /// What `/moves` answers: $500 in, $100 out, and $212.01 of growth since 20 July.
  Map<String, Object?> get movesBody => {
    'assetId': id,
    'currency': 'USD',
    'range': '1m',
    'from': '2026-07-20',
    'to': '2026-08-20',
    'putIn': '500.0000',
    'takenOut': '100.0000',
    'valueAtStart': '19068.3500',
    'valueAtEnd': '19680.3600',
    'growth': '212.0100',
    'valueRule': 'CASH_LINE',
    'moves': [_move('mov-2', 'WITHDRAWAL', '100.0000'), _move('mov-1', 'CONTRIBUTION', '500.0000')],
    'count': 2,
  };

  HistoryAnswer? answer(String method, Uri uri, Object? body) {
    final s = uri.pathSegments;
    if (method == 'GET' && uri.path == '/api/security-prices') {
      if (unsupported) return (status: 404, body: {'code': 'not-found'});
      return (
        status: 200,
        body: {'enabled': feedOn, 'configured': true, 'source': 'api.tiingo.com'},
      );
    }
    if (method == 'GET' &&
        uri.path == '/api/assets/values/history' &&
        uri.queryParameters['kind'] == 'INVESTMENT') {
      final points = [
        {'day': '2026-07-20', 'value': '18968.3500'},
        {'day': '2026-08-20', 'value': '19680.3600'},
      ];
      return (
        status: 200,
        body: {
          'kind': 'INVESTMENT',
          'currency': 'USD',
          'total': points,
          'series': [
            {
              'assetId': id,
              'name': 'Retirement brokerage',
              'kind': 'INVESTMENT',
              'currency': 'USD',
              'points': points,
            },
          ],
        },
      );
    }
    if (s.length >= 4 && s[1] == 'assets' && s[2] == id && s[3] == 'moves') {
      // Without [moves], the server a release behind: no such route.
      if (!moves) return (status: 404, body: {'code': 'not-found'});
      if (method == 'GET') return (status: 200, body: movesBody);
      writes.add(('$method ${uri.path}', body));
      if (!canWrite) return (status: 403, body: {'code': 'read-only-role'});
      final refusal = refuseNext;
      if (refusal != null) {
        refuseNext = null;
        return refusal;
      }
      if (method == 'DELETE') return (status: 204, body: null);
      return (status: 201, body: _move('mov-new', 'CONTRIBUTION', '500.0000'));
    }
    if (s.length < 4 || s[0] != 'api' || s[1] != 'assets' || s[2] != id || s[3] != 'positions') {
      return values.answer(method, uri, body);
    }
    if (unsupported) return (status: 404, body: {'code': 'not-found'});
    if (method == 'GET' && s.length == 4) {
      ranges.add(uri.queryParameters['range'] ?? '');
      return (status: 200, body: {...holdings, 'range': uri.queryParameters['range']});
    }
    if (method == 'GET' && s.length == 6 && s[5] == 'entries') {
      final list = _entries[s[4]] ?? const <Map<String, Object?>>[];
      return (
        status: 200,
        body: {
          'content': list,
          'page': 0,
          'size': 200,
          'totalElements': list.length,
          'totalPages': 1,
        },
      );
    }
    writes.add(('$method ${uri.path}', body));
    if (!canWrite) return (status: 403, body: {'code': 'read-only-role'});
    final refusal = refuseNext;
    if (refusal != null) {
      refuseNext = null;
      return refusal;
    }
    if (method == 'DELETE') return (status: 204, body: null);
    return (status: method == 'POST' ? 201 : 200, body: <String, Object?>{'id': 'pos-new'});
  }

  /// The asset list with the investment added, after [values]' own changes.
  Object? Function(String path, Object? body) assets({Set<String>? only}) => (path, body) {
    if (path != '/api/assets' || body is! JsonMap) return null;
    final changed = values.assets(only: only)(path, body)! as JsonMap;
    final content = (changed['content']! as List<Object?>).whereType<JsonMap>().toList();
    // The recording's vehicle, for every field an asset carries; filtered out of [content] by [only].
    final vehicle = (body['content']! as List<Object?>).whereType<JsonMap>().firstWhere(
      (a) => a['kind'] == 'VEHICLE',
    );
    final investment = {
      ...vehicle,
      'id': id,
      'name': 'Retirement brokerage',
      'kind': 'INVESTMENT',
      'currency': 'USD',
      'valuation': bank ? 'MANUAL' : 'HOLDINGS',
      'value': empty ? null : '19680.3600',
      'valueAsOf': bank ? bankValueAsOf : null,
      'debtId': null,
      'debtName': null,
      'debtBalance': null,
      'debtCurrency': null,
      'equity': null,
      'equityReason': 'no-debt',
      'valueSource': bank ? 'BANK' : null,
      'positionCount': empty ? 0 : 4,
      'unpricedPositions': 0,
      'bankLinked': bank,
      'bankCheck': ?bankCheck,
      'version': 6,
    };
    return {
      ...changed,
      'content': [...content, if (only == null || only.contains('INVESTMENT')) investment],
    };
  };

  void installOn(FixtureServer server, {Set<String>? only}) {
    server
      ..intercept = answer
      ..transform = assets(only: only);
  }
}
