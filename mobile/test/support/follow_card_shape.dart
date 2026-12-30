import 'fixture_server.dart';

/// Follow the linked card and Remove from plan (ADR-0092), **written by hand** over the debt
/// recording, which predates them. The household's Visa (`deb-0001`) is a credit-card debt kept by
/// hand; this adds a card account named *Visa* (`acc-visa`, owing 6,250.00) so the card is
/// suggested, and answers a follow, an archive and a put-back as the server does. [archived]
/// adds a debt already removed from the plan, which only `includeArchived=true` lists.
void handKeptVisaAndItsCard(FixtureServer server, {bool archived = false}) {
  final before = server.intercept;
  final detail =
      fixtureBody('debt', state: 'plans', path: '/api/debts/deb-0001')! as Map<String, Object?>;
  final visa = detail['debt']! as Map<String, Object?>;
  final followed = {
    ...detail,
    'debt': {
      ...visa,
      'id': 'deb-0100',
      'balance': '6250.0000',
      'accountId': 'acc-visa',
      'balanceFromAccount': true,
      'replacesDebtId': 'deb-0001',
      'paymentCount': 0,
    },
  };
  server
    ..intercept = (method, uri, body) {
      if (method == 'GET' &&
          uri.path == '/api/debts' &&
          uri.queryParameters['includeArchived'] == 'true' &&
          archived) {
        final list =
            fixtureBody('debt', state: 'plans', path: '/api/debts?includeArchived=false')!
                as Map<String, Object?>;
        return (
          status: 200,
          body: {
            ...list,
            'debts': [
              ...list['debts']! as List<Object?>,
              {...visa, 'id': 'deb-0099', 'name': 'Old store card', 'archived': true, 'rung': null},
            ],
          },
        );
      }
      if (method == 'POST' && uri.path == '/api/debts/deb-0001/follow-card') {
        return (status: 201, body: followed);
      }
      if (method == 'GET' && uri.path == '/api/debts/deb-0100') {
        return (status: 200, body: followed);
      }
      if (method == 'GET' &&
          uri.path == '/api/assets' &&
          uri.queryParameters['debtId'] == 'deb-0100') {
        return (
          status: 200,
          body: {'content': <Object?>[], 'page': 0, 'size': 1, 'totalElements': 0, 'totalPages': 0},
        );
      }
      if (method == 'GET' && uri.path == '/api/debts/deb-0100/payments') {
        return (
          status: 200,
          body: {
            'content': <Object?>[],
            'page': 0,
            'size': 50,
            'totalElements': 0,
            'totalPages': 0,
          },
        );
      }
      if (method == 'POST' && uri.path.endsWith('/archive')) {
        return (
          status: 200,
          body: {
            ...detail,
            'debt': {...visa, 'archived': true},
          },
        );
      }
      if (method == 'POST' && uri.path.endsWith('/unarchive')) {
        return (status: 200, body: detail);
      }
      return before?.call(method, uri, body);
    }
    ..transform = (path, body) {
      if (path == '/api/accounts' && body is Map<String, Object?>) {
        final accounts = body['content']! as List<Object?>;
        final checking = accounts.last! as Map<String, Object?>;
        return {
          ...body,
          'content': [
            ...accounts,
            {
              ...checking,
              'id': 'acc-visa',
              'name': 'Visa',
              'lastFour': '4242',
              'type': 'CREDIT_CARD',
              'openingBalance': '-6000.0000',
              'balance': '-6250.0000',
            },
          ],
          'totalElements': accounts.length + 1,
        };
      }
      return null;
    };
}
