import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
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
import '../bills_finders.dart';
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

    Map<String, Object?> occurrence(Map<String, Object?> extra) => {
      'billId': 'bil-0007',
      'dueDate': '2026-08-28',
      'expectedAmount': '480.0000',
      'status': 'PAID',
      'statusSource': 'MANUAL',
      'recorded': true,
      'overdue': false,
      'surprising': false,
      ...extra,
    };

    test('the bank’s transfer to link and whether the move was recorded (N8)', () {
      final linked = BillOccurrence.fromJson(
        occurrence({
          'fundCovered': '480.0000',
          'fundMoveTransactionId': 'txn-move',
          'fundMoveRecorded': false,
          'bankTransferToLink': bankTransfer(),
        }),
      );
      expect(linked.fundMoveRecorded, isFalse);
      expect(linked.bankTransferToLink?.transactionId, 'txn-bank-transfer');
      expect(linked.bankTransferToLink?.date, d('2026-08-19'));
      expect(linked.bankTransferToLink?.amount, '480.0000');
      expect(
        BillOccurrence.fromJson(occurrence({'fundMoveRecorded': true})).fundMoveRecorded,
        isTrue,
      );
      // A server a release behind sends neither.
      final older = BillOccurrence.fromJson(occurrence({}));
      expect(older.fundMoveRecorded, isNull);
      expect(older.bankTransferToLink, isNull);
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

    test('Link it offers money in alone: never a row of zero, nor money out', () {
      Transaction row(String amount) => Transaction.fromJson({
        'id': 't2',
        'accountId': 'acc-0002',
        'accountName': 'Emergency Fund',
        'date': '2026-08-02',
        'amount': amount,
        'currency': 'USD',
        'status': 'CLEARED',
        'transfer': true,
        'version': 0,
      });
      expect(linkableIntoSavings(row('40.0000')), isTrue);
      expect(linkableIntoSavings(row('0.0000')), isFalse);
      expect(linkableIntoSavings(row('-40.0000')), isFalse);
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
      expect(moveFromSavingsBody(), isEmpty);
      expect(moveFromSavingsBody('txn-bank-transfer'), {'transactionId': 'txn-bank-transfer'});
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
      Map<String, Object?>? transfer,
      bool jointChecking = false,
      HistoryAnswer? Function(String method, Uri uri, Object? body)? intercept,
      String who = 'owner',
      String state = 'plans',
      List<Map<String, Object?>> Function(List<Map<String, Object?>> accounts)? accounts,
    }) => Plans.open(
      tester,
      file: 'bills',
      state: state,
      who: who,
      prepare: (s) {
        final saving = withSavingUp(
          offered: offered,
          figures: figures,
          due: due,
          paid: paid,
          fundMove: fundMove,
          transfer: transfer,
          jointChecking: jointChecking,
        );
        s
          ..transform = accounts == null
              ? saving
              : (path, body) {
                  final changed = saving(path, body) ?? body;
                  if (path != '/api/accounts' || changed is! Map<String, Object?>) return changed;
                  final listed = (changed['content']! as List<Object?>)
                      .cast<Map<String, Object?>>();
                  return {...changed, 'content': accounts(listed)};
                }
          ..intercept = intercept ?? answerWrites;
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

    Future<void> openSetAside(WidgetTester tester) async {
      await revealIn(tester, find.text(l.bills_saveUp_heading));
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_saveUp_setAside));
    }

    Future<void> submitSetAside(WidgetTester tester) =>
        tapVisible(tester, find.widgetWithText(FilledButton, l.bills_saveUp_setAside).last);

    /// What Set aside's From shows.
    String? fromShown(WidgetTester tester) => tester
        .widget<DropdownButtonFormField<String>>(find.byType(DropdownButtonFormField<String>))
        .initialValue;

    testWidgets('Set aside refuses an amount of zero, and sends nothing', (tester) async {
      final p = await bills(tester);
      await openSetAside(tester);

      for (final zero in ['0', '0.00']) {
        await tester.enterText(find.widgetWithText(TextFormField, l.bills_setAside_amount), zero);
        await submitSetAside(tester);
        expect(find.text(l.validation_positiveAmount), findsOneWidget);
      }
      expect(p.writes, isEmpty);
    });

    testWidgets('Set aside keeps the From it shows, and sends it, when accounts are read again', (
      tester,
    ) async {
      var joint = false;
      final p = await bills(
        tester,
        accounts: (listed) => [
          if (joint)
            {
              ...listed.firstWhere((a) => a['id'] == 'acc-0001'),
              'id': 'acc-0009',
              'name': 'Joint Checking',
            },
          ...listed,
        ],
      );
      await openSetAside(tester);
      expect(fromShown(tester), 'acc-0001');

      // The list is read again while the sheet is open, with a new account first.
      final reads = p.server.served.where((s) => s.startsWith('GET /api/accounts')).length;
      joint = true;
      p.container.read(dataRevisionProvider.notifier).bump();
      await settle(tester);
      expect(
        p.server.served.where((s) => s.startsWith('GET /api/accounts')).length,
        greaterThan(reads),
      );
      expect(fromShown(tester), 'acc-0001');
      expect(find.text('Everyday Checking'), findsWidgets);

      await submitSetAside(tester);
      expect(p.writes, ['POST /api/bills/bil-0007/set-asides']);
      expect(p.server.handBodies.single, containsPair('fromAccountId', 'acc-0001'));
    });

    testWidgets('Set aside asks again, sending nothing, when its From leaves the list', (
      tester,
    ) async {
      var archived = false;
      final p = await bills(
        tester,
        accounts: (listed) => [
          for (final a in listed)
            if (archived && a['id'] == 'acc-0001') {...a, 'archived': true} else a,
        ],
      );
      await openSetAside(tester);
      expect(fromShown(tester), 'acc-0001');

      archived = true;
      p.container.read(dataRevisionProvider.notifier).bump();
      await settle(tester);
      expect(fromShown(tester), isNull);
      await submitSetAside(tester);

      expect(p.writes, isEmpty);
      expect(find.text(l.validation_required), findsOneWidget);
    });

    testWidgets('a bill saving into an archived account edits without choosing it again', (
      tester,
    ) async {
      final p = await bills(
        tester,
        figures: {'accountArchived': true},
        accounts: (listed) => [
          for (final a in listed)
            if (a['id'] == 'acc-0002') {...a, 'archived': true} else a,
        ],
      );
      await revealIn(tester, more('Car insurance'));
      await tapVisible(tester, more('Car insurance').first);
      await p.tap('Edit');

      expect(
        find.text(l.bills_paidFromArchived('Emergency Fund'), skipOffstage: false),
        findsWidgets,
      );
      await tester.enterText(find.widgetWithText(TextFormField, 'Name'), 'Car cover');
      await p.tap('Save');

      expect(find.text(l.validation_required, skipOffstage: false), findsNothing);
      expect(p.writes, ['PATCH /api/bills/bil-0007']);
      final sent = p.server.handBodies.single! as Map<String, Object?>;
      expect(sent['name'], 'Car cover');
      // Kept, so nothing about saving up is sent.
      expect(sent.containsKey('saveUp'), isFalse);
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

      expect(find.text(l.bills_saveUp_linkLater, skipOffstage: false), findsNothing);
      final move = find.text(l.bills_saveUp_moveLater(r'$480.00', 'Emergency Fund'));
      await revealIn(tester, move);
      await tapVisible(tester, move);
      expect(p.writes, ['POST /api/bills/bil-0007/occurrences/2026-08-28/move-from-savings']);
      expect(p.server.handBodies.single, isEmpty);
      expect(find.text(l.bills_saveUp_moved, skipOffstage: false), findsOneWidget);
    });

    group('the bank’s transfer to link (N8)', () {
      /// The sheet's move line: whichever of its two words it shows.
      Finder moveLine() => find.descendant(
        of: find.byType(CheckboxListTile),
        matching: find.byType(Text),
        skipOffstage: false,
      );

      bool ticked(WidgetTester tester) =>
          tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value!;

      Future<void> openMarkPaid(WidgetTester tester) async {
        await tapVisible(tester, below(tester, find.text('Mark paid'), 'Car insurance'));
        await revealIn(tester, find.byType(CheckboxListTile));
      }

      testWidgets('Mark paid reads Link the bank’s transfer, ticked, and sends the move', (
        tester,
      ) async {
        final p = await bills(tester, due: true, transfer: bankTransfer());
        await openMarkPaid(tester);

        expect(
          tester.widget<Text>(moveLine()).data,
          l.bills_markPaid_linkFromSavings('Emergency Fund'),
        );
        expect(
          tester.widget<Text>(moveLine()).data,
          "Link the bank's transfer from Emergency Fund",
        );
        expect(ticked(tester), isTrue);
        await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));

        expect(p.writes, ['PUT /api/bills/bil-0007/occurrences/2026-08-28']);
        expect(p.server.handBodies.single, containsPair('moveFromSavings', true));
        expect(p.server.handBodies.single, containsPair('paidFromAccountId', 'acc-0001'));
        expect(p.server.handBodies.single, isNot(contains('transactionId')));
      });

      testWidgets('Mark paid reads Also move from another account than the one it was found for', (
        tester,
      ) async {
        await bills(tester, due: true, transfer: bankTransfer(), jointChecking: true);
        await openMarkPaid(tester);
        expect(
          tester.widget<Text>(moveLine()).data,
          l.bills_markPaid_linkFromSavings('Emergency Fund'),
        );

        await tapVisible(tester, find.byType(DropdownButtonFormField<String>).last);
        await tester.tap(find.textContaining('Joint Checking').last);
        await settle(tester);

        expect(
          tester.widget<Text>(moveLine()).data,
          l.bills_markPaid_moveFromSavings(r'$480.00', 'Emergency Fund'),
        );
      });

      testWidgets('Mark paid reads Also move when the fund covers another amount', (tester) async {
        await bills(tester, due: true, transfer: bankTransfer(amount: '400.0000'));
        await openMarkPaid(tester);

        expect(
          tester.widget<Text>(moveLine()).data,
          l.bills_markPaid_moveFromSavings(r'$480.00', 'Emergency Fund'),
        );
      });

      testWidgets('Mark paid reads Also move with none to link, or an older server', (
        tester,
      ) async {
        await bills(tester, due: true);
        await openMarkPaid(tester);

        expect(
          tester.widget<Text>(moveLine()).data,
          l.bills_markPaid_moveFromSavings(r'$480.00', 'Emergency Fund'),
        );
      });

      testWidgets('a paid row offers Link the bank’s transfer, and links that one', (tester) async {
        final p = await bills(tester, paid: true, transfer: bankTransfer());

        expect(
          find.text(l.bills_saveUp_moveLater(r'$480.00', 'Emergency Fund'), skipOffstage: false),
          findsNothing,
        );
        final link = find.widgetWithText(OutlinedButton, "Link the bank's transfer");
        await revealIn(tester, link);
        await tapVisible(tester, link);

        expect(p.writes, ['POST /api/bills/bil-0007/occurrences/2026-08-28/move-from-savings']);
        expect(p.server.handBodies.single, {'transactionId': 'txn-bank-transfer'});
        expect(
          find.text("Linked the bank's transfer from savings.", skipOffstage: false),
          findsOneWidget,
        );
      });

      testWidgets('a transfer gone since the read is refused in words, and nothing is moved', (
        tester,
      ) async {
        final p = await bills(
          tester,
          paid: true,
          transfer: bankTransfer(),
          intercept: (method, uri, body) => method == 'GET'
              ? null
              : (
                  status: 400,
                  body: <String, Object?>{
                    'status': 400,
                    'code': 'validation-failed',
                    'title': 'Refused',
                    'params': {'field': 'transactionId', 'reason': 'not-the-move'},
                  },
                ),
        );

        final link = find.widgetWithText(OutlinedButton, l.bills_saveUp_linkLater);
        await revealIn(tester, link);
        await tapVisible(tester, link);

        expect(p.writes, ['POST /api/bills/bil-0007/occurrences/2026-08-28/move-from-savings']);
        expect(
          find.textContaining(l.error_validation_failed_not_the_move, skipOffstage: false),
          findsOneWidget,
        );
        expect(find.text(l.bills_saveUp_linked, skipOffstage: false), findsNothing);
      });
    });

    for (final (what, transfer) in [
      ('Move from savings', null),
      ('Link the bank’s transfer', bankTransfer()),
    ]) {
      testWidgets('a viewer gets no $what on a paid row, nor the other', (tester) async {
        await bills(tester, who: 'viewer', state: 'viewer', paid: true, transfer: transfer);

        expect(find.text('Car insurance', skipOffstage: false), findsWidgets);
        expect(
          find.text(l.bills_saveUp_moveLater(r'$480.00', 'Emergency Fund'), skipOffstage: false),
          findsNothing,
        );
        expect(find.text(l.bills_saveUp_linkLater, skipOffstage: false), findsNothing);
      });
    }

    testWidgets('no Move from savings once the move exists', (tester) async {
      await bills(tester, paid: true, fundMove: 'txn-move');

      expect(find.textContaining('from Emergency Fund', skipOffstage: false), findsNothing);
    });
  });
}
