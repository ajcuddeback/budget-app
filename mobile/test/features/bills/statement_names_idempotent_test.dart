import 'package:budget_owl/core/auth/token_store.dart';
import 'package:budget_owl/core/http/api_client.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/server/idempotency.dart';
import 'package:budget_owl/core/server/server_address.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/adapters.dart';
import '../../support/bill_match_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// Needs you's two answers that record money carry an `Idempotency-Key` (ADR-0063, #176): Yes to
/// "Was this a payment to {card}?" pays the card, and No to "Was your payment on the 3rd the 19th's?"
/// logs the bank's payment on the debt. A retry after a dropped connection must record it once. The
/// answers that move nothing send none.
void main() {
  final server = (ServerAddress.parse(
    'owl.example.test',
    allowLocalCleartext: false,
  ) as AddressAccepted).address;
  late ScriptedAdapter adapter;

  Future<ProviderContainer> phone() async {
    adapter = ScriptedAdapter((options) async {
      if (options.path == '/api/release-notes') {
        return json(200, {
          'releases': [
            {'version': '0.8.1', 'date': '2026-12-26', 'whatsNew': <String>[], 'fixed': <String>[]},
          ],
        });
      }
      return json(200, {'paymentId': 'pay-2'});
    });
    final tokens = TokenStore(MemorySecureStore());
    await tokens.save('fixture-token-owner', origin: testServerOrigin);
    final api = ApiClient(
      server: server,
      adapter: adapter,
      tokens: tokens,
      onSessionEnded: () {},
      onOutcome: (_) {},
      versionConfirmed: () => true,
      logRequests: false,
    );
    final container = ProviderContainer(overrides: [apiClientProvider.overrideWithValue(api)]);
    addTearDown(container.dispose);
    container.read(reachabilityProvider.notifier)
      ..record(Reachability.reached)
      ..confirmVersion();
    return container;
  }

  String? keyOf(String path) =>
      adapter.requests.singleWhere((r) => r.path == path).headers[idempotencyKeyHeader] as String?;

  final asks = BillMatchInbox.fromJson(
    inbox(marked: false, asked: false, claim: true, cardPayment: true, held: true),
  );

  test('Yes to "Was this a payment to {card}?" sends a key', () async {
    final container = await phone();
    final ask = asks.cardPaymentAsks.single;
    await container.read(statementNamesWriterProvider).payCardFromRow(ask, ask.cards.single.id);
    expect(
      keyOf('/api/card-payments/from-row/${ask.transactionId}'),
      matches(RegExp(r'^[A-Za-z0-9_-]{8,128}$')),
    );
  });

  test('No, this is another one sends a key; Yes, that was it sends none', () async {
    final container = await phone();
    final ask = asks.claimAsks.single;
    final writer = container.read(statementNamesWriterProvider);
    await writer.answerClaim(ask, same: false);
    await writer.answerClaim(ask, same: true);
    expect(
      keyOf('/api/bill-matches/claims/${ask.occurrenceId}/no'),
      matches(RegExp(r'^[A-Za-z0-9_-]{8,128}$')),
    );
    expect(keyOf('/api/bill-matches/claims/${ask.occurrenceId}/yes'), isNull);
  });

  test('Yes, record it sends a key; No, leave the debt as is sends none', () async {
    final container = await phone();
    final ask = asks.heldAsks.single;
    final writer = container.read(statementNamesWriterProvider);
    await writer.answerHeld(ask, record: true);
    await writer.answerHeld(ask, record: false);
    expect(
      keyOf('/api/bill-matches/held/${ask.occurrenceId}/record'),
      matches(RegExp(r'^[A-Za-z0-9_-]{8,128}$')),
    );
    expect(keyOf('/api/bill-matches/held/${ask.occurrenceId}/leave'), isNull);
  });
}
