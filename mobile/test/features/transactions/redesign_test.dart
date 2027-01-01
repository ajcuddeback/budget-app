import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/features/transactions/domain/timeline.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/features/transactions/presentation/ledger_row.dart';
import 'package:nightjar/features/transactions/presentation/transaction_detail_sheet.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';
import 'package:nightjar/shared/widgets/status_chip.dart';

import '../../shared/widgets/component_harness.dart';
import '../../support/balance_correction_shape.dart';
import '../../support/bank_shape.dart' show withSyncedRow;
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/ledger.dart';
import '../../support/plan_link_shape.dart';

/// The redesigned ledger on the phone (transactions.md, *Redesign (A)* and *As built (phase 3)*):
/// one chip a row, a transfer as one row, the detail sheet, the synced lock, Add spending's order,
/// and the screen's states. The rules behind the chip are `timeline_test.dart`'s; here is what the
/// person sees. Everything is the demo's recording unless a test says otherwise.
void main() {
  final l = AppLocalizationsEn();
  const greenfield = 'row-2026-08-20-acc-0001-out-92.15';
  const month = '/api/transactions?page=0&size=50&from=2026-08-01&to=2026-08-31';

  Future<FixtureServer> ledger(
    WidgetTester tester, {
    String file = 'demo',
    String state = 'demo',
    String who = 'owner',
    double textScale = 1,
    void Function(FixtureServer server)? prepare,
  }) async {
    final server = FixtureServer.load(file, state: state);
    prepare?.call(server);
    await pumpApp(tester, TestPhone(server: server)..signedIn(who), textScale: textScale);
    await openTab(tester, 'Transactions');
    return server;
  }

  group('one chip on the row, as its words', () {
    final today = CalendarDate.parse('2026-08-20');

    Transaction row([JsonMap extra = const {}]) => Transaction.fromJson({
      'id': 't1',
      'accountId': 'acc-1',
      'accountName': 'Everyday Checking',
      'date': '2026-08-20',
      'amount': '-12.5000',
      'currency': 'USD',
      'payeeName': 'Corner Market',
      'categoryId': 'cat-1',
      'categoryName': 'Groceries',
      'status': 'CLEARED',
      'transfer': false,
      'version': 0,
      ...extra,
    });

    Future<void> pumpRow(WidgetTester tester, Transaction t, [RowSignals? signals]) =>
        pumpComponent(
          tester,
          LedgerRow(
            item: RowItem(t),
            signals: signals ?? const RowSignals(),
            showAccount: true,
            today: today,
            onTap: () {},
          ),
        );

    const unfiled = {'categoryId': null, 'categoryName': null};
    final rungs = <(String, Transaction, RowSignals?, String)>[
      (
        '1a. a bill-match ask with one choice',
        row(),
        const RowSignals(billAsks: {'t1': 'Phone'}),
        l.transactions_chip_isItBill('Phone'),
      ),
      (
        '1b. a bill-match ask with several',
        row(),
        const RowSignals(billAsks: {'t1': null}),
        l.transactions_chip_whichBill,
      ),
      (
        '1c. a Same one? question',
        row(unfiled),
        const RowSignals(sameOne: {'t1'}),
        l.transactions_chip_alreadyTyped,
      ),
      (
        '1d. a pairing question',
        row(),
        const RowSignals(pairQuestions: {'t1'}),
        l.transactions_chip_whichAccount,
      ),
      (
        '2. waiting for the bank',
        row(unfiled),
        const RowSignals(waiting: {'t1'}),
        l.bank_pairs_waiting,
      ),
      ('3. no category', row(unfiled), null, l.transactions_needsCategory),
      (
        '4. a bill it paid',
        row({
          'bill': {'billId': 'b', 'name': 'Electricity', 'dueDate': '2026-08-18'},
        }),
        null,
        l.transactions_chip_paidBill('Electricity'),
      ),
      (
        '4. its envelope',
        row({
          'envelope': {'envelopeId': 'e', 'entryId': 'x', 'name': 'Groceries', 'period': '2026-08'},
        }),
        null,
        l.transactions_chip_envelope('Groceries'),
      ),
      (
        '4. a paycheck received',
        row({
          'amount': '3200.0000',
          'income': {'incomeSourceId': 'i', 'name': 'Northwind', 'payDate': '2026-08-01'},
        }),
        null,
        l.transactions_chip_received('Northwind'),
      ),
      (
        '4. a debt it paid',
        row({
          'debtPayment': {'debtId': 'd', 'name': 'Car loan', 'paymentId': 'p'},
        }),
        null,
        l.transactions_chip_paidDebt('Car loan'),
      ),
      (
        '4. a goal set aside for',
        row({
          'goal': {'goalId': 'g', 'name': 'Japan'},
        }),
        null,
        l.transactions_chip_setAside('Japan'),
      ),
      (
        '4. a split',
        row({
          ...unfiled,
          'splits': [
            {'id': 's1', 'amount': '-5.00', 'categoryName': 'Utilities'},
            {'id': 's2', 'amount': '-7.50', 'categoryName': 'Transport'},
          ],
        }),
        null,
        l.transactions_chip_split('Utilities, Transport'),
      ),
      (
        '4. money moved to an investment',
        row({
          ...unfiled,
          'investment': {
            'assetId': 'a',
            'name': 'Brokerage',
            'moveId': 'm',
            'kind': 'CONTRIBUTION',
          },
        }),
        null,
        l.moves_row_movedTo('Brokerage'),
      ),
      (
        '4. money from an investment',
        row({
          ...unfiled,
          'amount': '200.0000',
          'investment': {'assetId': 'a', 'name': 'Brokerage', 'moveId': 'm', 'kind': 'WITHDRAWAL'},
        }),
        null,
        l.moves_row_cameFrom('Brokerage'),
      ),
    ];

    for (final (name, t, signals, words) in rungs) {
      testWidgets('$name: "$words", and only that chip', (tester) async {
        await pumpRow(tester, t, signals);

        expect(find.text(words), findsOneWidget);
        expect(find.byType(StatusChip), findsOneWidget);
        // The row's one accessible name carries the chip's words too.
        expect(find.bySemanticsLabel(RegExp(RegExp.escape(words))), findsOneWidget);
      });
    }

    testWidgets('5. nothing applies: no chip, and the category leads the meta line', (
      tester,
    ) async {
      await pumpRow(tester, row());

      expect(find.byType(StatusChip), findsNothing);
      expect(find.text('Groceries · Everyday Checking'), findsOneWidget);
    });
  });

  group('a transfer', () {
    testWidgets('with both legs on the page is one row, moved, with no sign', (tester) async {
      await ledger(tester);

      expect(find.text(l.transactions_movedTo('Emergency Fund')), findsOneWidget);
      expect(find.text(l.transactions_transferOut), findsNothing);
      expect(find.text(l.transactions_transferIn), findsNothing);
      expect(
        find.text(
          '${l.transactions_transferPath('Everyday Checking', 'Emergency Fund')} · '
          '${l.transactions_betweenAccounts}',
        ),
        findsOneWidget,
      );
      expect(find.text(r'$500.00'), findsOneWidget);
      expect(find.text(l.transactions_moved), findsOneWidget);
    });

    testWidgets('filtered to one account, its leg shows alone, with its sign', (tester) async {
      final server = await ledger(tester);

      await filterAccount(tester, 'Everyday Checking •4417');

      expect(
        server.served,
        contains(
          'GET /api/transactions?page=0&size=50&accountId=acc-0001&from=2026-08-01&to=2026-08-31',
        ),
      );
      expect(find.text(l.transactions_movedTo('Emergency Fund')), findsNothing);
      expect(find.text(l.transactions_transferOut), findsOneWidget);
      // On the leg's row: the day's header carries the same figure as its total.
      expect(
        find.descendant(of: find.byType(LedgerRow), matching: find.text(r'−⁠$500.00')),
        findsOneWidget,
      );
      // The account is the filter, so the rows stop saying it.
      expect(find.textContaining('Everyday Checking ·'), findsNothing);
      expect(find.text(l.transactions_balanceOf('Everyday Checking •4417')), findsOneWidget);
    });
  });

  group('the detail sheet', () {
    testWidgets('an ordinary row: where it came from, then a row for each thing to do', (
      tester,
    ) async {
      final shape = PlanLinkShape(
        candidates: {
          greenfield: billQuestion(greenfield, [billCandidate(suggested: true)]),
        },
      );
      await ledger(tester, prepare: shape.on);

      await openRow(tester, 'Greenfield Market');

      expect(inDetail(find.text('Greenfield Market')), findsOneWidget);
      expect(inDetail(find.text(r'−⁠$92.15')), findsOneWidget);
      expect(inDetail(find.textContaining('Everyday Checking •4417')), findsOneWidget);
      // Typed by hand, still pending: Mark cleared is in that box.
      expect(inDetail(find.text(l.transactions_panel_byHand)), findsOneWidget);
      expect(inDetail(find.text(l.transactions_status_PENDING)), findsOneWidget);
      expect(inDetail(find.text(l.transactions_markCleared)), findsOneWidget);
      // What was it? offers Other…, the category picker.
      expect(inDetail(find.text(l.transactions_panel_whatWasIt)), findsOneWidget);
      expect(inDetail(find.text(l.transactions_panel_other)), findsOneWidget);
      expect(inDetail(find.text(l.transactions_panel_putInEnvelope)), findsOneWidget);
      expect(inDetail(find.text(l.transactions_panel_chooseEnvelope)), findsOneWidget);
      // Match names the server's suggestion, read from plan-candidates for this row.
      expect(inDetail(find.text(l.transactions_panel_match)), findsOneWidget);
      expect(inDetail(find.textContaining('Looks like Electricity')), findsOneWidget);
      expect(shape.asked, contains('GET /api/transactions/$greenfield/plan-candidates'));
      // The sheet is a lazy list: the foot is built once it is scrolled to.
      await revealIn(tester, inDetail(find.text(l.transactions_pair)));
      expect(inDetail(find.text(l.transactions_panel_extras)), findsOneWidget);
      expect(inDetail(find.text(l.transactions_pair)), findsOneWidget);
    });

    testWidgets('an ordinary row: Edit and Delete in its box, and Edit opens the edit form', (
      tester,
    ) async {
      await ledger(tester);

      await openRow(tester, 'Greenfield Market');

      expect(inDetail(find.widgetWithText(TextButton, l.common_edit)), findsOneWidget);
      expect(inDetail(find.widgetWithText(TextButton, l.common_delete)), findsOneWidget);
      await inSheet(tester, l.common_edit);
      expect(find.widgetWithText(AppBar, l.transactions_editTitle), findsOneWidget);
    });

    testWidgets("an ordinary row's Delete asks first, in the same words, then deletes the row", (
      tester,
    ) async {
      final deleted = <String>[];
      await ledger(
        tester,
        prepare: (s) => s.intercept = (method, uri, body) {
          if (method != 'DELETE') return null;
          deleted.add(uri.path);
          return (status: 204, body: null);
        },
      );

      await openRow(tester, 'Greenfield Market');
      await inSheet(tester, l.common_delete);

      expect(find.text(l.transactions_deleteHeading), findsOneWidget);
      expect(deleted, isEmpty);
      await tapVisible(tester, find.text(l.common_delete).last);

      expect(deleted, ['/api/transactions/$greenfield']);
    });

    testWidgets('What was it? opens the edit form, and Match opens What did this pay?', (
      tester,
    ) async {
      final shape = PlanLinkShape(
        candidates: {
          greenfield: billQuestion(greenfield, [billCandidate(suggested: true)]),
        },
      );
      await ledger(tester, prepare: shape.on);

      await openRow(tester, 'Greenfield Market');
      await inSheet(tester, l.transactions_panel_whatWasIt);
      expect(find.widgetWithText(AppBar, l.transactions_editTitle), findsOneWidget);
      await tester.tap(find.byTooltip(l.common_cancel));
      await settle(tester);

      await openRow(tester, 'Greenfield Market');
      await inSheet(tester, l.transactions_panel_match);
      expect(find.text(l.planLink_billTitle), findsOneWidget);
    });

    testWidgets('a transfer leg: its box says so and holds Edit, Split and Delete, nothing else', (
      tester,
    ) async {
      await ledger(tester);
      await filterAccount(tester, 'Everyday Checking •4417');

      await openRow(tester, l.transactions_transferOut);

      expect(inDetail(find.text(l.transactions_panel_transferBox)), findsOneWidget);
      expect(inDetail(find.text(l.common_edit)), findsOneWidget);
      expect(inDetail(find.text(l.transactions_split)), findsOneWidget);
      expect(inDetail(find.text(l.common_delete)), findsOneWidget);
      for (final row in [
        l.transactions_panel_whatWasIt,
        l.transactions_panel_putInEnvelope,
        l.transactions_panel_match,
        l.transactions_panel_extras,
        l.transactions_pair,
      ]) {
        expect(inDetail(find.text(row)), findsNothing, reason: row);
      }
    });

    testWidgets('the one transfer row opens on Moved to, its amount without a sign', (
      tester,
    ) async {
      await ledger(tester);

      await openRow(tester, l.transactions_movedTo('Emergency Fund'));

      expect(inDetail(find.text(l.transactions_movedTo('Emergency Fund'))), findsOneWidget);
      expect(inDetail(find.text(r'$500.00')), findsOneWidget);
      expect(inDetail(find.text(l.transactions_panel_transferBox)), findsOneWidget);
    });

    testWidgets('a balance correction: Edit (its note) and Delete in its box, nothing else', (
      tester,
    ) async {
      await ledger(tester, prepare: (s) => s.transform = withCorrection);

      await openRow(tester, l.transactions_balanceCorrection);

      expect(inDetail(find.text(l.transactions_balanceCorrectionHint)), findsOneWidget);
      expect(inDetail(find.text(l.common_edit)), findsOneWidget);
      expect(inDetail(find.text(l.common_delete)), findsOneWidget);
      expect(inDetail(find.text(l.transactions_panel_whatWasIt)), findsNothing);
      expect(inDetail(find.text(l.transactions_panel_match)), findsNothing);
      expect(inDetail(find.text(l.transactions_pair)), findsNothing);
    });

    testWidgets("a VIEWER's sheet has the same facts and not one button", (tester) async {
      final server = await ledger(tester, state: 'viewer', who: 'viewer');

      await openRow(tester, 'Greenfield Market');

      expect(find.byType(TransactionDetailSheet), findsOneWidget);
      expect(inDetail(find.text(l.transactions_panel_byHand)), findsOneWidget);
      expect(inDetail(find.text(l.transactions_panel_whatWasIt)), findsOneWidget);
      expect(inDetail(find.text(l.transactions_panel_extras)), findsOneWidget);
      expect(inDetail(find.byType(InkWell)), findsNothing);
      expect(inDetail(find.byType(ButtonStyleButton)), findsNothing);
      expect(inDetail(find.byIcon(Icons.chevron_right)), findsNothing);
      expect(server.served.where((s) => !s.startsWith('GET ')), isEmpty);
    });
  });

  group('a row from the bank, edited', () {
    Future<List<Object?>> editSynced(WidgetTester tester) async {
      final patches = <Object?>[];
      final saved =
          ((fixtureBody('demo', state: 'demo', path: month)! as JsonMap)['content']! as List).first;
      await ledger(
        tester,
        prepare: (s) => s
          ..transform = withSyncedRow
          ..intercept = (method, uri, body) {
            if (method != 'PATCH' || uri.path != '/api/transactions/$greenfield') return null;
            patches.add(body);
            return (status: 200, body: saved);
          },
      );
      await editRow(tester, 'Greenfield Market');
      return patches;
    }

    Finder amount() => find.widgetWithText(TextFormField, l.transactions_amount);

    testWidgets('locks the amount, date and account behind Change it anyway', (tester) async {
      await editSynced(tester);

      expect(find.text(l.transactions_edit_syncedNote), findsOneWidget);
      expect(find.byIcon(Icons.lock_outline), findsNWidgets(3));
      expect(find.text(l.transactions_edit_locked(l.transactions_amount, '92.15')), findsOneWidget);
      expect(
        find.text(l.transactions_edit_locked(l.transactions_date, 'Aug 20, 2026')),
        findsOneWidget,
      );
      expect(
        find.text(l.transactions_edit_locked(l.transactions_account, 'Everyday Checking •4417')),
        findsOneWidget,
      );
      expect(amount(), findsNothing);
      expect(find.byIcon(Icons.calendar_today_outlined), findsNothing);
      expect(find.text(l.transactions_directionOut), findsNothing);

      await tapInForm(tester, find.text(l.transactions_edit_changeAnyway));

      expect(find.text(l.transactions_edit_syncedNote), findsNothing);
      expect(amount(), findsOneWidget);
      expect(find.byIcon(Icons.calendar_today_outlined), findsOneWidget);
      expect(find.text(l.transactions_directionOut), findsOneWidget);
    });

    testWidgets('left locked, a save sends none of the three', (tester) async {
      final patches = await editSynced(tester);

      await tapInForm(tester, find.widgetWithText(TextFormField, l.transactions_note));
      await tester.enterText(find.widgetWithText(TextFormField, l.transactions_note), 'weekly');
      await tapInForm(tester, find.widgetWithText(FilledButton, l.common_save));

      expect(patches, [
        {'version': 0, 'note': 'weekly'},
      ]);
      expect(find.text(l.transactions_updated), findsOneWidget);
    });

    testWidgets('unlocked, a save sends the new amount and only that', (tester) async {
      final patches = await editSynced(tester);

      await tapInForm(tester, find.text(l.transactions_edit_changeAnyway));
      await tester.enterText(amount(), '95.00');
      await tapInForm(tester, find.widgetWithText(FilledButton, l.common_save));

      expect(patches, [
        {'version': 0, 'amount': '-95.00'},
      ]);
    });
  });

  group('Add spending', () {
    testWidgets('asks how much and where first, and folds the rest away', (tester) async {
      await ledger(tester, file: 'envelopes', state: 'put-in');

      await addSpending(tester);

      expect(find.widgetWithText(AppBar, l.transactions_addSpending), findsOneWidget);
      double top(Finder f) => tester.getTopLeft(f.first).dy;
      final order = [
        find.text(l.transactions_directionOut),
        find.widgetWithText(TextFormField, l.transactions_add_howMuch),
        find.widgetWithText(TextFormField, l.transactions_add_where),
        find.text(l.transactions_add_whichEnvelope),
        find.widgetWithText(DropdownButtonFormField<String>, l.transactions_add_paidWith),
        find.text(l.transactions_add_when),
        find.text('+ ${l.transactions_add_more}'),
      ];
      for (final f in order) {
        await revealIn(tester, f);
        expect(f, findsWidgets);
      }
      await tester.drag(find.byType(ListView).last, const Offset(0, 2000));
      await tester.pumpAndSettle();
      final tops = [for (final f in order) top(f)];
      for (var i = 1; i < tops.length; i++) {
        expect(tops[i], greaterThan(tops[i - 1]), reason: 'field $i comes after field ${i - 1}');
      }
      // The envelopes as chips with what each has left, then None.
      expect(find.widgetWithText(ChoiceChip, l.transactions_add_none), findsOneWidget);
      expect(
        find.descendant(of: find.byType(ChoiceChip), matching: find.textContaining(' left')),
        findsWidgets,
      );
      // Category, tags, note and status wait in the fold.
      expect(find.widgetWithText(TextFormField, l.transactions_note), findsNothing);
      expect(find.text(l.transactions_statusLabel), findsNothing);

      await openAddMore(tester);
      await revealIn(tester, find.widgetWithText(TextFormField, l.transactions_note));
      expect(find.widgetWithText(TextFormField, l.transactions_note), findsOneWidget);
    });

    testWidgets('money in asks From? and Into', (tester) async {
      await ledger(tester);
      await addSpending(tester);

      await tester.tap(find.text(l.transactions_directionIn));
      await settle(tester);

      expect(find.widgetWithText(TextFormField, l.transactions_add_from), findsOneWidget);
      expect(
        find.widgetWithText(DropdownButtonFormField<String>, l.transactions_add_into),
        findsOneWidget,
      );
    });
  });

  group('the screen', () {
    testWidgets('a household with an account and no rows yet: Nothing here yet, and the ways in', (
      tester,
    ) async {
      await ledger(tester, file: 'first-run', state: 'first-account');

      expect(find.text(l.transactions_emptyTitle), findsOneWidget);
      expect(find.text(l.transactions_emptyLede), findsOneWidget);
      expect(find.widgetWithText(FilledButton, l.transactions_addSpending), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, l.transactions_importFile), findsOneWidget);
      // No bank connections on this server: no Link a bank.
      expect(find.text(l.transactions_linkBank), findsNothing);
      // Nothing earlier to go back to.
      expect(find.textContaining("That's everything since"), findsNothing);
    });

    testWidgets('no accounts yet: says to add one first, and offers no Add spending', (
      tester,
    ) async {
      await ledger(tester, file: 'first-run', state: 'empty');

      expect(find.text(l.transactions_noAccountsBody), findsOneWidget);
      expect(find.text(l.transactions_addSpending), findsNothing);
      expect(find.text(l.transactions_emptyTitle), findsNothing);
    });

    testWidgets('a read that fails says so, and Try again reads again', (tester) async {
      final server = FixtureServer.load('demo', state: 'demo');
      await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
      server.offline = true;
      await openTab(tester, 'Transactions');

      expect(find.text(l.offline_noCopy), findsWidgets);
      expect(find.text('Greenfield Market'), findsNothing);

      server.offline = false;
      await tapVisible(tester, find.widgetWithText(OutlinedButton, l.common_retry).first);

      expect(find.text('Greenfield Market'), findsWidgets);
      expect(server.served, contains('GET $month'));
    });

    testWidgets('the mascot note counts the queue, and Show them stands in it', (tester) async {
      final server = await ledger(tester);

      expect(find.text(l.transactions_owl_titleOne), findsOneWidget);
      expect(find.text(l.transactions_owl_body), findsOneWidget);
      expect(server.served, contains('GET /api/transactions?page=0&size=50&uncategorised=true'));

      await tapVisible(tester, find.widgetWithText(OutlinedButton, l.transactions_owl_show));

      expect(
        tester
            .widget<FilterChip>(
              find.widgetWithText(FilterChip, l.transactions_filter_needsCategory('1')),
            )
            .selected,
        isTrue,
      );
      expect(find.text('Metro Power'), findsNothing);
      expect(find.text('Greenfield Market'), findsOneWidget);
      expect(find.text(l.transactions_owl_titleOne), findsNothing);
    });

    testWidgets('a VIEWER is not asked to file anything', (tester) async {
      await ledger(tester, state: 'viewer', who: 'viewer');

      expect(find.text(l.transactions_owl_titleOne), findsNothing);
      expect(find.text(l.transactions_owl_show), findsNothing);
    });

    testWidgets('the end line goes back a month, adding it to the one in view', (tester) async {
      final server = await ledger(tester);

      await revealIn(tester, find.text(l.transactions_showMonth('July')));
      expect(find.text(l.transactions_endSince('Aug 1, 2026')), findsOneWidget);
      expect(find.text('Fairview Lettings'), findsOneWidget);

      await tapVisible(tester, find.text(l.transactions_showMonth('July')));

      expect(
        server.served,
        contains('GET /api/transactions?page=0&size=50&from=2026-07-01&to=2026-08-31'),
      );
      await revealIn(tester, find.text(l.transactions_showMonth('June')));
      expect(find.text(l.transactions_endSince('Jul 1, 2026')), findsOneWidget);
      expect(find.text('Fairview Lettings'), findsNWidgets(2));
    });

    testWidgets('large text: the ledger and the detail sheet grow, and nothing overflows', (
      tester,
    ) async {
      await ledger(tester, textScale: 2);
      expect(tester.takeException(), isNull);
      await revealIn(tester, find.text('Metro Power'));
      expect(tester.takeException(), isNull);

      await openRow(tester, 'Greenfield Market');
      expect(inDetail(find.text(l.transactions_panel_byHand)), findsOneWidget);
      await revealIn(tester, inDetail(find.text(l.transactions_pair)));
      expect(tester.takeException(), isNull);
    });
  });
}
