import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/presentation/asset_text.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// The debt page's equity line, when an asset secures the debt: *"Home equity $142,000.00 · value
/// $410,000.00, owed $268,000.00, updated Nov 2026"*. Its own read, and never a reason to fail the
/// page: with no asset, or a server a release behind, it shows nothing.
class SecuredEquityLine extends ConsumerWidget {
  const SecuredEquityLine({required this.debtId, super.key});

  final String debtId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final page = ref.watch(securedAssetProvider(debtId)).data;
    final asset = page == null || page.content.isEmpty ? null : page.content.first;
    final said = asset == null ? null : debtEquityText(context, asset);
    if (said == null) return const SizedBox.shrink();
    return Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
      child: InkWell(onTap: () => context.go('/more/assets'), child: Sentence(said)),
    );
  }
}
