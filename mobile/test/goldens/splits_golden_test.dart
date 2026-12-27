import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/splits_shape.dart';
import 'golden_harness.dart';

/// Splits and tags (#96): the entry form's split lines and tags, a split row with its tag chips in
/// the ledger, the Tag filter's total, and the Categories page's Tags. The #96 routes are the
/// contract's shapes by hand (`splits_shape.dart`); everything else is the demo's recording.
/// `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

final AppLocalizationsEn _l = AppLocalizationsEn();

const List<Variant> _sheet = [light, dark, large];

TestPhone _phone({
  String file = 'demo',
  String state = 'demo',
  List<Map<String, Object?>> rows = const [],
  HistoryAnswer? Function(String method, Uri uri, Object? body)? answer,
}) {
  final server = FixtureServer.load(file, state: state)
    ..transform = ((path, body) => rows.isEmpty ? null : withRows(path, body, rows))
    ..intercept = ((method, uri, body) =>
        answer?.call(method, uri, body) ?? tagsAnswer(method, uri));
  return TestPhone(server: server)..signedIn('owner');
}

Future<TestPhone> _ledger(
  WidgetTester tester,
  Variant v, {
  List<Map<String, Object?>> rows = const [],
  HistoryAnswer? Function(String method, Uri uri, Object? body)? answer,
}) async {
  final phone = await pumpPhone(tester, v, _phone(rows: rows, answer: answer));
  await openTab(tester, 'Transactions');
  return phone;
}

/// Scrolls the entry sheet's own list: its text fields each hold a Scrollable too, so "the last
/// Scrollable" is not the sheet's.
Future<void> _scrollSheetTo(WidgetTester tester, Finder finder) async {
  await tester.scrollUntilVisible(
    finder,
    200,
    scrollable: find
        .descendant(of: find.byType(ListView).last, matching: find.byType(Scrollable))
        .first,
  );
  await tester.pumpAndSettle();
}

final List<Scenario> scenarios = [
  Scenario('transaction-split', _sheet, (tester, v) async {
    final phone = await _ledger(tester, v);
    await tapVisible(tester, find.byTooltip(_l.shell_addSpending));
    final amount = find.widgetWithText(TextFormField, _l.transactions_amount);
    await tester.enterText(amount, '100');
    await tapVisible(tester, find.widgetWithText(OutlinedButton, _l.transactions_splitStart));
    await tester.enterText(
      find.widgetWithText(TextFormField, _l.transactions_splitAmount('1')),
      '60',
    );
    await tester.enterText(
      find.widgetWithText(TextFormField, _l.transactions_splitAmount('2')),
      '15',
    );
    await tester.pump();
    await _scrollSheetTo(tester, find.text(_l.transactions_splitAddLine));
    return phone;
  }),

  Scenario('transaction-split-adds-up', bothThemes, (tester, v) async {
    final phone = await _ledger(tester, v, rows: [splitRow()]);
    await tapText(tester, 'Harbour Hardware');
    await tapText(tester, _l.common_edit);
    await _scrollSheetTo(tester, find.text(_l.transactions_tagsHint('10')));
    return phone;
  }),

  Scenario('ledger-split-row', [light, dark, large], (tester, v) async {
    final phone = await _ledger(
      tester,
      v,
      rows: [
        splitRow(tags: [tagRef('tag-2', 'reimbursable'), tagRef('tag-1', 'vacation-2027')]),
        splitRow(
          lines: [
            splitLine('a', 'cat-0006', 'Groceries', '-100.0000'),
            splitLine('b', null, null, '-20.0000'),
          ],
          tags: const [],
        )..['id'] = 'row-split-2',
      ],
    );
    // Large text pushes the rows below the fold: bring the split row into view.
    if (v.textScale > 1) {
      await tester.ensureVisible(find.text('Harbour Hardware').first);
      await tester.pumpAndSettle();
    }
    return phone;
  }),

  Scenario('ledger-tag-total', bothThemes, (tester, v) async {
    final phone = await _ledger(
      tester,
      v,
      answer: (method, uri, body) =>
          method == 'GET' &&
              uri.path == '/api/transactions' &&
              uri.queryParameters.containsKey('tagId')
          ? (
              status: 200,
              body: {
                'content': [splitRow()],
                'page': 0,
                'size': 50,
                'totalElements': 4,
                'totalPages': 1,
                'pageTotal': '-120.0000',
                'pageTotalCurrency': 'USD',
                'tagTotal': '-480.2500',
                'tagTotalCurrency': 'USD',
              },
            )
          : null,
    );
    await tester.tap(find.byTooltip(_l.transactions_filterButton));
    await settle(tester);
    await tapVisible(
      tester,
      find.widgetWithText(DropdownButtonFormField<String?>, _l.transactions_tagFilter),
    );
    await tester.tap(find.text('vacation-2027').last);
    await settle(tester);
    await tapText(tester, _l.common_done);
    return phone;
  }),

  Scenario('categories-tags', bothThemes, (tester, v) async {
    final phone = await pumpPhone(tester, v, _phone(file: 'categories', state: 'categories'));
    await tapText(tester, 'More');
    await tapText(tester, 'Categories');
    await revealIn(tester, find.text('vacation-2027'));
    return phone;
  }),
];
