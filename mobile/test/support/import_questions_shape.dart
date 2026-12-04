import 'dart:convert';
import 'dart:io';

import 'package:budget_owl/core/json/json.dart';

import 'fixture_server.dart';

/// What the recordings of `import.generated.json` cannot hold, **written by hand** for the same
/// reason as the other `*_shape.dart` files: the backend's `MobileWeeklyFixtureIT` drives the
/// older protocol, so its recorded commits carry `overrides` and no `answers` or `cardPayments`,
/// and its previews ask no card question (#57, #65, file-import.md rule 13, "As built (backend)").
///
/// The previews are the recorded ones with the new fields added, and the commit is answered here
/// so the test can read **exactly what the phone sent**. Nothing here makes up a figure beyond the
/// rows it describes.

/// Two cards in the row's currency: the recorded Travel Card, and a second with a row of its own
/// that a payment from the statement may be the same as.
const Map<String, Object?> travelCard = {
  'accountId': 'acc-travel-card',
  'name': 'Travel Card',
  'lastFour': '8820',
  'pairWith': null,
};

const Map<String, Object?> visaCard = {
  'accountId': 'acc-visa',
  'name': 'Everyday Visa',
  'lastFour': '1111',
  'pairWith': {
    'transactionId': 'row-visa-in',
    'date': '2026-08-06',
    'accountId': 'acc-visa',
    'accountName': 'Everyday Visa',
  },
};

/// A card payment row from the statement: [amount] is signed, as the statement has it.
Map<String, Object?> bankCardRow({
  required int row,
  required String amount,
  String payee = 'AMEX EPAYMENT',
  String date = '2026-08-05',
  String? suggested,
  List<Map<String, Object?>> cards = const [travelCard, visaCard],
}) => {
  'row': row,
  'date': date,
  'amount': amount,
  'payeeName': payee,
  'cardPayment': {
    'side': 'BANK',
    'suggested': suggested,
    'why': suggested == null ? null : 'ISSUER',
    'cards': cards,
    'pairWith': null,
  },
};

/// An incoming row on a card's own statement that matches another account's outgoing row.
Map<String, Object?> cardSideRow({required int row, required String amount}) => {
  'row': row,
  'date': '2026-08-06',
  'amount': amount,
  'payeeName': 'PAYMENT THANK YOU',
  'cardPayment': {
    'side': 'CARD',
    'suggested': null,
    'why': null,
    'cards': <Object?>[],
    'pairWith': {
      'transactionId': 'row-out',
      'date': '2026-08-03',
      'accountId': 'acc-everyday-checking',
      'accountName': 'Everyday Checking',
    },
  },
};

/// The recorded preview with the new questions added, or an older server's with them removed.
///
/// - [cardPayments]: the rows asked a card question.
/// - [sameOffered]: the likely match's `sameOffered`.
/// - [olderServer]: strips `likelyMatch`, `cardPayments` and `cardPaymentsTruncated`, as a server a
///   release behind answers.
Object? Function(String path, Object? body) previewWith({
  List<Map<String, Object?>> cardPayments = const [],
  bool truncated = false,
  bool? sameOffered,
  bool olderServer = false,
}) => (path, body) {
  if (path != '/api/imports/preview' || body is! Map<String, Object?>) return null;
  final preview = jsonDecode(jsonEncode(body)) as Map<String, Object?>;
  for (final item in (preview['attention']! as List<Object?>).cast<JsonMap>()) {
    if (olderServer) {
      item.remove('likelyMatch');
    } else if (item['likelyMatch'] != null && sameOffered != null) {
      (item['likelyMatch']! as JsonMap)['sameOffered'] = sameOffered;
    }
  }
  if (olderServer) {
    preview
      ..remove('cardPayments')
      ..remove('cardPaymentsTruncated');
  } else {
    preview
      ..['cardPayments'] = cardPayments
      ..['cardPaymentsTruncated'] = truncated;
  }
  return preview;
};

/// One recorded exchange's body, whatever its method.
Object? recordedBody({required String state, required String method, required String path}) {
  final decoded = jsonDecode(
    File('test/fixtures/import.generated.json').readAsStringSync(),
  ) as Map<String, Object?>;
  for (final e in decoded['exchanges']! as List<Object?>) {
    final exchange = e! as Map<String, Object?>;
    if (exchange['state'] == state && exchange['method'] == method && exchange['path'] == path) {
      return exchange['body'];
    }
  }
  throw StateError('no recorded $method $path in $state');
}

/// Answers the commit (and, when asked, the undo) by hand and keeps what the phone sent.
final class ImportCommits {
  ImportCommits(
    this.server, {
    this.status = 201,
    this.then = 'imported',
    Map<String, Object?>? batch,
    this.undoStatus,
  }) : batch =
           batch ??
           {
             ...recordedBody(state: 'ready', method: 'POST', path: '/api/imports')!
                 as Map<String, Object?>,
           } {
    server.intercept = answer;
  }

  final FixtureServer server;

  /// What the commit answers: `201`, or `409` with the recorded stale problem.
  final int status;

  /// The state the fake server is in afterwards: its recorded history and undo follow from it.
  final String then;
  final Map<String, Object?> batch;

  /// When set, the undo answers this status (a `409` with `import-undo-blocked`) and nothing else.
  final int? undoStatus;

  /// The body of every commit sent, in order.
  final List<Map<String, Object?>> sent = [];

  HistoryAnswer? answer(String method, Uri uri, Object? body) {
    if (method == 'POST' && uri.path == '/api/imports') {
      sent.add({...(body! as Map<String, Object?>)}..remove('file'));
      server.state = then;
      return status == 201
          ? (status: 201, body: batch)
          : (
              status: status,
              body: recordedBody(state: 'undone', method: 'POST', path: '/api/imports'),
            );
    }
    if (method == 'DELETE' && uri.path.startsWith('/api/imports/') && undoStatus != null) {
      return (
        status: undoStatus!,
        body: {
          'type': 'https://budgetowl.app/errors/import-undo-blocked',
          'title': 'x',
          'status': undoStatus,
          'code': 'import-undo-blocked',
        },
      );
    }
    return null;
  }
}
