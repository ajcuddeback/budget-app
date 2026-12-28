import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/envelopes/data/envelopes.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart';
import 'package:budget_owl/features/envelopes/presentation/budget_cards.dart';
import 'package:budget_owl/features/transactions/presentation/ledger_focus.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/jar.dart';
import 'package:budget_owl/shared/widgets/sheet.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// What the log's buttons do. The screen owns every write; the sheet only says which was asked.
final class EnvelopeLogActions {
  const EnvelopeLogActions({
    required this.logSpend,
    required this.edit,
    required this.stopRepeating,
    required this.archive,
    required this.delete,
    required this.entry,
    required this.offline,
    required this.repeatsOn,
    required this.repeatsLabel,
  });

  final void Function(Envelope envelope) logSpend;
  final void Function(Envelope envelope) edit;
  final void Function(Envelope envelope) stopRepeating;
  final void Function(Envelope envelope) archive;
  final void Function(Envelope envelope) delete;
  final void Function(Envelope envelope, EnvelopeEntry entry) entry;

  /// Says on the screen why writes are off.
  final VoidCallback offline;

  /// Whether this month of a repeat is followed by more, so there is something to stop.
  final bool Function(Envelope envelope) repeatsOn;

  /// *Repeats every month* or *Repeats until …*, or null for a single month.
  final String? Function(Envelope envelope) repeatsLabel;
}

/// An envelope's log in a sheet: its figures, a member's actions, and every entry, newest first,
/// each saying where its figure came from (the web's `app-envelope-log`).
///
/// Log spend and an entry's actions leave the sheet open, so the new row is seen arriving. Edit,
/// Stop repeating, Archive and Delete close it first: the screen says how they went. Offline, any
/// action closes it and the screen says why nothing was sent. A `VIEWER` reads the same sheet with
/// no buttons and rows that do not open.
Future<void> showEnvelopeLog(
  BuildContext context, {
  required Envelope envelope,
  required bool canWrite,
  required EnvelopeLogActions actions,
}) => showBoSheet<void>(
  context,
  label: envelope.name,
  initialHeight: 0.75,
  builder: (sheetContext, controller) =>
      _EnvelopeLog(initial: envelope, canWrite: canWrite, actions: actions, controller: controller),
);

class _EnvelopeLog extends ConsumerWidget {
  const _EnvelopeLog({
    required this.initial,
    required this.canWrite,
    required this.actions,
    required this.controller,
  });

  final Envelope initial;
  final bool canWrite;
  final EnvelopeLogActions actions;
  final ScrollController controller;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final online = canWriteNow(ref);
    // The month's list as it is now, so the figures follow a spend logged from here.
    final listed = ref.watch(envelopesProvider(initial.period)).data?.envelopes;
    final e = listed?.where((x) => x.id == initial.id).firstOrNull ?? initial;
    final over = e.overspent;
    final repeats = actions.repeatsLabel(e);

    void close() => Navigator.of(context).pop();
    void staying(void Function() action) {
      if (!online) {
        close();
        actions.offline();
        return;
      }
      action();
    }

    void leaving(void Function() action) {
      close();
      if (!online) {
        actions.offline();
        return;
      }
      action();
    }

    return ListView(
      controller: controller,
      padding: const EdgeInsetsDirectional.fromSTEB(
        SpaceTokens.s5,
        SpaceTokens.s5,
        SpaceTokens.s5,
        SpaceTokens.s8,
      ),
      children: [
        Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: SpaceTokens.s4,
          children: [
            Jar(remaining: wireOf(e.remaining), amount: e.amountWire, size: JarSize.sm),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                spacing: SpaceTokens.s1,
                children: [
                  Semantics(header: true, child: Text(e.name, style: text.headlineMedium)),
                  Text(
                    over
                        ? l.budget_card_overBy(
                            context.money(Money(e.remaining.amount.abs(), e.currency)),
                          )
                        : '${context.money(e.remaining)} ${l.envelopes_left}',
                    style: text.titleLarge?.copyWith(
                      color: over ? c.negative : null,
                      fontFeatures: const [FontFeature.tabularFigures()],
                    ),
                  ),
                  Text(
                    l.budget_card_spentOf(context.money(e.spent), context.money(e.amount)),
                    style: text.bodySmall?.copyWith(color: c.ink2),
                  ),
                  if (repeats != null)
                    Text(repeats, style: text.bodySmall?.copyWith(color: c.ink2)),
                ],
              ),
            ),
            IconButton(
              tooltip: l.common_close,
              onPressed: close,
              icon: BoIcon(BoIcons.x, size: TypeScaleTokens.heading, color: c.ink2),
            ),
          ],
        ),
        if (canWrite) ...[
          const SizedBox(height: SpaceTokens.s4),
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s2,
            children: [
              FilledButton.icon(
                // Offline it stays tappable and says why; nothing is queued.
                onPressed: () => staying(() => actions.logSpend(e)),
                style: online
                    ? null
                    : FilledButton.styleFrom(backgroundColor: c.surface, foregroundColor: c.muted),
                icon: const Icon(Icons.add),
                label: Text(l.envelopes_logSpend),
              ),
              OutlinedButton(
                onPressed: () => leaving(() => actions.edit(e)),
                child: Text(l.common_edit),
              ),
              if (actions.repeatsOn(e))
                OutlinedButton(
                  onPressed: () => leaving(() => actions.stopRepeating(e)),
                  child: Text(l.envelopes_stopRepeating),
                ),
              OutlinedButton(
                onPressed: () => leaving(() => actions.archive(e)),
                child: Text(l.envelopes_archive),
              ),
              TextButton(
                onPressed: () => leaving(() => actions.delete(e)),
                style: TextButton.styleFrom(foregroundColor: c.negative),
                child: Text(l.common_delete),
              ),
            ],
          ),
        ],
        const SizedBox(height: SpaceTokens.s4),
        // Nothing logged, nothing to read: the count says so already.
        if (e.entryCount == 0)
          Text(l.envelopes_logEmpty, style: text.bodySmall?.copyWith(color: c.muted))
        else
          SnapshotView<List<EnvelopeEntry>>(
            snapshot: ref.watch(envelopeLogProvider(e.id)),
            onRetry: () => ref.read(envelopeLogProvider(e.id).notifier).refresh(),
            builder: (context, entries, stale) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                ?stale,
                if (entries.isEmpty)
                  Text(l.envelopes_logEmpty, style: text.bodySmall?.copyWith(color: c.muted)),
                for (final entry in entries)
                  _EntryRow(
                    entry: entry,
                    onTap: canWrite ? (entry) => staying(() => actions.entry(e, entry)) : null,
                    beforeOpening: close,
                  ),
              ],
            ),
          ),
      ],
    );
  }
}

class _EntryRow extends StatelessWidget {
  const _EntryRow({required this.entry, required this.onTap, required this.beforeOpening});

  final EnvelopeEntry entry;
  final void Function(EnvelopeEntry entry)? onTap;
  final VoidCallback beforeOpening;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final date = context.date(entry.date);
    final source = context.message(entry.sourceKey);
    final amount = context.money(entry.amount);
    final payee = entry.payeeName;
    final note = entry.note;
    final tap = onTap;
    final row = InkWell(
      onTap: tap == null ? null : () => tap(entry),
      borderRadius: BorderRadius.circular(RadiusTokens.sm),
      child: Semantics(
        button: tap != null,
        label: [amount, date, ?payee, source, ?note].join(', '),
        excludeSemantics: true,
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: SizeTokens.touchLg),
          child: Container(
            decoration: BoxDecoration(
              border: Border(top: BorderSide(color: c.divider)),
            ),
            padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Wrap(
                        spacing: SpaceTokens.s2,
                        crossAxisAlignment: WrapCrossAlignment.center,
                        children: [
                          Text(payee == null ? date : '$date · $payee', style: text.bodyMedium),
                          // Said on every row: a figure typed and one taken from a transaction are
                          // different kinds of claim.
                          _Badge(source),
                        ],
                      ),
                      if (note != null) Text(note, style: text.bodySmall?.copyWith(color: c.muted)),
                    ],
                  ),
                ),
                const SizedBox(width: SpaceTokens.s2),
                Text(
                  amount,
                  textDirection: context.amountDirection,
                  style: text.titleMedium?.copyWith(
                    fontFeatures: const [FontFeature.tabularFigures()],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
    final transactionId = entry.transactionId;
    final account = entry.paidFromAccountName;
    if (transactionId == null || account == null) return row;
    // Its own control beneath the row, not inside it: the row opens the entry's actions.
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        row,
        PaidFromLink(account: account, transactionId: transactionId, beforeOpening: beforeOpening),
      ],
    );
  }
}

class _Badge extends StatelessWidget {
  const _Badge(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s1),
    decoration: BoxDecoration(
      border: Border.all(color: context.colors.divider),
      borderRadius: BorderRadius.circular(RadiusTokens.sm),
    ),
    child: Text(text, style: Theme.of(context).textTheme.labelMedium),
  );
}
