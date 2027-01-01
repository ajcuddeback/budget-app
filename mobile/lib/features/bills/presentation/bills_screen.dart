import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' as intl show Bidi, DateFormat, NumberFormat;
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/help_toggle.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/routing/router.dart' show Routes;
import 'package:nightjar/core/session/last_account.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/accounts/presentation/account_choice.dart';
import 'package:nightjar/features/advice/data/advice_repository.dart';
import 'package:nightjar/features/advice/presentation/advice_views.dart';
import 'package:nightjar/features/bank/data/bank_repository.dart';
import 'package:nightjar/features/bank/presentation/bank_row_offer.dart';
import 'package:nightjar/features/bills/data/bills_repository.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/bills/domain/bills_month.dart';
import 'package:nightjar/features/bills/domain/requests.dart';
import 'package:nightjar/features/bills/presentation/bill_history_sheet.dart';
import 'package:nightjar/features/bills/presentation/bill_questions.dart';
import 'package:nightjar/features/bills/presentation/bill_sheet.dart';
import 'package:nightjar/features/bills/presentation/bill_suggestions_card.dart';
import 'package:nightjar/features/bills/presentation/bills_month_widgets.dart';
import 'package:nightjar/features/bills/presentation/committed_parts.dart';
import 'package:nightjar/features/bills/presentation/income_label.dart';
import 'package:nightjar/features/bills/presentation/income_sheet.dart';
import 'package:nightjar/features/bills/presentation/mark_paid_sheet.dart';
import 'package:nightjar/features/bills/presentation/paycheck_sheet.dart';
import 'package:nightjar/features/bills/presentation/record_payment_sheet.dart';
import 'package:nightjar/features/bills/presentation/schedule_fields.dart';
import 'package:nightjar/features/bills/presentation/set_aside_sheet.dart';
import 'package:nightjar/features/bills/presentation/use_transaction_sheet.dart';
import 'package:nightjar/features/categories/data/categories.dart';
import 'package:nightjar/features/debt/domain/planned_extra.dart';
import 'package:nightjar/features/debt/presentation/planned_extra_actions.dart';
import 'package:nightjar/features/debt/presentation/planned_extra_sheet.dart';
import 'package:nightjar/features/transactions/data/plan_link_repository.dart'
    show planLinkApiProvider, planLinkSupportProvider;
import 'package:nightjar/features/transactions/presentation/ledger_focus.dart';
import 'package:nightjar/features/transactions/presentation/transactions_screen.dart'
    show canWriteNowFrom;
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/widgets/bo_icon.dart';
import 'package:nightjar/shared/widgets/month_picker.dart';
import 'package:nightjar/shared/widgets/pay_link.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/sheet.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/status_chip.dart';
import 'package:nightjar/shared/year_month.dart';

/// Bills & income — the predictable half of a household's money (bills-and-income.md), laid out
/// as the redesign's *Bills & income* tab (*Redesign (A)*, *What was built (phase 5a)*): the month
/// switcher, three figure tiles, **Still to pay**, **Paid**, **Not due this month**, **Coming in**,
/// *Looks like a bill*, then what's left and the cards that explain it under *How the month adds
/// up*. One column on a phone. The rules that are the feature's, not UI taste:
///
/// - **The tiles are the server's figures**: the income `total`, the bills `total` and
///   `outstanding`, and `overdue` (left out at zero). Nothing here adds money up; the counts under
///   them are rows counted (`bills_month.dart`), and a skipped occurrence counts in neither.
/// - **A bill has 0..n occurrences this month**, each its own row addressed by its due date. Only
///   **Mark paid**, **Received** and a bill's **Pay** link sit on a row; every correction, and the
///   bill's own facts and controls, are in the row's **More**. *Forget* is offered only on a recorded
///   occurrence, with a confirmation.
/// - **Mark paid records the payment in the bill's own Paid from account, else the one this person
///   last paid a bill from** (money-flow step 1). A bill whose own account is archived opens the
///   payment sheet instead. Every write calls the endpoint and body it always has.
/// - **Each section reads and fails on its own** (bills, income, the month summary), each with
///   *Try again*. A 403 still means no household, said once for the page.
/// - **A `VIEWER` sees every figure and no write control.** More still opens, read-only.
/// - **Offline, nothing is sent**: a write control explains instead (mobile-app.md decision 3).
class BillsScreen extends ConsumerStatefulWidget {
  const BillsScreen({super.key});

  @override
  ConsumerState<BillsScreen> createState() => _BillsScreenState();
}

/// Paid shows the latest three until *Show all* (bills-and-income.md, *Redesign (A)*).
const int _paidShown = 3;

class _BillsScreenState extends ConsumerState<BillsScreen> {
  /// The household's today, by this device's clock: what "next" means in a schedule's words.
  CalendarDate get _today => CalendarDate.of(ref.read(clockProvider)());

  late YearMonth _period = currentPeriod(ref.read(clockProvider)());
  String? _notice;
  AppError? _actionError;
  String? _actionSubject;

  /// The row a request is in flight for, so only its own controls go quiet.
  String? _busy;

  /// "Show bills paid from": `''` for every bill.
  String _accountFilter = '';

  /// *Show all* under Paid.
  bool _paidOpen = false;

  BillsQuery get _query => BillsQuery(_period);

  void _goTo(YearMonth month) => setState(() {
    _period = month;
    _notice = null;
    _actionError = null;
    _paidOpen = false;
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

  /// Whether this server offers "Save up for it" (#212). An older server never says so.
  bool get _saveUpOffered => ref.read(billsProvider(_query)).data?.saveUpOffered ?? false;

  /// *Move $600 from Savings*, later (D10, N8): a payment from another account that is not a card,
  /// whose fund covered something, and that moved nothing back. Null for every other row. `link` is
  /// the bank's transfer the server would link (`bankTransferToLink`): the action is then *Link the
  /// bank's transfer*, and it links that one; null records the move.
  ({Money amount, String account, String? link})? _moveOffer(Bill bill, BillOccurrence occurrence) {
    final saveUp = bill.saveUp;
    final covered = occurrence.fundCovered;
    final paidFrom = occurrence.paidFromAccountId;
    if (saveUp == null ||
        covered == null ||
        bill.money(covered).amount.sign <= 0 ||
        occurrence.status != OccurrenceStatus.paid ||
        occurrence.fundMoveTransactionId != null ||
        paidFrom == null ||
        paidFrom == saveUp.accountId ||
        saveUp.accountArchived) {
      return null;
    }
    final account = (ref.read(accountsProvider).data ?? const <Account>[])
        .where((a) => a.id == paidFrom)
        .firstOrNull;
    if (account == null || account.type == 'CREDIT_CARD') return null;
    return (
      amount: bill.money(covered),
      account: saveUp.accountName,
      link: occurrence.bankTransferToLink?.transactionId,
    );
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
    // A bill saving up asks too (#212): "Also move from Savings" is ticked, and one tap would
    // decide that without showing it.
    if (bill.debtId != null ||
        bill.saveUp != null ||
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

  Future<void> _refresh() => Future.wait([
    ref.read(billsProvider(_query).notifier).refresh(),
    ref.read(incomeProvider(_period).notifier).refresh(),
    ref.read(periodSummaryProvider(_period).notifier).refresh(),
    ref.read(adviceProvider(_period).notifier).refresh(),
  ]);

  /// What a section that could not be read says: offline with nothing saved, or the true error.
  String _failure(AppError error) => error.kind == AppErrorKind.offline
      ? context.l10n.offline_noCopy
      : context.errorMessage(error);

  void _retryBills() => ref.read(billsProvider(_query).notifier).refresh();
  void _retryIncome() => ref.read(incomeProvider(_period).notifier).refresh();
  void _retrySummary() => ref.read(periodSummaryProvider(_period).notifier).refresh();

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
    final error = _actionError;
    final parts = <Snapshot<Object?>>[bills, income, summary];
    // Not a member any more: the whole page says so once, rather than three sections.
    final refused = parts.map((p) => p.error).where((e) => e?.status == 403).firstOrNull;
    // Nothing at all to show, and no read in flight: one true message, not three.
    final nothing = parts.every((p) => !p.hasData && !p.loading && p.error != null);
    final stale = [
      for (final p in parts)
        if (p.isStale) p,
    ]..sort((a, b) => a.fetchedAt!.compareTo(b.fetchedAt!));
    final currency = summary.data?.currency ?? bills.data?.currency ?? income.data?.currency ?? '';
    final page = bills.data;
    final sources = income.data;
    final empty = page != null && sources != null && page.listed.isEmpty && sources.active.isEmpty;

    void addBill() => _openSheet(
      BillSheet(
        categories: categories,
        accounts: accounts,
        currency: currency,
        saveUpOffered: _saveUpOffered,
      ),
    );
    void addIncome() => _openSheet(IncomeSheet(accounts: accounts, currency: currency));

    return Screen(
      title: l.bills_title,
      onRefresh: _refresh,
      actions: [
        if (canWrite && page != null && !empty)
          FilledButton(onPressed: addBill, child: Text(l.bills_add)),
      ],
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.bills_lede),
          Semantics(
            container: true,
            label: l.bills_periodLabel,
            child: Padding(
              padding: const EdgeInsetsDirectional.symmetric(
                horizontal: SpaceTokens.s4,
                vertical: SpaceTokens.s2,
              ),
              child: Center(
                child: MonthSwitcher(month: _period, onChanged: _goTo),
              ),
            ),
          ),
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
          if (refused != null)
            ErrorPanel(error: refused, onRetry: _refresh)
          else if (nothing)
            ErrorPanel(error: parts.first.error ?? parts.last.error!, onRetry: _refresh)
          else ...[
            if (stale.isNotEmpty)
              Gutter(
                child: StaleBanner(fetchedAt: stale.first.fetchedAt!, error: stale.first.error!),
              ),
            _tiles(context, page, sources),
            // 0.9.1: paid, overdue and still to pay as one bar, each a share of the bills total.
            if (!empty && page != null)
              PaidSoFarCard(page: page, month: _period.long(context.localeName)),
            if (empty)
              _emptyMonth(context, canWrite: canWrite, addBill: addBill, addIncome: addIncome)
            else ...[
              if (page != null)
                ..._billSections(context, page, canWrite, categories, accounts, addBill)
              else if (bills.error != null && !bills.loading)
                SectionFailed(
                  title: l.bills_outstandingLabel,
                  message: _failure(bills.error!),
                  onRetry: _retryBills,
                )
              else
                const SectionShape(),
              if (sources != null)
                _comingIn(context, sources, canWrite, accounts, currency, addIncome)
              else if (income.error != null && !income.loading)
                SectionFailed(
                  title: l.bills_tab_comingIn,
                  message: _failure(income.error!),
                  onRetry: _retryIncome,
                )
              else
                const SectionShape(rows: 2),
              // #98: steady charges with no bill, offered and never added by themselves.
              BillSuggestionsCard(
                canWrite: canWrite,
                bills: page?.listed ?? const <Bill>[],
                onAdd: (suggestion) => _openSheet(
                  BillSheet(
                    categories: categories,
                    accounts: accounts,
                    currency: currency,
                    suggestion: suggestion,
                    saveUpOffered: _saveUpOffered,
                  ),
                ),
                onSeeAll: () => context.go('/more/bank'),
              ),
            ],
            // What's left and the cards that explain it, kept below until Budget's Still free card
            // carries them (bills-and-income.md, Redesign (A)). Nothing here was removed.
            Padding(
              padding: const EdgeInsetsDirectional.fromSTEB(
                SpaceTokens.s4,
                SpaceTokens.s6,
                SpaceTokens.s4,
                SpaceTokens.s1,
              ),
              child: Semantics(
                header: true,
                child: Text(
                  l.bills_tab_planHeading,
                  style: Theme.of(context).textTheme.titleMedium
                      ?.copyWith(color: context.colors.ink2),
                ),
              ),
            ),
            if (summary.data case final sums?) ...[
              _LeftCard(
                summary: sums,
                // #68: this month or a later one, members only, and only from a server that sends
                // the planned extras (a release behind sends none, and there is nothing to add to).
                onAddExtra:
                    canWrite &&
                        sums.breakdown?.debtPayments.plannedExtras != null &&
                        _period.compareTo(currentPeriod(ref.read(clockProvider)())) >= 0
                    ? () => _addPlannedExtra(sums)
                    : null,
                canWrite: canWrite,
                pastMonth: _period.compareTo(currentPeriod(ref.read(clockProvider)())) < 0,
                laterMonth: _period.compareTo(currentPeriod(ref.read(clockProvider)())) > 0,
                onEditExtra: _editPlannedExtra,
                onDeleteExtra: _deletePlannedExtra,
              ),
              // #30, #31: where the shortfall came from, by account, and the tips.
              MonthAdvice(period: _period, canWrite: canWrite, dismissible: true),
              _OwedCard(summary: sums),
              _EnvelopesCard(summary: sums),
            ] else if (summary.error != null && !summary.loading)
              SectionFailed(
                title: l.bills_leftHeading,
                message: _failure(summary.error!),
                onRetry: _retrySummary,
              )
            else
              const SectionShape(rows: 4),
          ],
        ],
      ),
    );
  }

  /// The three figures, each the server's own: no sum of money is made here. A tile whose read
  /// failed is left out; its section below says why.
  Widget _tiles(BuildContext context, BillsPage? page, IncomeList? income) {
    final l = context.l10n;
    if (page == null && income == null) {
      return const SectionShape(tiles: true);
    }
    final numbers = intl.NumberFormat.decimalPattern(context.localeName);
    String money(String wire, String currency) => context.money(Money.fromWire(wire, currency));
    final paychecks = income == null ? null : paycheckCounts(income.content);
    final counted = page == null ? null : billCounts(page.content);
    return TilePairs(
      pair: [
        if (income != null && paychecks != null)
          FigureTile(
            label: l.bills_tab_comingIn,
            figure: money(income.total, income.currency),
            note: paychecks.count == 1
                ? l.bills_tab_paychecksReceivedOne(numbers.format(paychecks.received))
                : l.bills_tab_paychecksReceived(
                    numbers.format(paychecks.received),
                    numbers.format(paychecks.count),
                  ),
          ),
        if (page != null && counted != null)
          FigureTile(
            label: l.bills_totalLabel,
            figure: money(page.total, page.currency),
            note: l.bills_tab_billsPaid(
              numbers.format(counted.paid),
              numbers.format(counted.count),
            ),
          ),
      ],
      wide: page == null
          ? null
          : FigureTile(
              label: l.bills_outstandingLabel,
              figure: money(page.outstanding, page.currency),
              // Left out at zero: "$0.00 overdue" says nothing worth reading.
              alert: isZeroAmount(page.overdue)
                  ? null
                  : l.bills_tab_overdueAmount(money(page.overdue, page.currency)),
            ),
    );
  }

  /// Nothing planned at all: one line and the two ways to start, in place of the sections.
  Widget _emptyMonth(
    BuildContext context, {
    required bool canWrite,
    required VoidCallback addBill,
    required VoidCallback addIncome,
  }) {
    final l = context.l10n;
    return SectionCard(
      children: [
        SectionHead(title: l.bills_tab_empty(_period.long(context.localeName))),
        const SizedBox(height: SpaceTokens.s3),
        if (canWrite)
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s2,
            children: [
              FilledButton(onPressed: addBill, child: Text(l.bills_add)),
              OutlinedButton(onPressed: addIncome, child: Text(l.bills_tab_addPaycheck)),
            ],
          )
        else
          CardNote(l.bills_emptyReadOnly),
      ],
    );
  }

  /// *Still to pay* with *Paid* under it, then *Not due this month*.
  List<Widget> _billSections(
    BuildContext context,
    BillsPage page,
    bool canWrite,
    List<Category> categories,
    List<Account> accounts,
    VoidCallback addBill,
  ) {
    final l = context.l10n;
    final locale = context.localeName;
    final month = _period.long(locale);
    final numbers = intl.NumberFormat.decimalPattern(locale);
    final group = page.byAccount.where((g) => g.accountId == _accountFilter).firstOrNull;
    final listed = page.listed;
    final shown = group == null
        ? listed
        : listed.where((b) => b.paidFromAccountId == group.accountId).toList();
    final due = stillToPay(shown);
    final paid = paidRows(shown);
    final skipped = skippedRows(shown);
    // A bill saving up is in *Saving up* instead, so it is listed once (#212).
    final notDue = notDueDatedBills([
      for (final bill in shown)
        if (bill.saveUp == null) bill,
    ]);
    final saving = [
      for (final bill in shown)
        if (bill.saveUp != null) bill,
    ];
    final noDate = noSetDateBills(shown);
    final ended = page.ended;
    final retired = page.retired;
    final today = CalendarDate.of(ref.read(clockProvider)());
    void more(Bill bill, BillOccurrence? occurrence) =>
        _billMore(bill, occurrence, categories, accounts, canWrite: canWrite);

    Widget dueRow(BillRow row) {
      final (:bill, :occurrence) = row;
      final id = _rowId(occurrence);
      return MonthRow(
        date: occurrence.dueDate,
        title: bill.name,
        meta: _dueMeta(context, row, today),
        below: [PayLink(url: bill.payAtUrl, host: bill.payAtHost)],
        chips: [
          if (occurrence.overdue) StatusChip(tone: ChipTone.negative, label: l.bills_overdue),
        ],
        figure: AmountText(bill.money(occurrence.expectedAmount)),
        action: canWrite
            ? RowAction(
                label: l.bills_markPaid,
                name: bill.name,
                onPressed: _busy == id ? null : () => _markPaid(bill, occurrence),
              )
            : null,
        onMore: () => more(bill, occurrence),
        moreLabel: l.bills_tab_moreFor(bill.name),
        busy: _busy == id,
      );
    }

    Widget noDateRow(Bill bill) => MonthRow(
      key: ValueKey('no-date-${bill.id}'),
      title: bill.name,
      meta: '${l.bills_tab_noSetDate} · ${l.bills_tab_notCountedUntilPaid}',
      below: [PayLink(url: bill.payAtUrl, host: bill.payAtHost)],
      figure: bill.money(bill.expectedAmount).amount.sign == 0
          ? const SizedBox.shrink()
          : AmountText(bill.money(bill.expectedAmount)),
      action: canWrite
          ? RowAction(
              label: l.bills_markPaid,
              name: bill.name,
              onPressed: _busy == bill.id ? null : () => _openSheet(RecordPaymentSheet(bill: bill)),
            )
          : null,
      onMore: () => more(bill, null),
      moreLabel: l.bills_tab_moreFor(bill.name),
      busy: _busy == bill.id,
    );

    Widget paidRow(BillRow row) {
      final (:bill, :occurrence) = row;
      return MonthRow(
        date: paidOn(occurrence),
        title: bill.name,
        meta: _paidMeta(context, occurrence),
        chips: [
          StatusChip(tone: ChipTone.positive, label: l.bills_status_PAID),
          if (occurrence.surprising) StatusChip(tone: ChipTone.warning, label: l.bills_surprising),
          // Ticked before Mark paid recorded or linked a payment (#115).
          if (occurrence.paidWithoutTransaction)
            StatusChip(tone: ChipTone.warning, label: l.bills_paidNoTransaction),
        ],
        figure: AmountText(bill.money(occurrence.figure)),
        // Both figures, because the difference is the useful number.
        figureNote: occurrence.showsBothFigures
            ? '${l.bills_expectedLabel} ${context.money(bill.money(occurrence.expectedAmount))}'
            : null,
        // #212: paid from another account and nothing moved back from savings yet; or the bank's
        // transfer to link (N8).
        action: switch (canWrite ? _moveOffer(bill, occurrence) : null) {
          final move? => OutlinedButton(
            onPressed: _busy == _rowId(occurrence)
                ? null
                : () => _run(
                    _rowId(occurrence),
                    bill.name,
                    () => ref
                        .read(billsWriterProvider)
                        .moveFromSavings(bill.id, occurrence.dueDate, transactionId: move.link),
                    move.link == null ? l.bills_saveUp_moved : l.bills_saveUp_linked,
                  ),
            child: Text(
              move.link == null
                  ? l.bills_saveUp_moveLater(context.money(move.amount), move.account)
                  : l.bills_saveUp_linkLater,
            ),
          ),
          null => null,
        },
        onMore: () => more(bill, occurrence),
        moreLabel: l.bills_tab_moreFor(bill.name),
        busy: _busy == _rowId(occurrence),
      );
    }

    final paidList = _paidOpen ? paid : paid.take(_paidShown).toList();
    final stillToPayCard = SectionCard(
      children: [
        SectionHead(
          title: l.bills_outstandingLabel,
          count: due.isEmpty
              ? null
              : due.length == 1
              ? l.bills_tab_billCountOne
              : l.bills_tab_billCount(numbers.format(due.length)),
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
                  child: Text(g.archived ? l.bills_paidFromArchived(g.accountName) : g.accountName),
                ),
            ],
            onChanged: (id) => setState(() => _accountFilter = id ?? ''),
          ),
          if (group != null) ...[
            const SizedBox(height: SpaceTokens.s2),
            // The figure is the server's, by the rule the bills total uses.
            Sentence(
              l.bills_byAccount_summary(
                group.accountName,
                shown.map((b) => b.name).join(', '),
                context.money(Money.fromWire(group.total, page.currency)),
              ),
            ),
          ],
        ],
        if (listed.isEmpty) ...[
          const SizedBox(height: SpaceTokens.s2),
          Sentence(l.bills_emptyBody),
          const SizedBox(height: SpaceTokens.s2),
          if (canWrite)
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: FilledButton(onPressed: addBill, child: Text(l.bills_addFirst)),
            )
          else
            CardNote(l.bills_emptyReadOnly),
        ] else ...[
          if (due.isEmpty)
            CardNote(l.bills_tab_nothingToPay(month))
          else
            ...dividedRows(context, [for (final row in due) dueRow(row)]),
          // Irregular bills (#210): listed here so they are never out of sight, and counted in no
          // figure until paid. Mark paid asks for the date, which brings the occurrence into being.
          if (noDate.isNotEmpty)
            ...dividedRows(context, [for (final bill in noDate) noDateRow(bill)]),
          // Needs you's bill questions (kind 1) about a bill still to pay, under the list: the same
          // card and answers as Needs you. The rest stay on Needs you.
          if (due.isNotEmpty)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
              child: BillQuestionsSection(
                gutter: false,
                about: {for (final row in due) dueKey(row.bill.id, row.occurrence.dueDate)},
              ),
            ),
          SectionHead(title: l.bills_paidLabel, level: 3),
          if (paid.isEmpty)
            CardNote(l.bills_tab_nothingPaid(month))
          else ...[
            ...dividedRows(context, [for (final row in paidList) paidRow(row)]),
            if (paid.length > _paidShown)
              Align(
                alignment: AlignmentDirectional.centerStart,
                child: Semantics(
                  expanded: _paidOpen,
                  child: TextButton(
                    onPressed: () => setState(() => _paidOpen = !_paidOpen),
                    child: Text(
                      _paidOpen
                          ? l.bills_tab_showFewer
                          : l.bills_tab_showAll(numbers.format(paid.length)),
                    ),
                  ),
                ),
              ),
          ],
        ],
      ],
    );

    final notDueRows = [
      // Skipped: it did not apply this month, so it is not paid and not due.
      for (final (:bill, :occurrence) in skipped)
        MonthRow(
          date: occurrence.dueDate,
          title: bill.name,
          meta: context.message(bill.schedule.kind.messageKey),
          // One plain chip for a date skipped before the bill started (0.8.3): "Skipped",
          // "Recorded before it starts · kept", "You recorded this" and "not counted this month"
          // said the same thing four ways.
          chips: [
            StatusChip(
              tone: ChipTone.info,
              label: occurrence.skippedBeforeStart
                  ? l.bills_beforeStartSkipped
                  : l.bills_status_SKIPPED,
            ),
          ],
          // Struck through AND labelled: the line alone is invisible to a screen reader.
          figure: AmountText(bill.money(occurrence.expectedAmount), struck: true),
          figureNote: occurrence.skippedBeforeStart ? null : l.bills_notCounted,
          onMore: () => more(bill, occurrence),
          moreLabel: l.bills_tab_moreFor(bill.name),
          busy: _busy == _rowId(occurrence),
        ),
      for (final bill in notDue)
        MonthRow(
          title: bill.name,
          meta: scheduleSaid(l, bill.schedule, locale, today: today),
          below: [PayLink(url: bill.payAtUrl, host: bill.payAtHost)],
          figure: AmountText(bill.money(bill.expectedAmount)),
          onMore: () => more(bill, null),
          moreLabel: l.bills_tab_moreFor(bill.name),
          busy: _busy == bill.id,
        ),
    ];
    Widget quietRow(Bill bill, List<String> lines, List<Widget> buttons) => MonthRow(
      title: bill.name,
      meta: lines.join(' · '),
      muted: true,
      figure: AmountText(bill.money(bill.expectedAmount)),
      action: buttons.isEmpty
          ? null
          : Wrap(spacing: SpaceTokens.s2, runSpacing: SpaceTokens.s1, children: buttons),
      busy: _busy == bill.id,
    );
    Widget deleteButton(Bill bill) => OutlinedButton(
      style: OutlinedButton.styleFrom(foregroundColor: context.colors.negative),
      onPressed: _busy == bill.id ? null : () => _deleteBill(bill),
      child: Text(l.common_delete, semanticsLabel: '${l.common_delete} ${bill.name}'),
    );

    Widget savingRow(Bill bill) {
      final saveUp = bill.saveUp!;
      String money(String wire) => context.money(bill.money(wire));
      final owed = bill.money(saveUp.toSetAside).amount.sign > 0;
      final done = !owed && bill.money(saveUp.setAside).amount.sign > 0;
      final next = YearMonth.of(saveUp.dueOn).shift(1);
      final line = saveUp.paidThisCycle
          ? l.bills_saveUp_paid(
              intl.DateFormat.MMMM(locale).format(DateTime(next.year, next.month)),
            )
          : l.bills_saveUp_row(money(saveUp.monthly), money(saveUp.saved), money(saveUp.target));
      return MonthRow(
        key: ValueKey('saving-${bill.id}'),
        title: bill.name,
        meta: '$line\n${l.bills_saveUp_due(context.date(saveUp.dueOn))}',
        chips: [
          if (bill.money(saveUp.behind).amount.sign > 0)
            StatusChip(tone: ChipTone.warning, label: l.bills_saveUp_behind(money(saveUp.behind))),
          if (done) StatusChip(tone: ChipTone.positive, label: l.bills_saveUp_setAsideDone),
        ],
        figure: const SizedBox.shrink(),
        // Set aside while part of this month's share is still to move and the switch is on.
        action: canWrite && owed && saveUp.open && !saveUp.accountArchived
            ? RowAction(
                label: l.bills_saveUp_setAside,
                name: bill.name,
                onPressed: _busy == bill.id
                    ? null
                    : () => _openSheet(SetAsideSheet(bill: bill, saveUp: saveUp)),
              )
            : null,
        onMore: () => more(bill, null),
        moreLabel: l.bills_tab_moreFor(bill.name),
        busy: _busy == bill.id,
      );
    }

    return [
      stillToPayCard,
      // Saving up (#212): one short line per bill, every figure the server's.
      if (saving.isNotEmpty)
        SectionCard(
          key: const ValueKey('saving-up'),
          children: [
            SectionHead(title: l.bills_saveUp_heading),
            ...dividedRows(context, [for (final bill in saving) savingRow(bill)]),
          ],
        ),
      if (notDueRows.isNotEmpty || ended.isNotEmpty || retired.isNotEmpty)
        SectionCard(
          children: [
            SectionHead(title: l.bills_tab_notDueHeading),
            ...dividedRows(context, notDueRows),
            if (ended.isNotEmpty) ...[
              SectionHead(title: l.bills_endedHeading, level: 3),
              CardNote(l.bills_endedNote),
              for (final bill in ended)
                quietRow(
                  bill,
                  [
                    scheduleSaid(l, bill.schedule, locale, today: _today),
                    if (bill.endDate != null) l.bills_endedLine(context.date(bill.endDate!)),
                  ],
                  [
                    // Edit moves or removes the end date; nothing restores it, it was never retired.
                    if (canWrite) ...[
                      OutlinedButton(
                        onPressed: _busy == bill.id
                            ? null
                            : () => _openSheet(
                                BillSheet(
                                  bill: bill,
                                  categories: categories,
                                  accounts: accounts,
                                  currency: bill.currency,
                                  saveUpOffered: _saveUpOffered,
                                ),
                              ),
                        child: Text(l.common_edit, semanticsLabel: '${l.common_edit} ${bill.name}'),
                      ),
                      deleteButton(bill),
                    ],
                  ],
                ),
            ],
            if (retired.isNotEmpty) ...[
              SectionHead(title: l.bills_retiredHeading, level: 3),
              CardNote(l.bills_retiredNote),
              for (final bill in retired)
                quietRow(
                  bill,
                  [
                    scheduleSaid(l, bill.schedule, locale, today: _today),
                    if (bill.schedule.kind == ScheduleKind.oneTime) l.bills_kind_ONE_TIME,
                  ],
                  [
                    if (canWrite) ...[
                      OutlinedButton(
                        onPressed: _busy == bill.id
                            ? null
                            : () => _run(
                                bill.id,
                                bill.name,
                                () =>
                                    ref.read(billsWriterProvider).setBillActive(bill, active: true),
                                l.bills_restored,
                              ),
                        child: Text(
                          l.bills_restore,
                          semanticsLabel: '${l.bills_restore} ${bill.name}',
                        ),
                      ),
                      deleteButton(bill),
                    ],
                  ],
                ),
            ],
          ],
        ),
    ];
  }

  /// *Coming in*: each paycheck of the month by date, the sources with none this month, and the
  /// retired sources folded away.
  Widget _comingIn(
    BuildContext context,
    IncomeList income,
    bool canWrite,
    List<Account> accounts,
    String currency,
    VoidCallback addIncome,
  ) {
    final l = context.l10n;
    final locale = context.localeName;
    final today = CalendarDate.of(ref.read(clockProvider)());
    final rows = paycheckRows(income.content);
    final active = income.active;
    final quiet = [
      for (final source in active)
        if (source.paychecks.isEmpty) source,
    ];
    final retired = income.retired;
    void more(IncomeSource source, Paycheck? paycheck) =>
        _incomeMore(source, paycheck, accounts, currency, canWrite: canWrite);
    return SectionCard(
      children: [
        SectionHead(
          title: l.bills_tab_comingIn,
          action: canWrite
              ? OutlinedButton(
                  onPressed: addIncome,
                  child: Text(l.bills_tab_add, semanticsLabel: l.bills_tab_addPaycheck),
                )
              : null,
        ),
        if (active.isEmpty && rows.isEmpty) ...[
          const SizedBox(height: SpaceTokens.s2),
          Sentence(l.bills_income_emptyBody),
          const SizedBox(height: SpaceTokens.s2),
          if (canWrite)
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: FilledButton(onPressed: addIncome, child: Text(l.bills_income_addFirst)),
            )
          else
            CardNote(l.bills_emptyReadOnly),
        ] else ...[
          if (rows.isEmpty)
            CardNote(l.bills_tab_noPaychecks(_period.long(locale)))
          else
            ...dividedRows(context, [
              for (final (:source, :paycheck) in rows)
                MonthRow(
                  title: incomeLabel(context, source),
                  meta: _paycheckMeta(context, source, paycheck, today),
                  chips: [
                    // Ticked before receiving recorded or linked a deposit (#116).
                    if (paycheck.receivedWithoutDeposit)
                      StatusChip(tone: ChipTone.warning, label: l.bills_income_noDepositTag),
                  ],
                  figure: AmountText(
                    Money.fromWire(
                      paycheck.receivedAmount ?? paycheck.plannedAmount,
                      source.currency,
                    ),
                  ),
                  // A received paycheck shows its plan too only when they differ.
                  figureNote: paycheck.showsBothFigures
                      ? '${l.bills_income_plannedLabel} '
                            '${context.money(Money.fromWire(paycheck.plannedAmount, source.currency))}'
                      : null,
                  action: canWrite && !paycheck.received
                      ? RowAction(
                          label: l.bills_income_receive,
                          name: incomeLabel(context, source),
                          onPressed: _busy == _paycheckId(paycheck)
                              ? null
                              : () => _openSheet(
                                  ReceivePaycheckSheet(
                                    accountId: source.accountId,
                                    name: incomeLabel(context, source),
                                    currency: source.currency,
                                    paycheck: paycheck,
                                    accountName: source.accountName,
                                  ),
                                ),
                        )
                      : null,
                  onMore: () => more(source, paycheck),
                  moreLabel: l.bills_tab_moreFor(incomeLabel(context, source)),
                  busy: _busy == _paycheckId(paycheck) || _busy == source.id,
                ),
            ]),
          if (quiet.isNotEmpty) ...[
            SectionHead(title: l.bills_tab_noPaycheckHeading, level: 3),
            ...dividedRows(context, [
              for (final source in quiet)
                MonthRow(
                  title: incomeLabel(context, source),
                  meta: scheduleSaid(l, source.schedule, locale, today: _today),
                  figure: AmountText(Money.fromWire(source.amount, source.currency)),
                  onMore: () => more(source, null),
                  moreLabel: l.bills_tab_moreFor(incomeLabel(context, source)),
                  busy: _busy == source.id,
                ),
            ]),
          ],
        ],
        if (retired.isNotEmpty)
          FoldLine(
            title: l.bills_income_retiredHeading,
            children: [
              for (final source in retired)
                MonthRow(
                  title: incomeLabel(context, source),
                  muted: true,
                  meta: [
                    scheduleSaid(l, source.schedule, locale, today: _today),
                    // Its paychecks up to here still count, so a past month reads as it was.
                    if (source.endDate != null)
                      l.bills_income_endedOn(context.date(source.endDate!)),
                  ].join(' · '),
                  figure: AmountText(Money.fromWire(source.amount, source.currency)),
                  action: canWrite
                      ? OutlinedButton(
                          onPressed: _busy == source.id
                              ? null
                              : () => _run(
                                  source.id,
                                  incomeLabel(context, source),
                                  () => ref
                                      .read(billsWriterProvider)
                                      .setIncomeActive(source, active: true),
                                  l.bills_income_restored,
                                ),
                          child: Text(
                            l.bills_restore,
                            semanticsLabel: '${l.bills_restore} ${incomeLabel(context, source)}',
                          ),
                        )
                      : null,
                  busy: _busy == source.id,
                ),
            ],
          ),
      ],
    );
  }

  /// One fact: how late, else the debt it pays, else how often and when.
  String _dueMeta(BuildContext context, BillRow row, CalendarDate today) {
    final l = context.l10n;
    final (:bill, :occurrence) = row;
    if (occurrence.overdue) {
      final late = daysLate(occurrence.dueDate, today);
      return late == 1
          ? l.bills_tab_dayLate
          : l.bills_tab_daysLate(intl.NumberFormat.decimalPattern(context.localeName).format(late));
    }
    if (bill.debtName case final debt?) {
      final from = bill.paidFromAccountName;
      return from == null ? l.bills_tab_paysDebt(debt) : l.bills_tab_paysDebtFrom(debt, from);
    }
    // "Every Friday" for a weekly bill; the kind alone otherwise, as the date says the rest.
    final schedule = bill.schedule.kind == ScheduleKind.weekly
        ? scheduleSaid(l, bill.schedule, context.localeName, today: _today)
        : context.message(bill.schedule.kind.messageKey);
    return l.bills_tab_dueWhen(schedule, _when(context, occurrence.dueDate, today));
  }

  /// Who said it was paid: the bank's match, a card payment, or the household.
  String _paidMeta(BuildContext context, BillOccurrence occurrence) {
    final l = context.l10n;
    final date = _monthDay(context, paidOn(occurrence));
    if (occurrence.paidByCardPayment case final byCard?) {
      // It was not matched from a bank: a card payment settled it (#66).
      return l.bills_paidByCardPayment(context.date(byCard.date));
    }
    if (occurrence.statusSource == 'AUTO_MATCHED') {
      final account = occurrence.paidFromAccountName;
      return account == null
          ? l.bills_tab_matchedNoAccount(date)
          : l.bills_tab_matched(date, account);
    }
    return l.bills_tab_recorded(date);
  }

  String _paycheckMeta(
    BuildContext context,
    IncomeSource source,
    Paycheck paycheck,
    CalendarDate today,
  ) {
    final l = context.l10n;
    if (paycheck.received) return l.bills_tab_received(_monthDay(context, paycheck.payDate));
    final when = _when(context, paycheck.payDate, today);
    final account = source.accountName;
    return account == null
        ? l.bills_tab_expectedNoAccount(when)
        : l.bills_tab_expected(when, account);
  }

  String _when(BuildContext context, CalendarDate date, CalendarDate today) =>
      switch (nearDay(date, today)) {
        NearDay.today => context.l10n.bills_tab_today,
        NearDay.tomorrow => context.l10n.bills_tab_tomorrow,
        NearDay.date => _monthDay(context, date),
      };

  /// "Aug 3" — or "3 Aug" — in the reader's locale.
  String _monthDay(BuildContext context, CalendarDate date) =>
      intl.DateFormat.MMMd(context.localeName)
          .format(DateTime.utc(date.year, date.month, date.day));

  /// A bill row's *More*: what the bill and the occurrence are, one fact a line, then every
  /// correction to the occurrence and the bill's own controls. A `VIEWER` reads the facts and the
  /// amount history and is offered nothing that writes. Each choice calls the endpoint and body it
  /// always has.
  Future<void> _billMore(
    Bill bill,
    BillOccurrence? occurrence,
    List<Category> categories,
    List<Account> accounts, {
    required bool canWrite,
  }) async {
    final l = context.l10n;
    final locale = context.localeName;
    final o = occurrence;
    final picker = ref.read(planLinkSupportProvider).billPicker;
    final facts = <String>[
      scheduleSaid(l, bill.schedule, locale, today: _today),
      if (bill.schedule.kind == ScheduleKind.oneTime) l.bills_kind_ONE_TIME,
      if (o != null) ...[
        // A figure somebody asserted is never shown as one the app inferred.
        if (o.recorded && !o.skippedBeforeStart) context.message(o.sourceKey),
        if (o.paidDate != null) '${l.bills_paidOnLabel} ${context.date(o.paidDate!)}',
        // A start date never removes a record; it says so instead. Nor does an end date (#85).
        if (o.beforeStart && bill.startDate != null && !o.skippedBeforeStart)
          l.bills_beforeStart(context.date(bill.startDate!)),
        if (o.afterEnd && bill.endDate != null) l.bills_afterEnd(context.date(bill.endDate!)),
      ],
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
      // A change already scheduled (ADR-0056); the amount on the row is today's.
      if (bill.nextTermsChange != null)
        l.terms_bill_changesFrom(context.date(bill.nextTermsChange!)),
    ];
    final choices = <MoreChoice<_Pick>>[
      if (canWrite) ...[
        if (o != null) ...[
          // Reachable, but not competing with the chip that says it does not apply.
          if (o.status == OccurrenceStatus.skipped)
            MoreChoice(const _Pick(_Do.markPaid), BoIcons.check, l.bills_markPaid),
          // Paid and nothing records it (#115): a way to link one.
          if (o.paidWithoutTransaction && picker)
            MoreChoice(const _Pick(_Do.linkTransaction), BoIcons.link, l.bills_linkATransaction),
          MoreChoice(const _Pick(_Do.otherAmount), BoIcons.pencil, l.bills_otherAmount),
          // The account can be changed before it is recorded (#115).
          if (o.status == OccurrenceStatus.due)
            MoreChoice(const _Pick(_Do.paidFrom), BoIcons.wallet, l.bills_paidFromOther),
          // Link money already in the ledger rather than record a second payment. Not on a server
          // that has no such picker; the server authorizes either way.
          if (o.status == OccurrenceStatus.due && picker)
            MoreChoice(const _Pick(_Do.useTransaction), BoIcons.link, l.bills_useTransaction),
          if (o.status != OccurrenceStatus.skipped)
            MoreChoice(const _Pick(_Do.skip), BoIcons.x, l.bills_skip),
          if (o.status != OccurrenceStatus.due)
            MoreChoice(const _Pick(_Do.markDue), BoIcons.undo, l.bills_markDue),
          // Only on a recorded one: there is nothing to forget about a projection.
          if (o.recorded)
            MoreChoice(const _Pick(_Do.forget), BoIcons.trash, l.bills_forget, danger: true),
        ],
        MoreChoice(const _Pick(_Do.edit), BoIcons.pencil, l.common_edit),
        // Irregular bills project nothing: recording against a date brings one into being.
        if (bill.schedule.kind == ScheduleKind.irregular && o != null)
          MoreChoice(const _Pick(_Do.recordPayment), BoIcons.plus, l.bills_recordPayment),
        MoreChoice(const _Pick(_Do.retire), BoIcons.flag, l.bills_retire),
        MoreChoice(const _Pick(_Do.delete), BoIcons.trash, l.common_delete, danger: true),
      ] else
        // A VIEWER reads the history and has nothing to edit (ADR-0056).
        MoreChoice(const _Pick(_Do.history), BoIcons.chart, l.terms_bill_open, writes: false),
    ];
    final pick = await showBoSheet<_Pick>(
      context,
      label: l.bills_tab_moreFor(bill.name),
      // The facts and the corrections together are long: most of them in view at once. A VIEWER's
      // has one choice, and keeps the usual height.
      initialHeight: canWrite ? 0.75 : 0.6,
      builder: (sheet, controller) => MoreSheetBody<_Pick>(
        controller: controller,
        heading: o == null ? bill.name : '${bill.name} · ${sheet.date(o.dueDate)}',
        facts: facts,
        extra: [
          if (o != null && o.transactionId != null && o.paidFromAccountName != null)
            // Opens the transaction that paid it, in its account.
            Gutter(
              child: Align(
                alignment: AlignmentDirectional.centerStart,
                child: TextButton.icon(
                  onPressed: () => Navigator.of(sheet).pop(const _Pick(_Do.openTransaction)),
                  icon: const BoIcon(BoIcons.receipt, size: SpaceTokens.s5),
                  label: Text(l.moneyFlow_paidFrom(o.paidFromAccountName!)),
                ),
              ),
            ),
          for (final mapping in bill.mappings)
            Gutter(
              child: _MappingLine(
                bill: bill,
                mapping: mapping,
                canWrite: canWrite,
                busy: _busy != null,
                onUnmap: () => Navigator.of(sheet).pop(_Pick(_Do.unmap, mapping: mapping)),
              ),
            ),
        ],
        choices: choices,
      ),
    );
    if (pick == null || !mounted) return;
    final writer = ref.read(billsWriterProvider);
    switch (pick.kind) {
      case _Do.markPaid:
        await _markPaid(bill, o!);
      case _Do.otherAmount:
        await _openSheet(RecordPaymentSheet(bill: bill, occurrence: o));
      case _Do.paidFrom:
        await _openSheet(MarkPaidSheet(bill: bill, occurrence: o!));
      case _Do.useTransaction || _Do.linkTransaction:
        await _openSheet(UseTransactionSheet(bill: bill, occurrence: o!));
      case _Do.skip:
        await _run(
          _rowId(o!),
          bill.name,
          () => writer.record(bill.id, o.dueDate, statusBody(OccurrenceStatus.skipped)),
          l.bills_skipped,
        );
      case _Do.markDue:
        await _run(
          _rowId(o!),
          bill.name,
          () => writer.record(bill.id, o.dueDate, statusBody(OccurrenceStatus.due)),
          l.bills_markedDue,
        );
      case _Do.forget:
        await _forget(bill, o!);
      case _Do.edit:
        await _openSheet(
          BillSheet(
            bill: bill,
            categories: categories,
            accounts: accounts,
            currency: bill.currency,
            saveUpOffered: _saveUpOffered,
          ),
        );
      case _Do.recordPayment:
        await _openSheet(RecordPaymentSheet(bill: bill));
      case _Do.retire:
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
            () => writer.setBillActive(bill, active: false),
            l.bills_retired,
          );
        }
      case _Do.delete:
        await _deleteBill(bill);
      case _Do.history:
        await _openHistory(bill);
      case _Do.unmap:
        final mapping = pick.mapping!;
        await _run(
          mapping.ruleId,
          bill.name,
          () => writer.unmap(mapping),
          l.checkIn_mapping_removed,
        );
      case _Do.openTransaction:
        ref.read(ledgerFocusProvider.notifier).transaction = o!.transactionId;
        context.go(Routes.transactions);
    }
  }

  /// *Forget* asks first, and says what goes with it: the transaction it recorded, and a debt
  /// payment logged with it (#113).
  Future<void> _forget(Bill bill, BillOccurrence occurrence) async {
    final l = context.l10n;
    if (_offline()) return;
    final account = occurrence.paidFromAccountName;
    final forgets = occurrence.recordedTransaction && account != null
        ? l.bills_forgetRecordedMessage(account)
        : l.bills_forgetMessage;
    final debt = bill.debtName;
    final confirmed = await confirmAction(
      context,
      heading: l.bills_forgetHeading,
      // Forgetting is the absence of an assertion, not an assertion that it is due.
      message: debt == null ? forgets : '$forgets ${l.bills_forgetDebtNote(debt)}',
      action: l.bills_forget,
      destructive: true,
    );
    if (confirmed) {
      await _run(
        _rowId(occurrence),
        bill.name,
        () => ref.read(billsWriterProvider).forget(bill.id, occurrence.dueDate),
        l.bills_forgotten,
      );
    }
  }

  /// A paycheck's or a source's *More*: what the source is, one fact a line, then Undo for a
  /// received paycheck and the source's own controls. A `VIEWER` reads the facts only.
  Future<void> _incomeMore(
    IncomeSource source,
    Paycheck? paycheck,
    List<Account> accounts,
    String currency, {
    required bool canWrite,
  }) async {
    final l = context.l10n;
    final locale = context.localeName;
    final label = incomeLabel(context, source);
    final numbers = intl.NumberFormat.decimalPattern(locale);
    String money(String wire) => context.money(Money.fromWire(wire, source.currency));
    final facts = <String>[
      // The date's own figures first: what this paycheck plans, and what arrived, may differ from
      // the source's usual amount (a dated change of pay), and they are what Change opens on.
      if (paycheck != null) '${l.bills_income_plannedLabel} ${money(paycheck.plannedAmount)}',
      if (paycheck?.receivedAmount case final received?)
        '${l.bills_income_receivedLabel} ${money(received)}',
      scheduleSaid(l, source.schedule, locale, today: _today),
      if (source.schedule.kind == ScheduleKind.oneTime) l.bills_kind_ONE_TIME,
      // A fortnightly wage lands two or three times: that is the month the household has.
      if (source.dates.length == 1)
        l.bills_income_arrivalsOne
      else
        l.bills_income_arrivals(numbers.format(source.dates.length)),
      // A source's "Expected this month" is a line here (phase 5a).
      '${l.bills_income_total} ${money(source.expectedForPeriod)}',
      '${l.bills_income_eachLabel} ${_each(context, source)}',
      if (source.hourly)
        l.bills_income_hourlyTerms(
          context.money(Money.fromWire(source.hourlyRate!, source.currency)),
          trimAmount(source.minHours!),
          trimAmount(source.maxHours!),
        ),
      if (source.startDate != null) l.bills_income_startsOn(context.date(source.startDate!)),
      if (source.endDate != null) l.bills_income_endedOn(context.date(source.endDate!)),
      if (paycheck != null && paycheck.recordedTransaction && source.accountName != null)
        l.bills_income_inAccount(source.accountName!)
      else
        ?source.accountName,
      context.message(source.truthKey),
    ];
    final choices = <MoreChoice<_IncomeDo>>[
      if (canWrite) ...[
        if (paycheck != null && paycheck.received) ...[
          // What arrived on this date, opened on what was recorded (ADR-0045: a recorded deposit
          // follows the amount).
          MoreChoice(_IncomeDo.changeReceived, BoIcons.pencil, l.bills_income_changeReceived),
          // Reversible by tapping Received again, so it is not asked about first.
          MoreChoice(_IncomeDo.undo, BoIcons.undo, l.bills_income_undo),
        ] else if (paycheck != null && source.active && !source.hourly)
          // This date's plan figure, opened on it rather than on the source's usual amount.
          MoreChoice(_IncomeDo.changePlanned, BoIcons.pencil, l.bills_income_changePlanned),
        if (source.active) ...[
          // From a paycheck's More, Edit is the whole source, so it says so.
          MoreChoice(
            _IncomeDo.edit,
            BoIcons.pencil,
            paycheck == null ? l.common_edit : l.bills_income_editSchedule,
          ),
          MoreChoice(_IncomeDo.retire, BoIcons.flag, l.bills_retire),
          MoreChoice(_IncomeDo.delete, BoIcons.trash, l.common_delete, danger: true),
        ] else
          MoreChoice(_IncomeDo.restore, BoIcons.undo, l.bills_restore),
      ],
    ];
    final choice = await showBoSheet<_IncomeDo>(
      context,
      label: l.bills_tab_moreFor(label),
      builder: (sheet, controller) => MoreSheetBody<_IncomeDo>(
        controller: controller,
        heading: paycheck == null ? label : '$label · ${sheet.date(paycheck.payDate)}',
        facts: facts,
        choices: choices,
      ),
    );
    if (choice == null || !mounted) return;
    final writer = ref.read(billsWriterProvider);
    switch (choice) {
      case _IncomeDo.changeReceived:
        await _openSheet(
          ReceivePaycheckSheet(
            accountId: source.accountId,
            name: label,
            currency: source.currency,
            paycheck: paycheck!,
            accountName: source.accountName,
          ),
        );
      case _IncomeDo.changePlanned:
        await _openSheet(PlannedPaycheckSheet(name: label, source: source, paycheck: paycheck!));
      case _IncomeDo.undo:
        await _run(
          _paycheckId(paycheck!),
          label,
          () => writer.undoReceipt(source.id, paycheck.payDate),
          l.bills_income_undone,
        );
      case _IncomeDo.edit:
        await _openSheet(IncomeSheet(source: source, accounts: accounts, currency: currency));
      case _IncomeDo.retire:
        // Asks for the last day it counts: its paychecks up to then keep counting (ADR-0044).
        await _openSheet(RetireIncomeSheet(source: source));
      case _IncomeDo.delete:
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
      case _IncomeDo.restore:
        await _run(
          source.id,
          label,
          () => writer.setIncomeActive(source, active: true),
          l.bills_income_restored,
        );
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
}

/// A paycheck is identified by its source and pay date, as an occurrence is (ADR-0044).
String _paycheckId(Paycheck paycheck) => '${paycheck.incomeSourceId}:${paycheck.payDate.iso}';

/// "Electricity — That needs a connection": which row a failure was about, as the web says it.
String _subjected(String? subject, String message) =>
    subject == null ? message : '$subject — $message';

/// An occurrence has no id: its bill and its due date are what identify it.
String _rowId(BillOccurrence o) => '${o.billId}:${o.dueDate.iso}';

/// What arrives each time: one figure, or a range low end first for hourly pay.
String _each(BuildContext context, IncomeSource source) {
  final low = context.money(Money.fromWire(source.amount, source.currency));
  final high = source.maxAmount;
  return high == null
      ? low
      : context.l10n.bills_income_range(low, context.money(Money.fromWire(high, source.currency)));
}

/// What a bill row's *More* was asked to do.
enum _Do {
  markPaid,
  paidFrom,
  otherAmount,
  useTransaction,
  linkTransaction,
  skip,
  markDue,
  forget,
  edit,
  recordPayment,
  retire,
  delete,
  history,
  unmap,
  openTransaction,
}

final class _Pick {
  const _Pick(this.kind, {this.mapping});

  final _Do kind;

  /// The charge rule an *Unmap* is about.
  final BillMapping? mapping;
}

/// What an income row's *More* was asked to do.
enum _IncomeDo { changeReceived, changePlanned, undo, edit, retire, delete, restore }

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
    return Wrap(
      spacing: SpaceTokens.s2,
      runSpacing: SpaceTokens.s1,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        StatusChip(tone: ChipTone.bank, label: l.checkIn_mapping_label),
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
            child: Text(
              l.checkIn_mapping_unmap,
              semanticsLabel: '${l.checkIn_mapping_unmap} ${mapping.payeeName}',
            ),
          ),
      ],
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
                style: text.bodyMedium?.copyWith(color: context.colors.ink2),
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
