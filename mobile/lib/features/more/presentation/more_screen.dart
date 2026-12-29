import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/routing/destinations.dart';
import 'package:budget_owl/core/session/server_store.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/check_in/data/check_in_repository.dart';
import 'package:budget_owl/features/check_in/domain/check_in.dart';
import 'package:budget_owl/features/needs_you/data/needs_you_repository.dart';
import 'package:budget_owl/features/rules/data/rules.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' show DateFormat;
import 'package:material_ui/material_ui.dart';

/// More (mobile-app.md, "Redesign (A)"): the places the bottom bar has no room for, in four
/// groups — Every week, Plans, Your money, Settings — then the pages reached from inside a place,
/// the server and signing out. Banks is listed only where bank connections are in use, Admin only
/// for the instance administrator; the API refuses anybody else whatever this shows. Rules (#196)
/// is listed under Every week where a bank is connected or any rule exists, as the server says.
class MoreScreen extends ConsumerWidget {
  const MoreScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final session = ref.watch(signedInProvider);
    final server = session?.server;
    final ruleSummary = ref.watch(rulesSummaryProvider).data;
    final offered = {
      if (ref.watch(bankStatusProvider).data?.listed ?? false) Audience.banks,
      if (session?.user.instanceAdmin ?? false) Audience.admin,
      if (ruleSummary?.listed ?? false) Audience.rules,
    };
    final count = ref.watch(needsYouCountProvider);
    final week = ref.watch(checkInProvider(null)).data;
    final due = week == null || week.status == CheckInStatus.completed
        ? null
        : l.shell_checkInDue(DateFormat.EEEE(context.localeName).format(week.weekEnd.forPicker));
    String? metaOf(Destination d) {
      if (d == checkIn) return due;
      if (d == needsYou && count > 0) {
        return count == 1 ? l.more_questionOne : l.more_questions(count.toString());
      }
      if (d == admin) return l.more_thisServer;
      if (d == rules && ruleSummary != null && ruleSummary.count > 0) {
        return ruleSummary.count == 1 ? l.more_ruleOne : l.more_rules('${ruleSummary.count}');
      }
      return null;
    }

    Widget group(String title, List<Destination> rows) => _Group(
      title: title,
      children: [
        for (final d in rows)
          if (d.audience == null || offered.contains(d.audience))
            _Row(destination: d, meta: metaOf(d), badge: d == needsYou && count > 0 ? count : null),
      ],
    );

    return Screen(
      title: l.nav_more,
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          group(l.shell_everyWeek, [checkIn, needsYou, rules]),
          group(l.place_plans, placeTabs[Place.plans]!),
          group(l.more_yourMoney, [netWorth, assets, insights]),
          group(l.place_settings, [...placeTabs[Place.settings]!, categories, devices]),
          _Group(
            children: [
              for (final d in [importStatement, whatsNew, about]) _Row(destination: d),
            ],
          ),
          Overline(l.more_server),
          if (server != null)
            ListTile(
              leading: const Icon(Icons.dns_outlined),
              title: Text(server.display),
              // Beside the address: the CA on this phone it is trusted through, if any (S1).
              subtitle: ref.watch(pinnedCaProvider) == null
                  ? Text(l.more_changeServer)
                  : Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        TrustedThroughNote(changeServer: l.more_changeServer),
                        const SizedBox(height: SpaceTokens.s1),
                        Text(l.more_changeServer),
                      ],
                    ),
              onTap: () async {
                final confirmed = await confirmAction(
                  context,
                  heading: l.more_changeServerHeading,
                  message: l.more_changeServerMessage(server.display),
                  action: l.more_changeServer,
                  destructive: true,
                );
                if (confirmed) {
                  await ref.read(sessionProvider.notifier).signOut(forgetServer: true);
                }
              },
            ),
          ListTile(
            leading: Icon(Icons.logout, color: context.colors.negative),
            title: Text(l.nav_signOut),
            onTap: () async {
              final confirmed = await confirmAction(
                context,
                heading: l.more_signOutHeading,
                message: l.more_signOutMessage,
                action: l.nav_signOut,
                destructive: true,
              );
              if (confirmed) await ref.read(sessionProvider.notifier).signOut();
            },
          ),
        ],
      ),
    );
  }
}

/// A card of rows, its title small above them, a hairline between rows.
class _Group extends StatelessWidget {
  const _Group({required this.children, this.title});

  final String? title;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final heading = title;
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(
        SpaceTokens.s4,
        SpaceTokens.s2,
        SpaceTokens.s4,
        SpaceTokens.s2,
      ),
      child: Card(
        margin: EdgeInsets.zero,
        child: Padding(
          padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (heading != null)
                Padding(
                  padding: const EdgeInsetsDirectional.fromSTEB(
                    SpaceTokens.s4,
                    SpaceTokens.s2,
                    SpaceTokens.s4,
                    0,
                  ),
                  child: Semantics(
                    header: true,
                    child: Text(
                      heading,
                      style: Theme.of(context).textTheme.labelMedium?.copyWith(color: c.ink2),
                    ),
                  ),
                ),
              for (final (index, child) in children.indexed) ...[
                if (index > 0) Divider(height: 1, indent: SpaceTokens.s4, color: c.line),
                child,
              ],
            ],
          ),
        ),
      ),
    );
  }
}

class _Row extends StatelessWidget {
  const _Row({required this.destination, this.meta, this.badge});

  final Destination destination;
  final String? meta;
  final int? badge;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final said = meta;
    final count = badge;
    return ListTile(
      minTileHeight: SizeTokens.touchLg,
      leading: BoIcon(destination.icon, color: c.ink2),
      title: Text(destination.label(l)),
      subtitle: said == null ? null : Text(said),
      trailing: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (count != null)
            Badge(
              label: Text(count.toString()),
              backgroundColor: c.accentSoft,
              textColor: c.accentInk,
            ),
          const Icon(Icons.chevron_right),
        ],
      ),
      onTap: () => context.go(destination.path),
    );
  }
}
