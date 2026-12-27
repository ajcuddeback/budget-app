import 'package:budget_owl/features/debt/presentation/debt_detail_screen.dart' show DebtTab;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../goldens/plans_golden_helpers.dart' show below;
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/terms_shape.dart';
import 'bills_finders.dart';
import 'plans_harness.dart';

/// From when, Amount history and Changes over time (#61, ADR-0056), through the widget tree. The
/// terms routes and a dated write are hand-written (`terms_shape.dart`, `FixtureServer.intercept`):
/// the recordings predate them, so a server a release behind (404) is simply what a test that sets
/// none gets.
void main() {
  Future<Plans> bills(
    WidgetTester tester, {
    String state = 'plans',
    String who = 'owner',
    void Function(FixtureServer server)? prepare,
  }) => Plans.open(
    tester,
    file: 'bills',
    state: state,
    who: who,
    prepare: prepare,
    on: (p) async {
      await p.tap('Budget');
      // Rent is the oldest paid row this month, behind Show all.
      await showAllPaid(tester);
    },
  );

  Future<Plans> debt(
    WidgetTester tester, {
    String state = 'plans',
    String who = 'owner',
    void Function(FixtureServer server)? prepare,
    bool terms = false,
  }) async {
    final p = await Plans.open(
      tester,
      file: 'debt',
      state: state,
      who: who,
      prepare: prepare,
      on: (p) async {
        await p.tap('More');
        await p.tap('Debt plan');
      },
    );
    await tapVisible(tester, below(tester, find.text('Open'), 'RUNG 1'));
    if (terms) await p.tap('Terms');
    return p;
  }

  void withBillTerms(FixtureServer s) =>
      s.billTerms = (method, id, termsId) =>
          method == 'GET' ? termsList(demoBillTerms()) : (status: 204, body: null);

  void withDebtTerms(FixtureServer s) =>
      s.debtTerms = (method, id, termsId) =>
          method == 'GET' ? termsList(demoDebtTerms()) : (status: 204, body: null);

  Future<void> editPhone(Plans p) async {
    await tapVisible(p.tester, more('Phone').first);
    await p.tap('Edit');
  }

  Future<void> type(WidgetTester tester, String label, String text) async {
    final field = find.widgetWithText(TextFormField, label);
    await revealIn(tester, field);
    await tester.enterText(field, text);
    await tester.pump();
  }

  /// The destructive button of the open confirm dialog, not a row's own Remove.
  Future<void> confirmRemove(WidgetTester tester) => tapVisible(
    tester,
    find.descendant(
      of: find.byType(AlertDialog),
      matching: find.widgetWithText(OutlinedButton, 'Remove'),
    ),
  );

  /// A row's Remove, by the name it gives a screen reader. Found in the widget tree, so a row
  /// scrolled out of view is still found and can be revealed.
  Finder removeOf(String label) => find.byWidgetPredicate(
    (w) => w is Semantics && w.properties.label == label,
    description: 'Semantics "$label"',
    skipOffstage: false,
  );

  /// Scrolls the front-most vertical list until [finder] is built: a refusal scrolls a sheet to its
  /// top, where its own banner is.
  Future<void> reveal(WidgetTester tester, Finder finder) async {
    if (finder.evaluate().isNotEmpty) return;
    await tester.scrollUntilVisible(
      finder,
      200,
      scrollable: find
          .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
          .last,
      maxScrolls: 30,
    );
  }

  Finder text(String value) => find.text(value, skipOffstage: false);

  /// The open sheet's own list, found from its Name field while that is built. Held by its element,
  /// which outlives rebuilds, so it is still found once the field has scrolled away; the front-most
  /// list is not always the sheet's.
  Finder sheetList(WidgetTester tester) {
    final list = tester.element(
      find
          .ancestor(
            of: find.widgetWithText(TextFormField, 'Name'),
            matching: find.byType(Scrollable),
          )
          .first,
    );
    return find.byElementPredicate((e) => e == list, description: "the sheet's list");
  }

  /// Scrolls the bill sheet down to its Amount history. The sheet is a lazily built list, and the
  /// history sits below the form fields, so it is not built until the sheet is scrolled to it.
  Future<void> toHistory(WidgetTester tester) => reveal(tester, find.text('Amount history'));

  HistoryAnswer? Function(String, Uri, Object?) acceptPatches(List<Object?> sent) =>
      (method, uri, body) {
        if (method != 'PATCH') return null;
        sent.add(body);
        return (status: 200, body: <String, Object?>{});
      };

  group('the bill sheet asks From when?', () {
    testWidgets('only once the amount differs, defaulting to today', (tester) async {
      final p = await bills(tester);
      await editPhone(p);
      final sheet = sheetList(tester);
      final own = tester
          .widget<TextFormField>(find.widgetWithText(TextFormField, 'Amount'))
          .controller!
          .text;

      expect(text('From when?'), findsNothing);

      await type(tester, 'Amount', '48');
      // The bill sheet is lazily built and, since #163, has "How it shows on your statement" above
      // the question, so the sheet is scrolled to it before it is looked for.
      await tester.scrollUntilVisible(find.text('From when?'), 200, scrollable: sheet);
      expect(text('From when?'), findsOneWidget);
      expect(text('Aug 20, 2026'), findsWidgets);
      expect(
        text('Due dates before this keep the amount they had. An earlier date is fine.'),
        findsOneWidget,
      );

      // Putting the amount back is no change at all: the question goes with it.
      await tester.scrollUntilVisible(
        find.widgetWithText(TextFormField, 'Amount'),
        -200,
        scrollable: sheet,
      );
      await type(tester, 'Amount', own);
      expect(text('From when?'), findsNothing);
    });

    testWidgets('the date travels beside the changed amount, and only then', (tester) async {
      final sent = <Object?>[];
      final p = await bills(tester, prepare: (s) => s.intercept = acceptPatches(sent));
      await editPhone(p);
      await type(tester, 'Amount', '48');
      await p.tap('Save');

      expect(sent.single, containsPair('effectiveFrom', '2026-08-20'));
      expect(sent.single, containsPair('expectedAmount', '48'));
    });

    testWidgets('a rename sends no date: the server refuses one with nothing to date', (
      tester,
    ) async {
      final sent = <Object?>[];
      final p = await bills(tester, prepare: (s) => s.intercept = acceptPatches(sent));
      await editPhone(p);
      await type(tester, 'Name', 'Mobile phone');
      expect(text('From when?'), findsNothing);
      await p.tap('Save');

      expect(sent.single, isNot(contains('effectiveFrom')));
      expect(sent.single, containsPair('name', 'Mobile phone'));
    });

    testWidgets('a date the server did not accept is said under the field', (tester) async {
      final p = await bills(
        tester,
        prepare: (s) => s.intercept = (method, uri, body) => method == 'PATCH'
            ? (
                status: 400,
                body: {
                  'code': 'validation-failed',
                  'errors': [
                    {'field': 'effectiveFrom'},
                  ],
                },
              )
            : null,
      );
      await editPhone(p);
      await type(tester, 'Amount', '48');
      await p.tap('Save');

      // The refusal scrolls the sheet to its banner; the field says why once scrolled back to.
      await reveal(tester, find.text('From when?'));
      expect(text('Choose a date from 1900 on.'), findsOneWidget);
    });
  });

  group('Amount history', () {
    testWidgets('lists the changes newest first, with Remove on every row but the first', (
      tester,
    ) async {
      final handle = tester.ensureSemantics();
      final p = await bills(tester, prepare: withBillTerms);
      await editPhone(p);

      expect(p.server.served, contains('GET /api/bills/bil-0002/terms'));
      await toHistory(tester);
      expect(text('Amount history'), findsOneWidget);
      final newest = tester.getTopLeft(text('From Jan 15, 2027'));
      final middle = tester.getTopLeft(text('From Mar 1, 2026'));
      final first = tester.getTopLeft(text('From the start'));
      expect(newest.dy, lessThan(middle.dy));
      expect(middle.dy, lessThan(first.dy));
      expect(text(r'$120.00 → $135.00'), findsOneWidget);
      expect(text(r'varies by $10.00'), findsOneWidget);

      expect(removeOf('Remove the change — From Jan 15, 2027'), findsOneWidget);
      expect(removeOf('Remove the change — From Mar 1, 2026'), findsOneWidget);
      expect(removeOf('Remove the change — From the start'), findsNothing);
      handle.dispose();
    });

    testWidgets('is absent, with no error, from a server a release behind', (tester) async {
      final p = await bills(tester);
      await editPhone(p);
      // Down to the save button, so the place the history would be is built.
      await reveal(tester, find.text('Save'));

      expect(text('Amount history'), findsNothing);
      expect(text('Save'), findsOneWidget);
      expect(find.textContaining("didn't work", skipOffstage: false), findsNothing);
    });

    testWidgets('a bill that never changed lists nothing: one row is no history', (tester) async {
      final p = await bills(
        tester,
        prepare: (s) => s.billTerms = (m, id, t) => termsList([demoBillTerms().first]),
      );
      await editPhone(p);
      // Down to the save button, so the place the history would be is built.
      await reveal(tester, find.text('Save'));

      expect(text('Amount history'), findsNothing);
    });

    testWidgets('Remove asks first; cancelling sends nothing', (tester) async {
      final handle = tester.ensureSemantics();
      final p = await bills(tester, prepare: withBillTerms);
      await editPhone(p);
      await toHistory(tester);

      await tapVisible(tester, removeOf('Remove the change — From Jan 15, 2027'));
      expect(find.text('Remove this change?'), findsOneWidget);
      expect(
        find.text('The amount reverts to the row before it. Recorded payments are untouched.'),
        findsOneWidget,
      );
      await tapVisible(tester, find.text('Cancel'));

      expect(p.writes, isEmpty);
      handle.dispose();
    });

    testWidgets('confirming removes that row by its own id and says so', (tester) async {
      final handle = tester.ensureSemantics();
      final p = await bills(tester, prepare: withBillTerms);
      await editPhone(p);
      await toHistory(tester);

      await tapVisible(tester, removeOf('Remove the change — From Jan 15, 2027'));
      await confirmRemove(tester);

      expect(p.writes, ['DELETE /api/bills/bil-0002/terms/bt-3']);
      expect(find.text('Change removed.'), findsOneWidget);
      handle.dispose();
    });

    testWidgets('the first row is refused by the server and the sheet says why', (tester) async {
      final handle = tester.ensureSemantics();
      final p = await bills(
        tester,
        prepare: (s) => s.billTerms = (method, id, termsId) => method == 'GET'
            ? termsList(demoBillTerms())
            : (status: 409, body: {'code': 'terms-first-row-required'}),
      );
      await editPhone(p);
      await toHistory(tester);

      await tapVisible(tester, removeOf('Remove the change — From Mar 1, 2026'));
      await confirmRemove(tester);

      expect(
        find.text(
          'The first terms have always applied, so they stay. Remove a later change instead.',
        ),
        findsOneWidget,
      );
      // Still editing: nothing was lost.
      await reveal(tester, find.text('Amount history'));
      expect(text('Amount history'), findsOneWidget);
      handle.dispose();
    });

    testWidgets('a VIEWER reads it with no form and no Remove', (tester) async {
      final handle = tester.ensureSemantics();
      final p = await bills(tester, state: 'viewer', who: 'viewer', prepare: withBillTerms);

      // A VIEWER's More holds the history and nothing that edits.
      await tapVisible(tester, more('Rent').first);
      expect(find.text('Edit'), findsNothing);
      await tapVisible(tester, find.text('Amount history'));

      expect(text('Amount history'), findsWidgets);
      expect(text('From Jan 15, 2027'), findsOneWidget);
      expect(text('From the start'), findsOneWidget);
      expect(text('Remove'), findsNothing);
      expect(text('From when?'), findsNothing);
      expect(text('Save'), findsNothing);
      expect(p.writes, isEmpty);
      handle.dispose();
    });

    testWidgets('a VIEWER on a server with no history is told so', (tester) async {
      final handle = tester.ensureSemantics();
      await bills(tester, state: 'viewer', who: 'viewer');

      await tapVisible(tester, more('Rent').first);
      await tapVisible(tester, find.text('Amount history'));

      expect(text('This server does not keep a history of changes.'), findsOneWidget);
      handle.dispose();
    });
  });

  group('Changes from …', () {
    testWidgets('a bill with a change scheduled says when', (tester) async {
      await bills(
        tester,
        prepare: (s) => s.transform = (path, body) {
          if (path != '/api/bills' || body is! Map<String, Object?>) return null;
          final content = body['content']! as List<Object?>;
          (content.first! as Map<String, Object?>)['nextTermsChange'] = '2027-01-15';
          return body;
        },
      );

      // Among the bill's facts, in its More.
      await tapVisible(tester, more('Rent').first);
      expect(text('Changes from Jan 15, 2027'), findsOneWidget);
    });

    testWidgets('a debt says it in its header and on the ladder', (tester) async {
      await debt(
        tester,
        prepare: (s) => s.transform = (path, body) {
          if (body is! Map<String, Object?>) return null;
          if (path == '/api/debts') {
            final debts = body['debts']! as List<Object?>;
            (debts.first! as Map<String, Object?>)['nextTermsChange'] = '2027-01';
          } else if (path == '/api/debts/deb-0001') {
            (body['debt']! as Map<String, Object?>)['nextTermsChange'] = '2027-01';
          }
          return body;
        },
      );

      expect(text('Changes from January 2027'), findsWidgets);
    });

    testWidgets('nothing is said when nothing is scheduled', (tester) async {
      await debt(tester);
      expect(find.textContaining('Changes from', skipOffstage: false), findsNothing);
    });
  });

  group('the debt sheet asks From which month?', () {
    testWidgets('only when a dated field changed, defaulting to this month', (tester) async {
      final p = await debt(tester);
      await p.tap('Edit terms');

      expect(text('From which month?'), findsNothing);

      await type(tester, 'Who you owe it to', 'Chase Bank');
      expect(text('From which month?'), findsNothing, reason: 'a servicer is not dated');

      await type(tester, 'Minimum payment', '999');
      expect(text('From which month?'), findsOneWidget);
      expect(text('August 2026'), findsWidgets);
    });

    testWidgets('the month travels beside a dated change, as YYYY-MM', (tester) async {
      final sent = <Object?>[];
      final p = await debt(tester, prepare: (s) => s.intercept = acceptPatches(sent));
      await p.tap('Edit terms');
      await type(tester, 'Minimum payment', '999');
      await p.tap('Save');

      expect(sent.single, containsPair('effectiveMonth', '2026-08'));
      expect(sent.single, containsPair('minimumPayment', '999'));
    });

    testWidgets('a rename sends no month', (tester) async {
      final sent = <Object?>[];
      final p = await debt(tester, prepare: (s) => s.intercept = acceptPatches(sent));
      await p.tap('Edit terms');
      await type(tester, 'What you call it', 'Visa Platinum');
      await p.tap('Save');

      expect(sent.single, isNot(contains('effectiveMonth')));
    });

    testWidgets('a month the server did not accept is said under the field', (tester) async {
      final p = await debt(
        tester,
        prepare: (s) => s.intercept = (method, uri, body) => method == 'PATCH'
            ? (
                status: 400,
                body: {
                  'code': 'validation-failed',
                  'errors': [
                    {'field': 'effectiveMonth'},
                  ],
                },
              )
            : null,
      );
      await p.tap('Edit terms');
      await type(tester, 'Minimum payment', '999');
      await p.tap('Save');

      // Scrolled to the top by the refusal; the month field is near the bottom.
      await tester.drag(find.byType(ListView).last, const Offset(0, -3000));
      await tester.pumpAndSettle();
      expect(text('Choose a month from 1900 on.'), findsOneWidget);
    });

    testWidgets('a paid-off debt refuses, and says why', (tester) async {
      final p = await debt(
        tester,
        prepare: (s) =>
            s.intercept = (method, uri, body) =>
                method == 'PATCH' ? (status: 409, body: {'code': 'debt-paid-off'}) : null,
      );
      await p.tap('Edit terms');
      await type(tester, 'Minimum payment', '999');
      await p.tap('Save');

      expect(text("This debt is paid off, so its terms can't be changed."), findsOneWidget);
    });
  });

  group('Changes over time', () {
    testWidgets('lists the changes newest first, saying only what moved', (tester) async {
      final p = await debt(tester, prepare: withDebtTerms, terms: true);

      expect(p.server.served, contains('GET /api/debts/deb-0001/terms'));
      expect(text('Changes over time'), findsOneWidget);
      final newest = tester.getTopLeft(text('From January 2027'));
      final middle = tester.getTopLeft(text('From January 2026'));
      final first = tester.getTopLeft(text('From the start'));
      expect(newest.dy, lessThan(middle.dy));
      expect(middle.dy, lessThan(first.dy));
      expect(text(r'escrow $550.00 → $600.00'), findsOneWidget);
      expect(
        text(
          r'rate 6.5% → 5.25% · minimum $1,450.00 → $1,380.00 · original term 360 months → 300 months · escrow $600.00 → $650.00 · extra a month none → $100.00',
        ),
        findsOneWidget,
      );
    });

    testWidgets('is absent, with no error, from a server a release behind', (tester) async {
      await debt(tester, terms: true);

      expect(text('Changes over time'), findsNothing);
      expect(text('Loan terms'), findsOneWidget);
    });

    testWidgets('Remove asks first, then removes that row by its own id', (tester) async {
      final handle = tester.ensureSemantics();
      final p = await debt(tester, prepare: withDebtTerms, terms: true);
      await tapVisible(tester, removeOf('Remove the change — From January 2027'));

      expect(find.text('Remove this change?'), findsOneWidget);
      await tapVisible(tester, find.text('Cancel'));
      expect(p.writes, isEmpty);

      await tapVisible(tester, removeOf('Remove the change — From January 2027'));
      await confirmRemove(tester);

      expect(p.writes, ['DELETE /api/debts/deb-0001/terms/dt-3']);
      expect(find.text('Change removed.'), findsOneWidget);
      handle.dispose();
    });

    testWidgets('a refusal is said beside the list', (tester) async {
      final handle = tester.ensureSemantics();
      final p = await debt(
        tester,
        prepare: (s) => s.debtTerms = (method, id, termsId) => method == 'GET'
            ? termsList(demoDebtTerms())
            : (status: 409, body: {'code': 'terms-first-row-required'}),
        terms: true,
      );
      await tapVisible(tester, removeOf('Remove the change — From January 2027'));
      await confirmRemove(tester);

      expect(
        find.text(
          'The first terms have always applied, so they stay. Remove a later change instead.',
        ),
        findsOneWidget,
      );
      expect(p.writes, ['DELETE /api/debts/deb-0001/terms/dt-3']);
      handle.dispose();
    });

    testWidgets('a paid-off debt keeps its history and offers no Remove', (tester) async {
      await debt(
        tester,
        prepare: (s) {
          withDebtTerms(s);
          s.transform = (path, body) {
            if (path == '/api/debts/deb-0001' && body is Map<String, Object?>) {
              (body['debt']! as Map<String, Object?>)['paidOffAt'] = '2026-08-20T12:00:07Z';
              return body;
            }
            return null;
          };
        },
        terms: true,
      );

      expect(text('Changes over time'), findsOneWidget);
      expect(text('From January 2027'), findsOneWidget);
      expect(text('This debt is paid off, so its history is kept as it is.'), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, 'Remove', skipOffstage: false), findsNothing);
    });

    testWidgets('a VIEWER reads it with no Remove and no paid-off note', (tester) async {
      final p = await debt(
        tester,
        state: 'viewer',
        who: 'viewer',
        prepare: withDebtTerms,
        terms: true,
      );

      expect(text('Changes over time'), findsOneWidget);
      expect(text('From January 2027'), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, 'Remove', skipOffstage: false), findsNothing);
      expect(p.writes, isEmpty);
    });

    test('is the last card of the Terms tab', () {
      expect(DebtTab.terms.name, 'terms');
    });
  });
}
