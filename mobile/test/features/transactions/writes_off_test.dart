import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/transactions/data/transactions_repository.dart';
import 'package:budget_owl/features/transactions/domain/requests.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/ledger.dart';

/// A refused write on the ledger says **why** writes are off — offline, or the server's version not
/// confirmed yet this launch — through `writesOffText`, never a bare "offline" (core 5e0fd95).
void main() {
  final l = AppLocalizationsEn();
  final coffee = TransactionForm(
    accountId: 'acc-0001',
    date: CalendarDate.parse('2026-08-20'),
    direction: Direction.out,
    amount: const ValidAmount('4.50'),
  );

  List<String> writes(FixtureServer server) =>
      server.served.where((line) => !line.startsWith('GET ')).toList();

  for (final (name, cut, sentence) in [
    (
      'version unconfirmed',
      (ReachabilityNotifier r) => r.unconfirmVersion(),
      l.offline_versionUnconfirmed,
    ),
    ('offline', (ReachabilityNotifier r) => r.record(Reachability.offline), l.offline_write),
  ]) {
    testWidgets('$name: Add spending and Move money say so, and nothing is sent', (tester) async {
      final server = FixtureServer.load('demo', state: 'demo');
      final container = await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
      await openTab(tester, 'Transactions');
      cut(container.read(reachabilityProvider.notifier));
      await tester.pump();

      await addSpending(tester);
      expect(find.text(sentence), findsOneWidget);
      expect(find.widgetWithText(AppBar, l.transactions_addSpending), findsNothing);

      await moreAction(tester, l.transfers_move);
      expect(find.text(sentence), findsOneWidget);
      expect(find.widgetWithText(AppBar, l.transfers_addTitle), findsNothing);

      expect(
        await attempt(tester, () => container.read(transactionsWriterProvider).create(coffee)),
        isA<AppError>(),
      );
      expect(writes(server), isEmpty);
      expect(server.state, 'demo');
    });
  }

  testWidgets('a sheet opened before the check failed explains its disabled Save', (tester) async {
    final server = FixtureServer.load('demo', state: 'demo');
    final container = await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
    await openTab(tester, 'Transactions');
    await addSpending(tester);

    container.read(reachabilityProvider.notifier).unconfirmVersion();
    await tester.pump();
    await revealIn(tester, find.widgetWithText(FilledButton, 'Save'));

    expect(
      tester.widget<FilledButton>(find.widgetWithText(FilledButton, 'Save')).onPressed,
      isNull,
    );
    expect(find.text(l.offline_versionUnconfirmed), findsOneWidget);
    expect(writes(server), isEmpty);
  });
}

/// A write attempted directly, under real time: if the gate failed and the request went out, it
/// completes (or fails) for real and the test says so, instead of hanging on the fake clock.
Future<Object?> attempt(WidgetTester tester, Future<Object?> Function() write) => tester
    .runAsync<Object?>(() => write().then<Object?>((_) => null, onError: (Object error) => error));
