import 'fixture_server.dart';
import 'planned_extras_shape.dart';

/// "Match to a bill or debt" (#170), **written by hand** to debt-plan.md's API over the demo
/// recording, which predates it: the plans recording's debts (Visa read from its card), the demo's
/// bills, a car loan planned extra left in August, and the payment's own routes.
final class DebtLinkShape {
  DebtLinkShape({this.linked = false, this.split = false});

  /// The Greenfield row is already the car loan's payment.
  final bool linked;

  /// The Greenfield row is split across two categories.
  final bool split;

  /// Every write the phone sent.
  final List<(String, Object?)> writes = [];

  static const greenfield = 'row-2026-08-20-acc-0001-out-92.15';

  /// The ledger's first read: the demo day's whole month.
  static const _month = 'page=0&size=50&from=2026-08-01&to=2026-08-31';

  HistoryAnswer? call(String method, Uri uri, Object? body) {
    if (method == 'GET' && uri.path == '/api/transactions' && uri.query == _month) {
      return (status: 200, body: _ledger());
    }
    if (method == 'GET' && uri.path == '/api/debts') return (status: 200, body: _debts());
    if (method == 'GET' && uri.path == '/api/bills') {
      return (
        status: 200,
        body: fixtureBody(
          'demo',
          state: 'demo',
          path: '/api/bills?period=2026-08&includeInactive=true',
        ),
      );
    }
    if (method == 'GET' && uri.path == '/api/debt-plan/planned-extras') {
      return (
        status: 200,
        body: {
          'content': [
            plannedExtraJson(
              id: 'pex-2',
              month: '2026-08',
              amount: '500.0000',
              paid: '200.0000',
              remaining: '300.0000',
              debtId: 'deb-0002',
              debtName: 'Car loan',
            ),
          ],
          'page': 0,
          'size': 100,
          'totalElements': 1,
          'totalPages': 1,
        },
      );
    }
    if (method == 'POST' && uri.path == '/api/debts/deb-0002/payments') {
      writes.add(('POST ${uri.path}', body));
      return (status: 201, body: _payment());
    }
    if (method == 'PATCH' && uri.path == '/api/debts/deb-0002/payments/pay-1') {
      writes.add(('PATCH ${uri.path}', body));
      final sent = body! as Map<String, Object?>;
      return (status: 200, body: {..._payment(), 'version': (sent['version']! as int) + 1});
    }
    if (method == 'DELETE' && uri.path.startsWith('/api/debts/')) {
      writes.add(('DELETE ${uri.path}', null));
      return (status: 204, body: null);
    }
    return null;
  }

  Map<String, Object?> _payment() => {
    'id': 'pay-1',
    'debtId': 'deb-0002',
    'paidDate': '2026-08-20',
    'currency': 'USD',
    'amount': '92.1500',
    'interest': '0.0000',
    'principal': '92.1500',
    'balanceAfter': '10000.0000',
    'provenance': 'USER_LOGGED',
    'transactionId': greenfield,
    'billOccurrenceId': null,
    'paidFromAccountId': null,
    'note': null,
    'plannedExtraId': null,
    'plannedExtraPart': null,
    'version': 0,
  };

  Map<String, Object?> _debts() {
    final list = Map<String, Object?>.of(
      fixtureBody('debt', state: 'plans', path: '/api/debts?includeArchived=false')!
          as Map<String, Object?>,
    );
    list['debts'] = [
      for (final debt in list['debts']! as List<Object?>)
        if ((debt! as Map<String, Object?>)['name'] == 'Visa')
          {...debt as Map<String, Object?>, 'balanceFromAccount': true}
        else
          debt,
    ];
    return list;
  }

  Map<String, Object?> _ledger() {
    final page = Map<String, Object?>.of(
      fixtureBody('demo', state: 'demo', path: '/api/transactions?$_month')!
          as Map<String, Object?>,
    );
    page['content'] = [
      for (final row in page['content']! as List<Object?>)
        if (split && (row! as Map<String, Object?>)['id'] == greenfield)
          {
            ...row as Map<String, Object?>,
            'categoryId': null,
            'splits': [
              {'id': 's-1', 'categoryId': null, 'amount': '-50.0000'},
              {'id': 's-2', 'categoryId': null, 'amount': '-42.1500'},
            ],
          }
        else if (linked && (row! as Map<String, Object?>)['id'] == greenfield)
          {
            ...row as Map<String, Object?>,
            // Filed, as the August 12 shop at the same market is: otherwise its one chip is
            // Needs a category, which outranks what it paid.
            'categoryId': 'cat-0006',
            'categoryName': 'Groceries',
            'debtPayment': {
              'debtId': 'deb-0002',
              'name': 'Car loan',
              'paymentId': 'pay-1',
              'recordedTransaction': false,
            },
          }
        else
          row,
    ];
    return page;
  }
}
