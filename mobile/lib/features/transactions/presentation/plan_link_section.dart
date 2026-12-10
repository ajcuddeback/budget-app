import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/transactions/data/plan_link_repository.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/features/transactions/presentation/plan_link_card.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart' show SheetFrame;
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Owns one "Is this a bill?" question: reads the candidates, sends the attach or the unlink, and
/// says what came of it through [onFinished] (a notice to show, or null when nothing was done).
///
/// **[quiet]** is the follow-up after recording: it shows nothing at all unless there is something
/// to choose, and says nothing if the candidates cannot be read, so the question never becomes a
/// step on every entry, and a transaction that saved is not made to look as if it failed. From a
/// row's own control it always answers.
///
/// A server a release behind answers `404`: the feature is hidden (see [PlanLinkSupport]) and
/// nothing is said.
class PlanLinkSection extends ConsumerStatefulWidget {
  const PlanLinkSection({
    required this.transaction,
    required this.onFinished,
    this.quiet = false,
    super.key,
  });

  final Transaction transaction;
  final bool quiet;
  final void Function(String? notice) onFinished;

  @override
  ConsumerState<PlanLinkSection> createState() => _PlanLinkSectionState();
}

class _PlanLinkSectionState extends ConsumerState<PlanLinkSection> {
  PlanCandidates? _candidates;
  bool _loading = true;
  bool _busy = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    unawaited(_load());
  }

  void _finish(String? notice) {
    // Not during a build: a quiet question that has nothing to ask closes itself afterwards.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) widget.onFinished(notice);
    });
  }

  Future<void> _load() async {
    try {
      final found = await ref.read(planLinkApiProvider).candidates(widget.transaction.id);
      if (!mounted) return;
      if (widget.quiet && !found.hasQuestion) {
        _finish(null);
        return;
      }
      setState(() {
        _candidates = found;
        _loading = false;
      });
      // A question that turns up while the ledger is scrolled is brought into view, not left
      // somewhere above the person's thumb.
      if (widget.quiet) {
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (mounted) {
            Scrollable.ensureVisible(context, duration: const Duration(milliseconds: 200));
          }
        });
      }
    } on AppError catch (error) {
      if (!mounted) return;
      if (widget.quiet || isNoSuchRoute(error)) {
        _finish(null);
        return;
      }
      setState(() {
        _error = writeFailureText(context, ref, error);
        _loading = false;
      });
    }
  }

  /// A code that means something particular to linking says it in linking's own words.
  String _said(AppError error) {
    final l = context.l10n;
    return switch (error.code) {
      'transaction-recorded-by-bill' => l.planLink_recordedByBill,
      'transaction-recorded-by-income' => l.planLink_recordedByIncome,
      'conflict' => l.planLink_conflict,
      _ => writeFailureText(context, ref, error),
    };
  }

  Future<void> _attach(Map<String, Object> body) async {
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final linked = await ref.read(planLinkApiProvider).attach(widget.transaction.id, body);
      final notice = body.containsKey('incomeSourceId')
          ? l.planLink_doneIncome
          : linked.debtPaymentRecorded
          ? l.planLink_doneBillDebt
          : l.planLink_doneBill;
      if (mounted) widget.onFinished(notice);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = _said(error));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _unlink() async {
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(planLinkApiProvider).detach(widget.transaction.id);
      if (mounted) widget.onFinished(l.planLink_unlinked);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = _said(error));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    // A quiet question stays out of sight until it knows it has something to ask.
    if (widget.quiet && _candidates == null) return const SizedBox.shrink();
    return PlanLinkCard(
      transaction: widget.transaction,
      candidates: _candidates,
      loading: _loading,
      busy: _busy,
      online: canWriteNow(ref),
      error: _error,
      onAttach: _attach,
      onUnlink: _unlink,
      onDismiss: () => widget.onFinished(null),
    );
  }
}

/// The row's own "Link to a bill" / "See bill link": the same question in a sheet, so it is in front of
/// the person wherever in a long ledger the row was. Pops with the notice to show.
class PlanLinkSheet extends StatelessWidget {
  const PlanLinkSheet({required this.transaction, super.key});

  final Transaction transaction;

  @override
  Widget build(BuildContext context) => SheetFrame(
    title: context.l10n.planLink_openFor(
      planLinkActionLabel(context, transaction),
      transaction.payeeName ?? transaction.accountName,
    ),
    busy: false,
    children: [
      PlanLinkSection(
        transaction: transaction,
        onFinished: (notice) => Navigator.of(context).pop(notice),
      ),
    ],
  );
}

/// What the row's control says: the link it already has, else what it could be linked to.
String planLinkActionLabel(BuildContext context, Transaction row) {
  final l = context.l10n;
  if (row.bill != null) return l.planLink_open_linked;
  if (row.income != null) return l.planLink_open_linkedIncome;
  return row.outgoing ? l.planLink_open_bill : l.planLink_open_income;
}
