import 'package:nightjar/core/json/json.dart';

import 'fixture_server.dart';

/// Rules and "Looks like a bill" (#97, #98), **written by hand** to transaction-rules.md and
/// bills-and-income.md, API: every recording predates them. Installed in front of a fixture's own
/// answers; every write is kept, with its body, in [writes].
final class RulesServer {
  RulesServer({
    List<JsonMap>? rules,
    List<JsonMap>? suggestions,
    List<JsonMap>? billNames,
    List<JsonMap>? bankRows,
    this.overview = true,
    this.bankConnected = false,
  }) : rules = rules ?? [kroger, blueBottle],
       suggestions = suggestions ?? [netflix],
       billNames = billNames ?? [],
       bankRows = bankRows ?? [];

  /// One of VOLTA's statement names, as the Rules screen's overview lists it (#196).
  static const JsonMap volta = {
    'id': 'name-volta',
    'billId': 'bill-volta',
    'billName': 'VOLTA',
    'billActive': true,
    'matchKind': 'CONTAINS',
    'matchText': 'VOLTA PIONEER',
    'accountId': 'acct-checking',
    'accountName': 'Checking',
    'amountFrom': '60.0000',
    'amountTo': '80.0000',
    'currency': 'USD',
    'debtName': null,
    'remembered': false,
    'recent': {
      'count': 2,
      'latest': {
        'date': '2026-08-03',
        'amount': '-65.0000',
        'currency': 'USD',
        'payeeName': 'VOLTA PIONEER GAS',
      },
    },
  };

  /// A car loan's name, remembered from a payment, whose bill pays a debt.
  static final JsonMap carLoan = {
    ...volta,
    'id': 'name-car',
    'billId': 'bill-car',
    'billName': 'Car loan',
    'matchKind': 'STARTS_WITH',
    'matchText': 'HONDA FIN',
    'accountId': null,
    'accountName': null,
    'amountFrom': '342.1800',
    'amountTo': '342.1800',
    'debtName': 'Honda',
    'remembered': true,
    'recent': {'count': 0, 'latest': null},
  };

  /// A remembered *Paid from an account Budget Owl doesn't track*.
  static const JsonMap outside = {
    'transactionId': 'txn-outside',
    'answer': 'OUTSIDE',
    'date': '2026-08-05',
    'amount': '-250.0000',
    'currency': 'USD',
    'payeeName': 'PAYMENT THANK YOU',
    'accountName': 'Visa',
  };

  static const JsonMap kroger = {
    'id': 'rule-kroger',
    'position': 0,
    'matchKind': 'CONTAINS',
    'matchText': 'KROGER',
    'payeeId': null,
    'accountId': null,
    'accountName': null,
    'amountMin': '10.0000',
    'amountMax': null,
    'categoryId': 'cat-groceries',
    'categoryName': 'Groceries',
    'categoryArchived': false,
    'renameTo': 'Kroger',
    'lastRun': null,
    'version': 0,
  };

  static final JsonMap blueBottle = {
    ...kroger,
    'id': 'rule-blue',
    'position': 1,
    'matchKind': 'STARTS_WITH',
    'matchText': 'SQ *BLUE',
    'amountMin': null,
    'renameTo': null,
  };

  static const JsonMap netflix = {
    'payeeId': 'payee-netflix',
    'payeeName': 'NETFLIX.COM',
    'accountId': 'acct-checking',
    'accountName': 'Checking',
    'amount': '15.4900',
    'amountVaries': false,
    'tolerance': null,
    'cadence': 'MONTHLY',
    'occurrences': 3,
    'lastDate': '2026-08-03',
    'nextDate': '2026-09-03',
    'categoryId': null,
    'schedule': {
      'kind': 'MONTHLY',
      'dayOfMonth': 3,
      'month': null,
      'dayOfWeek': null,
      'anchorDate': null,
    },
  };

  List<JsonMap> rules;
  List<JsonMap> suggestions;
  List<JsonMap> billNames;
  List<JsonMap> bankRows;

  /// False for a server a release behind, which answers the overview and summary with 404.
  final bool overview;
  final bool bankConnected;

  /// Every bill's statement names as `GET /api/bills/{id}/statement-names` has them, by bill.
  List<JsonMap> namesOf(String billId) => [
    for (final name in billNames)
      if (name['billId'] == billId)
        {
          'id': name['id'],
          'matchKind': name['matchKind'],
          'matchText': name['matchText'],
          'accountId': name['accountId'],
          'accountName': name['accountName'],
        },
  ];

  static const HistoryAnswer _behind = (
    status: 404,
    body: {'status': 404, 'code': 'request-rejected', 'title': 'Request rejected'},
  );

  /// Every write, as `METHOD /path` and its body.
  final List<(String, Object?)> writes = [];

  static HistoryAnswer _page(List<JsonMap> content) => (
    status: 200,
    body: {
      'content': content,
      'page': 0,
      'size': content.isEmpty ? 1 : content.length,
      'totalElements': content.length,
      'totalPages': 1,
    },
  );

  /// Installs itself on [server], in front of whatever it already answers.
  void on(FixtureServer server) {
    final earlier = server.intercept;
    server.intercept = (method, uri, body) {
      final path = uri.path;
      final named = RegExp(r'^/api/bills/([^/]+)/statement-names$').firstMatch(path);
      final oneName = RegExp(r'^/api/bills/([^/]+)/statement-names/([^/]+)$').firstMatch(path);
      final answered = RegExp(r'^/api/bank-pairs/rows/([^/]+)/answer$').firstMatch(path);
      if (!path.startsWith('/api/rules') &&
          !path.startsWith('/api/rule-runs') &&
          !path.startsWith('/api/bill-suggestions') &&
          !(named != null && billNames.isNotEmpty) &&
          !(oneName != null && billNames.isNotEmpty) &&
          !(answered != null && method == 'DELETE')) {
        return earlier?.call(method, uri, body);
      }
      if (method == 'GET' && path == '/api/rules') return _page(rules);
      if (method == 'GET' && path == '/api/rules/overview') {
        if (!overview) return _behind;
        return (
          status: 200,
          body: {
            'recentDays': 90,
            'categorise': [
              for (final rule in rules)
                {
                  'rule': rule,
                  'recent': rule['id'] == 'rule-kroger'
                      ? {
                          'count': 3,
                          'latest': {
                            'date': '2026-08-02',
                            'amount': '-54.2000',
                            'currency': 'USD',
                            'payeeName': 'Kroger',
                          },
                        }
                      : {'count': 0, 'latest': null},
                },
            ],
            'bills': billNames,
            'bankRows': bankRows,
            'bankRowsMore': 0,
          },
        );
      }
      if (method == 'GET' && path == '/api/rules/summary') {
        if (!overview) return _behind;
        final count = rules.length + billNames.length + bankRows.length;
        return (status: 200, body: {'listed': bankConnected || count > 0, 'count': count});
      }
      if (named != null && method == 'GET') {
        return (status: 200, body: {'names': namesOf(named.group(1)!)});
      }
      if (method == 'GET' && path == '/api/bill-suggestions') return _page(suggestions);
      writes.add(('$method $path', body));
      if (named != null && method == 'PUT') {
        final billId = named.group(1)!;
        final template = billNames.firstWhere((name) => name['billId'] == billId);
        final sent = ((body! as JsonMap)['names']! as List<Object?>).cast<JsonMap>();
        billNames = [
          for (final name in billNames)
            if (name['billId'] != billId) name,
          for (final (i, one) in sent.indexed)
            {...template, 'id': 'name-new-$i', 'accountId': null, 'accountName': null, ...one},
        ];
        return (status: 200, body: {'names': namesOf(billId)});
      }
      if (oneName != null) {
        final nameId = oneName.group(2)!;
        final index = billNames.indexWhere((name) => name['id'] == nameId);
        if (index < 0) return (status: 404, body: {'status': 404, 'code': 'not-found'});
        if (method == 'DELETE') {
          billNames = [...billNames]..removeAt(index);
          return (status: 204, body: null);
        }
        final changed = {
          ...billNames[index],
          'accountId': null,
          'accountName': null,
          ...(body! as JsonMap),
          'id': '$nameId-edited',
        };
        billNames = [...billNames]..[index] = changed;
        return (status: 200, body: changed);
      }
      if (answered != null) {
        bankRows = [
          for (final row in bankRows)
            if (row['transactionId'] != answered.group(1)) row,
        ];
        return (status: 204, body: null);
      }
      if (method == 'PUT' && path == '/api/rules/order') {
        final ids = ((body! as JsonMap)['ids']! as List<Object?>).cast<String>();
        rules = [for (final id in ids) rules.firstWhere((r) => r['id'] == id)];
        return _page(rules);
      }
      if (path.endsWith('/apply-preview')) {
        return (
          status: 200,
          body: {
            'count': 2,
            'more': false,
            'limit': 2000,
            'rows': [
              {
                'id': 'txn-1',
                'accountId': 'acct-checking',
                'date': '2026-08-02',
                'amount': '-10.0000',
                'payeeName': 'KROGER #1',
              },
            ],
          },
        );
      }
      if (path.endsWith('/apply')) {
        return (
          status: 200,
          body: {'id': 'run-1', 'filed': 2, 'createdAt': '2026-08-20T10:00:00Z'},
        );
      }
      if (path.endsWith('/undo')) return (status: 200, body: {'restored': 2, 'leftAlone': 0});
      if (path == '/api/bill-suggestions/dismissals' && method == 'POST') {
        suggestions = [];
        return (status: 204, body: null);
      }
      if (path.startsWith('/api/bill-suggestions/dismissals/') && method == 'DELETE') {
        suggestions = [netflix];
        return (status: 204, body: null);
      }
      return (status: 204, body: null);
    };
  }
}
