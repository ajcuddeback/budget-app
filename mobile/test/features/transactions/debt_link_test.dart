import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/errors/error_text.dart';
import 'package:budget_owl/features/debt/domain/requests.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/debt_link_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// "Match to a bill or debt" on a row (#170): a debt's payment linked to a row already in the
/// ledger, writing nothing more. The debt and planned-extra routes are answered by hand; the ledger
/// is the demo's recording.
void main() {
  final l = AppLocalizationsEn();
  const greenfield = DebtLinkShape.greenfield;

  Future<(FixtureServer, List<(String, Object?)>)> open(
    WidgetTester tester, {
    bool linked = false,
    bool split = false,
  }) async {
    final shape = DebtLinkShape(linked: linked, split: split);
    final server = FixtureServer.load('demo', state: 'demo')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'Transactions');
    return (server, shape.writes);
  }

  /// The row's actions, then its form: "Match to a bill or debt" is on the form.
  Future<void> editGreenfield(WidgetTester tester) async {
    await tapVisible(tester, find.text('Greenfield Market').first);
    await tapVisible(tester, find.text(l.common_edit));
  }

  /// Scrolls the form's own list, under the sheet's header, until [finder] is on screen.
  Future<void> inForm(WidgetTester tester, Finder finder) async {
    if (finder.evaluate().isEmpty) {
      await tester.dragUntilVisible(finder, find.byType(ListView).last, const Offset(0, -200));
    }
    await tester.ensureVisible(finder);
    await settle(tester);
  }

  Future<void> tapInForm(WidgetTester tester, Finder finder) async {
    await inForm(tester, finder);
    await tester.tap(finder);
    await settle(tester);
  }

  test('a row from an older server is a debt payment of nothing, and may become one', () {
    final row = Transaction.fromJson({
      'id': 't1',
      'accountId': 'a',
      'accountName': 'A',
      'date': '2026-08-20',
      'amount': '-4.5000',
      'currency': 'USD',
      'status': 'CLEARED',
      'transfer': false,
      'version': 0,
    });
    expect(row.debtPayment, isNull);
    expect(row.canBeDebtPayment, isTrue);
    final paid = Transaction.fromJson({
      ...{
        'id': 't1',
        'accountId': 'a',
        'accountName': 'A',
        'date': '2026-08-20',
        'amount': '-4.5000',
        'currency': 'USD',
        'status': 'CLEARED',
        'transfer': false,
        'version': 0,
      },
      'debtPayment': {'debtId': 'd', 'name': 'Car loan', 'paymentId': 'p'},
    });
    expect(paid.debtPayment?.name, 'Car loan');
    expect(paid.debtPayment?.recordedTransaction, isFalse);
    expect(paid.canBeDebtPayment, isFalse);
  });

  test('editing a row a debt payment names says in one plain line to remove it first', () {
    final error = AppError.fromProblem(409, {'code': 'transaction-pays-a-debt'});
    expect(
      errorText(l, error, 'en_US'),
      'This paid toward a debt. Remove that payment first to change the amount or month.',
    );
  });

  test('a payment from a row names it and records nothing more', () {
    final body = logPaymentBody(
      PaymentForm(
        paidDate: CalendarDate.parse('2026-08-20'),
        amount: '92.15',
        transactionId: 'row-1',
        plannedExtraId: 'pex-2',
        plannedExtraPart: '92.15',
      ),
    );
    expect(body, {
      'paidDate': '2026-08-20',
      'amount': '92.15',
      'transactionId': 'row-1',
      'recordTransaction': false,
      'plannedExtraId': 'pex-2',
      'plannedExtraPart': '92.15',
    });
  });

  testWidgets('one button opens the bills and open debts; a tap applies, with no second Save', (
    tester,
  ) async {
    await open(tester);
    await editGreenfield(tester);
    await tapInForm(tester, find.text(l.billMatch_row_action));

    await inForm(tester, find.text(l.billMatch_row_cards));
    expect(find.text(l.billMatch_row_debts), findsOneWidget);
    expect(find.widgetWithText(OutlinedButton, 'Car loan'), findsOneWidget);
    expect(find.widgetWithText(OutlinedButton, 'Student loan'), findsOneWidget);
    expect(find.widgetWithText(OutlinedButton, 'Visa'), findsNothing);
    // The sheet keeps its one Save; the choices bring no Save or Cancel of their own.
    expect(find.widgetWithText(FilledButton, l.common_save), findsOneWidget);
    expect(find.text(l.common_cancel), findsNothing);
  });

  testWidgets('a tap on a debt records its payment, and the box under it counts the extra', (
    tester,
  ) async {
    final (_, writes) = await open(tester);
    await editGreenfield(tester);
    await tapInForm(tester, find.text(l.billMatch_row_action));
    await tapInForm(tester, find.widgetWithText(OutlinedButton, 'Car loan'));

    expect(writes.single.$1, 'POST /api/debts/deb-0002/payments');
    expect(writes.single.$2, {
      'paidDate': '2026-08-20',
      'amount': '92.15',
      'transactionId': greenfield,
      'recordTransaction': false,
    });
    await inForm(tester, find.text(l.billMatch_row_paidDebt('Car loan')));
    final link = find.text(l.debt_payment_countsToward('August 2026'));
    await tapInForm(tester, link);
    expect(writes.last.$1, 'PATCH /api/debts/deb-0002/payments/pay-1');
    expect(writes.last.$2, {'version': 0, 'plannedExtraId': 'pex-2', 'plannedExtraPart': '92.15'});
    await tapInForm(tester, link);
    expect(writes.last.$2, {'version': 1, 'plannedExtraId': null, 'plannedExtraPart': null});
  });

  testWidgets('a split row is not offered Match to a bill or debt', (tester) async {
    await open(tester, split: true);
    await editGreenfield(tester);
    await inForm(tester, find.text(l.rules_fromRow));
    expect(find.text(l.billMatch_row_action), findsNothing);
  });

  testWidgets('a linked row shows its debt, and Remove keeps the row', (tester) async {
    final (_, writes) = await open(tester, linked: true);
    expect(find.text(l.transactions_fulfilsDebt('Car loan')), findsOneWidget);
    await editGreenfield(tester);

    await inForm(tester, find.text(l.billMatch_row_linkedDebt('Car loan')));
    expect(find.text(l.billMatch_row_action), findsNothing);
    await tapInForm(tester, find.text(l.billMatch_row_remove));

    expect(writes.single.$1, 'DELETE /api/debts/deb-0002/payments/pay-1');
    await inForm(tester, find.text(l.billMatch_row_removed));
    expect(find.text(l.billMatch_row_removed), findsOneWidget);
  });
}
