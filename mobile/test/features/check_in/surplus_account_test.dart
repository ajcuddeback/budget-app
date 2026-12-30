import 'package:flutter_test/flutter_test.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/errors/error_text.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// The surplus's optional "From" account (#88, #89): what is offered, what is preselected, and the
/// body each choice sends. The recordings predate `accountId`, so the answers are given by hand and
/// each test reads what was sent.
void main() {
  /// The week as the server would read it after [sent]: the allocation answered as it was sent.
  Object? answered(Object? body, Map<String, Object?>? sent) {
    if (sent == null || body is! Map<String, Object?>) return null;
    for (final step in (body['steps']! as List<Object?>).cast<Map<String, Object?>>()) {
      if (step['step'] != 'NEXT_WEEK') continue;
      for (final item in (step['items']! as List<Object?>).cast<Map<String, Object?>>()) {
        if (item['itemKey'] != 'alloc') continue;
        item['answer'] = {
          'choice': sent['choice'],
          'debtId': sent['debtId'],
          'goalId': sent['goalId'],
          'accountId': sent['accountId'],
          'amount': {'amount': sent['amount'], 'currency': 'USD'},
          'remember': false,
          'recordDebtPayment': false,
          'byRule': false,
          'version': 0,
        };
      }
    }
    return body;
  }

  Map<String, Object?> account(String id, String name) => {
    'id': id,
    'name': name,
    'type': 'CHECKING',
    'currency': 'USD',
    'openingBalance': '0.0000',
    'openingBalanceDate': '2026-01-01',
    'balance': '100.0000',
    'archived': false,
    'hasTransactions': true,
    'version': 0,
  };

  /// The `mapped` week, open on its last step. [accounts] adds to the one recorded account, and
  /// [keptIn] puts the recorded goal in an account (it is kept in none).
  Future<({FixtureServer server, List<Map<String, Object?>> sent})> openSurplus(
    WidgetTester tester, {
    List<Map<String, Object?>> more = const [],
    String? keptIn,
    String who = 'owner',
    String state = 'mapped',
  }) async {
    final server = FixtureServer.load('check-in', state: state);
    final sent = <Map<String, Object?>>[];
    server.intercept = (method, uri, body) {
      if (method == 'PUT' && uri.path.endsWith('/answers/alloc')) {
        sent.add(body! as Map<String, Object?>);
        return (status: 200, body: <String, Object?>{});
      }
      return null;
    };
    // The two hooks are set apart on purpose: each is a different thing a test may replace.
    // ignore: cascade_invocations
    server.transform = (path, body) {
      if (path == '/api/accounts' && more.isNotEmpty && body is Map<String, Object?>) {
        return {
          ...body,
          'content': [...(body['content']! as List<Object?>), ...more],
        };
      }
      if (path == '/api/goals' && keptIn != null && body is Map<String, Object?>) {
        for (final goal in (body['content']! as List<Object?>).cast<Map<String, Object?>>()) {
          goal['accountId'] = keptIn;
        }
        return body;
      }
      if (path == '/api/check-ins/current') return answered(body, sent.lastOrNull);
      return null;
    };
    final phone = TestPhone(server: server)
      ..signedIn(who)
      ..now = DateTime.utc(2026, 8, 21, 12);
    await pumpApp(tester, phone);
    await tester.tap(find.text('More'));
    await settle(tester);
    await tester.tap(find.text('Check-in'));
    await settle(tester);
    for (final next in ['Next: categorize', 'Next: bills', 'Next: next week']) {
      await tapVisible(tester, find.text(next).last);
    }
    return (server: server, sent: sent);
  }

  Finder choice(String label) => find.textContaining(label).first;

  group('a debt', () {
    testWidgets('exactly one open account in the currency is preselected and sent', (tester) async {
      final t = await openSurplus(tester);

      await tapVisible(tester, choice('Visa'));

      expect(t.sent, [
        {
          'choice': 'DEBT',
          'debtId': 'debt-visa-8823',
          'amount': '63.0000',
          'accountId': 'acc-northbank',
        },
      ]);
      expect(find.text('From', skipOffstage: false), findsOneWidget);
      expect(
        find.textContaining('Northbank', skipOffstage: false),
        findsWidgets,
        reason: 'the picker shows what was preselected',
      );
    });

    testWidgets('with several accounts nothing is preselected: "Choose an account"', (
      tester,
    ) async {
      final t = await openSurplus(tester, more: [account('acc-second', 'Savings pot')]);

      await tapVisible(tester, choice('Visa'));

      expect(t.sent.single.containsKey('accountId'), isFalse, reason: 'the old body');
      expect(find.text('Choose an account', skipOffstage: false), findsOneWidget);
    });

    testWidgets('choosing an account sends the same answer with it, and none sends it without', (
      tester,
    ) async {
      final t = await openSurplus(tester, more: [account('acc-second', 'Savings pot')]);
      await tapVisible(tester, choice('Visa'));

      await tapVisible(tester, find.text('Choose an account', skipOffstage: false));
      await tapVisible(tester, find.text('Savings pot').last);

      expect(t.sent.last, {
        'choice': 'DEBT',
        'debtId': 'debt-visa-8823',
        'amount': '63.0000',
        'accountId': 'acc-second',
        'version': 0, // replacing the answer, at its version
      });

      await tapVisible(tester, find.text('Savings pot').last);
      await tapVisible(tester, find.text('Choose an account', skipOffstage: false).last);

      expect(t.sent.last.containsKey('accountId'), isFalse);
    });
  });

  group('a goal', () {
    testWidgets('kept in no account offers no picker and sends no account', (tester) async {
      final t = await openSurplus(tester);

      await tapVisible(tester, choice('Emergency fund'));

      expect(t.sent, [
        {'choice': 'GOAL', 'goalId': 'goal-emergency-fund', 'amount': '63.0000'},
      ]);
      expect(find.text('From', skipOffstage: false), findsNothing);
      expect(find.text('Choose an account', skipOffstage: false), findsNothing);
    });

    testWidgets('kept in an account is offered the same picker, and preselects the one', (
      tester,
    ) async {
      final t = await openSurplus(tester, keptIn: 'acc-northbank');

      await tapVisible(tester, choice('Emergency fund'));

      expect(t.sent.single['accountId'], 'acc-northbank');
      expect(find.text('From', skipOffstage: false), findsOneWidget);
    });
  });

  testWidgets('a roll-over never carries an account', (tester) async {
    final t = await openSurplus(tester);

    await tapVisible(tester, find.text('Roll it into next week'));

    expect(t.sent, [
      {'choice': 'ROLL_OVER', 'amount': '63.0000'},
    ]);
    expect(find.text('From', skipOffstage: false), findsNothing);
  });

  testWidgets('a VIEWER is offered no picker', (tester) async {
    await openSurplus(tester, who: 'viewer', state: 'viewer-draft', keptIn: 'acc-northbank');

    expect(find.text('From', skipOffstage: false), findsNothing);
    expect(find.text('Choose an account', skipOffstage: false), findsNothing);
  });

  group('the new refusals are said in words, not codes', () {
    final l = AppLocalizationsEn();
    for (final (code, status, said) in [
      (
        'transaction-recorded-by-debt-payment',
        409,
        "A debt payment recorded this transaction, so it can't be linked to anything else.",
      ),
      (
        'transaction-recorded-by-goal',
        409,
        "A goal recorded this transaction, so it can't be linked to anything else.",
      ),
      (
        'debt-payment-transaction-linked',
        409,
        "This payment's transaction is matched to your bank, so it can't change here.",
      ),
      ('validation-failed.needs-paid-from', 400, 'Choose the account it was paid from first.'),
      (
        'validation-failed.not-a-withdrawal',
        400,
        'Into an account is only for money taken out of a goal.',
      ),
    ]) {
      test(code, () {
        final parts = code.split('.');
        final error = AppError.fromProblem(status, {
          'code': parts.first,
          if (parts.length > 1) 'params': {'reason': parts[1]},
        });
        expect(errorText(l, error, 'en_US'), said);
      });
    }
  });
}
