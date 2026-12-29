import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/transactions/domain/requests.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/plan_link_shape.dart';

/// "Pays a bill" and "Paycheck" on the entry form, and "Already recorded?" before a new save
/// (#115). The routes are hand-written ([PlanLinkShape]); the ledger is the demo's recording.
void main() {
  final l = AppLocalizationsEn();
  const greenfield = 'row-2026-08-20-acc-0001-out-92.15';

  /// Opens the Transactions tab, answering the plan routes with [shape].
  Future<FixtureServer> ledger(
    WidgetTester tester,
    PlanLinkShape? shape, {
    String state = 'demo',
  }) async {
    final server = FixtureServer.load('demo', state: state);
    shape?.on(server);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'Transactions');
    return server;
  }

  Future<void> openForm(WidgetTester tester) async {
    await tester.ensureVisible(find.text('Everyday Checking •4417'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Everyday Checking •4417'));
    await settle(tester);
    await tester.tap(find.text('Record a transaction'));
    await settle(tester);
  }

  Future<void> fill(WidgetTester tester, {String amount = '4.50', String? payee}) async {
    await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), amount);
    if (payee != null) {
      await tester.enterText(find.widgetWithText(TextFormField, 'Who it was with'), payee);
    }
    // Past the field's own debounce, so the question has been asked and answered.
    await tester.pump(const Duration(seconds: 1));
    await settle(tester);
  }

  /// Scrolls the form (the vertical list, not a text field's own) until [finder] is built, then taps.
  Future<void> tapInForm(WidgetTester tester, Finder finder, {double delta = 200}) async {
    if (finder.evaluate().isEmpty) {
      await tester.scrollUntilVisible(
        finder,
        delta,
        scrollable: find
            .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
            .last,
        maxScrolls: 30,
      );
    }
    await tester.ensureVisible(finder);
    await tester.pumpAndSettle();
    await tester.tap(finder);
    await settle(tester);
  }

  Future<void> save(WidgetTester tester) =>
      tapInForm(tester, find.widgetWithText(FilledButton, 'Save'));

  /// Electricity and Internet near the date; Electricity suggested when [suggestedBy] is set.
  PlanLinkShape electricity({String? suggestedBy, String? debt}) =>
      PlanLinkShape(answerSaves: true)
        ..form = formQuestion(
          bills: [
            billCandidate(billId: 'bil-0004', name: 'Internet', dueDate: '2026-08-25'),
            billCandidate(suggested: suggestedBy != null, suggestedBy: suggestedBy, debtName: debt),
          ],
        );

  group('the field', () {
    testWidgets('is collapsed on "Not linked", and asks for the form as it stands', (tester) async {
      final shape = electricity();
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');

      expect(find.text(l.transactions_paysBill), findsOneWidget);
      expect(find.text(l.transactions_planNone), findsOneWidget);
      // Quiet: no list, no suggestion line, until it is opened.
      expect(find.byType(RadioGroup<String>), findsNothing);
      final asked = shape.formQueries.last;
      expect(asked['direction'], 'OUT');
      expect(asked['accountId'], 'acc-0001');
      expect(asked['payeeName'], 'Corner Kitchen');
      expect(asked['amount'], '4.50');
      expect(asked['currency'], 'USD');
      expect(asked.containsKey('date'), isTrue);
    });

    testWidgets('saving without opening it sends no planLink', (tester) async {
      final shape = electricity();
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');
      await save(tester);

      expect(shape.saves.single.containsKey('planLink'), isFalse);
      expect(find.text(l.transactions_created), findsOneWidget);
    });

    testWidgets('choosing a bill sends planLink with the save, and only that', (tester) async {
      final shape = electricity();
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');

      await tapInForm(tester, find.text(l.transactions_paysBill));
      expect(find.text(l.transactions_planBillHint), findsOneWidget);
      await tapInForm(tester, find.textContaining('Electricity ·'));
      expect(
        find.text(l.transactions_planBillOption('Electricity', 'Aug 18, 2026', r'$92.15')),
        findsOneWidget,
      );
      await save(tester);

      expect(shape.saves.single['planLink'], {'billId': 'bil-0003', 'dueDate': '2026-08-18'});
      expect(shape.saves.single.containsKey('envelopeId'), isFalse);
      expect(find.text(l.transactions_created), findsOneWidget);
    });

    testWidgets('says the loan already had the payment when the link logged none (0.8.2)', (
      tester,
    ) async {
      final shape = electricity()
        ..saveLink = {'debtPaymentRecorded': false, 'debtPaymentSkipped': 'ALREADY_LOGGED'};
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');
      await tapInForm(tester, find.text(l.transactions_paysBill));
      await tapInForm(tester, find.textContaining('Electricity ·'));
      await save(tester);

      expect(find.text(l.transactions_createdLinkedAlreadyLogged), findsOneWidget);
      expect(find.text(l.transactions_created), findsNothing);
    });

    testWidgets('"remember this payee" and the debt option are the existing ones', (tester) async {
      final shape = electricity(debt: 'Car loan');
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');
      await tapInForm(tester, find.text(l.transactions_paysBill));

      // Nothing to remember or record until a bill is chosen.
      expect(find.textContaining('Remember'), findsNothing);
      await tapInForm(tester, find.textContaining('Electricity ·'));
      // What it will do, with the amount and the account (0.8.2).
      await tapInForm(tester, find.textContaining('Remember: Corner Kitchen charges of about'));
      // The debt box starts ticked, as everywhere a bill is marked paid (ADR-0086, 0.8.2).
      expect(
        tester
            .widget<CheckboxListTile>(
              find.widgetWithText(CheckboxListTile, l.planLink_recordDebt('Car loan')),
            )
            .value,
        isTrue,
      );
      await save(tester);

      expect(shape.saves.single['planLink'], {
        'billId': 'bil-0003',
        'dueDate': '2026-08-18',
        'rememberRule': true,
        'recordDebtPayment': true,
      });
    });

    for (final (by, reason) in [
      ('RULE_MATCH', l.planLink_suggestedRule),
      ('NAME_MATCH', l.planLink_suggestedName),
    ]) {
      testWidgets('a suggestion by $by is chosen, the reason is the hint, and it is sent', (
        tester,
      ) async {
        final shape = electricity(suggestedBy: by);
        await ledger(tester, shape);
        await openForm(tester);
        await fill(tester, payee: 'Corner Kitchen');

        expect(
          find.text(l.transactions_planBillOption('Electricity', 'Aug 18, 2026', r'$92.15')),
          findsOneWidget,
        );
        expect(find.text(reason), findsOneWidget);
        expect(find.text(l.transactions_planNone), findsNothing);
        await save(tester);

        expect(shape.saves.single['planLink'], {'billId': 'bil-0003', 'dueDate': '2026-08-18'});
      });
    }

    testWidgets('never on the amount alone: an amount that matches chooses nothing', (
      tester,
    ) async {
      // The server flags the amount and suggests nothing; the phone does not guess from it.
      final shape = PlanLinkShape(answerSaves: true)..form = formQuestion(bills: [billCandidate()]);
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, amount: '92.15', payee: 'Corner Kitchen');

      expect(find.text(l.transactions_planNone), findsOneWidget);
      await save(tester);
      expect(shape.saves.single.containsKey('planLink'), isFalse);
    });

    testWidgets('a suggestion it has no words for is still chosen, with the plain hint', (
      tester,
    ) async {
      final shape = electricity(suggestedBy: 'SOMETHING_NEW');
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');

      expect(
        find.text(l.transactions_planBillOption('Electricity', 'Aug 18, 2026', r'$92.15')),
        findsOneWidget,
      );
      expect(find.text(l.planLink_suggestedRule), findsNothing);
      expect(find.text(l.planLink_suggestedName), findsNothing);
      await tapInForm(tester, find.text(l.transactions_paysBill));
      expect(find.text(l.transactions_planBillHint), findsOneWidget);
    });

    testWidgets('a re-read without the suggestion puts it back on Not linked', (tester) async {
      final shape = electricity(suggestedBy: 'NAME_MATCH');
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');
      expect(find.text(l.planLink_suggestedName), findsOneWidget);

      shape.form = formQuestion(
        bills: [
          billCandidate(billId: 'bil-0004', name: 'Internet', dueDate: '2026-08-25'),
          billCandidate(),
        ],
      );
      final payee = find.widgetWithText(TextFormField, 'Who it was with');
      await tester.scrollUntilVisible(
        payee,
        -200,
        scrollable: find
            .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
            .last,
      );
      await tester.enterText(payee, 'Gr');
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);

      expect(find.text(l.transactions_planNone), findsOneWidget);
      expect(find.text(l.planLink_suggestedName), findsNothing);
      await save(tester);
      expect(shape.saves.single.containsKey('planLink'), isFalse);
    });

    testWidgets('a re-read with another suggestion moves to it', (tester) async {
      final shape = electricity(suggestedBy: 'NAME_MATCH');
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');

      shape.form = formQuestion(
        bills: [
          billCandidate(
            billId: 'bil-0004',
            name: 'Internet',
            dueDate: '2026-08-25',
            suggested: true,
            suggestedBy: 'RULE_MATCH',
          ),
          billCandidate(),
        ],
      );
      await tester.enterText(find.widgetWithText(TextFormField, 'Who it was with'), 'Gr');
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);
      expect(find.text(l.planLink_suggestedRule), findsOneWidget);
      await save(tester);

      expect(shape.saves.single['planLink'], {'billId': 'bil-0004', 'dueDate': '2026-08-25'});
    });

    testWidgets('the person choosing Not linked sticks across a re-read', (tester) async {
      final shape = electricity(suggestedBy: 'NAME_MATCH');
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');

      await tapInForm(tester, find.text(l.transactions_paysBill));
      await tapInForm(tester, find.text(l.transactions_planNone));
      // The reason belongs to a choice made for the person, and this one is theirs.
      expect(find.text(l.planLink_suggestedName), findsOneWidget, reason: 'the row tag only');

      await tester.enterText(find.widgetWithText(TextFormField, 'Who it was with'), 'Co');
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);
      await save(tester);

      expect(shape.saves.single.containsKey('planLink'), isFalse);
    });

    testWidgets('a bill the person chose sticks across a re-read that suggests another', (
      tester,
    ) async {
      final shape = electricity(suggestedBy: 'NAME_MATCH');
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');
      await tapInForm(tester, find.text(l.transactions_paysBill));
      await tapInForm(tester, find.textContaining('Internet ·'));

      shape.form = formQuestion(
        bills: [
          billCandidate(billId: 'bil-0004', name: 'Internet', dueDate: '2026-08-25'),
          billCandidate(suggested: true, suggestedBy: 'RULE_MATCH'),
        ],
      );
      // The remember line names the amount and the account now (0.8.2): longer, so scroll up.
      final payee = find.widgetWithText(TextFormField, 'Who it was with');
      await tester.scrollUntilVisible(
        payee,
        -200,
        scrollable: find
            .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
            .last,
      );
      await tester.enterText(payee, 'Gr');
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);
      await save(tester);

      expect(shape.saves.single['planLink'], {'billId': 'bil-0004', 'dueDate': '2026-08-25'});
    });

    testWidgets('an envelope chosen first means nothing is chosen for the person', (tester) async {
      final shape = PlanLinkShape(answerSaves: true)..form = formQuestion(bills: [billCandidate()]);
      final server = FixtureServer.load('envelopes', state: 'put-in');
      shape.on(server);
      final phone = TestPhone(server: server)..signedIn('owner');
      await pumpApp(tester, phone);
      await openTab(tester, 'Transactions');
      await tapVisible(tester, find.text(l.transactions_add).last);
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);

      await tapVisible(tester, find.text(l.transactions_noEnvelope).last);
      await revealIn(tester, find.text('Eating Out').last);
      await tester.tap(find.text('Eating Out').last);
      await settle(tester);
      expect(find.text(l.transactions_paysBill), findsNothing);

      // The server would now suggest a bill; the person puts the envelope back to none.
      shape.form = formQuestion(bills: [billCandidate(suggested: true, suggestedBy: 'RULE_MATCH')]);
      await tester.enterText(find.widgetWithText(TextFormField, l.transactions_amount), '9.75');
      await tapVisible(tester, find.text('Eating Out').last);
      await revealIn(tester, find.text(l.transactions_noEnvelope).last);
      await tester.tap(find.text(l.transactions_noEnvelope).last);
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);

      expect(find.text(l.transactions_paysBill), findsOneWidget);
      expect(find.text(l.transactions_planNone), findsOneWidget);
      expect(find.text(l.planLink_suggestedRule), findsNothing);
    });

    testWidgets('money in is a Paycheck, chosen by the server, linked by source and date', (
      tester,
    ) async {
      final shape = PlanLinkShape(answerSaves: true)
        ..form = formQuestion(kind: 'INCOME', income: [incomeCandidate(suggested: true)]);
      await ledger(tester, shape);
      await openForm(tester);
      await tapInForm(tester, find.text(l.transactions_directionIn));
      await fill(tester, amount: '3200', payee: 'Corner Kitchen');

      expect(shape.formQueries.last['direction'], 'IN');
      expect(find.text(l.transactions_paycheck), findsOneWidget);
      expect(find.text(l.planLink_suggestedRule), findsOneWidget);
      await save(tester);

      expect(shape.saves.single['planLink'], {
        'incomeSourceId': 'inc-0001',
        'payDate': '2026-08-01',
      });
    });

    testWidgets('a moved date, direction or payee asks again, after a moment', (tester) async {
      final shape = electricity();
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester);
      final before = shape.formQueries.length;

      await tester.enterText(find.widgetWithText(TextFormField, 'Who it was with'), 'Co');
      await tester.pump(const Duration(milliseconds: 100));
      // Still inside the wait: nothing asked yet.
      expect(shape.formQueries.length, before);
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);
      expect(shape.formQueries.length, before + 1, reason: '${shape.formQueries}');
      expect(shape.formQueries.last['payeeName'], 'Co');
    });

    testWidgets('a choice the new list no longer offers is dropped, not carried over', (
      tester,
    ) async {
      final shape = electricity();
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');
      await tapInForm(tester, find.text(l.transactions_paysBill));
      await tapInForm(tester, find.textContaining('Electricity ·'));

      // Money in: the same bills are not what it could pay.
      shape.form = formQuestion(kind: 'INCOME', income: [incomeCandidate()]);
      await tapInForm(tester, find.text(l.transactions_directionIn), delta: -200);
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);
      await save(tester);

      expect(shape.saves.single.containsKey('planLink'), isFalse);
    });

    testWidgets('another currency: the field is not there', (tester) async {
      final shape = PlanLinkShape(answerSaves: true)
        ..form = formQuestion(kind: 'NONE', reason: 'FOREIGN_CURRENCY');
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');

      expect(find.text(l.transactions_paysBill), findsNothing);
      expect(find.text(l.transactions_planNoneNear), findsNothing);
      await save(tester);
      expect(shape.saves.single.containsKey('planLink'), isFalse);
    });

    for (final (name, answer) in [
      ('nothing near the date', formQuestion()),
      ('a kind it does not know', formQuestion(kind: 'SOMETHING_NEW')),
    ]) {
      testWidgets('$name: the field stays, disabled, and says why', (tester) async {
        final shape = PlanLinkShape(answerSaves: true)..form = answer;
        await ledger(tester, shape);
        await openForm(tester);
        await fill(tester, payee: 'Corner Kitchen');

        await tester.ensureVisible(find.text(l.transactions_paysBill));
        expect(find.text(l.transactions_paysBill), findsOneWidget);
        expect(find.text(l.transactions_planNoneNear), findsOneWidget);
        expect(find.text(l.transactions_planLater), findsOneWidget);
        // Nothing to open or choose.
        expect(find.text(l.transactions_planNone), findsNothing);
        await save(tester);
        expect(shape.saves.single.containsKey('planLink'), isFalse);
      });
    }

    testWidgets('a server a release behind: no field, no error, the save works', (tester) async {
      final shape = PlanLinkShape(answerSaves: true); // form null: 404 request-rejected
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');

      expect(find.text(l.transactions_paysBill), findsNothing);
      expect(find.text(l.error_generic), findsNothing);
      await save(tester);
      expect(shape.saves.single.containsKey('planLink'), isFalse);
      expect(find.text(l.transactions_created), findsOneWidget);

      // Learned for this sign-in: the next form does not ask again.
      final asked = shape.formQueries.length;
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');
      expect(shape.formQueries.length, asked);
    });

    testWidgets('any other 404, or a failure, hides the field this time and learns nothing', (
      tester,
    ) async {
      final shape = PlanLinkShape(answerSaves: true);
      final server = await ledger(tester, shape);
      final wasAnswering = server.intercept!;
      var calls = 0;
      server.intercept = (method, uri, body) {
        if (uri.path == '/api/plan-candidates') {
          calls++;
          return (status: 404, body: {'status': 404, 'code': 'not-found'});
        }
        return wasAnswering(method, uri, body);
      };
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');
      expect(find.text(l.transactions_paysBill), findsNothing);
      expect(find.text(l.error_generic), findsNothing);
      final first = calls;
      expect(first, greaterThan(0));

      // Still asked on the next change: a not-found is no proof the route is missing.
      await tester.enterText(find.widgetWithText(TextFormField, 'Who it was with'), 'Gr');
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);
      expect(calls, greaterThan(first));
    });

    testWidgets('a refusal keeps the form filled and says why', (tester) async {
      final shape = electricity()
        ..refuseNext = (
          status: 409,
          body: {'status': 409, 'code': 'conflict', 'title': 'Conflict'},
        );
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, amount: '92.15', payee: 'Corner Kitchen');
      await tapInForm(tester, find.text(l.transactions_paysBill));
      await tapInForm(tester, find.textContaining('Electricity ·'));
      await save(tester);

      // Nothing was saved, and the person has not lost what they typed or chose.
      expect(find.text(l.transactions_created), findsNothing);
      expect(find.text('92.15'), findsOneWidget);
      expect(find.text('Corner Kitchen'), findsOneWidget);
      expect(
        find.text(l.transactions_planBillOption('Electricity', 'Aug 18, 2026', r'$92.15')),
        findsOneWidget,
      );
      // And it can be sent again.
      await save(tester);
      expect(shape.saves, hasLength(2));
      expect(shape.saves.last['planLink'], {'billId': 'bil-0003', 'dueDate': '2026-08-18'});
    });

    testWidgets('a plan-link-not-applicable refusal is said in words', (tester) async {
      final shape = electricity()
        ..refuseNext = (
          status: 422,
          body: {
            'status': 422,
            'code': 'plan-link-not-applicable',
            'title': 'Not applicable',
            'params': {'reason': 'FOREIGN_CURRENCY'},
          },
        );
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');
      await tapInForm(tester, find.text(l.transactions_paysBill));
      await tapInForm(tester, find.textContaining('Electricity ·'));
      await save(tester);

      expect(find.textContaining("can't be linked"), findsOneWidget);
    });

    testWidgets('editing: the patch carries planLink, and a linked row is not offered it', (
      tester,
    ) async {
      final shape = electricity();
      await ledger(tester, shape);
      await tapVisible(tester, find.text('Greenfield Market').first);
      await tapVisible(tester, find.text(l.common_edit));
      await settle(tester);
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);

      expect(find.text(l.transactions_paysBill), findsOneWidget);
      await tapInForm(tester, find.text(l.transactions_paysBill));
      await tapInForm(tester, find.textContaining('Electricity ·'));
      await save(tester);

      expect(shape.saveRequests.single, 'PATCH /api/transactions/$greenfield');
      expect(shape.saves.single, {
        'version': isA<int>(),
        'planLink': {'billId': 'bil-0003', 'dueDate': '2026-08-18'},
      });
      // An edit never asks "Already recorded?".
      expect(shape.duplicateQueries, isEmpty);
    });

    testWidgets('editing: a suggestion is never chosen for the person', (tester) async {
      final shape = electricity(suggestedBy: 'RULE_MATCH');
      await ledger(tester, shape);
      await tapVisible(tester, find.text('Greenfield Market').first);
      await tapVisible(tester, find.text(l.common_edit));
      await settle(tester);
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);

      expect(find.text(l.transactions_paysBill), findsOneWidget);
      expect(find.text(l.transactions_planNone), findsOneWidget);
      expect(find.text(l.planLink_suggestedRule), findsNothing);
    });

    testWidgets('a VIEWER has no form to see it in', (tester) async {
      final shape = electricity();
      final server = FixtureServer.load('demo', state: 'viewer');
      shape.on(server);
      final phone = TestPhone(server: server)..signedIn('viewer');
      await pumpApp(tester, phone);
      await openTab(tester, 'Transactions');
      expect(find.text('Record a transaction'), findsNothing);
      expect(shape.formQueries, isEmpty);
    });
  });

  group('the body', () {
    TransactionForm form({String? envelopeId, Map<String, Object>? link}) => TransactionForm(
      accountId: 'acc-0001',
      date: CalendarDate.parse('2026-08-20'),
      direction: Direction.out,
      amount: const ValidAmount('92.15'),
      envelopeId: envelopeId,
      planLink: link,
    );

    test('planLink and envelopeId are never sent together', () {
      final link = {'billId': 'b', 'dueDate': '2026-08-18'};
      expect(createTransactionBody(form(link: link))['planLink'], link);
      final both = createTransactionBody(form(link: link, envelopeId: 'env-1'));
      expect(both.containsKey('planLink'), isFalse);
      expect(both['envelopeId'], 'env-1');
    });
  });

  group('Already recorded?', () {
    Future<PlanLinkShape> recording(WidgetTester tester, PlanLinkShape shape) async {
      await ledger(tester, shape);
      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');
      return shape;
    }

    testWidgets('lists the matches; Cancel saves nothing and keeps the form', (tester) async {
      final shape = await recording(
        tester,
        PlanLinkShape(answerSaves: true)..duplicates = [duplicateRow()],
      );
      await save(tester);

      expect(find.text(l.transactions_duplicateTitle), findsOneWidget);
      expect(find.textContaining('Aug 19, 2026, Corner Kitchen, '), findsOneWidget);
      expect(find.textContaining('4.50'), findsWidgets);
      final q = shape.duplicateQueries.single;
      expect(q['accountId'], 'acc-0001');
      expect(q['amount'], '-4.50');
      expect(q['payeeName'], 'Corner Kitchen');

      await tapVisible(tester, find.text(l.common_cancel));
      expect(shape.saves, isEmpty);
      expect(find.text('Corner Kitchen'), findsOneWidget);
      expect(find.widgetWithText(FilledButton, 'Save'), findsOneWidget);
    });

    testWidgets('Save anyway saves', (tester) async {
      final shape = await recording(
        tester,
        PlanLinkShape(answerSaves: true)..duplicates = [duplicateRow()],
      );
      await save(tester);
      await tapVisible(tester, find.text(l.transactions_duplicateSaveAnyway));
      await settle(tester);

      expect(shape.saves, hasLength(1));
      expect(find.text(l.transactions_created), findsOneWidget);
    });

    testWidgets('no matches: no question, the save goes ahead', (tester) async {
      final shape = await recording(tester, PlanLinkShape(answerSaves: true)..duplicates = []);
      await save(tester);

      expect(find.text(l.transactions_duplicateTitle), findsNothing);
      expect(shape.saves, hasLength(1));
    });

    testWidgets('a check that fails is no reason not to save', (tester) async {
      final shape = await recording(
        tester,
        PlanLinkShape(answerSaves: true)..duplicatesFail = true,
      );
      await save(tester);

      expect(find.text(l.transactions_duplicateTitle), findsNothing);
      expect(shape.saves, hasLength(1));
      expect(find.text(l.transactions_created), findsOneWidget);
    });

    testWidgets('a server a release behind is asked once, then not again', (tester) async {
      final shape = await recording(tester, PlanLinkShape(answerSaves: true));
      await save(tester);
      expect(shape.saves, hasLength(1));
      expect(shape.duplicateQueries, hasLength(1));

      await openForm(tester);
      await fill(tester, payee: 'Corner Kitchen');
      await save(tester);
      expect(shape.saves, hasLength(2));
      expect(shape.duplicateQueries, hasLength(1));
    });
  });
}
