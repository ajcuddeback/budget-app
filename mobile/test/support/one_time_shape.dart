import 'fixture_server.dart';

/// One-time income and bills (#104), **written by hand**: the recordings predate the kind, so a
/// one-time bill and source are added to the recorded month, and the server's release notes say it
/// has the feature. Modelled on the recorded Rent and Child benefit, so every field is one the API
/// sends.
Map<String, Object?> oneTimeBill() => {
  'id': 'bil-one-time',
  'name': 'Car registration',
  'categoryId': null,
  'categoryName': null,
  'categoryParentName': null,
  'expectedAmount': '215.5000',
  'currency': 'USD',
  'schedule': {
    'kind': 'ONE_TIME',
    'dayOfMonth': null,
    'month': null,
    'dayOfWeek': null,
    'anchorDate': '2026-08-27',
  },
  'amountVaries': false,
  'tolerance': null,
  'active': true,
  'startDate': null,
  'paidFromAccountId': null,
  'paidFromAccountName': null,
  'paidFromAccountArchived': false,
  'paidFromCard': false,
  'debtId': null,
  'debtName': null,
  'payUrl': null,
  'payAtUrl': null,
  'payAtHost': null,
  'occurrences': [
    {
      'billId': 'bil-one-time',
      'dueDate': '2026-08-27',
      'expectedAmount': '215.5000',
      'status': 'DUE',
      'actualAmount': null,
      'paidDate': null,
      'transactionId': null,
      'paidFromAccountId': null,
      'paidFromAccountName': null,
      'recordedTransaction': false,
      'statusSource': 'MANUAL',
      'recorded': false,
      'overdue': false,
      'surprising': false,
      'beforeStart': false,
      'version': 0,
      'paidByCardPayment': null,
    },
  ],
  'mappings': <Object?>[],
  'createdAt': '2026-08-20T12:00:00Z',
  'updatedAt': '2026-08-20T12:00:00Z',
  'nextTermsChange': null,
  'version': 0,
};

Map<String, Object?> oneTimeIncome() => {
  'id': 'inc-one-time',
  'name': 'Tax refund',
  'amount': '640.0000',
  'currency': 'USD',
  'payKind': 'FIXED',
  'hourlyRate': null,
  'minHours': null,
  'maxHours': null,
  'maxAmount': null,
  'schedule': {
    'kind': 'ONE_TIME',
    'dayOfMonth': null,
    'month': null,
    'dayOfWeek': null,
    'anchorDate': '2026-08-14',
  },
  'accountId': null,
  'accountName': null,
  'sourceOfTruth': 'MANUAL_ESTIMATE',
  'active': true,
  'startDate': null,
  'endDate': null,
  'dates': ['2026-08-14'],
  'paychecks': [
    {
      'incomeSourceId': 'inc-one-time',
      'payDate': '2026-08-14',
      'plannedAmount': '640.0000',
      'receivedAmount': null,
      'currency': 'USD',
      'transactionId': null,
      'received': false,
      'recordedTransaction': false,
    },
  ],
  'expectedForPeriod': '640.0000',
  'createdAt': '2026-08-20T12:00:00Z',
  'updatedAt': '2026-08-20T12:00:00Z',
  'version': 0,
};

/// The month as a server with the feature lists it: the one-time bill and source are in it.
Object? withOneTimeItems(String path, Object? body) {
  if (body is! Map<String, Object?> || body['content'] is! List<Object?>) {
    return null;
  }
  final content = body['content']! as List<Object?>;
  final extra = switch (path) {
    '/api/bills' => oneTimeBill(),
    '/api/income' => oneTimeIncome(),
    _ => null,
  };
  return extra == null
      ? null
      : {
          ...body,
          'content': [...content, extra],
        };
}

/// `GET /api/release-notes` as a server on [versions] answers it, newest first.
HistoryAnswer releaseNotesOf(List<String> versions) => (
  status: 200,
  body: {
    'releases': [
      for (final version in versions)
        {'version': version, 'date': '2026-12-04', 'whatsNew': <String>[], 'fixed': <String>[]},
    ],
  },
);

/// Makes the server say it runs [versions]. [also] answers anything else first, as a test's own
/// hand-written route; a write it answers has its body kept in `handBodies`. A route set before
/// (a members answer, say) still answers what neither does.
void serveReleases(
  FixtureServer server,
  List<String> versions, {
  HistoryAnswer? Function(String method, Uri uri, Object? body)? also,
}) {
  final before = server.intercept;
  server.intercept = (method, uri, body) {
    if (method == 'GET' && uri.path == '/api/release-notes') return releaseNotesOf(versions);
    return also?.call(method, uri, body) ?? before?.call(method, uri, body);
  };
}

/// A one-time source called "Bonus" on [date] (`YYYY-MM-DD`), as the server lists it once one-time
/// sources may share a name (#129).
Map<String, Object?> bonusIncome(String id, String date, String amount) {
  final source = oneTimeIncome();
  final paycheck = (source['paychecks']! as List<Object?>).single! as Map<String, Object?>;
  return {
    ...source,
    'id': id,
    'name': 'Bonus',
    'amount': amount,
    'expectedForPeriod': amount,
    'schedule': {...(source['schedule']! as Map<String, Object?>), 'anchorDate': date},
    'dates': [date],
    'paychecks': [
      {...paycheck, 'incomeSourceId': id, 'payDate': date, 'plannedAmount': amount},
    ],
  };
}

/// The month with two one-time sources both called "Bonus", on different days.
Object? withSameNamedBonuses(String path, Object? body) {
  if (path != '/api/income' || body is! Map<String, Object?> || body['content'] is! List<Object?>) {
    return null;
  }
  return {
    ...body,
    'content': [
      ...body['content']! as List<Object?>,
      bonusIncome('inc-bonus-1', '2026-08-03', '500.0000'),
      bonusIncome('inc-bonus-2', '2026-08-21', '250.0000'),
    ],
  };
}
