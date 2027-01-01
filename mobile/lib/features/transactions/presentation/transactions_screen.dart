import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/routing/router.dart';
import 'package:nightjar/core/session/last_account.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/accounts/data/cards.dart' show cardPaymentsUnsupportedProvider;
import 'package:nightjar/features/accounts/domain/card_payment.dart' show isOpenCard;
import 'package:nightjar/features/accounts/presentation/pay_a_card_sheet.dart';
import 'package:nightjar/features/assets/data/moves_repository.dart';
import 'package:nightjar/features/bank/data/bank_pairs_repository.dart';
import 'package:nightjar/features/bank/data/bank_repository.dart';
import 'package:nightjar/features/bank/domain/sync_summary.dart';
import 'package:nightjar/features/bank/presentation/bank_check_text.dart' show syncLineText;
import 'package:nightjar/features/bills/data/statement_names.dart';
import 'package:nightjar/features/categories/data/categories.dart';
import 'package:nightjar/features/tags/data/tags.dart';
import 'package:nightjar/features/transactions/data/plan_link_repository.dart';
import 'package:nightjar/features/transactions/data/transactions_repository.dart';
import 'package:nightjar/features/transactions/domain/timeline.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/features/transactions/presentation/balance_correction_note_sheet.dart';
import 'package:nightjar/features/transactions/presentation/delete_message.dart';
import 'package:nightjar/features/transactions/presentation/investment_move_sheet.dart';
import 'package:nightjar/features/transactions/presentation/ledger_focus.dart';
import 'package:nightjar/features/transactions/presentation/ledger_row.dart';
import 'package:nightjar/features/transactions/presentation/pair_sheet.dart';
import 'package:nightjar/features/transactions/presentation/plan_link_section.dart';
import 'package:nightjar/features/transactions/presentation/put_in_envelope_sheet.dart';
import 'package:nightjar/features/transactions/presentation/transaction_detail_sheet.dart';
import 'package:nightjar/features/transactions/presentation/transaction_sheet.dart';
import 'package:nightjar/features/transactions/presentation/transfer_sheet.dart';
import 'package:nightjar/shared/widgets/mascot_note.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart' show openSheet;
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/write_failure.dart';

/// The ledger: what actually happened to the household's money (transactions.md, transfers.md).
///
/// **The reference feature for phase 2** — every pattern a screen needs is here once: a
/// cache-first read per query ([ledgerProvider]), the stale label, the role deciding what is
/// offered (never what is allowed), writes refused offline, a write's errors from their code, a
/// `409` that re-reads, and the screens refreshing after a write rather than this one patching a
/// figure. See mobile/README.md.
///
/// The redesign (transactions.md, Redesign (A)): one timeline of day cards, newest first, a month
/// at a time; one chip per row; a tap opens the detail sheet, whose rows are where the old row
/// buttons went. A `VIEWER` opens the same sheet with nothing to press.
///
/// The rules it keeps, as the web's ledger does:
/// - **Nothing is totalled across currencies.** The tag total is the server's; there is no
///   addition here.
/// - **"Needs a category" is a filter you can stand in**, separate from the category filter.
/// - **A transfer is one thing with two rows.** Both legs show; Edit, Split and Delete act on the
///   pair through its group id, and a leg with none offers nothing.
/// - **A `VIEWER` sees no write control** at all. The API refuses one regardless.
/// - **A row says what it fulfils in the plan**, and spending that fulfils nothing can be put in
///   an envelope. A plan item's "Paid from …" opens here on that transaction's account and day.
class TransactionsScreen extends ConsumerStatefulWidget {
  const TransactionsScreen({this.add = false, this.addTo, super.key});

  /// Opened by the shell's + button (`?do=add`): record a transaction once the accounts are in.
  final bool add;

  /// `?accountId=` with `?do=add`, from Accounts' *Add spending*: the form opens on that account,
  /// and the ledger on it. Honoured only when it names one of the household's open accounts.
  final String? addTo;

  @override
  ConsumerState<TransactionsScreen> createState() => _TransactionsScreenState();
}

/// The first and last day of [date]'s month.
(CalendarDate, CalendarDate) monthOf(CalendarDate date) => (
  CalendarDate(date.year, date.month, 1),
  CalendarDate(date.year, date.month, DateTime.utc(date.year, date.month + 1, 0).day),
);

/// The month [query] covers whole, or null when its dates are anything else.
CalendarDate? wholeMonthOf(LedgerQuery query) {
  final from = query.from;
  final to = query.to;
  if (from == null || to == null || from.day != 1) return null;
  final (_, last) = monthOf(from);
  return to == last ? from : null;
}

/// The first month of [query] when its dates are whole months back to back (one or more), else
/// null: what the end line names, and what **Show July** adds the month before to.
CalendarDate? firstWholeMonthOf(LedgerQuery query) {
  final from = query.from;
  final to = query.to;
  if (from == null || to == null || from.day != 1 || to.compareTo(from) < 0) return null;
  final (_, last) = monthOf(to);
  return to == last ? from : null;
}

class _TransactionsScreenState extends ConsumerState<TransactionsScreen> {
  late LedgerQuery _query = _monthQuery(_today);
  final _search = TextEditingController();

  /// Pages read so far: Show more reads the next one and keeps the ones above it.
  int _pages = 1;
  String? _notice;
  String? _actionError;

  /// The + button's request has been answered; cleared once the address no longer asks.
  bool _added = false;

  @override
  void didUpdateWidget(TransactionsScreen old) {
    super.didUpdateWidget(old);
    if (!widget.add) _added = false;
  }

  CalendarDate get _today => CalendarDate.of(ref.read(clockProvider)());

  /// The month in view by default, first day to last.
  static LedgerQuery _monthQuery(CalendarDate inMonth) {
    final (first, last) = monthOf(inMonth);
    return LedgerQuery(from: first, to: last);
  }

  LedgerQuery get _default => _monthQuery(_today);

  /// Rows this view has shown as New (#184, rule 33d). They stay marked here after the mark has
  /// moved past them, so a refresh does not take the marker away from under the reader.
  final Set<String> _shownNew = {};

  /// The newest `createdAt` the New mark was moved to, or is being moved to, from this view.
  String? _seenThrough;

  /// The ledger answer last noted, so each load is noted once however often the screen builds.
  Ledger? _noted;

  @override
  void initState() {
    super.initState();
    // Opened on a filter (a tag's count, Needs you's "Sort them"): start on it, rather than
    // reading the whole ledger first.
    _query = ref.read(ledgerFilterFocusProvider) ?? _query;
    // Asked for before this screen was first built: shown once it is.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) unawaited(_focus(ref.read(ledgerFocusProvider)));
      if (mounted) _focusFilter(ref.read(ledgerFilterFocusProvider));
    });
  }

  /// Notes the page's New rows and, once per load that shows newer ones, moves this member's mark
  /// to the newest one's `createdAt` (rule 33d). Never blocks the list, and a failure is ignored:
  /// the next load tries again.
  void _noteNew(Ledger page) {
    // Once per answer: a rebuild of the same page is not a new load.
    if (identical(page, _noted)) return;
    _noted = page;
    String? newest;
    DateTime? newestAt;
    for (final row in page.content) {
      if (!row.newFromBank) continue;
      _shownNew.add(row.id);
      final at = row.createdAt == null ? null : DateTime.tryParse(row.createdAt!);
      if (at != null && (newestAt == null || at.isAfter(newestAt))) {
        newest = row.createdAt;
        newestAt = at;
      }
    }
    if (newest == null || newestAt == null) return;
    final sent = _seenThrough == null ? null : DateTime.tryParse(_seenThrough!);
    if (sent != null && !newestAt.isAfter(sent)) return;
    final before = _seenThrough;
    _seenThrough = newest;
    final through = newest;
    WidgetsBinding.instance.addPostFrameCallback((_) => unawaited(_markSeen(through, before)));
  }

  Future<void> _markSeen(String through, String? before) async {
    try {
      await ref.read(bankWriterProvider).markSeen(through);
      // The accounts' status lines no longer count these as new.
      if (mounted) unawaited(ref.read(accountsProvider.notifier).refresh());
    } on Object {
      if (mounted && _seenThrough == through) _seenThrough = before;
    }
  }

  @override
  void dispose() {
    _search.dispose();
    super.dispose();
  }

  /// Opens the ledger on [transactionId]'s account and day, so it is the row in front of the
  /// person. Read from the server, not guessed from the plan item: the transaction is the record.
  Future<void> _focus(String? transactionId) async {
    if (transactionId == null) return;
    ref.read(ledgerFocusProvider.notifier).transaction = null;
    try {
      final shown = await ref.read(transactionsWriterProvider).get(transactionId);
      if (!mounted) return;
      _search.clear();
      _filter(LedgerQuery(accountId: shown.accountId, from: shown.date, to: shown.date));
    } on AppError catch (error) {
      if (mounted) setState(() => _actionError = context.errorMessage(error));
    }
  }

  /// Opens the ledger filtered by [filter] alone, as the web's `/transactions?tagId=` does.
  void _focusFilter(LedgerQuery? filter) {
    if (filter == null) return;
    ref.read(ledgerFilterFocusProvider.notifier).filter = null;
    _search.clear();
    _filter(filter);
  }

  void _filter(LedgerQuery next) => setState(() {
    _query = next.copyWith(page: 0);
    _pages = 1;
    _notice = null;
  });

  /// "Needs a category" is the whole queue, so it drops the dates; turned off, the month returns.
  void _toggleUncategorised(bool on) {
    final (first, last) = monthOf(_today);
    _filter(
      _query.copyWith(
        uncategorised: on,
        categoryId: on ? () => null : null,
        from: () => on ? null : first,
        to: () => on ? null : last,
      ),
    );
  }

  void _said(String? notice) {
    if (notice != null && mounted) {
      setState(() {
        _notice = notice;
        _actionError = null;
      });
    }
  }

  Future<void> _run(Future<void> Function() action, String notice) async {
    setState(() {
      _actionError = null;
      _notice = null;
    });
    try {
      await action();
      _said(notice);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _actionError = writeFailureText(context, ref, error));
    }
  }

  Future<void> _openFilters(List<Category> categories) async {
    final next = await showModalBottomSheet<LedgerQuery>(
      useRootNavigator: true,
      context: context,
      isScrollControlled: true,
      builder: (_) => _FilterSheet(query: _query, categories: categories, cleared: _default),
    );
    if (next != null) _filter(next);
  }

  Future<void> _chooseMonth() async {
    final today = _today;
    final picked = await showModalBottomSheet<_MonthChoice>(
      useRootNavigator: true,
      context: context,
      isScrollControlled: true,
      builder: (_) => _MonthSheet(today: today, current: wholeMonthOf(_query)),
    );
    if (picked == null) return;
    final month = picked.month;
    if (month == null) {
      _filter(_query.copyWith(from: () => null, to: () => null));
    } else {
      final (first, last) = monthOf(month);
      _filter(_query.copyWith(from: () => first, to: () => last, uncategorised: false));
    }
  }

  Future<void> _open(
    Transaction row,
    Transaction? partner,
    List<Account> accounts,
    List<Category> categories,
    List<Transaction> ledger,
  ) async {
    final l = context.l10n;
    final writer = ref.read(transactionsWriterProvider);
    final role = ref.read(signedInProvider)?.membership?.role;
    final base = ref.read(signedInProvider)?.membership?.baseCurrency ?? '';
    Account? account;
    for (final a in accounts) {
      if (a.id == row.accountId) account = a;
    }
    final choice = await showTransactionDetail(
      context,
      row: row,
      partner: partner,
      account: account,
      canWrite: role?.canWrite ?? false,
      online: canWriteNowFrom(ref),
      baseCurrency: base,
      planLinks: ref.read(planLinkSupportProvider).candidates,
      waitingAskFrom: ref.read(bankPairsProvider).data?.waitingAskFrom[row.id],
    );
    if (choice == null || !mounted) return;
    switch (choice.action) {
      case RowAction.fileUnder:
        final categoryId = choice.categoryId;
        if (categoryId == null) return;
        await _run(() => writer.fileUnder(row, categoryId), l.transactions_updated);
      case RowAction.edit || RowAction.categorise:
        _said(
          await showTransactionSheet(
            context,
            accounts: accounts,
            categories: categories,
            editing: row,
          ),
        );
      case RowAction.editNote:
        _said(await openSheet(context, BalanceCorrectionNoteSheet(transaction: row)));
      case RowAction.pair:
        _said(await showPairSheet(context, row: row, ledger: ledger));
      case RowAction.putInEnvelope:
        _said(await openSheet(context, PutInEnvelopeSheet(transaction: row)));
      case RowAction.moveInvestment:
        _said(await openSheet(context, InvestmentMoveSheet(transaction: row)));
      case RowAction.unfileInvestment:
        await _run(() => ref.read(movesWriterProvider).unfile(row.id), l.moves_unfiled);
      case RowAction.linkToPlan:
        _said(await openSheet(context, PlanLinkSheet(transaction: row)));
      case RowAction.markCleared:
        await _run(() => writer.markCleared(row), l.transactions_markClearedDone);
      case RowAction.delete:
        final message = await deleteMessageFor(context, ref, row);
        if (!mounted) return;
        final confirmed = await confirmAction(
          context,
          heading: l.transactions_deleteHeading,
          message: message,
          action: l.common_delete,
          destructive: true,
        );
        if (confirmed) await _run(() => writer.delete(row), l.transactions_deleted);
      case RowAction.editTransfer:
        final id = row.actionableTransferId;
        if (id == null) return;
        try {
          final transfer = await writer.transfer(id);
          if (!mounted) return;
          _said(await showTransferSheet(context, accounts: accounts, editing: transfer));
        } on AppError catch (error) {
          if (mounted) setState(() => _actionError = writeFailureText(context, ref, error));
        }
      case RowAction.split:
        final id = row.actionableTransferId;
        if (id == null) return;
        try {
          final transfer = await writer.transfer(id);
          if (!mounted) return;
          final confirmed = await confirmAction(
            context,
            heading: l.pairing_splitHeading,
            message: l.pairing_splitMessage,
            action: l.pairing_split,
          );
          if (confirmed) await _run(() => writer.split(transfer), l.pairing_splitDone);
        } on AppError catch (error) {
          if (mounted) setState(() => _actionError = writeFailureText(context, ref, error));
        }
      case RowAction.deleteTransfer:
        final id = row.actionableTransferId;
        if (id == null) return;
        final confirmed = await confirmAction(
          context,
          heading: l.transfers_deleteHeading,
          message: [
            l.transfers_deleteMessage,
            if (accounts.any((a) => a.bank != null)) l.bank_undoKeepsBankRows,
          ].join(' '),
          action: l.common_delete,
          destructive: true,
        );
        if (confirmed) await _run(() => writer.deleteTransfer(id), l.transfers_deleted);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final role = ref.watch(signedInProvider)?.membership?.role;
    final canWrite = role?.canWrite ?? false;
    final online = canWriteNow(ref);
    final today = CalendarDate.of(ref.watch(clockProvider)());
    final first = ref.watch(ledgerProvider(_query));
    final accountsSnapshot = ref.watch(accountsProvider);
    final categoriesSnapshot = ref.watch(categoriesProvider);
    final accounts = accountsSnapshot.data ?? const <Account>[];
    final categories = categoriesSnapshot.data ?? const <Category>[];
    final open = accounts.where((a) => !a.archived).toList();
    // What each row's chip is asked from: read-only, and absent on a server that has none.
    final signals = RowSignals.from(
      ref.watch(billMatchesProvider).data,
      ref.watch(bankQuestionsProvider).data,
      ref.watch(bankPairsProvider).data,
    );
    // The whole queue, whatever else is filtered: what the chip and the mascot note count.
    final unfiled = ref
        .watch(ledgerProvider(const LedgerQuery(uncategorised: true)))
        .data
        ?.totalElements;
    ref.listen<String?>(ledgerFocusProvider, (_, next) => unawaited(_focus(next)));
    ref.listen<LedgerQuery?>(ledgerFilterFocusProvider, (_, next) => _focusFilter(next));
    // Only a fresh answer: a cached copy's flags are from when it was cached.
    if (first.data case final Ledger page when !first.loading && first.error == null) {
      _noteNew(page);
    }
    // A new transaction opens on the filtered account, else the one this person recorded
    // against last on this phone.
    ref.watch(lastAccountProvider);
    final remembered = ref.read(lastAccountProvider.notifier).pick(AccountAction.transaction, [
      for (final a in open) a.id,
    ]);
    final defaultAccountId = _query.accountId ?? (remembered.isEmpty ? null : remembered);
    Account? selected;
    for (final a in accounts) {
      if (a.id == _query.accountId) selected = a;
    }
    final month = wholeMonthOf(_query);
    final firstMonth = firstWholeMonthOf(_query);
    final isDefault = _query == _monthQuery(today);

    Future<void> addSpending({String? on}) async => _said(
      await showTransactionSheet(
        context,
        accounts: accounts,
        categories: categories,
        defaultAccountId: on ?? defaultAccountId,
      ),
    );

    if (widget.add && !_added && accountsSnapshot.data != null) {
      _added = true;
      WidgetsBinding.instance.addPostFrameCallback((_) async {
        if (!mounted) return;
        // Dropped from the address at once, so Back or a rebuild never opens it again.
        context.go(Routes.transactions);
        if (!canWrite || open.isEmpty) return;
        final asked = widget.addTo;
        final onAsked = asked != null && open.any((a) => a.id == asked);
        if (onAsked) _filter(LedgerQuery(accountId: asked));
        if (!online) {
          setState(() => _actionError = writesOffNow(context, ref));
          return;
        }
        await addSpending(on: onAsked ? asked : null);
      });
    }

    final canMove = canWrite && open.length >= 2;
    // One account's money into one to five cards: still a transfer, never spending (#66). Not
    // offered on a server that has no such route; the server authorizes either way.
    final canPayCard =
        canWrite && accounts.any(isOpenCard) && !ref.watch(cardPaymentsUnsupportedProvider);

    return Screen(
      title: l.transactions_title,
      onRefresh: () => Future.wait([
        for (var i = 0; i < _pages; i++)
          ref.read(ledgerProvider(_query.copyWith(page: i)).notifier).refresh(),
        ref.read(accountsProvider.notifier).refresh(),
      ]),
      actions: [
        // A VIEWER is offered none of the three, so no menu at all rather than an empty one.
        if (canWrite)
          PopupMenuButton<_Menu>(
            tooltip: l.transactions_moreActions,
            icon: const Icon(Icons.more_horiz),
            onSelected: (choice) async {
              if (choice == _Menu.importFile) {
                context.go('/more/import');
                return;
              }
              if (!online) {
                setState(() => _actionError = writesOffNow(context, ref));
                return;
              }
              switch (choice) {
                case _Menu.move:
                  _said(await showTransferSheet(context, accounts: accounts));
                case _Menu.payCard:
                  _said(await showPayACardSheet(context));
                case _Menu.importFile:
                  break;
              }
            },
            itemBuilder: (_) => [
              if (canMove) PopupMenuItem(value: _Menu.move, child: Text(l.transfers_move)),
              if (canPayCard) PopupMenuItem(value: _Menu.payCard, child: Text(l.cardPay_action)),
              if (canWrite)
                PopupMenuItem(value: _Menu.importFile, child: Text(l.transactions_importFile)),
            ],
          ),
      ],
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.transactions_lede),
          if (syncSummary(accounts) case final SyncSummary sync)
            _SyncLine(sync, now: ref.watch(clockProvider)()),
          Gutter(
            child: TextField(
              controller: _search,
              textInputAction: TextInputAction.search,
              decoration: InputDecoration(
                hintText: l.transactions_searchPlaceholder,
                labelText: l.transactions_search,
                prefixIcon: const Icon(Icons.search),
              ),
              onSubmitted: (value) => _filter(
                _query.copyWith(search: () => value.trim().isEmpty ? null : value.trim()),
              ),
            ),
          ),
          // The filter chips: one line that scrolls sideways rather than wrapping into a wall.
          SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s4),
            child: Row(
              children: [
                _Gap(
                  FilterChip(
                    label: Text(
                      unfiled == null
                          ? l.transactions_needsCategoryFilter
                          : l.transactions_filter_needsCategory('$unfiled'),
                    ),
                    selected: _query.uncategorised,
                    onSelected: _toggleUncategorised,
                  ),
                ),
                // Drawn only where the ledger answers with day totals: a server older than 0.9.0
                // would ignore `source` and show every row under a chip that says otherwise.
                if (first.data?.dayTotals != null)
                  for (final (source, label) in [
                    (LedgerSource.bank, l.transactions_filter_fromBank),
                    (LedgerSource.hand, l.transactions_filter_byHand),
                  ])
                    _Gap(
                      FilterChip(
                        label: Text(label),
                        selected: _query.source == source,
                        // One or the other: choosing one turns the other off.
                        onSelected: (on) =>
                            _filter(_query.copyWith(source: () => on ? source : null)),
                      ),
                    ),
                // New from your bank (#184): offered once an account is linked.
                if (_query.newFromBank || accounts.any((a) => a.bank != null))
                  _Gap(
                    FilterChip(
                      label: Text(l.transactions_newFromBank_filter),
                      selected: _query.newFromBank,
                      onSelected: (on) => _filter(_query.copyWith(newFromBank: on)),
                    ),
                  ),
                _Gap(
                  _MenuChip(
                    label: selected?.label ?? l.transactions_allAccounts,
                    active: selected != null,
                    items: [
                      (null, l.transactions_allAccounts),
                      for (final a in accounts) (a.id, a.label),
                    ],
                    onPicked: (id) => _filter(_query.copyWith(accountId: () => id)),
                  ),
                ),
                _Gap(
                  ActionChip(
                    avatar: const Icon(Icons.calendar_month_outlined, size: SizeTokens.chipIcon),
                    label: Text(
                      month != null
                          ? DateFormat.yMMMM(context.localeName).format(month.forPicker)
                          : _query.from == null && _query.to == null
                          ? l.transactions_filter_anyTime
                          : [
                              if (_query.from case final CalendarDate from) context.date(from),
                              if (_query.to case final CalendarDate to) context.date(to),
                            ].join(' – '),
                    ),
                    onPressed: _chooseMonth,
                  ),
                ),
                _Gap(
                  ActionChip(
                    avatar: Icon(
                      _query.categoryId != null || _query.tagId != null
                          ? Icons.filter_alt
                          : Icons.filter_alt_outlined,
                      size: SizeTokens.chipIcon,
                    ),
                    label: Text(l.transactions_filter_more),
                    onPressed: () => _openFilters(categories),
                  ),
                ),
                // The tag being totalled, named so the total below it reads as what it is.
                if (_query.tagId case final String tagId)
                  _Gap(
                    InputChip(
                      label: Text(
                        l.transactions_phone_tagChosen(
                          ref.watch(tagsProvider).data?.byId(tagId)?.name ?? l.transactions_tags,
                        ),
                      ),
                      deleteButtonTooltipMessage: l.transactions_allTags,
                      onDeleted: () => _filter(_query.copyWith(tagId: () => null)),
                    ),
                  ),
                if (!isDefault)
                  _Gap(
                    ActionChip(
                      label: Text(l.transactions_clearFilters),
                      onPressed: () {
                        _search.clear();
                        _filter(_monthQuery(today));
                      },
                    ),
                  ),
              ],
            ),
          ),
          if (selected != null) _BalanceCard(account: selected),
          if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
          if (_actionError != null) Gutter(child: NoticeBanner(text: _actionError!)),
          // Spending with no category, said once above the list: the chip is the way in.
          if (canWrite && !_query.uncategorised && (unfiled ?? 0) > 0)
            _MascotNote(count: unfiled!, onTap: () => _toggleUncategorised(true)),
          // No standing "you're offline" banner: the stale label says the copy is old, and the
          // needs-a-connection sentence appears when a write is attempted (_actionError).
          SnapshotView<Ledger>(
            snapshot: first,
            onRetry: () => ref.read(ledgerProvider(_query).notifier).refresh(),
            builder: (context, page, stale) {
              final later = [
                for (var i = 1; i < _pages; i++)
                  ref.watch(ledgerProvider(_query.copyWith(page: i))),
              ];
              final rows = [...page.content, for (final more in later) ...?more.data?.content];
              final last = later.isEmpty ? page : later.last.data;
              final loadingMore = later.isNotEmpty && later.last.data == null;
              // Nothing in this month: has the household ever recorded anything?
              final never =
                  rows.isEmpty &&
                  isDefault &&
                  ref.watch(ledgerProvider(const LedgerQuery())).data?.totalElements == 0;
              final bank = ref.watch(bankStatusProvider).data;
              return _Timeline(
                rows: rows,
                stale: stale,
                signals: signals,
                today: today,
                showAccount: _query.accountId == null,
                noAccounts: accountsSnapshot.hasData && accounts.isEmpty,
                never: never,
                filtered: !isDefault,
                canWrite: canWrite && open.isNotEmpty,
                usesBanks: bank != null && bank.configured && bank.enabled,
                dayTotals: {
                  // A day split across two pages has the same whole-day figure on both.
                  ...?page.dayTotals,
                  for (final more in later) ...?more.data?.dayTotals,
                },
                tagTotal: _query.tagId == null
                    ? null
                    : (page.tagTotal, ref.watch(tagsProvider).data?.byId(_query.tagId)?.name),
                hasMore: last != null && last.page + 1 < last.totalPages,
                loadingMore: loadingMore,
                endMonth: firstMonth,
                onMore: () => setState(() => _pages++),
                onEarlier: firstMonth == null
                    ? null
                    : () {
                        // Adds the month before to what is shown, as the web does.
                        final (from, _) = monthOf(
                          CalendarDate(firstMonth.year, firstMonth.month, 1).addDays(-1),
                        );
                        _filter(_query.copyWith(from: () => from));
                      },
                onAdd: online ? addSpending : null,
                onLinkBank: () => context.go('/more/bank'),
                onImport: () => context.go('/more/import'),
                onRow: (row, partner) => _open(row, partner, accounts, categories, rows),
                newIds: _shownNew,
              );
            },
          ),
        ],
      ),
    );
  }
}

enum _Menu { move, payCard, importFile }

class _Gap extends StatelessWidget {
  const _Gap(this.child);

  final Widget child;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.only(end: SpaceTokens.s2),
    child: child,
  );
}

/// A chip that opens a short list: the account filter.
class _MenuChip extends StatelessWidget {
  const _MenuChip({
    required this.label,
    required this.active,
    required this.items,
    required this.onPicked,
  });

  final String label;
  final bool active;
  final List<(String?, String)> items;
  final ValueChanged<String?> onPicked;

  @override
  Widget build(BuildContext context) => PopupMenuButton<String?>(
    tooltip: label,
    onSelected: onPicked,
    itemBuilder: (_) => [
      for (final (id, name) in items) PopupMenuItem<String?>(value: id, child: Text(name)),
    ],
    child: IgnorePointer(
      child: FilterChip(
        label: Text(label),
        selected: active,
        showCheckmark: false,
        // On the selected fill the arrow takes the label's colour, or it vanishes into it.
        avatar: Icon(
          Icons.expand_more,
          size: SizeTokens.chipIcon,
          color: active ? context.colors.bg : null,
        ),
        onSelected: (_) {},
      ),
    ),
  );
}

/// "N transactions need a category": the mascot's one note on this screen, and the way into the
/// queue.
class _MascotNote extends StatelessWidget {
  const _MascotNote({required this.count, required this.onTap});

  final int count;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(
        SpaceTokens.s4,
        SpaceTokens.s3,
        SpaceTokens.s4,
        0,
      ),
      child: MascotNote(
        tone: MascotNoteTone.brand,
        title: count == 1 ? l.transactions_owl_titleOne : l.transactions_owl_title('$count'),
        text: l.transactions_owl_body,
        actions: [OutlinedButton(onPressed: onTap, child: Text(l.transactions_owl_show))],
      ),
    );
  }
}

/// The days, each a card of rows, and what is said under them.
class _Timeline extends StatelessWidget {
  const _Timeline({
    required this.rows,
    required this.stale,
    required this.signals,
    required this.today,
    required this.showAccount,
    required this.noAccounts,
    required this.never,
    required this.filtered,
    required this.canWrite,
    required this.usesBanks,
    required this.tagTotal,
    required this.dayTotals,
    required this.hasMore,
    required this.loadingMore,
    required this.endMonth,
    required this.onMore,
    required this.onEarlier,
    required this.onAdd,
    required this.onLinkBank,
    required this.onImport,
    required this.onRow,
    this.newIds = const {},
  });

  final List<Transaction> rows;

  /// Rows this view has shown as New: they keep the marker after the mark moves past them.
  final Set<String> newIds;
  final Widget? stale;
  final RowSignals signals;
  final CalendarDate today;
  final bool showAccount;
  final bool noAccounts;
  final bool never;
  final bool filtered;
  final bool canWrite;
  final bool usesBanks;

  /// The tag's total across every page (rule 22) and its name, when a tag is filtered.
  final (Money?, String?)? tagTotal;

  /// The server's total for each day, from every page read; empty on a server that sends none.
  final Map<CalendarDate, DayTotal> dayTotals;
  final bool hasMore;
  final bool loadingMore;
  final CalendarDate? endMonth;
  final VoidCallback onMore;
  final VoidCallback? onEarlier;
  final VoidCallback? onAdd;
  final VoidCallback onLinkBank;
  final VoidCallback onImport;
  final void Function(Transaction row, Transaction? partner) onRow;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final days = timelineDays(rows, collapse: showAccount);

    Transaction? partnerOf(Transaction row) {
      final group = row.transferGroupId;
      if (group == null) return null;
      for (final other in rows) {
        if (other.id != row.id && other.transferGroupId == group) return other;
      }
      return null;
    }

    if (rows.isEmpty) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (stale != null) Gutter(child: stale!),
          if (noAccounts)
            Lede(l.transactions_noAccountsBody)
          else if (never) ...[
            Gutter(child: Text(l.transactions_emptyTitle, style: text.titleLarge)),
            Lede(canWrite ? l.transactions_emptyLede : l.transactions_emptyReadOnly),
            if (canWrite)
              Gutter(
                child: Wrap(
                  spacing: SpaceTokens.s2,
                  runSpacing: SpaceTokens.s2,
                  children: [
                    FilledButton(onPressed: onAdd, child: Text(l.transactions_addSpending)),
                    if (usesBanks)
                      OutlinedButton(onPressed: onLinkBank, child: Text(l.transactions_linkBank)),
                    OutlinedButton(onPressed: onImport, child: Text(l.transactions_importFile)),
                  ],
                ),
              ),
          ] else
            Lede(filtered ? l.transactions_nothingMatches : l.transactions_emptyBody),
          if (endMonth != null && onEarlier != null && !never)
            _EndLine(month: endMonth!, onEarlier: onEarlier!),
        ],
      );
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (stale != null) Gutter(child: stale!),
        for (final day in days) ...[
          _DayHeader(
            heading: dayHeading(context, day.date, today),
            total: dayTotals[day.date]?.total,
          ),
          Padding(
            padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s4),
            child: DecoratedBox(
              decoration: BoxDecoration(
                color: c.surface,
                borderRadius: BorderRadius.circular(RadiusTokens.lg),
                border: Border.all(color: c.line),
              ),
              child: ClipRRect(
                borderRadius: BorderRadius.circular(RadiusTokens.lg),
                child: Column(
                  children: [
                    for (var i = 0; i < day.items.length; i++) ...[
                      if (i > 0) Divider(height: 1, thickness: 1, color: c.line),
                      LedgerRow(
                        item: day.items[i],
                        signals: signals,
                        showAccount: showAccount,
                        today: today,
                        isNew: switch (day.items[i]) {
                          RowItem(:final row) => row.newFromBank || newIds.contains(row.id),
                          TransferItem() => false,
                        },
                        onTap: () {
                          final row = day.items[i].opens;
                          onRow(row, partnerOf(row));
                        },
                      ),
                    ],
                  ],
                ),
              ),
            ),
          ),
        ],
        if (tagTotal case (final total, final name))
          Gutter(
            child: total == null
                ? Text(
                    l.transactions_tagMixedCurrencies,
                    style: text.bodySmall?.copyWith(color: c.ink2),
                  )
                : Text(
                    '${l.transactions_tagTotal(name ?? l.transactions_tags)} ${context.money(total)}',
                    style: text.titleSmall,
                  ),
          ),
        if (hasMore || loadingMore)
          Gutter(
            child: Center(
              child: loadingMore
                  ? const CircularProgressIndicator()
                  : OutlinedButton(onPressed: onMore, child: Text(l.transactions_showMore)),
            ),
          )
        else if (endMonth != null && onEarlier != null)
          _EndLine(month: endMonth!, onEarlier: onEarlier!),
        // Room for the shell's + over the last row.
        const SizedBox(height: SpaceTokens.s14 + SpaceTokens.s8),
      ],
    );
  }
}

/// A day's heading, and the server's total for it at the end of the line when there is one. No
/// total for a day in two currencies, or from a server that sends none: never one added up here.
class _DayHeader extends StatelessWidget {
  const _DayHeader({required this.heading, required this.total});

  final String heading;
  final Money? total;

  @override
  Widget build(BuildContext context) {
    final total = this.total;
    if (total == null) return Overline(heading);
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final money = context.money(total.abs());
    final sign = total.amount.sign;
    final shown = sign < 0
        ? context.money(total)
        : sign > 0
        ? '+$money'
        : money;
    final said = sign < 0
        ? l.transactions_minus(money)
        : sign > 0
        ? l.transactions_plus(money)
        : money;
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(
        SpaceTokens.s4,
        SpaceTokens.s4,
        SpaceTokens.s4,
        SpaceTokens.s2,
      ),
      // Large type wraps the total under the heading rather than clipping either.
      child: Wrap(
        alignment: WrapAlignment.spaceBetween,
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: SpaceTokens.s2,
        children: [
          Semantics(
            header: true,
            child: Text(
              heading.toUpperCase(),
              style: text.labelSmall?.copyWith(color: context.colors.ink2),
            ),
          ),
          // Its own node, read after the heading rather than run into it.
          Semantics(
            container: true,
            label: '${l.transactions_dayTotal}, $said',
            excludeSemantics: true,
            child: Text(
              shown,
              textDirection: context.amountDirection,
              style: text.labelMedium?.copyWith(
                color: context.colors.ink2,
                fontFeatures: const [FontFeature.tabularFigures()],
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// "That's everything since Aug 1." and the way to the month before.
class _EndLine extends StatelessWidget {
  const _EndLine({required this.month, required this.onEarlier});

  final CalendarDate month;
  final VoidCallback onEarlier;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final earlier = CalendarDate(month.year, month.month, 1).addDays(-1);
    return Gutter(
      child: Column(
        children: [
          Text(
            l.transactions_endSince(context.date(month)),
            textAlign: TextAlign.center,
            style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.ink2),
          ),
          TextButton(
            onPressed: onEarlier,
            child: Text(
              l.transactions_showMonth(
                DateFormat.MMMM(context.localeName).format(earlier.forPicker),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

final class _MonthChoice {
  const _MonthChoice(this.month);

  /// Null for any time.
  final CalendarDate? month;
}

/// The last twelve months, and any time.
class _MonthSheet extends StatelessWidget {
  const _MonthSheet({required this.today, required this.current});

  final CalendarDate today;
  final CalendarDate? current;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final months = [
      for (var i = 0; i < 12; i++)
        CalendarDate(
          DateTime.utc(today.year, today.month - i).year,
          DateTime.utc(today.year, today.month - i).month,
          1,
        ),
    ];
    return SafeArea(
      child: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            for (final m in months)
              ListTile(
                selected: current == m,
                title: Text(DateFormat.yMMMM(context.localeName).format(m.forPicker)),
                onTap: () => Navigator.of(context).pop(_MonthChoice(m)),
              ),
            ListTile(
              selected: current == null,
              title: Text(l.transactions_filter_anyTime),
              onTap: () => Navigator.of(context).pop(const _MonthChoice(null)),
            ),
          ],
        ),
      ),
    );
  }
}

/// The offline check outside a build, for an action begun from a callback.
bool canWriteNowFrom(WidgetRef ref) => ref.read(reachabilityProvider).canWrite;

/// The chosen account's balance — the server's figure, refreshed after every write.
class _BalanceCard extends StatelessWidget {
  const _BalanceCard({required this.account});

  final Account account;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(
        SpaceTokens.s4,
        SpaceTokens.s2,
        SpaceTokens.s4,
        0,
      ),
      child: Card(
        child: Padding(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
          child: Row(
            children: [
              Expanded(
                child: Text(
                  context.l10n.transactions_balanceOf(account.label),
                  style: text.bodyMedium?.copyWith(color: context.colors.ink2),
                ),
              ),
              Text(
                context.money(account.balance),
                textDirection: context.amountDirection,
                style: text.titleLarge,
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// More: category, tag and dates, the filters the web keeps under More, in a sheet.
class _FilterSheet extends ConsumerStatefulWidget {
  const _FilterSheet({required this.query, required this.categories, required this.cleared});

  final LedgerQuery query;
  final List<Category> categories;

  /// What Clear filters goes back to: this month.
  final LedgerQuery cleared;

  @override
  ConsumerState<_FilterSheet> createState() => _FilterSheetState();
}

class _FilterSheetState extends ConsumerState<_FilterSheet> {
  late LedgerQuery _draft = widget.query;

  Future<CalendarDate?> _pick(CalendarDate? current) async {
    final picked = await showDatePicker(
      context: context,
      initialDate: (current ?? CalendarDate.of(ref.read(clockProvider)())).forPicker,
      firstDate: DateTime(1970),
      lastDate: DateTime(2100),
    );
    return picked == null ? null : CalendarDate.of(picked);
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final choosable = pickableCategories(widget.categories);
    // Offered once the server has listed some: an older one has no tags to filter by.
    final tags = ref.watch(tagsProvider).data?.tags ?? const <HouseholdTag>[];
    final chosenTag = _draft.tagId;
    return SafeArea(
      child: Padding(
        padding: EdgeInsetsDirectional.only(
          start: SpaceTokens.s4,
          end: SpaceTokens.s4,
          bottom: MediaQuery.viewInsetsOf(context).bottom + SpaceTokens.s4,
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(l.transactions_filtersLabel, style: Theme.of(context).textTheme.titleLarge),
            const SizedBox(height: SpaceTokens.s4),
            DropdownButtonFormField<String?>(
              initialValue: _draft.categoryId,
              isExpanded: true,
              decoration: InputDecoration(labelText: l.transactions_category),
              items: [
                DropdownMenuItem<String?>(child: Text(l.transactions_allCategories)),
                for (final c in choosable)
                  DropdownMenuItem<String?>(
                    value: c.id,
                    child: Text(
                      c.parentName == null
                          ? c.name
                          : l.transactions_categoryTrail(c.parentName!, c.name),
                    ),
                  ),
              ],
              onChanged: (id) => setState(
                // A category and "uncategorised only" contradict: the explicit choice wins.
                () => _draft = _draft.copyWith(
                  categoryId: () => id,
                  uncategorised: id == null && _draft.uncategorised,
                ),
              ),
            ),
            if (tags.isNotEmpty || chosenTag != null) ...[
              const SizedBox(height: SpaceTokens.s3),
              DropdownButtonFormField<String?>(
                initialValue: chosenTag,
                isExpanded: true,
                decoration: InputDecoration(labelText: l.transactions_tagFilter),
                items: [
                  DropdownMenuItem<String?>(child: Text(l.transactions_allTags)),
                  for (final tag in tags)
                    DropdownMenuItem<String?>(value: tag.id, child: Text(tag.name)),
                  if (chosenTag != null && tags.every((tag) => tag.id != chosenTag))
                    DropdownMenuItem<String?>(value: chosenTag, child: Text(l.transactions_tags)),
                ],
                onChanged: (id) => setState(() => _draft = _draft.copyWith(tagId: () => id)),
              ),
            ],
            const SizedBox(height: SpaceTokens.s3),
            Row(
              children: [
                Expanded(
                  child: OutlinedButton(
                    onPressed: () async {
                      final from = await _pick(_draft.from);
                      if (from != null) setState(() => _draft = _draft.copyWith(from: () => from));
                    },
                    child: Text(
                      _draft.from == null
                          ? l.transactions_from
                          : '${l.transactions_from} ${context.date(_draft.from!)}',
                    ),
                  ),
                ),
                const SizedBox(width: SpaceTokens.s2),
                Expanded(
                  child: OutlinedButton(
                    onPressed: () async {
                      final to = await _pick(_draft.to);
                      if (to != null) setState(() => _draft = _draft.copyWith(to: () => to));
                    },
                    child: Text(
                      _draft.to == null
                          ? l.transactions_to
                          : '${l.transactions_to} ${context.date(_draft.to!)}',
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: SpaceTokens.s4),
            FilledButton(
              onPressed: () => Navigator.of(context).pop(_draft),
              child: Text(l.common_done),
            ),
            TextButton(
              onPressed: () => Navigator.of(context).pop(widget.cleared),
              child: Text(l.transactions_clearFilters),
            ),
          ],
        ),
      ),
    );
  }
}

/// "Synced today at 4:01 AM · CITI, Riverbank" under the header, or which bank is behind, with the way
/// to Bank connections (0.9.1; the web's `.sync-line`).
class _SyncLine extends StatelessWidget {
  const _SyncLine(this.sync, {required this.now});

  final SyncSummary sync;
  final DateTime now;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final color = sync.stale ? c.warning : c.ink3;
    final style = Theme.of(context).textTheme.bodySmall?.copyWith(color: color);
    return Gutter(
      child: Wrap(
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: SpaceTokens.s2,
        children: [
          if (sync.stale)
            Icon(
              Icons.schedule,
              size: MediaQuery.textScalerOf(context).scale(SizeTokens.chipIcon),
              color: color,
            ),
          Text(syncLineText(context, sync, now), key: const Key('sync-line'), style: style),
          if (sync.stale)
            TextButton(
              onPressed: () => context.go('/more/bank'),
              child: Text(context.l10n.transactions_sync_see),
            ),
        ],
      ),
    );
  }
}
