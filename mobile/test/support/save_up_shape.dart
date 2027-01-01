/// "Save up for a bill" (#212) over the recorded bills: the server offers it, and Car insurance
/// ($480 a year, due 1 March) saves up into Emergency Fund. The recordings predate the fields, so
/// they are written in here the way `BillResponses.SaveUpResponse` sends them.
Map<String, Object?> savingFigures({
  String monthly = '40.0000',
  String setAside = '0.0000',
  String toSetAside = '40.0000',
  String saved = '240.0000',
  String target = '480.0000',
  String dueOn = '2027-03-01',
  String behind = '0.0000',
  bool paidThisCycle = false,
  bool dueThisMonth = false,
  String covered = '240.0000',
}) => {
  'accountId': 'acc-0002',
  'accountName': 'Emergency Fund',
  'accountArchived': false,
  'monthly': monthly,
  'setAside': setAside,
  'toSetAside': toSetAside,
  'saved': saved,
  'target': target,
  'dueOn': dueOn,
  'behind': behind,
  'paidThisCycle': paidThisCycle,
  'dueThisMonth': dueThisMonth,
  'counts': monthly,
  'covered': covered,
  'open': true,
};

/// The bank's transfer of [amount] from Emergency Fund into Everyday Checking that a move back
/// would link (N8), as `bankTransferToLink` sends it.
Map<String, Object?> bankTransfer({String amount = '480.0000'}) => {
  'transactionId': 'txn-bank-transfer',
  'date': '2026-08-19',
  'amount': amount,
};

/// A transform for the fixture server: [offered] sets `saveUpOffered`; [figures] (null for none)
/// is Car insurance's `saveUp`; [due] gives it a payment due 28 August from Everyday Checking, and
/// [paid] that payment made from Everyday Checking with [fundMove] or no move back. [transfer] is
/// the date's `bankTransferToLink`; [jointChecking] adds a second checking account, Joint Checking.
Object? Function(String path, Object? body) withSavingUp({
  bool offered = true,
  Map<String, Object?>? figures = const {},
  bool due = false,
  bool paid = false,
  String? fundMove,
  Map<String, Object?>? transfer,
  bool jointChecking = false,
}) => (path, body) {
  if (jointChecking && path == '/api/accounts' && body is Map<String, Object?>) {
    final accounts = (body['content']! as List<Object?>).cast<Map<String, Object?>>();
    final checking = accounts.firstWhere((a) => a['id'] == 'acc-0001');
    return {
      ...body,
      'content': [
        ...accounts,
        {...checking, 'id': 'acc-0009', 'name': 'Joint Checking'},
      ],
    };
  }
  if (path != '/api/bills' || body is! Map<String, Object?> || body['content'] is! List<Object?>) {
    return null;
  }
  final bills = [
    for (final bill in (body['content']! as List<Object?>).cast<Map<String, Object?>>())
      if (bill['id'] == 'bil-0007')
        _insurance(bill, figures, due: due, paid: paid, fundMove: fundMove, transfer: transfer)
      else
        bill,
  ];
  return {...body, 'content': bills, if (offered) 'saveUpOffered': true};
};

Map<String, Object?> _insurance(
  Map<String, Object?> bill,
  Map<String, Object?>? figures, {
  required bool due,
  required bool paid,
  String? fundMove,
  Map<String, Object?>? transfer,
}) {
  final dated = due || paid;
  return {
    ...bill,
    if (figures != null)
      'saveUp': savingFigures(
        dueOn: dated ? '2026-08-28' : '2027-03-01',
        dueThisMonth: dated,
        paidThisCycle: paid,
        toSetAside: paid ? '0.0000' : '40.0000',
        covered: dated ? '480.0000' : '240.0000',
        saved: dated && !paid ? '480.0000' : '240.0000',
      )..addAll(figures),
    if (dated) ...{
      'schedule': {
        'kind': 'YEARLY',
        'dayOfMonth': 28,
        'month': 8,
        'dayOfWeek': null,
        'anchorDate': null,
      },
      'paidFromAccountId': 'acc-0001',
      'paidFromAccountName': 'Everyday Checking',
      'occurrences': [
        {
          'billId': 'bil-0007',
          'dueDate': '2026-08-28',
          'expectedAmount': '480.0000',
          'status': paid ? 'PAID' : 'DUE',
          'actualAmount': paid ? '480.0000' : null,
          'paidDate': paid ? '2026-08-20' : null,
          'transactionId': paid ? 'txn-paid-insurance' : null,
          'paidFromAccountId': paid ? 'acc-0001' : null,
          'paidFromAccountName': paid ? 'Everyday Checking' : null,
          'recordedTransaction': paid,
          'statusSource': 'MANUAL',
          'recorded': paid,
          'overdue': false,
          'surprising': false,
          'beforeStart': false,
          'version': paid ? 1 : null,
          'paidByCardPayment': null,
          'paidWithoutTransaction': false,
          'afterEnd': false,
          if (paid) 'fundCovered': '480.0000',
          'fundMoveTransactionId': ?fundMove,
          'bankTransferToLink': ?transfer,
        },
      ],
    },
  };
}
