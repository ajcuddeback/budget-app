import 'package:budget_owl/core/json/json.dart';

import 'bank_shape.dart' show connection;
import 'fixture_server.dart';

/// **Use the bank's row** (rule 30), written by hand to "Rule 30 as built": every account reads as
/// linked, the household has a connection, and `POST /api/bank-candidates` offers one synced row
/// for each leg asked about.
final class BankRowServer {
  BankRowServer({this.connected = true, this.linked = true, this.status = 200, this.rows = true});

  /// Whether the household has a bank connection.
  final bool connected;

  /// Whether the accounts carry a `bank` object.
  final bool linked;

  /// How often the connections were asked for.
  int connectionReads = 0;

  /// `404`: a server older than rule 30.
  final int status;

  /// Whether the bank has a row for each leg.
  final bool rows;

  /// Every list of legs asked about.
  final List<List<Object?>> asked = [];

  /// Every write body, as `METHOD /path` and the body.
  final List<(String, Object?)> writes = [];

  /// Answered to the next write instead of a success.
  HistoryAnswer? refuse;

  /// Installs itself on [server], in front of whatever it already answers.
  void on(FixtureServer server, {bool answerWrites = true}) {
    final intercept = server.intercept;
    final transform = server.transform;
    server
      ..intercept = (method, uri, body) {
        if (method == 'POST' && uri.path == '/api/bank-candidates') return _candidates(body);
        if (method == 'GET' && uri.path == '/api/bank-connections') return _connections();
        final money =
            method != 'GET' &&
            RegExp(r'/(occurrences|paychecks)/|/payments$|card-payments$|/contributions$')
                .hasMatch(uri.path);
        if (money) {
          writes.add(('$method ${uri.path}', body));
          final refused = refuse;
          if (refused != null) {
            refuse = null;
            return refused;
          }
          if (answerWrites) return _done(uri.path, body! as JsonMap);
        }
        return intercept?.call(method, uri, body);
      }
      ..transform = (path, body) {
        final first = transform?.call(path, body) ?? body;
        if (!linked || path != '/api/accounts' || first is! Map) return first;
        final page = first as JsonMap;
        return {
          ...page,
          'content': [
            for (final account in page['content']! as List<Object?>)
              {
                ...account! as JsonMap,
                'bank': {'openQuestions': 0},
              },
          ],
        };
      };
  }

  HistoryAnswer _connections() {
    connectionReads++;
    return (
      status: 200,
      body: {
        'content': [if (connected) connection()],
        'page': 0,
        'size': 50,
        'totalElements': connected ? 1 : 0,
        'totalPages': 1,
      },
    );
  }

  HistoryAnswer _candidates(Object? body) {
    final legs = (body! as JsonMap)['legs']! as List<Object?>;
    asked.add(legs);
    if (status != 200) {
      return (status: status, body: {'status': status, 'code': 'request-rejected'});
    }
    return (
      status: 200,
      body: {
        'legs': [
          for (var i = 0; i < legs.length; i++)
            {
              'accountId': (legs[i]! as JsonMap)['accountId'],
              'candidates': [
                if (rows)
                  {
                    'token': 'tok-$i',
                    'transactionId': 'tx-bank-$i',
                    'date': '2026-08-19',
                    'amount': (legs[i]! as JsonMap)['amount'],
                    'currency': 'USD',
                    'payeeName': 'ACH DEBIT $i',
                    'note': null,
                  },
              ],
            },
        ],
      },
    );
  }

  HistoryAnswer _done(String path, JsonMap body) {
    if (path.endsWith('/payments')) {
      return (
        status: 201,
        body: {
          'id': 'pay-new',
          'debtId': 'deb-0001',
          'paidDate': body['paidDate'],
          'currency': 'USD',
          'amount': '1.0000',
          'interest': '0.0000',
          'principal': '1.0000',
          'balanceAfter': '1.0000',
          'note': null,
          'paidFromAccountId': body['paidFromAccountId'],
        },
      );
    }
    if (path == '/api/card-payments') {
      return (status: 201, body: {'total': '1.0000', 'currency': 'USD', 'payments': <Object?>[]});
    }
    return (status: 200, body: <String, Object?>{});
  }
}
