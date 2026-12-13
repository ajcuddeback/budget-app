import 'package:decimal/decimal.dart';

import 'fixture_server.dart';

/// Sell, Add more and History (#103) as the demo household would see them on 20 August 2026,
/// **written by hand** and served through [FixtureServer.intercept] and [FixtureServer.transform]:
/// *shape* fixtures for the routes and fields the recording predates, not claims about the
/// backend's arithmetic (the server's own tests assert balances and gains). Kept just far enough for
/// a widget test to read what was sent and see the holding, the history, the Sold section and the
/// account balances move.
///
/// The household is the recording's own (a gold holding `ast-0002`, a guitar `ast-0003` under Other,
/// a car `ast-0001`) with two USD accounts, `acc-0001` Everyday Checking and `acc-0002` Emergency
/// Fund, and a Euro account that is never offered for a USD asset.
final class SaleFake {
  SaleFake({
    this.canWrite = true,
    this.release = '0.6.1',
    this.guitarSold = false,
    this.goldSoldOut = false,
    this.oneUsdAccount = false,
    this.valueRoutes = false,
  }) {
    guitarSoldNow = guitarSold;
    entries = [
      _entry(
        'ent-0004',
        'SOLD',
        '2026-07-01',
        '10.000000',
        amount: '700.0000',
        gain: '100.0000',
        txn: 'txn-0002',
        account: 'acc-0002',
        cost: '600.0000',
      ),
      _entry(
        'ent-0003',
        'BOUGHT',
        '2026-05-12',
        '40.000000',
        amount: '2400.0000',
        txn: 'txn-0001',
        account: 'acc-0001',
      ),
      _entry('ent-0002', 'BOUGHT', '2026-03-02', '0.500000'),
      _entry('ent-0001', 'BOUGHT', '2026-01-15', '49.380000', opening: true),
    ];
    if (goldSoldOut) {
      entries.insert(
        0,
        _entry(
          'ent-0005',
          'SOLD',
          '2026-08-10',
          '79.880000',
          amount: '5000.0000',
          txn: 'txn-0003',
          account: 'acc-0001',
        ),
      );
      holding = '0.000000';
      goldSoldOn = '2026-08-10';
    }
    moved = {'acc-0001': Decimal.zero, 'acc-0002': Decimal.zero};
    if (guitarSold) {
      // Sold on the 18th for 4,000 into Everyday Checking: the deposit is already in its balance.
      guitarSoldAmount = '4000.0000';
      guitarSoldAccount = 'acc-0001';
      guitarSoldTransaction = 'txn-0005';
      moved['acc-0001'] = Decimal.parse('4000');
    }
  }

  final bool canWrite;

  /// The newest release in the server's notes, or null for a server with no notes at all (404).
  final String? release;
  final bool guitarSold;
  final bool goldSoldOut;

  /// Everyday Checking is the household's only open dollar account (#105), so Sell and Add more
  /// preselect it. Off, there are two, and nothing is chosen for the person.
  final bool oneUsdAccount;

  /// The server has the value routes (#102), so a non-metal's name links to its Value history.
  final bool valueRoutes;

  static const gold = 'ast-0002';
  static const guitar = 'ast-0003';

  late List<Map<String, Object?>> entries;
  String holding = '79.880000';
  String? goldSoldOn;
  late bool guitarSoldNow;
  String? guitarSoldAmount;
  String? guitarSoldAccount;
  String? guitarSoldTransaction;

  /// What each account's balance has moved by since the recording, as the server would have it.
  late Map<String, Decimal> moved;

  /// Answered once, to the next write.
  HistoryAnswer? refuseNext;

  /// The gain the next sale of gold will answer with (the server's figure), if any.
  String? nextGain;
  String? nextCost;

  /// The JSON body of every write received, as `METHOD path body`.
  final List<String> writes = [];
  final List<Object?> bodies = [];
  int _next = 6;
  int _txn = 10;

  static Map<String, Object?> _entry(
    String id,
    String kind,
    String date,
    String quantity, {
    String? amount,
    String? txn,
    String? account,
    bool opening = false,
    String? cost,
    String? gain,
  }) => {
    'id': id,
    'kind': kind,
    'date': date,
    'quantity': quantity,
    'createdAt': '2026-08-01T09:00:00Z',
    'amount': amount,
    'transactionId': txn,
    'accountId': account,
    'opening': opening,
    'costBasis': cost,
    'gain': gain,
  };

  Decimal _signed(Map<String, Object?> e) {
    final q = Decimal.parse(e['quantity']! as String);
    return e['kind'] == 'SOLD' ? -q : q;
  }

  String _six(Decimal d) => d.toStringAsFixed(6);
  String _four(String typed) => Decimal.parse(typed).toStringAsFixed(4);

  void _credit(String? account, Decimal by) {
    if (account != null) moved[account] = (moved[account] ?? Decimal.zero) + by;
  }

  HistoryAnswer? _refused() {
    final refusal = refuseNext;
    refuseNext = null;
    return refusal;
  }

  HistoryAnswer? intercept(String method, Uri uri, Object? body) {
    final path = uri.pathSegments;
    if (method == 'POST' && uri.path == '/api/assets') {
      // A new holding, with what was paid (#103): the body is what a test reads.
      writes.add('POST /api/assets');
      bodies.add(body);
      return (
        status: 201,
        body: {'id': 'ast-0099', 'name': (body! as Map<String, Object?>)['name']},
      );
    }
    if (method == 'GET' && uri.path == '/api/release-notes') {
      final newest = release;
      if (newest == null) return null;
      return (
        status: 200,
        body: {
          'releases': [
            {'version': newest, 'date': '2026-12-01', 'whatsNew': <String>[], 'fixed': <String>[]},
          ],
        },
      );
    }
    // The value routes (#102) are another fake's (ValuesFake): here a server without them, so a
    // tab for a kind reads no chart and links no Value history, and nothing is a miss.
    if (method == 'GET' && uri.path == '/api/assets/values/history') {
      if (valueRoutes) {
        return (
          status: 200,
          body: {
            'kind': uri.queryParameters['kind'],
            'currency': 'USD',
            'total': <Object?>[],
            'series': <Object?>[],
          },
        );
      }
      return (status: 404, body: {'code': 'not-found'});
    }
    if (path.length < 4 || path[0] != 'api' || path[1] != 'assets') return null;
    final id = path[2];
    // A page for a sold asset's Value history to open on; it has no entries of its own here.
    if (valueRoutes && method == 'GET' && path[3] == 'value-entries') {
      return (
        status: 200,
        body: {'content': <Object?>[], 'page': 0, 'size': 200, 'totalElements': 0, 'totalPages': 0},
      );
    }
    if (valueRoutes && method == 'GET' && path[3] == 'value-history') {
      return (
        status: 200,
        body: {
          'assetId': id,
          'name': 'asset',
          'kind': 'OTHER',
          'currency': 'USD',
          'points': <Object?>[],
        },
      );
    }
    if (path[3] == 'sale') return _sale(method, id, body);
    if (path[3] == 'metal-entries' && id == gold) {
      return _entries(method, path.length == 5 ? path[4] : null, body);
    }
    return null;
  }

  HistoryAnswer _sale(String method, String id, Object? body) {
    writes.add('$method /api/assets/$id/sale');
    bodies.add(body);
    if (!canWrite) return (status: 403, body: {'code': 'read-only-role'});
    final refusal = _refused();
    if (refusal != null) return refusal;
    if (method == 'DELETE') {
      if (id != guitar || !guitarSoldNow) return (status: 409, body: {'code': 'asset-not-sold'});
      guitarSoldNow = false;
      if (guitarSoldTransaction != null) {
        _credit(guitarSoldAccount, -Decimal.parse(guitarSoldAmount!));
      }
      guitarSoldAmount = guitarSoldAccount = guitarSoldTransaction = null;
      return (status: 204, body: null);
    }
    final b = body! as Map<String, Object?>;
    final into = b['intoAccountId'] as String?;
    final amount = _four(b['amount']! as String);
    final txn = into == null ? null : 'txn-${(_txn++).toString().padLeft(4, '0')}';
    if (id == guitar) {
      if (guitarSoldNow) return (status: 409, body: {'code': 'asset-already-sold'});
      guitarSoldNow = true;
      guitarSoldAmount = amount;
      guitarSoldAccount = into;
      guitarSoldTransaction = txn;
      _credit(into, Decimal.parse(amount));
      return (
        status: 200,
        body: {
          'assetId': id,
          'kind': 'OTHER',
          'date': b['date'],
          'received': amount,
          'currency': 'USD',
          'entryId': null,
          'quantity': null,
          'holdingQuantity': null,
          'soldOut': true,
          'transactionId': txn,
          'accountId': into,
          'costBasis': null,
          'gain': null,
          'version': 1,
        },
      );
    }
    final held = Decimal.parse(holding);
    final quantity = b['quantity'] == null ? held : Decimal.parse(b['quantity']! as String);
    final entry = _entry(
      'ent-${(_next++).toString().padLeft(4, '0')}',
      'SOLD',
      b['date']! as String,
      _six(quantity),
      amount: amount,
      txn: txn,
      account: into,
      cost: nextCost,
      gain: nextGain,
    );
    entries.insert(0, entry);
    holding = _six(held - quantity);
    if (Decimal.parse(holding) == Decimal.zero) goldSoldOn = b['date']! as String;
    _credit(into, Decimal.parse(amount));
    return (
      status: 200,
      body: {
        'assetId': id,
        'kind': 'PRECIOUS_METAL',
        'date': b['date'],
        'received': amount,
        'currency': 'USD',
        'entryId': entry['id'],
        'quantity': entry['quantity'],
        'holdingQuantity': holding,
        'soldOut': Decimal.parse(holding) == Decimal.zero,
        'transactionId': txn,
        'accountId': into,
        'costBasis': nextCost,
        'gain': nextGain,
        'version': 8,
      },
    );
  }

  HistoryAnswer _entries(String method, String? entryId, Object? body) {
    if (method == 'GET') {
      return (
        status: 200,
        body: {
          'content': entries,
          'totalElements': entries.length,
          'totalPages': 1,
          'number': 0,
          'size': 200,
        },
      );
    }
    writes.add('$method /api/assets/$gold/metal-entries${entryId == null ? '' : '/$entryId'}');
    bodies.add(body);
    if (!canWrite) return (status: 403, body: {'code': 'read-only-role'});
    final refusal = _refused();
    if (refusal != null) return refusal;
    if (method == 'POST') {
      final b = body! as Map<String, Object?>;
      final amount = b['amount'] == null ? null : _four(b['amount']! as String);
      final from = b['fromAccountId'] as String?;
      final txn = from == null ? null : 'txn-${(_txn++).toString().padLeft(4, '0')}';
      final q = b['quantity']! as String;
      final added = _entry(
        'ent-${(_next++).toString().padLeft(4, '0')}',
        b['kind']! as String,
        b['date']! as String,
        q.contains('.') ? q : '$q.000000',
        amount: amount,
        txn: txn,
        account: from,
      );
      entries.insert(0, added);
      holding = _six(Decimal.parse(holding) + _signed(added));
      if (from != null) _credit(from, -Decimal.parse(amount!));
      return (status: 201, body: {...added, 'holdingQuantity': holding});
    }
    final entry = entries.firstWhere((e) => e['id'] == entryId);
    if (method == 'PATCH') {
      entry['amount'] = _four((body! as Map<String, Object?>)['amount']! as String);
      return (status: 200, body: entry);
    }
    entries.remove(entry);
    holding = _six(Decimal.parse(holding) - _signed(entry));
    if (Decimal.parse(holding) != Decimal.zero) goldSoldOn = null;
    // A purchase's payment goes back; a sale's deposit leaves. Only what the entry recorded.
    if (entry['transactionId'] != null) {
      final amount = Decimal.parse(entry['amount']! as String);
      _credit(entry['accountId'] as String?, entry['kind'] == 'SOLD' ? -amount : amount);
    }
    return (status: 204, body: null);
  }

  /// The asset list with the gold and the guitar as this fake now has them, and the accounts with
  /// the balances it has moved.
  Object? transform(String path, Object? body) {
    if (body is! Map<String, Object?>) return null;
    if (path == '/api/assets') {
      return {
        ...body,
        'content': [
          for (final a in body['content']! as List<Object?>)
            if (a is Map<String, Object?>) _asset(a) else a,
        ],
      };
    }
    if (path == '/api/accounts') {
      return {
        ...body,
        'content': [
          for (final a in body['content']! as List<Object?>)
            if (a is Map<String, Object?> &&
                oneUsdAccount &&
                a['currency'] == 'USD' &&
                a['id'] != 'acc-0001')
              ..._none
            else if (a is Map<String, Object?>)
              {
                ...a,
                'balance':
                    (Decimal.parse(a['balance']! as String) + (moved[a['id']] ?? Decimal.zero))
                        .toStringAsFixed(4),
              }
            else
              a,
          {
            'id': 'acc-0009',
            'name': 'Euro savings',
            'lastFour': null,
            'type': 'SAVINGS',
            'currency': 'EUR',
            'openingBalance': '0.0000',
            'balance': '0.0000',
            'empty': true,
            'archived': false,
            'creditLimit': null,
            'statementDay': null,
            'dueDay': null,
            'apr': null,
            'createdAt': '2026-08-20T12:00:00Z',
            'updatedAt': '2026-08-20T12:00:00Z',
            'version': 0,
          },
        ],
      };
    }
    return null;
  }

  Map<String, Object?> _asset(Map<String, Object?> a) {
    if (a['id'] == gold) {
      final out = Decimal.parse(holding) == Decimal.zero;
      return {
        ...a,
        'quantity': holding,
        'sold': out,
        'soldOn': out ? goldSoldOn : null,
        if (out) 'value': '0.0000',
      };
    }
    if (a['id'] == guitar && guitarSoldNow) {
      return {
        ...a,
        'sold': true,
        'soldOn': '2026-08-18',
        'soldAmount': guitarSoldAmount,
        'soldTransactionId': guitarSoldTransaction,
        'soldAccountId': guitarSoldAccount,
        'value': '0.0000',
      };
    }
    return a;
  }

  void installOn(FixtureServer server) {
    server
      ..intercept = intercept
      ..transform = transform;
  }
}

/// Spread in place of an account the household does not have.
const _none = <Object?>[];
