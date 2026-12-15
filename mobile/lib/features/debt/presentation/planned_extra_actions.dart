import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart' show currentPeriod;
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/debt/domain/planned_extra.dart';
import 'package:budget_owl/features/debt/presentation/planned_extra_sheet.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// What a planned-extra action ended in: a sentence to say, or the refusal to show. Both null is
/// *nothing happened* (cancelled, or nothing changed).
typedef PlannedExtraOutcome = ({String? said, AppError? error});

const PlannedExtraOutcome _nothing = (said: null, error: null);

/// Asks first, then deletes the row, a past one too. Payments counted toward it stay, unlinked.
/// The one confirm and error handling for the debt page, the Budget and the plan screen (#124): a
/// `409` (including `planned-extra-has-payments`) or a `404` re-reads every screen, because
/// somebody else has changed the row. The write bumps the data revision on success, so the Budget
/// and the plan refresh themselves.
Future<PlannedExtraOutcome> confirmDeletePlannedExtra(
  BuildContext context,
  WidgetRef ref,
  PlannedExtra row,
) async {
  final l = context.l10n;
  final sure = await confirmAction(
    context,
    heading: l.plannedExtra_removeTitle,
    message: l.plannedExtra_removeBody,
    action: l.common_delete,
    destructive: true,
  );
  if (!sure || !context.mounted) return _nothing;
  try {
    await ref.read(debtWriterProvider).deletePlannedExtra(row);
    return (said: l.plannedExtra_removed, error: null);
  } on AppError catch (error) {
    if (error.status == 409 || error.status == 404) {
      ref.read(dataRevisionProvider.notifier).bump();
    }
    return (said: null, error: error);
  }
}

/// Opens the planned-extra sheet on [row], the debt choosable (a row with payments counted toward
/// it is pinned by the sheet itself). For the Budget and the plan screen, where the debt is not
/// fixed by the page.
Future<String?> editPlannedExtraSheet(BuildContext context, WidgetRef ref, PlannedExtra row) =>
    openSheet(
      context,
      PlannedExtraSheet(
        row: row,
        pickDebt: true,
        debtId: row.debtId ?? '',
        month: currentPeriod(ref.read(clockProvider)()).wire,
        currency: row.currency,
      ),
    );

/// The whole row for one the Budget lists by id: a read the user waits for. Null when somebody
/// else deleted it meanwhile; every screen re-reads then, and the row is gone from them. Throws the
/// [AppError] of a failed read.
Future<PlannedExtra?> readPlannedExtra(WidgetRef ref, String month, String id) async {
  final row = await ref.read(plannedExtraReaderProvider)(month, id);
  if (row == null) ref.read(dataRevisionProvider.notifier).bump();
  return row;
}

/// Edit and Delete buttons for one planned-extra row, as bare children so a row that already lays
/// its figure and buttons out in one `Wrap` (the debt page) keeps its layout. **Members only**
/// ([canWrite]; the server enforces the role anyway), Edit not for a month that has passed
/// ([past]). Where several rows share a month (the Budget, the plan), [named] adds the debt to each
/// control's accessible name; a null [debtName] is *Let the plan decide*.
List<Widget> plannedExtraButtons(
  BuildContext context, {
  required String month,
  required bool canWrite,
  required bool past,
  required VoidCallback onEdit,
  required VoidCallback onDelete,
  bool named = false,
  String? debtName,
}) {
  if (!canWrite) return const [];
  final l = context.l10n;
  final monthName = monthText(month, context.localeName);
  final who = debtName ?? l.plannedExtra_letThePlanDecide;
  return [
    if (!past)
      Semantics(
        label: named
            ? l.plannedExtra_phone_editNamedLabel(who, monthName)
            : l.plannedExtra_editLabel(monthName),
        button: true,
        excludeSemantics: true,
        child: OutlinedButton(onPressed: onEdit, child: Text(l.common_edit)),
      ),
    Semantics(
      label: named
          ? l.plannedExtra_phone_deleteNamedLabel(who, monthName)
          : l.plannedExtra_deleteLabel(monthName),
      button: true,
      excludeSemantics: true,
      child: OutlinedButton(onPressed: onDelete, child: Text(l.common_delete)),
    ),
  ];
}

/// [plannedExtraButtons] in a `Wrap` of their own, for the Budget and the plan.
class PlannedExtraControls extends StatelessWidget {
  const PlannedExtraControls({
    required this.month,
    required this.canWrite,
    required this.past,
    required this.onEdit,
    required this.onDelete,
    this.debtName,
    super.key,
  });

  /// `YYYY-MM`, for the accessible names.
  final String month;
  final bool canWrite;
  final bool past;
  final String? debtName;
  final VoidCallback onEdit;
  final VoidCallback onDelete;

  @override
  Widget build(BuildContext context) {
    final buttons = plannedExtraButtons(
      context,
      month: month,
      canWrite: canWrite,
      past: past,
      onEdit: onEdit,
      onDelete: onDelete,
      named: true,
      debtName: debtName,
    );
    if (buttons.isEmpty) return const SizedBox.shrink();
    return Wrap(
      crossAxisAlignment: WrapCrossAlignment.center,
      spacing: SpaceTokens.s2,
      runSpacing: SpaceTokens.s1,
      children: buttons,
    );
  }
}
