import 'fixture_server.dart';

/// `GET /api/periods/{period}/advice` and `POST /api/tips/dismissals` (#30, #31), **written by
/// hand** in the shape `AdviceIT` asserts: the backend's fixture generator has not been taught
/// them. The names and ids are the recordings' own accounts; the figures describe them and are
/// never added up here.

/// Over by named by account: a bank account's share with savings to cover it, a card's share
/// flagged, and part the plan itself needs.
Map<String, Object?> overByOf({
  required String checkingId,
  required String checkingName,
  required String savingsId,
  required String savingsName,
  required String cardId,
  required String cardName,
}) => {
  'amount': '250.0000',
  'fromSpending': '230.0000',
  'planned': '20.0000',
  'notFromAnAccount': '0.0000',
  'accounts': [
    {
      'accountId': checkingId,
      'accountName': checkingName,
      'accountType': 'CHECKING',
      'amount': '140.0000',
      'coverFrom': {'accountId': savingsId, 'accountName': savingsName, 'balance': '5000.0000'},
      'dueDate': null,
      'owed': null,
      'incomeCovers': null,
    },
    {
      'accountId': cardId,
      'accountName': cardName,
      'accountType': 'CREDIT_CARD',
      'amount': '90.0000',
      'coverFrom': null,
      'dueDate': '2026-08-28',
      'owed': '318.4400',
      'incomeCovers': false,
    },
  ],
};

/// Pay a card to avoid interest, with every figure of its arithmetic.
Map<String, Object?> payCardTip({
  required String cardId,
  required String cardName,
  required String fromId,
  required String fromName,
  String owed = '318.4400',
}) => {
  'key': 'card-interest:$cardId:2026-08-28',
  'kind': 'PAY_CARD_TO_AVOID_INTEREST',
  'accountId': cardId,
  'accountName': cardName,
  'fromAccountId': fromId,
  'fromAccountName': fromName,
  'amount': owed,
  'dueDate': '2026-08-28',
  'interest': '7.0000',
  'apr': '22.900',
  'days': 35,
  'fromBalance': '2400.0000',
  'billsBefore': '850.0000',
  'incomeBefore': '1900.0000',
  'lowestBalance': '310.0000',
  'left': null,
  'cards': <Object?>[],
};

/// Card spending outside the plan past what is left.
Map<String, Object?> cardSpendingTip({required String cardId, required String cardName}) => {
  'key': 'card-spending:2026-08',
  'kind': 'CARD_SPENDING_PAST_LEFT',
  'accountId': null,
  'accountName': null,
  'fromAccountId': null,
  'fromAccountName': null,
  'amount': '250.0000',
  'dueDate': null,
  'interest': null,
  'apr': null,
  'days': null,
  'fromBalance': null,
  'billsBefore': null,
  'incomeBefore': null,
  'lowestBalance': null,
  'left': '50.0000',
  'cards': [
    {'accountId': cardId, 'accountName': cardName, 'amount': '250.0000'},
  ],
};

/// The route's answers: [advice] for every month read, and 204 for a dismissal.
HistoryAnswer Function(String, Uri, Object?) adviceAnswer(Map<String, Object?> advice) =>
    (method, uri, body) => method == 'POST'
    ? (status: 204, body: null)
    : (
        status: 200,
        body: {'period': uri.pathSegments[2], 'currency': 'USD', 'today': '2026-08-20', ...advice},
      );
