import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/last_account.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/data/cards.dart' show cardPaymentsUnsupportedProvider;
import 'package:budget_owl/features/accounts/domain/card_payment.dart' show isOpenCard;
import 'package:budget_owl/features/accounts/presentation/pay_a_card_sheet.dart';
import 'package:budget_owl/features/assets/data/moves_repository.dart';
import 'package:budget_owl/features/bank/data/bank_pairs_repository.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/categories/data/categories.dart';
import 'package:budget_owl/features/tags/data/tags.dart';
import 'package:budget_owl/features/transactions/data/plan_link_repository.dart';
import 'package:budget_owl/features/transactions/data/transactions_repository.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/features/transactions/presentation/balance_correction_note_sheet.dart';
import 'package:budget_owl/features/transactions/presentation/investment_move_sheet.dart';
import 'package:budget_owl/features/transactions/presentation/ledger_focus.dart';
import 'package:budget_owl/features/transactions/presentation/ledger_row.dart';
import 'package:budget_owl/features/transactions/presentation/pair_sheet.dart';
import 'package:budget_owl/features/transactions/presentation/plan_link_section.dart';
import 'package:budget_owl/features/transactions/presentation/put_in_envelope_sheet.dart';
import 'package:budget_owl/features/transactions/presentation/transaction_sheet.dart';
import 'package:budget_owl/features/transactions/presentation/transfer_sheet.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart' show openSheet;
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// The ledger: what actually happened to the household's money (transactions.md, transfers.md).
///
/// **The reference feature for phase 2** — every pattern a screen needs is here once: a
/// cache-first read per query ([ledgerProvider]), the stale label, the role deciding what is
/// offered (never what is allowed), writes refused offline, a write's errors from their code, a
/// `409` that re-reads, and the screens refreshing after a write rather than this one patching a
/// figure. See mobile/README.md.
///
/// The rules it keeps, as the web's ledger does:
/// - **Nothing is totalled across currencies.** The page total is the server's, and absent when a
///   page mixes them; there is no addition here.
/// - **"Needs a category" is a filter you can stand in**, separate from the category filter.
/// - **A transfer is one thing with two rows.** Both legs show; Edit, Split and Delete act on the
///   pair through its group id, and a leg with none offers nothing.
/// - **A `VIEWER` sees no write control** at all. The API refuses one regardless.
/// - **A row says what it fulfils in the plan**, and spending that fulfils nothing can be put in
///   an envelope. A plan item's "Paid from …" opens here on that transaction's account and day.
class TransactionsScreen extends ConsumerStatefulWidget {
  const TransactionsScreen({super.key});

  @override
  ConsumerState<TransactionsScreen> createState() => _TransactionsScreenState();
}

class _TransactionsScreenState extends ConsumerState<TransactionsScreen> {
  LedgerQuery _query = const LedgerQuery();
  final _search = TextEditingController();
  String? _notice;
  String? _actionError;

  /// Rows this view has shown as New (#184, rule 33d). They stay marked here after the mark has
  /// moved past them, so a refresh does not take the marker away from under the reader.
  final Set<String> _shownNew = {};

  /// The newest `createdAt` the New mark was moved to, or is being moved to, from this view.
  String? _seenThrough;

  @override
  void initState() {
    super.initState();
    // Opened from a tag's count: start on that tag, rather than reading the whole ledger first.
    final tagId = ref.read(ledgerTagFocusProvider);
    if (tagId != null) _query = LedgerQuery(tagId: tagId);
    // Opened from an account's "2 new transactions from your bank": that account's New rows.
    final newOn = ref.read(ledgerNewRowsFocusProvider);
    if (newOn != null) _query = LedgerQuery(accountId: newOn, newFromBank: true);
    // Asked for before this screen was first built: shown once it is.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) unawaited(_focus(ref.read(ledgerFocusProvider)));
      if (mounted) _focusTag(ref.read(ledgerTagFocusProvider));
      if (mounted) _focusNewRows(ref.read(ledgerNewRowsFocusProvider));
    });
  }

  /// Opens the ledger on [accountId]'s New rows, as the web's
  /// `/transactions?accountId=…&newFromBank=true` does.
  void _focusNewRows(String? accountId) {
    if (accountId == null) return;
    ref.read(ledgerNewRowsFocusProvider.notifier).accountId = null;
    _search.clear();
    _filter(LedgerQuery(accountId: accountId, newFromBank: true));
  }

  /// Notes the page's New rows and, once per load that shows newer ones, moves this member's mark
  /// to the newest one's `createdAt` (rule 33d). Never blocks the list, and a failure is ignored:
  /// the next load tries again.
  void _noteNew(Ledger page) {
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

  /// Opens the ledger filtered to [tagId] alone, as the web's `/transactions?tagId=` does.
  void _focusTag(String? tagId) {
    if (tagId == null) return;
    ref.read(ledgerTagFocusProvider.notifier).tagId = null;
    _search.clear();
    _filter(LedgerQuery(tagId: tagId));
  }

  void _filter(LedgerQuery next) => setState(() {
    _query = next;
    _notice = null;
  });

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
      builder: (_) => _FilterSheet(query: _query, categories: categories),
    );
    if (next != null) _filter(next);
  }

  Future<void> _rowActions(
    Transaction row,
    List<Account> accounts,
    List<Category> categories,
    List<Transaction> ledger,
  ) async {
    final l = context.l10n;
    final writer = ref.read(transactionsWriterProvider);
    final online = canWriteNowFrom(ref);
    final base = ref.read(signedInProvider)?.membership?.baseCurrency ?? '';
    final choice = await showModalBottomSheet<_RowAction>(
      useRootNavigator: true,
      context: context,
      // Large text can make the list taller than half the screen: it grows, then scrolls.
      isScrollControlled: true,
      builder: (sheetContext) => _RowActionsSheet(
        row: row,
        online: online,
        canPutInEnvelope: row.canPutInEnvelope(base),
        canLinkToPlan: row.canLinkToPlan(base) && ref.read(planLinkSupportProvider).candidates,
      ),
    );
    if (choice == null || !mounted) return;
    switch (choice) {
      case _RowAction.edit || _RowAction.categorise:
        _said(
          await showTransactionSheet(
            context,
            accounts: accounts,
            categories: categories,
            editing: row,
          ),
        );
      case _RowAction.editNote:
        _said(await openSheet(context, BalanceCorrectionNoteSheet(transaction: row)));
      case _RowAction.pair:
        _said(await showPairSheet(context, row: row, ledger: ledger));
      case _RowAction.putInEnvelope:
        _said(await openSheet(context, PutInEnvelopeSheet(transaction: row)));
      case _RowAction.moveInvestment:
        _said(await openSheet(context, InvestmentMoveSheet(transaction: row)));
      case _RowAction.unfileInvestment:
        await _run(() => ref.read(movesWriterProvider).unfile(row.id), l.moves_unfiled);
      case _RowAction.linkToPlan:
        _said(await openSheet(context, PlanLinkSheet(transaction: row)));
      case _RowAction.delete:
        final confirmed = await confirmAction(
          context,
          heading: l.transactions_deleteHeading,
          message: l.transactions_deleteMessage,
          action: l.common_delete,
          destructive: true,
        );
        if (confirmed) await _run(() => writer.delete(row), l.transactions_deleted);
      case _RowAction.editTransfer:
        final id = row.actionableTransferId;
        if (id == null) return;
        try {
          final transfer = await writer.transfer(id);
          if (!mounted) return;
          _said(await showTransferSheet(context, accounts: accounts, editing: transfer));
        } on AppError catch (error) {
          if (mounted) setState(() => _actionError = writeFailureText(context, ref, error));
        }
      case _RowAction.split:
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
      case _RowAction.deleteTransfer:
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
    final c = context.colors;
    final role = ref.watch(signedInProvider)?.membership?.role;
    final canWrite = role?.canWrite ?? false;
    final online = canWriteNow(ref);
    final ledger = ref.watch(ledgerProvider(_query));
    final accountsSnapshot = ref.watch(accountsProvider);
    final categoriesSnapshot = ref.watch(categoriesProvider);
    final accounts = accountsSnapshot.data ?? const <Account>[];
    final categories = categoriesSnapshot.data ?? const <Category>[];
    final open = accounts.where((a) => !a.archived).toList();
    ref.listen<String?>(ledgerFocusProvider, (_, next) => unawaited(_focus(next)));
    ref.listen<String?>(ledgerTagFocusProvider, (_, next) => _focusTag(next));
    ref.listen<String?>(ledgerNewRowsFocusProvider, (_, next) => _focusNewRows(next));
    // Only a fresh answer: a cached copy's flags are from when it was cached.
    if (ledger.data case final Ledger page when !ledger.loading && ledger.error == null) {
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

    final fab = !canWrite || open.isEmpty
        ? null
        : Semantics(
            enabled: online,
            // Offline it stays tappable (a tap says why it cannot record) and opaque: the
            // divider token is translucent, so a FAB drawn with it let the row beneath show
            // through and both became unreadable. Surface and muted are the design's own
            // quiet pair; there is no disabled-colour token.
            child: FloatingActionButton.extended(
              backgroundColor: online ? null : c.surface,
              foregroundColor: online ? null : c.muted,
              shape: online ? null : StadiumBorder(side: BorderSide(color: c.fieldBorder)),
              onPressed: online
                  ? () async => _said(
                      await showTransactionSheet(
                        context,
                        accounts: accounts,
                        categories: categories,
                        defaultAccountId: defaultAccountId,
                      ),
                    )
                  : () => setState(() => _actionError = writesOffNow(context, ref)),
              icon: const Icon(Icons.add),
              label: Text(l.transactions_add),
            ),
          );

    return Screen(
      title: l.transactions_title,
      floatingActionButton: fab,
      onRefresh: () => Future.wait([
        ref.read(ledgerProvider(_query).notifier).refresh(),
        ref.read(accountsProvider.notifier).refresh(),
      ]),
      actions: [
        if (canWrite && open.length >= 2)
          TextButton(
            onPressed: online
                ? () async => _said(await showTransferSheet(context, accounts: accounts))
                : () => setState(() => _actionError = writesOffNow(context, ref)),
            style: online ? null : TextButton.styleFrom(foregroundColor: c.muted),
            child: Text(l.transfers_move),
          ),
        // One account's money into one to five cards: still a transfer, never spending (#66). Not
        // offered on a server that has no such route; the server authorizes either way.
        if (canWrite && accounts.any(isOpenCard) && !ref.watch(cardPaymentsUnsupportedProvider))
          TextButton(
            onPressed: online
                ? () async => _said(await showPayACardSheet(context))
                : () => setState(() => _actionError = writesOffNow(context, ref)),
            style: online ? null : TextButton.styleFrom(foregroundColor: c.muted),
            child: Text(l.cardPay_action),
          ),
        IconButton(
          tooltip: l.transactions_filterButton,
          icon: Icon(_query.filtered ? Icons.filter_alt : Icons.filter_alt_outlined),
          onPressed: () => _openFilters(categories),
        ),
      ],
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.transactions_lede),
          Gutter(
            child: TextField(
              controller: _search,
              textInputAction: TextInputAction.search,
              decoration: InputDecoration(
                hintText: l.transactions_searchPlaceholder,
                labelText: l.transactions_search,
                prefixIcon: const Icon(Icons.search),
                helperText: l.transactions_searchHint,
              ),
              onSubmitted: (value) => _filter(
                _query.copyWith(search: () => value.trim().isEmpty ? null : value.trim()),
              ),
            ),
          ),
          SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s4),
            child: Row(
              children: [
                _Chip(
                  label: l.transactions_allAccounts,
                  selected: _query.accountId == null,
                  onTap: () => _filter(_query.copyWith(accountId: () => null)),
                ),
                for (final a in accounts)
                  _Chip(
                    label: a.label,
                    selected: _query.accountId == a.id,
                    onTap: () => _filter(_query.copyWith(accountId: () => a.id)),
                  ),
              ],
            ),
          ),
          Padding(
            padding: const EdgeInsetsDirectional.fromSTEB(SpaceTokens.s4, 0, SpaceTokens.s4, 0),
            child: Wrap(
              spacing: SpaceTokens.s2,
              children: [
                FilterChip(
                  label: Text(l.transactions_needsCategoryFilter),
                  selected: _query.uncategorised,
                  onSelected: (on) => _filter(
                    _query.copyWith(uncategorised: on, categoryId: on ? () => null : null),
                  ),
                ),
                // The tag being totalled, named so the total below it reads as what it is.
                if (_query.tagId case final String tagId)
                  InputChip(
                    label: Text(
                      l.transactions_phone_tagChosen(
                        ref.watch(tagsProvider).data?.byId(tagId)?.name ?? l.transactions_tags,
                      ),
                    ),
                    deleteButtonTooltipMessage: l.transactions_allTags,
                    onDeleted: () => _filter(_query.copyWith(tagId: () => null)),
                  ),
                // New from your bank (#184): offered once an account is linked; removable once on.
                if (_query.newFromBank)
                  InputChip(
                    label: Text(l.transactions_newFromBank_filter),
                    deleteButtonTooltipMessage: l.transactions_newFromBank_remove,
                    onDeleted: () => _filter(_query.copyWith(newFromBank: false)),
                  )
                else if (accounts.any((a) => a.bank != null))
                  FilterChip(
                    label: Text(l.transactions_newFromBank_filter),
                    onSelected: (_) => _filter(_query.copyWith(newFromBank: true)),
                  ),
                if (_query.filtered)
                  ActionChip(
                    label: Text(l.transactions_clearFilters),
                    onPressed: () {
                      _search.clear();
                      _filter(const LedgerQuery());
                    },
                  ),
              ],
            ),
          ),
          if (selected != null) _BalanceCard(account: selected),
          if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
          if (_actionError != null) Gutter(child: NoticeBanner(text: _actionError!)),
          // No standing "you're offline" banner: the stale label says the copy is old, and the
          // needs-a-connection sentence appears when a write is attempted (_actionError).
          SnapshotView<Ledger>(
            snapshot: ledger,
            onRetry: () => ref.read(ledgerProvider(_query).notifier).refresh(),
            builder: (context, page, stale) => _LedgerBody(
              waitingIds: ref.watch(bankPairsProvider).data?.waitingIds ?? const {},
              newIds: _shownNew,
              page: page,
              stale: stale,
              query: _query,
              tagName: _query.tagId == null
                  ? null
                  : ref.watch(tagsProvider).data?.byId(_query.tagId)?.name,
              canWrite: canWrite,
              noAccounts: accountsSnapshot.hasData && accounts.isEmpty,
              onRow: canWrite
                  ? (row) => _rowActions(row, accounts, categories, page.content)
                  : null,
              onMarkCleared: canWrite
                  ? (row) => _run(
                      () => ref.read(transactionsWriterProvider).markCleared(row),
                      context.l10n.transactions_markClearedDone,
                    )
                  : null,
              onPage: (index) => _filter(_query.copyWith(page: index)),
            ),
          ),
        ],
      ),
    );
  }
}

/// The offline check outside a build, for an action begun from a callback.
bool canWriteNowFrom(WidgetRef ref) => ref.read(reachabilityProvider).canWrite;

class _Chip extends StatelessWidget {
  const _Chip({required this.label, required this.selected, required this.onTap});

  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.only(end: SpaceTokens.s2),
    child: ChoiceChip(
      label: Text(label),
      selected: selected,
      showCheckmark: false,
      labelStyle: Theme.of(context).textTheme.labelLarge
          ?.copyWith(color: selected ? context.colors.bg : context.colors.text),
      onSelected: (_) => onTap(),
    ),
  );
}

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
                  style: text.bodyMedium?.copyWith(color: context.colors.muted),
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

class _LedgerBody extends StatelessWidget {
  const _LedgerBody({
    required this.page,
    required this.stale,
    required this.query,
    required this.tagName,
    required this.canWrite,
    required this.noAccounts,
    required this.onRow,
    required this.onMarkCleared,
    required this.onPage,
    this.waitingIds = const {},
    this.newIds = const {},
  });

  /// Card payments waiting for the bank's side (ADR-0082).
  final Set<String> waitingIds;

  /// Rows this view has shown as New from the bank (rule 33d), kept after the mark moves on.
  final Set<String> newIds;

  final Ledger page;
  final Widget? stale;
  final LedgerQuery query;

  /// The filtered tag's name, for its total's sentence; null while not known.
  final String? tagName;
  final bool canWrite;
  final bool noAccounts;
  final void Function(Transaction row)? onRow;
  final void Function(Transaction row)? onMarkCleared;
  final void Function(int page) onPage;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final muted = context.colors.muted;
    final rows = page.content;
    final waitingIds = this.waitingIds;
    final days = <CalendarDate, List<Transaction>>{};
    for (final row in rows) {
      days.putIfAbsent(row.date, () => []).add(row);
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (stale != null) Gutter(child: stale!),
        if (rows.isEmpty)
          Lede(
            query.filtered
                ? l.transactions_noMatches
                : noAccounts
                ? l.transactions_noAccountsBody
                : canWrite
                ? l.transactions_emptyBody
                : '${l.transactions_emptyBody} ${l.transactions_emptyReadOnly}',
          ),
        for (final day in days.entries) ...[
          Overline(day.key.heading(context.localeName)),
          for (var i = 0; i < day.value.length; i++)
            LedgerRow(
              transaction: day.value[i],
              waiting: waitingIds.contains(day.value[i].id),
              isNew: day.value[i].newFromBank || newIds.contains(day.value[i].id),
              showAccount: query.accountId == null,
              first: i == 0,
              last: i == day.value.length - 1,
              onTap: onRow == null ? null : () => onRow!(day.value[i]),
              onMarkCleared:
                  onMarkCleared == null || day.value[i].status != TransactionStatus.pending
                  ? null
                  : () => onMarkCleared!(day.value[i]),
            ),
        ],
        if (rows.isNotEmpty)
          Gutter(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  l.transactions_showing('${rows.length}', '${page.totalElements}'),
                  style: text.bodySmall?.copyWith(color: muted),
                ),
                if (page.pageTotal != null)
                  Text(
                    '${l.transactions_pageTotal} ${context.money(page.pageTotal!)}',
                    style: text.bodyMedium,
                  )
                else
                  Text(
                    l.transactions_mixedCurrencies,
                    style: text.bodySmall?.copyWith(color: muted),
                  ),
                // Across every page, by the server: what the tag came to (rule 22).
                if (query.tagId != null)
                  if (page.tagTotal case final Money total)
                    Text(
                      '${l.transactions_tagTotal(tagName ?? l.transactions_tags)} '
                      '${context.money(total)}',
                      style: text.titleSmall,
                    )
                  else
                    Text(
                      l.transactions_tagMixedCurrencies,
                      style: text.bodySmall?.copyWith(color: muted),
                    ),
              ],
            ),
          ),
        if (page.totalPages > 1)
          Gutter(
            // A Wrap, so at large text the pager moves onto two lines instead of overflowing.
            child: Wrap(
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s2,
              children: [
                OutlinedButton(
                  onPressed: page.page == 0 ? null : () => onPage(page.page - 1),
                  child: Text(l.common_previous),
                ),
                Text(l.transactions_pageOf('${page.page + 1}', '${page.totalPages}')),
                OutlinedButton(
                  onPressed: page.page + 1 >= page.totalPages ? null : () => onPage(page.page + 1),
                  child: Text(l.common_next),
                ),
              ],
            ),
          ),
      ],
    );
  }
}

enum _RowAction {
  categorise,
  moveInvestment,
  unfileInvestment,
  putInEnvelope,
  linkToPlan,
  edit,
  pair,
  delete,
  editTransfer,
  split,
  deleteTransfer,
  editNote,
}

class _RowActionsSheet extends StatelessWidget {
  const _RowActionsSheet({
    required this.row,
    required this.online,
    required this.canPutInEnvelope,
    required this.canLinkToPlan,
  });

  final Transaction row;
  final bool online;
  final bool canPutInEnvelope;
  final bool canLinkToPlan;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final transferId = row.actionableTransferId;
    Widget action(_RowAction value, IconData icon, String label, {bool danger = false}) => ListTile(
      enabled: online,
      leading: Icon(icon, color: danger ? context.colors.accentText : null),
      title: Text(label, style: danger ? TextStyle(color: context.colors.accentText) : null),
      onTap: () => Navigator.of(context).pop(value),
    );

    return SafeArea(
      child: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Gutter(
              child: Semantics(
                header: true,
                child: Text(
                  l.transactions_actionsFor(rowTitle(context, row)),
                  style: Theme.of(context).textTheme.titleMedium,
                ),
              ),
            ),
            if (row.transfer && transferId == null)
              Lede(l.transactions_transferPairOnly)
            else if (row.balanceCorrection) ...[
              // Fixed by the server (`409 balance-correction-fixed`): a note, or take it back.
              action(_RowAction.editNote, Icons.edit_outlined, l.common_edit),
              action(_RowAction.delete, Icons.delete_outline, l.common_delete, danger: true),
            ] else if (row.transfer) ...[
              action(_RowAction.editTransfer, Icons.edit_outlined, l.common_edit),
              action(_RowAction.split, Icons.call_split, l.transactions_split),
              action(
                _RowAction.deleteTransfer,
                Icons.delete_outline,
                l.common_delete,
                danger: true,
              ),
            ] else ...[
              // A split's missing category is in a line: the fix is Edit, which opens the lines.
              if (row.needsCategory && !row.isSplit)
                action(_RowAction.categorise, Icons.category_outlined, l.transactions_categorise),
              if (canPutInEnvelope)
                action(_RowAction.putInEnvelope, Icons.mail_outline, l.transactions_putInEnvelope),
              // #161: money moved to or from an investment is not spending or income.
              if (row.canMoveToInvestment)
                action(
                  _RowAction.moveInvestment,
                  Icons.savings_outlined,
                  row.outgoing ? l.moves_field_movedTo : l.moves_field_cameFrom,
                ),
              if (row.investment case final InvestmentChip moved when !moved.recordedTransaction)
                action(_RowAction.unfileInvestment, Icons.undo, l.moves_notAMove),
              if (canLinkToPlan)
                action(
                  _RowAction.linkToPlan,
                  Icons.event_available_outlined,
                  planLinkActionLabel(context, row),
                ),
              action(_RowAction.edit, Icons.edit_outlined, l.common_edit),
              // A split row is never half of a transfer (rule 15).
              if (!row.isSplit) action(_RowAction.pair, Icons.link, l.transactions_pair),
              action(_RowAction.delete, Icons.delete_outline, l.common_delete, danger: true),
            ],
            if (!online) const Gutter(child: OfflineNote()),
            const SizedBox(height: SpaceTokens.s4),
          ],
        ),
      ),
    );
  }
}

/// Category, dates, and the clear button: the filters the web shows inline, in a sheet.
class _FilterSheet extends ConsumerStatefulWidget {
  const _FilterSheet({required this.query, required this.categories});

  final LedgerQuery query;
  final List<Category> categories;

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
              onPressed: () => Navigator.of(context).pop(const LedgerQuery()),
              child: Text(l.transactions_clearFilters),
            ),
          ],
        ),
      ),
    );
  }
}
