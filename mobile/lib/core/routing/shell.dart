import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/routing/destinations.dart';
import 'package:budget_owl/core/session/current_user.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/needs_you/data/needs_you_repository.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// The shell around every signed-in screen (mobile-app.md, "Redesign (A)"): an app bar naming the
/// place, with the *Needs you* inbox and the member's avatar; the place's tabs on a tab's page; the
/// floating bottom bar of Home, Transactions, Budget, Accounts and More; and the + button on Home,
/// Transactions and Budget for anybody who may write.
class AppShell extends ConsumerWidget {
  const AppShell({required this.shell, required this.location, super.key});

  final StatefulNavigationShell shell;

  /// Where the member is, as the router has it.
  final String location;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final session = ref.watch(signedInProvider);
    final place = placeOf(location);
    final role = session?.membership?.role;
    final canWrite = role == Role.owner || role == Role.member;
    return Scaffold(
      appBar: _AppBar(title: placeLabel(l, place), name: session?.user.displayName ?? ''),
      body: shell,
      floatingActionButton: canWrite && addPlaces.contains(place) ? const _AddButton() : null,
      bottomNavigationBar: _BottomBar(
        selected: barIndexOf(place),
        onSelect: (index) => shell.goBranch(index, initialLocation: index == shell.currentIndex),
      ),
    );
  }
}

class _AppBar extends ConsumerWidget implements PreferredSizeWidget {
  const _AppBar({required this.title, required this.name});

  final String title;
  final String name;

  @override
  Size get preferredSize => const Size.fromHeight(kToolbarHeight);

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final c = context.colors;
    final count = ref.watch(needsYouCountProvider);
    // TODO(BoIcon): the logo mark sits before the title once the shared icon set lands.
    return AppBar(
      automaticallyImplyLeading: false,
      title: Text(title, style: Theme.of(context).textTheme.titleLarge),
      actions: [
        IconButton(
          tooltip: count > 0 ? l.shell_needsYouCount(count.toString()) : l.place_needsYou,
          onPressed: () => context.go(needsYou.path),
          icon: Badge(
            isLabelVisible: count > 0,
            label: Text(count.toString()),
            backgroundColor: c.accentSoft,
            textColor: c.accentInk,
            child: const Icon(Icons.inbox_outlined),
          ),
        ),
        Padding(
          padding: const EdgeInsetsDirectional.only(end: SpaceTokens.s3),
          child: IconButton(
            tooltip: l.place_settings,
            onPressed: () => context.go(preferences.path),
            // TODO(PayeeAvatar): the shared monogram avatar replaces these initials once it lands.
            icon: CircleAvatar(
              radius: SizeTokens.avatarSm / 2,
              backgroundColor: c.accentSoft,
              foregroundColor: c.accentInk,
              child: ExcludeSemantics(
                child: Text(
                  initialsOf(name),
                  style: Theme.of(context).textTheme.labelMedium?.copyWith(color: c.accentInk),
                ),
              ),
            ),
          ),
        ),
      ],
    );
  }
}

/// A tab's page under its place's tabs (Budget, Accounts, Plans, Settings). Each tab's route draws
/// its own strip, so the shell's body never changes height and the other places' pages, kept in
/// the background, are never laid out again (a spinner there kept ticking when it did).
class TabbedPage extends ConsumerWidget {
  const TabbedPage({required this.place, required this.current, required this.child, super.key});

  final Place place;
  final Destination current;
  final Widget child;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final offered = {
      if (ref.watch(bankStatusProvider).data?.listed ?? false) Audience.banks,
      if (ref.watch(signedInProvider)?.user.instanceAdmin ?? false) Audience.admin,
    };
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _PlaceTabs(place: place, tabs: tabsFor(place, offered), current: current),
        Expanded(child: child),
      ],
    );
  }
}

/// A place's pages, scrolling sideways when they do not fit. Separate routes, so each is a
/// link-like choice with the current one selected, never a swipeable tab view.
// TODO(PlaceTabs): the shared tab strip replaces these chips once it lands.
class _PlaceTabs extends StatelessWidget {
  const _PlaceTabs({required this.place, required this.tabs, required this.current});

  final Place place;
  final List<Destination> tabs;
  final Destination current;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return Semantics(
      container: true,
      label: l.shell_tabs(placeLabel(l, place)),
      child: SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        padding: const EdgeInsetsDirectional.fromSTEB(
          SpaceTokens.s4,
          SpaceTokens.s1,
          SpaceTokens.s4,
          SpaceTokens.s1,
        ),
        child: Row(
          children: [
            for (final tab in tabs)
              Padding(
                padding: const EdgeInsetsDirectional.only(end: SpaceTokens.s2),
                child: ChoiceChip(
                  label: Text(tab.label(l)),
                  selected: tab == current,
                  showCheckmark: false,
                  onSelected: (_) => context.go(tab.path),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

class _AddButton extends StatelessWidget {
  const _AddButton();

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return FloatingActionButton(
      tooltip: context.l10n.shell_addSpending,
      shape: const CircleBorder(),
      backgroundColor: c.brand,
      foregroundColor: c.onBrand,
      onPressed: () => context.go('${transactions.path}?do=add'),
      child: const Icon(Icons.add),
    );
  }
}

/// The floating pill: Home, Transactions, Budget, Accounts, More, labels always shown.
class _BottomBar extends StatelessWidget {
  const _BottomBar({required this.selected, required this.onSelect});

  final int selected;
  final ValueChanged<int> onSelect;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    return SafeArea(
      child: Padding(
        padding: const EdgeInsetsDirectional.fromSTEB(
          SpaceTokens.s3,
          0,
          SpaceTokens.s3,
          SpaceTokens.s3,
        ),
        child: Material(
          color: c.surface,
          elevation: SpaceTokens.s2,
          shadowColor: c.ink,
          shape: const StadiumBorder(),
          clipBehavior: Clip.antiAlias,
          // The labels are the smallest size in the scale; at 1.3x "Transactions" no longer fits
          // a fifth of a 390-wide phone, so they hold the token's own size.
          child: MediaQuery.withClampedTextScaling(
            maxScaleFactor: 1,
            child: NavigationBar(
              height: SizeTokens.bottomBarH,
              selectedIndex: selected,
              onDestinationSelected: onSelect,
              labelBehavior: NavigationDestinationLabelBehavior.alwaysShow,
              destinations: [
                for (final (place, tabs) in barBranches)
                  NavigationDestination(icon: Icon(tabs.first.icon), label: placeLabel(l, place)),
                NavigationDestination(icon: const Icon(Icons.grid_view), label: l.nav_more),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// The first letter of a name's first two words, upper-cased: "Alex Rivera" is "AR".
String initialsOf(String name) => name
    .split(RegExp(r'[^\p{L}\p{N}]+', unicode: true))
    .where((word) => word.isNotEmpty)
    .take(2)
    .map((word) => String.fromCharCode(word.runes.first).toUpperCase())
    .join();
