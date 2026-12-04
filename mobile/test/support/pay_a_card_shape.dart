import 'package:budget_owl/core/json/json.dart';

import 'fixture_server.dart';

/// The pieces of **Pay a card** (#66) the recordings do not hold, **written by hand** for the same
/// reason `POST /api/card-payments` is: the backend's fixture generator has not been taught them.
/// A second card, a minimum on the Travel Card's page, Amex's own page and the route's answers.
///
/// What the tests read is what the phone sent and what it drew from these, never a figure these
/// make up beyond the card they describe.

/// Amex, owing $412.80, due on the 24th: a second card beside the recorded Travel Card.
const Map<String, Object?> amexAccount = {
  'id': 'acc-amex',
  'name': 'Amex',
  'lastFour': '1005',
  'type': 'CREDIT_CARD',
  'currency': 'USD',
  'openingBalance': '0.0000',
  'balance': '-412.8000',
  'empty': false,
  'archived': false,
  'creditLimit': null,
  'statementDay': null,
  'dueDay': 24,
  'apr': null,
  'version': 0,
};

/// A euro account: a lump sum is one currency, so it is never offered as **Paid from**.
const Map<String, Object?> euroAccount = {
  'id': 'acc-euros',
  'name': 'Euro Savings',
  'lastFour': null,
  'type': 'SAVINGS',
  'currency': 'EUR',
  'openingBalance': '10.0000',
  'balance': '10.0000',
  'empty': false,
  'archived': false,
  'creditLimit': null,
  'statementDay': null,
  'dueDay': null,
  'apr': null,
  'version': 0,
};

/// `GET /api/accounts` with [extra] accounts after the recorded ones.
Object? withAccounts(String path, Object? body, List<Map<String, Object?>> extra) {
  if (path != '/api/accounts' || body is! Map) return null;
  return {
    ...body,
    'content': [...(body as JsonMap)['content']! as List<Object?>, ...extra],
  };
}

/// The Travel Card's page reports a minimum of $35.00.
Object? withTravelMinimum(String path, Object? body) {
  if (path != '/api/accounts/acc-travel-card/card' || body is! Map) return null;
  return {...body, 'minimumPayment': '35.0000'};
}

/// Amex's page, for [minimum] (a wire amount, or null for none known).
HistoryAnswer? amexPage(String method, Uri uri, {String? minimum}) =>
    method == 'GET' && uri.path == '/api/accounts/acc-amex/card'
    ? (
        status: 200,
        body: {
          'accountId': 'acc-amex',
          'name': 'Amex',
          'lastFour': '1005',
          'archived': false,
          'currency': 'USD',
          'owed': '412.8000',
          'creditLimit': null,
          'utilization': null,
          'statementDay': null,
          'dueDay': 24,
          'apr': null,
          'unpaidTotal': '0.0000',
          'unpaidCount': 0,
          'items': <Object?>[],
          'payments': <Object?>[],
          'debtId': null,
          'paidThisMonth': '0.0000',
          'paidLastMonth': '0.0000',
          'minimumPayment': minimum,
          'nextDueDate': '2026-08-24',
        },
      )
    : null;

/// One card's share of a `201` from `POST /api/card-payments`.
Map<String, Object?> paymentOf(String accountId, String amount, {Map<String, Object?>? extra}) => {
  'accountId': accountId,
  'transferGroupId': 'tg-$accountId',
  'amount': amount,
  'debtPaymentId': null,
  'debtNotUpdated': null,
  'billPaid': null,
  ...?extra,
};

/// The `201` itself.
HistoryAnswer paidAnswer(
  List<Map<String, Object?>> payments, {
  required String total,
  String? group,
}) => (
  status: 201,
  body: {'groupId': group, 'total': total, 'currency': 'USD', 'payments': payments},
);
