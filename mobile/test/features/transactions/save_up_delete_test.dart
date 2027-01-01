import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/ledger.dart';

/// Deleting a bill's payment that moved its savings back (#212): the confirmation says the move
/// goes too, or that the bank's transfer it linked is only unlinked (`fundMoveRecorded` false),
/// read from the bill's month, retired bills included; with no move, or an older server, it reads
/// as before. It opens at once, and an older server is asked nothing more.
void main() {
  final l = AppLocalizationsEn();
  const greenfield = 'row-2026-08-20-acc-0001-out-92.15';

  /// Greenfield Market pays Electricity's 18 August date; the bill's month says whether that
  /// payment has a move from Emergency Fund ([moved]) and whether it was recorded or the bank's
  /// transfer linked ([recorded]; null sends no flag, as a server a release behind), or the server
  /// says nothing ([saving] false: an older server's bill).
  ///
  /// Home reads the same month on launch, as it always does: that is how the phone knows the server
  /// saves up before anything is deleted. Every read of it is in [asked].
  late List<Uri> asked;

  Future<FixtureServer> ledger(
    WidgetTester tester, {
    bool moved = true,
    bool? recorded,
    bool saving = true,
  }) async {
    asked = [];
    final server = FixtureServer.load('demo', state: 'demo')
      ..transform = (path, body) {
        if (path != '/api/transactions' || body is! Map<String, Object?>) return null;
        for (final row in (body['content']! as List<Object?>).cast<Map<String, Object?>>()) {
          if (row['id'] == greenfield) {
            row['bill'] = {'billId': 'bil-0003', 'name': 'Electricity', 'dueDate': '2026-08-18'};
          }
        }
        return body;
      }
      ..intercept = (method, uri, body) {
        if (method != 'GET' || uri.path != '/api/bills') return null;
        asked.add(uri);
        return (status: 200, body: _month(moved: moved, recorded: recorded, saving: saving));
      };
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'Transactions');
    return server;
  }

  Future<void> askToDelete(WidgetTester tester) async {
    await editRow(tester, 'Greenfield Market');
    await tapInForm(tester, find.widgetWithText(TextButton, 'Delete'));
  }

  String alsoRemoves() =>
      '${l.transactions_deleteAlsoMove(r'$92.15', 'Emergency Fund')} '
      '${l.transactions_deleteMessage}';

  testWidgets('says the move from savings goes too when the payment recorded it', (tester) async {
    await ledger(tester, recorded: true);
    final before = asked.length;
    await askToDelete(tester);

    expect(find.text(alsoRemoves()), findsOneWidget);
    expect(find.textContaining('unlinks'), findsNothing);
    // One read of the bill's month, retired bills included.
    expect(asked.skip(before), hasLength(1));
    expect(asked.last.queryParameters, {'period': '2026-08', 'includeInactive': 'true'});
  });

  testWidgets('opens at once, and fills the line in when the month answers', (tester) async {
    final server = await ledger(tester, recorded: true);
    final answer = Completer<void>();
    server.hold = (method, uri) => uri.path == '/api/bills' ? answer.future : null;
    await askToDelete(tester);

    expect(find.text(l.transactions_deleteHeading), findsOneWidget);
    expect(find.text(l.transactions_deleteMessage), findsOneWidget);
    answer.complete();
    await tester.pumpAndSettle();
    expect(find.text(alsoRemoves()), findsOneWidget);
  });

  testWidgets('stays as it is when the month has not answered within two seconds', (tester) async {
    final server = await ledger(tester, recorded: true);
    final answer = Completer<void>();
    server.hold = (method, uri) => uri.path == '/api/bills' ? answer.future : null;
    await askToDelete(tester);

    await tester.pump(const Duration(seconds: 3));
    answer.complete();
    await tester.pumpAndSettle();
    expect(find.text(l.transactions_deleteMessage), findsOneWidget);
    expect(find.text(alsoRemoves()), findsNothing);
    // And Delete still deletes.
    expect(find.widgetWithText(OutlinedButton, l.common_delete), findsOneWidget);
  });

  testWidgets('says the bank’s transfer is only unlinked when the payment linked it', (
    tester,
  ) async {
    await ledger(tester, recorded: false);
    await askToDelete(tester);

    expect(
      find.text(
        "This unlinks the bank's transfer from Emergency Fund. ${l.transactions_deleteMessage}",
      ),
      findsOneWidget,
    );
    expect(find.textContaining('removes the'), findsNothing);
  });

  testWidgets('says the move goes too on a server a release behind, which sends no flag', (
    tester,
  ) async {
    await ledger(tester);
    await askToDelete(tester);

    expect(find.text(l.transactions_deleteHeading), findsOneWidget);
    expect(find.text(alsoRemoves()), findsOneWidget);
  });

  testWidgets('reads as before when the payment moved nothing back', (tester) async {
    await ledger(tester, moved: false);
    await askToDelete(tester);

    expect(find.text(l.transactions_deleteMessage), findsOneWidget);
  });

  testWidgets('reads as before on an older server, which is asked nothing more', (tester) async {
    await ledger(tester, saving: false);
    final before = asked.length;
    expect(before, greaterThan(0));
    await askToDelete(tester);

    expect(find.text(l.transactions_deleteMessage), findsOneWidget);
    expect(asked.skip(before), isEmpty);
  });
}

Map<String, Object?> _month({required bool moved, required bool? recorded, required bool saving}) =>
    {
      'content': [
        {
          'id': 'bil-0003',
          'name': 'Electricity',
          'expectedAmount': '92.1500',
          'currency': 'USD',
          'schedule': {'kind': 'YEARLY', 'dayOfMonth': 18, 'month': 8},
          'amountVaries': false,
          'active': true,
          'version': 1,
          'occurrences': [
            {
              'billId': 'bil-0003',
              'dueDate': '2026-08-18',
              'expectedAmount': '92.1500',
              'status': 'PAID',
              'statusSource': 'MANUAL',
              'recorded': true,
              'overdue': false,
              'surprising': false,
              if (saving) 'fundCovered': '92.1500',
              if (saving && moved) 'fundMoveTransactionId': 'txn-move',
              if (saving && moved && recorded != null) 'fundMoveRecorded': recorded,
            },
          ],
          if (saving)
            'saveUp': {
              'accountId': 'acc-0002',
              'accountName': 'Emergency Fund',
              'monthly': '10.0000',
              'setAside': '10.0000',
              'toSetAside': '0.0000',
              'saved': '0.0000',
              'target': '92.1500',
              'dueOn': '2026-08-18',
              'behind': '0.0000',
              'counts': '10.0000',
              'covered': '92.1500',
            },
        },
      ],
      'total': '92.1500',
      'outstanding': '0.0000',
      'overdue': '0.0000',
      'currency': 'USD',
    };
