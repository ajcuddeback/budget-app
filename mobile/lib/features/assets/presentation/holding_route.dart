import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/presentation/holding_screen.dart';
import 'package:budget_owl/features/assets/presentation/metal_entries_screen.dart';
import 'package:budget_owl/features/whats_new/data/release_notes.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// `/more/assets/:id/entries`: the **holding** (Sell, Add more, History) on a server that has them
/// (#103), and the old *Bought and sold* page on one that does not. The choice is the server's
/// release notes ([serverHasSaleProvider]); until they have answered, a wait, never a flash of the
/// wrong page. A server whose notes cannot be read at all gets the old page, which sends nothing
/// an older server refuses.
class HoldingRoute extends ConsumerWidget {
  const HoldingRoute({required this.id, super.key});

  final String id;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    if (!ref.watch(serverKnownProvider)) {
      return Screen(
        title: context.l10n.assets_history2_screenTitle,
        body: SnapshotView<Object>(
          snapshot: ref.watch(releaseNotesProvider),
          onRetry: () => ref.read(releaseNotesProvider.notifier).refresh(),
          builder: (context, _, _) => const SizedBox.shrink(),
        ),
      );
    }
    return ref.watch(serverHasSaleProvider) ? HoldingScreen(id: id) : MetalEntriesScreen(id: id);
  }
}
