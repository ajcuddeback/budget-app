import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/bills/domain/requests.dart';
import 'package:nightjar/features/bills/presentation/set_aside_sheet.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';

import '../../goldens/plans_golden_helpers.dart' show below;
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/save_up_shape.dart';
import '../plans_harness.dart';

/// "Save up for a bill" (#212) on the phone: the switch only when the server offers it, one short
/// line per saving bill with Set aside, "Also move from savings" on Mark paid, Move later, and an
/// older server read exactly as before.
void main() {
  final l = AppLocalizationsEn();
  CalendarDate d(String iso) => CalendarDate.parse(iso);

  group('what is read', () {
    test('an older server sends no saveUp and no saveUpOffered: nothing changes', () {
      final page = BillsPage.fromJson({
        'content': <Object?>[],
        'total': '0',
        'outstanding': '0',
        'overdue': '0',
        'currency': 'USD',
      });
      expect(page.saveUpOffered, isFalse);
    });

    test('a saving bill reads every figure as the server sent it', () {
      final saveUp = SaveUp.fromJson(savingFigures(behind: '45.0000'));
      expect(saveUp.accountName, 'Emergency Fund');
      expect(saveUp.monthly, '40.0000');
      expect(saveUp.behind, '45.0000');
      expect(saveUp.dueOn, d('2027-03-01'));
      expect(saveUp.open, isTrue);
    });

    test('a set-aside names the bill, never a goal, in the ledger', () {
      final row = Transaction.fromJson({
        'id': 't1',
        'accountId': 'acc-0002',
        'accountName': 'Emergency Fund',
        'date': '2026-08-02',
        'amount': '40.0000',
        'currency': 'USD',
        'status': 'CLEARED',
        'transfer': true,
        'version': 0,
        'savedFor': {'billId': 'bil-0007', 'name': 'Car insurance', 'setAsideId': 's1'},
      });
      expect(row.savedForName, 'Car insurance');
      expect(row.goalName, isNull);
      expect(linkableIntoSavings(row), isFalse);
    });
  });

  group('what is sent', () {
    BillForm form(ScheduleForm schedule, BillSaveUpForm? saveUp) =>
        BillForm(name: 'Car insurance', expectedAmount: '480', schedule: schedule, saveUp: saveUp);
    const yearly = ScheduleForm(kind: ScheduleKind.yearly, dayOfMonth: 1, month: 3);

    test('only every few months, yearly and a dated one-time bill may save up', () {
      expect(saveUpAllowed(ScheduleKind.yearly, hasDate: false), isTrue);
      expect(saveUpAllowed(ScheduleKind.everyNMonths, hasDate: true), isTrue);
      expect(saveUpAllowed(ScheduleKind.oneTime, hasDate: true), isTrue);
      expect(saveUpAllowed(ScheduleKind.oneTime, hasDate: false), isFalse);
      for (final kind in [
        ScheduleKind.monthly,
        ScheduleKind.weekly,
        ScheduleKind.fortnightly,
        ScheduleKind.irregular,
      ]) {
        expect(saveUpAllowed(kind, hasDate: true), isFalse);
      }
    });

    test('a new bill sends the account and what is already saved, and nothing when off', () {
      expect(
        createBillBody(
          form(yearly, const BillSaveUpForm(on: true, accountId: 'acc-0002', alreadySaved: '120')),
        )['saveUp'],
        {'accountId': 'acc-0002', 'alreadySaved': '120'},
      );
      expect(createBillBody(form(yearly, BillSaveUpForm.off)).containsKey('saveUp'), isFalse);
      expect(createBillBody(form(yearly, null)).containsKey('saveUp'), isFalse);
      expect(
        createBillBody(
          form(const ScheduleForm(dayOfMonth: 1), const BillSaveUpForm(on: true, accountId: 'a')),
        ).containsKey('saveUp'),
        isFalse,
      );
    });

    test('switching off, or a monthly schedule, sends null in the same edit (M6)', () {
      final saving = Bill.fromJson({
        'id': 'bil-0007',
        'name': 'Car insurance',
        'expectedAmount': '480.0000',
        'currency': 'USD',
        'schedule': {'kind': 'YEARLY', 'dayOfMonth': 1, 'month': 3},
        'amountVaries': false,
        'active': true,
        'occurrences': <Object?>[],
        'version': 3,
        'saveUp': savingFigures(),
      });
      final kept = billPatch(
        saving,
        form(yearly, const BillSaveUpForm(on: true, accountId: 'acc-0002')),
      );
      expect(kept.containsKey('saveUp'), isFalse);
      expect(billPatch(saving, form(yearly, BillSaveUpForm.off))['saveUp'], isNull);
      expect(billPatch(saving, form(yearly, BillSaveUpForm.off)).containsKey('saveUp'), isTrue);
      final monthly = billPatch(
        saving,
        form(
          const ScheduleForm(dayOfMonth: 1),
          const BillSaveUpForm(on: true, accountId: 'acc-0002'),
        ),
      );
      expect(monthly.containsKey('saveUp'), isTrue);
      expect(monthly['saveUp'], isNull);
    });

    test('Mark paid sends the move only when asked, and Set aside its two shapes', () {
      final today = d('2026-08-20');
      expect(markPaidBody(today, paidFromAccountId: 'a').containsKey('moveFromSavings'), isFalse);
      expect(
        markPaidBody(today, paidFromAccountId: 'a', moveFromSavings: true)['moveFromSavings'],
        true,
      );
      expect(setAsideBody(today, date: today, amount: ' 40 ', fromAccountId: 'acc-0001'), {
        'date': '2026-08-20',
        'amount': '40',
        'fromAccountId': 'acc-0001',
        'today': '2026-08-20',
      });
      expect(setAsideLinkBody(today, 't9'), {
        'date': '2026-08-20',
        'transactionId': 't9',
        'today': '2026-08-20',
      });
    });
  });

  group('on the Budget page', () {
    HistoryAnswer? answerWrites(String method, Uri uri, Object? body) => method == 'GET'
        ? null
        : (
            status: method == 'POST' ? 201 : 200,
            body: <String, Object?>{
              'billId': 'bil-0007',
              'dueDate': '2026-08-28',
              'expectedAmount': '480.0000',
              'status': 'PAID',
              'statusSource': 'MANUAL',
              'recorded': true,
              'overdue': false,
              'surprising': false,
            },
          );

    Future<Plans> bills(
      WidgetTester tester, {
      bool offered = true,
      Map<String, Object?>? figures = const {},
      bool due = false,
      bool paid = false,
      String? fundMove,
      String who = 'owner',
      String state = 'plans',
    }) => Plans.open(
      tester,
      file: 'bills',
      state: state,
      who: who,
      prepare: (s) {
        s
          ..transform = withSavingUp(
            offered: offered,
            figures: figures,
            due: due,
            paid: paid,
            fundMove: fundMove,
          )
          ..intercept = answerWrites;
      },
      on: (p) => p.openBills(),
    );

    testWidgets('an older server shows no Saving up and no switch', (tester) async {
      final p = await bills(tester, offered: false, figures: null);

      expect(find.text(l.bills_saveUp_heading, skipOffstage: false), findsNothing);
      await p.tap('Add a bill');
      await tapVisible(tester, find.text('Every month').last);
      await tester.tap(find.text('Every year').last);
      await settle(tester);
      expect(find.text(l.bills_saveUp_switch), findsNothing);
    });

    testWidgets('the switch is offered for a yearly bill, with an account to save into', (
      tester,
    ) async {
      final p = await bills(tester, figures: null);

      await p.tap('Add a bill');
      expect(find.text(l.bills_saveUp_switch), findsNothing);
      await tapVisible(tester, find.text('Every month').last);
      await tester.tap(find.text('Every year').last);
      await settle(tester);
      await tapVisible(tester, find.text(l.bills_saveUp_switch));
      expect(find.text(l.bills_saveUp_hint, skipOffstage: false), findsOneWidget);
      // A bill that saves up never pays off a debt (D4).
      expect(find.text(l.bills_debt_paysOff, skipOffstage: false), findsNothing);
      await tapVisible(tester, find.text(l.bills_saveUp_choose));
      expect(find.text('Emergency Fund').last, findsOneWidget);
      await tester.tap(find.text('Emergency Fund').last);
      await settle(tester);
    });

    testWidgets('lists the saving bill once, in one short line, with Set aside', (tester) async {
      await bills(tester);

      await revealIn(tester, find.text(l.bills_saveUp_heading));
      expect(
        find.textContaining(r'Saving $40.00/mo · $240.00 of $480.00', skipOffstage: false),
        findsOneWidget,
      );
      expect(find.textContaining('Due Mar 1, 2027', skipOffstage: false), findsOneWidget);
      expect(find.text('Car insurance', skipOffstage: false), findsOneWidget);
      expect(find.widgetWithText(FilledButton, l.bills_saveUp_setAside), findsOneWidget);
    });

    testWidgets('says when it is behind, and Set aside once the share is moved', (tester) async {
      await bills(tester, figures: {'behind': '40.0000', 'setAside': '40.0000', 'toSetAside': '0'});

      await revealIn(tester, find.text(l.bills_saveUp_heading));
      expect(find.text(l.bills_saveUp_behind(r'$40.00'), skipOffstage: false), findsOneWidget);
      expect(find.widgetWithText(FilledButton, l.bills_saveUp_setAside), findsNothing);
      expect(find.text(l.bills_saveUp_setAsideDone, skipOffstage: false), findsOneWidget);
    });

    testWidgets('Set aside records this month’s share from another account', (tester) async {
      final p = await bills(tester);

      await revealIn(tester, find.text(l.bills_saveUp_heading));
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_saveUp_setAside));
      expect(find.text(l.bills_setAside_title('Car insurance')), findsOneWidget);
      expect(find.text('40'), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_saveUp_setAside).last);

      expect(p.writes, ['POST /api/bills/bil-0007/set-asides']);
      expect(p.server.handBodies.single, {
        'date': '2026-08-20',
        'amount': '40',
        'fromAccountId': 'acc-0001',
        'today': '2026-08-20',
      });
    });

    testWidgets('a viewer sees every figure and no Set aside', (tester) async {
      await bills(tester, who: 'viewer', state: 'viewer');

      await revealIn(tester, find.text(l.bills_saveUp_heading));
      expect(find.textContaining(r'$240.00 of $480.00', skipOffstage: false), findsOneWidget);
      expect(find.widgetWithText(FilledButton, l.bills_saveUp_setAside), findsNothing);
    });

    testWidgets('Mark paid asks, with Also move what the fund covers, ticked and sent', (
      tester,
    ) async {
      final p = await bills(tester, due: true);

      await tapVisible(tester, below(tester, find.text('Mark paid'), 'Car insurance'));
      final move = find.text(l.bills_markPaid_moveFromSavings(r'$480.00', 'Emergency Fund'));
      await revealIn(tester, move);
      expect(move, findsOneWidget);
      expect(
        tester
            .widget<CheckboxListTile>(
              find.ancestor(of: move, matching: find.byType(CheckboxListTile)),
            )
            .value,
        isTrue,
      );
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));

      expect(p.writes, ['PUT /api/bills/bil-0007/occurrences/2026-08-28']);
      expect(p.server.handBodies.single, containsPair('moveFromSavings', true));
      expect(p.server.handBodies.single, containsPair('paidFromAccountId', 'acc-0001'));
    });

    testWidgets('a payment that moved nothing offers Move from savings', (tester) async {
      final p = await bills(tester, paid: true);

      final move = find.text(l.bills_saveUp_moveLater(r'$480.00', 'Emergency Fund'));
      await revealIn(tester, move);
      await tapVisible(tester, move);
      expect(p.writes, ['POST /api/bills/bil-0007/occurrences/2026-08-28/move-from-savings']);
    });

    testWidgets('no Move from savings once the move exists', (tester) async {
      await bills(tester, paid: true, fundMove: 'txn-move');

      expect(find.textContaining('from Emergency Fund', skipOffstage: false), findsNothing);
    });
  });
}
