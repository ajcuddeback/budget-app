import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../goldens/plans_golden_helpers.dart' show below;
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/plan_link_shape.dart';
import '../plans_harness.dart';

/// Bills & income through the widget tree, against `bills.generated.json`: what is shown, what is
/// sent, and what is refused before anything is sent. Each write starts in the state the fixture
/// chain recorded it from and must leave the server in the state that write produced.
void main() {
  /// The Budget page; [paid] opens the folded Paid line first, for a test about a settled bill.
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
      await p.tap('Budget');
      if (paid) await tapVisible(tester, find.textContaining('Paid ('));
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

  Future<void> correct(WidgetTester tester, String anchor) =>
      tapVisible(tester, below(tester, find.text('Correct this'), anchor));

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

  group('bills with nothing left to do', () {
    testWidgets('fold into one Paid line that opens and closes', (tester) async {
      await bills(tester);
      // Rent, Car payment and Phone are paid, for 1,450 + 342 + 52.30; Gym still has dates due.
      const fold = r'Paid (3) · $1,844.30';

      expect(find.text(fold, skipOffstage: false), findsOneWidget);
      expect(find.text('Gym', skipOffstage: false), findsWidgets);
      expect(find.text('Car payment', skipOffstage: false), findsNothing);

      await tapVisible(tester, find.text(fold));
      expect(find.text('Car payment', skipOffstage: false), findsOneWidget);

      await tapVisible(tester, find.text(fold));
      expect(find.text('Car payment', skipOffstage: false), findsNothing);
    });
  });

  group('a VIEWER', () {
    testWidgets('sees every figure and no write control', (tester) async {
      final p = await bills(tester, state: 'viewer', who: 'viewer');

      expect(find.text('Electricity', skipOffstage: false), findsWidgets);
      for (final control in ['Add a bill', 'Add an income source', 'Mark paid', 'Correct this']) {
        expect(find.text(control, skipOffstage: false), findsNothing, reason: control);
      }
      expect(find.byTooltip('Actions for Rent'), findsNothing);
      expect(find.text('Unmap', skipOffstage: false), findsNothing);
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
        await tapVisible(tester, find.widgetWithText(FilledButton, 'Record it'));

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

      await correct(tester, 'Aug 17, 2026');
      await p.tap('Paid a different amount…');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount paid'), '14.50');
      await tapVisible(tester, find.byType(DropdownButtonFormField<String>).first);
      await tester.tap(find.textContaining('Everyday Checking').last);
      await settle(tester);
      await p.tap('Record it');

      expect(shape.putRequests, ['PUT /api/bills/bil-0005/occurrences/2026-08-17']);
      expect(shape.puts.single, {
        'status': 'PAID',
        'actualAmount': '14.50',
        'paidDate': '2026-08-20',
        'paidFromAccountId': 'acc-0001',
        'requireTransaction': true,
      });
    });

    testWidgets('Skip, then Mark as due, each one tap behind Correct this', (tester) async {
      final p = await bills(tester, state: 'paid-other', paid: true);

      await correct(tester, 'Internet');
      await p.tap('Skip');
      expect(p.server.state, 'skipped');
      expect(find.text('Skipped for this month.'), findsOneWidget);

      await correct(tester, 'Rent');
      await p.tap('Mark as due');
      expect(p.server.state, 'marked-due');
      expect(find.text('Marked as due.'), findsOneWidget);
    });

    testWidgets('Forget asks first, then deletes the record', (tester) async {
      final p = await bills(tester, state: 'marked-due', paid: true);

      await correct(tester, 'Phone');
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

      await correct(tester, 'Phone');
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
      await p.tapTooltip('Actions for Window cleaner');
      await p.tap('Record a payment');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount paid'), '25');
      await tapVisible(tester, find.byType(DropdownButtonFormField<String>).first);
      await tester.tap(find.textContaining('Everyday Checking').last);
      await settle(tester);
      await p.tap('Record it');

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

      await p.tapTooltip('Actions for Phone');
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

      await p.tapTooltip('Actions for Phone');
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

      await p.tapTooltip('Actions for Gym');
      await p.tap('Retire');
      expect(find.text('Retire Gym?'), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Retire'));
      expect(p.server.state, 'bill-retired');

      await tapVisible(tester, below(tester, find.text('Restore'), 'Streaming'));
      expect(p.server.state, 'bill-restored');

      await p.tapTooltip('Actions for Car insurance');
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

      await tapVisible(tester, find.text('Unmap').first);

      expect(p.writes, ['DELETE /api/charge-rules/rul-0001']);
      expect(p.server.state, 'unmapped');
    });
  });

  group('the heading', () {
    testWidgets("tapping a bill's or an income source's name opens its actions", (tester) async {
      final p = await bills(tester, paid: true);

      await tapVisible(tester, find.text('Phone').first);
      expect(find.text('Actions for Phone'), findsOneWidget);
      expect(find.text('Retire'), findsOneWidget);
      await tester.tapAt(const Offset(10, 10));
      await settle(tester);

      await tapVisible(tester, find.text('Salary').first);
      expect(find.text('Actions for Salary'), findsOneWidget);
      expect(p.writes, isEmpty);
    });

    testWidgets("an occurrence's and a paycheck's buttons stay their own", (tester) async {
      final p = await bills(tester, paid: true);

      await correct(tester, 'Internet');
      expect(find.text('Actions for Internet'), findsNothing);
      expect(find.text('Skip'), findsOneWidget, reason: 'the correction sheet opened instead');
      await tester.tapAt(const Offset(10, 10));
      await settle(tester);

      await tapVisible(
        tester,
        below(tester, find.widgetWithText(FilledButton, 'Received'), 'Salary'),
      );
      expect(find.text('Actions for Salary'), findsNothing);
      expect(find.text('Amount that arrived'), findsOneWidget);
      await tester.tapAt(const Offset(10, 10));
      await settle(tester);

      await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
      expect(find.text('Actions for Electricity'), findsNothing);
      // With no account to record from it asks how, and sends nothing yet (#115).
      expect(find.text('How was Electricity paid?'), findsOneWidget);
      expect(p.writes, isEmpty);
    });

    testWidgets('reads as one button that says it opens actions, the ⋮ after it', (tester) async {
      final semantics = tester.ensureSemantics();
      await bills(tester, paid: true);

      await revealIn(tester, find.text('Phone').first);
      expect(
        tester.getSemantics(find.text('Phone').first),
        isSemantics(isButton: true, hasTapAction: true, onTapHint: 'open actions'),
      );
      expect(
        tester.getSemantics(find.byTooltip('Actions for Phone')),
        isSemantics(isButton: true, tooltip: 'Actions for Phone'),
      );
      semantics.dispose();
    });

    testWidgets('VoiceOver hears the hint after the label', (tester) async {
      final semantics = tester.ensureSemantics();
      await bills(tester, paid: true);

      await revealIn(tester, find.text('Phone').first);
      expect(
        tester.getSemantics(find.text('Phone').first),
        isSemantics(isButton: true, hasTapAction: true, hint: 'Double tap for actions'),
      );
      semantics.dispose();
    }, variant: TargetPlatformVariant.only(TargetPlatform.iOS));

    testWidgets('a VIEWER’s heading is not a button', (tester) async {
      final semantics = tester.ensureSemantics();
      await bills(tester, state: 'viewer', who: 'viewer', paid: true);

      await revealIn(tester, find.text('Phone').first);
      expect(tester.getSemantics(find.text('Phone').first), isNot(isSemantics(hasTapAction: true)));
      await tester.tap(find.text('Phone').first);
      await settle(tester);
      expect(find.text('Actions for Phone'), findsNothing);
      semantics.dispose();
    });
  });

  group('income', () {
    testWidgets('add, edit, retire, restore and delete', (tester) async {
      final p = await bills(tester, state: 'bill-deleted');

      await p.tap('Add an income source');
      await tester.enterText(find.widgetWithText(TextFormField, 'Name'), 'Tutoring');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount each time'), '60');
      await tapVisible(tester, find.text('Every month').last);
      await tapVisible(tester, find.text('Every week').last);
      await tapVisible(tester, find.text('Day of the week'));
      await pick(tester, 'Saturday');
      await p.tap('Save');
      expect(p.server.state, 'income-added');
      expect(find.text('Income source added.'), findsOneWidget);

      await p.tapTooltip('Actions for Tutoring');
      await p.tap('Edit');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount each time'), '65');
      await tester.pumpAndSettle();
      expect(find.text('From the next paycheck'), findsOneWidget);
      await p.tap('Save');
      expect(p.server.state, 'income-edited');

      // A pay change asks from when, and the next paycheck is the default.
      expect(find.text('From the next paycheck'), findsNothing);

      await p.tapTooltip('Actions for Child benefit');
      await p.tap('Retire');
      // Retiring asks for the last day it counts: here, the 1st, before its paycheck on the 7th.
      await tapVisible(tester, find.text('Last day it counts'));
      await tester.tap(find.text('1').last);
      await tester.tap(find.text('OK'));
      await tester.pumpAndSettle();
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Retire'));
      expect(p.server.state, 'income-retired');

      await tapVisible(tester, below(tester, find.text('Restore'), 'Freelance'));
      expect(p.server.state, 'income-restored');

      await p.tapTooltip('Actions for Tutoring');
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

    Future<void> openSalary(WidgetTester tester) =>
        tapVisible(tester, below(tester, find.widgetWithText(FilledButton, 'Received'), 'Salary'));

    testWidgets('each paycheck is a row; Received asks what arrived, Undo puts the plan back', (
      tester,
    ) async {
      final p = await bills(tester, state: 'unmapped');
      final sent = answerReceives(p);

      // The salary lands on the 14th and the 28th: a row each, both planned.
      expect(find.text('Planned'), findsWidgets);
      await openSalary(tester);
      expect(find.text('Amount that arrived'), findsOneWidget);
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount that arrived'), '1812.40');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Received').last);
      expect(p.server.state, 'paycheck-received');
      expect(find.text('Paycheck marked received.'), findsOneWidget);
      expect(sent, [
        {'receivedAmount': '1812.40', 'recordDeposit': true, 'requireDeposit': true},
      ]);

      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Undo'));
      expect(p.server.state, 'paycheck-undone');
      expect(p.writes, [
        'PUT /api/income/inc-0001/paychecks/2026-08-14',
        'DELETE /api/income/inc-0001/paychecks/2026-08-14',
      ]);
    });

    testWidgets('a source with an account says where the deposit goes, and records it', (
      tester,
    ) async {
      final p = await bills(tester, state: 'unmapped');
      final sent = answerReceives(p);

      await openSalary(tester);
      expect(find.text('The deposit is recorded in Everyday Checking.'), findsOneWidget);
      // There is no box to untick: marking received always records or links a deposit (#115).
      expect(find.byType(CheckboxListTile), findsNothing);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Received').last);

      expect(sent, [
        {'receivedAmount': '1850', 'recordDeposit': true, 'requireDeposit': true},
      ]);
    });

    testWidgets('a source with no account can only use a deposit already recorded', (tester) async {
      final p = await bills(tester, state: 'unmapped');
      final sent = answerReceives(p);

      await tapVisible(
        tester,
        below(tester, find.widgetWithText(FilledButton, 'Received'), 'Freelance'),
      );
      expect(find.text('Use a deposit already recorded'), findsOneWidget);
      expect(find.byType(CheckboxListTile), findsNothing);
      // Received stays, off.
      expect(
        tester.widget<FilledButton>(find.widgetWithText(FilledButton, 'Received')).onPressed,
        isNull,
      );
      expect(sent, isEmpty);
    });

    testWidgets('a received row whose deposit was recorded says "In {account}"', (tester) async {
      await bills(tester, state: 'unmapped', prepare: (s) => received(s, recorded: true));

      expect(find.text('In Everyday Checking'), findsOneWidget);
    });

    testWidgets('a received row that only links a transaction says nothing of an account', (
      tester,
    ) async {
      await bills(tester, state: 'unmapped', prepare: (s) => received(s, recorded: false));

      expect(find.text('In Everyday Checking'), findsNothing);
      expect(find.text('Received'), findsWidgets);
    });

    testWidgets('a paycheck with no deposit recorded shows no "In" note', (tester) async {
      await bills(tester, state: 'unmapped');

      expect(find.textContaining('In Everyday'), findsNothing);
    });

    testWidgets('a viewer sees every paycheck and can receive none', (tester) async {
      await bills(tester, state: 'viewer', who: 'viewer');

      expect(find.text('Planned'), findsWidgets);
      expect(find.widgetWithText(FilledButton, 'Received'), findsNothing);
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
      await p.tapTooltip('Actions for Gym');
      await p.tap('Retire');
      expect(find.text('Retire Gym?'), findsNothing, reason: 'no confirmation either');
      await p.tap('Add an income source');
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

      expect(find.text('Ends Jun 30, 2027', skipOffstage: false), findsOneWidget);
      await revealIn(tester, find.text('Ended bills'));
      expect(find.text('Ended bills'), findsOneWidget);
      expect(find.text('Ended Jul 31, 2026', skipOffstage: false), findsOneWidget);
      // Not retired: nothing offers to restore it, and Edit opens its sheet with the end in it.
      final edit = below(tester, find.text('Edit'), 'Ended Jul 31, 2026');
      await tapVisible(tester, edit);
      expect(find.text('Ends on (optional)'), findsOneWidget);
      expect(find.text('Jul 31, 2026'), findsOneWidget);
    });

    testWidgets('a VIEWER sees the end and no Edit', (tester) async {
      await bills(tester, state: 'viewer', who: 'viewer', prepare: ends);

      await revealIn(tester, find.text('Ended bills'));
      expect(find.text('Ended Jul 31, 2026', skipOffstage: false), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, 'Edit'), findsNothing);
    });
  });

  /// The Tesla loan (0.8.2): the Bills screen says what it noticed about a paid date and offers one
  /// tap. The recordings predate the two hints, so the month's read is rewritten to carry them.
  group('a paid date that needs a look (0.8.2)', () {
    void hint(FixtureServer server, Map<String, Object?> fields) {
      server
        ..transform = (path, body) {
          if (path != '/api/bills' || body is! Map<String, Object?>) return null;
          var done = false;
          final bills = [
            for (final bill in (body['content']! as List).cast<Map<String, Object?>>())
              {
                ...bill,
                'debtId': 'debt-0001',
                'debtName': 'Tesla Loan',
                'occurrences': [
                  for (final o in (bill['occurrences']! as List).cast<Map<String, Object?>>())
                    if (!done && o['status'] == 'PAID' && (done = true))
                      {...o, 'transactionId': 'txn-0001', 'paidDate': '2026-08-17', ...fields}
                    else
                      o,
                ],
              },
          ];
          return {...body, 'content': bills};
        }
        ..intercept = (method, uri, body) => method == 'POST' && uri.path.contains('/occurrences/')
            ? (status: 200, body: <String, Object?>{})
            : null;
    }

    testWidgets('a payment linked to a date it is not near says so and moves with one tap', (
      tester,
    ) async {
      final p = await bills(
        tester,
        state: 'paid',
        paid: true,
        prepare: (server) => hint(server, {'belongsOn': '2026-08-03'}),
      );

      expect(
        find.text('Paid Aug 17, 2026, which looks like the Aug 3, 2026 payment.'),
        findsOneWidget,
      );
      await tapVisible(tester, find.text('Move it to Aug 3, 2026'));

      expect(p.server.handBodies.last, {'to': '2026-08-03'});
      expect(
        p.server.served.where((s) => s.startsWith('POST ') && s.endsWith('/move')),
        hasLength(1),
      );
      expect(find.text('Moved. The payment is on the date it pays.'), findsOneWidget);
    });

    testWidgets('a paid date whose row never reached the loan offers to record it', (tester) async {
      final p = await bills(
        tester,
        state: 'paid',
        paid: true,
        prepare: (server) => hint(server, {'debtNotPaidDown': true}),
      );

      expect(find.text("Tesla Loan wasn't paid down for this payment."), findsOneWidget);
      await tapVisible(tester, find.text('Record it on Tesla Loan'));

      expect(
        p.server.served.where((s) => s.startsWith('POST ') && s.endsWith('/debt-payment')),
        hasLength(1),
      );
      expect(find.text('Recorded on the debt.'), findsOneWidget);
    });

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
