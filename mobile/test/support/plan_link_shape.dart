import 'fixture_server.dart';

/// The plan-link routes (#112), **written by hand**: the backend's fixture generator has not been
/// taught them, so unlike the ledger they are not read back from the application. Set as a
/// [FixtureServer.intercept]; unset, the server answers 404 as one a release behind does.
///
/// Every request is recorded, and every write's body is in [bodies].
final class PlanLinkShape {
  PlanLinkShape({
    this.candidates = const {},
    this.widerCandidates = const {},
    this.pickerRows = const [],
    this.pickerTruncated = false,
    this.debtPaymentRecorded = false,
    this.answerSaves = false,
    this.answerPuts = false,
  });

  /// `GET /api/transactions/{id}/plan-candidates`, by transaction id. An id with none is a 404.
  final Map<String, Map<String, Object?>> candidates;

  /// The same, asked with `wider=true` (0.10.2). An id with none answers [candidates]' list, as a
  /// server a release behind does when it ignores the ask.
  final Map<String, Map<String, Object?>> widerCandidates;

  /// The bill picker's rows, and whether the server cut the list at 50.
  List<Map<String, Object?>> pickerRows;
  bool pickerTruncated;

  /// Further fields of the picker's answer (`debtPrompt`, `existingPayment`); an older server sends
  /// none.
  Map<String, Object?> pickerExtra = const {};

  /// The picker answers `404 not-found`, as for a deleted bill or another household's account.
  bool pickerNotFound = false;

  /// What an attach says about the debt payment.
  bool debtPaymentRecorded;

  /// `GET /api/plan-candidates` (#115), the form's field. Null answers `404 request-rejected`, as
  /// a server a release behind does. [formQueries] is every query it was asked, in order.
  Map<String, Object?>? form;
  final List<Map<String, String>> formQueries = [];

  /// `GET /api/transactions/duplicates` (#115). Null answers `404 request-rejected`; [duplicatesFail]
  /// answers a `500`, to show that a failed check does not stop a save.
  List<Map<String, Object?>>? duplicates;
  bool duplicatesFail = false;
  final List<Map<String, String>> duplicateQueries = [];

  /// Answers `POST /api/transactions` and `PATCH /api/transactions/{id}` itself, recording the
  /// body in [saves]: a save with a `planLink` has no recording to be matched against (#115).
  final bool answerSaves;
  final List<String> saveRequests = [];
  final List<Map<String, Object?>> saves = [];

  /// Answers `PUT /api/bills/{id}/occurrences/{date}` and `PUT /api/income/{id}/paychecks/{date}`
  /// itself, recording the body in [puts]: Mark paid now sends flags the recordings predate (#115).
  final bool answerPuts;

  /// What a `PUT` answers about the loan (0.8.2: `debtPaymentRecorded`, `debtPaymentSkipped`). An
  /// older server says nothing, and the phone then claims nothing.
  Map<String, Object?> putAnswer = const {};

  /// What a save's link answers about the loan, as the saved row's `planLink` (0.8.2).
  Map<String, Object?>? saveLink;
  final List<String> putRequests = [];
  final List<Map<String, Object?>> puts = [];

  /// Money in the ledger a paycheck could be received from: `GET /api/transactions?from=&to=`,
  /// read only from a server without [depositRows]. Null leaves that read to the recordings.
  List<Map<String, Object?>>? deposits;

  /// `GET /api/income/{id}/paychecks/{date}/deposit-candidates` (#115). Null answers `404
  /// request-rejected`, as a server a release behind does. [depositQueries] is every query asked.
  List<Map<String, Object?>>? depositRows;
  final List<Map<String, String>> depositQueries = [];

  /// Answered once, to the next write.
  HistoryAnswer? refuseNext;

  /// `METHOD /path?query` of every request answered, in order.
  final List<String> asked = [];

  /// The JSON body of every write received, in order.
  final List<Object?> bodies = [];

  static const _noRoute = (
    status: 404,
    body: {'status': 404, 'code': 'request-rejected', 'title': 'Request rejected'},
  );

  HistoryAnswer? answer(String method, Uri uri, Object? body) {
    final s = uri.pathSegments;
    if (method == 'GET' && uri.path == '/api/plan-candidates') {
      asked.add('GET ${uri.path}?${uri.query}');
      formQueries.add(uri.queryParameters);
      final found = form;
      return found == null ? _noRoute : (status: 200, body: found);
    }
    if (method == 'GET' && uri.path == '/api/transactions/duplicates') {
      asked.add('GET ${uri.path}?${uri.query}');
      duplicateQueries.add(uri.queryParameters);
      if (duplicatesFail) return (status: 500, body: {'status': 500, 'code': 'internal-error'});
      final found = duplicates;
      return found == null
          ? _noRoute
          : (status: 200, body: {'windowDays': 3, 'duplicates': found, 'truncated': false});
    }
    if (method == 'GET' &&
        s.length == 6 &&
        s[1] == 'income' &&
        s[3] == 'paychecks' &&
        s[5] == 'deposit-candidates') {
      asked.add('GET ${uri.path}${uri.hasQuery ? '?${uri.query}' : ''}');
      depositQueries.add(uri.queryParameters);
      final rows = depositRows;
      return rows == null
          ? _noRoute
          : (
              status: 200,
              body: {
                'currency': 'USD',
                'transactions': rows,
                'truncated': false,
                'debtPrompt': false,
                'existingPayment': null,
              },
            );
    }
    if (answerSaves &&
        ((method == 'POST' && uri.path == '/api/transactions') ||
            (method == 'PATCH' && s.length == 3 && s[1] == 'transactions'))) {
      asked.add('$method ${uri.path}');
      saveRequests.add('$method ${uri.path}');
      saves.add((body! as Map).cast<String, Object?>());
      final refused = refuseNext;
      if (refused != null) {
        refuseNext = null;
        return refused;
      }
      return (
        status: method == 'POST' ? 201 : 200,
        body: {
          'id': method == 'POST' ? 'row-new' : s[2],
          'accountId': 'acc-0001',
          'accountName': 'Everyday Checking',
          'date': '2026-08-20',
          'amount': '-92.1500',
          'currency': 'USD',
          'status': 'CLEARED',
          'transfer': false,
          'version': 1,
          'planLink': ?saveLink,
        },
      );
    }
    if (answerPuts &&
        method == 'PUT' &&
        s.length == 5 &&
        s[0] == 'api' &&
        (s[1] == 'bills' || s[1] == 'income')) {
      putRequests.add('PUT ${uri.path}');
      puts.add((body! as Map).cast<String, Object?>());
      final refused = refuseNext;
      if (refused != null) {
        refuseNext = null;
        return refused;
      }
      return (status: 200, body: <String, Object?>{...putAnswer});
    }
    final listing = deposits;
    if (listing != null &&
        method == 'GET' &&
        uri.path == '/api/transactions' &&
        uri.queryParameters.containsKey('from') &&
        !uri.queryParameters.containsKey('accountId')) {
      asked.add('GET ${uri.path}?${uri.query}');
      return (
        status: 200,
        body: {'content': listing, 'page': 0, 'totalElements': listing.length, 'totalPages': 1},
      );
    }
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
      final found =
          (uri.queryParameters['wider'] == 'true' ? widerCandidates[s[2]] : null) ??
          candidates[s[2]];
      return found == null
          ? (status: 404, body: {'status': 404, 'code': 'not-found'})
          : (status: 200, body: found);
    }
    if (isPicker) {
      if (pickerNotFound) return (status: 404, body: {'status': 404, 'code': 'not-found'});
      return (
        status: 200,
        body: {
          'currency': 'USD',
          'transactions': pickerRows,
          'truncated': pickerTruncated,
          ...pickerExtra,
        },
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
  bool paidWithoutTransaction = false,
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
  'paidWithoutTransaction': paidWithoutTransaction,
};

Map<String, Object?> incomeCandidate({
  String sourceId = 'inc-0001',
  String name = 'Northwind Systems',
  String payDate = '2026-08-01',
  String planned = '3200.0000',
  bool suggested = false,
  bool? receivedWithoutDeposit,
  String? amountDifference,
}) => {
  'incomeSourceId': sourceId,
  'incomeSourceName': name,
  'payDate': payDate,
  'plannedAmount': planned,
  'amountMatches': amountDifference == null,
  'suggested': suggested,
  'suggestedBy': suggested ? 'RULE_MATCH' : null,
  // Left out unless asked for, as a server older than #116 leaves it out.
  'receivedWithoutDeposit': ?receivedWithoutDeposit,
  // 0.10.2; left out unless asked for, as an older server leaves it out.
  'amountDifference': ?amountDifference,
};

/// A paycheck already received whose receipt recorded its own deposit (0.10.2).
Map<String, Object?> receivedPaycheck({
  String sourceId = 'inc-0001',
  String name = 'Northwind Systems',
  String payDate = '2026-08-01',
  String received = '3000.0000',
  String? notReplaceable,
}) => {
  'incomeSourceId': sourceId,
  'incomeSourceName': name,
  'payDate': payDate,
  'receivedAmount': received,
  'depositId': 'txn-recorded',
  'depositDate': payDate,
  'depositAccountName': 'Everyday Checking',
  'replaceable': notReplaceable == null,
  'notReplaceable': notReplaceable,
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

Map<String, Object?> incomeQuestion(
  String transactionId,
  List<Map<String, Object?>> income, {
  List<Map<String, Object?>>? received,
  bool? wider,
}) => {
  'transactionId': transactionId,
  'kind': 'INCOME',
  'reason': null,
  'currency': 'USD',
  'bills': <Object?>[],
  'income': income,
  'truncated': false,
  // 0.10.2; left out unless asked for, as an older server leaves them out.
  'received': ?received,
  'wider': ?wider,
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
  String? suggestedBy,
  Map<String, Object?>? existingPayment,
}) => {
  'id': id,
  'accountId': accountId,
  'accountName': accountName,
  'date': date,
  'amount': amount,
  'currency': 'USD',
  'payeeName': payee,
  'daysFromDue': daysFromDue,
  'suggestedBy': suggestedBy,
  'existingPayment': ?existingPayment,
};

/// What `GET /api/plan-candidates` answers for the entry form: no transaction behind it.
Map<String, Object?> formQuestion({
  List<Map<String, Object?>> bills = const [],
  List<Map<String, Object?>> income = const [],
  String kind = 'BILL',
  String? reason,
}) => {
  'transactionId': null,
  'kind': kind,
  'reason': reason,
  'currency': 'USD',
  'bills': bills,
  'income': income,
  'truncated': false,
};

/// One row of `GET /api/transactions/duplicates`.
Map<String, Object?> duplicateRow({
  String id = 'row-2026-08-20-acc-0001-out-4.5',
  String date = '2026-08-19',
  String? payee = 'Corner Kitchen',
  String amount = '-4.5000',
}) => {
  'id': id,
  'accountId': 'acc-0001',
  'accountName': 'Everyday Checking',
  'date': date,
  'amount': amount,
  'currency': 'USD',
  'payeeName': payee,
  'status': 'CLEARED',
  'transfer': false,
  'daysApart': 1,
};

/// One ledger row, as `GET /api/transactions` sends it, for a list the phone filters itself.
Map<String, Object?> ledgerRow(
  String id, {
  required String date,
  required String amount,
  String? payee,
  bool transfer = false,
  Map<String, Object?>? income,
  String currency = 'USD',
}) => {
  'id': id,
  'accountId': 'acc-0001',
  'accountName': 'Everyday Checking',
  'date': date,
  'amount': amount,
  'currency': currency,
  'payeeName': payee,
  'status': 'CLEARED',
  'transfer': transfer,
  'version': 0,
  'income': ?income,
};
