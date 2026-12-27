import 'fixture_server.dart';

/// A bill whose debt is held at a card (#176, G3), **written by hand** over the bills recording,
/// which has none: Electricity (`bil-0003`) pays the Visa, held at a Travel Card. The server says
/// the debt box does not apply (`debtPrompt` false), and refuses a payment recorded from an
/// account (`pay-the-card`); Mark paid offers Pay a card instead. Keeps any intercept already set.
void cardHeldBill(FixtureServer server) {
  final before = server.intercept;
  server
    ..intercept = (method, uri, body) {
      if (method == 'GET' && uri.path == '/api/debts') {
        final list =
            fixtureBody('debt', state: 'plans', path: '/api/debts?includeArchived=false')!
                as Map<String, Object?>;
        final first = (list['debts']! as List<Object?>).first! as Map<String, Object?>;
        return (
          status: 200,
          body: {
            ...list,
            'debts': [
              {...first, 'id': 'deb-card', 'name': 'Visa', 'accountId': 'acc-card'},
            ],
          },
        );
      }
      // Pay a card reads the card's minimum; this card reports none.
      if (method == 'GET' && uri.path == '/api/accounts/acc-card/card') {
        return (status: 404, body: {'status': 404, 'code': 'not-found', 'title': 'Not found'});
      }
      return before?.call(method, uri, body);
    }
    ..transform = (path, body) {
      if (path == '/api/accounts' && body is Map<String, Object?>) {
        final accounts = body['content']! as List<Object?>;
        final checking = accounts.first! as Map<String, Object?>;
        return {
          ...body,
          'content': [
            ...accounts,
            {...checking, 'id': 'acc-card', 'name': 'Travel Card', 'type': 'CREDIT_CARD'},
          ],
        };
      }
      if (path == '/api/bills' && body is Map<String, Object?>) {
        return {
          ...body,
          'content': [
            for (final bill in (body['content']! as List<Object?>).cast<Map<String, Object?>>())
              if (bill['id'] == 'bil-0003')
                <String, Object?>{
                  ...bill,
                  'debtId': 'deb-card',
                  'debtName': 'Visa',
                  'debtPrompt': false,
                }
              else
                bill,
          ],
        };
      }
      return null;
    };
}

/// The debts list from the debt recording, for a test whose bill says the box does not apply
/// (`debtPrompt` false) about a debt held at no card: Mark paid reads the debts to find a card,
/// finds none, and offers Paid from as before. Keeps any intercept already set.
void debtsWithoutACard(FixtureServer server) {
  final before = server.intercept;
  server.intercept = (method, uri, body) {
    if (method == 'GET' && uri.path == '/api/debts') {
      return (
        status: 200,
        body: fixtureBody('debt', state: 'plans', path: '/api/debts?includeArchived=false'),
      );
    }
    return before?.call(method, uri, body);
  };
}
