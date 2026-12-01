import 'dart:async';

import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/admin/data/admin_repository.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// The instance's time zone, chosen from the server's own list (`GET /api/admin/time-zones`),
/// grouped by region and searchable. Returns the name picked, or null when dismissed; the server
/// decides whether to accept it.
Future<String?> showTimeZoneSheet(BuildContext context, {required String? current}) =>
    showModalBottomSheet<String>(
      context: context,
      useRootNavigator: true,
      isScrollControlled: true,
      builder: (_) => _TimeZoneSheet(current: current),
    );

class _TimeZoneSheet extends ConsumerStatefulWidget {
  const _TimeZoneSheet({required this.current});

  final String? current;

  @override
  ConsumerState<_TimeZoneSheet> createState() => _TimeZoneSheetState();
}

class _TimeZoneSheetState extends ConsumerState<_TimeZoneSheet> {
  String _query = '';

  /// "America/New_York" is found by typing "new york" as well as "new_york".
  static String _plain(String name) => name.replaceAll('_', ' ').toLowerCase();

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final snapshot = ref.watch(timeZonesProvider);
    return SafeArea(
      child: SizedBox(
        height: MediaQuery.sizeOf(context).height * 0.85,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Gutter(
              child: Semantics(
                header: true,
                child: Text(l.admin_timeZone_choose, style: Theme.of(context).textTheme.titleLarge),
              ),
            ),
            Gutter(
              child: TextField(
                autocorrect: false,
                enableSuggestions: false,
                decoration: InputDecoration(
                  labelText: l.admin_timeZone_search,
                  prefixIcon: const Icon(Icons.search),
                ),
                onChanged: (value) => setState(() => _query = value.trim().toLowerCase()),
              ),
            ),
            const SizedBox(height: SpaceTokens.s2),
            Expanded(
              child: SnapshotView(
                snapshot: snapshot,
                onRetry: () => unawaited(ref.read(timeZonesProvider.notifier).refresh()),
                builder: (context, names, _) => _list(context, names),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _list(BuildContext context, List<String> listed) {
    final l = context.l10n;
    final held = widget.current;
    final names = [if (held != null && !listed.contains(held)) held, ...listed];
    final shown = _query.isEmpty
        ? names
        : [
            for (final name in names)
              if (_plain(name).contains(_query.replaceAll('_', ' '))) name,
          ];
    if (shown.isEmpty) {
      return Gutter(child: Text(l.admin_timeZone_noMatch));
    }
    final rows = <Object>[];
    String? region;
    for (final name in shown) {
      final slash = name.indexOf('/');
      final group = slash < 0 ? '' : name.substring(0, slash);
      if (group != region) {
        region = group;
        if (group.isNotEmpty) rows.add(group);
      }
      rows.add((
        name: name,
        label: slash < 0 ? name : name.substring(slash + 1).replaceAll('_', ' '),
      ));
    }
    return ListView.builder(
      itemCount: rows.length,
      itemBuilder: (context, index) {
        final row = rows[index];
        if (row is String) {
          return Gutter(
            child: Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
              child: Semantics(
                header: true,
                child: Text(
                  row,
                  style: Theme.of(context).textTheme.labelLarge
                      ?.copyWith(color: context.colors.muted),
                ),
              ),
            ),
          );
        }
        final zone = row as ({String name, String label});
        return ListTile(
          title: Text(zone.label),
          selected: zone.name == held,
          trailing: zone.name == held ? const Icon(Icons.check) : null,
          onTap: () => Navigator.of(context).pop(zone.name),
        );
      },
    );
  }
}
