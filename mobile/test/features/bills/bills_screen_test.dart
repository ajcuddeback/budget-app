import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/features/bills/data/bills_repository.dart';
import 'package:nightjar/features/bills/presentation/bills_month_widgets.dart';
import 'package:nightjar/shared/widgets/inbox.dart';

import '../../goldens/plans_golden_helpers.dart' show below;
import '../../support/bill_match_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/plan_link_shape.dart';
import '../bills_finders.dart';
import '../plans_harness.dart';

/// Bills & income through the widget tree, against `bills.generated.json`: the redesign's tab
/// (bills-and-income.md, *Redesign (A)*), what is shown, what is sent, and what is refused before
/// anything is sent. Each write starts in the state the fixture
/// chain recorded it from and must leave the server in the state that write produced.
void main() {
  /// [figure] in one of the figure tiles, not the same amount on a row or in What's left.
  Finder tile(String figure) =>
      find.descendant(of: find.byType(FigureTile), matching: find.text(figure));

  /// The Budget page; [paid] opens *Show all* under Paid first, for a test about the oldest one.
  Future<Plans> bills(
    WidgetTester tester, {
    String state = 'plans',
    String who = 'owner',
    bool paid = false,
    void Function(FixtureServer server)? prepare,
  }) => Plans.open(
    tester,
    file: 'bills',
    state: state,
    who: who,
    prepare: prepare,
    on: (p) async {
      await p.openBills();
      if (paid) await showAllPaid(tester);
    },
  );

  /// Chooses [item] from the open drop-down menu, which builds its items lazily.
  Future<void> pick(WidgetTester tester, String item) async {
    await revealIn(tester, find.text(item));
    await tester.tap(find.text(item).last);
    await settle(tester);
  }

  /// Answers "From when?" with 1 July 2026, the date the recorded edit was made from.
  Future<void> fromJuly(WidgetTester tester) async {
    final field = find.text('From when?');
    await tester.scrollUntilVisible(
      field,
      200,
      scrollable: find
          .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
          .last,
    );
    await tester.tap(field);
    await tester.pumpAndSettle();
    await tester.tap(find.byIcon(Icons.edit_outlined));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField).last, '07/01/2026');
    await tester.tap(find.text('OK'));
    await tester.pumpAndSettle();
  }

  /// Opens the [index]th *More* for [name] (a weekly bill has one per date).
  Future<void> openMore(WidgetTester tester, String name, {int index = 0}) =>
      tapVisible(tester, more(name).at(index));

  group('reading', () {
    testWidgets('the month comes from three reads, none naming a household', (tester) async {
      final p = await bills(tester, paid: true);

      expect(
        p.server.served,
        containsAll([
          'GET /api/bills?period=2026-08&includeInactive=true',
          'GET /api/income?period=2026-08&includeInactive=true',
          'GET /api/periods/2026-08/summary',
        ]),
      );
      expect(p.server.served.where((s) => s.contains('household')), isEmpty);
      expect(find.text('August 2026'), findsOneWidget);
      expect(find.text('Rent'), findsWidgets);
    });

    testWidgets('the month moves both ways, and reads that month', (tester) async {
      final p = await bills(tester);

      await tapVisible(tester, find.byTooltip('Next month'));
      expect(p.server.served, contains('GET /api/bills?period=2026-09&includeInactive=true'));
      expect(find.text('September 2026'), findsOneWidget);

      await tapVisible(tester, find.byTooltip('Previous month'));
      await tapVisible(tester, find.byTooltip('Previous month'));
      expect(p.server.served, contains('GET /api/periods/2026-07/summary'));
      expect(find.text('July 2026'), findsOneWidget);
    });
  });

  group('the tiles', () {
    testWidgets("are the server's figures, even where the rows would add up to others", (
      tester,
    ) async {
      // The rows still say $216.00 is due and $132.00 overdue; the tiles say what the server says.
      await bills(
        tester,
        prepare: (server) => server.transform = (path, body) {
          if (body is! Map<String, Object?>) return null;
          if (path == '/api/bills') {
            return {...body, 'total': '9999.0000', 'outstanding': '1.0000', 'overdue': '0.0000'};
          }
          if (path == '/api/income') return {...body, 'total': '12345.6700'};
          return null;
        },
      );

      expect(tile(r'$12,345.67'), findsOneWidget);
      expect(tile(r'$9,999.00'), findsOneWidget);
      expect(tile(r'$1.00'), findsOneWidget);
      // Overdue is left out at zero, whatever the rows say.
      expect(find.textContaining('overdue'), findsNothing);
      expect(find.text('Overdue'), findsWidgets, reason: 'the rows keep their own chips');
    });

    testWidgets('count paychecks received and occurrences paid, a skipped one in neither', (
      tester,
    ) async {
      await bills(tester);

      expect(tile(r'$3,802.40'), findsOneWidget);
      expect(find.text('0 of 3 paychecks received'), findsOneWidget);
      expect(tile(r'$2,072.30'), findsOneWidget);
      // Rent, Car payment, Phone and Gym's first week paid; five dates due; Gym's skipped week in
      // neither number.
      expect(find.text('4 of 9 paid'), findsOneWidget);
      expect(tile(r'$216.00'), findsOneWidget);
      expect(find.text(r'$132.00 overdue'), findsOneWidget);
    });
  });

  group('the sections', () {
    testWidgets('Still to pay lists overdue first, then by date', (tester) async {
      await bills(tester);

      final order = [
        for (final element in find.byType(FilledButton).evaluate())
          if (find
              .descendant(of: find.byWidget(element.widget), matching: find.text('Mark paid'))
              .evaluate()
              .isNotEmpty)
            (
              y: (element.renderObject! as RenderBox).localToGlobal(Offset.zero).dy,
              name:
                  (tester
                              .widget<Text>(
                                find.descendant(
                                  of: find.byWidget(element.widget),
                                  matching: find.byType(Text),
                                ),
                              )
                              .semanticsLabel ??
                          '')
                      .replaceFirst('Mark paid ', ''),
            ),
      ]..sort((a, b) => a.y.compareTo(b.y));

      // Gym's 17th and Electricity's 18th are late; then Gym's 24th, Internet's 25th, Gym's 31st.
      // The irregular window cleaner comes last, with no date, and is not one of the five (#210).
      expect(order.map((row) => row.name), [
        'Gym',
        'Electricity',
        'Gym',
        'Internet',
        'Gym',
        'Window cleaner',
      ]);
      expect(find.text('5 bills'), findsOneWidget);
      expect(find.text('No set date · Not counted until paid'), findsOneWidget);
      expect(find.text('3 days late'), findsOneWidget);
      expect(find.text('2 days late'), findsOneWidget);
      expect(find.text('Every Monday · Aug 24'), findsOneWidget);
      expect(find.text('Every month · Aug 25'), findsOneWidget);
    });

    testWidgets('a bill question about a bill still to pay sits under it; Mark paid sends it', (
      tester,
    ) async {
      Map<String, Object?> ask(String id, String billId, String name, String dueDate) => {
        'id': id,
        'reason': 'OUT_OF_RANGE',
        'transactionId': 't-$id',
        'date': '2026-08-16',
        'amount': '131.2000',
        'payeeName': 'CITY POWER',
        'accountName': 'Everyday Checking',
        'choices': [
          {
            'billId': billId,
            'billName': name,
            'dueDate': dueDate,
            'low': '90.0000',
            'high': '120.0000',
            'amountVaries': true,
          },
        ],
      };
      final shape = MatchShape({
        'marked': <Object?>[],
        'asks': [
          ask('q-due', 'bil-0003', 'Electricity', '2026-08-18'),
          // Phone's date is already paid: that question stays on Needs you alone.
          ask('q-paid', 'bil-0002', 'Phone', '2026-08-12'),
        ],
        'asksTotal': 2,
        'currency': 'USD',
      });
      await bills(tester, prepare: (server) => server.intercept = shape.call);

      await revealIn(tester, find.text(r'Electricity: $131.20 on Aug 16, 2026'));
      expect(find.text(r'Usually $90.00–$120.00. Is it this bill?'), findsOneWidget);
      expect(find.textContaining('Phone: '), findsNothing);
      // Under Still to pay's rows, above Paid.
      expect(
        tester.getTopLeft(find.text(r'Electricity: $131.20 on Aug 16, 2026')).dy,
        lessThan(tester.getTopLeft(find.text('Paid').first).dy),
      );
      final yes = find.descendant(
        of: find.ancestor(
          of: find.text(r'Electricity: $131.20 on Aug 16, 2026'),
          matching: find.byType(InboxItem),
        ),
        matching: find.text('Mark paid'),
      );
      await tapVisible(tester, yes);

      expect(shape.writes.single.$1, 'POST /api/bill-matches/q-due/mark-paid');
      expect(shape.writes.single.$2, {'billId': 'bil-0003', 'dueDate': '2026-08-18'});
      expect(find.text(r'Electricity: $131.20 on Aug 16, 2026'), findsNothing);
    });

    testWidgets('Paid shows the latest three, and Show all the rest', (tester) async {
      await bills(tester);

      // Phone on the 12th, Car payment on the 5th, Gym on the 3rd; Rent on the 1st waits.
      expect(find.text('You recorded this · Aug 12'), findsOneWidget);
      expect(find.text('You recorded this · Aug 3'), findsOneWidget);
      expect(find.text('You recorded this · Aug 1'), findsNothing);

      await tapVisible(tester, find.text('Show all 4'));
      expect(find.text('You recorded this · Aug 1'), findsOneWidget);

      await tapVisible(tester, find.text('Show fewer'));
      expect(find.text('You recorded this · Aug 1'), findsNothing);
    });

    testWidgets(
      'a bank match says so, a card payment keeps its words, and the rest were recorded',
      (tester) async {
        await bills(
          tester,
          paid: true,
          prepare: (server) => server.transform = (path, body) {
            if (path != '/api/bills' || body is! Map<String, Object?>) return null;
            for (final bill in (body['content']! as List<Object?>).cast<Map<String, Object?>>()) {
              final first = (bill['occurrences']! as List<Object?>).firstOrNull;
              if (first is! Map<String, Object?>) continue;
              if (bill['name'] == 'Phone') {
                first
                  ..['statusSource'] = 'AUTO_MATCHED'
                  ..['paidFromAccountName'] = 'Everyday Checking';
              }
              if (bill['name'] == 'Car payment') {
                first
                  ..['statusSource'] = 'AUTO_MATCHED'
                  ..['paidByCardPayment'] = {'transferGroupId': 'tg-1', 'date': '2026-08-05'};
              }
            }
            return body;
          },
        );

        expect(find.text('Matched from your bank · Aug 12 · Everyday Checking'), findsOneWidget);
        expect(find.text('Paid by a card payment · Aug 5, 2026'), findsOneWidget);
        expect(find.textContaining('Matched from your bank · Aug 5'), findsNothing);
        expect(find.text('You recorded this · Aug 1'), findsOneWidget);
      },
    );

    testWidgets('a skipped date is listed under Not due, struck through and said not to count', (
      tester,
    ) async {
      await bills(tester);

      await revealIn(tester, find.text('Not due this month'));
      expect(find.text('Skipped'), findsOneWidget);
      expect(find.text('not counted this month'), findsOneWidget);
      // A yearly bill with nothing in August. The irregular one is with the bills to pay (#210).
      expect(find.text('Car insurance'), findsOneWidget);
    });

    testWidgets('Coming in lists each paycheck by date, with Mark received on each one due', (
      tester,
    ) async {
      await bills(tester);

      await revealIn(tester, find.text('Expected Aug 28 · Everyday Checking'));
      expect(find.text('Expected Aug 7'), findsOneWidget);
      expect(find.text('Expected Aug 14 · Everyday Checking'), findsOneWidget);
      expect(find.widgetWithText(FilledButton, 'Mark received'), findsNWidgets(3));
      // The retired source is folded away until asked for.
      expect(find.text('Freelance'), findsNothing);
      await tapVisible(tester, find.text('Retired income sources'));
      expect(find.text('Freelance'), findsOneWidget);
    });

    testWidgets('a section that cannot be read says so with its own Try again; the rest stays', (
      tester,
    ) async {
      var failing = true;
      final p = await bills(
        tester,
        prepare: (server) => server.intercept = (method, uri, body) =>
            failing && method == 'GET' && uri.path == '/api/income'
            ? (status: 500, body: <String, Object?>{'status': 500, 'code': 'internal-error'})
            : null,
      );

      expect(find.text('Try again'), findsOneWidget);
      expect(find.text('4 of 9 paid'), findsOneWidget, reason: 'the bills still read');
      expect(find.textContaining('paychecks received'), findsNothing);
      expect(find.text("What's left this month"), findsOneWidget, reason: 'and the month summary');
      expect(find.widgetWithText(FilledButton, 'Mark received'), findsNothing);

      failing = false;
      await tapVisible(tester, find.text('Try again'));

      expect(find.text('Try again'), findsNothing);
      expect(find.text('0 of 3 paychecks received'), findsOneWidget);
      expect(p.server.served.where((s) => s.startsWith('GET /api/income')).length, greaterThan(1));
    });

    testWidgets('a month with nothing planned says so, with the two ways to start', (tester) async {
      await bills(tester, state: 'empty');

      expect(find.text('Nothing planned for August 2026 yet.'), findsOneWidget);
      expect(find.widgetWithText(FilledButton, 'Add a bill'), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, 'Add a paycheck'), findsOneWidget);
      // The tiles stay, the sections give way to the one line.
      expect(find.text('Mark paid', skipOffstage: false), findsNothing);
      expect(find.text('Not due this month', skipOffstage: false), findsNothing);
    });
  });

  group('a VIEWER', () {
    testWidgets('sees every figure and no write control', (tester) async {
      final p = await bills(tester, state: 'viewer', who: 'viewer');

      expect(find.text('Electricity', skipOffstage: false), findsWidgets);
      expect(find.text('4 of 9 paid'), findsOneWidget);
      for (final control in [
        'Add a bill',
        'Add',
        'Mark paid',
        'Mark received',
        'Restore',
        'Delete',
      ]) {
        expect(find.text(control, skipOffstage: false), findsNothing, reason: control);
      }
      expect(find.byType(FilledButton), findsNothing);

      // More still opens, and reads: the facts and the amount history, nothing that writes.
      await openMore(tester, 'Internet');
      expect(find.text('Amount history'), findsOneWidget);
      expect(find.text('COMCAST XFINITY'), findsOneWidget);
      for (final control in ['Skip', 'Edit', 'Retire', 'Delete', 'Unmap', 'Mark as due']) {
        expect(find.text(control), findsNothing, reason: control);
      }
      expect(p.writes, isEmpty);
    });

    testWidgets("a write, if one is ever sent, is the API's translated 403", (tester) async {
      final p = await bills(tester, state: 'viewer', who: 'viewer');

      final error = await p.forced(
        (c) => c.read(billsWriterProvider).record('bil-0003', CalendarDate.parse('2026-08-18'), {
          'status': 'PAID',
          'today': '2026-08-20',
        }),
      );

      expect(error?.status, 403);
      expect(readOnlyText(error!), 'Your role in this household is read-only.');
    });
  });

  group('occurrences', () {
    testWidgets(
      "Mark paid records from an account, with the phone's date, and the month re-reads",
      (tester) async {
        // The recordings predate the account and the flag (#115): the PUT is answered by hand.
        final shape = PlanLinkShape(answerPuts: true);
        final p = await bills(tester, prepare: shape.on);
        final reads = p.server.served.where((s) => s.startsWith('GET /api/bills?')).length;

        await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
        await tapVisible(tester, find.byType(DropdownButtonFormField<String>).first);
        await tester.tap(find.textContaining('Everyday Checking').last);
        await settle(tester);
        await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

        expect(shape.putRequests, ['PUT /api/bills/bil-0003/occurrences/2026-08-18']);
        expect(shape.puts.single, {
          'status': 'PAID',
          'today': '2026-08-20',
          'paidFromAccountId': 'acc-0001',
          'requireTransaction': true,
        });
        expect(find.text('Marked paid.'), findsOneWidget);
        expect(
          p.server.served.where((s) => s.startsWith('GET /api/bills?')).length,
          greaterThan(reads),
        );
      },
    );

    testWidgets('a different amount sends the figure, the date, the account and the flag', (
      tester,
    ) async {
      final shape = PlanLinkShape(answerPuts: true);
      final p = await bills(tester, state: 'paid', prepare: shape.on);

      // Gym's first More is its 17th, the late date at the top of Still to pay.
      await openMore(tester, 'Gym');
      await p.tap('Paid a different amount…');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount paid'), '14.50');
      await tapVisible(tester, find.byType(DropdownButtonFormField<String>).first);
      await tester.tap(find.textContaining('Everyday Checking').last);
      await settle(tester);
      await p.tap('Save');

      expect(shape.putRequests, ['PUT /api/bills/bil-0005/occurrences/2026-08-17']);
      expect(shape.puts.single, {
        'status': 'PAID',
        'actualAmount': '14.50',
        'paidDate': '2026-08-20',
        'paidFromAccountId': 'acc-0001',
        'requireTransaction': true,
      });
    });

    testWidgets('Skip, then Mark as due, each one tap behind More', (tester) async {
      final p = await bills(tester, state: 'paid-other', paid: true);

      await openMore(tester, 'Internet');
      await p.tap('Skip');
      expect(p.server.state, 'skipped');
      expect(find.text('Skipped for this month.'), findsOneWidget);

      await showAllPaid(tester);
      await openMore(tester, 'Rent');
      await p.tap('Mark as due');
      expect(p.server.state, 'marked-due');
      expect(find.text('Marked as due.'), findsOneWidget);
    });

    testWidgets('Forget asks first, then deletes the record', (tester) async {
      final p = await bills(tester, state: 'marked-due', paid: true);

      await openMore(tester, 'Phone');
      await p.tap('Forget');
      expect(find.text('Forget what was recorded?'), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Forget'));

      expect(p.writes, ['DELETE /api/bills/bil-0002/occurrences/2026-08-12']);
      expect(p.server.state, 'forgotten');
    });

    testWidgets('Forget on a bill that pays a debt says the debt payment goes too', (tester) async {
      final p = await bills(
        tester,
        state: 'marked-due',
        paid: true,
        prepare: (server) => server.transform = (path, body) {
          if (path != '/api/bills' || body is! Map<String, Object?>) return null;
          return {
            ...body,
            'content': [
              for (final bill in body['content']! as List<Object?>)
                {...bill! as Map<String, Object?>, 'debtId': 'deb-1', 'debtName': 'Car loan'},
            ],
          };
        },
      );

      await openMore(tester, 'Phone');
      await p.tap('Forget');

      expect(
        find.textContaining('Any debt payment recorded with it on Car loan is removed too.'),
        findsOneWidget,
      );
    });

    testWidgets('an irregular bill records a payment on the day it was paid, from an account', (
      tester,
    ) async {
      final shape = PlanLinkShape(answerPuts: true);
      final p = await bills(tester, state: 'forgotten', prepare: shape.on);
      // No date to fall on, so Mark paid asks for one: the row's one action, with the bills to pay.
      await revealIn(tester, find.text('No set date · Not counted until paid'));
      await tapVisible(
        tester,
        find.descendant(
          of: find.byKey(const ValueKey('no-date-bil-0008')),
          matching: find.text('Mark paid'),
        ),
      );
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount paid'), '25');
      await tapVisible(tester, find.byType(DropdownButtonFormField<String>).first);
      await tester.tap(find.textContaining('Everyday Checking').last);
      await settle(tester);
      await p.tap('Save');

      expect(shape.putRequests, ['PUT /api/bills/bil-0008/occurrences/2026-08-20']);
      expect(shape.puts.single['paidFromAccountId'], 'acc-0001');
      expect(shape.puts.single['requireTransaction'], isTrue);
    });
  });

  group('bills', () {
    testWidgets('adding a monthly bill sends its day and nothing else', (tester) async {
      final p = await bills(tester, state: 'recorded');

      await p.tap('Add a bill');
      await tester.enterText(find.widgetWithText(TextFormField, 'Name'), 'Water');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '38.50');
      await tapVisible(tester, find.text('Day of the month'));
      await pick(tester, '22');
      await p.tap('Save');

      expect(p.writes, ['POST /api/bills']);
      expect(p.server.state, 'bill-added');
      expect(find.text('Bill added.'), findsOneWidget);
    });

    testWidgets('an edit sends only the amount, with the version', (tester) async {
      final p = await bills(tester, state: 'bill-added');

      await openMore(tester, 'Phone');
      await p.tap('Edit');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '48');
      await fromJuly(tester);
      await p.tap('Save');

      expect(p.writes, ['PATCH /api/bills/bil-0002']);
      expect(p.server.state, 'bill-edited');
      expect(find.text('Bill saved.'), findsOneWidget);
    });

    testWidgets('an edit somebody beat is a 409, said plainly, and the month re-reads', (
      tester,
    ) async {
      // The recording of this refusal predates the dated edit, so the same 409 is served by hand.
      final p = await bills(
        tester,
        paid: true,
        prepare: (s) =>
            s.intercept = (method, uri, body) =>
                method == 'PATCH' ? (status: 409, body: {'code': 'stale-version'}) : null,
      );
      final reads = p.server.served.where((s) => s.startsWith('GET /api/bills?')).length;

      await openMore(tester, 'Phone');
      await p.tap('Edit');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '48');
      await fromJuly(tester);
      await p.tap('Save');

      expect(
        find.textContaining('Somebody else changed this', skipOffstage: false),
        findsOneWidget,
      );
      expect(p.server.state, 'plans');
      expect(
        p.server.served.where((s) => s.startsWith('GET /api/bills?')).length,
        greaterThan(reads),
      );
    });

    testWidgets('retiring asks first; restoring and deleting follow', (tester) async {
      final p = await bills(tester, state: 'bill-edited');

      await openMore(tester, 'Gym');
      await p.tap('Retire');
      expect(find.text('Retire Gym?'), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Retire'));
      expect(p.server.state, 'bill-retired');

      await tapVisible(tester, below(tester, find.text('Restore'), 'Streaming'));
      expect(p.server.state, 'bill-restored');

      await openMore(tester, 'Car insurance');
      await p.tap('Delete');
      expect(find.text('Delete Car insurance?'), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Delete').last);
      expect(p.server.state, 'bill-deleted');
      expect(p.writes, [
        'PATCH /api/bills/bil-0005',
        'PATCH /api/bills/bil-0009',
        'DELETE /api/bills/bil-0007',
      ]);
    });

    testWidgets("unmapping removes the charge rule, not the bill's history", (tester) async {
      final p = await bills(tester, state: 'income-deleted', paid: true);

      // Internet's mapping is one of its facts, in its More.
      await openMore(tester, 'Internet');
      await tapVisible(tester, find.text('Unmap').first);

      expect(p.writes, ['DELETE /api/charge-rules/rul-0001']);
      expect(p.server.state, 'unmapped');
    });
  });

  group('More', () {
    testWidgets("holds the bill's facts and every correction, and sends nothing by opening", (
      tester,
    ) async {
      final p = await bills(tester);

      await openMore(tester, 'Electricity');

      expect(find.text('Electricity · Aug 18, 2026'), findsOneWidget);
      expect(find.text('Every month on day 18'), findsOneWidget);
      for (final choice in [
        'Paid a different amount…',
        'Paid from another account…',
        'Skip',
        'Edit',
        'Retire',
        'Delete',
      ]) {
        // The sheet's list builds as it scrolls; the page behind has a Delete of its own.
        final tile = find.widgetWithText(ListTile, choice);
        await revealIn(tester, tile);
        expect(tile, findsOneWidget, reason: choice);
      }
      // Nothing recorded on a projection, so nothing to forget or mark due.
      expect(find.text('Forget'), findsNothing);
      expect(find.text('Mark as due'), findsNothing);
      expect(p.writes, isEmpty);
    });

    testWidgets("a paycheck's More says what the source is, Expected this month among it", (
      tester,
    ) async {
      final p = await bills(tester);

      await openMore(tester, 'Salary');

      expect(find.text('Salary · Aug 14, 2026'), findsOneWidget);
      expect(find.text(r'Expected this month $3,700.00'), findsOneWidget);
      expect(find.text('2 arrivals this month'), findsOneWidget);
      // From a paycheck, Edit is the whole source, and says so.
      expect(find.text('Edit the whole schedule'), findsOneWidget);
      expect(find.text('Change the planned amount'), findsOneWidget);
      expect(find.text('Undo'), findsNothing, reason: 'nothing received yet');
      expect(p.writes, isEmpty);
    });

    testWidgets('reads to a screen reader as More for the row it belongs to', (tester) async {
      final semantics = tester.ensureSemantics();
      await bills(tester);

      await revealIn(tester, more('Internet'));
      expect(
        tester.getSemantics(more('Internet')),
        isSemantics(isButton: true, hasTapAction: true, label: 'More for Internet'),
      );
      expect(
        tester.getSemantics(below(tester, find.text('Mark paid'), 'Internet')),
        isSemantics(isButton: true, label: 'Mark paid Internet'),
      );
      semantics.dispose();
    });

    testWidgets('Mark paid and Mark received stay on the row and open their own sheets', (
      tester,
    ) async {
      final p = await bills(tester);

      await tapVisible(
        tester,
        below(tester, find.widgetWithText(FilledButton, 'Mark received'), 'Salary'),
      );
      expect(find.text('Amount that arrived'), findsOneWidget);
      await closeSheet(tester);

      await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
      // With no account to record from it asks how, and sends nothing yet (#115).
      expect(find.text('How was Electricity paid?'), findsOneWidget);
      expect(p.writes, isEmpty);
    });
  });

  group('income', () {
    testWidgets('add, edit, retire, restore and delete', (tester) async {
      final p = await bills(tester, state: 'bill-deleted');

      await p.press('Add');
      await tester.enterText(find.widgetWithText(TextFormField, 'Name'), 'Tutoring');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount each time'), '60');
      await tapVisible(tester, find.text('Every month').last);
      await tapVisible(tester, find.text('Every week').last);
      await tapVisible(tester, find.text('Day of the week'));
      await pick(tester, 'Saturday');
      await p.tap('Save');
      expect(p.server.state, 'income-added');
      expect(find.text('Income source added.'), findsOneWidget);

      await openMore(tester, 'Tutoring');
      await p.tap('Edit the whole schedule');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount each time'), '65');
      await tester.pumpAndSettle();
      expect(find.text('From the next paycheck'), findsOneWidget);
      await p.tap('Save');
      expect(p.server.state, 'income-edited');

      // A pay change asks from when, and the next paycheck is the default.
      expect(find.text('From the next paycheck'), findsNothing);

      await openMore(tester, 'Child benefit');
      await p.tap('Retire');
      // Retiring asks for the last day it counts: here, the 1st, before its paycheck on the 7th.
      await tapVisible(tester, find.text('Last day it counts'));
      await tester.tap(find.text('1').last);
      await tester.tap(find.text('OK'));
      await tester.pumpAndSettle();
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Retire'));
      expect(p.server.state, 'income-retired');

      // Retired sources are folded away until asked for.
      await tapVisible(tester, find.text('Retired income sources'));
      await tapVisible(tester, below(tester, find.text('Restore'), 'Freelance'));
      expect(p.server.state, 'income-restored');

      await openMore(tester, 'Tutoring');
      await p.tap('Delete');
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Delete').last);
      expect(p.server.state, 'income-deleted');
      expect(p.writes, [
        'POST /api/income',
        'PATCH /api/income/inc-0004',
        'PATCH /api/income/inc-0002',
        'PATCH /api/income/inc-0003',
        'DELETE /api/income/inc-0004',
      ]);
    });
  });

  group('paychecks', () {
    /// The recordings predate `recordDeposit` (#87), so a PUT that carries it is answered by hand:
    /// the test reads what was sent, and the server moves on as the recorded one did.
    List<Object?> answerReceives(Plans p) {
      final sent = <Object?>[];
      p.server.intercept = (method, uri, body) {
        if (method != 'PUT' || !uri.path.contains('/paychecks/')) return null;
        sent.add(body);
        p.server.state = 'paycheck-received';
        return (status: 200, body: <String, Object?>{});
      };
      return sent;
    }

    /// Salary's first paycheck, already received: [recorded] says whether that wrote its deposit,
    /// and [linked] that it is tied to a transaction.
    void received(FixtureServer server, {required bool recorded, bool linked = true}) {
      server.transform = (path, body) {
        if (!path.startsWith('/api/income') || body is! Map<String, Object?>) return null;
        final content = body['content'];
        if (content is! List<Object?>) return null;
        for (final source in content.whereType<Map<String, Object?>>()) {
          if (source['id'] != 'inc-0001') continue;
          ((source['paychecks']! as List<Object?>).first! as Map<String, Object?>)
            ..['received'] = true
            ..['receivedAmount'] = '1850.0000'
            ..['transactionId'] = linked ? 'txn-1' : null
            ..['recordedTransaction'] = recorded;
        }
        return body;
      };
    }

    Future<void> openSalary(WidgetTester tester) => tapVisible(
      tester,
      below(tester, find.widgetWithText(FilledButton, 'Mark received'), 'Salary'),
    );

    testWidgets(
      'each paycheck is a row; Mark received asks what arrived, Undo puts the plan back',
      (tester) async {
        final p = await bills(tester, state: 'unmapped');
        final sent = answerReceives(p);

        // The salary lands on the 14th and the 28th: a row each, both expected.
        expect(find.text('Expected Aug 14 · Everyday Checking'), findsOneWidget);
        expect(find.text('Expected Aug 28 · Everyday Checking'), findsOneWidget);
        await openSalary(tester);
        expect(find.text('Amount that arrived'), findsOneWidget);
        await tester.enterText(
          find.widgetWithText(TextFormField, 'Amount that arrived'),
          '1812.40',
        );
        await tapVisible(tester, find.widgetWithText(FilledButton, 'Mark received').last);
        expect(p.server.state, 'paycheck-received');
        expect(find.text('Paycheck marked received.'), findsOneWidget);
        expect(sent, [
          {'receivedAmount': '1812.40', 'recordDeposit': true, 'requireDeposit': true},
        ]);

        // Undo is in the paycheck's More.
        await openMore(tester, 'Salary');
        await p.tap('Undo');
        expect(p.server.state, 'paycheck-undone');
        expect(p.writes, [
          'PUT /api/income/inc-0001/paychecks/2026-08-14',
          'DELETE /api/income/inc-0001/paychecks/2026-08-14',
        ]);
      },
    );

    testWidgets('a source with an account says where the deposit goes, and records it', (
      tester,
    ) async {
      final p = await bills(tester, state: 'unmapped');
      final sent = answerReceives(p);

      await openSalary(tester);
      expect(find.text('The deposit is recorded in Everyday Checking.'), findsOneWidget);
      // There is no box to untick: marking received always records or links a deposit (#115).
      expect(find.byType(CheckboxListTile), findsNothing);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Mark received').last);

      expect(sent, [
        {'receivedAmount': '1850', 'recordDeposit': true, 'requireDeposit': true},
      ]);
    });

    testWidgets('a source with no account can only use a deposit already recorded', (tester) async {
      final p = await bills(tester, state: 'unmapped');
      final sent = answerReceives(p);

      await tapVisible(
        tester,
        below(tester, find.widgetWithText(FilledButton, 'Mark received'), 'Freelance'),
      );
      expect(find.text('Use a deposit already recorded'), findsOneWidget);
      expect(find.byType(CheckboxListTile), findsNothing);
      // Received stays, off.
      expect(
        tester.widget<FilledButton>(find.widgetWithText(FilledButton, 'Mark received')).onPressed,
        isNull,
      );
      expect(sent, isEmpty);
    });

    testWidgets('a received row says when, and its More says "In {account}"', (tester) async {
      await bills(tester, state: 'unmapped', prepare: (s) => received(s, recorded: true));

      expect(find.text('Received Aug 14'), findsOneWidget);
      await openMore(tester, 'Salary');
      expect(find.text('In Everyday Checking'), findsOneWidget);
    });

    testWidgets('a received row that only links a transaction says nothing of an account', (
      tester,
    ) async {
      await bills(tester, state: 'unmapped', prepare: (s) => received(s, recorded: false));

      await openMore(tester, 'Salary');
      expect(find.text('In Everyday Checking'), findsNothing);
      expect(find.text('Everyday Checking'), findsOneWidget);
    });

    testWidgets('a paycheck with no deposit recorded shows no "In" note', (tester) async {
      await bills(tester, state: 'unmapped');

      expect(find.textContaining('In Everyday'), findsNothing);
    });

    /// Salary's first paycheck (Aug 14) plans its own figure, $2,100, while the source's usual
    /// amount is $1,850: what a dated change of pay leaves (ADR-0044). [receivedAmount] marks it
    /// received, its deposit recorded by the receipt.
    /// [linked] ties it to a deposit it did not record instead; [noAccount] takes the source's
    /// account away.
    void ownPlan(
      FixtureServer server, {
      String? receivedAmount,
      bool linked = false,
      bool noAccount = false,
    }) {
      server.transform = (path, body) {
        if (!path.startsWith('/api/income') || body is! Map<String, Object?>) return null;
        final content = body['content'];
        if (content is! List<Object?>) return null;
        for (final source in content.whereType<Map<String, Object?>>()) {
          if (source['id'] != 'inc-0001') continue;
          if (noAccount) {
            source
              ..['accountId'] = null
              ..['accountName'] = null;
          }
          final first = (source['paychecks']! as List<Object?>).first! as Map<String, Object?>;
          first['plannedAmount'] = '2100.0000';
          if (receivedAmount != null) {
            first
              ..['received'] = true
              ..['receivedAmount'] = receivedAmount
              ..['transactionId'] = 'txn-1'
              ..['recordedTransaction'] = !linked;
          }
        }
        return body;
      };
    }

    /// Answers the source's PATCH by hand and keeps what was sent.
    List<Object?> answerPatches(Plans p) {
      final sent = <Object?>[];
      p.server.intercept = (method, uri, body) {
        if (method != 'PATCH' || uri.path != '/api/income/inc-0001') return null;
        sent.add(body);
        return (status: 200, body: <String, Object?>{});
      };
      return sent;
    }

    String field(WidgetTester tester, String label) =>
        tester.widget<TextFormField>(find.widgetWithText(TextFormField, label)).controller!.text;

    testWidgets("a paycheck's More shows that date's planned amount, and changes it from there", (
      tester,
    ) async {
      final p = await bills(tester, state: 'unmapped', prepare: ownPlan);
      final sent = answerPatches(p);

      await openMore(tester, 'Salary');
      expect(find.text('Salary · Aug 14, 2026'), findsOneWidget);
      expect(find.text(r'Planned $2,100.00'), findsOneWidget);
      // The source's own amount is still a fact, and Edit says it is the whole source.
      expect(find.text(r'Each time $1,850.00'), findsOneWidget);
      expect(find.text('Edit the whole schedule'), findsOneWidget);
      expect(find.text('Change the amount received'), findsNothing, reason: 'not received yet');

      await p.tap('Change the planned amount');
      expect(find.text('Salary on Aug 14, 2026'), findsOneWidget);
      // Opens on the date's figure, not the source's $1,850 (the 0.9.0 regression).
      expect(field(tester, 'Planned for this paycheck'), '2100');
      expect(
        find.text(
          'This and later paychecks plan this. Any later pay change is replaced. No money moves.',
        ),
        findsOneWidget,
      );
      await tester.enterText(
        find.widgetWithText(TextFormField, 'Planned for this paycheck'),
        '2150',
      );
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

      expect(find.text('Planned amount saved.'), findsOneWidget);
      expect(sent, hasLength(1));
      final body = sent.single! as Map<String, Object?>;
      expect(body['version'], isA<int>());
      // No payKind: the amount alone, so the server's guard keeps later hourly pay from being
      // turned fixed (income-pay-kind-required).
      expect({...body}..remove('version'), {'amount': '2150', 'effectiveFrom': '2026-08-14'});
    });

    testWidgets('an unchanged planned amount sends nothing', (tester) async {
      final p = await bills(tester, state: 'unmapped', prepare: ownPlan);
      final sent = answerPatches(p);

      await openMore(tester, 'Salary');
      await p.tap('Change the planned amount');
      // 2100.00 is the same figure as the 2100.0000 planned: no change of pay is written.
      await tester.enterText(
        find.widgetWithText(TextFormField, 'Planned for this paycheck'),
        '2100.00',
      );
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

      expect(sent, isEmpty);
      expect(p.writes, isEmpty);
    });

    testWidgets('a received paycheck changes what arrived, opened on what was recorded', (
      tester,
    ) async {
      final p = await bills(
        tester,
        state: 'unmapped',
        prepare: (s) => ownPlan(s, receivedAmount: '2099.9800'),
      );
      final sent = answerReceives(p);

      await openMore(tester, 'Salary');
      // The row's note says the plan too, as a received figure that differs does.
      expect(find.text(r'Planned $2,100.00'), findsNWidgets(2));
      expect(find.text(r'Received $2,099.98'), findsOneWidget);
      expect(find.text('Change the planned amount'), findsNothing, reason: 'what arrived counts');
      await p.tap('Change the amount received');

      expect(field(tester, 'Amount that arrived'), '2099.98');
      expect(
        find.text('Prefilled with what you recorded. Enter what really landed, in USD.'),
        findsOneWidget,
      );
      // Its deposit is the one this receipt recorded: no other is offered beside it, and it is
      // not said to go to the source's account, which may have changed since.
      expect(find.text('Use a deposit already recorded'), findsNothing);
      expect(find.text('The deposit is recorded in Everyday Checking.'), findsNothing);
      expect(
        find.text('The deposit stays in its account. Its amount changes to match.'),
        findsOneWidget,
      );
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount that arrived'), '2101.50');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Mark received').last);

      // The amount alone: the server amends the deposit in its own account. recordDeposit would
      // re-record it in the source's current one (IncomeDepositIT asserts both balances).
      expect(sent, [
        {'receivedAmount': '2101.50', 'requireDeposit': true},
      ]);
      expect(p.writes, ['PUT /api/income/inc-0001/paychecks/2026-08-14']);
    });

    testWidgets('a recorded deposit can be corrected when the source has no account now', (
      tester,
    ) async {
      final p = await bills(
        tester,
        state: 'unmapped',
        prepare: (s) => ownPlan(s, receivedAmount: '2099.9800', noAccount: true),
      );
      final sent = answerReceives(p);

      await openMore(tester, 'Salary');
      await p.tap('Change the amount received');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount that arrived'), '2101.50');
      final button = find.widgetWithText(FilledButton, 'Mark received').last;
      expect(tester.widget<FilledButton>(button).onPressed, isNotNull);
      await tapVisible(tester, button);

      expect(sent, [
        {'receivedAmount': '2101.50', 'requireDeposit': true},
      ]);
    });

    testWidgets('a linked deposit goes back with the amount, so the link stays', (tester) async {
      final p = await bills(
        tester,
        state: 'unmapped',
        prepare: (s) => ownPlan(s, receivedAmount: '2099.9800', linked: true),
      );
      final sent = answerReceives(p);

      await openMore(tester, 'Salary');
      await p.tap('Change the amount received');
      expect(
        find.text("The linked transaction isn't changed. Only this paycheck's figure is."),
        findsOneWidget,
      );
      expect(find.text('Use a deposit already recorded'), findsNothing);
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount that arrived'), '2101.50');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Mark received').last);

      // Without the transaction the server would read no deposit and refuse it (422).
      expect(sent, [
        {'receivedAmount': '2101.50', 'transactionId': 'txn-1', 'requireDeposit': true},
      ]);
    });

    testWidgets('a planned amount that would replace later hourly pay is refused, plainly', (
      tester,
    ) async {
      final p = await bills(tester, state: 'unmapped', prepare: ownPlan);
      p.server.intercept = (method, uri, body) {
        if (method != 'PATCH' || uri.path != '/api/income/inc-0001') return null;
        return (
          status: 409,
          body: <String, Object?>{
            'code': 'income-pay-kind-required',
            'message': 'an amount with no payKind cannot replace hourly pay; update the app',
          },
        );
      };

      await openMore(tester, 'Salary');
      await p.tap('Change the planned amount');
      await tester.enterText(
        find.widgetWithText(TextFormField, 'Planned for this paycheck'),
        '2150',
      );
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

      expect(
        find.textContaining("That pay is hourly, so a single amount can't replace it."),
        findsOneWidget,
      );
      expect(find.text('Planned amount saved.'), findsNothing);
    });

    testWidgets("a viewer's paycheck More has neither change", (tester) async {
      await bills(
        tester,
        state: 'viewer',
        who: 'viewer',
        prepare: (s) => ownPlan(s, receivedAmount: '2099.9800'),
      );

      await openMore(tester, 'Salary');
      expect(find.text(r'Received $2,099.98'), findsOneWidget);
      expect(find.text('Change the amount received'), findsNothing);
      expect(find.text('Change the planned amount'), findsNothing);
      await closeSheet(tester);
      await openMore(tester, 'Salary', index: 1);
      expect(find.text('Change the planned amount'), findsNothing);
      expect(find.text('Edit the whole schedule'), findsNothing);
    });

    testWidgets('a viewer sees every paycheck and can receive none', (tester) async {
      await bills(tester, state: 'viewer', who: 'viewer');

      expect(find.text('Expected Aug 14 · Everyday Checking'), findsOneWidget);
      expect(find.widgetWithText(FilledButton, 'Mark received'), findsNothing);
    });
  });

  group('with writes off', () {
    testWidgets('the writer itself refuses, offline or unconfirmed, and sends nothing', (
      tester,
    ) async {
      final p = await bills(tester);
      final before = p.server.served.length;
      Future<void> write(ProviderContainer c) => c
          .read(billsWriterProvider)
          .markPaid('bil-0003', CalendarDate.parse('2026-08-18'), paidFromAccountId: 'acc-0001');

      await p.believeOffline();
      expect((await p.forced(write))?.isConnectivity, isTrue);
      await p.reachable();
      await p.unconfirm();
      expect((await p.forced(write))?.isConnectivity, isTrue);
      expect(p.server.served.length, before);
    });

    testWidgets('offline, Mark paid says it needs a connection and sends nothing', (tester) async {
      final p = await bills(tester);
      await p.goOffline();
      final before = p.server.served.length;

      await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));

      expect(find.text(offlineSentence), findsOneWidget);
      expect(p.server.served.length, before);
    });

    testWidgets('offline, no sheet opens and nothing is sent', (tester) async {
      final p = await bills(tester);
      await p.goOffline();
      final before = p.server.served.length;

      await p.tap('Add a bill');
      expect(find.text('Save'), findsNothing, reason: 'no sheet opened');
      // More opens offline, from the cached copy, with every choice that writes turned off.
      await openMore(tester, 'Gym');
      await p.tap('Retire');
      expect(find.text('Retire Gym?'), findsNothing, reason: 'no confirmation either');
      await closeSheet(tester);
      await p.press('Add');
      expect(find.text(offlineSentence, skipOffstage: false), findsOneWidget);
      expect(p.server.served.length, before);
    });

    testWidgets('with the version unconfirmed, the refusal says so, not "offline"', (tester) async {
      final p = await bills(tester);
      await p.unconfirm();
      final before = p.server.served.length;

      await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));

      expect(find.textContaining(unconfirmedSentence), findsOneWidget);
      expect(find.text(offlineSentence), findsNothing);
      expect(p.server.served.length, before);
    });
  });

  group('an end date (#85)', () {
    /// Gym ends next summer; Electricity ended before August, with nothing in the month.
    void ends(FixtureServer server) => server.transform = (path, body) {
      if (path == '/api/bills' && body is Map<String, Object?>) {
        final bills = body['content'];
        if (bills is List<Object?>) {
          for (final bill in bills.cast<Map<String, Object?>>()) {
            if (bill['name'] == 'Gym') {
              bill['endDate'] = '2027-06-30';
              bill['ended'] = false;
            }
            if (bill['name'] == 'Electricity') {
              bill['endDate'] = '2026-07-31';
              bill['ended'] = true;
              bill['occurrences'] = <Object?>[];
            }
          }
        }
      }
      return body;
    };

    testWidgets('a bill that ends says so; an ended one is listed apart, with Edit', (
      tester,
    ) async {
      await bills(tester, prepare: ends);

      await openMore(tester, 'Gym');
      expect(find.text('Ends Jun 30, 2027'), findsOneWidget);
      await closeSheet(tester);
      await revealIn(tester, find.text('Ended bills'));
      expect(find.text('Ended bills'), findsOneWidget);
      expect(find.textContaining('Ended Jul 31, 2026', skipOffstage: false), findsOneWidget);
      // Not retired: nothing offers to restore it, and Edit opens its sheet with the end in it.
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Edit'));
      expect(find.text('Ends on (optional)'), findsOneWidget);
      expect(find.text('Jul 31, 2026'), findsOneWidget);
    });

    testWidgets('a VIEWER sees the end and no Edit', (tester) async {
      await bills(tester, state: 'viewer', who: 'viewer', prepare: ends);

      await revealIn(tester, find.text('Ended bills'));
      expect(find.textContaining('Ended Jul 31, 2026', skipOffstage: false), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, 'Edit'), findsNothing);
    });
  });

  /// The AutoFin loan (0.8.2): a date skipped before the bill started.
  group('a date before the bill started (0.8.2)', () {
    testWidgets('a date skipped before the bill started is one plain chip', (tester) async {
      await bills(
        tester,
        state: 'paid',
        paid: true,
        prepare: (server) => server.transform = (path, body) {
          if (path != '/api/bills' || body is! Map<String, Object?>) return null;
          var done = false;
          return {
            ...body,
            'content': [
              for (final bill in (body['content']! as List).cast<Map<String, Object?>>())
                {
                  ...bill,
                  'startDate': '2026-08-24',
                  'occurrences': [
                    for (final o in (bill['occurrences']! as List).cast<Map<String, Object?>>())
                      if (!done && o['status'] == 'PAID' && (done = true))
                        {
                          ...o,
                          'status': 'SKIPPED',
                          'actualAmount': null,
                          'paidDate': null,
                          'transactionId': null,
                          'beforeStart': true,
                        }
                      else
                        o,
                  ],
                },
            ],
          };
        },
      );

      expect(find.text('Before this bill started · not counted'), findsOneWidget);
      expect(find.textContaining('Recorded before'), findsNothing);
    });
  });
}
