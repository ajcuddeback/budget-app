import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/routing/destinations.dart';
import 'package:nightjar/core/routing/shell.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/features/admin/presentation/log_entry_screen.dart';
import 'package:nightjar/features/admin/presentation/log_settings_screen.dart';
import 'package:nightjar/features/admin/presentation/logs_screen.dart';
import 'package:nightjar/features/admin/presentation/system_health_screen.dart';
import 'package:nightjar/features/assets/presentation/asset_values_screen.dart';
import 'package:nightjar/features/assets/presentation/holding_route.dart';
import 'package:nightjar/features/assets/presentation/investment_holdings_screen.dart';
import 'package:nightjar/features/auth/presentation/no_household_screen.dart';
import 'package:nightjar/features/auth/presentation/sign_in_screen.dart';
import 'package:nightjar/features/connect/presentation/connect_screen.dart';
import 'package:nightjar/features/connect/presentation/join_screen.dart';
import 'package:nightjar/features/connect/presentation/setup_screen.dart';
import 'package:nightjar/features/connect/presentation/starting_screen.dart';
import 'package:nightjar/features/debt/presentation/debt_detail_screen.dart';
import 'package:nightjar/features/goals/presentation/goal_detail_screen.dart';
import 'package:nightjar/features/more/presentation/more_screen.dart';
import 'package:nightjar/features/planner/presentation/scenario_screen.dart';
import 'package:nightjar/features/preferences/presentation/calendar_feed_screen.dart';
import 'package:nightjar/features/preferences/presentation/notifications_screen.dart';

/// Route paths the app links to by name.
abstract final class Routes {
  static const String starting = '/starting';
  static const String connect = '/connect';
  static const String signIn = '/sign-in';
  static const String setup = '/setup';
  static const String join = '/join';
  static const String noHousehold = '/no-household';
  static const String home = '/home';
  static const String transactions = '/transactions';
  static const String checkIn = '/more/check-in';
  static const String needsYou = '/more/needs-you';
  static const String more = '/more';
  static const String importStatement = '/more/import';

  /// Reachable without signing in, once a server is chosen.
  static const Set<String> signedOut = {connect, signIn, setup, join};
}

/// Where the session says the member must be, or null to stay. Pure, so it has a unit test of its
/// own: this function is the whole of "a signed-out phone cannot reach a household's screens".
String? redirectFor(SessionState session, String location) {
  bool at(String path) => location == path || location.startsWith('$path/');
  switch (session) {
    case SessionStarting():
      return at(Routes.starting) ? null : Routes.starting;
    case SessionNoServer():
      return at(Routes.connect) ? null : Routes.connect;
    case SessionUnsupported():
      return at(Routes.connect) ? null : Routes.connect;
    case SessionSignOutIncomplete():
      return at(Routes.connect) ? null : Routes.connect;
    case SessionSignedOut(:final notice):
      if (Routes.signedOut.any(at)) return null;
      // A session that just ended, or an account just made, goes straight to sign-in with its
      // note; otherwise the connect screen's choices — sign in, join, or set up.
      return notice == null ? Routes.connect : Routes.signIn;
    case SessionSignedIn(:final user):
      if (user.membership == null) {
        return at(Routes.noHousehold) ? null : Routes.noHousehold;
      }
      if (at(Routes.starting) || at(Routes.noHousehold) || Routes.signedOut.any(at)) {
        return Routes.home;
      }
      if (at('/more/admin') && !user.instanceAdmin) return Routes.more;
      return null;
  }
}

/// Detail screens, each a child of the page it opens from, so that page is beneath it and back
/// returns to it. The id in the path is the server's id, never a slug: a slug would put a name in history.
final Map<String, List<RouteBase>> _detailRoutes = {
  '/more/debt-plan': [
    GoRoute(
      path: ':id',
      // Keyed by the id: stepping to a sibling debt is a new page, never the last one's state.
      builder: (_, state) {
        final id = state.pathParameters['id']!;
        return DebtDetailScreen(
          key: ValueKey(id),
          id: id,
          tab: state.uri.queryParameters['tab'],
          follow: state.uri.queryParameters['follow'],
        );
      },
    ),
  ],
  '/more/assets': [
    GoRoute(
      path: ':id/entries',
      builder: (_, state) {
        final id = state.pathParameters['id']!;
        return HoldingRoute(key: ValueKey(id), id: id);
      },
    ),
    GoRoute(
      path: ':id/values',
      builder: (_, state) {
        final id = state.pathParameters['id']!;
        return AssetValuesScreen(key: ValueKey(id), id: id);
      },
    ),
    GoRoute(
      path: ':id/holdings',
      builder: (_, state) {
        final id = state.pathParameters['id']!;
        return InvestmentHoldingsScreen(key: ValueKey(id), id: id);
      },
    ),
  ],
  '/more/planner': [
    GoRoute(
      path: ':id',
      builder: (_, state) {
        final id = state.pathParameters['id']!;
        return ScenarioScreen(key: ValueKey(id), id: id);
      },
    ),
  ],
  // Notifications (ADR-0074): the member's own, under Preferences as the web's section is.
  '/more/preferences': [
    GoRoute(path: 'notifications', builder: (_, _) => const NotificationsScreen()),
    GoRoute(path: 'calendar', builder: (_, _) => const CalendarFeedScreen()),
  ],
  // System health (ADR-0070) and Logs (ADR-0090), under Admin so the administrator-only redirect
  // above covers them. An entry is addressed by the server's id, never by anything it says.
  '/more/admin': [
    GoRoute(path: 'health', builder: (_, _) => const SystemHealthScreen()),
    GoRoute(
      path: 'logs',
      builder: (_, _) => const LogsScreen(),
      routes: [
        GoRoute(path: 'settings', builder: (_, _) => const LogSettingsScreen()),
        GoRoute(
          path: 'entry/:id',
          builder: (_, state) {
            final id = state.pathParameters['id']!;
            return LogEntryScreen(key: ValueKey(id), id: id);
          },
        ),
      ],
    ),
  ],
  '/more/goals': [
    GoRoute(
      path: ':id',
      builder: (_, state) {
        final id = state.pathParameters['id']!;
        return GoalDetailScreen(key: ValueKey(id), id: id);
      },
    ),
  ],
};

/// A destination's screen, under its place's tabs when it is one of them.
Widget _page(BuildContext context, Destination page) {
  for (final MapEntry(key: place, value: tabs) in placeTabs.entries) {
    if (tabs.contains(page)) {
      return TabbedPage(place: place, current: page, child: page.screen(context));
    }
  }
  return page.screen(context);
}

/// Re-runs [redirectFor] whenever the session changes.
final class _SessionListenable extends ChangeNotifier {
  _SessionListenable(Ref ref) {
    ref.listen(sessionProvider, (_, _) => notifyListeners());
  }
}

final routerProvider = Provider<GoRouter>((ref) {
  final listenable = _SessionListenable(ref);
  final router = GoRouter(
    initialLocation: Routes.starting,
    refreshListenable: listenable,
    redirect: (context, state) => redirectFor(ref.read(sessionProvider), state.matchedLocation),
    routes: [
      GoRoute(path: Routes.starting, builder: (_, _) => const StartingScreen()),
      GoRoute(path: Routes.connect, builder: (_, _) => const ConnectScreen()),
      GoRoute(path: Routes.signIn, builder: (_, _) => const SignInScreen()),
      GoRoute(path: Routes.setup, builder: (_, _) => const SetupScreen()),
      GoRoute(path: Routes.join, builder: (_, _) => const JoinScreen()),
      GoRoute(path: Routes.noHousehold, builder: (_, _) => const NoHouseholdScreen()),
      StatefulShellRoute.indexedStack(
        builder: (context, state, shell) => AppShell(shell: shell, location: state.uri.toString()),
        branches: [
          // Each bar place's pages share its branch, so moving between its tabs keeps its history;
          // the paths are 0.8.0's, so every old link still opens (mobile-app.md, "Redesign (A)").
          for (final (_, pages) in barBranches)
            StatefulShellBranch(
              routes: [
                for (final page in pages)
                  GoRoute(
                    path: page.path,
                    builder: (context, _) => _page(context, page),
                    routes: _detailRoutes[page.path] ?? const [],
                  ),
              ],
            ),
          StatefulShellBranch(
            routes: [
              GoRoute(
                path: Routes.more,
                builder: (_, _) => const MoreScreen(),
                routes: [
                  for (final entry in moreDestinations)
                    GoRoute(
                      path: entry.path.substring('${Routes.more}/'.length),
                      builder: (context, _) => _page(context, entry),
                      routes: _detailRoutes[entry.path] ?? const [],
                    ),
                ],
              ),
            ],
          ),
        ],
      ),
    ],
  );
  ref.onDispose(() {
    router.dispose();
    listenable.dispose();
  });
  return router;
});
