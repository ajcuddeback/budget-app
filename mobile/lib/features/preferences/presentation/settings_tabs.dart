import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/shared/widgets/place_tabs.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// The Settings place's tabs (Redesign (A)): Preferences, Household, Banks where bank connections
/// are in use (More's rule), and Admin for the instance administrator. Each tab goes to the route
/// More already has for it, so no shell file changes. Hiding Admin is a courtesy: the admin API
/// refuses anybody else (ADR-0029).
enum SettingsTab { preferences, household, banks, admin }

class SettingsTabs extends ConsumerWidget {
  const SettingsTabs({required this.current, super.key});

  final SettingsTab current;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final admin = ref.watch(signedInProvider)?.user.instanceAdmin ?? false;
    final bank = ref.watch(bankStatusProvider).data?.listed ?? false;
    final tabs = [
      (SettingsTab.preferences, l.nav_preferences, '/more/preferences'),
      (SettingsTab.household, l.nav_household, '/more/household'),
      if (bank || current == SettingsTab.banks) (SettingsTab.banks, l.bank_title, '/more/bank'),
      if (admin || current == SettingsTab.admin) (SettingsTab.admin, l.nav_admin, '/more/admin'),
    ];
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(
        SpaceTokens.s4,
        0,
        SpaceTokens.s4,
        SpaceTokens.s2,
      ),
      child: Align(
        alignment: AlignmentDirectional.centerStart,
        child: PlaceTabs(
          labels: [for (final tab in tabs) tab.$2],
          selected: tabs.indexWhere((tab) => tab.$1 == current),
          onSelected: (i) => context.go(tabs[i].$3),
        ),
      ),
    );
  }
}
