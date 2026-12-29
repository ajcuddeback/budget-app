import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/bills_month.dart';
import 'package:budget_owl/features/bills/presentation/bills_month_widgets.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../shared/widgets/component_harness.dart';

/// *Paid so far* (bills-and-income.md, 0.9.1): one bar in three parts, each a share of the
/// server's bill total, with its key written out. The web's `bills.page.spec.ts` cases.
void main() {
  BillOccurrence occurrence(int day, OccurrenceStatus status) => BillOccurrence(
    billId: 'b$day',
    dueDate: CalendarDate.parse('2026-08-${day.toString().padLeft(2, '0')}'),
    expectedAmount: '100.0000',
    status: status,
    statusSource: 'MANUAL',
    recorded: status == OccurrenceStatus.paid,
    overdue: false,
    surprising: false,
  );

  Bill bill(int day, OccurrenceStatus status) => Bill(
    id: 'b$day',
    name: 'Bill $day',
    expectedAmount: '100.0000',
    currency: 'USD',
    schedule: Schedule(kind: ScheduleKind.monthly, dayOfMonth: day),
    amountVaries: false,
    active: true,
    occurrences: [occurrence(day, status)],
    mappings: const [],
    version: 0,
  );

  /// Four of eight paid: $800.00 in all, $608.00 still to pay, [overdue] of it late.
  BillsPage page({String overdue = '186.0000', int paid = 4, int count = 8}) => BillsPage(
    content: [
      for (var i = 1; i <= count; i++)
        bill(i, i <= paid ? OccurrenceStatus.paid : OccurrenceStatus.due),
    ],
    total: '800.0000',
    outstanding: '608.0000',
    overdue: overdue,
    currency: 'USD',
  );

  double width(WidgetTester tester, String key) => tester.getSize(find.byKey(Key(key))).width;

  group('paidShares', () {
    test('three shares of the total, together the whole bar', () {
      final shares = paidShares(page())!;
      expect(shares.paid, closeTo(0.24, 1e-9));
      expect(shares.overdue, closeTo(0.2325, 1e-9));
      expect(shares.due, closeTo(0.5275, 1e-9));
    });

    test('nothing overdue: no overdue share', () {
      expect(paidShares(page(overdue: '0.0000'))!.overdue, 0);
    });

    test('a month with no bills draws nothing', () {
      expect(paidShares(page(count: 0, paid: 0)), isNull);
    });

    test('a zero total draws every part empty rather than failing', () {
      final zero = BillsPage(
        content: page().content,
        total: '0.0000',
        outstanding: '0.0000',
        overdue: '0.0000',
        currency: 'USD',
      );
      final shares = paidShares(zero)!;
      expect((shares.overdue, shares.due), (0.0, 0.0));
    });
  });

  testWidgets('the bar, its written key and one label for the bar', (tester) async {
    final semantics = tester.ensureSemantics();
    await pumpComponent(tester, PaidSoFarCard(page: page(), month: 'August 2026'));

    expect(find.text('Paid so far'), findsOneWidget);
    expect(find.text('Paid: 4 of 8'), findsOneWidget);
    expect(find.text(r'Overdue: $186.00'), findsOneWidget);
    expect(find.text(r'Still to pay: $608.00'), findsOneWidget);
    expect(
      find.bySemanticsLabel(r'4 of 8 bills paid in August 2026. $608.00 still to pay.'),
      findsOneWidget,
    );
    // The key's words are read once, through the bar's label.
    expect(find.bySemanticsLabel('Paid: 4 of 8'), findsNothing);

    final whole =
        width(tester, 'paid-part-paid') +
        width(tester, 'paid-part-overdue') +
        width(tester, 'paid-part-due');
    expect(width(tester, 'paid-part-paid') / whole, closeTo(0.24, 0.01));
    expect(width(tester, 'paid-part-overdue') / whole, closeTo(0.2325, 0.01));
    semantics.dispose();
  });

  testWidgets('nothing overdue: the overdue part and its key are left out', (tester) async {
    await pumpComponent(
      tester,
      PaidSoFarCard(
        page: page(overdue: '0.0000'),
        month: 'August 2026',
      ),
    );

    expect(find.textContaining('Overdue'), findsNothing);
    expect(find.byKey(const Key('paid-part-overdue')), findsNothing);
    expect(find.text(r'Still to pay: $608.00'), findsOneWidget);
  });

  testWidgets('a month with no bills: no card at all', (tester) async {
    await pumpComponent(tester, PaidSoFarCard(page: page(count: 0, paid: 0), month: 'August 2026'));

    expect(find.text('Paid so far'), findsNothing);
    expect(find.byKey(const Key('bills-paid-chart')), findsNothing);
  });

  testWidgets('a sliver still to pay after a near-full paid part stays inside the track', (
    tester,
  ) async {
    // The bills screen's case: one dollar of 9,999 outstanding leaves less than a part's least width.
    final sliver = BillsPage(
      content: page().content,
      total: '9999.0000',
      outstanding: '1.0000',
      overdue: '0.0000',
      currency: 'USD',
    );
    await pumpComponent(tester, PaidSoFarCard(page: sliver, month: 'August 2026'));

    expect(tester.takeException(), isNull);
    expect(find.byKey(const Key('paid-part-due')), findsOneWidget);
  });

  testWidgets('dark mode and large type still draw every line', (tester) async {
    await pumpComponent(
      tester,
      PaidSoFarCard(page: page(), month: 'August 2026'),
      dark: true,
      textScale: 2,
    );

    expect(tester.takeException(), isNull);
    expect(find.text(r'Overdue: $186.00'), findsOneWidget);
  });
}
