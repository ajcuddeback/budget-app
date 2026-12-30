import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/features/transactions/data/plan_link_repository.dart';
import 'package:nightjar/features/transactions/domain/plan_link.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/features/transactions/presentation/plan_link_card.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart' show SheetFrame;
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/write_failure.dart';

/// Owns one "Link to a bill" question for a transaction already recorded: reads the candidates,
/// sends the attach or the unlink, and says what came of it through [onFinished] (a notice to
/// show, or null when nothing was done).
///
/// It is asked only from a row's own control. There is no follow-up after saving: the entry form
/// carries the question instead ("Pays a bill", #115).
///
/// A server a release behind answers `404 request-rejected`: the feature is hidden (see
/// [PlanLinkSupport]) and nothing is said.
class PlanLinkSection extends ConsumerStatefulWidget {
  const PlanLinkSection({required this.transaction, required this.onFinished, super.key});

  final Transaction transaction;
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

  Future<void> _load({bool wider = false}) async {
    try {
      final found = await ref
          .read(planLinkApiProvider)
          .candidates(widget.transaction.id, wider: wider);
      if (!mounted) return;
      setState(() {
        // A server a release behind ignores the ask: this is the list there is.
        _candidates = wider ? found.asWider() : found;
        _loading = false;
      });
    } on AppError catch (error) {
      if (!mounted) return;
      if (isNoSuchRoute(error)) {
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
      final notice = body['replaceRecordedDeposit'] == true
          ? l.planLink_doneReplaced
          : body.containsKey('incomeSourceId')
          ? l.planLink_doneIncome
          : linked.debtPaymentRecorded
          ? l.planLink_doneBillDebt
          : linked.alreadyLogged
          ? l.planLink_doneBillAlreadyLogged
          : linked.asked
          ? l.planLink_doneBillAsked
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
      // "Show every paycheck" (0.10.2): the same question over the wider window.
      onWiden: () {
        setState(() {
          _loading = true;
          _error = null;
        });
        unawaited(_load(wider: true));
      },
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
    // Money in not yet linked asks one short question (0.10.2).
    title: !transaction.outgoing && !transaction.linkedToPlan
        ? context.l10n.planLink_incomeTitle
        : context.l10n.planLink_openFor(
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
