import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/household/presentation/section_card.dart';
import 'package:budget_owl/features/whats_new/data/release_notes.dart';
import 'package:budget_owl/features/whats_new/domain/release.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

/// What changed in each version, newest first, from the server's own changelog. Every line is
/// plain `Text`: nothing the server sends is interpreted as markup.
class WhatsNewScreen extends ConsumerWidget {
  const WhatsNewScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    return Screen(
      title: l.nav_whatsNew,
      onRefresh: () => ref.read(releaseNotesProvider.notifier).refresh(),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.whatsNew_lede),
          SnapshotView(
            snapshot: ref.watch(releaseNotesProvider),
            onRetry: () => ref.read(releaseNotesProvider.notifier).refresh(),
            builder: (context, releases, stale) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (stale != null) Gutter(child: stale),
                if (releases.isEmpty) Lede(l.whatsNew_empty),
                for (final release in releases) _ReleaseCard(release: release),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _ReleaseCard extends StatelessWidget {
  const _ReleaseCard({required this.release});

  final Release release;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final date = DateFormat.yMMMd(context.localeName).format(release.date);
    return SectionCard(
      title: '${release.version} · $date',
      children: [
        if (release.whatsNew.isNotEmpty) ...[
          Text(l.whatsNew_new, style: text.titleSmall),
          for (final line in release.whatsNew) _Line(line),
        ],
        if (release.fixed.isNotEmpty) ...[
          const SizedBox(height: SpaceTokens.s2),
          Text(l.whatsNew_fixed, style: text.titleSmall),
          for (final line in release.fixed) _Line(line),
        ],
      ],
    );
  }
}

class _Line extends StatelessWidget {
  const _Line(this.line);

  final String line;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text('•  ', style: TextStyle(color: context.colors.muted)),
        Expanded(child: Text(line)),
      ],
    ),
  );
}
