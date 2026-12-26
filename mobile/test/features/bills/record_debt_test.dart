import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/requests.dart';
import 'package:budget_owl/features/bills/presentation/record_debt_tile.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../goldens/plans_golden_helpers.dart' show below;
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/plan_link_shape.dart';
import '../plans_harness.dart';

/// "Also record this against {debt}" on every flow that marks a bill paid (#127).
void main() {
  final l = AppLocalizationsEn();
  final label = l.bills_markPaid_recordDebt('Car loan');

  group('the model and the request bodies', () {
    test('a bill reads the debt it pays, and none when the server sends none', () {
      final bill = Bill.fromJson(_bill({'debtId': 'deb-1', 'debtName': 'Car loan'}));
      expect((bill.debtId, bill.debtName), ('deb-1', 'Car loan'));

      final plain = Bill.fromJson(_bill({}));
      expect((plain.debtId, plain.debtName), (null, null));
      final explicit = Bill.fromJson(_bill({'debtId': null, 'debtName': null}));
      expect(explicit.debtId, isNull);
    });

    test('the box is offered where the server says it applies, never for a card (#176, L6)', () {
      final loan = Bill.fromJson(
        _bill({'debtId': 'deb-1', 'debtName': 'Car loan', 'debtPrompt': true}),
      );
      final card = Bill.fromJson(
        _bill({'debtId': 'deb-2', 'debtName': 'Amex', 'debtPrompt': false}),
      );
      final older = Bill.fromJson(_bill({'debtId': 'deb-1', 'debtName': 'Car loan'}));
      expect(RecordDebtTile.offeredFor(loan), isTrue);
      expect(RecordDebtTile.offeredFor(card), isFalse);
      expect(older.debtPrompt, isNull);
      expect(RecordDebtTile.offeredFor(older), isTrue, reason: 'a server a release behind');
    });

    test('the flag is sent only when true', () {
      final day = CalendarDate.parse('2026-08-20');
      expect(markPaidBody(day, paidFromAccountId: 'a'), isNot(contains('recordDebtPayment')));
      expect(
        markPaidBody(day, paidFromAccountId: 'a', recordDebtPayment: true),
        containsPair('recordDebtPayment', true),
      );
      expect(linkPaidBody('t'), isNot(contains('recordDebtPayment')));
      expect(linkPaidBody('t', recordDebtPayment: true), containsPair('recordDebtPayment', true));
      expect(paidBody(actualAmount: '1'), isNot(contains('recordDebtPayment')));
      expect(
        paidBody(actualAmount: '1', paidFromAccountId: 'a', recordDebtPayment: true),
        containsPair('recordDebtPayment', true),
      );
    });
  });

  Future<Plans> bills(
    WidgetTester tester,
    PlanLinkShape shape, {
    bool nextMonth = true,
    void Function(FixtureServer server)? prepare,
  }) => Plans.open(
    tester,
    file: 'bills',
    prepare: (server) {
      shape.on(server);
      prepare?.call(server);
    },
    on: (p) async {
      await p.tap('Budget');
      if (nextMonth) await p.tapTooltip('Next month');
    },
  );

  PlanLinkShape shape() => PlanLinkShape(answerPuts: true);

  Future<void> markPaid(WidgetTester tester, String anchor) =>
      tapVisible(tester, below(tester, find.text('Mark paid'), anchor));

  Future<void> chooseAccount(WidgetTester tester, String account) async {
    await tapVisible(tester, find.byType(DropdownButtonFormField<String>).first);
    await tester.tap(find.textContaining(account).last);
    await settle(tester);
  }

  bool ticked(WidgetTester tester) =>
      tester
          .widget<Checkbox>(
            find.descendant(of: find.byType(CheckboxListTile), matching: find.byType(Checkbox)),
          )
          .value ??
      false;

  testWidgets('Mark paid on a debt bill shows the box ticked, with its hint, and sends it', (
    tester,
  ) async {
    final s = shape();
    await bills(tester, s);

    await markPaid(tester, 'Car payment');
    expect(find.text(label), findsOneWidget);
    expect(find.text(l.bills_markPaid_recordDebtHint('Car loan')), findsOneWidget);
    await chooseAccount(tester, 'Everyday Checking');
    expect(ticked(tester), isTrue);
    await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));

    expect(s.puts.single, containsPair('recordDebtPayment', true));
    expect(s.puts.single, containsPair('paidFromAccountId', 'acc-0001'));
  });

  testWidgets('a payment already logged is said, and the box starts unticked (#113)', (
    tester,
  ) async {
    final s = shape();
    await bills(
      tester,
      s,
      prepare: (server) => server.transform = (path, body) {
        if (path != '/api/bills' || body is! Map<String, Object?>) return null;
        return {
          ...body,
          'content': [
            for (final bill in body['content']! as List<Object?>)
              {
                ...bill! as Map<String, Object?>,
                if ((bill as Map<String, Object?>)['debtId'] != null)
                  'existingPayment': {'amount': '445.0000', 'date': '2026-09-02'},
              },
          ],
        };
      },
    );

    await markPaid(tester, 'Car payment');
    expect(find.text(l.planLink_alreadyLogged(r'$445.00', 'Sep 2, 2026')), findsOneWidget);
    await chooseAccount(tester, 'Everyday Checking');
    expect(ticked(tester), isFalse);
    await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));

    expect(s.puts.single.containsKey('recordDebtPayment'), isFalse);
  });

  testWidgets('unticked, the request carries no flag', (tester) async {
    final s = shape();
    await bills(tester, s);

    await markPaid(tester, 'Car payment');
    await chooseAccount(tester, 'Everyday Checking');
    await tapVisible(tester, find.text(label));
    expect(ticked(tester), isFalse);
    await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));

    expect(s.puts.single.containsKey('recordDebtPayment'), isFalse);
  });

  testWidgets('a bill with no debt never shows the box', (tester) async {
    final s = shape();
    await bills(tester, s, nextMonth: false);

    await markPaid(tester, 'Electricity');
    expect(find.byType(CheckboxListTile), findsNothing);
    await chooseAccount(tester, 'Everyday Checking');
    await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));
    expect(s.puts.single.containsKey('recordDebtPayment'), isFalse);
  });

  testWidgets('the different-amount form has it too, and sends it with the account', (
    tester,
  ) async {
    final s = shape();
    final p = await bills(tester, s);

    await tapVisible(tester, below(tester, find.text('Correct this'), 'Car payment'));
    await p.tap(l.bills_otherAmount);
    expect(find.text(label), findsOneWidget);
    await chooseAccount(tester, 'Everyday Checking');
    await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));

    expect(s.puts.single, containsPair('recordDebtPayment', true));
  });

  testWidgets('with no account and no transaction the box is disabled and unticked', (
    tester,
  ) async {
    final s = shape();
    final p = await bills(
      tester,
      s,
      prepare: (server) => server.transform = (path, body) {
        if (path == '/api/accounts' && body is Map<String, Object?>) {
          return {...body, 'content': <Object?>[], 'totalElements': 0};
        }
        return null;
      },
    );

    await tapVisible(tester, below(tester, find.text('Correct this'), 'Car payment'));
    await p.tap(l.bills_otherAmount);

    expect(find.text(label), findsOneWidget);
    expect(ticked(tester), isFalse);
    expect(tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).onChanged, isNull);
    expect(s.puts, isEmpty);
  });
}

Map<String, Object?> _bill(Map<String, Object?> extra) => {
  'id': 'bil-1',
  'name': 'Car payment',
  'expectedAmount': '342.0000',
  'currency': 'USD',
  'schedule': {'kind': 'MONTHLY', 'dayOfMonth': 5},
  'amountVaries': false,
  'active': true,
  'occurrences': <Object?>[],
  'version': 1,
  ...extra,
};
