import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/features/bills/data/statement_names.dart';

import '../../support/bill_match_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../bills_finders.dart';
import '../plans_harness.dart';

void main() {
  test('names compare without case, spaces or order, and send trimmed', () {
    const volta = StatementNameDraft(matchText: 'VOLTA');
    expect(sameNames([volta], [const StatementNameDraft(matchText: ' volta ')]), isTrue);
    expect(
      sameNames(
        [volta],
        [const StatementNameDraft(matchText: 'VOLTA', matchKind: MatchKind.exact)],
      ),
      isFalse,
    );
    expect(sameNames([volta], const []), isFalse);
    expect(const StatementNameDraft(matchText: ' VOLTA ', accountId: 'a').toJson(), {
      'matchText': 'VOLTA',
      'matchKind': 'CONTAINS',
      'accountId': 'a',
    });
    expect(MatchKind.parse('STARTS_WITH'), MatchKind.startsWith);
    expect(MatchKind.parse('???'), MatchKind.contains);
  });

  test('the inbox reads every reason and the range', () {
    final read = BillMatchInbox.fromJson(inbox());
    expect(read.asksTotal, 1);
    expect(read.asks.single.reason, AskReason.outOfRange);
    expect(read.asks.single.choices.single.dueDate?.iso, '2026-08-01');
    expect(read.marked.single.billName, 'VOLTA');
    for (final (wire, reason) in [
      ('TWO_DATES', AskReason.twoDates),
      ('NO_DATE', AskReason.noDate),
      ('SEVERAL_BILLS', AskReason.severalBills),
    ]) {
      final one = {...(inbox()['asks']! as List).single as Map<String, Object?>, 'reason': wire};
      expect(BillAsk.fromJson(one, 'USD').reason, reason);
    }
  });

  testWidgets('Home counts what was marked in its one line, and Hide clears it', (tester) async {
    final shape = MatchShape(inbox(asked: false));
    final server = FixtureServer.load('check-in', state: 'not-started')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    // One line with the bank's own matches (ADR-0082); no second line for bills.
    await revealIn(tester, find.text('Nightjar Budget matched 1 thing from your bank'));
    expect(find.text('Nightjar Budget marked 1 bill paid'), findsNothing);
    await tapVisible(tester, find.text('Hide'));
    expect(shape.writes.single.$1, 'POST /api/bill-matches/reviewed');
    expect(shape.writes.single.$2, {
      'ids': ['m-1'],
    });
  });

  testWidgets('a bill question is in Needs you, counted on Home, and Mark paid sends its choice', (
    tester,
  ) async {
    final shape = MatchShape(inbox(marked: false));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(tester, find.text(r'Metro Power: $142.10 on Aug 3, 2026'));
    expect(find.text(r'Usually $60.00–$80.00. Is it this bill?'), findsOneWidget);
    expect(find.text('Not this bill'), findsOneWidget);
    // The step's heading counts the bill question with the server's own (#163).
    expect(find.text('2 things to look at'), findsOneWidget);
    await tapVisible(tester, find.text('Mark paid'));
    expect(shape.writes.single.$1, 'POST /api/bill-matches/q-1/mark-paid');
    expect(shape.writes.single.$2, {'billId': 'bil-0002', 'dueDate': '2026-08-01'});
  });

  testWidgets('a debt bill paid above its range asks to count the extra, with two answers (#170)', (
    tester,
  ) async {
    final shape = MatchShape(inbox(marked: false, countExtra: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(
      tester,
      find.text(r"Count the extra $62.10 toward August 2026's planned extra?"),
    );
    expect(
      find.text(r'Metro Power: $142.10 on Aug 3, 2026. Usually $60.00–$80.00.'),
      findsOneWidget,
    );
    expect(find.text('Yes, count it'), findsOneWidget);
    expect(find.text('No, just mark paid'), findsOneWidget);
    expect(find.text('Not this bill'), findsNothing, reason: 'one tap further in');
    await tapVisible(tester, find.text('Other answers'));
    expect(find.text('Not this bill'), findsOneWidget);

    await tapVisible(tester, find.text('Yes, count it'));
    expect(shape.writes.single.$1, 'POST /api/bill-matches/q-1/mark-paid');
    expect(shape.writes.single.$2, {
      'billId': 'bil-0002',
      'dueDate': '2026-08-01',
      'countExtra': true,
    });
  });

  testWidgets('a card payment is asked about in the same Needs you, Yes or No (#172)', (
    tester,
  ) async {
    final shape = MatchShape(inbox(marked: false, asked: false, card: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(
      tester,
      find.text(r"Count the extra $1,350.00 toward August 2026's planned extra?"),
    );
    expect(
      find.text(r'Travel Card: $1,400.00 from Everyday Checking on Aug 12, 2026.'),
      findsOneWidget,
    );
    expect(find.text('No'), findsOneWidget);
    await tapVisible(tester, find.text('Yes, count it'));
    expect(shape.writes.single.$1, 'POST /api/card-payments/tg-visa/count-extra');
    expect(shape.writes.single.$2, {
      'count': true,
      'plannedExtraId': 'pex-7',
      'amount': '1350.0000',
    });
  });

  testWidgets('a viewer reads the card question and has no answers (#172)', (tester) async {
    final shape = MatchShape(inbox(marked: false, asked: false, card: true));
    final server = FixtureServer.load('check-in', state: 'viewer-draft')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('viewer');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(
      tester,
      find.text(r"Count the extra $1,350.00 toward August 2026's planned extra?"),
    );
    expect(find.text('Yes, count it'), findsNothing);
  });

  test('an inbox from a server a release behind has no card questions (#172)', () {
    final read = BillMatchInbox.fromJson(inbox());
    expect(read.cardExtras, isEmpty);
    expect(read.waiting, 1);
    final withCard = BillMatchInbox.fromJson(inbox(card: true));
    expect(withCard.cardExtras.single.transferGroupId, 'tg-visa');
    expect(withCard.waiting, 2);
  });

  testWidgets('a payment to a card kept by hand is asked about, and Yes pays it (#176)', (
    tester,
  ) async {
    final shape = MatchShape(inbox(marked: false, asked: false, cardPayment: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(tester, find.text('Was this a payment to US Bank?'));
    expect(
      find.text(r'US BANK ONLINE PMT: $900.00 from Everyday Checking on Aug 12, 2026.'),
      findsOneWidget,
    );
    expect(find.text('No'), findsOneWidget);
    await tapVisible(tester, find.text('Yes, it paid US Bank'));
    expect(shape.writes.single.$1, 'POST /api/card-payments/from-row/t-cap1');
    expect(shape.writes.single.$2, {'cardId': 'acc-cap1'});
  });

  testWidgets('No says the row is not a card payment (#176)', (tester) async {
    final shape = MatchShape(inbox(marked: false, asked: false, cardPayment: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(tester, find.text('Was this a payment to US Bank?'));
    await tapVisible(tester, find.text('No'));
    expect(shape.writes.single.$1, 'POST /api/card-payments/from-row/t-cap1/not-a-card-payment');
  });

  testWidgets('an early payment is asked about, and Yes names it (#176)', (tester) async {
    final shape = MatchShape(inbox(marked: false, asked: false, claim: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(
      tester,
      find.text(
        r'Was your $1,800.00 payment on Aug 3, 2026 the Aug 19, 2026 payment for Mortgage?',
      ),
    );
    expect(find.text('No, this is another one'), findsOneWidget);
    await tapVisible(tester, find.text('Yes, that was it'));
    expect(shape.writes.single.$1, 'POST /api/bill-matches/claims/occ-1/yes');
    expect(shape.writes.single.$2, {'paymentId': 'pay-1'});
  });

  testWidgets('Yes to a card says what it recorded, and Undo deletes that payment (#176)', (
    tester,
  ) async {
    final shape = MatchShape(inbox(marked: false, asked: false, cardPayment: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(tester, find.text('Was this a payment to US Bank?'));
    await tapVisible(tester, find.text('Yes, it paid US Bank'));
    await revealIn(tester, find.text('Recorded as a payment to US Bank.'));
    await tapVisible(tester, find.widgetWithText(TextButton, 'Undo'));
    expect(shape.writes.last.$1, 'DELETE /api/transfers/tg-cap1');
    await revealIn(tester, find.text('Undone.'));
    expect(find.widgetWithText(TextButton, 'Undo'), findsNothing);
  });

  testWidgets('Yes to an early payment says which date, and Undo takes back the claim (#176)', (
    tester,
  ) async {
    final shape = MatchShape(inbox(marked: false, asked: false, claim: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await tapVisible(tester, find.text('Yes, that was it'));
    await revealIn(tester, find.text('Counted as the Aug 19, 2026 payment.'));
    await tapVisible(tester, find.widgetWithText(TextButton, 'Undo'));
    expect(shape.writes.last.$1, 'DELETE /api/debts/deb-0002/payments/pay-1/claim');
  });

  testWidgets('No says nothing more and offers no Undo (#176)', (tester) async {
    final shape = MatchShape(inbox(marked: false, asked: false, claim: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await tapVisible(tester, find.text('No, this is another one'));
    expect(find.textContaining('Counted as'), findsNothing);
    expect(find.widgetWithText(TextButton, 'Undo'), findsNothing);
  });

  testWidgets('a held bank payment is asked about, and Yes records it (#176)', (tester) async {
    final shape = MatchShape(inbox(marked: false, asked: false, held: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(
      tester,
      find.text(r'Your bank paid Mortgage $1,800.00 on Aug 19, 2026. Record it on Home loan?'),
    );
    expect(
      find.text("Recording it pays Home loan down. Your accounts don't change."),
      findsOneWidget,
    );
    expect(find.text('No, leave the debt as is'), findsOneWidget);
    await tapVisible(tester, find.text('Yes, record it'));
    expect(shape.writes.single.$1, 'POST /api/bill-matches/held/occ-2/record');
  });

  testWidgets('Yes to the held question says where, and Undo deletes that payment (#176)', (
    tester,
  ) async {
    final shape = MatchShape(inbox(marked: false, asked: false, held: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await tapVisible(tester, find.text('Yes, record it'));
    await revealIn(tester, find.text('Recorded on Home loan.'));
    await tapVisible(tester, find.widgetWithText(TextButton, 'Undo'));
    expect(shape.writes.last.$1, 'DELETE /api/debts/deb-0002/payments/pay-held');
    await revealIn(
      tester,
      find.text("Undone. Nightjar Budget won't ask about this payment again."),
    );
    expect(find.widgetWithText(TextButton, 'Undo'), findsNothing);
  });

  testWidgets('No to the held question says it was left, with no Undo (#176)', (tester) async {
    final shape = MatchShape(inbox(marked: false, asked: false, held: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await tapVisible(tester, find.text('No, leave the debt as is'));
    await revealIn(tester, find.text('Left as it is.'));
    expect(find.widgetWithText(TextButton, 'Undo'), findsNothing);
  });

  testWidgets('No leaves the debt as it is (#176)', (tester) async {
    final shape = MatchShape(inbox(marked: false, asked: false, held: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(tester, find.text('No, leave the debt as is'));
    await tapVisible(tester, find.text('No, leave the debt as is'));
    expect(shape.writes.single.$1, 'POST /api/bill-matches/held/occ-2/leave');
  });

  testWidgets('a viewer reads the held question and cannot answer it (#176)', (tester) async {
    final shape = MatchShape(inbox(marked: false, asked: false, held: true));
    final server = FixtureServer.load('check-in', state: 'viewer-draft')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('viewer');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(
      tester,
      find.text(r'Your bank paid Mortgage $1,800.00 on Aug 19, 2026. Record it on Home loan?'),
    );
    expect(find.text('Yes, record it'), findsNothing);
    expect(shape.writes, isEmpty);
  });

  test('an inbox counts the held questions, and an older one has none (#176)', () {
    expect(BillMatchInbox.fromJson(inbox()).heldAsks, isEmpty);
    final read = BillMatchInbox.fromJson(inbox(held: true));
    expect(read.heldAsks.single.debtName, 'Home loan');
    expect(read.waiting, 2);
  });

  test('an inbox counts the card payment questions, and an older one has none (#176)', () {
    expect(BillMatchInbox.fromJson(inbox()).cardPaymentAsks, isEmpty);
    final read = BillMatchInbox.fromJson(inbox(cardPayment: true));
    expect(read.cardPaymentAsks.single.cards.single.name, 'US Bank');
    expect(read.waiting, 2);
  });

  testWidgets('No marks it paid without the extra (#170)', (tester) async {
    final shape = MatchShape(inbox(marked: false, countExtra: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await tapVisible(tester, find.text('No, just mark paid'));
    expect(shape.writes.single.$2, {
      'billId': 'bil-0002',
      'dueDate': '2026-08-01',
      'countExtra': false,
    });
  });

  testWidgets('a viewer reads "Count the extra?" and has no answers (#170)', (tester) async {
    final shape = MatchShape(inbox(marked: false, countExtra: true));
    final server = FixtureServer.load('check-in', state: 'viewer-draft')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('viewer');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(
      tester,
      find.text(r"Count the extra $62.10 toward August 2026's planned extra?"),
    );
    expect(find.text('Yes, count it'), findsNothing);
    expect(find.text('Other answers'), findsNothing);
  });

  test('an older server sends no offer, and the question is the usual one', () {
    final read = BillMatchInbox.fromJson(inbox());
    expect(read.asks.single.countExtra, isNull);
    final offered = BillMatchInbox.fromJson(inbox(countExtra: true)).asks.single.countExtra!;
    expect(offered.plannedExtraId, 'pex-2');
    expect(offered.month, '2026-08');
    expect(offered.debtName, 'Car loan');
  });

  testWidgets('a viewer reads the question and has no answers', (tester) async {
    final shape = MatchShape(inbox(marked: false));
    final server = FixtureServer.load('check-in', state: 'viewer-draft')..intercept = shape.call;
    final phone = TestPhone(server: server)..signedIn('viewer');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(tester, find.text(r'Metro Power: $142.10 on Aug 3, 2026'));
    expect(find.text('Mark paid'), findsNothing);
    expect(find.text('Not this bill'), findsNothing);
  });

  testWidgets('the bill form shows one statement name and sends it after the bill', (tester) async {
    Object? sent;
    final p = await Plans.open(
      tester,
      file: 'bills',
      state: 'bill-added',
      prepare: (server) => server.intercept = (method, uri, body) {
        if (uri.path == '/api/statement-names/preview') {
          return (status: 200, body: {'rows': <Object?>[], 'matched': 0});
        }
        if (uri.path != '/api/bills/bil-0002/statement-names') return null;
        if (method == 'GET') return (status: 200, body: {'names': <Object?>[]});
        sent = body;
        return (status: 200, body: body);
      },
      on: (p) => p.openBills(),
    );

    await tapVisible(tester, more('Phone').first);
    await p.tap('Edit');
    final label = find.text('How it shows on your statement');
    await tester.scrollUntilVisible(
      label,
      200,
      scrollable: find
          .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
          .last,
    );
    await tester.pumpAndSettle();
    final field = find.ancestor(of: label, matching: find.byType(TextField));
    expect(find.text('More options'), findsOneWidget);
    await tester.enterText(field, ' VODAFONE ');
    await p.tap('Save');

    expect(p.writes.where((one) => !one.endsWith('/preview')), [
      'PUT /api/bills/bil-0002/statement-names',
    ]);
    expect(sent, {
      'names': [
        {'matchText': 'VODAFONE', 'matchKind': 'CONTAINS'},
      ],
    });
  });

  testWidgets('the bill form will not resend a name whose kind this app cannot read', (
    tester,
  ) async {
    // A server a release ahead may match in a way this app has no choice for. Sending the list
    // back would quietly turn that name into "contains", so the form refuses and says why.
    final p = await Plans.open(
      tester,
      file: 'bills',
      state: 'bill-added',
      prepare: (server) => server.intercept = (method, uri, body) {
        if (uri.path == '/api/statement-names/preview') {
          return (status: 200, body: {'rows': <Object?>[], 'matched': 0});
        }
        if (uri.path != '/api/bills/bil-0002/statement-names') return null;
        if (method == 'GET') {
          return (
            status: 200,
            body: {
              'names': [
                {'id': 'n1', 'matchKind': 'ENDS_WITH', 'matchText': 'MOBILE', 'accountId': null},
              ],
            },
          );
        }
        return (status: 200, body: body);
      },
      on: (p) => p.openBills(),
    );

    await tapVisible(tester, more('Phone').first);
    await p.tap('Edit');
    final label = find.text('How it shows on your statement');
    await tester.scrollUntilVisible(
      label,
      200,
      scrollable: find
          .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
          .last,
    );
    await tester.pumpAndSettle();
    final field = find.ancestor(of: label, matching: find.byType(TextField));
    await tester.enterText(field, 'VODAFONE');
    await p.tap('Save');

    expect(
      p.writes.where((one) => one.contains('statement-names') && !one.endsWith('/preview')),
      isEmpty,
    );
    expect(
      find.text("This bill has a name this app can't read. Update the app to change its names."),
      findsOneWidget,
    );
  });
}
