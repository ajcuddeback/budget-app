import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/ledger.dart';

/// Deleting a bill's payment that moved its savings back (#212): the confirmation says the move
/// goes too, or that the bank's transfer it linked is only unlinked (`fundMoveRecorded` false),
/// read from the bill's month; with no move, or an older server, it reads as before.
void main() {
  final l = AppLocalizationsEn();
  const greenfield = 'row-2026-08-20-acc-0001-out-92.15';

  /// Greenfield Market pays Electricity's 18 August date; the bill's month says whether that
  /// payment has a move from Emergency Fund ([moved]) and whether it was recorded or the bank's
  /// transfer linked ([recorded]; null sends no flag, as a server a release behind), or the server
  /// says nothing ([saving] false: an older server's bill).
  Future<FixtureServer> ledger(
    WidgetTester tester, {
    bool moved = true,
    bool? recorded,
    bool saving = true,
  }) async {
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
        if (method != 'GET' ||
            uri.path != '/api/bills' ||
            uri.queryParameters['includeInactive'] != 'false') {
          return null;
        }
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
    await askToDelete(tester);

    expect(find.text(alsoRemoves()), findsOneWidget);
    expect(find.textContaining('unlinks'), findsNothing);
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

  testWidgets('reads as before on an older server, which sends no saveUp', (tester) async {
    await ledger(tester, saving: false);
    await askToDelete(tester);

    expect(find.text(l.transactions_deleteMessage), findsOneWidget);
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
