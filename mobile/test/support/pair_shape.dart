import 'fixture_server.dart';
import 'splits_shape.dart' show withRows;

/// The hand pairing's likely other half (ADR-0082's 2026-12-30 amendment), on the demo's two USD bank
/// accounts. Values invented: an overdraft that left Emergency Fund, its other half arriving in
/// Everyday Checking the same day, and a card purchase that can never be a partner.
const String overdraftOutId = 'row-overdraft-out';
const String overdraftInId = 'row-overdraft-in';
const String cardSpendId = 'row-card-spend';

Map<String, Object?> ledgerPairRow(
  String id, {
  required String accountId,
  required String accountName,
  required String amount,
  required String payee,
  String date = '2026-08-20',
  bool synced = true,
}) => {
  'id': id,
  'accountId': accountId,
  'accountName': accountName,
  'date': date,
  'amount': amount,
  'currency': 'USD',
  'payeeId': 'payee-$id',
  'payeeName': payee,
  'categoryId': null,
  'categoryName': null,
  'categoryParentName': null,
  'note': null,
  'status': 'CLEARED',
  'transferGroupId': null,
  'transfer': false,
  'envelope': null,
  'bill': null,
  'cardItem': null,
  'cardCharge': null,
  'createdAt': '2026-08-20T12:00:00Z',
  'updatedAt': '2026-08-20T12:00:00Z',
  'version': 1,
  'goal': null,
  'income': null,
  'planLink': null,
  'balanceCorrection': false,
  'synced': synced,
  'splits': <Object?>[],
  'tags': <Object?>[],
};

final Map<String, Object?> overdraftOut = ledgerPairRow(
  overdraftOutId,
  accountId: 'acc-0002',
  accountName: 'Emergency Fund',
  amount: '-612.4000',
  payee: 'Overdraft to Everyday Checking',
);

final Map<String, Object?> overdraftIn = ledgerPairRow(
  overdraftInId,
  accountId: 'acc-0001',
  accountName: 'Everyday Checking',
  amount: '612.4000',
  payee: 'From Emergency Fund',
);

final Map<String, Object?> cardSpend = ledgerPairRow(
  cardSpendId,
  accountId: 'acc-0003',
  accountName: 'Travel Card',
  amount: '-14.7200',
  payee: 'Corner Cafe',
);

/// The ledger with the card purchase and the overdraft on top; the other half is not on the page,
/// so only the server's suggestion can put it first.
Object? withPairRows(String path, Object? body) => withRows(path, body, [cardSpend, overdraftOut]);

/// `GET /api/bank-pairs/rows/{id}/suggestions`: the other half for the overdraft, none otherwise.
/// Every path asked lands in [asked].
HistoryAnswer? pairSuggestions(String method, Uri uri, {List<String>? asked}) {
  // The detail sheet's "from this payee" list: these invented payees have no history.
  if (method == 'GET' &&
      uri.path == '/api/transactions' &&
      uri.queryParameters.containsKey('payeeId')) {
    return (
      status: 200,
      body: {'content': <Object?>[], 'page': 0, 'size': 20, 'totalElements': 0, 'totalPages': 0},
    );
  }
  final match = RegExp(r'^/api/bank-pairs/rows/([^/]+)/suggestions$').firstMatch(uri.path);
  if (method != 'GET' || match == null) return null;
  asked?.add(uri.path);
  return (
    status: 200,
    body: {
      'suggestions': [if (match.group(1) == overdraftOutId) overdraftIn],
    },
  );
}
