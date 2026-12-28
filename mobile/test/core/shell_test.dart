import 'package:budget_owl/core/routing/destinations.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/core/routing/shell.dart';
import 'package:budget_owl/shared/widgets/place_tabs.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/bill_match_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';

/// The shell (mobile-app.md, "Redesign (A)"): the place model, the bottom bar, the place tabs,
/// the inbox badge, the + button and More's groups. The web's `shell.spec.ts` is its twin.
void main() {
  group('the place model', () {
    test('every route belongs to the place its bar item or More stands for', () {
      for (final (location, place) in [
        ('/home', Place.home),
        ('/transactions?do=add', Place.transactions),
        ('/more/import', Place.transactions),
        ('/more/envelopes?period=2026-08', Place.budget),
        ('/bills', Place.budget),
        ('/more/insights', Place.budget),
        ('/accounts', Place.accounts),
        ('/more/assets/a1/values', Place.accounts),
        ('/more/net-worth', Place.accounts),
        ('/more/goals/g1', Place.plans),
        ('/more/debt-plan/d1?tab=terms', Place.plans),
        ('/more/planner', Place.plans),
        ('/more/check-in', Place.checkIn),
        ('/more/needs-you', Place.needsYou),
        ('/more/preferences/notifications', Place.settings),
        ('/more/bank', Place.settings),
        ('/more/admin/health', Place.settings),
        ('/more/categories', Place.settings),
        ('/more', Place.more),
        ('/more/about', Place.more),
      ]) {
        expect(placeOf(location), place, reason: location);
      }
    });

    test('the bar has the four places, and More stands for the rest', () {
      expect([for (final p in Place.values) barIndexOf(p)], [0, 1, 2, 3, 4, 4, 4, 4, 4]);
    });

    test('Banks and Admin are offered only to those they are for', () {
      List<String> paths(Set<Audience> offered) => [
        for (final d in tabsFor(Place.settings, offered)) d.path,
      ];
      expect(paths({}), ['/more/preferences', '/more/household']);
      expect(paths({Audience.banks, Audience.admin}), [
        '/more/preferences',
        '/more/household',
        '/more/bank',
        '/more/admin',
      ]);
    });

    test('the tabs show on a tab, not on a page beneath one', () {
      final tabs = tabsFor(Place.plans, {});
      expect(tabAt('/more/debt-plan', tabs), debtPlan);
      expect(tabAt('/more/debt-plan/d1', tabs), isNull);
    });

    test('initials are the first letters of the first two words', () {
      expect(initialsOf('Alex Rivera'), 'AR');
      expect(initialsOf('zoë'), 'Z');
      expect(initialsOf('Mary-Jane Ode Smith'), 'MJ');
      expect(initialsOf(''), '');
    });
  });

  Future<ProviderContainer> signIn(
    WidgetTester tester, {
    String who = 'owner',
    bool asked = false,
    bool kept = false,
  }) {
    final shape = MatchShape(inbox(asked: asked, marked: false));
    final server =
        FixtureServer.load('check-in', state: who == 'viewer' ? 'viewer-draft' : 'not-started')
          // Three of this household's bills are paid by hand and due, which Needs you asks about
          // (kind 5). Unless a test is about them, they are switched off so a count is the bank's
          // and the bills' questions alone.
          ..transform = kept ? null : _withoutBillsKeptByHand
          // The check-in recordings hold no envelope months: This month opens on the current one.
          // Their three uncategorised rows are left out too, so a count is the bills' alone.
          ..intercept = (method, uri, body) =>
              shape.call(method, uri, body) ??
              (uri.path == '/api/envelopes/periods' ? (status: 200, body: <Object?>[]) : null) ??
              (uri.path == '/api/transactions' && uri.queryParameters['uncategorised'] == 'true'
                  ? (status: 200, body: _noRows)
                  : null);
    return pumpApp(tester, TestPhone(server: server)..signedIn(who));
  }

  Finder bar(String label) =>
      find.descendant(of: find.byType(NavigationBar), matching: find.text(label));

  int selected(WidgetTester tester) =>
      tester.widget<NavigationBar>(find.byType(NavigationBar)).selectedIndex;

  testWidgets('the bottom bar is Home, Transactions, Budget, Accounts and More', (tester) async {
    await signIn(tester);

    for (final label in ['Home', 'Transactions', 'Budget', 'Accounts', 'More']) {
      expect(bar(label), findsOneWidget, reason: label);
    }
    expect(selected(tester), 0);

    await openTab(tester, 'Accounts');
    expect(selected(tester), 3);
    expect(find.widgetWithText(AppBar, 'Accounts'), findsOneWidget);
  });

  testWidgets("Budget opens This month, and its tabs move between the place's pages", (
    tester,
  ) async {
    await signIn(tester);

    await openTab(tester, 'Budget');
    // The shared pill track, the current page raised and marked selected.
    Finder tab(String label) =>
        find.descendant(of: find.byType(PlaceTabs), matching: find.text(label));
    String current() {
      final tabs = tester.widget<PlaceTabs>(find.byType(PlaceTabs));
      return tabs.labels[tabs.selected];
    }

    expect(current(), 'This month');
    expect(tab('Bills & income'), findsOneWidget);
    expect(tab('Insights'), findsOneWidget);

    await tapVisible(tester, tab('Bills & income'));
    expect(current(), 'Bills & income');
    expect(find.text('Bills & income'), findsWidgets);
    expect(selected(tester), 2);
  });

  testWidgets('every 0.8.0 address still has a route, the deep links included', (tester) async {
    final router = (await signIn(tester)).read(routerProvider);
    for (final path in [
      '/home',
      '/transactions',
      '/bills',
      '/accounts',
      '/more',
      '/more/check-in',
      '/more/planner',
      '/more/planner/s1',
      '/more/debt-plan',
      '/more/debt-plan/d1?tab=terms',
      '/more/goals',
      '/more/goals/g1',
      '/more/assets?tab=property',
      '/more/assets/a1/values',
      '/more/net-worth',
      '/more/envelopes?period=2026-08',
      '/more/categories',
      '/more/insights',
      Routes.importStatement,
      '/more/household',
      '/more/devices',
      '/more/bank',
      '/more/preferences',
      '/more/preferences/notifications',
      '/more/admin',
      '/more/admin/health',
      '/more/whats-new',
      '/more/about',
      Routes.needsYou,
    ]) {
      final match = router.configuration.findMatch(Uri.parse(path));
      expect(match.isError || match.isEmpty, isFalse, reason: path);
    }
  });

  testWidgets('the inbox counts what Needs you holds, says so, and opens it', (tester) async {
    await signIn(tester, asked: true);

    final inbox = find.byTooltip('Needs you, 1');
    expect(inbox, findsOneWidget);
    expect(find.descendant(of: inbox, matching: find.text('1')), findsOneWidget);

    await tester.tap(inbox);
    await settle(tester);
    expect(find.widgetWithText(AppBar, 'Needs you'), findsOneWidget);
    expect(selected(tester), 4);
  });

  testWidgets('the inbox counts the bills kept by hand that are due, too', (tester) async {
    await signIn(tester, asked: true, kept: true);

    // One bill question, and three bills paid by hand due within the week.
    expect(find.byTooltip('Needs you, 4'), findsOneWidget);
  });

  testWidgets('no badge when nothing needs you', (tester) async {
    await signIn(tester);

    expect(find.byTooltip('Needs you'), findsOneWidget);
    expect(find.byType(Badge).evaluate().where((e) => (e.widget as Badge).isLabelVisible), isEmpty);
  });

  testWidgets('the + button is on Home, Transactions and Budget, and opens Add spending', (
    tester,
  ) async {
    await signIn(tester);
    final plus = find.byTooltip('Add spending');

    expect(plus, findsOneWidget);
    await openTab(tester, 'Budget');
    expect(plus, findsOneWidget);
    await openTab(tester, 'Accounts');
    expect(plus, findsNothing);
    await openTab(tester, 'More');
    expect(plus, findsNothing);

    // Budget's + is the same one: Add spending, not a new envelope (#189).
    await openTab(tester, 'Budget');
    await tester.tap(plus);
    await settle(tester);
    // The redesigned ledger's entry sheet (transactions.md, Redesign (A)).
    expect(find.widgetWithText(AppBar, 'Add spending'), findsOneWidget);
  });

  testWidgets('a viewer gets no + button', (tester) async {
    await signIn(tester, who: 'viewer');

    expect(find.byTooltip('Add spending'), findsNothing);
    await openTab(tester, 'Transactions');
    expect(find.byTooltip('Add spending'), findsNothing);
  });

  testWidgets('More groups every place the bar has no room for', (tester) async {
    await signIn(tester, asked: true);

    await openTab(tester, 'More');
    for (final heading in ['Every week', 'Plans', 'Your money', 'Settings']) {
      expect(find.text(heading), findsOneWidget, reason: heading);
    }
    for (final row in [
      'Check-in',
      'Needs you',
      'Goals',
      'Debt plan',
      'What if…',
      'Net worth',
      'Things you own',
      'Insights',
      'Preferences',
      'Household',
    ]) {
      await revealIn(tester, find.text(row));
      expect(find.text(row), findsOneWidget, reason: row);
    }
    await revealIn(tester, find.text('1 question'));
    // This owner is the instance administrator too.
    await revealIn(tester, find.text('This server'));

    await tester.drag(find.byType(Scrollable).last, const Offset(0, 2000));
    await settle(tester);
    await tapVisible(tester, find.text('Check-in'));
    expect(find.widgetWithText(AppBar, 'Check-in'), findsOneWidget);
    expect(selected(tester), 4);
  });
}

/// A ledger page with no rows.
const Map<String, Object?> _noRows = {
  'content': <Object?>[],
  'page': 0,
  'size': 50,
  'totalElements': 0,
  'totalPages': 0,
};

/// The check-in household's bills with none active: no bill kept by hand is due.
Object? _withoutBillsKeptByHand(String path, Object? body) {
  if (path != '/api/bills' || body is! Map<String, Object?>) return body;
  return {
    ...body,
    'content': [
      for (final bill in (body['content']! as List<Object?>).cast<Map<String, Object?>>())
        {...bill, 'active': false},
    ],
  };
}
