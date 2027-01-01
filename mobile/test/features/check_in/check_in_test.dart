import 'dart:convert';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/errors/error_text.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/features/check_in/data/check_in_repository.dart';
import 'package:nightjar/features/check_in/domain/check_in.dart';
import 'package:nightjar/features/check_in/domain/requests.dart';
import 'package:nightjar/features/check_in/presentation/check_in_steps.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';
import 'package:nightjar/shared/widgets/inbox.dart';
import 'package:nightjar/shared/widgets/mascot_note.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// The weekly check-in, through the widget tree, against the canvas week the real API recorded
/// (MobileWeeklyFixtureIT): what is shown, what is sent, the state the server moved to, and what
/// is refused before anything is sent.
void main() {
  Future<FixtureServer> openCheckIn(
    WidgetTester tester, {
    required String state,
    String who = 'owner',
  }) async {
    final server = FixtureServer.load('check-in', state: state);
    // The canvas week is read and finished on its Friday (CanvasWeek.WEEK_34_FRIDAY), and the
    // completion sends the phone's own date, so the phone is on that Friday too.
    final phone = TestPhone(server: server)
      ..signedIn(who)
      ..now = DateTime.utc(2026, 8, 21, 12);
    await pumpApp(tester, phone);
    await tester.tap(find.text('More'));
    await settle(tester);
    await tester.tap(find.text('Check-in'));
    await settle(tester);
    return server;
  }

  /// [openCheckIn] for a server the test has already set up by hand.
  Future<void> openCheckInOn(WidgetTester tester, FixtureServer server) async {
    final phone = TestPhone(server: server)
      ..signedIn('owner')
      ..now = DateTime.utc(2026, 8, 21, 12);
    await pumpApp(tester, phone);
    await tester.tap(find.text('More'));
    await settle(tester);
    await tester.tap(find.text('Check-in'));
    await settle(tester);
  }

  Future<void> tapText(WidgetTester tester, String text) =>
      tapVisible(tester, find.text(text).last);

  List<String> writes(FixtureServer server) =>
      server.served.where((s) => !s.startsWith('GET')).toList();

  group('not started', () {
    testWidgets('shows the computed week and starts a draft with no body', (tester) async {
      final server = await openCheckIn(tester, state: 'not-started');

      expect(find.text("Four small steps, then you're done"), findsOneWidget);
      expect(find.textContaining('Sunday check-in · week 34'), findsOneWidget);
      expect(find.text('Not started yet'), findsOneWidget);
      expect(find.text('Mountain Strength Co'), findsOneWidget);
      // No answer control before a draft exists.
      expect(find.text('Yes, prepaid'), findsNothing);

      await tapText(tester, 'Start check-in');

      expect(writes(server), ['PUT /api/check-ins/2026-W34']);
      expect(server.state, 'draft');
      expect(find.text('Yes, prepaid'), findsOneWidget);
      expect(find.text('Saved as you go. Stop any time.'), findsOneWidget);
    });

    testWidgets('a VIEWER reads the week, is told so, and is offered no start', (tester) async {
      final server = await openCheckIn(tester, state: 'viewer-not-started', who: 'viewer');

      expect(find.textContaining('Only an owner or member can answer it'), findsOneWidget);
      expect(find.text('Start check-in'), findsNothing);
      expect(find.text('Mountain Strength Co'), findsOneWidget);
      expect(writes(server), isEmpty);
    });

    testWidgets("a VIEWER's start, if one is ever sent, is the API's translated 403", (
      tester,
    ) async {
      await openCheckIn(tester, state: 'viewer-not-started', who: 'viewer');
      final container = ProviderScope.containerOf(tester.element(find.byType(MaterialApp)));

      final error = await tester.runAsync(() async {
        try {
          await container.read(checkInWriterProvider).start('2026-W34');
          return null;
        } on AppError catch (e) {
          return e;
        }
      });

      expect(error?.status, 403);
      expect(
        errorText(AppLocalizationsEn(), error!, 'en_US'),
        'Your role in this household is read-only.',
      );
    });
  });

  group('one step per screen', () {
    testWidgets('each screen names the next, and back and forward keep every answer', (
      tester,
    ) async {
      await openCheckIn(tester, state: 'filed-ride');

      expect(find.textContaining("Step 1 of 4 · What's new"), findsOneWidget);
      expect(find.text('Next: categorize'), findsOneWidget);
      await tapText(tester, 'Next: categorize');
      expect(find.text('3 charges need a category'), findsOneWidget);
      expect(find.text('Eating Out'), findsOneWidget);
      await tapText(tester, 'Next: bills');
      expect(find.text('One to map'), findsOneWidget);
      await tapText(tester, 'Next: next week');
      expect(find.text(r'You went $8.99 over'), findsOneWidget);
      expect(find.text('Finish check-in'), findsOneWidget);
      await tapText(tester, 'Back');
      await tapText(tester, 'Back');
      expect(find.text('Eating Out'), findsOneWidget, reason: 'the answer is on the server');
    });
  });

  group('answering', () {
    testWidgets('"Yes, prepaid" sends the choice alone and the week is read again', (tester) async {
      final server = await openCheckIn(tester, state: 'started');

      await tapText(tester, 'Yes, prepaid');

      expect(writes(server), [
        'PUT /api/check-ins/2026-W34/answers/odd.row-2026-08-18-northbank-out-126',
      ]);
      expect(server.state, 'prepaid');
      expect(server.served.last, 'GET /api/check-ins/current');
      expect(find.text('All handled'), findsOneWidget);
    });

    testWidgets('step 1 counts its question apart from the paycheck, which is only to know', (
      tester,
    ) async {
      await openCheckIn(tester, state: 'started');

      expect(find.text('One thing to look at'), findsOneWidget);
      expect(find.text('NEEDS YOU'), findsOneWidget);
      expect(find.text('FOR YOUR INFORMATION'), findsOneWidget);
      expect(find.text('Paycheck not marked received yet'), findsOneWidget);
      expect(find.textContaining('looks like it'), findsOneWidget);
      expect(find.textContaining('Nothing to do'), findsNothing);
    });

    /// The recordings predate `recordDeposit` and `requireDeposit` (#87, #115): the PUT is answered
    /// by hand, moves the server on as the recorded one did, and its body is read.
    FixtureServer receiving({String? accountName, bool readable = true}) {
      final server = FixtureServer.load('check-in', state: 'prepaid');
      if (readable) {
        server.incomeSource = (_) => (status: 200, body: _northwind(accountName: accountName));
      }
      server.intercept = (method, uri, body) {
        if (method != 'PUT' || !uri.path.contains('/paychecks/')) return null;
        server.state = 'received';
        return (status: 200, body: <String, Object?>{});
      };
      return server;
    }

    testWidgets("Mark received is Bills & Income's sheet, and the week is read again", (
      tester,
    ) async {
      final server = receiving(accountName: 'Everyday Checking');
      await openCheckInOn(tester, server);

      await tapText(tester, 'Mark received');
      expect(find.text('2620'), findsOneWidget, reason: 'the sheet opens on the plan');
      await tapText(tester, 'Mark received');

      expect(writes(server).last, 'PUT /api/income/income-northwind-systems/paychecks/2026-08-20');
      expect(server.state, 'received');
      expect(server.served.last, 'GET /api/check-ins/current');
      expect(find.text('Paycheck received'), findsOneWidget);
      expect(find.text('Mark received'), findsNothing);
    });

    testWidgets("Mark received records the deposit in the source's own account (#87, #115)", (
      tester,
    ) async {
      final server = receiving(accountName: 'Everyday Checking');
      await openCheckInOn(tester, server);

      await tapText(tester, 'Mark received');
      expect(find.text('The deposit is recorded in Everyday Checking.'), findsOneWidget);
      expect(find.byType(CheckboxListTile), findsNothing);
      await tapText(tester, 'Mark received');

      expect(server.handBodies.last, {
        'receivedAmount': '2620',
        'recordDeposit': true,
        'requireDeposit': true,
      });
    });

    testWidgets('Mark received on a source with no account can only use a deposit', (tester) async {
      final server = receiving();
      await openCheckInOn(tester, server);

      await tapText(tester, 'Mark received');
      expect(find.byType(CheckboxListTile), findsNothing);
      expect(find.text('Use a deposit already recorded'), findsOneWidget);
      expect(
        tester.widget<FilledButton>(find.widgetWithText(FilledButton, 'Mark received')).onPressed,
        isNull,
      );
      expect(writes(server), isEmpty);
    });

    testWidgets('a source that cannot be read offers no deposit to record, only to link', (
      tester,
    ) async {
      final server = receiving(readable: false);
      await openCheckInOn(tester, server);

      await tapText(tester, 'Mark received');
      expect(find.text('Use a deposit already recorded'), findsOneWidget);
      expect(
        tester.widget<FilledButton>(find.widgetWithText(FilledButton, 'Mark received')).onPressed,
        isNull,
      );
      expect(writes(server), isEmpty);
    });

    testWidgets('a category from the sheet, then the shop switch replaces it at its version', (
      tester,
    ) async {
      final server = await openCheckIn(tester, state: 'prepaid');
      await tapText(tester, 'Next: categorize');

      // SQ *BLUE BOTTLE is the third row; its "Choose a category" is the third.
      await tapVisible(tester, find.text('Choose a category').at(2));
      await tapVisible(tester, find.widgetWithText(ListTile, 'Eating Out'));
      expect(server.state, 'filed-blue');

      // What the switch reaches is said under it: these shops, and their later rows.
      expect(
        find.descendant(
          of: find.widgetWithText(SwitchListTile, 'Remember these shops next time'),
          matching: find.text(
            'Only the shops filed in this check-in. Their next rows are filed the same way.',
          ),
        ),
        findsOneWidget,
      );
      await tapVisible(tester, find.text('Remember these shops next time'));
      expect(server.state, 'remembered', reason: 'the replacement carried version 0');
      expect(writes(server).toSet(), {
        'PUT /api/check-ins/2026-W34/answers/cat.row-2026-08-19-northbank-out-18.5',
      });
    });

    testWidgets('"Yes, add it" attaches to the bill the server suggested and remembers it', (
      tester,
    ) async {
      final server = await openCheckIn(tester, state: 'filed-ride');
      for (final next in ['Next: categorize', 'Next: bills']) {
        await tapText(tester, next);
      }

      await tapText(tester, 'Yes, add it');

      expect(server.state, 'mapped');
      expect(find.text('Attached to Internet, due Aug 25, 2026'), findsOneWidget);
    });

    testWidgets("another member's answer first is a 409, said, and theirs is shown", (
      tester,
    ) async {
      final server = await openCheckIn(tester, state: 'mapped');
      for (final next in ['Next: categorize', 'Next: bills', 'Next: next week']) {
        await tapText(tester, next);
      }
      // The server says the surplus would be the Visa's first payment in August, so it would carry
      // August's interest (ADR-0043); the phone words the server's figure and works nothing out.
      expect(find.textContaining(r'first payment this month: $128.70 interest'), findsOneWidget);

      await tapText(tester, 'Roll it into next week');

      expect(server.state, 'rolled');
      expect(
        find.text('Someone else answered this first. Their answer is shown below.'),
        findsOneWidget,
      );
      await revealIn(tester, find.text(r'$543.00'));
      expect(find.text(r'$543.00'), findsOneWidget, reason: "the server's rolled-over figure");
    });

    testWidgets('finishing against a week that moved is refused whole, the item marked', (
      tester,
    ) async {
      final server = await openCheckIn(tester, state: 'allocated');
      for (final next in ['Next: categorize', 'Next: bills', 'Next: next week']) {
        await tapText(tester, next);
      }

      await tapText(tester, 'Finish check-in');

      expect(server.state, 'stale');
      expect(find.textContaining('Something changed, so nothing was recorded'), findsOneWidget);
      expect(find.textContaining('new rows, a rule, a bill or a goal'), findsOneWidget);
      // The first marked item's step is opened.
      expect(find.text('3 charges need a category'), findsOneWidget);
      expect(
        find.text('This changed in the ledger after you answered. Check it again.'),
        findsOneWidget,
      );

      // Answered again — at the answer's version — the mark goes, and the week finishes.
      await tapVisible(tester, find.widgetWithText(ChoiceChip, 'Groceries').first);
      expect(server.state, 'reanswered');
      expect(find.textContaining('This changed in the ledger'), findsNothing);
      await tapText(tester, 'Next: bills');
      await tapText(tester, 'Next: next week');
      await tapText(tester, 'Finish check-in');

      expect(server.state, 'completed');
      expect(find.text('Done for week 34.'), findsOneWidget);
      expect(find.text(r'Recorded $63.00 to Emergency fund.'), findsOneWidget);
      expect(find.text(r'Next week: $480.00.'), findsOneWidget);
    });

    testWidgets('discarding asks first, then deletes the draft', (tester) async {
      final server = await openCheckIn(tester, state: 'draft');
      for (final next in ['Next: categorize', 'Next: bills', 'Next: next week']) {
        await tapText(tester, next);
      }

      await tapText(tester, 'Discard this draft');
      expect(find.text('Discard this check-in?'), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Discard this draft'));

      expect(writes(server), ['DELETE /api/check-ins/2026-W34']);
      expect(server.state, 'discarded');
      expect(find.text('The draft was discarded.'), findsOneWidget);
      expect(find.text('Start check-in'), findsOneWidget);
    });

    testWidgets("another week's open draft is offered, and opened", (tester) async {
      final server = await openCheckIn(tester, state: 'next-week');
      expect(find.textContaining('Sunday check-in · week 35'), findsOneWidget);

      await tapText(tester, 'Start check-in');
      expect(
        find.text('A check-in for 2026-W34 is unfinished. Finish or discard it first.'),
        findsOneWidget,
      );
      await tapText(tester, 'Open it');

      expect(server.served.last, 'GET /api/check-ins/2026-W34');
      expect(find.textContaining('Sunday check-in · week 34'), findsOneWidget);
      expect(find.text('Back to this week'), findsOneWidget);
    });
  });

  group('the redesign', () {
    testWidgets('the stepper ticks answered steps, marks the one on screen, and opens a step', (
      tester,
    ) async {
      await openCheckIn(tester, state: 'prepaid');

      expect(find.textContaining("Step 1 of 4 · What's new · "), findsOneWidget);
      final marks = tester.widgetList<StepMark>(find.byType(StepMark)).toList();
      // Four pills, then the open step's own mark. Next week is answered but went $8.99 over, so
      // it keeps its number rather than a green tick, and is still said to be done.
      expect(marks.take(4).map((m) => m.done), [true, false, false, false]);
      expect(marks.take(4).map((m) => m.current), [true, false, false, false]);
      expect(find.bySemanticsLabel("What's new, done"), findsOneWidget);
      expect(find.bySemanticsLabel('Next week, done'), findsOneWidget);

      await tapVisible(tester, find.text('Categorize').first);

      expect(find.textContaining('Step 2 of 4 · Categorize · '), findsOneWidget);
      expect(find.text('3 charges need a category'), findsOneWidget);
    });

    test('a done week is ticked only when it did not go over', () {
      CheckInStep next(String? surplus, {bool answered = true}) => CheckInStep(
        step: StepName.nextWeek,
        answered: answered,
        questions: 0,
        answeredCount: 0,
        items: const [],
        figures: Figures(
          weekSpending: Money.fromWire('100.0000', 'USD'),
          base: Money.fromWire('500.0000', 'USD'),
          basePerDay: Money.fromWire('71.4300', 'USD'),
          surplusAllocatable: true,
          soFar: false,
          surplus: surplus == null ? null : Money.fromWire(surplus, 'USD'),
        ),
      );
      expect(next('63.0000').doneWell, isTrue);
      expect(next('0.0000').doneWell, isTrue);
      expect(next(null).doneWell, isTrue);
      expect(next('-40.0000').doneWell, isFalse);
      expect(next('63.0000', answered: false).doneWell, isFalse);
    });

    testWidgets("step 1's card says what its answer does, and then what was said", (tester) async {
      await openCheckIn(tester, state: 'started');
      // The server named the bill; the phone words it and works nothing out.
      expect(
        find.text('Marks Gym paid with this charge. No new money is recorded.'),
        findsOneWidget,
      );
      expect(find.byType(InboxItem), findsOneWidget);

      await tapText(tester, 'Yes, prepaid');

      expect(find.text('You said: Prepaid'), findsOneWidget);
    });

    testWidgets('a filed row shows its category as a chosen chip, and the step one switch', (
      tester,
    ) async {
      await openCheckIn(tester, state: 'filed-blue');
      await tapText(tester, 'Next: categorize');

      final chip = tester.widget<ChoiceChip>(find.widgetWithText(ChoiceChip, 'Eating Out'));
      expect(chip.selected, isTrue);
      expect(find.text('Other…'), findsOneWidget);
      final remember = tester.widget<SwitchListTile>(find.byType(SwitchListTile));
      expect(remember.value, isFalse, reason: 'no filed row is remembered yet');
      // The server's own spending and surplus, worded; the phone adds nothing up.
      expect(find.text(r'You spent $558.99 so far this week.'), findsOneWidget);
      expect(find.text(r'$8.99 over your weekly figure.'), findsOneWidget);
    });

    testWidgets('nothing to ask is said by the sleepy mascot, and Finish is still offered', (
      tester,
    ) async {
      final server = FixtureServer.load('check-in', state: 'started');
      final recorded = jsonDecode(File('test/fixtures/check-in.generated.json').readAsStringSync());
      final week = [
        for (final e in (recorded as Map<String, Object?>)['exchanges']! as List<Object?>)
          if (e case {
            'state': 'prepaid',
            'method': 'GET',
            'path': '/api/check-ins/current',
            'body': final Map<String, Object?> body,
          })
            body,
      ].first;
      for (final step in week['steps']! as List<Object?>) {
        (step! as Map<String, Object?>)['questions'] = 0;
      }
      server.intercept = (method, uri, body) =>
          method == 'GET' && uri.path == '/api/check-ins/current'
          ? (status: 200, body: week)
          : null;
      await openCheckInOn(tester, server);

      final mascot = tester.widget<MascotNote>(find.byType(MascotNote).first);
      expect(mascot.title, 'Nothing new this week.');
      expect(mascot.mood, MascotMood.sleepy);
      for (final next in ['Next: categorize', 'Next: bills', 'Next: next week']) {
        await tapText(tester, next);
      }
      expect(find.text('Finish check-in'), findsOneWidget);
    });

    testWidgets('a VIEWER reads every step with no chip, switch or Finish', (tester) async {
      await openCheckIn(tester, state: 'viewer-draft', who: 'viewer');
      expect(find.byType(InboxItem), findsWidgets);
      await tapText(tester, 'Next: categorize');

      expect(find.byType(ChoiceChip), findsNothing);
      expect(find.byType(SwitchListTile), findsNothing);
      expect(find.text('Eating Out'), findsWidgets, reason: 'the answers are read');
      for (final next in ['Next: bills', 'Next: next week']) {
        await tapText(tester, next);
      }
      expect(find.text('Finish check-in'), findsNothing);
    });
  });

  group('roles and connection', () {
    testWidgets('a VIEWER sees every answer and figure, and no control', (tester) async {
      final server = await openCheckIn(tester, state: 'viewer-draft', who: 'viewer');
      // The paycheck is shown, and marking it received is a write a VIEWER is not offered.
      expect(find.text('Paycheck not marked received yet'), findsOneWidget);
      expect(find.text('Mark received'), findsNothing);
      for (final next in ['Next: categorize', 'Next: bills', 'Next: next week']) {
        await tapText(tester, next);
      }

      expect(find.text(r'$480.00'), findsOneWidget);
      expect(find.text('Finish check-in'), findsNothing);
      expect(find.text('Discard this draft'), findsNothing);
      final radios = tester.widgetList<RadioListTile<Object?>>(find.byType(RadioListTile));
      expect(radios.every((r) => r.enabled == false), isTrue);
      expect(writes(server), isEmpty);
    });

    testWidgets("a VIEWER's answer, if one is ever sent, is the API's translated 403", (
      tester,
    ) async {
      await openCheckIn(tester, state: 'viewer-draft', who: 'viewer');
      final container = ProviderScope.containerOf(tester.element(find.byType(MaterialApp)));
      final week = container.read(checkInProvider(null)).data!;
      // A first answer, as a viewer's phone would have to send it: no version to replace.
      const item = Item(itemKey: 'alloc', kind: ItemKind.allocation, question: true);
      final choice = week.stepNamed(StepName.nextWeek)!.choices!.last;

      final error = await tester.runAsync(() async {
        try {
          await container
              .read(checkInWriterProvider)
              .answer(week.week, item, allocation(choice, '63.0000')!);
          return null;
        } on AppError catch (e) {
          return e;
        }
      });

      expect(error?.status, 403);
      expect(error?.code, 'read-only-role');
    });

    // The network stays up: only the phone's own knowledge says no, so what refuses is the control
    // and the writer, never the server.
    for (final (why, said) in [
      ('offline', "You're offline — this needs a connection"),
      (
        "the server's version is not confirmed",
        'Changes are off until the server confirms a compatible version. Refresh to check.',
      ),
    ]) {
      testWidgets('$why, every answer is disabled, said, and nothing is sent', (tester) async {
        final server = await openCheckIn(tester, state: 'started');
        final container = ProviderScope.containerOf(tester.element(find.byType(MaterialApp)));
        final reachability = container.read(reachabilityProvider.notifier);
        if (why == 'offline') {
          reachability.record(Reachability.offline);
        } else {
          reachability.unconfirmVersion();
        }
        await settle(tester);

        expect(find.text(said), findsOneWidget);
        final prepaid = tester.widget<OutlinedButton>(
          find.widgetWithText(OutlinedButton, 'Yes, prepaid'),
        );
        expect(prepaid.onPressed, isNull);

        // And the writer itself refuses, behind the disabled control.
        final week = container.read(checkInProvider(null)).data!;
        final item = week.steps.first.items.first;
        final error = await tester.runAsync(() async {
          try {
            await container
                .read(checkInWriterProvider)
                .answer(week.week, item, choiceOnly(AnswerChoice.prepaid));
            return null;
          } on AppError catch (e) {
            return e;
          }
        });
        expect(error?.isConnectivity, isTrue);
        expect(writes(server), isEmpty);
      });
    }
  });
}

/// `GET /api/income/{id}` as the server answers it: only what the phone reads is filled in.
Map<String, Object?> _northwind({required String? accountName}) => {
  'id': 'income-northwind-systems',
  'name': 'Northwind Systems',
  'amount': '2620.0000',
  'currency': 'USD',
  'schedule': {'kind': 'MONTHLY', 'dayOfMonth': 20},
  'accountName': accountName,
  'sourceOfTruth': 'MANUAL',
  'active': true,
  'dates': <String>[],
  'expectedForPeriod': '2620.0000',
  'version': 1,
};
