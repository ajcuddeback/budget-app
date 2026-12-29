import 'package:budget_owl/features/accounts/presentation/accounts_screen.dart';
import 'package:budget_owl/features/admin/presentation/admin_screen.dart';
import 'package:budget_owl/features/assets/presentation/assets_screen.dart';
import 'package:budget_owl/features/assets/presentation/net_worth_screen.dart';
import 'package:budget_owl/features/bank/presentation/bank_screen.dart';
import 'package:budget_owl/features/bills/presentation/bills_screen.dart';
import 'package:budget_owl/features/categories/presentation/categories_screen.dart';
import 'package:budget_owl/features/check_in/presentation/check_in_screen.dart';
import 'package:budget_owl/features/debt/presentation/debt_plan_screen.dart';
import 'package:budget_owl/features/devices/presentation/devices_screen.dart';
import 'package:budget_owl/features/envelopes/presentation/envelopes_screen.dart';
import 'package:budget_owl/features/goals/presentation/goals_screen.dart';
import 'package:budget_owl/features/home/presentation/home_screen.dart';
import 'package:budget_owl/features/household/presentation/household_screen.dart';
import 'package:budget_owl/features/import/presentation/import_screen.dart';
import 'package:budget_owl/features/insights/presentation/insights_screen.dart';
import 'package:budget_owl/features/more/presentation/about_screen.dart';
import 'package:budget_owl/features/needs_you/presentation/needs_you_screen.dart';
import 'package:budget_owl/features/planner/presentation/planner_screen.dart';
import 'package:budget_owl/features/preferences/presentation/preferences_screen.dart';
import 'package:budget_owl/features/rules/presentation/rules_screen.dart';
import 'package:budget_owl/features/transactions/presentation/transactions_screen.dart';
import 'package:budget_owl/features/whats_new/presentation/whats_new_screen.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// One screen a member can open: a place's page, a tab of one, or an entry under More.
///
/// **Adding a screen is one edit here** (mobile/README.md, "Adding a feature"). Entries are kept a
/// blank line apart so two features landing in parallel touch different hunks.
final class Destination {
  const Destination({
    required this.path,
    required this.label,
    required this.icon,
    required this.screen,
    this.audience,
  });

  final String path;
  final String Function(AppLocalizations l) label;

  /// From the design's icon set, as the web's places draw them.
  final BoIcons icon;
  final Widget Function(BuildContext context) screen;

  /// Null for everybody; otherwise who else it is listed for.
  final Audience? audience;
}

/// Who besides everybody a destination is for: a household using bank connections
/// (`BankStatus.listed`), the instance administrator, or a household Rules is useful to — a bank
/// connected or any rule at all, as `GET /api/rules/summary` says (#196). The API refuses anyone
/// else regardless; Rules itself refuses nobody, and is reached from Household too.
enum Audience { banks, admin, rules }

/// The shell's places (mobile-app.md, "Redesign (A)"), the web's sidebar. The bottom bar has the
/// first four and More; Plans, the weekly places and Settings are in More.
enum Place { home, transactions, budget, accounts, plans, checkIn, needsYou, settings, more }

String placeLabel(AppLocalizations l, Place place) => switch (place) {
  Place.home => l.place_home,
  Place.transactions => l.place_transactions,
  Place.budget => l.place_budget,
  Place.accounts => l.place_accounts,
  Place.plans => l.place_plans,
  Place.checkIn => l.place_checkIn,
  Place.needsYou => l.place_needsYou,
  Place.settings => l.place_settings,
  Place.more => l.nav_more,
};

/// Where the + button is drawn.
const Set<Place> addPlaces = {Place.home, Place.transactions, Place.budget};

final Destination home = Destination(
  path: '/home',
  label: (l) => l.place_home,
  icon: BoIcons.home,
  screen: (_) => const HomeScreen(),
);

final Destination transactions = Destination(
  path: '/transactions',
  label: (l) => l.place_transactions,
  icon: BoIcons.receipt,
  // `?do=add`, from the + button: open Record a transaction. With `?accountId=`, from Accounts'
  // Add spending, on that account.
  screen: (context) {
    final query = GoRouterState.of(context).uri.queryParameters;
    return TransactionsScreen(add: query['do'] == 'add', addTo: query['accountId']);
  },
);

final Destination thisMonth = Destination(
  path: '/more/envelopes',
  label: (l) => l.tab_thisMonth,
  icon: BoIcons.piggy,
  // `?period=2026-08`, from Bills & income's Envelopes line: the month to open on.
  screen: (context) =>
      EnvelopesScreen(period: GoRouterState.of(context).uri.queryParameters['period']),
);

final Destination bills = Destination(
  path: '/bills',
  label: (l) => l.tab_bills,
  icon: BoIcons.calendar,
  screen: (_) => const BillsScreen(),
);

final Destination insights = Destination(
  path: '/more/insights',
  label: (l) => l.tab_insights,
  icon: BoIcons.chart,
  screen: (_) => const InsightsScreen(),
);

final Destination accounts = Destination(
  path: '/accounts',
  label: (l) => l.tab_accounts,
  icon: BoIcons.bank,
  screen: (_) => const AccountsScreen(),
);

final Destination assets = Destination(
  path: '/more/assets',
  label: (l) => l.tab_assets,
  icon: BoIcons.gem,
  // `?tab=property`, from a link or a tab chosen: the kind to open on.
  screen: (context) => AssetsScreen(tab: GoRouterState.of(context).uri.queryParameters['tab']),
);

final Destination netWorth = Destination(
  path: '/more/net-worth',
  label: (l) => l.tab_netWorth,
  icon: BoIcons.layers,
  screen: (_) => const NetWorthScreen(),
);

final Destination goals = Destination(
  path: '/more/goals',
  label: (l) => l.tab_goals,
  icon: BoIcons.flag,
  screen: (_) => const GoalsScreen(),
);

final Destination debtPlan = Destination(
  path: '/more/debt-plan',
  label: (l) => l.tab_debtPlan,
  icon: BoIcons.trendDown,
  screen: (_) => const DebtPlanScreen(),
);

final Destination planner = Destination(
  path: '/more/planner',
  label: (l) => l.tab_planner,
  icon: BoIcons.bulb,
  screen: (_) => const PlannerScreen(),
);

final Destination checkIn = Destination(
  path: '/more/check-in',
  label: (l) => l.place_checkIn,
  icon: BoIcons.checkCal,
  screen: (_) => const CheckInScreen(),
);

final Destination needsYou = Destination(
  path: '/more/needs-you',
  label: (l) => l.place_needsYou,
  icon: BoIcons.inbox,
  screen: (_) => const NeedsYouScreen(),
);

final Destination rules = Destination(
  path: rulesPath,
  label: (l) => l.place_rules,
  icon: BoIcons.filter,
  screen: (_) => const RulesScreen(),
  audience: Audience.rules,
);

final Destination preferences = Destination(
  path: '/more/preferences',
  label: (l) => l.tab_preferences,
  icon: BoIcons.settings,
  screen: (_) => const PreferencesScreen(),
);

final Destination household = Destination(
  path: '/more/household',
  label: (l) => l.tab_household,
  icon: BoIcons.users,
  screen: (_) => const HouseholdScreen(),
);

final Destination banks = Destination(
  path: '/more/bank',
  label: (l) => l.tab_banks,
  icon: BoIcons.link,
  screen: (_) => const BankScreen(),
  audience: Audience.banks,
);

final Destination admin = Destination(
  path: '/more/admin',
  label: (l) => l.tab_admin,
  icon: BoIcons.server,
  screen: (_) => const AdminScreen(),
  audience: Audience.admin,
);

final Destination categories = Destination(
  path: '/more/categories',
  label: (l) => l.nav_categories,
  icon: BoIcons.tag,
  screen: (_) => const CategoriesScreen(),
);

final Destination devices = Destination(
  path: '/more/devices',
  label: (l) => l.nav_devices,
  icon: BoIcons.phone,
  screen: (_) => const DevicesScreen(),
);

final Destination importStatement = Destination(
  path: '/more/import',
  label: (l) => l.nav_import,
  icon: BoIcons.upload,
  screen: (_) => const ImportScreen(),
);

final Destination whatsNew = Destination(
  path: '/more/whats-new',
  label: (l) => l.nav_whatsNew,
  icon: BoIcons.sparkle,
  screen: (_) => const WhatsNewScreen(),
);

final Destination about = Destination(
  path: '/more/about',
  label: (l) => l.more_about,
  icon: BoIcons.info,
  screen: (_) => const AboutScreen(),
);

/// The tabs of each place that has them, the web's order.
final Map<Place, List<Destination>> placeTabs = {
  Place.budget: [thisMonth, bills, insights],
  Place.accounts: [accounts, assets, netWorth],
  Place.plans: [goals, debtPlan, planner],
  Place.settings: [preferences, household, banks, admin],
};

/// The bottom bar's branches: each place's pages live in its own, so its tabs keep their history.
final List<(Place, List<Destination>)> barBranches = [
  (Place.home, [home]),
  (Place.transactions, [transactions]),
  (Place.budget, placeTabs[Place.budget]!),
  (Place.accounts, placeTabs[Place.accounts]!),
];

/// Everything under More, each a child of `/more`, so Back from one returns to More.
final List<Destination> moreDestinations = [
  checkIn,
  needsYou,
  rules,
  ...placeTabs[Place.plans]!,
  ...placeTabs[Place.settings]!,
  categories,
  devices,
  importStatement,
  whatsNew,
  about,
];

/// The place [location] belongs to: a tab's place, Check-in, Needs you, or More for the rest.
Place placeOf(String location) {
  final path = Uri.parse(location).path;
  bool under(Destination d) => path == d.path || path.startsWith('${d.path}/');
  if (under(home)) return Place.home;
  if (under(transactions) || under(importStatement)) return Place.transactions;
  for (final MapEntry(key: place, value: tabs) in placeTabs.entries) {
    if (tabs.any(under)) return place;
  }
  if (under(checkIn)) return Place.checkIn;
  if (under(needsYou)) return Place.needsYou;
  if (under(categories) || under(devices) || under(whatsNew)) return Place.settings;
  return Place.more;
}

/// The bottom bar's item for [place]: the four bar places are themselves, the rest are More's.
int barIndexOf(Place place) => switch (place) {
  Place.home => 0,
  Place.transactions => 1,
  Place.budget => 2,
  Place.accounts => 3,
  _ => 4,
};

/// The tabs [place] offers this member.
List<Destination> tabsFor(Place place, Set<Audience> offered) => [
  for (final tab in placeTabs[place] ?? const <Destination>[])
    if (tab.audience == null || offered.contains(tab.audience)) tab,
];

/// The tab [location] is on, or null for a page beneath one (a goal, a debt) or no tab at all.
Destination? tabAt(String location, List<Destination> tabs) {
  final path = Uri.parse(location).path;
  for (final tab in tabs) {
    if (tab.path == path) return tab;
  }
  return null;
}
