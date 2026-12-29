import 'dart:io';

import 'package:budget_owl/app.dart' show noRetry;
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/errors/error_text.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/session/fix_left.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/envelopes/data/envelopes.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart';
import 'package:budget_owl/features/envelopes/domain/requests.dart';
import 'package:budget_owl/features/envelopes/presentation/budget_cards.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/budget_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// Budget, This month (More → Envelopes) against `envelopes.generated.json`.
void main() {
  final l = AppLocalizationsEn();
  final household =
      ((fixtureBody('envelopes', state: 'envelopes', path: '/api/auth/me')!
                  as Map<String, Object?>)['household']!
              as Map<String, Object?>)['householdId']!
          as String;
  final coffee = EntryForm(amount: '12.50', date: CalendarDate.parse('2026-08-20'));

  Future<(FixtureServer, ProviderContainer, TestPhone)> open(
    WidgetTester tester, {
    String state = 'envelopes',
    String who = 'owner',
    DateTime? now,
    void Function(FixtureServer server)? arrange,
  }) async {
    final server = FixtureServer.load('envelopes', state: state);
    arrange?.call(server);
    answerUnrecordedMonths(server);
    final phone = TestPhone(server: server)..signedIn(who);
    if (now != null) phone.now = now;
    final container = await pumpApp(tester, phone);
    await openTab(tester, 'Budget');
    return (server, container, phone);
  }

  Future<void> tap(WidgetTester tester, String text) => tapVisible(tester, find.text(text).last);

  /// Opens an envelope's log, as a person does: by tapping its card.
  Future<void> openCard(WidgetTester tester, String envelope) =>
      tapVisible(tester, find.widgetWithText(EnvelopeCard, envelope));

  Finder field(String label) => find.widgetWithText(TextFormField, label);

  List<String> writes(FixtureServer server) =>
      server.served.where((line) => !line.startsWith('GET ')).toList();

  Envelope groceries(ProviderContainer container) => container
      .read(envelopesProvider('2026-08'))
      .data!
      .envelopes
      .firstWhere((e) => e.name == 'Groceries');

  testWidgets("opens on this month: still free, what's left, and an overspend shown as one", (
    tester,
  ) async {
    final (server, _, _) = await open(tester);

    expect(find.text('August 2026'), findsOneWidget);
    expect(server.served, contains('GET /api/envelopes/periods'));
    expect(find.text(l.budget_free_overLabel), findsOneWidget);
    expect(find.text(r'$1,161.20'), findsOneWidget, reason: 'the summary’s left, as a magnitude');
    expect(find.text(l.budget_envelopes_leftOf(r'$591.11', r'$1,070.00')), findsOneWidget);
    expect(find.text(l.budget_card_overBy(r'$11.20')), findsOneWidget);
    expect(find.text(l.budget_card_spentOf(r'$161.20', r'$150.00')), findsOneWidget);
    expect(find.text(r'$317.30'), findsOneWidget);
    expect(find.text(l.budget_card_nothingSpent), findsOneWidget, reason: 'Fuel');
    // An envelope with nothing logged says no count.
    expect(find.text(l.budget_card_entryOne), findsOneWidget);
    expect(find.text(l.budget_card_entries('2')), findsOneWidget);
    expect(find.text(l.budget_card_entries('0')), findsNothing);
    expect(find.text(l.budget_bills_none), findsOneWidget);
  });

  testWidgets('a month with none lands on the latest month that has some', (tester) async {
    await open(tester, now: DateTime.utc(2026, 10, 5, 12));

    expect(find.text('August 2026'), findsOneWidget);
  });

  testWidgets('the month switcher moves between months', (tester) async {
    await open(tester);

    await tester.tap(find.byTooltip('Previous month'));
    await settle(tester);
    expect(find.text('July 2026'), findsOneWidget);
    expect(find.text(r'$51.70'), findsWidgets);

    await tester.tap(find.byTooltip('Next month'));
    await settle(tester);
    await tester.tap(find.byTooltip('Next month'));
    await settle(tester);
    expect(find.text('September 2026'), findsOneWidget);
    expect(find.text(l.budget_fresh_heading('September')), findsOneWidget);
  });

  testWidgets('the log says where every figure came from', (tester) async {
    await open(tester);

    await openCard(tester, 'Groceries');
    expect(find.text(l.envelopes_source_SYNCED), findsOneWidget);
    expect(find.text(l.envelopes_source_MANUAL), findsNWidgets(2));
    expect(find.text('big shop'), findsOneWidget);
  });

  testWidgets('quick add opens on the amount and logs an amount alone', (tester) async {
    final (server, _, _) = await open(tester);

    await openCard(tester, 'Groceries');
    await tap(tester, l.envelopes_logSpend);
    expect(find.text(l.envelopes_logTitle('Groceries')), findsOneWidget);
    await tester.enterText(field('Amount'), '12.50');
    await tapVisible(tester, find.widgetWithText(FilledButton, l.envelopes_logIt));

    expect(writes(server), ['POST /api/envelopes/env-2026-08-01-groceries/entries']);
    expect(server.state, 'entry-logged');
    expect(find.text(l.envelopes_logged), findsOneWidget);
    expect(server.served.where((line) => line.contains(household)), isEmpty);
  });

  testWidgets('correcting an entry sends only the note', (tester) async {
    final (server, _, _) = await open(tester, state: 'entry-logged');

    await openCard(tester, 'Groceries');
    await tap(tester, r'$12.50');
    await tap(tester, 'Edit');
    await tester.enterText(field('Note'), 'coffee beans');
    await tapVisible(tester, find.widgetWithText(FilledButton, l.envelopes_logIt));

    expect(writes(server), [
      'PATCH /api/envelopes/env-2026-08-01-groceries/entries/ent-2026-08-20-12-5000',
    ]);
    expect(server.state, 'entry-edited');
    expect(find.text(l.envelopes_entryUpdated), findsOneWidget);
  });

  testWidgets('removing an entry asks, and says the amount goes back', (tester) async {
    final (server, _, _) = await open(tester, state: 'entry-edited');

    await openCard(tester, 'Groceries');
    await tap(tester, r'$12.50');
    await tap(tester, 'Delete');
    expect(find.text(l.envelopes_deleteEntryMessage('Groceries')), findsOneWidget);
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Delete'));

    expect(writes(server), [
      'DELETE /api/envelopes/env-2026-08-01-groceries/entries/ent-2026-08-20-12-5000',
    ]);
    expect(server.state, 'entry-deleted');
  });

  testWidgets('New envelope adds one to the month on screen', (tester) async {
    final (server, _, _) = await open(tester, state: 'entry-deleted');

    await tap(tester, l.budget_newEnvelope);
    await tester.enterText(field('Name'), 'Coffee');
    await tester.enterText(field('Amount'), '40.00');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

    expect(writes(server), ['POST /api/envelopes']);
    expect(server.state, 'envelope-added');
    expect(find.widgetWithText(EnvelopeCard, 'Coffee'), findsOneWidget);
  });

  testWidgets('New envelope can repeat every month; Home has no add button of its own', (
    tester,
  ) async {
    final (server, _, _) = await open(tester, state: 'repeating');
    // Budget's New envelope adds to the month on screen. Home leaves adding to Budget, as on the
    // web (redesign-a.md, Owner decisions, 12).
    await openTab(tester, 'Home');
    expect(find.text(l.budget_newEnvelope), findsNothing);
    await openTab(tester, 'Budget');

    await tap(tester, l.budget_newEnvelope);
    await tapVisible(tester, find.widgetWithText(CheckboxListTile, l.envelopes_repeats));
    await tester.enterText(field('Amount'), '80.00');
    await tester.enterText(field('Name'), 'Pet food');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

    expect(writes(server), ['POST /api/envelopes']);
    expect(server.state, 'repeat-added');
    await openTab(tester, 'Budget');
    expect(find.widgetWithText(EnvelopeCard, 'Pet food'), findsOneWidget);
    expect(
      find.descendant(
        of: find.widgetWithText(EnvelopeCard, 'Pet food'),
        matching: find.text(l.budget_card_everyMonth),
      ),
      findsOneWidget,
    );
  });

  testWidgets('a repeat stops from the month after this one, chosen in its log', (tester) async {
    final (server, _, _) = await open(tester, state: 'repeat-added');

    await openCard(tester, 'Pet food');
    expect(find.text(l.envelopes_repeats), findsOneWidget);
    await tap(tester, l.envelopes_stopRepeating);
    expect(find.text(l.envelopes_stopTitle('Pet food')), findsOneWidget);
    expect(find.text('September 2026'), findsOneWidget);
    await tapVisible(tester, find.widgetWithText(FilledButton, l.envelopes_stopRepeating));

    expect(writes(server), ['POST /api/envelopes/env-2026-08-01-pet-food/stop-repeating']);
    expect(server.state, 'repeat-stopped');
    expect(find.text(l.envelopes_stopped), findsOneWidget);
    await openCard(tester, 'Pet food');
    expect(find.text(l.envelopes_repeatsUntil('August 2026')), findsOneWidget);
  });

  testWidgets('re-amounting sends the amount and the version, never the month', (tester) async {
    final (server, _, _) = await open(tester, state: 'envelope-added');

    await openCard(tester, 'Groceries');
    await tap(tester, 'Edit');
    expect(find.text(l.envelopes_monthFixedHint), findsOneWidget);
    await tester.enterText(field('Amount'), '650.00');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

    expect(writes(server), ['PATCH /api/envelopes/env-2026-08-01-groceries']);
    expect(server.state, 'envelope-edited');
    expect(find.text(l.envelopes_updated), findsOneWidget);
  });

  testWidgets('archive, restore and delete, each confirmed where it should be', (tester) async {
    final (server, _, _) = await open(tester, state: 'envelope-edited');

    await openCard(tester, 'Fuel');
    await tap(tester, 'Archive');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Archive'));
    expect(server.state, 'envelope-archived');

    await tap(tester, l.envelopes_showArchived('2'));
    await tap(tester, 'Holiday');
    await tap(tester, l.envelopes_unarchive);
    expect(server.state, 'envelope-unarchived');

    await openCard(tester, 'Adhoc');
    await tap(tester, 'Delete');
    expect(find.text(l.envelopes_deleteMessage('1')), findsOneWidget);
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Delete'));
    expect(server.state, 'envelope-deleted');

    expect(writes(server), [
      'POST /api/envelopes/env-2026-08-01-fuel/archive',
      'POST /api/envelopes/env-2026-08-01-holiday/unarchive',
      'DELETE /api/envelopes/env-2026-08-01-adhoc',
    ]);
  });

  testWidgets('archived envelopes stay at the bottom, below the bills', (tester) async {
    await open(tester);

    await revealIn(tester, find.text(l.envelopes_showArchived('1')));
    expect(
      tester.getTopLeft(find.text(l.envelopes_showArchived('1'))).dy,
      greaterThan(tester.getTopLeft(find.text(l.budget_bills_heading)).dy),
    );
    expect(find.widgetWithText(EnvelopeCard, 'Holiday'), findsNothing);
  });

  testWidgets('tapping a card opens its log with its actions; nothing is sent', (tester) async {
    final (server, _, _) = await open(tester, state: 'envelope-added');

    await openCard(tester, 'Groceries');
    expect(find.text(l.budget_card_spentOf(r'$282.70', r'$600.00')), findsWidgets);
    for (final action in [l.envelopes_logSpend, 'Edit', 'Archive', 'Delete']) {
      expect(find.text(action), findsOneWidget, reason: action);
    }
    expect(find.text(l.envelopes_stopRepeating), findsNothing, reason: 'it does not repeat');
    await tapVisible(tester, find.byTooltip(l.common_close));
    expect(find.text('big shop'), findsNothing);
    expect(writes(server), isEmpty);
  });

  group("the mascot's one fix", () {
    testWidgets('picks the envelope furthest over, and says no money moves', (tester) async {
      const overspent = {'spent': '250.0000', 'remaining': '-50.0000'};
      await open(
        tester,
        arrange: (server) => server.transform = (path, body) {
          if (path != '/api/envelopes') return null;
          final page = body! as Map<String, Object?>;
          return {
            ...page,
            'content': [
              for (final e in (page['content']! as List<Object?>).cast<Map<String, Object?>>())
                {...e, if (e['id'] == 'env-2026-08-01-adhoc') ...overspent},
            ],
          };
        },
      );

      expect(find.text(l.budget_fix_over('Adhoc', r'$50.00')), findsOneWidget);
      expect(find.text(l.budget_fix_over('Eating Out', r'$11.20')), findsNothing);
      expect(find.text(l.budget_fix_noMoneyMoves), findsOneWidget);
      expect(find.text(l.budget_fix_raise(r'$250.00')), findsOneWidget);
    });

    testWidgets('Raise sends what was spent, this month only; Undo sends the old amount back', (
      tester,
    ) async {
      final bodies = <Object?>[];
      final eatingOut = recordedEnvelope('envelopes', 'envelopes', '2026-08', 'Eating Out');
      final (server, _, _) = await open(
        tester,
        arrange: (server) => server.intercept = (method, uri, body) {
          if (method != 'PATCH' || uri.path != '/api/envelopes/env-2026-08-01-eating-out') {
            return null;
          }
          bodies.add(body);
          final sent = body! as Map<String, Object?>;
          return (
            status: 200,
            body: envelopeAnswer(eatingOut, {
              'amount': sent['amount'],
              'version': (sent['version']! as int) + 1,
            }),
          );
        },
      );

      expect(find.text(l.budget_fix_over('Eating Out', r'$11.20')), findsOneWidget);
      await tap(tester, l.budget_fix_raise(r'$161.20'));

      expect(bodies, [
        {'version': 0, 'amount': '161.2', 'applyTo': 'THIS_MONTH'},
      ]);
      expect(find.text(l.budget_fix_raised('Eating Out', r'$161.20')), findsOneWidget);
      expect(find.text(l.budget_fix_noMoneyMoves), findsNothing, reason: 'one note at a time');

      await tap(tester, l.budget_fix_undo);
      expect(bodies.last, {'version': 1, 'amount': '150.0000', 'applyTo': 'THIS_MONTH'});
      expect(find.text(l.budget_fix_undone('Eating Out', r'$150.00')), findsOneWidget);
      expect(writes(server), [
        'PATCH /api/envelopes/env-2026-08-01-eating-out',
        'PATCH /api/envelopes/env-2026-08-01-eating-out',
      ]);
    });

    test('signing out forgets Leave it, on disk and in memory', () async {
      final server = FixtureServer.load('bills', state: 'plans')
        // The plans recordings end before signing out; the answer is the server's 204.
        ..intercept = (method, uri, body) =>
            uri.path == '/api/auth/logout' ? (status: 204, body: null) : null;
      final phone = TestPhone(server: server)..signedIn('owner');
      final file = File('${phone.supportDirectory.path}/${FixLeftNotifier.fileName}')
        ..writeAsStringSync('env-2026-08-01-eating-out');
      final c = ProviderContainer(overrides: phone.overrides, retry: noRetry);
      addTearDown(c.dispose);
      for (var i = 0; i < 400 && c.read(fixLeftProvider).isEmpty; i++) {
        await Future<void>.delayed(const Duration(milliseconds: 5));
      }
      expect(c.read(fixLeftProvider), ['env-2026-08-01-eating-out']);

      await c.read(sessionProvider.notifier).signOut();

      expect(file.existsSync(), isFalse);
      expect(c.read(fixLeftProvider), isEmpty);
    });

    testWidgets('Leave it hides the note, and only on this phone', (tester) async {
      final (server, _, phone) = await open(tester);

      await tap(tester, l.budget_fix_leave);

      expect(find.text(l.budget_fix_over('Eating Out', r'$11.20')), findsNothing);
      expect(find.text(l.budget_card_overBy(r'$11.20')), findsOneWidget, reason: 'the card stays');
      expect(writes(server), isEmpty);
      // The tap starts a real file write the fake clock doesn't wait for, so read it back once
      // the write has had real time to finish, instead of racing it.
      final file = File('${phone.supportDirectory.path}/${FixLeftNotifier.fileName}');
      final kept = await tester.runAsync(() async {
        for (var i = 0; i < 100; i++) {
          final text = file.existsSync() ? file.readAsStringSync() : '';
          if (text.isNotEmpty) return text;
          await Future<void>.delayed(const Duration(milliseconds: 20));
        }
        return file.existsSync() ? file.readAsStringSync() : '';
      });
      expect(kept, 'env-2026-08-01-eating-out');
    });
  });

  group('a fresh month', () {
    Future<List<String>> repeatWith(
      WidgetTester tester, {
      required bool Function(String id) refuses,
    }) async {
      final repeated = <String>[];
      final (server, _, _) = await open(
        tester,
        arrange: (server) => server.intercept = (method, uri, body) {
          final match = RegExp(r'^/api/envelopes/([^/]+)/repeat$').firstMatch(uri.path);
          if (method != 'POST' || match == null) return null;
          final id = match.group(1)!;
          repeated.add(id);
          return refuses(id)
              ? (status: 409, body: problem(409, 'conflict'))
              : (status: 200, body: <String, Object?>{});
        },
      );
      await tester.tap(find.byTooltip('Next month'));
      await settle(tester);
      expect(find.text(l.budget_fresh_heading('September')), findsOneWidget);
      expect(find.text(l.budget_fresh_had('August', '4')), findsOneWidget);
      await tap(tester, l.budget_fresh_repeatAll('August', '4'));
      expect(writes(server).length, repeated.length);
      return repeated;
    }

    testWidgets('repeats last month in one go', (tester) async {
      final sent = await repeatWith(tester, refuses: (_) => false);

      expect(sent, [
        'env-2026-08-01-adhoc',
        'env-2026-08-01-eating-out',
        'env-2026-08-01-fuel',
        'env-2026-08-01-groceries',
      ]);
      expect(find.text(l.budget_fresh_repeated), findsOneWidget);
    });

    testWidgets('stops at the first refusal and says which were repeated', (tester) async {
      final sent = await repeatWith(tester, refuses: (id) => id.endsWith('fuel'));

      expect(sent, ['env-2026-08-01-adhoc', 'env-2026-08-01-eating-out', 'env-2026-08-01-fuel']);
      expect(find.text(l.budget_fresh_stoppedAt('Fuel', 'Adhoc, Eating Out')), findsOneWidget);
      expect(find.text(l.budget_fresh_repeated), findsNothing);
    });

    testWidgets('a refusal of the first repeats nothing, and says so', (tester) async {
      final sent = await repeatWith(tester, refuses: (_) => true);

      expect(sent, ['env-2026-08-01-adhoc']);
      expect(find.text(l.budget_fresh_stoppedFirst('Adhoc')), findsOneWidget);
    });

    testWidgets('Start from scratch opens a new envelope', (tester) async {
      await open(tester);
      await tester.tap(find.byTooltip('Next month'));
      await settle(tester);

      await tap(tester, l.budget_fresh_scratch);
      expect(find.text(l.envelopes_addTitle), findsWidgets);
    });
  });

  testWidgets("a card's failure stays in its card, and Try again reads it again", (tester) async {
    var fail = true;
    final (server, _, _) = await open(
      tester,
      arrange: (server) => server.intercept = (method, uri, body) =>
          fail && method == 'GET' && uri.path == '/api/periods/2026-08/summary'
          ? (status: 500, body: problem(500, 'internal-error'))
          : null,
    );

    expect(find.text(l.budget_cardError), findsOneWidget);
    expect(find.text(l.budget_free_overLabel), findsNothing);
    // The other cards read on their own.
    expect(find.widgetWithText(EnvelopeCard, 'Groceries'), findsOneWidget);
    expect(find.text(l.budget_bills_none), findsOneWidget);

    fail = false;
    await tap(tester, l.common_retry);
    expect(find.text(l.budget_cardError), findsNothing);
    expect(find.text(l.budget_free_overLabel), findsOneWidget);
    expect(writes(server), isEmpty);
  });

  group('roles', () {
    testWidgets('a VIEWER reads every figure and log, and is offered nothing', (tester) async {
      await open(tester, state: 'envelopes-viewer', who: 'viewer');

      expect(find.text(l.budget_newEnvelope), findsNothing);
      expect(find.text(l.envelopes_add), findsNothing, reason: 'no Add an envelope card');
      // The mascot's two lines, and no buttons.
      expect(find.text(l.budget_fix_over('Eating Out', r'$11.20')), findsOneWidget);
      expect(find.text(l.budget_fix_noMoneyMoves), findsOneWidget);
      expect(find.text(l.budget_fix_raise(r'$161.20')), findsNothing);
      expect(find.text(l.budget_fix_leave), findsNothing);

      await openCard(tester, 'Groceries');
      expect(find.text('big shop'), findsOneWidget);
      for (final action in [l.envelopes_logSpend, 'Edit', 'Archive', 'Delete']) {
        expect(find.text(action), findsNothing, reason: action);
      }
      await tap(tester, 'big shop');
      expect(find.text('Edit'), findsNothing);
    });

    testWidgets('a VIEWER sees a fresh month as a sentence only', (tester) async {
      final august =
          fixtureBody(
                'envelopes',
                state: 'envelopes-viewer',
                path: '/api/envelopes?period=2026-08&includeArchived=true&page=0&size=200',
              )!
              as Map<String, Object?>;
      await open(
        tester,
        state: 'envelopes-viewer',
        who: 'viewer',
        arrange: (server) => server.transform = (path, body) =>
            path == '/api/envelopes' && (body! as Map<String, Object?>)['content'] is List
            ? {...august, 'content': <Object?>[], 'couldRepeat': august['content']}
            : null,
      );

      expect(find.text(l.budget_fresh_heading('August')), findsOneWidget);
      expect(find.text(l.budget_fresh_body), findsOneWidget);
      expect(find.textContaining('Repeat'), findsNothing);
      expect(find.text(l.budget_fresh_scratch), findsNothing);
      expect(find.text(l.envelopes_add), findsNothing);
    });

    testWidgets("a VIEWER's forced write gets the translated 403", (tester) async {
      final (server, container, _) = await open(tester, state: 'envelopes-viewer', who: 'viewer');

      final refusal = await tester.runAsync(
        () => container
            .read(envelopesWriterProvider)
            .logEntry(groceries(container), coffee)
            .then<AppError?>((_) => null, onError: (Object e) => e as AppError),
      );

      expect(refusal?.status, 403);
      expect(errorText(l, refusal!, 'en'), 'Your role in this household is read-only.');
      expect(server.state, 'envelopes-viewer');
    });
  });

  testWidgets("offers last month's single envelopes after the jars", (tester) async {
    final (server, _, _) = await open(
      tester,
      arrange: (server) => server.transform = (path, body) {
        if (path != '/api/envelopes') return null;
        final page = body! as Map<String, Object?>;
        final content = page['content'];
        if (content is! List || content.isEmpty) return null;
        final first = content.first as Map<String, Object?>;
        return {
          ...page,
          'couldRepeat': [
            {...first, 'id': 'gifts-july', 'name': 'Gifts', 'period': '2026-07'},
          ],
        };
      },
    );

    final offer = find.text(l.envelopes_offerAction('Gifts'));
    await revealIn(tester, offer);
    // After the jars: the mascot's fix is the one thing between Still free and the envelopes.
    final jarNote = find.text(l.budget_envelopes_jarNote);
    expect(jarNote, findsOneWidget);
    expect(tester.getTopLeft(offer).dy, greaterThan(tester.getTopLeft(jarNote).dy));
    expect(server.served.where((line) => !line.startsWith('GET ')), isEmpty);
  });

  group('writes are refused before anything is sent', () {
    testWidgets('offline: Log spend says so, and the writer sends nothing', (tester) async {
      final (server, container, _) = await open(tester);
      await openCard(tester, 'Groceries');
      container.read(reachabilityProvider.notifier).record(Reachability.offline);
      await tester.pump();

      await tap(tester, l.envelopes_logSpend);
      expect(find.text(l.envelopes_logTitle('Groceries')), findsNothing);
      expect(find.text(l.offline_write), findsOneWidget);

      expect(
        await attempt(
          tester,
          () => container.read(envelopesWriterProvider).logEntry(groceries(container), coffee),
        ),
        isA<AppError>().having((e) => e.kind, 'kind', AppErrorKind.offline),
      );
      expect(writes(server), isEmpty);
      expect(server.state, 'envelopes');
    });

    testWidgets('offline: Raise says so and sends nothing', (tester) async {
      final (server, container, _) = await open(tester);
      container.read(reachabilityProvider.notifier).record(Reachability.offline);
      await tester.pump();

      await tap(tester, l.budget_fix_raise(r'$161.20'));
      expect(find.text(l.offline_write), findsOneWidget);
      expect(writes(server), isEmpty);
    });

    testWidgets('version unconfirmed: it says why, and nothing is sent', (tester) async {
      final (server, container, _) = await open(tester);
      await openCard(tester, 'Groceries');
      container.read(reachabilityProvider.notifier).unconfirmVersion();
      await tester.pump();

      await tap(tester, l.envelopes_logSpend);
      expect(find.text(l.offline_versionUnconfirmed), findsOneWidget);
      expect(
        await attempt(
          tester,
          () => container.read(envelopesWriterProvider).logEntry(groceries(container), coffee),
        ),
        isA<AppError>(),
      );
      expect(writes(server), isEmpty);
    });
  });
}

/// A write attempted directly, under real time: if the gate failed and the request went out, it
/// completes (or fails) for real and the test says so, instead of hanging on the fake clock.
Future<Object?> attempt(WidgetTester tester, Future<Object?> Function() write) => tester
    .runAsync<Object?>(() => write().then<Object?>((_) => null, onError: (Object error) => error));
