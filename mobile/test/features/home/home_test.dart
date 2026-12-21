import 'dart:typed_data';

import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:decimal/decimal.dart';
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/home_spending.dart';
import '../../support/net_worth_history_shape.dart';

/// Home, through the widget tree, against what the real API recorded: every card's figures are the
/// endpoint's own to the cent, each card has its empty state, a failed read stays in its card, and
/// each card opens its screen (dashboard.md, Testing notes).
void main() {
  String usd(String wire) => formatMoney(Money.fromWire(wire, 'USD'), 'en');

  Map<String, Object?> body(String file, String state, String path) =>
      fixtureBody(file, state: state, path: path)! as Map<String, Object?>;

  Future<ProviderContainer> openHome(
    WidgetTester tester, {
    String file = 'bills',
    String state = 'plans',
    String who = 'owner',
    DateTime? now,
    HttpClientAdapter Function(FixtureServer server)? wrap,
  }) {
    final server = FixtureServer.load(file, state: state);
    final phone = TestPhone(server: wrap == null ? server : wrap(server))..signedIn(who);
    if (now != null) phone.now = now;
    return pumpApp(tester, phone);
  }

  String location(ProviderContainer container) =>
      container.read(routerProvider).routerDelegate.currentConfiguration.uri.toString();

  /// The card whose heading is [title].
  Finder card(String title) =>
      find.ancestor(of: find.text(title), matching: find.byType(Card)).first;

  Finder inCard(String title, Finder finder) => find.descendant(of: card(title), matching: finder);

  Future<void> reveal(WidgetTester tester, Finder finder) async {
    await revealIn(tester, finder);
    await tester.pumpAndSettle();
  }

  group('navigation', () {
    testWidgets('a signed-in phone lands on Home, the first of five tabs', (tester) async {
      final container = await openHome(tester);

      expect(location(container), '/home');
      final bar = tester.widget<NavigationBar>(find.byType(NavigationBar));
      expect(
        [for (final d in bar.destinations) (d as NavigationDestination).label],
        ['Home', 'Transactions', 'Budget', 'Accounts', 'More'],
      );
      expect(bar.selectedIndex, 0);
    });

    testWidgets('More lists Check-in first', (tester) async {
      await openHome(tester);
      await tester.tap(find.text('More'));
      await settle(tester);

      final titles = [
        for (final tile in tester.widgetList<ListTile>(find.byType(ListTile)))
          if (tile.title case Text(:final data?)) data,
      ];
      expect(titles.first, 'Check-in');
      expect(titles.where((t) => t == 'Check-in'), hasLength(1));
    });
  });

  group("what's left", () {
    const heading = "What's left this month";
    const summary = '/api/periods/2026-08/summary';

    testWidgets("restates the summary's left and still-to-pay, to the cent", (tester) async {
      await openHome(tester);
      final s = body('bills', 'plans', summary);

      expect(inCard(heading, find.text(usd(s['left']! as String))), findsOneWidget);
      expect(
        inCard(
          heading,
          find.text(
            '${usd(s['billsOutstanding']! as String)} of ${usd(s['bills']! as String)} still to pay',
          ),
        ),
        findsOneWidget,
      );
    });

    testWidgets('a month that does not add up is shown negative, never as zero', (tester) async {
      await openHome(tester, file: 'envelopes', state: 'envelopes');
      final left = body('envelopes', 'envelopes', summary)['left']! as String;
      expect(left.startsWith('-'), isTrue);

      expect(inCard(heading, find.text(usd(left))), findsOneWidget);
      expect(inCard(heading, find.text('short this month')), findsOneWidget);
    });

    testWidgets('every term zero: nothing planned for the month yet', (tester) async {
      await openHome(tester, state: 'empty');

      expect(inCard(heading, find.text('Nothing planned for August 2026 yet')), findsOneWidget);
      expect(inCard(heading, find.text(usd('0'))), findsNothing);
    });

    testWidgets('opens Bills & income', (tester) async {
      final container = await openHome(tester);
      await tester.tap(find.text(heading));
      await settle(tester);

      expect(location(container), '/bills');
    });
  });

  group('coming up', () {
    const heading = 'Coming up';

    testWidgets('overdue first, then the next two weeks by date, at most five', (tester) async {
      await openHome(tester);
      await reveal(tester, find.text(heading));

      List<String> lines() => [
        for (final text in tester.widgetList<Text>(inCard(heading, find.byType(Text))))
          if (text.data case final data? when data != heading) data,
      ];
      // Gym on the 17th and Electricity on the 18th are overdue; the 24th, 25th and 31st follow.
      // Rent on 1 September is the sixth, and the card shows five.
      expect(lines(), [
        'Gym',
        'Aug 17, 2026',
        usd('12'),
        'Overdue',
        'Electricity',
        'Aug 18, 2026',
        usd('120'),
        'Overdue',
        'Gym',
        'In 4 days',
        usd('12'),
        'Internet',
        'In 5 days',
        usd('60'),
        'Gym',
        'In 11 days',
        usd('12'),
      ]);
    });

    testWidgets("reads next month's bills when the two weeks cross month end", (tester) async {
      // 25 August: the window ends 7 September, so Rent on the 1st and the car on the 5th show.
      await openHome(tester, now: DateTime.utc(2026, 8, 25, 12));
      await reveal(tester, find.text(heading));

      expect(inCard(heading, find.text('Rent')), findsOneWidget);
      expect(inCard(heading, find.text('In 7 days')), findsOneWidget);
    });

    testWidgets('nothing due: says so', (tester) async {
      await openHome(tester, state: 'empty');
      await reveal(tester, find.text(heading));

      expect(inCard(heading, find.text('Nothing due in the next two weeks')), findsOneWidget);
    });
  });

  group('envelopes', () {
    const heading = 'Envelopes';

    testWidgets('the three with least left for their size, archived left out', (tester) async {
      await openHome(tester, file: 'envelopes', state: 'envelopes');
      await reveal(tester, find.text(heading));

      List<String> names() => [
        for (final text in tester.widgetList<Text>(inCard(heading, find.byType(Text))))
          if (text.data case final data? when data != heading) data,
      ];
      // Eating Out is over (−7%), Groceries 53% left, Adhoc 83%; Fuel is untouched and
      // Holiday is archived.
      expect(names(), [
        'Eating Out',
        'Over by ${usd('11.20')}',
        'Groceries',
        '${usd('317.30')} left of ${usd('600')}',
        'Adhoc',
        '${usd('165.01')} left of ${usd('200')}',
        'All envelopes (4)',
      ]);
    });

    testWidgets('none this month: says which month', (tester) async {
      await openHome(tester);
      await reveal(tester, find.text(heading));

      expect(inCard(heading, find.text('No envelopes for August 2026')), findsOneWidget);
    });

    testWidgets('opens Envelopes', (tester) async {
      final container = await openHome(tester, file: 'envelopes', state: 'envelopes');
      await reveal(tester, find.text(heading));
      await tester.tap(find.text(heading));
      await settle(tester);

      expect(location(container), '/more/envelopes');
    });
  });

  group('accounts', () {
    const heading = 'Accounts';

    testWidgets("each open account's balance as the server sent it, and no total", (tester) async {
      await openHome(tester);
      await reveal(tester, inCard(heading, find.text('All accounts (2)')));

      expect(inCard(heading, find.text('Everyday Checking •4417')), findsOneWidget);
      expect(inCard(heading, find.text(usd('2340'))), findsOneWidget);
      expect(inCard(heading, find.text('Emergency Fund')), findsOneWidget);
      expect(inCard(heading, find.text(usd('0'))), findsOneWidget);
      // 2,340.00 + 0.00 would be the same figure: a total would show it twice.
      expect(find.text(usd('2340')), findsOneWidget);
    });

    testWidgets('no accounts yet', (tester) async {
      await openHome(tester, state: 'empty');
      await reveal(tester, find.text('No accounts yet'));

      expect(inCard(heading, find.text('No accounts yet')), findsOneWidget);
    });

    testWidgets('opens the Accounts tab', (tester) async {
      final container = await openHome(tester);
      await reveal(tester, inCard(heading, find.text('All accounts (2)')));
      await tester.tap(inCard(heading, find.text('All accounts (2)')));
      await settle(tester);

      expect(location(container), '/accounts');
    });
  });

  group('goals', () {
    const heading = 'Goals';

    testWidgets('three open goals, not reached first; archived ones left out', (tester) async {
      await openHome(tester, file: 'goals');
      await reveal(tester, find.text('All goals (3)'));

      double y(String name) => tester.getTopLeft(find.textContaining(name).first).dy;
      expect(y('Japan'), lessThan(y('Emergency fund')));
      expect(y('Emergency fund'), lessThan(y('New laptop')));
      expect(find.textContaining('Wedding gift'), findsNothing);
      expect(inCard(heading, find.text('${usd('890')} of ${usd('3500')}')), findsOneWidget);
    });

    testWidgets('a row opens its goal, by id', (tester) async {
      final container = await openHome(tester, file: 'goals');
      await reveal(tester, find.text('All goals (3)'));
      await tester.tap(find.text('${usd('890')} of ${usd('3500')}'));
      await settle(tester);

      final goals = body('goals', 'plans', '/api/goals?includeArchived=true&page=0&size=200');
      final japan = (goals['content']! as List<Object?>).cast<Map<String, Object?>>().firstWhere(
        (g) => g['name'] == 'Japan',
      );
      expect(location(container), '/more/goals/${japan['id']}');
    });

    testWidgets('no goals yet', (tester) async {
      await openHome(tester, state: 'empty');
      await reveal(tester, find.text('No goals yet'));

      expect(inCard(heading, find.text('No goals yet')), findsOneWidget);
    });
  });

  group('debt', () {
    const heading = 'Debt plan';

    testWidgets("the plan currency's owed, count and debt-free month", (tester) async {
      await openHome(tester, file: 'debt');
      await reveal(tester, find.text(heading));

      final plan = body('debt', 'plans', '/api/debt-plan');
      final group = (plan['currencies']! as List<Object?>).first! as Map<String, Object?>;
      expect(inCard(heading, find.text('${usd(group['owed']! as String)} owed')), findsOneWidget);
      expect(inCard(heading, find.text('3 debts')), findsOneWidget);
      expect(inCard(heading, find.text('Debt-free April 2029')), findsOneWidget);
    });

    testWidgets('opens the debt plan', (tester) async {
      final container = await openHome(tester, file: 'debt');
      await reveal(tester, find.text(heading));
      await tester.tap(find.text(heading));
      await settle(tester);

      expect(location(container), '/more/debt-plan');
    });

    testWidgets('hidden when there is no debt', (tester) async {
      await openHome(tester, state: 'empty');
      await reveal(tester, find.text('No goals yet'));

      expect(find.text(heading), findsNothing);
    });
  });

  group('check-in', () {
    const heading = 'Weekly check-in';
    final friday = DateTime.utc(2026, 8, 21, 12);

    testWidgets("a draft: the categorize step's count, and Continue", (tester) async {
      final container = await openHome(tester, file: 'check-in', state: 'draft', now: friday);

      expect(
        inCard(heading, find.text('Due Sunday. 3 charges waiting on a category.')),
        findsOneWidget,
      );
      await tester.tap(find.widgetWithText(FilledButton, 'Continue'));
      await settle(tester);
      expect(location(container), '/more/check-in');
    });

    testWidgets('not started: Start now', (tester) async {
      await openHome(tester, file: 'check-in', state: 'not-started', now: friday);

      expect(find.widgetWithText(FilledButton, 'Start now'), findsOneWidget);
    });

    testWidgets('a VIEWER is offered Open, not Start', (tester) async {
      await openHome(tester, file: 'check-in', state: 'viewer-draft', who: 'viewer', now: friday);

      expect(find.widgetWithText(FilledButton, 'Open'), findsOneWidget);
      expect(find.text('Continue'), findsNothing);
      expect(find.text('Start now'), findsNothing);
    });

    testWidgets('hidden once the week is completed', (tester) async {
      await openHome(tester, file: 'check-in', state: 'completed', now: friday);

      expect(find.text("What's left this month"), findsOneWidget);
      expect(find.text(heading), findsNothing);
    });
  });

  group("the net worth card's sparkline", () {
    Future<FixtureServer> openWith(
      WidgetTester tester,
      HistoryAnswer Function(String range)? history, {
      String state = 'plans',
    }) async {
      final server = FixtureServer.load('assets', state: state)..history = history;
      await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
      return server;
    }

    Finder sparkline() => find.bySemanticsLabel(RegExp('Net worth over the past year'));

    testWidgets('is one year of the line, named by its two ends', (tester) async {
      final handle = tester.ensureSemantics();
      final server = await openWith(tester, historyShape(crossesZero: true));
      await reveal(tester, find.text('Net worth'));

      expect(server.historyRanges, ['1y']);
      expect(sparkline(), findsOneWidget);
      final said = tester.getSemantics(sparkline()).label;
      expect(said, contains('in January 2026 to'));
      expect(said, contains(r'$2,071.58 in August 2026'));
      expect(said, contains(r'$2,968.42'), reason: 'the first value, below zero');
      // A picture, not a control: it adds no tap target of its own.
      expect(find.byType(MonthsLineChart), findsOneWidget);
      expect(server.misses, isEmpty);
      handle.dispose();
    });

    testWidgets('is left out with fewer than two points', (tester) async {
      final handle = tester.ensureSemantics();
      await openWith(tester, historyShape(onlyToday: true));
      await reveal(tester, find.text('Net worth'));

      expect(sparkline(), findsNothing);
      expect(find.byType(MonthsLineChart), findsNothing);
      expect(find.textContaining(r'Assets $26,211.58'), findsOneWidget);
      handle.dispose();
    });

    testWidgets('is left out without a word on a server a release behind', (tester) async {
      final handle = tester.ensureSemantics();
      await openWith(tester, null);
      await reveal(tester, find.text('Net worth'));

      expect(sparkline(), findsNothing);
      expect(find.textContaining(r'Assets $26,211.58'), findsOneWidget);
      expect(find.text('Try again', skipOffstage: false), findsNothing);
      handle.dispose();
    });

    testWidgets('is left out without a word when the read fails', (tester) async {
      final handle = tester.ensureSemantics();
      await openWith(tester, (range) => (status: 500, body: {'code': 'internal-error'}));
      await reveal(tester, find.text('Net worth'));

      expect(sparkline(), findsNothing);
      expect(find.text(r'$2,071.58'), findsOneWidget);
      expect(find.text('Try again', skipOffstage: false), findsNothing);
      handle.dispose();
    });

    testWidgets('is not asked for while the card is not shown', (tester) async {
      final server = await openWith(tester, historyShape(), state: 'empty');

      expect(server.historyRanges, isEmpty);
    });
  });

  group('cards fail on their own', () {
    testWidgets('a failed read says so in its card only, and Try again reads it', (tester) async {
      late _FailingPath failing;
      await openHome(tester, wrap: (server) => failing = _FailingPath(server, '/api/goals'));
      await reveal(tester, find.text("Couldn't load this."));

      expect(find.text("Couldn't load this."), findsOneWidget);
      expect(inCard('Goals', find.text("Couldn't load this.")), findsOneWidget);
      expect(find.text(usd('2340')), findsOneWidget, reason: 'the accounts card is untouched');

      failing.failing = false;
      await tester.tap(inCard('Goals', find.text('Try again')));
      await settle(tester);
      expect(find.text("Couldn't load this."), findsNothing);
      expect(find.textContaining('Japan'), findsOneWidget);
    });

    testWidgets('a failed check-in read hides its card and nothing else', (tester) async {
      await openHome(
        tester,
        file: 'check-in',
        state: 'draft',
        now: DateTime.utc(2026, 8, 21, 12),
        wrap: (server) => _FailingPath(server, '/api/check-ins/current'),
      );

      expect(find.text('Weekly check-in'), findsNothing);
      expect(find.text("Couldn't load this."), findsNothing);
      expect(find.text("What's left this month"), findsOneWidget);
    });
  });

  group('spending by category', () {
    const heading = 'Spending by category';
    const path = '/api/reports/spending-by-category?from=2026-08&to=2026-08';

    Map<String, Object?> recorded() =>
        fixtureBody('insights', state: 'demo', path: path)! as Map<String, Object?>;

    Map<String, Object?> group(Map<String, Object?> report) =>
        (report['currencies']! as List<Object?>).first! as Map<String, Object?>;

    /// [count] top-level categories, largest first, each with a share: a state the demo does not
    /// reach (it has four), so a test of Home's selection rather than of the recording.
    Map<String, Object?> Function(Map<String, Object?>) manyCategories(
      int count, {
      String last = '10.0000',
    }) => (report) {
      final g = group(report);
      g['categories'] = [
        for (var i = 0; i < count; i++)
          {
            'categoryId': 'cat-$i',
            'name': 'Category $i',
            'archived': false,
            'spending': i == count - 1 ? last : '${(count - i) * 100}.0000',
            'comparedSpending': '0.0000',
            'change': null,
            'share': '0.1000',
            'direct': '0.0000',
            'children': <Object?>[],
          },
      ];
      return report;
    };

    Future<ProviderContainer> openWith(
      WidgetTester tester,
      Map<String, Object?> Function(Map<String, Object?>) change, {
      String file = 'bills',
      String state = 'plans',
    }) async {
      final server = FixtureServer.load(file, state: state);
      serveHomeSpending(server, change: change);
      final phone = TestPhone(server: server)..signedIn('owner');
      final container = await pumpApp(tester, phone);
      await reveal(tester, find.text(heading));
      return container;
    }

    List<double> barWidths(WidgetTester tester) => [
      for (final bar in find.byKey(const Key('spending-bar')).evaluate())
        tester.getSize(find.byWidget(bar.widget)).width,
    ];

    testWidgets("restates Insights' figures to the cent, in the endpoint's order", (tester) async {
      await openHome(tester);
      await reveal(tester, find.text(heading));
      final g = group(recorded());

      expect(
        inCard(heading, find.text('${usd(g['spending']! as String)} spent so far in August 2026')),
        findsOneWidget,
      );
      expect(
        inCard(heading, find.text('July 2026: ${usd(g['comparedSpending']! as String)} in all')),
        findsOneWidget,
      );
      final rows = (g['categories']! as List<Object?>).cast<Map<String, Object?>>();
      double y(String text) => tester.getTopLeft(inCard(heading, find.text(text))).dy;
      for (final row in rows) {
        expect(inCard(heading, find.text(usd(row['spending']! as String))), findsOneWidget);
        expect(inCard(heading, find.text(row['name']! as String)), findsOneWidget);
      }
      expect(y('Bills'), lessThan(y('Groceries')));
      expect(y('Groceries'), lessThan(y('Transport')));
      expect(y('Transport'), lessThan(y('Eating Out')));
      // Children are Insights' to show.
      expect(inCard(heading, find.text('Rent')), findsNothing);
      expect(inCard(heading, find.textContaining('All categories')), findsNothing);
    });

    testWidgets('bar length is the row over the first, and the largest fills the track', (
      tester,
    ) async {
      await openHome(tester);
      await reveal(tester, find.text(heading));
      final rows = (group(recorded())['categories']! as List<Object?>).cast<Map<String, Object?>>();
      final bars = find.byKey(const Key('spending-bar'));
      final track = tester.getSize(
        find.ancestor(of: bars.first, matching: find.byType(SizedBox)).first,
      );
      final widths = barWidths(tester);

      expect(widths, hasLength(4));
      expect(widths.first, closeTo(track.width, 0.01));
      final first = Decimal.parse(rows.first['spending']! as String);
      for (var i = 1; i < rows.length; i++) {
        final ratio = (Decimal.parse(rows[i]['spending']! as String) / first).toDouble();
        expect(widths[i] / track.width, closeTo(ratio, 0.001), reason: rows[i]['name']! as String);
      }
    });

    testWidgets('bars are out of semantics: the row text carries the name and amount', (
      tester,
    ) async {
      final handle = tester.ensureSemantics();
      await openHome(tester);
      await reveal(tester, find.text(heading));

      for (final bar in find.byKey(const Key('spending-bar')).evaluate()) {
        final excluded = find.ancestor(
          of: find.byWidget(bar.widget),
          matching: find.byType(ExcludeSemantics),
        );
        expect(excluded, findsWidgets);
      }
      expect(
        find.bySemanticsLabel(RegExp('Spending by category in August 2026, largest first')),
        findsWidgets,
      );
      handle.dispose();
    });

    testWidgets('shows at most six rows, and All categories (n) opens Insights', (tester) async {
      // The insights recording has every other endpoint Insights reads, for the tap at the end.
      final container = await openWith(tester, manyCategories(8), file: 'insights', state: 'demo');

      expect(inCard(heading, find.textContaining('Category ')), findsNWidgets(6));
      expect(inCard(heading, find.text('Category 6')), findsNothing);
      expect(barWidths(tester), hasLength(6));
      await reveal(tester, find.text('All categories (8)'));
      // Nothing is summed into an "Everything else" row.
      expect(inCard(heading, find.textContaining('Everything else')), findsNothing);
      expect(inCard(heading, find.textContaining('Other')), findsNothing);

      await tester.tap(find.text('All categories (8)'));
      await settle(tester);
      expect(location(container), '/more/insights');
    });

    testWidgets('a small category keeps a bar of at least 2 logical pixels', (tester) async {
      await openWith(tester, manyCategories(3, last: '0.0100'));
      final widths = barWidths(tester);

      expect(widths, hasLength(3));
      expect(widths.last, greaterThanOrEqualTo(2));
      expect(widths.last, lessThan(widths.first / 10));
    });

    testWidgets('a household with spending in another currency says so, and sums nothing', (
      tester,
    ) async {
      await openWith(tester, (report) {
        final g = group(report);
        (report['currencies']! as List<Object?>).add({
          ...g,
          'currency': 'EUR',
          'spending': '5.0000',
        });
        return report;
      });

      expect(inCard(heading, find.text('and spending in 1 other currency')), findsOneWidget);
      // The base currency's own total, not USD plus EUR.
      expect(
        inCard(heading, find.text('${usd('1872.65')} spent so far in August 2026')),
        findsOneWidget,
      );
    });

    testWidgets('with no group in the base currency it shows the first', (tester) async {
      await openWith(tester, (report) {
        report['baseCurrency'] = 'GBP';
        return report;
      });

      expect(
        inCard(heading, find.text('${usd('1872.65')} spent so far in August 2026')),
        findsOneWidget,
      );
    });

    testWidgets('last month is left out when it was zero', (tester) async {
      await openWith(tester, (report) {
        group(report)['comparedSpending'] = '0.0000';
        return report;
      });

      expect(inCard(heading, find.textContaining('in all')), findsNothing);
      expect(inCard(heading, find.textContaining('spent so far')), findsOneWidget);
    });

    testWidgets('uncategorised spending is a line that opens Transactions', (tester) async {
      final container = await openHome(tester);
      await reveal(tester, find.text(heading));
      final text = '${usd('92.15')} needs a category (1)';
      expect(inCard(heading, find.text(text)), findsOneWidget);

      await tester.tap(find.text(text));
      await settle(tester);
      expect(location(container), '/transactions');
    });

    testWidgets('no uncategorised line when nothing needs a category', (tester) async {
      await openWith(tester, (report) {
        group(report)['uncategorised'] = {'spending': '0.0000', 'count': 0};
        return report;
      });

      expect(inCard(heading, find.textContaining('needs a category')), findsNothing);
    });

    testWidgets('a month with no spending says so', (tester) async {
      await openWith(tester, (report) {
        final g = group(report);
        g['categories'] = <Object?>[];
        g['spending'] = '0.0000';
        g['comparedSpending'] = '0.0000';
        g['uncategorised'] = {'spending': '0.0000', 'count': 0};
        return report;
      });

      expect(inCard(heading, find.text('No spending yet in August 2026')), findsOneWidget);
      expect(find.byKey(const Key('spending-bar')), findsNothing);
    });

    testWidgets('only uncategorised spending still shows the headline and the line', (
      tester,
    ) async {
      await openWith(tester, (report) {
        group(report)['categories'] = <Object?>[];
        return report;
      });

      expect(inCard(heading, find.textContaining('spent so far')), findsOneWidget);
      expect(inCard(heading, find.textContaining('needs a category')), findsOneWidget);
      expect(inCard(heading, find.textContaining('No spending yet')), findsNothing);
    });

    testWidgets('the heading opens Insights; a failed read stays in this card', (tester) async {
      final container = await openHome(
        tester,
        file: 'insights',
        state: 'demo',
        wrap: (server) => _FailingPath(server, '/api/reports/spending-by-category'),
      );
      await reveal(tester, find.text("Couldn't load this."));

      expect(inCard(heading, find.text("Couldn't load this.")), findsOneWidget);
      expect(find.text("Couldn't load this."), findsOneWidget);
      expect(find.text("What's left this month"), findsOneWidget);

      await tester.tap(find.text(heading));
      await settle(tester);
      expect(location(container), '/more/insights');
    });

    testWidgets("sits third, after What's left and before Coming up", (tester) async {
      await openHome(tester);
      double y(String title) => tester.getTopLeft(find.text(title)).dy;

      expect(y("What's left this month"), lessThan(y(heading)));
      await reveal(tester, find.text('Coming up'));
      expect(find.text(heading), findsOneWidget);
    });

    testWidgets('pull to refresh reads it again', (tester) async {
      late FixtureServer server;
      await openHome(tester, wrap: (s) => server = s);
      int reads() => server.served.where((l) => l.contains('spending-by-category')).length;
      final before = reads();
      expect(before, greaterThan(0));

      await tester.fling(find.byType(Scrollable).first, const Offset(0, 400), 1000);
      await settle(tester);
      expect(reads(), greaterThan(before));
    });
  });

  testWidgets('a VIEWER sees every card and no write control', (tester) async {
    await openHome(tester, state: 'viewer', who: 'viewer');

    for (final heading in [
      "What's left this month",
      'Spending by category',
      'Coming up',
      'Envelopes',
      'Accounts',
      'Goals',
      'Debt plan',
    ]) {
      await reveal(tester, card(heading));
    }
    expect(find.byType(FloatingActionButton), findsNothing);
    expect(find.text('Mark paid'), findsNothing);
  });

  testWidgets('a VIEWER sees the same spending figures as an owner', (tester) async {
    await openHome(tester, state: 'viewer', who: 'viewer');
    await reveal(tester, find.text('Spending by category'));

    expect(
      inCard('Spending by category', find.text('${usd('1872.65')} spent so far in August 2026')),
      findsOneWidget,
    );
    expect(inCard('Spending by category', find.text('Groceries')), findsOneWidget);
  });
}

/// The fixture server, with one path answering the server's own `500` while [failing] is set.
final class _FailingPath implements HttpClientAdapter {
  _FailingPath(this._server, this._path);

  final FixtureServer _server;
  final String _path;
  bool failing = true;

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    if (failing && options.uri.path == _path) {
      return ResponseBody.fromString(
        '{"type":"about:blank","title":"Internal Server Error","status":500, '
        '"code":"internal-error"}',
        500,
        headers: {
          Headers.contentTypeHeader: ['application/problem+json'],
        },
      );
    }
    return await _server.fetch(options, requestStream, cancelFuture);
  }

  @override
  void close({bool force = false}) => _server.close(force: force);
}
