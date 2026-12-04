import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/import/data/imports_repository.dart';
import 'package:budget_owl/features/import/domain/import_questions.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart' show Bidi, DateFormat;
import 'package:material_ui/material_ui.dart';

/// The payee text an import has learned to suggest this card for (#65), with Remove.
///
/// A rule only ever pre-selects a card on the import review; nothing is applied unseen. A
/// `VIEWER` reads the list and is offered no Remove (the server refuses them anyway). **If the
/// list cannot be read, which is what a server a release behind answers, the section is left out
/// and the page still loads.** The pattern is text from somebody's bank statement: its own text,
/// laid out in its own direction, never inside a sentence.
class CardImportRules extends ConsumerWidget {
  const CardImportRules({
    required this.accountId,
    required this.canWrite,
    required this.busy,
    required this.onRemove,
    super.key,
  });

  final String accountId;
  final bool canWrite;
  final bool busy;
  final void Function(ImportCardRule rule) onRemove;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final snapshot = ref.watch(importCardRulesProvider(accountId));
    final rules = snapshot.data;
    if (rules == null) return const SizedBox.shrink();
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: context.colors.muted);
    return PlanCard(
      title: l.card_rules_heading,
      children: [
        if (snapshot.isStale) StaleBanner(fetchedAt: snapshot.fetchedAt!, error: snapshot.error!),
        CardNote(l.card_rules_intro),
        if (rules.isEmpty) CardNote(l.card_rules_empty),
        for (final rule in rules)
          Padding(
            padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
            child: Row(
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        rule.pattern,
                        textDirection: Bidi.detectRtlDirectionality(rule.pattern)
                            ? TextDirection.rtl
                            : TextDirection.ltr,
                        style: text.titleSmall,
                      ),
                      Text(
                        l.card_rules_saved(
                          DateFormat.yMMMd(context.localeName)
                              .add_jm()
                              .format(rule.createdAt.toLocal()),
                        ),
                        style: muted,
                      ),
                    ],
                  ),
                ),
                if (canWrite)
                  Semantics(
                    label: '${l.card_rules_remove} ${rule.pattern}',
                    button: true,
                    excludeSemantics: true,
                    child: TextButton(
                      onPressed: busy ? null : () => onRemove(rule),
                      child: Text(l.card_rules_remove),
                    ),
                  ),
              ],
            ),
          ),
      ],
    );
  }
}
