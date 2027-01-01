import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/features/goals/data/goals_repository.dart';
import 'package:nightjar/features/goals/domain/requests.dart';
import 'package:nightjar/features/goals/presentation/goal_sheet.dart';
import 'package:nightjar/features/goals/presentation/goals_screen.dart';

import '../../goldens/plans_golden_helpers.dart' show settlePreview;
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../plans_harness.dart';

/// Goals and a goal's page through the widget tree, against `goals.generated.json`. Each write
/// starts in the state the fixture chain recorded it from and must leave the server where the real
/// API was left.
void main() {
  Future<Plans> goals(
    WidgetTester tester, {
    String state = 'plans',
    String who = 'owner',
    void Function(FixtureServer server)? prepare,
  }) => Plans.open(
    tester,
    file: 'goals',
    state: state,
    who: who,
    prepare: prepare,
    on: (p) async {
      await p.tap('More');
      await p.tap('Goals');
    },
  );

  Finder openGoal(String name) =>
      find.byWidgetPredicate((w) => w is Semantics && w.properties.label == 'Open $name');

  Future<Plans> goalPage(
    WidgetTester tester,
    String name, {
    String state = 'plans',
    String who = 'owner',
    void Function(FixtureServer server)? prepare,
  }) async {
    final p = await goals(tester, state: state, who: who, prepare: prepare);
    await tapVisible(tester, openGoal(name));
    return p;
  }

  bool focused(WidgetTester tester, Finder field) => tester
      .widget<EditableText>(find.descendant(of: field, matching: find.byType(EditableText)))
      .focusNode
      .hasFocus;

  Future<void> type(WidgetTester tester, String label, String text) async {
    final field = find.widgetWithText(TextFormField, label);
    await revealIn(tester, field);
    await tester.enterText(field, text);
    await tester.pump();
  }

  group('reading', () {
    testWidgets('the list, by id and never by name, and no household in any path', (tester) async {
      final p = await goalPage(tester, 'Japan');

      expect(p.server.served, contains('GET /api/goals?includeArchived=true&page=0&size=200'));
      expect(p.server.served, contains('GET /api/goals/gol-0001'));
      expect(p.server.served.where((s) => s.contains('Japan')), isEmpty, reason: 'ids, not names');
      expect(p.server.served.where((s) => s.contains('household')), isEmpty);
    });

    testWidgets('a long history pages with Show more, as the web does', (tester) async {
      final p = await goalPage(tester, 'Emergency fund');

      expect(find.text('Jun 1, 2025', skipOffstage: false), findsNothing);
      await p.tap('Show more');

      expect(p.server.served.last, 'GET /api/goals/gol-0002/contributions?page=1&size=50');
      expect(find.text('Jun 1, 2025', skipOffstage: false), findsOneWidget);
      expect(find.text('Show more', skipOffstage: false), findsNothing, reason: 'all 56 shown');
      expect(p.writes, isEmpty);
    });

    testWidgets('finished goals sit behind a toggle that counts them', (tester) async {
      await goals(tester);

      expect(find.text('Wedding gift', skipOffstage: false), findsNothing);
      await tapVisible(tester, find.text('Show 1 finished goal'));
      expect(find.text('Finished goals'), findsOneWidget);
      expect(find.text('Wedding gift', skipOffstage: false), findsOneWidget);
    });

    testWidgets('each card says one fact a line, its chip from months, and its meta', (
      tester,
    ) async {
      await goals(tester);

      // Japan: projected December 2027 against November 2027.
      expect(find.text('Behind by 1 month', skipOffstage: false), findsOneWidget);
      expect(
        find.text('Target November 2027 · not kept in an account', skipOffstage: false),
        findsOne,
      );
      expect(find.text(r'$163.13 a month gets you there.', skipOffstage: false), findsOneWidget);
      expect(find.text(r"You're setting aside $110.00.", skipOffstage: false), findsOneWidget);
      // Emergency fund: no target month.
      expect(find.text('No date · kept in Emergency Fund', skipOffstage: false), findsOneWidget);
      expect(
        find.text(r'At $200.00 a month, about August 2027.', skipOffstage: false),
        findsOneWidget,
      );
      // New laptop: reached.
      expect(find.text('You made it.', skipOffstage: false), findsOneWidget);
      // Home, kept alive behind this tab, says Reached on its own Goals and debt card.
      expect(
        find.descendant(
          of: find.byType(GoalsScreen),
          matching: find.text('Reached', skipOffstage: false),
          skipOffstage: false,
        ),
        findsOneWidget,
      );
      expect(find.text('Mark as done', skipOffstage: false), findsOneWidget);
      expect(find.text('Setting money aside moves it.', skipOffstage: false), findsOneWidget);
    });
  });

  group('a VIEWER', () {
    testWidgets('sees every goal and figure and no write control', (tester) async {
      final p = await goals(tester, state: 'viewer', who: 'viewer');

      expect(find.text('New goal', skipOffstage: false), findsNothing);
      for (final control in ['Set money aside', 'Take some out', 'Mark as done']) {
        expect(find.text(control, skipOffstage: false), findsNothing, reason: 'list: $control');
      }
      await tapVisible(tester, openGoal('Japan'));
      for (final control in [
        'Set money aside',
        'Take some out',
        'Edit',
        'Change',
        'Archive',
        'Delete',
      ]) {
        expect(find.text(control, skipOffstage: false), findsNothing, reason: control);
      }
      expect(find.byIcon(Icons.delete_outline), findsNothing);
      expect(find.text('History', skipOffstage: false), findsOneWidget);
      expect(p.writes, isEmpty);
    });

    testWidgets("a contribution, if one is ever sent, is the API's translated 403", (tester) async {
      final p = await goals(tester, state: 'viewer', who: 'viewer');
      final japan = p.container
          .read(goalsProvider)
          .data!
          .content
          .firstWhere((g) => g.id == 'gol-0001');

      final error = await p.forced(
        (c) => c
            .read(goalsWriterProvider)
            .contribute(
              japan,
              contributionBody(
                amount: '110',
                date: CalendarDate.parse('2026-08-20'),
                direction: ContributionDirection.into,
              ),
            ),
      );

      expect(error?.status, 403);
      expect(readOnlyText(error!), 'Your role in this household is read-only.');
    });
  });

  group('writes', () {
    testWidgets('adding a goal previews it on the server, then adds it', (tester) async {
      final p = await goals(tester);

      await p.tap('New goal');
      await type(tester, 'What it is for', 'Bike');
      await type(tester, 'How much it needs', '900');
      await settlePreview(tester);
      expect(p.writes, ['POST /api/goals/projection-preview']);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Add a goal').last);

      expect(p.writes.last, 'POST /api/goals');
      expect(p.server.state, 'goal-added');
      expect(find.text('Bike is added.'), findsOneWidget);
    });

    testWidgets('setting money aside opens with what is still to come', (tester) async {
      final p = await goalPage(tester, 'Japan', state: 'goal-added');

      await p.tap('Set money aside');
      expect(
        tester.widget<TextFormField>(find.widgetWithText(TextFormField, 'Amount')).controller?.text,
        '110',
      );
      await p.tap('Set aside');

      expect(p.writes, ['POST /api/goals/gol-0001/contributions']);
      expect(p.server.state, 'set-aside');
      expect(find.text('Money set aside.'), findsOneWidget);
    });

    testWidgets("setting money aside from a card sends the goal page's own body", (tester) async {
      final p = await goals(tester, state: 'goal-added');

      final card = find.ancestor(of: find.text('Japan'), matching: find.byType(Card));
      await tapVisible(
        tester,
        find.descendant(of: card, matching: find.widgetWithText(FilledButton, 'Set money aside')),
      );
      expect(find.text('Set money aside for Japan'), findsOneWidget);
      await p.tap('Set aside');

      expect(p.writes, ['POST /api/goals/gol-0001/contributions']);
      expect(p.server.state, 'set-aside');
      expect(find.text('Money set aside.'), findsOneWidget);
    });

    testWidgets('a set-aside from a card From an account sends fromAccountId (#13)', (
      tester,
    ) async {
      final p = await goals(tester, state: 'set-aside');
      final sent = <Map<String, Object?>>[];
      p.server.intercept = (method, uri, body) {
        if (method != 'POST' || !uri.path.endsWith('/contributions')) return null;
        sent.add(body! as Map<String, Object?>);
        return (status: 201, body: <String, Object?>{});
      };

      final card = find.ancestor(of: find.text('Emergency fund'), matching: find.byType(Card));
      await tapVisible(
        tester,
        find.descendant(of: card, matching: find.widgetWithText(FilledButton, 'Set money aside')),
      );
      await tapVisible(tester, find.textContaining('Not from an account').first);
      await tapVisible(tester, find.textContaining('Everyday Checking').last);
      await p.tap('Set aside');

      // The server records the transfer into Emergency Fund with it; GoalFromAccountIT asserts
      // both account balances move.
      expect(sent.single['fromAccountId'], 'acc-0001');
      expect(sent.single.containsKey('intoAccountId'), isFalse);
    });

    testWidgets('mark as done asks, then archives the reached goal', (tester) async {
      final p = await goals(tester);
      final sent = <String>[];
      p.server.intercept = (method, uri, body) {
        if (method != 'POST' || !uri.path.endsWith('/archive')) return null;
        sent.add(uri.path);
        return (status: 200, body: <String, Object?>{});
      };

      await p.tap('Mark as done');
      expect(find.text('Mark New laptop as done?'), findsOneWidget);
      expect(sent, isEmpty);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Mark as done').last);

      expect(sent, ['/api/goals/gol-0003/archive']);
    });

    testWidgets('taking money out is its own direction, with a note', (tester) async {
      final p = await goalPage(tester, 'Emergency fund', state: 'set-aside');

      await p.tap('Take some out');
      await type(tester, 'Amount', '50');
      await type(tester, 'Note (optional)', 'Vet');
      // The recording is of the body before #89; "Into" opens on the goal's account and would send
      // intoAccountId, which the next group reads.
      await tapVisible(tester, find.textContaining('Emergency Fund').first);
      await tapVisible(tester, find.text('Not into an account').last);
      await p.tap('Take out');

      expect(p.writes, ['POST /api/goals/gol-0002/contributions']);
      expect(p.server.state, 'taken-out');
      expect(find.text('Money taken out.'), findsOneWidget);
    });

    group('a withdrawal goes into an account (#89)', () {
      /// Answers the contribution by hand — the recording predates `intoAccountId` — and keeps
      /// what was sent.
      List<Map<String, Object?>> answerContribution(Plans p) {
        final sent = <Map<String, Object?>>[];
        p.server.intercept = (method, uri, body) {
          if (method != 'POST' || !uri.path.endsWith('/contributions')) return null;
          sent.add(body! as Map<String, Object?>);
          return (status: 201, body: <String, Object?>{});
        };
        return sent;
      }

      testWidgets('a goal kept in an account opens "Into" on it, and sends it', (tester) async {
        final p = await goalPage(tester, 'Emergency fund', state: 'set-aside');
        final sent = answerContribution(p);

        await p.tap('Take some out');
        await type(tester, 'Amount', '50');
        expect(find.text('Into'), findsOneWidget);
        await p.tap('Take out');

        expect(sent.single['amount'], '-50');
        expect(sent.single['intoAccountId'], 'acc-0002');
        expect(sent.single.containsKey('fromAccountId'), isFalse);
      });

      testWidgets('choosing "Not into an account" sends the old body', (tester) async {
        final p = await goalPage(tester, 'Emergency fund', state: 'set-aside');
        final sent = answerContribution(p);

        await p.tap('Take some out');
        await type(tester, 'Amount', '50');
        await tapVisible(tester, find.textContaining('Emergency Fund').first);
        await tapVisible(tester, find.text('Not into an account').last);
        await p.tap('Take out');

        expect(sent.single.containsKey('intoAccountId'), isFalse);
      });

      testWidgets('a goal kept in no account defaults to none, and may still pick one', (
        tester,
      ) async {
        final p = await goalPage(tester, 'Japan', state: 'set-aside');
        final sent = answerContribution(p);

        await p.tap('Take some out');
        await type(tester, 'Amount', '20');
        expect(find.text('Not into an account'), findsWidgets);
        await p.tap('Take out');
        expect(sent.single.containsKey('intoAccountId'), isFalse);
      });

      testWidgets("the goal's own account records the goal only, and says so (#93)", (
        tester,
      ) async {
        final p = await goalPage(tester, 'Emergency fund', state: 'set-aside');

        await p.tap('Take some out');

        expect(find.textContaining('Recorded against the goal only'), findsOneWidget);
        expect(find.textContaining('Also records'), findsNothing);
      });

      testWidgets('another account says it records a transfer, and moves both balances (#93)', (
        tester,
      ) async {
        final p = await goalPage(tester, 'Emergency fund', state: 'set-aside');

        await p.tap('Take some out');
        await tapVisible(tester, find.textContaining('Emergency Fund').first);
        await tapVisible(tester, find.textContaining('Everyday Checking').last);

        expect(
          find.text(
            'Also records the transfer from Emergency Fund into Everyday Checking, '
            'so both balances move.',
          ),
          findsOneWidget,
        );
        expect(find.textContaining('Recorded against the goal only'), findsNothing);
      });

      testWidgets('a goal kept in no account says the money arrives in the one chosen (#93)', (
        tester,
      ) async {
        final p = await goalPage(tester, 'Japan', state: 'set-aside');

        await p.tap('Take some out');
        await tapVisible(tester, find.text('Not into an account').first);
        await tapVisible(tester, find.textContaining('Everyday Checking').last);

        expect(
          find.text('Also records the money arriving in Everyday Checking, so its balance moves.'),
          findsOneWidget,
        );
      });

      testWidgets('setting money aside never offers "Into"', (tester) async {
        final p = await goalPage(tester, 'Emergency fund', state: 'set-aside');

        await p.tap('Set money aside');

        expect(find.text('Into'), findsNothing);
      });

      testWidgets('the history says "Into {account}" on a withdrawal that landed in one', (
        tester,
      ) async {
        final p = await goalPage(
          tester,
          'Emergency fund',
          state: 'taken-out',
          prepare: (server) => server.transform = (path, body) {
            if (!path.endsWith('/contributions') || body is! Map<String, Object?>) return null;
            final rows = body['content'];
            if (rows is! List<Object?> || rows.isEmpty) return null;
            (rows.first! as Map<String, Object?>)['intoAccountName'] = 'Everyday Checking';
            return body;
          },
        );
        expect(p.writes, isEmpty);

        expect(find.text('Into Everyday Checking', skipOffstage: false), findsOneWidget);
      });
    });

    testWidgets('an edit previews, then sends only the target', (tester) async {
      final p = await goalPage(tester, 'Japan', state: 'taken-out');

      await p.tap('Edit');
      await settlePreview(tester);
      final monthly = find.widgetWithText(TextFormField, 'Monthly amount (optional)');
      expect(tester.widget<TextFormField>(monthly).controller!.text, '110', reason: 'prefilled');
      expect(focused(tester, monthly), isFalse, reason: 'Edit itself opens on the name');
      await type(tester, 'How much it needs', '4000');
      await settlePreview(tester);
      await p.tap('Save');

      expect(p.writes.where((w) => !w.contains('preview')), ['PATCH /api/goals/gol-0001']);
      expect(p.server.state, 'goal-edited');
      expect(find.text('The goal is updated.'), findsOneWidget);
    });

    testWidgets("the plan's Change opens Edit on the monthly amount, and saves it in the PATCH", (
      tester,
    ) async {
      final p = await goalPage(tester, 'Japan', state: 'goal-edited');

      await p.tap('Change');
      await settlePreview(tester);

      expect(find.text('Edit goal'), findsOneWidget);
      final monthly = find.widgetWithText(TextFormField, 'Monthly amount (optional)');
      expect(tester.widget<TextFormField>(monthly).controller!.text, '110');
      expect(focused(tester, monthly), isTrue, reason: 'opened on the monthly amount');
      // The later step is named, because a new amount from this month replaces it.
      expect(
        find.textContaining(r'$165.00 from September 2026 is planned.', skipOffstage: false),
        findsOneWidget,
      );
      expect(find.text('Save the plan', skipOffstage: false), findsNothing);
      // Untouched, the preview is the stored plan, the later step included: what saving keeps.
      expect(
        find.descendant(
          of: find.byType(GoalSheet),
          matching: find.textContaining(
            'Keeping to its plan, you reach it in March 2028',
            skipOffstage: false,
          ),
        ),
        findsOneWidget,
        reason: 'the goal page behind says the same, being the same stored plan',
      );

      await type(tester, 'Monthly amount (optional)', '165');
      await settlePreview(tester);
      // Retyped, the new amount replaces the later step from this month, as saving does.
      expect(
        find.textContaining(
          r'At $165.00 a month you reach it in February 2028',
          skipOffstage: false,
        ),
        findsOneWidget,
      );
      await p.tap('Save');

      expect(p.writes.where((w) => !w.contains('preview')), ['PATCH /api/goals/gol-0001']);
      expect(p.server.state, 'plan-changed');
      expect(find.text('The goal is updated.'), findsOneWidget);
    });

    testWidgets('an archived goal is edited without a monthly amount', (tester) async {
      await goals(tester);
      await tapVisible(tester, find.text('Show 1 finished goal'));
      await tapVisible(tester, openGoal('Wedding gift'));

      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Edit'));
      await settlePreview(tester);

      expect(find.text('Edit goal'), findsOneWidget);
      expect(
        find.widgetWithText(TextFormField, 'Monthly amount (optional)', skipOffstage: false),
        findsNothing,
      );
    });

    testWidgets('removing a contribution asks first', (tester) async {
      final p = await goalPage(tester, 'Japan', state: 'plan-changed');

      await tapVisible(tester, find.byTooltip('Remove Aug 20, 2026'));
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Remove'));

      expect(p.writes, ['DELETE /api/goals/gol-0001/contributions/gen-0074']);
      expect(p.server.state, 'contribution-removed');
    });

    testWidgets('archive asks first; restore does not', (tester) async {
      final p = await goalPage(tester, 'New laptop', state: 'contribution-removed');

      await p.tap('Archive');
      expect(find.text('Archive New laptop?'), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Archive'));
      expect(p.server.state, 'archived');
      expect(find.text('The goal is archived.'), findsOneWidget);
      expect(find.text('Set money aside'), findsNothing, reason: 'archived: no contributions');

      await p.tap('Restore');
      expect(p.server.state, 'unarchived');
      expect(p.writes, ['POST /api/goals/gol-0003/archive', 'POST /api/goals/gol-0003/unarchive']);
    });

    testWidgets('deleting asks first, says it is permanent, and goes back to the list', (
      tester,
    ) async {
      final p = await goalPage(tester, 'Bike', state: 'unarchived');

      await p.tap('Delete');
      expect(find.text('Delete Bike permanently?'), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Delete permanently'));

      expect(p.writes, ['DELETE /api/goals/gol-0005']);
      expect(p.server.state, 'deleted');
      expect(find.text('Setting money aside moves it.', skipOffstage: false), findsOneWidget);
      expect(openGoal('Bike'), findsNothing);
      expect(
        p.server.served
            .skipWhile((s) => !s.startsWith('DELETE'))
            .where((s) => s.contains('gol-0005')),
        ['DELETE /api/goals/gol-0005'],
        reason: 'nothing asks after the deleted goal',
      );
    });
  });

  group('with writes off', () {
    testWidgets('the writer itself refuses, offline or unconfirmed, and sends nothing', (
      tester,
    ) async {
      final p = await goals(tester);
      final japan = p.container
          .read(goalsProvider)
          .data!
          .content
          .firstWhere((g) => g.id == 'gol-0001');
      final before = p.server.served.length;
      Future<void> write(ProviderContainer c) => c
          .read(goalsWriterProvider)
          .contribute(
            japan,
            contributionBody(
              amount: '110',
              date: CalendarDate.parse('2026-08-20'),
              direction: ContributionDirection.into,
            ),
          );

      await p.believeOffline();
      expect((await p.forced(write))?.isConnectivity, isTrue);
      await p.reachable();
      await p.unconfirm();
      expect((await p.forced(write))?.isConnectivity, isTrue);
      expect(p.server.served.length, before);
    });

    testWidgets('offline, no sheet opens and nothing is sent', (tester) async {
      final p = await goalPage(tester, 'Japan');
      await p.goOffline();
      final before = p.server.served.length;

      await p.tap('Set money aside');
      expect(find.text('Set aside'), findsNothing, reason: 'no sheet opened');
      await p.tap('Archive');
      expect(find.text('Archive Japan?'), findsNothing, reason: 'no confirmation either');

      expect(find.text(offlineSentence, skipOffstage: false), findsOneWidget);
      expect(p.server.served.length, before);
    });

    testWidgets('offline, adding a goal is refused before the sheet opens', (tester) async {
      final p = await goals(tester);
      await p.goOffline();
      final before = p.server.served.length;

      await p.tap('New goal');

      expect(find.text('What it is for'), findsNothing);
      expect(find.text(offlineSentence, skipOffstage: false), findsOneWidget);
      expect(p.server.served.length, before);
    });

    testWidgets('with the version unconfirmed, the refusal says so, not "offline"', (tester) async {
      final p = await goalPage(tester, 'Japan');
      await p.unconfirm();
      final before = p.server.served.length;

      await p.tap('Take some out');

      expect(find.textContaining(unconfirmedSentence, skipOffstage: false), findsOneWidget);
      expect(find.text(offlineSentence, skipOffstage: false), findsNothing);
      expect(p.server.served.length, before);
    });
  });
}
