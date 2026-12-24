import 'package:budget_owl/core/json/json.dart';

import 'fixture_server.dart';

/// Splits and tags (#96), **written by hand**: the backend's fixture generator has not been taught
/// them, so every recording is a server a release behind. These are the contract's shapes
/// (transactions.md, Splits and tags, API changes), put on the demo's ledger by a test.

/// A split row: $120 at Harbour Hardware, filed as Groceries $70, Home $30 and Pharmacy $20,
/// tagged *vacation-2027*. Its own category is null, as a split's always is.
const String splitRowId = 'row-split-1';

Map<String, Object?> splitRow({
  List<Map<String, Object?>>? lines,
  List<Map<String, Object?>>? tags,
  String amount = '-120.0000',
  int version = 3,
}) => {
  ..._row(splitRowId, amount: amount, payee: 'Harbour Hardware', version: version),
  'splits':
      lines ??
      [
        splitLine('line-1', 'cat-0006', 'Groceries', '-70.0000'),
        splitLine('line-2', 'gen-0010', 'Home', '-30.0000'),
        splitLine('line-3', 'gen-0014', 'Pharmacy', '-20.0000', parent: 'Health'),
      ],
  'tags': tags ?? [tagRef('tag-1', 'vacation-2027')],
};

Map<String, Object?> splitLine(
  String id,
  String? categoryId,
  String? name,
  String amount, {
  String? parent,
}) => {
  'id': id,
  'categoryId': categoryId,
  'categoryName': name,
  'categoryParentName': parent,
  'amount': amount,
};

Map<String, Object?> tagRef(String id, String name) => {'id': id, 'name': name};

/// An ordinary unsplit row as a #96 server sends it: empty lists, not missing ones.
const String plainRowId = 'row-plain-1';

Map<String, Object?> plainRow({
  String? categoryId = 'cat-0006',
  String? categoryName = 'Groceries',
}) => {
  ..._row(plainRowId, amount: '-42.5000', payee: 'Corner Shop', version: 1),
  'categoryId': categoryId,
  'categoryName': categoryName,
  'splits': <Object?>[],
  'tags': <Object?>[],
};

Map<String, Object?> _row(
  String id, {
  required String amount,
  required String payee,
  required int version,
}) => {
  'id': id,
  'accountId': 'acc-0001',
  'accountName': 'Everyday Checking',
  'date': '2026-08-20',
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
  'version': version,
  'goal': null,
  'income': null,
  'planLink': null,
  'balanceCorrection': false,
};

/// `GET /api/transactions` with [rows] first on the recorded page.
Object? withRows(String path, Object? body, List<Map<String, Object?>> rows) {
  if (path != '/api/transactions' || body is! Map) return null;
  final page = body as JsonMap;
  return {
    ...page,
    'content': [...rows, ...page['content']! as List<Object?>],
  };
}

/// The household's tags, as `GET /api/tags` lists them: by name.
const List<(String, String, int)> demoTags = [
  ('tag-2', 'reimbursable', 1),
  ('tag-1', 'vacation-2027', 4),
];

Map<String, Object?> tagsPage([List<(String, String, int)> tags = demoTags]) => {
  'content': [
    for (final (id, name, count) in tags) {'id': id, 'name': name, 'transactionCount': count},
  ],
  'page': 0,
  'size': 200,
  'totalElements': tags.length,
  'totalPages': 1,
};

/// The answer to `GET /api/tags` from a #96 server, or null for any other request.
HistoryAnswer? tagsAnswer(String method, Uri uri, [List<(String, String, int)> tags = demoTags]) =>
    method == 'GET' && uri.path == '/api/tags' ? (status: 200, body: tagsPage(tags)) : null;

/// A problem response, as `ApiExceptionHandler` shapes one.
HistoryAnswer problem(int status, String code, [Map<String, Object?> params = const {}]) => (
  status: status,
  body: {
    'type': 'https://budgetowl.app/errors/$code',
    'title': code,
    'status': status,
    'code': code,
    if (params.isNotEmpty) 'params': params,
  },
);
