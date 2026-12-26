import 'fixture_server.dart';

/// The bill-match inbox (#163), **written by hand** to bills-and-income.md's API: the recordings
/// predate it. Answered through a test's `intercept`.
Map<String, Object?> inbox({
  bool marked = true,
  bool asked = true,
  bool countExtra = false,
  bool card = false,
  bool cardPayment = false,
  bool claim = false,
  bool held = false,
}) => {
  'marked': [
    if (marked)
      {
        'id': 'm-1',
        'transactionId': 't-1',
        'billId': 'bil-0001',
        'billName': 'TECO',
        'dueDate': '2026-08-01',
        'date': '2026-08-03',
        'amount': '65.0000',
        'accountName': 'Everyday Checking',
      },
  ],
  'asks': [
    if (asked)
      {
        'id': 'q-1',
        'reason': 'OUT_OF_RANGE',
        'transactionId': 't-2',
        'date': '2026-08-03',
        'amount': '142.1000',
        'payeeName': 'TECO PEOPLES',
        'accountName': 'Everyday Checking',
        'choices': [
          {
            'billId': 'bil-0002',
            'billName': 'Metro Power',
            'dueDate': '2026-08-01',
            'low': '60.0000',
            'high': '80.0000',
            'amountVaries': true,
          },
        ],
        // #170: a debt's bill paid above its range, with a planned extra left that month.
        if (countExtra)
          'countExtra': {
            'plannedExtraId': 'pex-2',
            'month': '2026-08',
            'amount': '62.1000',
            'debtId': 'deb-0002',
            'debtName': 'Car loan',
          },
      },
  ],
  'asksTotal': asked ? 1 : 0,
  'currency': 'USD',
  // #172: a card payment the bank paired, with the card's planned extra open that month.
  if (card)
    'cardExtras': [
      {
        'transferGroupId': 'tg-visa',
        'transactionId': 't-visa',
        'cardId': 'acc-travel-card',
        'cardName': 'Travel Card',
        'fromAccountName': 'Everyday Checking',
        'date': '2026-08-12',
        'amount': '1400.0000',
        'currency': 'USD',
        'countExtra': {
          'plannedExtraId': 'pex-7',
          'month': '2026-08',
          'amount': '1350.0000',
          'debtId': 'deb-0001',
          'debtName': 'Travel Card',
        },
      },
    ],
  // #176: an early hand payment the bank's row may have been.
  if (claim)
    'claimAsks': [
      {
        'occurrenceId': 'occ-1',
        'billId': 'bil-0002',
        'billName': 'Mortgage',
        'dueDate': '2026-08-19',
        'debtId': 'deb-0002',
        'debtName': 'Mortgage',
        'paymentId': 'pay-1',
        'paymentAmount': '1800.0000',
        'paymentDate': '2026-08-03',
        'rowAmount': '1800.0000',
        'rowDate': '2026-08-19',
        'currency': 'USD',
      },
    ],
  // #176, the review of 993b8a2f: a held bank payment nothing claims any more.
  if (held)
    'heldAsks': [
      {
        'occurrenceId': 'occ-2',
        'billId': 'bil-0002',
        'billName': 'Mortgage',
        'dueDate': '2026-08-19',
        'debtId': 'deb-0002',
        'debtName': 'Home loan',
        'rowAmount': '1800.0000',
        'rowDate': '2026-08-19',
        'currency': 'USD',
      },
    ],
  // #176 G11: a synced card payment for a card kept by hand.
  if (cardPayment)
    'cardPaymentAsks': [
      {
        'transactionId': 't-cap1',
        'date': '2026-08-12',
        'amount': '900.0000',
        'currency': 'USD',
        'payeeName': 'CAPITAL ONE ONLINE PMT',
        'accountName': 'Everyday Checking',
        'cards': [
          {'cardId': 'acc-cap1', 'cardName': 'Capital One'},
        ],
      },
    ],
};

/// The server's side: the inbox, and every write the phone sent.
final class MatchShape {
  MatchShape(this.body);

  Map<String, Object?> body;
  final List<(String, Object?)> writes = [];

  HistoryAnswer? call(String method, Uri uri, Object? sent) {
    if (method == 'GET' && uri.path == '/api/bill-matches') return (status: 200, body: body);
    if (method == 'POST' &&
        (uri.path.startsWith('/api/bill-matches/') || uri.path.startsWith('/api/card-payments/'))) {
      writes.add(('POST ${uri.path}', sent));
      body = inbox(marked: false, asked: false);
      // Yes to a card is Pay a card's answer, naming the transfer its Undo deletes (#176).
      if (uri.path == '/api/card-payments/from-row/t-cap1') {
        return (
          status: 201,
          body: {
            'groupId': null,
            'total': '900.0000',
            'currency': 'USD',
            'payments': [
              {'accountId': 'acc-cap1', 'transferGroupId': 'tg-cap1', 'amount': '900.0000'},
            ],
          },
        );
      }
      // Yes, record it answers the payment it logged, whose delete is its Undo (#176).
      if (uri.path == '/api/bill-matches/held/occ-2/record') {
        return (status: 200, body: {'paymentId': 'pay-held'});
      }
      return (status: 204, body: null);
    }
    // Undo of a Yes (#176): the card payment's transfer, the payment's claim, or the held payment.
    if (method == 'DELETE' &&
        (uri.path.startsWith('/api/transfers/') ||
            uri.path.endsWith('/claim') ||
            uri.path == '/api/debts/deb-0002/payments/pay-held')) {
      writes.add(('DELETE ${uri.path}', sent));
      return (status: 204, body: null);
    }
    return null;
  }
}
