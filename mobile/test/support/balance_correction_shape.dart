import 'package:budget_owl/core/json/json.dart';

/// A balance correction (#133) in the ledger, **written by hand**: the backend's fixture generator
/// has not been taught it. It is the first row of the demo's first page, on the first account.
const String correctionId = 'row-correction-1';

Map<String, Object?> correctionRow({String? note, String amount = '-35.2000'}) => {
  'id': correctionId,
  'accountId': 'acc-0001',
  'accountName': 'Everyday Checking',
  'date': '2026-08-20',
  'amount': amount,
  'currency': 'USD',
  'payeeId': null,
  'payeeName': null,
  'categoryId': null,
  'categoryName': null,
  'categoryParentName': null,
  'note': note,
  'status': 'CLEARED',
  'transferGroupId': null,
  'transfer': false,
  'envelope': null,
  'bill': null,
  'cardItem': null,
  'cardCharge': null,
  'createdAt': '2026-08-20T12:00:00Z',
  'updatedAt': '2026-08-20T12:00:00Z',
  'version': 0,
  'goal': null,
  'income': null,
  'planLink': null,
  'balanceCorrection': true,
};

/// `GET /api/transactions` with the correction first on the page.
Object? withCorrection(String path, Object? body, {String? note, String amount = '-35.2000'}) {
  if (path != '/api/transactions' || body is! Map) return null;
  final page = body as JsonMap;
  return {
    ...page,
    'content': [correctionRow(note: note, amount: amount), ...page['content']! as List<Object?>],
  };
}
