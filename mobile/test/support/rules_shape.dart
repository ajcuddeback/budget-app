import 'package:budget_owl/core/json/json.dart';

import 'fixture_server.dart';

/// Rules and "Looks like a bill" (#97, #98), **written by hand** to transaction-rules.md and
/// bills-and-income.md, API: every recording predates them. Installed in front of a fixture's own
/// answers; every write is kept, with its body, in [writes].
final class RulesServer {
  RulesServer({List<JsonMap>? rules, List<JsonMap>? suggestions})
    : rules = rules ?? [kroger, blueBottle],
      suggestions = suggestions ?? [netflix];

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
      if (!path.startsWith('/api/rules') &&
          !path.startsWith('/api/rule-runs') &&
          !path.startsWith('/api/bill-suggestions')) {
        return earlier?.call(method, uri, body);
      }
      if (method == 'GET' && path == '/api/rules') return _page(rules);
      if (method == 'GET' && path == '/api/bill-suggestions') return _page(suggestions);
      writes.add(('$method $path', body));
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
