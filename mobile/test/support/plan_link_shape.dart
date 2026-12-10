import 'fixture_server.dart';

/// The plan-link routes (#112), **written by hand**: the backend's fixture generator has not been
/// taught them, so unlike the ledger they are not read back from the application. Set as a
/// [FixtureServer.intercept]; unset, the server answers 404 as one a release behind does.
///
/// Every request is recorded, and every write's body is in [bodies].
final class PlanLinkShape {
  PlanLinkShape({
    this.candidates = const {},
    this.pickerRows = const [],
    this.pickerTruncated = false,
    this.debtPaymentRecorded = false,
  });

  /// `GET /api/transactions/{id}/plan-candidates`, by transaction id. An id with none is a 404.
  final Map<String, Map<String, Object?>> candidates;

  /// The bill picker's rows, and whether the server cut the list at 50.
  List<Map<String, Object?>> pickerRows;
  bool pickerTruncated;

  /// The picker answers `404 not-found`, as for a deleted bill or another household's account.
  bool pickerNotFound = false;

  /// What an attach says about the debt payment.
  bool debtPaymentRecorded;

  /// Answered once, to the next write.
  HistoryAnswer? refuseNext;

  /// `METHOD /path?query` of every request answered, in order.
  final List<String> asked = [];

  /// The JSON body of every write received, in order.
  final List<Object?> bodies = [];

  HistoryAnswer? answer(String method, Uri uri, Object? body) {
    final s = uri.pathSegments;
    final isCandidates =
        s.length == 4 && s[1] == 'transactions' && s[3] == 'plan-candidates' && method == 'GET';
    final isLink = s.length == 4 && s[1] == 'transactions' && s[3] == 'plan-link';
    final isPicker =
        s.length == 6 &&
        s[1] == 'bills' &&
        s[3] == 'occurrences' &&
        s[5] == 'transaction-candidates';
    if (s.isEmpty || s[0] != 'api' || (!isCandidates && !isLink && !isPicker)) return null;
    asked.add('$method ${uri.path}${uri.hasQuery ? '?${uri.query}' : ''}');
    if (isCandidates) {
      final found = candidates[s[2]];
      return found == null
          ? (status: 404, body: {'status': 404, 'code': 'not-found'})
          : (status: 200, body: found);
    }
    if (isPicker) {
      if (pickerNotFound) return (status: 404, body: {'status': 404, 'code': 'not-found'});
      return (
        status: 200,
        body: {'currency': 'USD', 'transactions': pickerRows, 'truncated': pickerTruncated},
      );
    }
    bodies.add(body);
    final refused = refuseNext;
    if (refused != null) {
      refuseNext = null;
      return refused;
    }
    if (method == 'DELETE') return (status: 204, body: null);
    return (
      status: 200,
      body: {
        'transactionId': s[2],
        'kind': (body! as Map<String, Object?>).containsKey('billId') ? 'BILL' : 'INCOME',
        'amount': '-92.1500',
        'currency': 'USD',
        'ruleRemembered': false,
        'debtPaymentRecorded': debtPaymentRecorded,
      },
    );
  }

  /// Installs this as [server]'s answer to the plan-link routes.
  void on(FixtureServer server) => server.intercept = answer;
}

Map<String, Object?> billCandidate({
  String billId = 'bil-0003',
  String name = 'Electricity',
  String dueDate = '2026-08-18',
  String expected = '92.1500',
  bool suggested = false,
  String? suggestedBy,
  bool overdue = false,
  bool amountMatches = true,
  String? debtName,
}) => {
  'billId': billId,
  'billName': name,
  'dueDate': dueDate,
  'expectedAmount': expected,
  'tolerance': null,
  'overdue': overdue,
  'amountMatches': amountMatches,
  'suggested': suggested,
  'suggestedBy': suggestedBy,
  'debtId': debtName == null ? null : 'debt-0001',
  'debtName': debtName,
  'debtPrompt': debtName != null,
};

Map<String, Object?> incomeCandidate({
  String sourceId = 'inc-0001',
  String name = 'Northwind Systems',
  String payDate = '2026-08-01',
  String planned = '3200.0000',
  bool suggested = false,
}) => {
  'incomeSourceId': sourceId,
  'incomeSourceName': name,
  'payDate': payDate,
  'plannedAmount': planned,
  'amountMatches': true,
  'suggested': suggested,
  'suggestedBy': suggested ? 'AMOUNT_MATCH' : null,
};

Map<String, Object?> billQuestion(
  String transactionId,
  List<Map<String, Object?>> bills, {
  bool truncated = false,
}) => {
  'transactionId': transactionId,
  'kind': 'BILL',
  'reason': null,
  'currency': 'USD',
  'bills': bills,
  'income': <Object?>[],
  'truncated': truncated,
};

Map<String, Object?> incomeQuestion(String transactionId, List<Map<String, Object?>> income) => {
  'transactionId': transactionId,
  'kind': 'INCOME',
  'reason': null,
  'currency': 'USD',
  'bills': <Object?>[],
  'income': income,
  'truncated': false,
};

Map<String, Object?> noQuestion(String transactionId, String reason) => {
  'transactionId': transactionId,
  'kind': 'NONE',
  'reason': reason,
  'currency': 'USD',
  'bills': <Object?>[],
  'income': <Object?>[],
  'truncated': false,
};

Map<String, Object?> pick(
  String id, {
  required String payee,
  required String date,
  required String amount,
  String accountId = 'acc-0001',
  String accountName = 'Everyday Checking',
  int daysFromDue = 0,
}) => {
  'id': id,
  'accountId': accountId,
  'accountName': accountName,
  'date': date,
  'amount': amount,
  'currency': 'USD',
  'payeeName': payee,
  'daysFromDue': daysFromDue,
};
