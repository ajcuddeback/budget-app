import 'dart:typed_data';

import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/shared/widgets/hero_card.dart';
import 'package:budget_owl/shared/widgets/jar.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:decimal/decimal.dart';
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/bank_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/home_spending.dart';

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
    void Function(FixtureServer server)? prepare,
  }) {
    final server = FixtureServer.load(file, state: state);
    prepare?.call(server);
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

  group('the hero', () {
    const summary = '/api/periods/2026-08/summary';

    Finder sentence(String text) => find.textContaining(text, findRichText: true);

    testWidgets('greets by first name and the date, and says what is still free', (tester) async {
      await openHome(tester);
      final s = body('bills', 'plans', summary);

      expect(find.byType(HeroCard), findsOneWidget);
      expect(find.text('Good afternoon, Ada · Thursday, August 20'), findsOneWidget);
      expect(
        sentence("You're covered for August, with ${usd(s['left']! as String)} still free."),
        findsOneWidget,
      );
      expect(find.text('11 days to go.'), findsOneWidget);
      expect(
        find.text('${usd(s['billsOutstanding']! as String)} of ${usd(s['bills']! as String)}'),
        findsOneWidget,
      );
    });

    testWidgets('a month that does not add up is over plan, never zero', (tester) async {
      await openHome(tester, file: 'envelopes', state: 'envelopes');
      final left = body('envelopes', 'envelopes', summary)['left']! as String;
      expect(left.startsWith('-'), isTrue);

      expect(sentence('August is over plan by ${usd(left.substring(1))}.'), findsOneWidget);
    });

    testWidgets('every term zero: nothing planned, and Add a paycheck opens Bills', (tester) async {
      final container = await openHome(
        tester,
        prepare: (server) => server.transform = (path, body) => path == summary
            ? {
                ...body! as Map<String, Object?>,
                for (final term in ['income', 'bills', 'left', 'committed']) term: '0.0000',
              }
            : body,
      );

      expect(sentence('Nothing planned for August yet.'), findsOneWidget);
      expect(
        find.text('Bills, envelopes, debt payments and goals are already counted.'),
        findsNothing,
      );
      await tester.tap(find.widgetWithText(FilledButton, 'Add a paycheck'));
      await settle(tester);
      expect(location(container), '/bills');
    });

    testWidgets('the evening and the last day of the month', (tester) async {
      await openHome(tester, now: DateTime.utc(2026, 8, 31, 20));

      expect(find.textContaining('Good evening, Ada'), findsOneWidget);
      expect(find.text('Last day of August.'), findsOneWidget);
    });
  });

  group('needs you', () {
    testWidgets('the first three questions, the count, and See all', (tester) async {
      final handle = tester.ensureSemantics();
      final container = await openHome(tester);
      await reveal(tester, find.text('See all'));

      // The demo's one charge that needs a category is counted with the rest.
      expect(find.bySemanticsLabel(RegExp(r'\b5 open')), findsOneWidget);
      expect(find.text("It's paid"), findsNWidgets(3));
      expect(find.text('Everything else is handled.'), findsOneWidget);
      await tester.tap(find.text('See all'));
      await settle(tester);
      expect(location(container), '/more/needs-you');
      handle.dispose();
    });
  });

  group('coming up', () {
    const heading = 'Coming up';

    /// The card's words, less the avatars' initials.
    List<String> lines(WidgetTester tester) {
      final initials = tester
          .widgetList<Text>(
            find.descendant(of: find.byType(PayeeAvatar), matching: find.byType(Text)),
          )
          .toSet();
      return [
        for (final text in tester.widgetList<Text>(inCard(heading, find.byType(Text))))
          if (text.data case final data?
              when !initials.contains(text) && data != heading && data != 'Next 2 weeks')
            data,
      ];
    }

    testWidgets('overdue first, then bills and paychecks by date, at most five', (tester) async {
      await openHome(tester);
      await reveal(tester, find.text(heading));

      // Gym on the 17th and Electricity on the 18th are overdue; the 24th and 25th follow, then
      // the salary on the 28th. Gym on the 31st is the sixth, and the card shows five.
      expect(lines(tester), [
        'Gym',
        'Was due Aug 17, 2026',
        '\u2212${usd('12')}',
        'Overdue',
        'Electricity',
        'Was due Aug 18, 2026',
        '\u2212${usd('120')}',
        'Overdue',
        'Gym',
        'In 4 days',
        '\u2212${usd('12')}',
        'Internet',
        'In 5 days',
        '\u2212${usd('60')}',
        'Salary',
        'In 8 days · into Everyday Checking',
        '+${usd('1850')}',
      ]);
    });

    testWidgets('a failed paycheck read leaves the bills', (tester) async {
      await openHome(tester, wrap: (server) => _FailingPath(server, '/api/income'));
      await reveal(tester, find.text(heading));

      expect(lines(tester), contains('Internet'));
      expect(lines(tester), isNot(contains('Salary')));
      expect(inCard(heading, find.text("Couldn't load this.")), findsNothing);
    });

    testWidgets("reads next month's bills and paychecks when the two weeks cross month end", (
      tester,
    ) async {
      // 25 August: the window ends 7 September.
      late FixtureServer server;
      await openHome(tester, now: DateTime.utc(2026, 8, 25, 12), wrap: (s) => server = s);
      await reveal(tester, find.text(heading));

      expect(server.served, contains(startsWith('GET /api/bills?period=2026-09')));
      expect(
        server.served.where((r) => r.startsWith('GET /api/income?period=2026-09')),
        isNotEmpty,
      );
    });

    testWidgets('opens Bills & income', (tester) async {
      final container = await openHome(tester);
      await reveal(tester, find.text(heading));
      await tester.tap(find.text(heading));
      await settle(tester);

      expect(location(container), '/bills');
    });
  });

  group('envelopes', () {
    const heading = 'Envelopes';

    testWidgets('four jars, least left for their size first, archived left out', (tester) async {
      await openHome(tester, file: 'envelopes', state: 'envelopes');
      await reveal(tester, find.text(heading));

      Offset at(String text) => tester.getTopLeft(inCard(heading, find.text(text)));
      Offset jar(int i) => tester.getTopLeft(find.byType(Jar).at(i));
      // Eating Out is over (−7%), Groceries 53% left, Adhoc 83%, Fuel untouched; Holiday is
      // archived. Two by two.
      expect(find.byType(Jar), findsNWidgets(4));
      expect(inCard(heading, find.text('Over by ${usd('11.20')}')), findsOneWidget);
      expect(inCard(heading, find.text('${usd('317.30')} left')), findsOneWidget);
      expect(jar(0).dy, jar(1).dy);
      expect(jar(2).dy, jar(3).dy);
      expect(jar(2).dy, greaterThan(jar(0).dy));
      expect(at('Eating Out').dx, lessThan(at('Groceries').dx));
      expect(at('Adhoc').dy, greaterThan(at('Groceries').dy));
      expect(at('Fuel').dx, greaterThan(at('Adhoc').dx));
      expect(find.textContaining('Holiday'), findsNothing);
      expect(inCard(heading, find.text('All envelopes (4)')), findsOneWidget);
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

    testWidgets('each balance as the server sent it, where it comes from, no total', (
      tester,
    ) async {
      await openHome(tester);
      await reveal(tester, inCard(heading, find.text('All accounts (2)')));

      expect(inCard(heading, find.text('Everyday Checking •4417')), findsOneWidget);
      expect(inCard(heading, find.text(usd('2340'))), findsOneWidget);
      expect(inCard(heading, find.text('Emergency Fund')), findsOneWidget);
      expect(inCard(heading, find.text(usd('0'))), findsOneWidget);
      expect(inCard(heading, find.text('By hand')), findsNWidgets(2));
      // 2,340.00 + 0.00 would be the same figure: a total would show it twice.
      expect(find.text(usd('2340')), findsOneWidget);
    });

    testWidgets('opens the Accounts tab', (tester) async {
      final container = await openHome(tester);
      await reveal(tester, inCard(heading, find.text('All accounts (2)')));
      await tester.tap(inCard(heading, find.text(heading)));
      await settle(tester);

      expect(location(container), '/accounts');
    });

    testWidgets('net worth, once there is an asset, opens Net worth', (tester) async {
      final server = FixtureServer.load('assets', state: 'plans');
      final container = await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
      await reveal(tester, find.text('Net worth'));

      expect(find.text(r'$2,071.58'), findsOneWidget);
      expect(server.historyRanges, isEmpty, reason: 'Home draws no sparkline');
      await tester.tap(find.text('Net worth'));
      await settle(tester);
      expect(location(container), '/more/net-worth');
    });
  });

  group('goals and debt', () {
    const heading = 'Goals and debt';

    testWidgets('three open goals, not reached first; archived ones left out', (tester) async {
      await openHome(tester, file: 'goals');
      await reveal(tester, find.textContaining('New laptop'));

      double y(String name) => tester.getTopLeft(find.textContaining(name).first).dy;
      expect(y('Japan'), lessThan(y('Emergency fund')));
      expect(y('Emergency fund'), lessThan(y('New laptop')));
      expect(find.textContaining('Wedding gift'), findsNothing);
      expect(
        inCard(heading, find.textContaining('${usd('890')} of ${usd('3500')}')),
        findsOneWidget,
      );
      expect(inCard(heading, find.text('Reached')), findsOneWidget);
    });

    testWidgets('a row opens its goal, by id', (tester) async {
      final container = await openHome(tester, file: 'goals');
      await reveal(tester, find.text('Japan'));
      await tester.tap(find.text('Japan'));
      await settle(tester);

      final goals = body('goals', 'plans', '/api/goals?includeArchived=true&page=0&size=200');
      final japan = (goals['content']! as List<Object?>).cast<Map<String, Object?>>().firstWhere(
        (g) => g['name'] == 'Japan',
      );
      expect(location(container), '/more/goals/${japan['id']}');
    });

    testWidgets("the debt plan's owed, count and debt-free month; it opens the plan", (
      tester,
    ) async {
      final container = await openHome(tester, file: 'debt');
      await reveal(tester, find.text('Debt-free April 2029'));

      final plan = body('debt', 'plans', '/api/debt-plan');
      final group = (plan['currencies']! as List<Object?>).first! as Map<String, Object?>;
      expect(
        inCard(heading, find.text('${usd(group['owed']! as String)} owed across 3 debts')),
        findsOneWidget,
      );
      await tester.tap(find.text('Debt-free April 2029'));
      await settle(tester);
      expect(location(container), '/more/debt-plan');
    });
  });

  group('check-in', () {
    final friday = DateTime.utc(2026, 8, 21, 12);

    testWidgets("a draft: the categorize step's count, and Continue", (tester) async {
      final container = await openHome(tester, file: 'check-in', state: 'draft', now: friday);

      expect(find.text('Weekly check-in · due Sunday'), findsOneWidget);
      expect(find.text('3 charges waiting on a category.'), findsOneWidget);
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

      expect(find.byType(HeroCard), findsOneWidget);
      expect(find.textContaining('Weekly check-in'), findsNothing);
    });
  });

  group('first run', () {
    testWidgets('no account: the welcome and three steps in place of the cards', (tester) async {
      final container = await openHome(tester, state: 'empty');

      expect(find.text('Welcome, Ada'), findsOneWidget);
      expect(find.byType(HeroCard), findsNothing);
      expect(find.text('Coming up'), findsNothing);
      expect(find.text('Step 1'), findsOneWidget);
      await reveal(tester, find.text('Your numbers stay on your server.'));
      await tester.tap(find.widgetWithText(FilledButton, 'Add an account by hand'));
      await settle(tester);
      expect(location(container), '/accounts');
    });

    testWidgets('a VIEWER is told the household is being set up, with no buttons', (tester) async {
      await openHome(
        tester,
        state: 'empty',
        prepare: (server) => server.intercept = (method, uri, body) => meAs('viewer', method, uri),
      );

      expect(find.text('Your household is still being set up.'), findsOneWidget);
      expect(find.text("Let's set up your household."), findsNothing);
      expect(find.byType(FilledButton), findsNothing);
      expect(find.byType(OutlinedButton), findsNothing);
    });
  });

  group('cards fail on their own', () {
    testWidgets('a failed read says so in its card only, and Try again reads it', (tester) async {
      late _FailingPath failing;
      await openHome(tester, wrap: (server) => failing = _FailingPath(server, '/api/goals'));
      await reveal(tester, find.text("Couldn't load this."));

      expect(find.text("Couldn't load this."), findsOneWidget);
      expect(inCard('Goals and debt', find.text("Couldn't load this.")), findsOneWidget);
      expect(find.text(usd('2340')), findsOneWidget, reason: 'the accounts card is untouched');

      failing.failing = false;
      await tester.tap(inCard('Goals and debt', find.text('Try again')));
      await settle(tester);
      expect(find.text("Couldn't load this."), findsNothing);
      expect(find.textContaining('Japan'), findsOneWidget);
    });

    testWidgets('a failed check-in read hides its line and nothing else', (tester) async {
      await openHome(
        tester,
        file: 'check-in',
        state: 'draft',
        now: DateTime.utc(2026, 8, 21, 12),
        wrap: (server) => _FailingPath(server, '/api/check-ins/current'),
      );

      expect(find.textContaining('Weekly check-in'), findsNothing);
      expect(find.text("Couldn't load this."), findsNothing);
      expect(find.byType(HeroCard), findsOneWidget);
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
      expect(find.byType(HeroCard), findsOneWidget);

      await tapVisible(tester, find.text(heading));
      expect(location(container), '/more/insights');
    });

    testWidgets('sits after Envelopes and before Goals and debt', (tester) async {
      await openHome(tester);
      await reveal(tester, find.text('Goals and debt'));
      double y(String title) => tester.getTopLeft(find.text(title)).dy;

      expect(y('Envelopes'), lessThan(y(heading)));
      expect(y(heading), lessThan(y('Goals and debt')));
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

    expect(find.byType(HeroCard), findsOneWidget);
    for (final heading in [
      'Coming up',
      'Envelopes',
      'Spending by category',
      'Goals and debt',
      'Accounts',
    ]) {
      await reveal(tester, card(heading));
    }
    expect(find.byType(FloatingActionButton), findsNothing);
    expect(find.text("It's paid"), findsNothing);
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
