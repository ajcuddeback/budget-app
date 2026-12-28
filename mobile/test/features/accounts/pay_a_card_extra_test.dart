import 'package:budget_owl/features/accounts/domain/card_payment.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/ledger.dart';
import '../../support/pay_a_card_shape.dart';
import '../../support/planned_extras_shape.dart';

/// Pay a card's *Counts toward {Month}'s planned extra* (#172), through the widget tree: the
/// Travel Card's page says which debt a payment into it pays down, and that debt has a planned
/// extra in August. What each test reads is the body the phone sent.
void main() {
  /// The Travel Card pays down debt `deb-0001`, which has $200.00 planned for August.
  Object? travelPaysTheVisa(String path, Object? body) {
    if (path == '/api/accounts/acc-travel-card/card' && body is Map) {
      return {
        ...body as Map<String, Object?>,
        'minimumPayment': '35.0000',
        'paysDebtId': 'deb-0001',
      };
    }
    return body;
  }

  final sent = <Object?>[];

  Future<FixtureServer> open(
    WidgetTester tester, {
    HistoryAnswer? Function(String, Uri, Object?)? answer,
  }) async {
    final extras = PlannedExtrasShape([
      plannedExtraJson(id: 'pex-9', month: '2026-08', amount: '200.0000'),
    ]);
    final server = FixtureServer.load('cards', state: 'card')
      ..transform = travelPaysTheVisa
      ..plannedExtras = extras.answer
      ..intercept = (method, uri, body) {
        if (method == 'POST' && uri.path == '/api/card-payments') {
          sent.add(body);
          return answer?.call(method, uri, body) ??
              paidAnswer([paymentOf('acc-travel-card', '318.4400')], total: '318.4400');
        }
        return answer?.call(method, uri, body);
      };
    sent.clear();
    await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
    await tapVisible(tester, find.text('Transactions').last);
    return server;
  }

  Future<void> tap(WidgetTester tester, String text) => tapVisible(tester, find.text(text).last);

  Future<void> payFromChecking(WidgetTester tester) async {
    await tap(tester, 'Choose an account');
    await tap(tester, 'Everyday Checking •4417');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Record payment'));
  }

  testWidgets('offers the planned extra unticked, and says it was left off', (tester) async {
    await open(tester);

    await moreAction(tester, 'Pay a card');
    await tester.pumpAndSettle();
    expect(find.text("Counts toward August 2026's planned extra"), findsOneWidget);
    expect(tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value, isFalse);
    await payFromChecking(tester);

    expect((sent.single! as Map<String, Object?>)['cards'], [
      {'accountId': 'acc-travel-card', 'amount': '318.44', 'countExtra': false},
    ]);
  });

  testWidgets('ticked, it counts what is left, capped at the payment, and the toast says so', (
    tester,
  ) async {
    await open(
      tester,
      answer: (method, uri, body) => method == 'POST' && uri.path == '/api/card-payments'
          ? paidAnswer([
              paymentOf(
                'acc-travel-card',
                '318.4400',
                extra: {
                  'plannedExtra': {
                    'plannedExtraId': 'pex-9',
                    'month': '2026-08',
                    'part': '200.0000',
                  },
                },
              ),
            ], total: '318.4400')
          : null,
    );

    await moreAction(tester, 'Pay a card');
    await tester.pumpAndSettle();
    await tapVisible(tester, find.byType(CheckboxListTile));
    expect(find.widgetWithText(TextFormField, '200'), findsOneWidget);
    await payFromChecking(tester);

    expect((sent.single! as Map<String, Object?>)['cards'], [
      {
        'accountId': 'acc-travel-card',
        'amount': '318.44',
        'plannedExtraId': 'pex-9',
        'plannedExtraPart': '200',
      },
    ]);
    expect(
      find.text(
        "Paid Travel Card \$318.44.\n\$200.00 counts toward August 2026's planned extra.",
        skipOffstage: false,
      ),
      findsOneWidget,
    );
  });

  test('the body sends the planned extra fields only when the sheet offered one', () {
    final body = cardPaymentsBody(
      fromAccountId: 'acc-1',
      date: '2026-08-20',
      cards: const [
        CardAmount(accountId: 'a', amount: '10.00'),
        CardAmount(accountId: 'b', amount: '20.00', countExtra: false),
        CardAmount(accountId: 'c', amount: '30.00', plannedExtraId: 'p', plannedExtraPart: ' 5 '),
        CardAmount(accountId: 'd', amount: '40.00', plannedExtraId: 'p'),
      ],
    );

    expect(body['cards'], [
      {'accountId': 'a', 'amount': '10.00'},
      {'accountId': 'b', 'amount': '20.00', 'countExtra': false},
      {'accountId': 'c', 'amount': '30.00', 'plannedExtraId': 'p', 'plannedExtraPart': '5'},
      {'accountId': 'd', 'amount': '40.00', 'plannedExtraId': 'p'},
    ]);
  });
}
