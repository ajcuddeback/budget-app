import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/help_toggle.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/last_account.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/presentation/account_choice.dart';
import 'package:budget_owl/features/advice/data/advice_repository.dart';
import 'package:budget_owl/features/advice/presentation/advice_views.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/presentation/bank_row_offer.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/requests.dart';
import 'package:budget_owl/features/bills/presentation/bill_history_sheet.dart';
import 'package:budget_owl/features/bills/presentation/bill_sheet.dart';
import 'package:budget_owl/features/bills/presentation/bill_suggestions_card.dart';
import 'package:budget_owl/features/bills/presentation/committed_parts.dart';
import 'package:budget_owl/features/bills/presentation/income_label.dart';
import 'package:budget_owl/features/bills/presentation/income_sheet.dart';
import 'package:budget_owl/features/bills/presentation/mark_paid_sheet.dart';
import 'package:budget_owl/features/bills/presentation/paycheck_sheet.dart';
import 'package:budget_owl/features/bills/presentation/record_payment_sheet.dart';
import 'package:budget_owl/features/bills/presentation/schedule_fields.dart';
import 'package:budget_owl/features/bills/presentation/use_transaction_sheet.dart';
import 'package:budget_owl/features/categories/data/categories.dart';
import 'package:budget_owl/features/debt/domain/planned_extra.dart';
import 'package:budget_owl/features/debt/presentation/planned_extra_actions.dart';
import 'package:budget_owl/features/debt/presentation/planned_extra_sheet.dart';
import 'package:budget_owl/features/transactions/data/plan_link_repository.dart'
    show planLinkApiProvider, planLinkSupportProvider;
import 'package:budget_owl/features/transactions/presentation/ledger_focus.dart';
import 'package:budget_owl/features/transactions/presentation/transactions_screen.dart'
    show canWriteNowFrom;
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/snapshots.dart';
import 'package:budget_owl/shared/widgets/grouped_row.dart' show ActionsHeading, WordsBesideFigure;
import 'package:budget_owl/shared/widgets/pay_link.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' as intl show Bidi, NumberFormat;
import 'package:material_ui/material_ui.dart';

/// Bills & income — the predictable half of a household's money (bills-and-income.md).
///
/// Blocks in the web's order under a month picker every block follows: **what's left**, income,
/// bills, owed and envelopes. The rules that are the feature's, not UI taste:
///
/// - **The page leads with what's left, from the summary**, never added up here, so the headline
///   cannot disagree with the blocks. It is rendered negative when negative, never clamped.
/// - **Bills count whether or not they are paid**, and the card says so.
/// - **A bill has 0..n occurrences this month**, each its own row addressed by its due date. **Mark
///   paid is the only control in the open**, on a `DUE` row; the corrections are behind *Correct
///   this*. *Forget* is offered only on a recorded occurrence, with a confirmation.
/// - **Mark paid records the payment in the bill's own Paid from account, else the one this person
///   last paid a bill from** (money-flow step 1), and a paid row says "Paid from …", which opens
///   the transaction. A bill whose own account is archived opens the payment sheet instead.
/// - **Owed is a balance, not part of the subtraction**; the fourth term is the minimums not
///   already a bill row.
/// - **A `VIEWER` sees every figure and no write control.**
/// - **Offline, nothing is sent**: a write control explains instead (mobile-app.md decision 3).
class BillsScreen extends ConsumerStatefulWidget {
  const BillsScreen({super.key});

  @override
  ConsumerState<BillsScreen> createState() => _BillsScreenState();
}

/// The three reads the page is made of.
typedef _Month = ({BillsPage bills, IncomeList income, PeriodSummary summary});

class _BillsScreenState extends ConsumerState<BillsScreen> {
  late YearMonth _period = currentPeriod(ref.read(clockProvider)());
  String? _notice;
  AppError? _actionError;
  String? _actionSubject;

  /// The row a request is in flight for, so only its own controls go quiet.
  String? _busy;

  /// "Show bills paid from": `''` for every bill.
  String _accountFilter = '';

  BillsQuery get _query => BillsQuery(_period);

  void _shift(int step) => setState(() {
    _period = _period.shift(step);
    _notice = null;
    _actionError = null;
  });

  void _said(String? notice) {
    if (notice != null && mounted) {
      setState(() {
        _notice = notice;
        _actionError = null;
      });
    }
  }

  /// The offline refusal, before anything is sent: the control stays readable and explains.
  bool _offline() {
    if (canWriteNowFrom(ref)) return false;
    setState(() {
      _actionError = const AppError.offline();
      _actionSubject = null;
      _notice = null;
    });
    return true;
  }

  /// One row-level write, its failure kept beside the bill it was about. A refused write never
  /// empties the screen: the page re-reads on success, and a `409` re-reads too.
  Future<void> _run(String id, String subject, Future<void> Function() write, String said) async {
    if (_offline()) return;
    setState(() {
      _busy = id;
      _actionError = null;
      _actionSubject = null;
      _notice = null;
    });
    try {
      await write();
      _said(said);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) {
        setState(() {
          _actionError = error;
          _actionSubject = subject;
        });
      }
    } finally {
      if (mounted) setState(() => _busy = null);
    }
  }

  Future<void> _openSheet(Widget sheet) async {
    if (_offline()) return;
    setState(() {
      _notice = null;
      _actionError = null;
    });
    _said(await openSheet(context, sheet));
  }

  /// *Add a planned extra debt payment* for the month on screen: a debt or *Let the plan decide*, and
  /// an amount (#68, ADR-0057). The month is the one shown, so it is stated and not chosen.
  Future<void> _addPlannedExtra(PeriodSummary summary) async {
    if (_offline()) return;
    setState(() => _notice = null);
    _said(
      await openSheet(
        context,
        PlannedExtraSheet(
          month: _period.wire,
          monthLocked: true,
          pickDebt: true,
          currency: summary.currency,
        ),
      ),
    );
  }

  /// *Edit* on a planned extra row of the Budget (#124). The row carries only its id, debt and
  /// amounts, so the whole row is read first (the existing list call) for the sheet's note, paid
  /// part and version. A row somebody else deleted meanwhile just goes from the page.
  Future<void> _editPlannedExtra(BreakdownPlannedExtra extra) async {
    if (_offline()) return;
    setState(() {
      _notice = null;
      _actionError = null;
      _actionSubject = null;
    });
    final PlannedExtra? row;
    try {
      row = await readPlannedExtra(ref, _period.wire, extra.id);
    } on AppError catch (error) {
      if (mounted) setState(() => _actionError = error);
      return;
    }
    if (row == null || !mounted) return;
    _said(await editPlannedExtraSheet(context, ref, row));
  }

  /// *Delete* on a planned extra row of the Budget, a past month's too: asks first, and says the
  /// server's refusal as the debt page does.
  Future<void> _deletePlannedExtra(BreakdownPlannedExtra extra) async {
    if (_offline()) return;
    setState(() {
      _notice = null;
      _actionError = null;
      _actionSubject = null;
    });
    final PlannedExtra? row;
    try {
      row = await readPlannedExtra(ref, _period.wire, extra.id);
    } on AppError catch (error) {
      if (mounted) setState(() => _actionError = error);
      return;
    }
    if (row == null || !mounted) return;
    final outcome = await confirmDeletePlannedExtra(context, ref, row);
    if (!mounted) return;
    if (outcome.error != null) setState(() => _actionError = outcome.error);
    _said(outcome.said);
  }

  /// A `VIEWER`'s read-only *Amount history*. Not through [_openSheet]: it writes nothing, so it
  /// opens offline too, from the cached copy.
  Future<void> _openHistory(Bill bill) async {
    await openSheet(context, BillHistorySheet(bill: bill));
  }

  /// *Mark paid* records the payment (#115). One tap only when the bill **names its own** account
  /// to pay from (open, in the bill's currency). Otherwise it opens "How was it paid?" with the
  /// account this person last paid a bill from pre-selected, so one more tap confirms: money is
  /// never recorded silently into an account the bill does not name.
  ///
  /// Before the one tap records anything it asks whether the payment is **already recorded**: a
  /// transaction the server suggests, or a row the bank brought in (rule 30), opens the sheet with
  /// it offered instead.
  Future<void> _markPaid(Bill bill, BillOccurrence occurrence) async {
    final own = bill.paidFromAccountId;
    final payable = payableAccounts(
      ref.read(accountsProvider).data ?? const <Account>[],
      bill.currency,
    );
    // A bill that pays a debt asks first (#127): the one-tap has nowhere to show the box, and a
    // debt a card pays is paid with Pay a card, which the sheet offers (#176, G3).
    if (bill.debtId != null ||
        own == null ||
        own.isEmpty ||
        bill.paidFromAccountArchived ||
        !payable.any((a) => a.id == own)) {
      await _openSheet(MarkPaidSheet(bill: bill, occurrence: occurrence));
      return;
    }
    // The row is busy while it asks, so a second tap does nothing.
    if (_busy != null || _offline()) return;
    setState(() => _busy = _rowId(occurrence));
    final (recorded, inFromBank) = await (
      ref.read(planLinkApiProvider).tryBillTransactions(bill.id, occurrence.dueDate),
      _bankHasRow(payable.firstWhere((a) => a.id == own), occurrence),
    ).wait;
    if (!mounted) return;
    setState(() => _busy = null);
    if (recorded?.suggested != null || inFromBank) {
      await _openSheet(
        MarkPaidSheet(
          bill: bill,
          occurrence: occurrence,
          candidates: recorded,
          candidatesRead: true,
        ),
      );
      return;
    }
    await _run(
      _rowId(occurrence),
      bill.name,
      () => ref
          .read(billsWriterProvider)
          .markPaid(bill.id, occurrence.dueDate, paidFromAccountId: own),
      context.l10n.bills_markedPaid,
    );
  }

  /// Whether a synced row could be this payment. No bank connection, or no answer (an older
  /// server), is no.
  Future<bool> _bankHasRow(Account account, BillOccurrence occurrence) async {
    final legs = bankLegs([
      bankLeg(
        account,
        out: true,
        amount: trimAmount(occurrence.expectedAmount),
        date: CalendarDate.of(ref.read(clockProvider)()),
      ),
    ]);
    if (legs.isEmpty) return false;
    // The one tap waits to hear whether there is a bank at all before it records anything.
    if (!legs.any((leg) => leg.linked)) {
      if (ref.read(bankConnectionsProvider).data == null) {
        await ref.read(bankConnectionsProvider.notifier).refresh();
        if (!mounted) return false;
      }
      if (hasBankConnection(ref.read(bankConnectionsProvider)) != true) return false;
    }
    try {
      final found = await ref.read(bankWriterProvider).candidates(legs);
      return found.any((rows) => rows.isNotEmpty);
    } on AppError {
      return false;
    }
  }

  /// "Paid, no transaction" → *Link a transaction*: the same picker, through the hand attach, which
  /// fills the paid occurrence in (#115).
  Future<void> _linkTransaction(Bill bill, BillOccurrence occurrence) =>
      _openSheet(UseTransactionSheet(bill: bill, occurrence: occurrence));

  Future<void> _refresh() => Future.wait([
    ref.read(billsProvider(_query).notifier).refresh(),
    ref.read(incomeProvider(_period).notifier).refresh(),
    ref.read(periodSummaryProvider(_period).notifier).refresh(),
    ref.read(adviceProvider(_period).notifier).refresh(),
  ]);

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final bills = ref.watch(billsProvider(_query));
    final income = ref.watch(incomeProvider(_period));
    final summary = ref.watch(periodSummaryProvider(_period));
    final categories = ref.watch(categoriesProvider).data ?? const <Category>[];
    final accounts = ref.watch(accountsProvider).data ?? const <Account>[];
    // Read now, so the Mark paid sheet opens on the remembered account already loaded.
    ref
      ..watch(lastAccountProvider)
      // Read now, so the one tap knows whether to ask the bank first (rule 30).
      ..watch(bankConnectionsProvider)
      // Read now, so a sheet that offers One time already knows whether the server has it (#104).
      ..watch(oneTimeOfferedProvider);
    final month = combineSnapshots<_Month>([
      bills,
      income,
      summary,
    ], () => (bills: bills.data!, income: income.data!, summary: summary.data!));
    final error = _actionError;

    return Screen(
      title: l.bills_title,
      onRefresh: _refresh,
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.bills_lede),
          _PeriodBar(period: _period, onShift: _shift),
          if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
          if (error != null)
            Gutter(
              child: NoticeBanner(
                icon: Icons.error_outline,
                text: _subjected(
                  _actionSubject,
                  writeErrorText(context, ref.watch(reachabilityProvider), error),
                ),
              ),
            ),
          SnapshotView<_Month>(
            snapshot: month,
            onRetry: _refresh,
            builder: (context, data, stale) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (stale != null) Gutter(child: stale),
                _LeftCard(
                  summary: data.summary,
                  // #68: this month or a later one, members only, and only from a server that sends
                  // the planned extras (a release behind sends none, and there is nothing to add to).
                  onAddExtra:
                      canWrite &&
                          data.summary.breakdown?.debtPayments.plannedExtras != null &&
                          _period.compareTo(currentPeriod(ref.read(clockProvider)())) >= 0
                      ? () => _addPlannedExtra(data.summary)
                      : null,
                  canWrite: canWrite,
                  pastMonth: _period.compareTo(currentPeriod(ref.read(clockProvider)())) < 0,
                  laterMonth: _period.compareTo(currentPeriod(ref.read(clockProvider)())) > 0,
                  onEditExtra: _editPlannedExtra,
                  onDeleteExtra: _deletePlannedExtra,
                ),
                // #30, #31: where the shortfall came from, by account, and the tips.
                MonthAdvice(period: _period, canWrite: canWrite, dismissible: true),
                _IncomeCard(
                  income: data.income,
                  canWrite: canWrite,
                  busy: _busy,
                  onAdd: () =>
                      _openSheet(IncomeSheet(accounts: accounts, currency: data.summary.currency)),
                  onActions: (source) => _incomeActions(source, accounts, data.summary.currency),
                  onReceive: (source, paycheck) => _openSheet(
                    ReceivePaycheckSheet(
                      accountId: source.accountId,
                      name: incomeLabel(context, source),
                      currency: source.currency,
                      paycheck: paycheck,
                      accountName: source.accountName,
                    ),
                  ),
                  onUndo: (source, paycheck) => _run(
                    _paycheckId(paycheck),
                    incomeLabel(context, source),
                    () => ref.read(billsWriterProvider).undoReceipt(source.id, paycheck.payDate),
                    l.bills_income_undone,
                  ),
                  onRestore: (source) => _run(
                    source.id,
                    incomeLabel(context, source),
                    () => ref.read(billsWriterProvider).setIncomeActive(source, active: true),
                    l.bills_income_restored,
                  ),
                ),
                // #98: steady charges with no bill, offered and never added by themselves.
                BillSuggestionsCard(
                  canWrite: canWrite,
                  bills: data.bills.listed,
                  onAdd: (suggestion) => _openSheet(
                    BillSheet(
                      categories: categories,
                      accounts: accounts,
                      currency: data.summary.currency,
                      suggestion: suggestion,
                    ),
                  ),
                ),
                _BillsCard(
                  page: data.bills,
                  canWrite: canWrite,
                  busy: _busy,
                  onAdd: () => _openSheet(
                    BillSheet(
                      categories: categories,
                      accounts: accounts,
                      currency: data.summary.currency,
                    ),
                  ),
                  onBillActions: (bill) => _billActions(bill, categories, accounts),
                  onEdit: (bill) => _openSheet(
                    BillSheet(
                      bill: bill,
                      categories: categories,
                      accounts: accounts,
                      currency: bill.currency,
                    ),
                  ),
                  onHistory: _openHistory,
                  onMarkPaid: _markPaid,
                  onCorrect: _correct,
                  onLinkTransaction: ref.watch(planLinkSupportProvider).billPicker
                      ? _linkTransaction
                      : null,
                  onMove: (bill, o) => _run(
                    _rowId(o),
                    bill.name,
                    () =>
                        ref.read(billsWriterProvider).movePayment(bill.id, o.dueDate, o.belongsOn!),
                    l.bills_moved,
                  ),
                  onRecordDebt: (bill, o) => _run(
                    _rowId(o),
                    bill.name,
                    () => ref.read(billsWriterProvider).recordDebtPayment(bill.id, o.dueDate),
                    l.bills_debtRecorded,
                  ),
                  onUnmap: (bill, mapping) => _run(
                    mapping.ruleId,
                    bill.name,
                    () => ref.read(billsWriterProvider).unmap(mapping),
                    l.checkIn_mapping_removed,
                  ),
                  onRestore: (bill) => _run(
                    bill.id,
                    bill.name,
                    () => ref.read(billsWriterProvider).setBillActive(bill, active: true),
                    l.bills_restored,
                  ),
                  onDelete: _deleteBill,
                  accountFilter: _accountFilter,
                  onFilter: (id) => setState(() => _accountFilter = id),
                ),
                _OwedCard(summary: data.summary),
                _EnvelopesCard(summary: data.summary),
              ],
            ),
          ),
        ],
      ),
    );
  }

  /// The corrections behind *Correct this*: rarer than Mark paid, and one tap away rather than
  /// competing with it on a weekly bill's five rows.
  Future<void> _correct(Bill bill, BillOccurrence occurrence) async {
    final l = context.l10n;
    final choice = await showModalBottomSheet<_Correction>(
      useRootNavigator: true,
      context: context,
      isScrollControlled: true,
      builder: (_) => _CorrectionSheet(
        bill: bill,
        occurrence: occurrence,
        pickerOffered: ref.read(planLinkSupportProvider).billPicker,
      ),
    );
    if (choice == null || !mounted) return;
    final writer = ref.read(billsWriterProvider);
    switch (choice) {
      case _Correction.markPaid:
        await _markPaid(bill, occurrence);
      case _Correction.otherAmount:
        await _openSheet(RecordPaymentSheet(bill: bill, occurrence: occurrence));
      case _Correction.paidFrom:
        await _openSheet(MarkPaidSheet(bill: bill, occurrence: occurrence));
      case _Correction.useTransaction || _Correction.linkTransaction:
        await _openSheet(UseTransactionSheet(bill: bill, occurrence: occurrence));
      case _Correction.skip:
        await _run(
          _rowId(occurrence),
          bill.name,
          () => writer.record(bill.id, occurrence.dueDate, statusBody(OccurrenceStatus.skipped)),
          l.bills_skipped,
        );
      case _Correction.markDue:
        await _run(
          _rowId(occurrence),
          bill.name,
          () => writer.record(bill.id, occurrence.dueDate, statusBody(OccurrenceStatus.due)),
          l.bills_markedDue,
        );
      case _Correction.forget:
        if (_offline()) return;
        final account = occurrence.paidFromAccountName;
        final forgets = occurrence.recordedTransaction && account != null
            ? l.bills_forgetRecordedMessage(account)
            : l.bills_forgetMessage;
        // So does a debt payment logged with it (#113).
        final debt = bill.debtName;
        final confirmed = await confirmAction(
          context,
          heading: l.bills_forgetHeading,
          // Forgetting is the absence of an assertion, not an assertion that it is due. A payment
          // that recorded its transaction takes it with it, and the person is told first.
          message: debt == null ? forgets : '$forgets ${l.bills_forgetDebtNote(debt)}',
          action: l.bills_forget,
          destructive: true,
        );
        if (confirmed) {
          await _run(
            _rowId(occurrence),
            bill.name,
            () => writer.forget(bill.id, occurrence.dueDate),
            l.bills_forgotten,
          );
        }
    }
  }

  Future<void> _billActions(Bill bill, List<Category> categories, List<Account> accounts) async {
    final l = context.l10n;
    final choice = await showModalBottomSheet<_BillAction>(
      useRootNavigator: true,
      context: context,
      isScrollControlled: true,
      builder: (_) => _BillActionsSheet(bill: bill),
    );
    if (choice == null || !mounted) return;
    switch (choice) {
      case _BillAction.edit:
        await _openSheet(
          BillSheet(
            bill: bill,
            categories: categories,
            accounts: accounts,
            currency: bill.currency,
          ),
        );
      case _BillAction.recordPayment:
        await _openSheet(RecordPaymentSheet(bill: bill));
      case _BillAction.retire:
        if (_offline()) return;
        final confirmed = await confirmAction(
          context,
          heading: l.bills_retireHeading(bill.name),
          message: l.bills_retireMessage,
          action: l.bills_retire,
        );
        if (confirmed) {
          await _run(
            bill.id,
            bill.name,
            () => ref.read(billsWriterProvider).setBillActive(bill, active: false),
            l.bills_retired,
          );
        }
      case _BillAction.delete:
        await _deleteBill(bill);
    }
  }

  Future<void> _deleteBill(Bill bill) async {
    final l = context.l10n;
    if (_offline()) return;
    final confirmed = await confirmAction(
      context,
      heading: l.bills_deleteHeading(bill.name),
      // Says what goes and what stays: the transactions are the thing somebody is afraid of.
      message: l.bills_deleteMessage,
      action: l.common_delete,
      destructive: true,
    );
    if (confirmed) {
      await _run(
        bill.id,
        bill.name,
        () => ref.read(billsWriterProvider).deleteBill(bill),
        l.bills_deleted,
      );
    }
  }

  Future<void> _incomeActions(IncomeSource source, List<Account> accounts, String currency) async {
    final l = context.l10n;
    final label = incomeLabel(context, source);
    final choice = await showModalBottomSheet<_BillAction>(
      useRootNavigator: true,
      context: context,
      isScrollControlled: true,
      builder: (_) => _IncomeActionsSheet(source: source),
    );
    if (choice == null || !mounted) return;
    final writer = ref.read(billsWriterProvider);
    switch (choice) {
      case _BillAction.edit:
        await _openSheet(IncomeSheet(source: source, accounts: accounts, currency: currency));
      case _BillAction.retire:
        // Asks for the last day it counts: its paychecks up to then keep counting (ADR-0044).
        await _openSheet(RetireIncomeSheet(source: source));
      case _BillAction.delete:
        if (_offline()) return;
        final confirmed = await confirmAction(
          context,
          heading: l.bills_income_deleteHeading(label),
          message: l.bills_income_deleteMessage,
          action: l.common_delete,
          destructive: true,
        );
        if (confirmed) {
          await _run(source.id, label, () => writer.deleteIncome(source), l.bills_income_deleted);
        }
      case _BillAction.recordPayment:
        return;
    }
  }
}

/// A paycheck is identified by its source and pay date, as an occurrence is (ADR-0044).
String _paycheckId(Paycheck paycheck) => '${paycheck.incomeSourceId}:${paycheck.payDate.iso}';

/// "Electricity — That needs a connection": which row a failure was about, as the web says it.
String _subjected(String? subject, String message) =>
    subject == null ? message : '$subject — $message';

/// An occurrence has no id: its bill and its due date are what identify it.
String _rowId(BillOccurrence o) => '${o.billId}:${o.dueDate.iso}';

/// The month picker: previous, the month by name, next. Every block follows it at once.
class _PeriodBar extends StatelessWidget {
  const _PeriodBar({required this.period, required this.onShift});

  final YearMonth period;
  final void Function(int step) onShift;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return Semantics(
      container: true,
      label: l.bills_periodLabel,
      child: Padding(
        padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s2),
        child: Row(
          children: [
            IconButton(
              tooltip: l.bills_previousMonth,
              icon: const Icon(Icons.chevron_left),
              onPressed: () => onShift(-1),
            ),
            Expanded(
              child: Semantics(
                liveRegion: true,
                header: true,
                child: Text(
                  period.long(context.localeName),
                  textAlign: TextAlign.center,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
              ),
            ),
            IconButton(
              tooltip: l.bills_nextMonth,
              icon: const Icon(Icons.chevron_right),
              onPressed: () => onShift(1),
            ),
          ],
        ),
      ),
    );
  }
}

/// 1. What's left — the one figure the page is for, what it is made of, and what it means.
class _LeftCard extends StatelessWidget {
  const _LeftCard({
    required this.summary,
    this.onAddExtra,
    this.canWrite = false,
    this.pastMonth = false,
    this.laterMonth = false,
    this.onEditExtra,
    this.onDeleteExtra,
  });

  final PeriodSummary summary;

  /// *Add a planned extra debt payment* for the month on screen; null offers nothing.
  final VoidCallback? onAddExtra;

  /// Members only: Edit and Delete on each planned extra row (#124).
  final bool canWrite;
  final bool pastMonth;

  /// The month on screen is after this one: a *Let the plan decide* row names its rung with the
  /// month (#134).
  final bool laterMonth;
  final void Function(BreakdownPlannedExtra extra)? onEditExtra;
  final void Function(BreakdownPlannedExtra extra)? onDeleteExtra;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final s = summary;
    final short = isNegativeWire(s.left);
    String money(String wire) => context.money(s.money(wire));
    return PlanCard(
      title: l.bills_leftHeading,
      children: [
        // Negative when the month does not add up, and never clamped; coloured with the accent
        // text, because the second accent reads as success.
        Wrap(
          crossAxisAlignment: WrapCrossAlignment.end,
          spacing: SpaceTokens.s2,
          children: [
            AmountText(s.money(s.left), negativeIsBad: true, style: text.headlineMedium),
            Padding(
              padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s1),
              child: Text(
                short ? l.bills_short : l.bills_left,
                style: text.bodyMedium?.copyWith(color: context.colors.muted),
              ),
            ),
          ],
        ),
        const SizedBox(height: SpaceTokens.s2),
        FigureLine(label: l.bills_termIncome, figure: AmountText(s.money(s.income))),
        if (s.committed != null && s.breakdown != null) ...[
          // ADR-0049: income less one committed figure, whose four parts open their items.
          FigureLine(label: l.bills_committed, figure: AmountText(s.money(s.committed!))),
          CommittedParts(
            summary: s,
            canWrite: canWrite,
            pastMonth: pastMonth,
            laterMonth: laterMonth,
            onEditExtra: onEditExtra,
            onDeleteExtra: onDeleteExtra,
          ),
          if (onAddExtra != null)
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: OutlinedButton(onPressed: onAddExtra, child: Text(l.plannedExtra_budget_add)),
            ),
        ] else ...[
          // A server older than 0.5.0: the terms beside the figure, so a plan counted twice is
          // visible, not hidden.
          FigureLine(label: l.bills_termBills, figure: AmountText(s.money(s.bills))),
          FigureLine(
            label: l.bills_termEnvelopes,
            figure: AmountText(s.money(s.envelopesAllocated)),
          ),
          FigureLine(
            label: l.bills_termDebtMinimums,
            figure: AmountText(s.money(s.debtMinimumsNotInBills)),
          ),
          FigureLine(label: l.bills_termGoals, figure: AmountText(s.money(s.goalsSetAside))),
        ],
        CardNote(l.bills_goalsNote),
        const SizedBox(height: SpaceTokens.s2),
        // A sentence, not a fraction: "$266.00 / $1,959.10" reads as a ratio.
        Sentence(l.bills_stillToPayOf(money(s.billsOutstanding), money(s.bills))),
        CardNote(l.bills_billsCountEitherWay),
        if (short) CardNote(s.leftIsSpentPastPlan ? l.bills_overspentNote : l.bills_shortNote),
      ],
    );
  }
}

/// 2. Income: each source, what arrives each time, the month's figure, and one row per paycheck.
class _IncomeCard extends StatelessWidget {
  const _IncomeCard({
    required this.income,
    required this.canWrite,
    required this.busy,
    required this.onAdd,
    required this.onActions,
    required this.onReceive,
    required this.onUndo,
    required this.onRestore,
  });

  final IncomeList income;
  final bool canWrite;
  final String? busy;
  final VoidCallback onAdd;
  final void Function(IncomeSource source) onActions;
  final void Function(IncomeSource source, Paycheck paycheck) onReceive;
  final void Function(IncomeSource source, Paycheck paycheck) onUndo;
  final void Function(IncomeSource source) onRestore;

  List<Widget> _paychecks(IncomeSource source) => [
    for (final paycheck in source.paychecks)
      _PaycheckRow(
        source: source,
        paycheck: paycheck,
        canWrite: canWrite,
        busy: busy == _paycheckId(paycheck),
        onReceive: () => onReceive(source, paycheck),
        onUndo: () => onUndo(source, paycheck),
      ),
  ];

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final locale = context.localeName;
    final numbers = intl.NumberFormat.decimalPattern(locale);
    final active = income.active;
    final retired = income.retired;
    return PlanCard(
      title: l.bills_income_heading,
      action: canWrite && active.isNotEmpty
          ? OutlinedButton(onPressed: onAdd, child: Text(l.bills_income_add))
          : null,
      children: [
        if (active.isEmpty) ...[
          Sentence(l.bills_income_emptyBody),
          const SizedBox(height: SpaceTokens.s2),
          if (canWrite)
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: FilledButton(onPressed: onAdd, child: Text(l.bills_income_addFirst)),
            )
          else
            CardNote(l.bills_emptyReadOnly),
        ] else ...[
          FigureLine(
            label: l.bills_income_total,
            strong: true,
            figure: AmountText(Money.fromWire(income.total, income.currency)),
          ),
          for (final source in active) ...[
            _Row(
              title: incomeLabel(context, source),
              tag: source.schedule.kind == ScheduleKind.oneTime ? l.bills_kind_ONE_TIME : null,
              busy: busy == source.id,
              lines: [
                scheduleSaid(l, source.schedule, locale),
                // A fortnightly wage lands two or three times: that is the month the household has.
                if (source.dates.length == 1)
                  l.bills_income_arrivalsOne
                else
                  l.bills_income_arrivals(numbers.format(source.dates.length)),
                if (source.hourly)
                  l.bills_income_hourlyTerms(
                    context.money(Money.fromWire(source.hourlyRate!, source.currency)),
                    trimAmount(source.minHours!),
                    trimAmount(source.maxHours!),
                  ),
                if (source.startDate != null)
                  l.bills_income_startsOn(context.date(source.startDate!)),
                ?source.accountName,
                context.message(source.truthKey),
              ],
              figure: AmountText(Money.fromWire(source.expectedForPeriod, source.currency)),
              note: '${l.bills_income_eachLabel} ${_each(context, source)}',
              onActions: canWrite ? () => onActions(source) : null,
              actionsLabel: l.transactions_actionsFor(incomeLabel(context, source)),
            ),
            ..._paychecks(source),
          ],
        ],
        if (retired.isNotEmpty) ...[
          _Subheading(l.bills_income_retiredHeading),
          for (final source in retired) ...[
            _Row(
              title: incomeLabel(context, source),
              tag: source.schedule.kind == ScheduleKind.oneTime ? l.bills_kind_ONE_TIME : null,
              muted: true,
              busy: busy == source.id,
              lines: [
                scheduleSaid(l, source.schedule, locale),
                // Its paychecks up to here still count, so a past month reads as it was.
                if (source.endDate != null) l.bills_income_endedOn(context.date(source.endDate!)),
              ],
              figure: AmountText(Money.fromWire(source.amount, source.currency)),
              trailing: canWrite
                  ? [
                      OutlinedButton(
                        onPressed: busy == source.id ? null : () => onRestore(source),
                        child: Text(l.bills_restore),
                      ),
                    ]
                  : const [],
            ),
            ..._paychecks(source),
          ],
        ],
      ],
    );
  }
}

/// What arrives each time: one figure, or a range low end first for hourly pay.
String _each(BuildContext context, IncomeSource source) {
  final low = context.money(Money.fromWire(source.amount, source.currency));
  final high = source.maxAmount;
  return high == null
      ? low
      : context.l10n.bills_income_range(low, context.money(Money.fromWire(high, source.currency)));
}

/// One paycheck: its date, Planned or Received, its figures, and Received or Undo (ADR-0044).
class _PaycheckRow extends StatelessWidget {
  const _PaycheckRow({
    required this.source,
    required this.paycheck,
    required this.canWrite,
    required this.busy,
    required this.onReceive,
    required this.onUndo,
  });

  final IncomeSource source;
  final Paycheck paycheck;
  final bool canWrite;
  final bool busy;
  final VoidCallback onReceive;
  final VoidCallback onUndo;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final c = context.colors;
    final p = paycheck;
    Money money(String wire) => Money.fromWire(wire, source.currency);
    return Opacity(
      opacity: busy ? 0.6 : 1,
      child: Container(
        margin: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s3),
        decoration: BoxDecoration(
          color: c.surface,
          borderRadius: BorderRadius.circular(RadiusTokens.sm),
          border: BorderDirectional(start: BorderSide(color: c.divider, width: 4)),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s1,
              children: [
                Text(context.date(p.payDate), style: text.titleSmall),
                if (p.showsBothFigures)
                  Wrap(
                    spacing: SpaceTokens.s3,
                    children: [
                      _Pair(label: l.bills_income_plannedLabel, figure: money(p.plannedAmount)),
                      _Pair(label: l.bills_income_receivedLabel, figure: money(p.receivedAmount!)),
                    ],
                  )
                else
                  AmountText(money(p.receivedAmount ?? p.plannedAmount)),
              ],
            ),
            const SizedBox(height: SpaceTokens.s1),
            if (p.recordedTransaction && source.accountName != null) ...[
              Text(
                l.bills_income_inAccount(source.accountName!),
                style: text.bodySmall?.copyWith(color: c.muted),
              ),
              const SizedBox(height: SpaceTokens.s1),
            ],
            Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s1,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                Tag(p.received ? l.bills_income_receivedTag : l.bills_income_plannedTag),
                // Ticked before receiving recorded or linked a deposit (#116).
                if (p.receivedWithoutDeposit) Tag(l.bills_income_noDepositTag),
                if (canWrite)
                  if (p.received)
                    OutlinedButton(
                      onPressed: busy ? null : onUndo,
                      child: Text(l.bills_income_undo),
                    )
                  else
                    FilledButton(
                      onPressed: busy ? null : onReceive,
                      child: Text(l.bills_income_receive),
                    ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

/// 3. Bills, each with one row per occurrence this month.
class _BillsCard extends StatelessWidget {
  const _BillsCard({
    required this.page,
    required this.canWrite,
    required this.busy,
    required this.onAdd,
    required this.onBillActions,
    required this.onEdit,
    required this.onHistory,
    required this.onMarkPaid,
    required this.onCorrect,
    required this.onUnmap,
    required this.onRestore,
    required this.onDelete,
    required this.accountFilter,
    required this.onFilter,
    this.onLinkTransaction,
    this.onMove,
    this.onRecordDebt,
  });

  final BillsPage page;
  final bool canWrite;
  final String? busy;
  final VoidCallback onAdd;
  final void Function(Bill bill) onBillActions;

  /// Opens the bill sheet straight away: an ended bill's one action is moving its end (#85).
  final void Function(Bill bill) onEdit;
  final void Function(Bill bill) onHistory;
  final void Function(Bill bill, BillOccurrence occurrence) onMarkPaid;
  final void Function(Bill bill, BillOccurrence occurrence) onCorrect;
  final void Function(Bill bill, BillOccurrence occurrence)? onLinkTransaction;

  /// **Move it** and **Record it on {debt}** (0.8.2).
  final void Function(Bill bill, BillOccurrence occurrence)? onMove;
  final void Function(Bill bill, BillOccurrence occurrence)? onRecordDebt;
  final void Function(Bill bill, BillMapping mapping) onUnmap;
  final void Function(Bill bill) onRestore;
  final void Function(Bill bill) onDelete;

  /// `''` for every bill; else the account whose bills are shown.
  final String accountFilter;
  final ValueChanged<String> onFilter;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final locale = context.localeName;
    final group = page.byAccount.where((g) => g.accountId == accountFilter).firstOrNull;
    final active = group == null
        ? page.listed
        : page.listed.where((b) => b.paidFromAccountId == group.accountId).toList();
    final retired = page.retired;
    final ended = page.ended;
    Money money(String wire) => Money.fromWire(wire, page.currency);
    // Bills with something to do, then those with nothing due; the settled ones fold into one line.
    final settled = active.where(_isSettled).toList();
    final listed = [
      ...active.where((b) => !_isSettled(b) && b.occurrences.isNotEmpty),
      ...active.where((b) => b.occurrences.isEmpty),
    ];
    Widget block(Bill bill) => _BillBlock(
      bill: bill,
      canWrite: canWrite,
      busy: busy,
      locale: locale,
      onActions: () => onBillActions(bill),
      onHistory: () => onHistory(bill),
      onMarkPaid: (o) => onMarkPaid(bill, o),
      onCorrect: (o) => onCorrect(bill, o),
      onLinkTransaction: onLinkTransaction == null ? null : (o) => onLinkTransaction!(bill, o),
      onMove: onMove == null ? null : (o) => onMove!(bill, o),
      onRecordDebt: onRecordDebt == null ? null : (o) => onRecordDebt!(bill, o),
      onUnmap: (m) => onUnmap(bill, m),
    );
    return PlanCard(
      title: l.bills_heading,
      action: canWrite && active.isNotEmpty
          ? OutlinedButton(onPressed: onAdd, child: Text(l.bills_add))
          : null,
      children: [
        if (active.isEmpty) ...[
          Sentence(l.bills_emptyBody),
          const SizedBox(height: SpaceTokens.s2),
          if (canWrite)
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: FilledButton(onPressed: onAdd, child: Text(l.bills_addFirst)),
            )
          else
            CardNote(l.bills_emptyReadOnly),
        ] else ...[
          FigureLine(label: l.bills_totalLabel, figure: AmountText(money(page.total))),
          FigureLine(label: l.bills_outstandingLabel, figure: AmountText(money(page.outstanding))),
          FigureLine(
            label: l.bills_overdueLabel,
            figure: AmountText(
              money(page.overdue),
              style: Theme.of(context).textTheme.bodyLarge?.copyWith(
                color: (signOf(page.overdue) ?? 0) > 0 ? context.colors.accentText : null,
              ),
            ),
          ),
          if (page.byAccount.isNotEmpty) ...[
            const SizedBox(height: SpaceTokens.s3),
            DropdownButtonFormField<String>(
              key: ValueKey('bills-by-account-${group?.accountId}'),
              initialValue: group?.accountId ?? '',
              isExpanded: true,
              decoration: InputDecoration(labelText: l.bills_byAccount_label),
              items: [
                DropdownMenuItem(value: '', child: Text(l.bills_byAccount_all)),
                for (final g in page.byAccount)
                  DropdownMenuItem(
                    value: g.accountId,
                    child: Text(
                      g.archived ? l.bills_paidFromArchived(g.accountName) : g.accountName,
                    ),
                  ),
              ],
              onChanged: (id) => onFilter(id ?? ''),
            ),
            if (group != null) ...[
              const SizedBox(height: SpaceTokens.s2),
              // The figure is the server's, by the rule the bills total uses.
              Sentence(
                l.bills_byAccount_summary(
                  group.accountName,
                  active.map((b) => b.name).join(', '),
                  context.money(money(group.total)),
                ),
              ),
            ],
          ],
          for (final bill in listed) block(bill),
          if (settled.isNotEmpty)
            _PaidFold(
              key: const ValueKey('paid-fold'),
              title: l.bills_paidFold(
                '${settled.length}',
                context.money(Money(_paidActuals(settled), page.currency)),
              ),
              children: [for (final bill in settled) block(bill)],
            ),
        ],
        if (ended.isNotEmpty) ...[
          _Subheading(l.bills_endedHeading),
          CardNote(l.bills_endedNote),
          for (final bill in ended)
            _Row(
              title: bill.name,
              muted: true,
              busy: busy == bill.id,
              lines: [
                scheduleSaid(l, bill.schedule, locale),
                if (bill.endDate != null) l.bills_endedLine(context.date(bill.endDate!)),
              ],
              figure: AmountText(bill.money(bill.expectedAmount)),
              // Edit moves or removes the end date; nothing restores it, it was never retired.
              trailing: canWrite
                  ? [
                      OutlinedButton(
                        onPressed: busy == bill.id ? null : () => onEdit(bill),
                        child: Text(l.common_edit),
                      ),
                      OutlinedButton(
                        style: OutlinedButton.styleFrom(foregroundColor: context.colors.accentText),
                        onPressed: busy == bill.id ? null : () => onDelete(bill),
                        child: Text(l.common_delete),
                      ),
                    ]
                  : const [],
            ),
        ],
        if (retired.isNotEmpty) ...[
          _Subheading(l.bills_retiredHeading),
          CardNote(l.bills_retiredNote),
          for (final bill in retired)
            _Row(
              title: bill.name,
              tag: bill.schedule.kind == ScheduleKind.oneTime ? l.bills_kind_ONE_TIME : null,
              muted: true,
              busy: busy == bill.id,
              lines: [scheduleSaid(l, bill.schedule, locale)],
              figure: AmountText(bill.money(bill.expectedAmount)),
              trailing: canWrite
                  ? [
                      OutlinedButton(
                        onPressed: busy == bill.id ? null : () => onRestore(bill),
                        child: Text(l.bills_restore),
                      ),
                      OutlinedButton(
                        style: OutlinedButton.styleFrom(foregroundColor: context.colors.accentText),
                        onPressed: busy == bill.id ? null : () => onDelete(bill),
                        child: Text(l.common_delete),
                      ),
                    ]
                  : const [],
            ),
        ],
      ],
    );
  }
}

/// Every occurrence this month is paid or skipped: nothing more to do for the bill.
bool _isSettled(Bill bill) =>
    bill.occurrences.isNotEmpty &&
    bill.occurrences.every(
      (o) => o.status == OccurrenceStatus.paid || o.status == OccurrenceStatus.skipped,
    );

/// What the settled bills came to: the paid actuals, a skipped row counting nothing.
Decimal _paidActuals(List<Bill> bills) => [
  for (final bill in bills)
    for (final o in bill.occurrences)
      if (o.status == OccurrenceStatus.paid) parseWireAmount(o.actualAmount ?? o.expectedAmount),
].fold(Decimal.zero, (sum, amount) => sum + amount);

/// "Paid (3) · $40.50": the settled bills, folded away until asked for.
class _PaidFold extends StatefulWidget {
  const _PaidFold({required this.title, required this.children, super.key});

  final String title;
  final List<Widget> children;

  @override
  State<_PaidFold> createState() => _PaidFoldState();
}

class _PaidFoldState extends State<_PaidFold> {
  bool _open = false;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Container(
          margin: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
          decoration: BoxDecoration(
            border: Border(top: BorderSide(color: c.divider)),
          ),
          child: Semantics(
            container: true,
            button: true,
            expanded: _open,
            child: InkWell(
              onTap: () => setState(() => _open = !_open),
              child: ConstrainedBox(
                constraints: const BoxConstraints(minHeight: 48),
                child: Row(
                  children: [
                    Icon(_open ? Icons.expand_less : Icons.expand_more, color: c.muted),
                    const SizedBox(width: SpaceTokens.s2),
                    Expanded(
                      child: Text(widget.title, style: Theme.of(context).textTheme.titleSmall),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
        if (_open) ...widget.children,
      ],
    );
  }
}

/// One bill: its name, schedule, category, tolerance and mappings, then a row per occurrence.
class _BillBlock extends StatelessWidget {
  const _BillBlock({
    required this.bill,
    required this.canWrite,
    required this.busy,
    required this.locale,
    required this.onActions,
    required this.onHistory,
    required this.onMarkPaid,
    required this.onCorrect,
    required this.onUnmap,
    this.onLinkTransaction,
    this.onMove,
    this.onRecordDebt,
  });

  final Bill bill;
  final bool canWrite;
  final String? busy;
  final String locale;
  final VoidCallback onActions;
  final VoidCallback onHistory;
  final void Function(BillOccurrence occurrence) onMarkPaid;
  final void Function(BillOccurrence occurrence) onCorrect;
  final void Function(BillOccurrence occurrence)? onLinkTransaction;
  final void Function(BillOccurrence occurrence)? onMove;
  final void Function(BillOccurrence occurrence)? onRecordDebt;
  final void Function(BillMapping mapping) onUnmap;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final c = context.colors;
    return Container(
      margin: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
      decoration: BoxDecoration(
        border: Border(top: BorderSide(color: c.divider)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          _Row(
            title: bill.name,
            tag: bill.schedule.kind == ScheduleKind.oneTime ? l.bills_kind_ONE_TIME : null,
            busy: busy == bill.id,
            lines: [
              scheduleSaid(l, bill.schedule, locale),
              if (bill.startDate != null) l.bills_startsOnLine(context.date(bill.startDate!)),
              // Ending is not retiring: the bill stays listed while it still falls due (#85).
              if (bill.endDate != null && bill.ended)
                l.bills_endedLine(context.date(bill.endDate!))
              else if (bill.endDate != null)
                l.bills_endsOnLine(context.date(bill.endDate!)),
              if (bill.paidFromAccountName != null && bill.paidFromAccountArchived)
                l.bills_paidFromArchivedLine(bill.paidFromAccountName!)
              else if (bill.paidFromAccountName != null)
                l.moneyFlow_paidFrom(bill.paidFromAccountName!),
              if (bill.categoryName != null && bill.categoryParentName == null)
                bill.categoryName!
              else if (bill.categoryName != null)
                l.transactions_categoryTrail(bill.categoryParentName!, bill.categoryName!),
              if (bill.amountVaries && bill.tolerance != null)
                '${l.bills_variesBy} ${context.money(bill.money(bill.tolerance!))}',
              // A change already scheduled (ADR-0056); the amount above is today's.
              if (bill.nextTermsChange != null)
                l.terms_bill_changesFrom(context.date(bill.nextTermsChange!)),
            ],
            figure: AmountText(bill.money(bill.expectedAmount)),
            note: l.bills_expectedLabel,
            // A VIEWER reads the history and has nothing to edit; the server refuses a write anyway.
            trailing: canWrite
                ? const []
                : [
                    Semantics(
                      button: true,
                      excludeSemantics: true,
                      label: l.terms_historyOpen(bill.name),
                      child: OutlinedButton(onPressed: onHistory, child: Text(l.terms_bill_open)),
                    ),
                  ],
            onActions: canWrite ? onActions : null,
            actionsLabel: l.transactions_actionsFor(bill.name),
          ),
          PayLink(url: bill.payAtUrl, host: bill.payAtHost),
          for (final mapping in bill.mappings)
            _MappingLine(
              bill: bill,
              mapping: mapping,
              canWrite: canWrite,
              busy: busy != null,
              onUnmap: () => onUnmap(mapping),
            ),
          if (bill.occurrences.isEmpty)
            // Still listed, and said plainly: nothing is missing.
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
              child: Text(
                bill.schedule.kind == ScheduleKind.irregular
                    ? l.bills_noneIrregular
                    : l.bills_noneThisMonth,
                style: text.bodySmall?.copyWith(color: c.muted),
              ),
            )
          else
            for (final o in bill.occurrences)
              _OccurrenceRow(
                bill: bill,
                occurrence: o,
                canWrite: canWrite,
                busy: busy == _rowId(o),
                onMarkPaid: () => onMarkPaid(o),
                onCorrect: () => onCorrect(o),
                onLinkTransaction: onLinkTransaction == null ? null : () => onLinkTransaction!(o),
                onMove: onMove == null ? null : () => onMove!(o),
                onRecordDebt: onRecordDebt == null ? null : () => onRecordDebt!(o),
              ),
        ],
      ),
    );
  }
}

/// "Mapped · COMCAST XFINITY · Everyday Checking •4417 · exact match", with Unmap.
class _MappingLine extends StatelessWidget {
  const _MappingLine({
    required this.bill,
    required this.mapping,
    required this.canWrite,
    required this.busy,
    required this.onUnmap,
  });

  final Bill bill;
  final BillMapping mapping;
  final bool canWrite;
  final bool busy;
  final VoidCallback onUnmap;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final account = mapping.accountLastFour == null
        ? mapping.accountName
        : l.checkIn_account(mapping.accountName, mapping.accountLastFour!);
    final match = bill.amountVaries && bill.tolerance != null
        ? l.checkIn_mapping_varies(context.money(bill.money(bill.tolerance!)))
        : l.checkIn_mapping_exact;
    return Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
      child: Wrap(
        spacing: SpaceTokens.s2,
        runSpacing: SpaceTokens.s1,
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          Tag(l.checkIn_mapping_label),
          // From a bank file: its own direction, whatever the layout's.
          Text(
            mapping.payeeName,
            textDirection: intl.Bidi.detectRtlDirectionality(mapping.payeeName)
                ? TextDirection.rtl
                : TextDirection.ltr,
          ),
          Text('· $account · $match', style: Theme.of(context).textTheme.bodySmall),
          if (canWrite)
            TextButton(
              onPressed: busy ? null : onUnmap,
              child: Semantics(
                label: '${l.checkIn_mapping_unmap} ${mapping.payeeName}',
                excludeSemantics: true,
                child: Text(l.checkIn_mapping_unmap),
              ),
            ),
        ],
      ),
    );
  }
}

/// One occurrence: its date, its status and how it was recorded, its figures, and — on a `DUE`
/// row — the one control in the open, Mark paid. The corrections are behind *Correct this*.
class _OccurrenceRow extends StatelessWidget {
  const _OccurrenceRow({
    required this.bill,
    required this.occurrence,
    required this.canWrite,
    required this.busy,
    required this.onMarkPaid,
    required this.onCorrect,
    this.onLinkTransaction,
    this.onMove,
    this.onRecordDebt,
  });

  final Bill bill;
  final BillOccurrence occurrence;
  final bool canWrite;
  final bool busy;
  final VoidCallback onMarkPaid;
  final VoidCallback onCorrect;
  final VoidCallback? onLinkTransaction;

  /// **Move it to {date}** (0.8.2), for a payment linked to a date its bank row is not near.
  final VoidCallback? onMove;

  /// **Record it on {debt}** (0.8.2), for a paid date whose bank row never reached the loan.
  final VoidCallback? onRecordDebt;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final c = context.colors;
    final o = occurrence;
    final skipped = o.status == OccurrenceStatus.skipped;
    return Container(
      margin: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
      padding: const EdgeInsetsDirectional.all(SpaceTokens.s3),
      decoration: BoxDecoration(
        color: c.surface,
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
        border: BorderDirectional(
          start: BorderSide(color: o.overdue ? c.accentText : c.divider, width: 4),
        ),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s1,
            children: [
              Text(context.date(o.dueDate), style: text.titleSmall),
              if (o.showsBothFigures)
                // Both figures, because the difference is the useful number.
                Wrap(
                  spacing: SpaceTokens.s3,
                  children: [
                    _Pair(label: l.bills_expectedLabel, figure: bill.money(o.expectedAmount)),
                    _Pair(label: l.bills_paidLabel, figure: bill.money(o.actualAmount!)),
                  ],
                )
              else
                // One figure; struck through on a skipped row — still worth seeing, no longer part
                // of what the month costs.
                AmountText(bill.money(o.figure), struck: skipped),
            ],
          ),
          const SizedBox(height: SpaceTokens.s1),
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s1,
            children: [
              // One plain chip for a date skipped before the bill started (0.8.2): "Skipped",
              // "Recorded before it starts · kept", "You recorded this" and "not counted this
              // month" said the same thing four ways.
              if (o.skippedBeforeStart)
                Tag(l.bills_beforeStartSkipped)
              else
                Tag(context.message(o.status.messageKey)),
              if (o.overdue) Tag(l.bills_overdue, strong: true),
              if (o.surprising) Tag(l.bills_surprising, strong: true),
              // A start date never removes a record; it says so instead.
              if (o.beforeStart && bill.startDate != null && !o.skippedBeforeStart)
                Tag(l.bills_beforeStart(context.date(bill.startDate!))),
              // An end date never removes a record either (#85).
              if (o.afterEnd && bill.endDate != null)
                Tag(l.bills_afterEnd(context.date(bill.endDate!))),
              // A figure somebody asserted is never shown as one the app inferred.
              if (o.recorded && !o.skippedBeforeStart) Tag(context.message(o.sourceKey)),
              // Paid and nothing records it (#115): said plainly, with a way to link one.
              if (o.paidWithoutTransaction) Tag(l.bills_paidNoTransaction, strong: true),
              if (skipped && !o.skippedBeforeStart)
                Text(l.bills_notCounted, style: text.bodySmall?.copyWith(color: c.muted)),
            ],
          ),
          if (o.paidDate != null)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
              child: Text(
                '${l.bills_paidOnLabel} ${context.date(o.paidDate!)}',
                style: text.bodySmall?.copyWith(color: c.muted),
              ),
            ),
          if (o.paidByCardPayment case final byCard?)
            // The card payment that paid it, found by the app and not by hand; its "Matched
            // automatically" tag is the row's status source above (#66).
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
              child: Text(
                l.bills_paidByCardPayment(context.date(byCard.date)),
                style: text.bodySmall?.copyWith(color: c.muted),
              ),
            ),
          if (o.transactionId != null && o.paidFromAccountName != null)
            PaidFromLink(account: o.paidFromAccountName!, transactionId: o.transactionId!),
          // 0.8.2: a bank row linked to a date it is not near, with a nearer one open; or a paid
          // date whose row never reached the loan. Said plainly, changed only by a tap.
          if (o.belongsOn case final to? when o.paidDate != null)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
              child: Text(
                l.bills_belongsOn(context.date(o.paidDate!), context.date(to)),
                style: text.bodySmall,
              ),
            )
          else if (o.debtNotPaidDown && bill.debtName != null)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
              child: Text(l.bills_debtNotPaidDown(bill.debtName!), style: text.bodySmall),
            ),
          if (canWrite)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
              child: Wrap(
                spacing: SpaceTokens.s2,
                runSpacing: SpaceTokens.s1,
                children: [
                  if (o.belongsOn case final to? when onMove != null)
                    FilledButton(
                      onPressed: busy ? null : onMove,
                      child: Text(l.bills_moveTo(context.date(to))),
                    )
                  else if (o.debtNotPaidDown && bill.debtName != null && onRecordDebt != null)
                    FilledButton(
                      onPressed: busy ? null : onRecordDebt,
                      child: Text(l.bills_recordOnDebt(bill.debtName!)),
                    ),
                  // DUE only: on a skipped row a prominent Mark paid contradicted the tag beside it.
                  if (o.status == OccurrenceStatus.due)
                    FilledButton(
                      onPressed: busy ? null : onMarkPaid,
                      child: Text(l.bills_markPaid),
                    ),
                  if (o.paidWithoutTransaction && onLinkTransaction != null)
                    OutlinedButton(
                      onPressed: busy ? null : onLinkTransaction,
                      child: Text(l.bills_linkATransaction),
                    ),
                  TextButton(onPressed: busy ? null : onCorrect, child: Text(l.bills_moreActions)),
                ],
              ),
            ),
        ],
      ),
    );
  }
}

class _Pair extends StatelessWidget {
  const _Pair({required this.label, required this.figure});

  final String label;
  final Money figure;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.end,
    mainAxisSize: MainAxisSize.min,
    children: [
      Text(
        label,
        style: Theme.of(context).textTheme.labelSmall?.copyWith(color: context.colors.muted),
      ),
      AmountText(figure),
    ],
  );
}

/// 4. Owed — a balance, and the one figure here that is **not** part of the subtraction.
class _OwedCard extends StatelessWidget {
  const _OwedCard({required this.summary});

  final PeriodSummary summary;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final s = summary;
    final count = intl.NumberFormat.decimalPattern(context.localeName).format(s.debtCount);
    return PlanCard(
      title: l.bills_owed_heading,
      children: [
        if (s.debtCount == 0)
          CardNote(l.bills_owed_none)
        else ...[
          FigureLine(label: l.bills_owed_total, strong: true, figure: AmountText(s.money(s.owed))),
          FigureLine(label: l.bills_owed_minimums, figure: AmountText(s.money(s.debtMinimums))),
          CardNote(s.debtCount == 1 ? l.bills_owed_countOne : l.bills_owed_count(count)),
          // Not period-scoped: today's balances, whatever month is shown — said out loud.
          CardNote(l.bills_owed_asOfToday),
          CardNote(l.bills_owed_body),
          HelpToggle(text: l.bills_owed_help, label: l.common_helpToggle),
          CardNote(l.bills_owed_notInBills(context.money(s.money(s.debtMinimumsNotInBills)))),
          CardNote(l.bills_owed_mixedCurrency(s.currency)),
        ],
        const SizedBox(height: SpaceTokens.s3),
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: OutlinedButton(
            onPressed: () => context.go('/more/debt-plan'),
            child: Text(l.bills_owed_open),
          ),
        ),
      ],
    );
  }
}

/// 5. Envelopes — the other half of the subtraction, which has a screen of its own.
class _EnvelopesCard extends StatelessWidget {
  const _EnvelopesCard({required this.summary});

  final PeriodSummary summary;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return PlanCard(
      title: l.bills_envelopes_heading,
      children: [
        Sentence(l.bills_envelopes_body),
        const SizedBox(height: SpaceTokens.s2),
        FigureLine(
          label: l.bills_envelopes_allocated,
          strong: true,
          figure: AmountText(summary.money(summary.envelopesAllocated)),
        ),
        const SizedBox(height: SpaceTokens.s3),
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: OutlinedButton(
            onPressed: () => context.go('/more/envelopes'),
            child: Text(l.bills_envelopes_open),
          ),
        ),
      ],
    );
  }
}

class _Subheading extends StatelessWidget {
  const _Subheading(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s4, bottom: SpaceTokens.s1),
    child: Semantics(
      header: true,
      child: Text(text, style: Theme.of(context).textTheme.titleSmall),
    ),
  );
}

/// A row: a title and its sub-lines at the start, a figure and its note at the end, and the
/// row's actions, opened from the ⋮ or from the heading itself. Past large text the figure moves
/// under the title instead of squeezing it.
class _Row extends StatelessWidget {
  const _Row({
    required this.title,
    required this.lines,
    required this.figure,
    this.note,
    this.tag,
    this.onActions,
    this.actionsLabel,
    this.trailing = const [],
    this.muted = false,
    this.busy = false,
  });

  final String title;

  /// A marker under the name, as *One time* (#104).
  final String? tag;
  final List<String> lines;
  final Widget figure;
  final String? note;
  final VoidCallback? onActions;
  final String? actionsLabel;
  final List<Widget> trailing;
  final bool muted;
  final bool busy;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final c = context.colors;
    final stacked = MediaQuery.textScalerOf(context).scale(10) > 15;
    final naming = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(title, style: text.titleSmall?.copyWith(color: muted ? c.muted : null)),
        if (tag != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
            child: Tag(tag!),
          ),
        for (final line in lines) Text(line, style: text.bodySmall?.copyWith(color: c.muted)),
      ],
    );
    final figures = Column(
      crossAxisAlignment: stacked ? CrossAxisAlignment.start : CrossAxisAlignment.end,
      mainAxisSize: MainAxisSize.min,
      children: [
        figure,
        if (note != null)
          Text(
            note!,
            textAlign: stacked ? TextAlign.start : TextAlign.end,
            style: text.labelSmall?.copyWith(color: c.muted),
          ),
      ],
    );
    final open = busy ? null : onActions;
    final actions = onActions == null
        ? null
        : IconButton(tooltip: actionsLabel, icon: const Icon(Icons.more_vert), onPressed: open);
    final heading = ActionsHeading(
      onActions: open,
      child: stacked
          ? Column(crossAxisAlignment: CrossAxisAlignment.start, children: [naming, figures])
          : WordsBesideFigure(
              words: naming,
              figure: figures,
              crossAxisAlignment: CrossAxisAlignment.start,
            ),
    );
    return Opacity(
      opacity: busy ? 0.6 : 1,
      child: Padding(
        padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(child: heading),
                ?actions,
              ],
            ),
            if (trailing.isNotEmpty)
              Padding(
                padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
                child: Wrap(spacing: SpaceTokens.s2, children: trailing),
              ),
          ],
        ),
      ),
    );
  }
}

enum _BillAction { edit, recordPayment, retire, delete }

/// A bill's own actions: Edit, Record a payment (irregular only), Retire, Delete.
class _BillActionsSheet extends ConsumerWidget {
  const _BillActionsSheet({required this.bill});

  final Bill bill;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    return _ActionsSheet<_BillAction>(
      heading: l.transactions_actionsFor(bill.name),
      actions: [
        (_BillAction.edit, Icons.edit_outlined, l.common_edit, false),
        // Irregular bills project nothing: recording against a date brings the occurrence into being.
        if (bill.schedule.kind == ScheduleKind.irregular)
          (_BillAction.recordPayment, Icons.add_task, l.bills_recordPayment, false),
        (_BillAction.retire, Icons.archive_outlined, l.bills_retire, false),
        (_BillAction.delete, Icons.delete_outline, l.common_delete, true),
      ],
    );
  }
}

class _IncomeActionsSheet extends StatelessWidget {
  const _IncomeActionsSheet({required this.source});

  final IncomeSource source;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return _ActionsSheet<_BillAction>(
      heading: l.transactions_actionsFor(incomeLabel(context, source)),
      actions: [
        (_BillAction.edit, Icons.edit_outlined, l.common_edit, false),
        (_BillAction.retire, Icons.archive_outlined, l.bills_retire, false),
        (_BillAction.delete, Icons.delete_outline, l.common_delete, true),
      ],
    );
  }
}

enum _Correction {
  markPaid,
  paidFrom,
  otherAmount,
  useTransaction,
  linkTransaction,
  skip,
  markDue,
  forget,
}

/// *Correct this*: Mark paid (on a skipped row), Paid a different amount…, Skip, Mark as due, and
/// Forget — only on a recorded occurrence, since there is nothing to forget about a projection.
class _CorrectionSheet extends StatelessWidget {
  const _CorrectionSheet({
    required this.bill,
    required this.occurrence,
    required this.pickerOffered,
  });

  final Bill bill;
  final BillOccurrence occurrence;
  final bool pickerOffered;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final o = occurrence;
    return _ActionsSheet<_Correction>(
      heading: '${bill.name} · ${context.date(o.dueDate)}',
      actions: [
        if (o.status == OccurrenceStatus.skipped)
          (_Correction.markPaid, Icons.check, l.bills_markPaid, false),
        // The account can be changed before it is recorded (#115).
        if (o.status == OccurrenceStatus.due)
          (
            _Correction.paidFrom,
            Icons.account_balance_wallet_outlined,
            l.bills_paidFromOther,
            false,
          ),
        (_Correction.otherAmount, Icons.edit_note, l.bills_otherAmount, false),
        // Link money already in the ledger rather than record a second payment. Not on a server
        // that has no such picker; the server authorizes either way.
        if (o.status == OccurrenceStatus.due && pickerOffered)
          (_Correction.useTransaction, Icons.link, l.bills_useTransaction, false),
        if (o.paidWithoutTransaction && pickerOffered)
          (_Correction.linkTransaction, Icons.link, l.bills_linkATransaction, false),
        if (o.status != OccurrenceStatus.skipped)
          (_Correction.skip, Icons.redo, l.bills_skip, false),
        if (o.status != OccurrenceStatus.due)
          (_Correction.markDue, Icons.undo, l.bills_markDue, false),
        if (o.recorded) (_Correction.forget, Icons.delete_outline, l.bills_forget, true),
      ],
    );
  }
}

/// A list of actions in a bottom sheet, offline-aware: offline each one is shown disabled with the
/// note, so nothing is sent.
class _ActionsSheet<T> extends ConsumerWidget {
  const _ActionsSheet({required this.heading, required this.actions});

  final String heading;
  final List<(T, IconData, String, bool)> actions;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final online = canWriteNow(ref);
    final c = context.colors;
    return SafeArea(
      child: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Gutter(
              child: Semantics(
                header: true,
                child: Text(heading, style: Theme.of(context).textTheme.titleMedium),
              ),
            ),
            for (final (value, icon, label, danger) in actions)
              ListTile(
                enabled: online,
                leading: Icon(icon, color: danger ? c.accentText : null),
                title: Text(label, style: danger ? TextStyle(color: c.accentText) : null),
                onTap: () => Navigator.of(context).pop(value),
              ),
            if (!online) const Gutter(child: OfflineNote()),
            const SizedBox(height: SpaceTokens.s4),
          ],
        ),
      ),
    );
  }
}
