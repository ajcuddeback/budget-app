import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/config/environment.dart' show clockProvider;
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/bank/presentation/bank_check_text.dart' show syncedFromText;
import 'package:nightjar/features/categories/data/categories.dart';
import 'package:nightjar/features/envelopes/data/envelopes.dart';
import 'package:nightjar/features/envelopes/domain/envelope.dart';
import 'package:nightjar/features/transactions/data/plan_link_repository.dart';
import 'package:nightjar/features/transactions/data/transactions_repository.dart';
import 'package:nightjar/features/transactions/domain/payee_history.dart';
import 'package:nightjar/features/transactions/domain/plan_link.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/features/transactions/presentation/ledger_row.dart';
import 'package:nightjar/l10n/gen/app_localizations.dart';
import 'package:nightjar/shared/widgets/bo_icon.dart';
import 'package:nightjar/shared/widgets/payee_avatar.dart';
import 'package:nightjar/shared/widgets/sheet.dart';
import 'package:nightjar/shared/widgets/status.dart' show OfflineNote;

/// What the person asked the detail sheet for. The screen does it, through the same endpoints the
/// row's actions used before.
enum RowAction {
  categorise,
  moveInvestment,
  unfileInvestment,
  putInEnvelope,
  linkToPlan,
  edit,
  markCleared,
  pair,
  delete,
  editTransfer,
  split,
  deleteTransfer,
  editNote,

  /// One of *What was it?*'s payee chips: file the row under [DetailChoice.categoryId].
  fileUnder,
}

/// What the sheet was asked for, and the category of a payee chip.
@immutable
final class DetailChoice {
  const DetailChoice(this.action, {this.categoryId});

  final RowAction action;

  /// Set for [RowAction.fileUnder] only.
  final String? categoryId;
}

/// Opens the detail sheet on [row]: the web's detail panel, as a sheet (transactions.md, *Redesign
/// (A)*). A `VIEWER` ([canWrite] false) sees the facts and no control.
Future<DetailChoice?> showTransactionDetail(
  BuildContext context, {
  required Transaction row,
  required Transaction? partner,
  required Account? account,
  required bool canWrite,
  required bool online,
  required String baseCurrency,
  required bool planLinks,
  CalendarDate? waitingAskFrom,
}) => showBoSheet<DetailChoice>(
  // Over the bottom navigation, as every sheet from the ledger is.
  Navigator.of(context, rootNavigator: true).context,
  label: row.payeeName ?? row.accountName,
  initialHeight: 0.7,
  builder: (context, scroll) => TransactionDetailSheet(
    row: row,
    partner: partner,
    account: account,
    canWrite: canWrite,
    online: online,
    baseCurrency: baseCurrency,
    planLinks: planLinks,
    waitingAskFrom: waitingAskFrom,
    scroll: scroll,
  ),
);

class TransactionDetailSheet extends ConsumerStatefulWidget {
  const TransactionDetailSheet({
    required this.row,
    required this.partner,
    required this.account,
    required this.canWrite,
    required this.online,
    required this.baseCurrency,
    required this.planLinks,
    this.waitingAskFrom,
    this.scroll,
    super.key,
  });

  final Transaction row;

  /// The other leg, when the timeline drew a transfer as one row.
  final Transaction? partner;
  final Account? account;
  final bool canWrite;
  final bool online;
  final String baseCurrency;

  /// The server has `GET /api/transactions/{id}/plan-candidates`.
  final bool planLinks;

  /// The row is a card payment waiting for the bank account's side (`GET /api/bank-pairs`
  /// `waiting`): the day Nightjar Budget asks about it if nothing matches. Null otherwise.
  final CalendarDate? waitingAskFrom;
  final ScrollController? scroll;

  @override
  ConsumerState<TransactionDetailSheet> createState() => _TransactionDetailSheetState();
}

class _TransactionDetailSheetState extends ConsumerState<TransactionDetailSheet> {
  Future<PlanCandidates?>? _candidates;

  Transaction get _row => widget.row;
  bool get _ordinary => !_row.transfer && !_row.balanceCorrection;
  bool get _matchOffered =>
      _ordinary && widget.planLinks && _row.canLinkToPlan(widget.baseCurrency);

  @override
  void initState() {
    super.initState();
    if (widget.canWrite && _matchOffered && !_row.linkedToPlan) {
      _candidates = ref
          .read(planLinkApiProvider)
          .candidates(_row.id)
          .then<PlanCandidates?>((found) => found, onError: (Object _) => null);
    }
  }

  void _pick(RowAction action) => Navigator.of(context).pop(DetailChoice(action));

  bool get _asksWhatItWas => _ordinary && !_row.isSplit && _row.investment == null;

  /// *What was it?*'s chips: the categories this payee was filed under before. A writer's only,
  /// and only for a row with a payee; read from the server's history of that payee, never
  /// guessed from the rows on screen. A failed read offers **Other…** alone.
  List<Transaction> _payeeChips() {
    final payeeId = _row.payeeId;
    if (!widget.canWrite || payeeId == null || !_asksWhatItWas) return const [];
    final history = ref
        .watch(ledgerProvider(LedgerQuery(payeeId: payeeId, size: payeeHistorySize)))
        .data
        ?.content;
    if (history == null) return const [];
    // Only a live category the picker offers, and none until the list has loaded.
    final categories = ref.watch(categoriesProvider).data;
    if (categories == null) return const [];
    final pickable = {
      for (final c in categories)
        if (!c.archived) c.id,
    };
    return payeeCategories(_row, history, pickable: pickable);
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final row = _row;
    final partner = widget.partner;
    final write = widget.canWrite;
    final online = widget.online;

    final title = row.transfer && partner != null
        ? l.transactions_movedTo((row.outgoing ? partner : row).accountName)
        : rowTitle(context, row);
    final amount = context.money(partner == null ? row.amount : row.amount.abs());
    final lastFour = widget.account?.lastFour;
    final where =
        '${row.date.dayHeading(context.localeName)} · '
        '${lastFour == null ? row.accountName : '${row.accountName} •$lastFour'}';

    Widget action(String label, RowAction value, {bool danger = false}) => TextButton(
      style: danger ? TextButton.styleFrom(foregroundColor: c.negative) : null,
      onPressed: online ? () => _pick(value) : null,
      child: Text(label),
    );

    final pending = row.status == TransactionStatus.pending;
    final synced = row.synced;
    final transferId = row.actionableTransferId;
    final box = <Widget>[
      if (row.transfer) ...[
        Text(l.transactions_panel_transferBox),
        if (write)
          if (transferId == null)
            Text(l.transactions_transferPairOnly, style: text.bodySmall)
          else
            Wrap(
              spacing: SpaceTokens.s2,
              children: [
                action(l.common_edit, RowAction.editTransfer),
                action(l.transactions_split, RowAction.split),
                action(l.common_delete, RowAction.deleteTransfer, danger: true),
              ],
            ),
      ] else if (row.balanceCorrection) ...[
        Text(l.transactions_balanceCorrectionHint),
        // Fixed by the server (`409 balance-correction-fixed`): a note, or take it back.
        if (write)
          Wrap(
            spacing: SpaceTokens.s2,
            children: [
              action(l.common_edit, RowAction.editNote),
              action(l.common_delete, RowAction.delete, danger: true),
            ],
          ),
      ] else if (synced) ...[
        Text(syncedFromText(context, widget.account?.bank, ref.watch(clockProvider)())),
        if (pending) Text(l.transactions_panel_stillPending),
        if (widget.waitingAskFrom case final CalendarDate day)
          Text(
            '${l.transactions_panel_waitingHow} ${l.transactions_panel_waitingAsk(context.date(day))}',
          ),
      ] else ...[
        Text(l.transactions_panel_byHand),
        if (pending) ...[
          Text(l.transactions_status_PENDING),
          if (write)
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: Semantics(
                button: true,
                label: l.transactions_markClearedFor(rowTitle(context, row)),
                excludeSemantics: true,
                child: TextButton.icon(
                  onPressed: online ? () => _pick(RowAction.markCleared) : null,
                  icon: const Icon(Icons.check, size: 18),
                  label: Text(l.transactions_markCleared),
                ),
              ),
            ),
        ],
      ],
      // Edit and Delete in plain sight, as on a transfer; Delete confirms first.
      if (_ordinary && write)
        Wrap(
          spacing: SpaceTokens.s2,
          children: [
            action(l.common_edit, RowAction.edit),
            action(l.common_delete, RowAction.delete, danger: true),
          ],
        ),
    ];

    return SafeArea(
      child: ListView(
        controller: widget.scroll,
        padding: const EdgeInsetsDirectional.fromSTEB(
          SpaceTokens.s5,
          0,
          SpaceTokens.s5,
          SpaceTokens.s5,
        ),
        children: [
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: PayeeAvatar(
              name: title,
              size: AvatarSize.lg,
              category: row.categoryName,
              parentCategory: row.categoryParentName,
              icon: row.transfer
                  ? BoIcons.repeat
                  : row.balanceCorrection
                  ? BoIcons.pencil
                  : null,
              source: row.transfer || row.balanceCorrection
                  ? null
                  : row.synced
                  ? AvatarSource.bank
                  : AvatarSource.hand,
            ),
          ),
          const SizedBox(height: SpaceTokens.s2),
          Semantics(header: true, child: Text(title, style: text.headlineSmall)),
          Text(amount, textDirection: context.amountDirection, style: text.headlineMedium),
          Text(where, style: text.bodySmall?.copyWith(color: c.ink3)),
          const SizedBox(height: SpaceTokens.s4),
          DecoratedBox(
            decoration: BoxDecoration(
              color: row.transfer || row.balanceCorrection
                  ? c.surfaceSunk
                  : synced
                  ? c.bankSoft
                  : c.byHandSoft,
              borderRadius: BorderRadius.circular(RadiusTokens.md),
            ),
            child: Padding(
              padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
              child: DefaultTextStyle.merge(
                style: TextStyle(color: synced && !row.transfer ? c.bank : c.byHand),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  spacing: SpaceTokens.s1,
                  children: box,
                ),
              ),
            ),
          ),
          if (_ordinary) ...[
            const SizedBox(height: SpaceTokens.s4),
            _Rows(
              children: [
                if (_asksWhatItWas)
                  Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      _PanelRow(
                        label: l.transactions_panel_whatWasIt,
                        value: categoryText(l, row) ?? l.transactions_needsCategory,
                        action: l.transactions_panel_other,
                        onTap: write && online ? () => _pick(RowAction.categorise) : null,
                      ),
                      if (_payeeChips() case final chips when chips.isNotEmpty)
                        Padding(
                          padding: const EdgeInsetsDirectional.fromSTEB(
                            SpaceTokens.s4,
                            0,
                            SpaceTokens.s4,
                            SpaceTokens.s3,
                          ),
                          child: Wrap(
                            spacing: SpaceTokens.s2,
                            runSpacing: SpaceTokens.s2,
                            children: [
                              for (final before in chips)
                                ActionChip(
                                  avatar: const BoIcon(BoIcons.tag, size: SizeTokens.chipIcon),
                                  label: Text(_chipName(l, before)),
                                  onPressed: online
                                      ? () => Navigator.of(context).pop(
                                          DetailChoice(
                                            RowAction.fileUnder,
                                            categoryId: before.categoryId,
                                          ),
                                        )
                                      : null,
                                ),
                            ],
                          ),
                        ),
                    ],
                  ),
                if (write && row.canMoveToInvestment)
                  _PanelRow(
                    label: row.outgoing ? l.moves_field_movedTo : l.moves_field_cameFrom,
                    value: l.transactions_panel_optional,
                    onTap: online ? () => _pick(RowAction.moveInvestment) : null,
                  ),
                if (row.investment case final InvestmentChip moved)
                  _PanelRow(
                    label: moved.contribution
                        ? l.moves_row_movedTo(moved.name)
                        : l.moves_row_cameFrom(moved.name),
                    // "Not an investment move" is the way out, so it is said only where it is
                    // offered: a row Add money wrote is undone from the investment.
                    value: moved.recordedTransaction
                        ? l.moves_field_recorded
                        : write
                        ? l.moves_notAMove
                        : moved.contribution
                        ? l.moves_field_movedTo
                        : l.moves_field_cameFrom,
                    onTap: write && online && !moved.recordedTransaction
                        ? () => _pick(RowAction.unfileInvestment)
                        : null,
                  ),
                if (row.envelope != null || row.canPutInEnvelope(widget.baseCurrency))
                  _PanelRow(
                    label: l.transactions_panel_putInEnvelope,
                    value: _envelopeLine(context),
                    onTap: write && online && row.envelope == null
                        ? () => _pick(RowAction.putInEnvelope)
                        : null,
                  ),
                if (_matchOffered)
                  FutureBuilder<PlanCandidates?>(
                    future: _candidates,
                    builder: (context, found) => _PanelRow(
                      // Money in is matched to a paycheck, never "a bill or debt" (0.10.2).
                      label: row.outgoing
                          ? l.transactions_panel_match
                          : l.transactions_panel_matchIncome,
                      value: _matchLine(context, found.data),
                      onTap: write && online ? () => _pick(RowAction.linkToPlan) : null,
                    ),
                  ),
                _PanelRow(
                  label: l.transactions_panel_extras,
                  value: _extrasLine(context),
                  onTap: write && online ? () => _pick(RowAction.edit) : null,
                ),
              ],
            ),
            // A split row is never half of a transfer (rule 15).
            if (write && !row.isSplit)
              Align(
                alignment: AlignmentDirectional.centerStart,
                child: action(l.transactions_pair, RowAction.pair),
              ),
          ],
          if (write && !online) const OfflineNote(),
        ],
      ),
    );
  }

  /// A chip's words: the category as the list names it now (renamed since, it says the new
  /// name), else as the history row named it.
  String _chipName(AppLocalizations l, Transaction before) {
    for (final c in ref.watch(categoriesProvider).data ?? const <Category>[]) {
      if (c.id != before.categoryId) continue;
      final parent = c.parentName;
      return parent == null ? c.name : l.transactions_categoryTrail(parent, c.name);
    }
    return categoryText(l, before) ?? '';
  }

  String _envelopeLine(BuildContext context) {
    final l = context.l10n;
    final row = _row;
    if (row.envelope case final EnvelopeChip envelope) {
      return l.transactions_chip_envelope(envelope.name);
    }
    final period = row.date.iso.substring(0, 7);
    final envelopes = ref.watch(envelopesProvider(period)).data?.envelopes ?? const <Envelope>[];
    for (final envelope in envelopes) {
      if (envelope.categoryId != null && envelope.categoryId == row.categoryId) {
        return l.transactions_panel_envelopeLeft(envelope.name, context.money(envelope.remaining));
      }
    }
    return l.transactions_panel_chooseEnvelope;
  }

  String _matchLine(BuildContext context, PlanCandidates? found) {
    final l = context.l10n;
    final row = _row;
    if (row.bill case final BillChip bill) return l.transactions_chip_paidBill(bill.name);
    if (row.income case final IncomeChip paycheck) {
      return l.transactions_chip_received(paycheck.name);
    }
    if (row.debtPayment case final DebtChip debt) return l.transactions_chip_paidDebt(debt.name);
    if (row.outgoing) {
      for (final bill in found?.bills ?? const <BillCandidate>[]) {
        if (bill.suggested) {
          return l.transactions_panel_looksLike(
            bill.billName,
            bill.dueDate.dayHeading(context.localeName),
          );
        }
      }
      return l.transactions_panel_nothingDue;
    }
    // Money in (0.10.2): one short line, the suggestion else the nearest paycheck listed, else one
    // already received this deposit could stand in for. Before, a listed paycheck the server did
    // not suggest read "Nothing due near this date", and the owner stopped there.
    final income = found?.income ?? const <IncomeCandidate>[];
    final paycheck = income.where((one) => one.suggested).firstOrNull ?? income.firstOrNull;
    if (paycheck != null) {
      return l.transactions_panel_maybePaycheck(
        paycheck.incomeSourceName,
        paycheck.payDate.short(context.localeName),
      );
    }
    final received = found?.received.firstOrNull;
    if (received != null) {
      return l.transactions_panel_maybePaycheckReceived(
        received.incomeSourceName,
        received.payDate.short(context.localeName),
      );
    }
    return l.transactions_panel_nothingExpected;
  }

  String _extrasLine(BuildContext context) {
    final l = context.l10n;
    final row = _row;
    final said = [
      if (row.splits.isNotEmpty) l.transactions_panel_parts('${row.splits.length}'),
      if (row.tags.length == 1) l.transactions_panel_tagsOne,
      if (row.tags.length > 1) l.transactions_panel_tags('${row.tags.length}'),
      ?row.note,
    ];
    return said.isEmpty ? l.transactions_panel_optional : said.join(' · ');
  }
}

class _Rows extends StatelessWidget {
  const _Rows({required this.children});

  final List<Widget> children;

  @override
  Widget build(BuildContext context) => Material(
    color: context.colors.surfaceSunk,
    borderRadius: BorderRadius.circular(RadiusTokens.md),
    clipBehavior: Clip.antiAlias,
    child: Column(
      children: [
        for (var i = 0; i < children.length; i++) ...[
          if (i > 0) Divider(height: 1, color: context.colors.line),
          children[i],
        ],
      ],
    ),
  );
}

/// One row of the sheet: what it is, what is true now, and (for a writer) where a tap goes.
class _PanelRow extends StatelessWidget {
  const _PanelRow({required this.label, required this.value, this.action, this.onTap});

  final String label;
  final String value;
  final String? action;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final content = ConstrainedBox(
      constraints: const BoxConstraints(minHeight: SizeTokens.touchLg),
      child: Padding(
        padding: const EdgeInsetsDirectional.symmetric(
          horizontal: SpaceTokens.s4,
          vertical: SpaceTokens.s3,
        ),
        child: Row(
          children: [
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(label, style: text.titleSmall),
                  Text(value, style: text.bodySmall?.copyWith(color: c.ink3)),
                ],
              ),
            ),
            if (onTap != null && action != null)
              Text(action!, style: text.labelLarge?.copyWith(color: c.brand))
            else if (onTap != null)
              Icon(Icons.chevron_right, color: c.brand),
          ],
        ),
      ),
    );
    if (onTap == null) return Semantics(container: true, child: content);
    return Semantics(
      button: true,
      label: '$label, $value',
      excludeSemantics: true,
      child: InkWell(onTap: onTap, child: content),
    );
  }
}
