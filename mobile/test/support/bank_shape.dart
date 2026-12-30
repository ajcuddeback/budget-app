import 'package:nightjar/core/json/json.dart';

import 'fixture_server.dart';

/// Bank connections, **written by hand** to bank-connections.md's "Shapes, as built": the backend's
/// fixture generator has not been taught them. Account ids are the demo's.
const String connectionId = 'conn-1';
const String checkingKey = 'key-checking';
const String savingsKey = 'key-savings';

Map<String, Object?> bankLink({
  String id = 'link-1',
  String accountId = 'acc-0001',
  String accountName = 'Everyday Checking',
  String bankAccountName = 'Checking 4417',
  String bankBalance = '3650.0000',
  String? flag,
  int unreadableRows = 0,
  int openQuestions = 0,
  bool createdAccount = false,
  // #184: null sends none of the three, as a server a release behind does.
  String? quietSince,
  int? leftOutRows,
  int? pendingRows,
}) => {
  'id': id,
  'accountId': accountId,
  'accountName': accountName,
  'bankName': 'Riverbank',
  'bankAccountName': bankAccountName,
  'syncFrom': '2026-08-01',
  'createdAccount': createdAccount,
  'flag': flag,
  'bankBalance': bankBalance,
  'currency': 'USD',
  'balanceAsOf': '2026-08-20T09:00:00Z',
  'unreadableRows': unreadableRows,
  'openQuestions': openQuestions,
  'leftOutRows': ?leftOutRows,
  'pendingRows': ?pendingRows,
  'quietSince': ?quietSince,
};

Map<String, Object?> connection({
  String status = 'OK',
  String? suspendReason,
  bool mine = true,
  List<Map<String, Object?>>? links,
  List<String> messages = const [],
  String? lastSuccessAt = '2026-08-20T10:00:00Z',
  String? syncNowBlockedReason,
  String? syncNowAllowedAt,
  List<Map<String, Object?>>? investments,
  Map<String, Object?>? lastFailure,
  // Six hours after the last try (#174); null sends none, as a server a release behind does.
  String? nextCheckAt = '2026-08-20T16:00:00Z',
}) => {
  'id': connectionId,
  'status': status,
  'suspendReason': suspendReason,
  'mine': mine,
  'lastSyncAt': lastSuccessAt,
  'lastSuccessAt': lastSuccessAt,
  'messages': messages,
  'links': links ?? [bankLink()],
  'openQuestions': 0,
  'syncNowAllowedAt': syncNowAllowedAt,
  'syncNowBlockedReason': syncNowBlockedReason,
  'investments': ?investments,
  'lastFailure': ?lastFailure,
  'nextCheckAt': ?nextCheckAt,
};

const brokerageKey = 'cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc';

/// A brokerage tracked as an investment (rule 32a): valued from the bank's balance, no rows.
Map<String, Object?> investmentLink({int holdingsSkipped = 0, String? flag}) => {
  'id': 'inv-link-1',
  'assetId': 'ast-0201',
  'assetName': 'Retirement brokerage',
  'bankName': 'Riverbank',
  'bankAccountName': 'Brokerage 2231',
  'createdAsset': false,
  'flag': flag,
  'bankValue': '19680.3600',
  'currency': 'USD',
  'valueAsOf': '2026-08-20T09:00:00Z',
  'holdingsRead': 4,
  'holdingsSkipped': holdingsSkipped,
};

Map<String, Object?> question({
  String id = 'q-1',
  bool sameOffered = true,
  bool matched = true,
  String? bankRowId,
  String? recordedAmount,
  bool adoptsAmount = false,
  String? amountHeldBy,
}) => {
  'id': id,
  'connectionId': connectionId,
  'linkId': 'link-1',
  'accountId': 'acc-0001',
  'accountName': 'Everyday Checking',
  'date': '2026-08-19',
  'amount': '-42.5000',
  'currency': 'USD',
  'payeeName': 'SQ *BLUE BOTTLE',
  'note': null,
  'match': matched
      ? {
          'transactionId': 'tx-typed',
          'date': '2026-08-18',
          'amount': recordedAmount ?? '-42.5000',
          'payeeName': 'Blue Bottle',
          'adoptsDate': true,
          'adoptsPayee': false,
          'sameOffered': sameOffered,
          'adoptsAmount': adoptsAmount,
          'amountHeldBy': amountHeldBy,
        }
      : null,
  'matchToken': 'token-of-$id',
  'bankRowId': bankRowId,
  'createdAt': '2026-08-20T10:00:00Z',
};

/// The bank's accounts; with [linked], the checking one is already linked to the demo's checking.
/// [savingsBalance] is the bank's signed figure for the second account, or null for none.
Map<String, Object?> providerList({
  bool linked = false,
  bool created = false,
  String? openedOn,
  String? savingsBalance = '900.2500',
  bool brokerage = false,
}) => {
  'accounts': [
    {
      'accountKey': checkingKey,
      'bankName': 'Riverbank',
      'name': 'Checking 4417',
      'lastFour': '4417',
      'currency': 'USD',
      'balance': '3650.0000',
      'balanceAsOf': '2026-08-20T09:00:00Z',
      'linkId': linked ? 'link-1' : null,
      'linkedAccountId': linked ? 'acc-0001' : null,
      'syncFrom': linked ? '2026-08-01' : null,
      'suggestedAccountId': linked ? null : 'acc-0001',
      'syncedElsewhere': 0,
      'createdAccount': created,
    },
    {
      'accountKey': savingsKey,
      'bankName': 'Riverbank',
      'name': 'Vault savings',
      'lastFour': null,
      'currency': 'USD',
      'balance': savingsBalance,
      'balanceAsOf': '2026-08-20T09:00:00Z',
      'linkId': null,
      'linkedAccountId': null,
      'syncFrom': null,
      'suggestedAccountId': null,
      'syncedElsewhere': 0,
      'createdAccount': false,
    },
    if (brokerage)
      {
        'accountKey': brokerageKey,
        'bankName': 'Riverbank',
        'name': 'Brokerage 2231',
        'lastFour': '2231',
        'currency': 'USD',
        'balance': '19680.3600',
        'balanceAsOf': '2026-08-20T09:00:00Z',
        'linkId': null,
        'linkedAccountId': null,
        'syncFrom': null,
        'suggestedAccountId': null,
        'syncedElsewhere': 0,
        'createdAccount': false,
      },
  ],
  if (brokerage)
    'linkableInvestments': [
      {'assetId': 'ast-0201', 'name': 'Retirement brokerage', 'currency': 'USD'},
    ],
  'linkableAccounts': [
    {
      'accountId': 'acc-0001',
      'name': 'Everyday Checking',
      'currency': 'USD',
      'defaultSyncFrom': '2026-08-21',
    },
    {
      'accountId': 'acc-0002',
      'name': 'Emergency Fund',
      'currency': 'USD',
      'defaultSyncFrom': '2026-08-20',
      if (openedOn != null) 'openedFromBank': true,
      'openedFromBankOn': ?openedOn,
    },
    {
      'accountId': 'acc-0004',
      'name': 'Berlin Savings',
      'currency': 'EUR',
      'defaultSyncFrom': '2026-08-20',
    },
  ],
  'messages': <Object?>[],
};

/// `AccountResponse.bank` on the demo's checking account.
Object? withBankOnChecking(
  String path,
  Object? body, {
  String difference = '46.6000',
  int open = 0,
  String asOfDate = '2026-08-20',
  String lastSyncedAt = '2026-08-20T10:00:00Z',
  bool checkFailing = false,
  // #184's fields, merged in as a current server sends them; empty: a server a release behind.
  Map<String, Object?> extra = const {},
}) {
  if (path != '/api/accounts' || body is! Map) return null;
  final page = body as JsonMap;
  return {
    ...page,
    'content': [
      for (final account in page['content']! as List<Object?>)
        if ((account! as Map)['id'] == 'acc-0001')
          {
            ...account as JsonMap,
            'bank': {
              'balance': '3650.0000',
              'asOf': '2026-08-20T09:00:00Z',
              'asOfDate': asOfDate,
              'ledgerBalance': '3603.4000',
              'difference': difference,
              'openQuestions': open,
              'lastSyncedAt': lastSyncedAt,
              'checkFailing': checkFailing,
              ...extra,
            },
          }
        else
          account,
    ],
  };
}

/// A ledger page whose first row carries `synced: true`.
Object? withSyncedRow(String path, Object? body) {
  if (path != '/api/transactions' || body is! Map) return null;
  final page = body as JsonMap;
  final rows = page['content']! as List<Object?>;
  return {
    ...page,
    'content': [
      // The bank sends only posted rows, so a synced one is cleared.
      {...rows.first! as JsonMap, 'synced': true, 'status': 'CLEARED'},
      ...rows.skip(1),
    ],
  };
}

/// The server's bank routes, with what they answer set by a test.
final class BankShape {
  BankShape({
    this.configured = true,
    this.acknowledged = true,
    this.enabled,
    List<Map<String, Object?>>? connections,
    this.questions = const [],
    this.pairs,
  }) : connections = connections ?? [connection()];

  /// `GET /api/bank-pairs` (ADR-0082); null answers as a server a release behind does.
  Map<String, Object?>? pairs;

  bool configured;
  bool acknowledged;

  /// The administrator's switch (ADR-0077); null sends none, as a server older than 0.8.0.
  bool? enabled;
  List<Map<String, Object?>> connections;
  List<Map<String, Object?>> questions;

  /// A write whose path contains a key answers this instead.
  final Map<String, HistoryAnswer> refusals = {};

  /// The provider list shows the checking account already linked.
  bool linkedList = false;
  bool createdList = false;

  /// The provider list has a brokerage, and an investment it could be tracked as.
  bool brokerage = false;

  /// The day Emergency Fund was opened with the bank's balance, or null.
  String? openedOn;

  /// The bank's signed balance for Vault savings, or null when it gives none.
  String? savingsBalance = '900.2500';

  /// The provider list answers this instead, when set: an empty one, SimpleFIN's words (rule 33a).
  Map<String, Object?>? listAnswer;

  /// The rows a saved relink could not move.
  List<Map<String, Object?>> notMovedRows = [];

  /// Every write, `METHOD /path` with its body.
  final List<(String, Object?)> writes = [];

  /// Every write's full address, query included.
  final List<Uri> uris = [];

  Map<String, Object?> get _status => {
    'configured': configured,
    'acknowledged': acknowledged,
    'acknowledgementVersion': 1,
    'needsYou': questions.length,
    'enabled': ?enabled,
  };

  Map<String, Object?> _page(List<Map<String, Object?>> content) => {
    'content': content,
    'page': 0,
    'size': 50,
    'totalElements': content.length,
    'totalPages': 1,
  };

  HistoryAnswer? call(String method, Uri uri, Object? body) {
    final path = uri.path;
    if (method == 'GET') {
      if (path == '/api/bank-connections/status') return (status: 200, body: _status);
      if (path == '/api/bank-connections') return (status: 200, body: _page(connections));
      if (path == '/api/bank-matches') return (status: 200, body: _page(questions));
      if (path == '/api/bank-pairs') {
        return pairs == null ? (status: 404, body: null) : (status: 200, body: pairs);
      }
      return null;
    }
    writes.add(('$method $path', body));
    uris.add(uri);
    for (final refusal in refusals.entries) {
      if (path.contains(refusal.key)) return refusal.value;
    }
    if (path.startsWith('/api/bank-pairs')) {
      // What answering, undoing or hiding leaves: nothing more to show.
      pairs = pairOverview();
      return path.endsWith('/answer')
          ? (status: 200, body: {'answer': (body! as Map)['answer'], 'transferGroupId': null})
          : (status: 204, body: null);
    }
    if (path.endsWith('/acknowledgement')) {
      acknowledged = true;
      return (status: 200, body: _status);
    }
    if (path.endsWith('/provider-accounts')) {
      if (listAnswer case final answer?) return (status: 200, body: answer);
      return (
        status: 200,
        body: providerList(
          linked: linkedList,
          created: createdList,
          openedOn: openedOn,
          savingsBalance: savingsBalance,
          brokerage: brokerage,
        ),
      );
    }
    if (path.endsWith('/links')) {
      return (
        status: 200,
        body: {
          'connection': connection(),
          'moved': 0,
          'notMoved': [for (final row in notMovedRows) row['id']],
          'notMovedRows': notMovedRows,
        },
      );
    }
    if (path.endsWith('/answer')) {
      questions = [];
      return (status: 200, body: {'answer': (body! as Map)['answer'], 'transactionId': null});
    }
    if (method == 'DELETE') {
      if (path == '/api/bank-connections/$connectionId') connections = [];
      return (status: 204, body: null);
    }
    return (status: path == '/api/bank-connections' ? 201 : 200, body: connection());
  }
}

/// The demo owner's `GET /api/auth/me` with the role changed: the demo records no member, and only
/// what the role decides differs.
HistoryAnswer? meAs(String role, String method, Uri uri) {
  if (role == 'owner' || method != 'GET' || uri.path != '/api/auth/me') return null;
  final me = fixtureBody('demo', state: 'demo', path: '/api/auth/me')! as JsonMap;
  return (
    status: 200,
    body: {
      ...me,
      'instanceAdmin': false,
      'household': {...me['household']! as JsonMap, 'role': role.toUpperCase()},
    },
  );
}

/// A problem response as the server writes one.
HistoryAnswer problem(int status, String code, {Map<String, Object?> params = const {}}) =>
    (status: status, body: {'status': status, 'code': code, 'params': params});

/// The check-in's step 1 as a server with [count] open bank questions sends it.
Object? withBankQuestions(Object? body, int count) {
  final week = body! as JsonMap;
  return {
    ...week,
    'steps': [
      for (final step in week['steps']! as List<Object?>)
        if ((step! as Map)['step'] == 'WHATS_NEW')
          {
            ...step as JsonMap,
            'questions': (step['questions']! as int) + count,
            'bankQuestions': count,
          }
        else
          step,
    ],
  };
}

/// One synced row as `/api/bank-pairs` shows it.
Map<String, Object?> pairRow(
  String id, {
  String accountName = 'Everyday Checking',
  String amount = '-500.0000',
  String date = '2026-08-18',
}) => {
  'transactionId': id,
  'accountId': 'acc-$id',
  'accountName': accountName,
  'date': date,
  'amount': amount,
  'currency': 'USD',
  'payeeName': null,
  'note': null,
};

/// `GET /api/bank-pairs`, empty unless given.
Map<String, Object?> pairOverview({
  List<Map<String, Object?>> paired = const [],
  List<Map<String, Object?>> questions = const [],
  List<Map<String, Object?>> waiting = const [],
}) => {'paired': paired, 'questions': questions, 'waiting': waiting};

/// One of each: a card payment matched, a question with two accounts, one asked and one waiting.
Map<String, Object?> busyPairs() => pairOverview(
  paired: [
    {
      'id': 'p-1',
      'transferGroupId': 'g-1',
      'amount': '500.0000',
      'currency': 'USD',
      'cardPayment': true,
      'from': pairRow('out-1'),
      'to': pairRow('in-1', accountName: 'Citi', amount: '500.0000', date: '2026-08-19'),
      'createdAt': '2026-08-20T10:00:00Z',
    },
  ],
  questions: [
    {
      'row': pairRow('credit', accountName: 'Citi', amount: '250.0000', date: '2026-08-19'),
      'candidates': [
        pairRow('from-savings', accountName: 'Vault savings', amount: '-250.0000'),
        pairRow('from-checking', amount: '-250.0000', date: '2026-08-17'),
      ],
    },
  ],
  waiting: [
    {
      'row': pairRow('ask', accountName: 'Citi', amount: '90.0000', date: '2026-08-10'),
      'state': 'ASK',
      'askFrom': '2026-08-16',
    },
    {
      'row': pairRow('wait', accountName: 'Citi', amount: '40.0000', date: '2026-08-19'),
      'state': 'WAITING',
      'askFrom': '2026-08-25',
    },
  ],
);

/// A gap answer: one entry not at the bank yet, three after the bank's date (one listed).
Map<String, Object?> gapBody() => {
  'currency': 'USD',
  'bankBalance': '3650.0000',
  'asOf': '2026-08-20T09:00:00Z',
  'asOfDate': '2026-08-20',
  'ledgerBalance': '3603.4000',
  'difference': '46.6000',
  'openQuestions': 0,
  'notAtBank': {
    'count': 1,
    'total': '-42.6000',
    'entries': [
      {
        'transactionId': 'tx-gap',
        'date': '2026-08-19',
        'amount': '-42.6000',
        'payeeName': 'Corner Diner',
      },
    ],
  },
  'later': {
    'count': 3,
    'total': '-9.0000',
    'entries': [
      {'transactionId': 'tx-later', 'date': '2026-08-21', 'amount': '-3.0000', 'payeeName': null},
    ],
  },
  'unexplained': '4.0000',
};

/// `AccountResponse.bank` on every demo account the [shape]'s connections link, as the server
/// sends it: so Banks' **Kept by hand** lists only the accounts no bank is linked to.
Object? Function(String path, Object? body) withBankOnLinked(BankShape shape) => (path, body) {
  if (path != '/api/accounts' || body is! Map) return null;
  final linked = {
    for (final connection in shape.connections)
      for (final link in (connection['links'] as List<Object?>?) ?? const <Object?>[])
        (link! as Map)['accountId'],
  };
  final page = body as JsonMap;
  return {
    ...page,
    'content': [
      for (final account in page['content']! as List<Object?>)
        if (linked.contains((account! as Map)['id']))
          {
            ...account as JsonMap,
            'bank': {
              'balance': null,
              'asOf': null,
              'asOfDate': null,
              'ledgerBalance': null,
              'difference': null,
              'openQuestions': 0,
              'lastSyncedAt': null,
              'checkFailing': false,
            },
          }
        else
          account,
    ],
  };
};

/// `AccountResponse.bank`'s #184 fields as a current server sends them with nothing to say: no
/// pending, no new rows, none left out, not quiet.
Map<String, Object?> bankStatusFields({
  int pendingCount = 0,
  String pendingTotal = '0.0000',
  Map<String, Object?>? newRows,
  int leftOutRows = 0,
  String syncFrom = '2026-08-01',
  String? bankName = 'Riverbank',
  String? quietSince,
}) => {
  'pendingCount': pendingCount,
  'pendingTotal': pendingTotal,
  'newRows': ?newRows,
  'leftOutRows': leftOutRows,
  'syncFrom': syncFrom,
  'bankName': ?bankName,
  'quietSince': ?quietSince,
};

/// `newRows`: [count] rows the bank filed from [earliest] to [latest].
Map<String, Object?> newRowsField({
  int count = 2,
  String earliest = '2026-08-17',
  String latest = '2026-08-17',
  bool buried = false,
}) => {'count': count, 'earliest': earliest, 'latest': latest, 'buried': buried};

/// `GET /api/bank-pending?accountId=acc-0001`: [count] in all, newest first, [listed] of them sent.
Map<String, Object?> pendingBody({int count = 3, int? listed}) {
  final shown = listed ?? count;
  return {
    'count': count,
    'total': '-${count * 12}.5000',
    'currency': 'USD',
    'entries': [
      for (var i = 0; i < shown; i++)
        {
          'id': 'pend-$i',
          'accountId': 'acc-0001',
          'accountName': 'Everyday Checking',
          'date': '2026-08-${(20 - (i % 15)).toString().padLeft(2, '0')}',
          'amount': '-${12 + i}.5000',
          'currency': 'USD',
          // The second one has no payee: the ledger's own words stand in.
          'payeeName': i == 1 ? null : 'Pending shop ${i + 1}',
          'description': null,
        },
    ],
  };
}

/// [gapBody] as a current server sends it: [pendingCount] charges pending at the bank adding up to
/// [pendingTotal], and what both groups leave.
Map<String, Object?> gapWithPending({
  int pendingCount = 2,
  String pendingTotal = '4.0000',
  String unexplainedAfterPending = '0.0000',
  bool notAtBank = true,
}) => {
  ...gapBody(),
  if (!notAtBank) 'notAtBank': {'count': 0, 'total': '0.0000', 'entries': <Object?>[]},
  'pendingAtBank': {
    'count': pendingCount,
    'total': pendingTotal,
    'entries': [
      if (pendingCount > 0)
        {'date': '2026-08-20', 'amount': '-3.0000', 'payeeName': 'Gas station hold'},
      if (pendingCount > 1) {'date': '2026-08-19', 'amount': '-1.0000', 'payeeName': null},
    ],
  },
  'unexplainedAfterPending': unexplainedAfterPending,
};

/// A ledger page whose first two rows that are not transfers are New from the bank (#184): synced,
/// `newFromBank`, and created at [created] (the second a minute earlier). Transfers are left alone:
/// the timeline draws a pair as one moved row, with no marker of its own.
Object? withNewRows(String path, Object? body, {String created = '2026-08-20T10:05:00.123456Z'}) {
  if (path != '/api/transactions' || body is! Map) return null;
  final page = body as JsonMap;
  final stamps = [created, '2026-08-20T10:04:00Z'];
  return {
    ...page,
    'content': [
      for (final row in (page['content']! as List<Object?>).cast<JsonMap>())
        if (row['transfer'] != true && stamps.isNotEmpty)
          {
            ...row,
            'synced': true,
            'status': 'CLEARED',
            'newFromBank': true,
            'createdAt': stamps.removeAt(0),
          }
        else
          row,
    ],
  };
}
