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
import 'package:budget_owl/features/transactions/presentation/transactions_screen.dart';
import 'package:budget_owl/features/whats_new/presentation/whats_new_screen.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// One place a member can go: a bottom-navigation tab, or an entry under More.
///
/// **Adding a screen is one edit here**: replace the entry's `screen` placeholder with the
/// feature's screen (mobile/README.md, "Adding a feature"). Entries are kept a blank line apart so
/// two features landing in parallel touch different hunks.
final class Destination {
  const Destination({
    required this.path,
    required this.label,
    required this.icon,
    required this.screen,
    this.adminOnly = false,
    this.needsBank = false,
    this.listed = true,
  });

  final String path;
  final String Function(AppLocalizations l) label;
  final IconData icon;
  final Widget Function(BuildContext context) screen;

  /// Shown only to an instance administrator. The admin API refuses anyone else regardless.
  final bool adminOnly;

  /// Listed only where bank connections are in use (`BankStatus.listed`): switched on in Admin, or
  /// already used. A server without them shows nothing new.
  final bool needsBank;

  /// False for a screen that has a route but no line under More, because another screen is its
  /// way in (Net worth: Home's card and Assets).
  final bool listed;
}

/// The bottom navigation: the five most-used destinations (mobile-app.md, Screens).
final List<Destination> tabs = [
  Destination(
    path: '/home',
    label: (l) => l.nav_home,
    icon: Icons.space_dashboard_outlined,
    screen: (_) => const HomeScreen(),
  ),

  Destination(
    path: '/transactions',
    label: (l) => l.nav_transactions,
    icon: Icons.receipt_long_outlined,
    screen: (_) => const TransactionsScreen(),
  ),

  Destination(
    path: '/bills',
    label: (l) => l.nav_bills,
    icon: Icons.event_repeat_outlined,
    screen: (_) => const BillsScreen(),
  ),

  Destination(
    path: '/accounts',
    label: (l) => l.nav_accounts,
    icon: Icons.account_balance_outlined,
    screen: (_) => const AccountsScreen(),
  ),
];

/// Everything else, under More: Check-in first (Home's card is its everyday way in, and it is
/// weekly), then the web's order.
final List<Destination> moreEntries = [
  Destination(
    path: '/more/check-in',
    label: (l) => l.nav_checkIn,
    icon: Icons.task_alt_outlined,
    screen: (_) => const CheckInScreen(),
  ),

  // Planner: the web puts it after Budget, which on the phone is a tab, so it leads the rest.
  Destination(
    path: '/more/planner',
    label: (l) => l.nav_planner,
    icon: Icons.science_outlined,
    screen: (_) => const PlannerScreen(),
  ),

  Destination(
    path: '/more/debt-plan',
    label: (l) => l.nav_debtPlan,
    icon: Icons.trending_down_outlined,
    screen: (_) => const DebtPlanScreen(),
  ),

  Destination(
    path: '/more/goals',
    label: (l) => l.nav_goals,
    icon: Icons.flag_outlined,
    screen: (_) => const GoalsScreen(),
  ),

  Destination(
    path: '/more/assets',
    label: (l) => l.nav_assets,
    icon: Icons.diamond_outlined,
    // `?tab=property`, from a link or a tab chosen: the kind to open on.
    screen: (context) => AssetsScreen(tab: GoRouterState.of(context).uri.queryParameters['tab']),
  ),

  Destination(
    path: '/more/net-worth',
    label: (l) => l.netWorth_title,
    icon: Icons.account_balance_wallet_outlined,
    screen: (_) => const NetWorthScreen(),
    // Reached from Home's Net worth card and from Assets, as on the web; not listed under More.
    listed: false,
  ),

  Destination(
    path: '/more/envelopes',
    label: (l) => l.nav_envelopes,
    icon: Icons.mail_outline,
    // `?period=2026-08`, from Bills & income's Envelopes line: the month to open on.
    screen: (context) =>
        EnvelopesScreen(period: GoRouterState.of(context).uri.queryParameters['period']),
  ),

  Destination(
    path: '/more/categories',
    label: (l) => l.nav_categories,
    icon: Icons.category_outlined,
    screen: (_) => const CategoriesScreen(),
  ),

  Destination(
    path: '/more/insights',
    label: (l) => l.nav_insights,
    icon: Icons.insights_outlined,
    screen: (_) => const InsightsScreen(),
  ),

  Destination(
    path: '/more/import',
    label: (l) => l.nav_import,
    icon: Icons.file_upload_outlined,
    screen: (_) => const ImportScreen(),
  ),

  Destination(
    path: '/more/household',
    label: (l) => l.nav_household,
    icon: Icons.home_outlined,
    screen: (_) => const HouseholdScreen(),
  ),

  Destination(
    path: '/more/devices',
    label: (l) => l.nav_devices,
    icon: Icons.devices_outlined,
    screen: (_) => const DevicesScreen(),
  ),

  // Needs you (ADR-0085): every question, bank or not, so it is listed without bank connections.
  // The app bar's inbox opens it too, with `needsYouCountProvider` as its badge.
  Destination(
    path: '/more/needs-you',
    label: (l) => l.needsYou_title,
    icon: Icons.inbox_outlined,
    screen: (_) => const NeedsYouScreen(),
  ),

  Destination(
    path: '/more/bank',
    label: (l) => l.bank_title,
    icon: Icons.sync_alt_outlined,
    screen: (_) => const BankScreen(),
    needsBank: true,
  ),

  Destination(
    path: '/more/preferences',
    label: (l) => l.nav_preferences,
    icon: Icons.tune_outlined,
    screen: (_) => const PreferencesScreen(),
  ),

  Destination(
    path: '/more/admin',
    label: (l) => l.nav_admin,
    icon: Icons.admin_panel_settings_outlined,
    screen: (_) => const AdminScreen(),
    adminOnly: true,
  ),

  Destination(
    path: '/more/whats-new',
    label: (l) => l.nav_whatsNew,
    icon: Icons.new_releases_outlined,
    screen: (_) => const WhatsNewScreen(),
  ),

  Destination(
    path: '/more/about',
    label: (l) => l.more_about,
    icon: Icons.info_outline,
    screen: (_) => const AboutScreen(),
  ),
];
