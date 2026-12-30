import 'package:flutter_test/flutter_test.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';

import '../support/bank_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/pair_shape.dart';
import 'golden_harness.dart';

final AppLocalizationsEn _l = AppLocalizationsEn();

/// Moves between the household's own accounts (ADR-0082's 2026-12-30 amendment): the hand pairing's
/// list with the exact other half first and tagged *Same amount*, and *Needs you*'s "Is this a
/// transfer to {account}?". The suggestion route and the matcher's answer are written by hand
/// (`pair_shape.dart`, `bank_shape.dart`); the rest is the demo's recording.
/// `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

final List<Scenario> scenarios = [
  Scenario('pair-sheet-same-amount', [light, dark, large], (tester, v) async {
    final server = FixtureServer.load('demo', state: 'demo')
      ..transform = withPairRows
      ..intercept = ((method, uri, body) => pairSuggestions(method, uri));
    final phone = await pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
    await openTab(tester, 'Transactions');
    await tapVisible(tester, find.text('Overdraft to Everyday Checking').first);
    await tapVisible(tester, find.text(_l.transactions_pair));
    await settle(tester);
    return phone;
  }),

  Scenario('needs-you-is-transfer', bothThemes, (tester, v) async {
    final server = FixtureServer.load('demo', state: 'demo')
      ..bank = BankShape(
        pairs: pairOverview(
          questions: [
            {
              'row': pairRow('overdraft-out', accountName: 'Emergency Fund', amount: '-612.4000'),
              'candidates': [pairRow('overdraft-in', amount: '612.4000')],
              'kind': 'IS_TRANSFER',
            },
          ],
        ),
      ).call;
    final phone = await pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
    await tapText(tester, 'More');
    await tapText(tester, 'Banks');
    await revealIn(tester, find.text('Is this a transfer to Everyday Checking?'));
    return phone;
  }),
];
