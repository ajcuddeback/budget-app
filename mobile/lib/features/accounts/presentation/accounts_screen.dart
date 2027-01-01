import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' hide TextDirection;
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/routing/router.dart' show Routes;
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/accounts/data/credit_usage.dart';
import 'package:nightjar/features/accounts/domain/accounts_overview.dart';
import 'package:nightjar/features/accounts/domain/requests.dart';
import 'package:nightjar/features/accounts/presentation/account_sheet.dart';
import 'package:nightjar/features/accounts/presentation/card_screen.dart';
import 'package:nightjar/features/accounts/presentation/correct_balance_sheet.dart';
import 'package:nightjar/features/accounts/presentation/pay_a_card_sheet.dart';
import 'package:nightjar/features/assets/data/assets_repository.dart';
import 'package:nightjar/features/assets/domain/asset.dart';
import 'package:nightjar/features/bank/data/bank_repository.dart';
import 'package:nightjar/features/bank/domain/bank.dart';
import 'package:nightjar/features/bank/presentation/bank_balance_note.dart';
import 'package:nightjar/features/bank/presentation/bank_check_text.dart';
import 'package:nightjar/features/debt/data/debt_repository.dart';
import 'package:nightjar/features/debt/domain/debt.dart' show Debt;
import 'package:nightjar/features/debt/domain/follow_card.dart';
import 'package:nightjar/features/debt/domain/plan_view.dart'
    show clearsOf, progressFraction, progressShortOf;
import 'package:nightjar/features/debt/presentation/debt_formats.dart';
import 'package:nightjar/l10n/gen/app_localizations.dart';
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/said.dart';
import 'package:nightjar/shared/widgets/bo_icon.dart';
import 'package:nightjar/shared/widgets/credit_usage_view.dart';
import 'package:nightjar/shared/widgets/grouped_row.dart';
import 'package:nightjar/shared/widgets/mascot_note.dart';
import 'package:nightjar/shared/widgets/place_tabs.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/status_chip.dart';
import 'package:nightjar/shared/widgets/write_failure.dart';

/// Where the household's money lives (accounts.md, *Redesign (A)* and *Tabs by type*): one column
/// on the phone — the currency card, then the type tabs (**Cash & savings**, **Credit cards**,
/// **Loans**, **Investments**, only those that hold something) and the chosen tab's card, then the
/// archived ones behind a toggle. Built on the Transactions pattern: a cache-first read, the stale
/// label, the role deciding what is offered, writes refused offline, and every screen re-reading
/// after a write rather than this one patching a figure.
///
/// The feature's rules, as the web keeps them:
/// - **Nothing is totalled across currencies.** The currency card shows the server's own figure for
///   the base currency and only *names* accounts in another one; there is no client sum anywhere.
/// - **Each card fails on its own.** Debts, bank connections and net worth are separate reads; one
///   failing never blanks the screen, and a `404` (a server a release behind) hides its part.
/// - **Archived accounts are a separate section**, behind a toggle, muted.
/// - **Delete is offered only where the server said the account is empty**, never inferred from
///   the amounts. The server refuses anything else with `409 account-not-empty`.
/// - **A `VIEWER` sees no write control** — no Add, Check now or row pills. The API refuses one
///   regardless.
class AccountsScreen extends ConsumerStatefulWidget {
  const AccountsScreen({super.key});

  @override
  ConsumerState<AccountsScreen> createState() => _AccountsScreenState();
}

enum _Action { open, edit, correctBalance, archive, unarchive, delete }

class _AccountsScreenState extends ConsumerState<AccountsScreen> {
  bool _showArchived = false;
  bool _checking = false;
  String? _notice;
  String? _actionError;

  /// A delete refused because the account is linked to a bank: the way to unlink it is offered.
  bool _bankLinked = false;

  /// Which account [_actionError] is about: the banner sits above the list, so it names it.
  String? _actionSubject;

  void _clear() => setState(() {
    _notice = null;
    _actionError = null;
    _actionSubject = null;
    _bankLinked = false;
  });

  void _said(String? notice) {
    if (notice != null && mounted) {
      setState(() {
        _notice = notice;
        _actionError = null;
        _actionSubject = null;
      });
    }
  }

  void _offline() => setState(() {
    _notice = null;
    _actionSubject = null;
    _actionError = writesOffNow(context, ref);
  });

  Future<void> _refresh() => Future.wait([
    ref.read(accountsProvider.notifier).refresh(),
    ref.read(debtsProvider.notifier).refresh(),
    ref.read(bankConnectionsProvider.notifier).refresh(),
    ref.read(netWorthProvider.notifier).refresh(),
  ]);

  Future<void> _run(Account account, Future<void> Function() action, String notice) async {
    _clear();
    try {
      await action();
      _said(notice);
    } on AppError catch (error) {
      // A 409 is shown, and the list re-reads to show the server's truth (mobile-app.md, Writes).
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) {
        setState(() {
          _bankLinked = error.code == 'account-bank-linked';
          _actionError = writeFailureText(context, ref, error);
          _actionSubject = account.name;
        });
      }
    }
  }

  Future<void> _correctToBank(Account account) async {
    _clear();
    _said(await correctToBank(context, account));
  }

  Future<void> _add(String baseCurrency) async {
    _clear();
    _said(await showAccountSheet(context, defaultCurrency: baseCurrency));
  }

  Future<void> _pay(Account account) async {
    _clear();
    _said(await showPayACardSheet(context, cardId: account.id));
  }

  Future<void> _updateBalance(Account account) async {
    _clear();
    _said(await showCorrectBalanceSheet(context, account));
  }

  /// Import, on this account. The import screen picks the account up from `account` once it reads
  /// it; until then it opens with the choice empty, as from More.
  void _import(Account account) =>
      context.go('${Routes.importStatement}?account=${Uri.encodeQueryComponent(account.id)}');

  /// *Check now*: the Banks screen's sync, for each connection that feeds an account and is not
  /// held. Nothing is sent for a held one; its reason is on screen.
  Future<void> _checkNow(List<BankConnection> connections) async {
    if (_checking) return;
    final l = context.l10n;
    final now = ref.read(clockProvider)();
    final asked = [
      for (final c in connectionsToCheck(connections))
        if (checkHeld(l, c, now, context.localeName) == null) c,
    ];
    if (asked.isEmpty) return;
    _clear();
    setState(() => _checking = true);
    try {
      final writer = ref.read(bankWriterProvider);
      for (final c in asked) {
        await writer.sync(c.id);
      }
      _said(l.accounts_linked_checked);
    } on AppError catch (error) {
      if (mounted) setState(() => _actionError = writeFailureText(context, ref, error));
    } finally {
      if (mounted) setState(() => _checking = false);
    }
  }

  Future<void> _rowActions(Account account, String baseCurrency) async {
    final l = context.l10n;
    final online = ref.read(reachabilityProvider).canWrite;
    final deletable = !account.knownToHaveHistory;
    final choice = await showRowActions<_Action>(
      context,
      title: l.transactions_actionsFor(accountTitle(context, account)),
      online: online,
      actions: [
        // A card's own page — its unpaid items, limit and payments — opens offline too.
        if (account.type == 'CREDIT_CARD')
          RowAction(_Action.open, Icons.credit_card_outlined, l.debt_detail_openCard),
        if (account.archived)
          RowAction(_Action.unarchive, Icons.unarchive_outlined, l.accounts_unarchive)
        else ...[
          RowAction(_Action.edit, Icons.edit_outlined, l.accounts_edit),
          // A hand-kept savings or cash row already shows Update the balance, the same sheet.
          if (account.bank != null || !handActions(account.type).updateBalance)
            RowAction(_Action.correctBalance, Icons.balance, l.accounts_correctBalance),
          RowAction(_Action.archive, Icons.archive_outlined, l.accounts_archive),
        ],
        if (deletable)
          RowAction(_Action.delete, Icons.delete_outline, l.accounts_delete, danger: true),
      ],
    );
    if (choice == null || !mounted) return;
    final writer = ref.read(accountsWriterProvider);
    switch (choice) {
      case _Action.open:
        await openCard(context, account.id);
      case _Action.edit:
        _clear();
        _said(await showAccountSheet(context, defaultCurrency: baseCurrency, editing: account));
      case _Action.correctBalance:
        await _updateBalance(account);
      case _Action.archive:
        final confirmed = await confirmAction(
          context,
          heading: l.accounts_archiveHeading(account.name),
          message: l.accounts_archiveMessagePhone,
          action: l.accounts_archive,
        );
        if (confirmed) {
          await _run(account, () => writer.archive(account), l.accounts_archivedNotice);
        }
      case _Action.unarchive:
        // Bringing one back loses nothing, so it does not ask first.
        await _run(account, () => writer.unarchive(account), l.accounts_unarchivedNotice);
      case _Action.delete:
        final confirmed = await confirmAction(
          context,
          heading: l.accounts_deleteHeading(account.name),
          message: l.accounts_deleteMessage,
          action: l.accounts_delete,
          destructive: true,
        );
        if (confirmed) {
          await _run(account, () => writer.delete(account), l.accounts_deletedNotice);
        }
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final membership = ref.watch(signedInProvider)?.membership;
    final canWrite = membership?.role.canWrite ?? false;
    final baseCurrency = membership?.baseCurrency ?? '';
    final online = canWriteNow(ref);
    final snapshot = ref.watch(accountsProvider);
    final hasActive = snapshot.data?.any((a) => !a.archived) ?? false;
    final error = _actionError;

    return Screen(
      title: l.accounts_title,
      onRefresh: _refresh,
      actions: [
        if (canWrite && hasActive)
          FilledButton.icon(
            // Offline it stays tappable and says why, as Transactions' buttons do.
            onPressed: online ? () => _add(baseCurrency) : _offline,
            style: online
                ? null
                : FilledButton.styleFrom(backgroundColor: c.surfaceSunk, foregroundColor: c.ink2),
            icon: const BoIcon(BoIcons.plus, size: SpaceTokens.s5),
            label: Text(l.accounts_add),
          ),
      ],
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.accounts_lede),
          if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
          if (error != null)
            Gutter(child: NoticeBanner(text: subjectAndMessage(_actionSubject, error))),
          if (error != null && _bankLinked)
            Gutter(
              child: Align(
                alignment: AlignmentDirectional.centerStart,
                child: OutlinedButton(
                  onPressed: () => context.go('/more/bank'),
                  child: Text(l.bank_title),
                ),
              ),
            ),
          _AccountsRead(
            snapshot: snapshot,
            onRetry: () => ref.read(accountsProvider.notifier).refresh(),
            builder: (context, accounts, stale) => _AccountsBody(
              accounts: accounts,
              stale: stale,
              baseCurrency: baseCurrency,
              canWrite: canWrite,
              online: online,
              checking: _checking,
              showArchived: _showArchived,
              onToggleArchived: () => setState(() => _showArchived = !_showArchived),
              onAddFirst: online ? () => _add(baseCurrency) : _offline,
              onCorrect: canWrite && online ? _correctToBank : null,
              // A viewer may open a card's page, and do nothing else from a row.
              onRow: canWrite
                  ? (account) => _rowActions(account, baseCurrency)
                  : (account) => openCard(context, account.id),
              onCheckNow: online ? _checkNow : (_) => _offline(),
              onPay: online ? _pay : (_) => _offline(),
              onImport: _import,
              onUpdate: online ? _updateBalance : (_) => _offline(),
            ),
          ),
        ],
      ),
    );
  }
}

/// The narrowest screen the mascot note is shown on: a tablet's, as the hero card's mascot
/// (design/README.md).
const double _mascotWidth = 768;

/// "Travel Card •8820" through the web's translated template, so a right-to-left language can
/// order the two (ADR-0023, ADR-0028).
String accountTitle(BuildContext context, Account account) {
  final digits = account.lastFour;
  return digits == null ? account.name : context.l10n.accounts_nameWithDigits(account.name, digits);
}

/// A refusal that names what it is about, as the web's error alert does: *"Gift Card — …"*.
String subjectAndMessage(String? subject, String message) =>
    subject == null ? message : '$subject — $message';

/// The accounts by currency, groups in code order so the list does not reshuffle between loads;
/// accounts keep the server's order (by name, case-insensitively, then id). **No sum anywhere.**
/// Home's accounts card groups by it.
List<MapEntry<String, List<Account>>> groupByCurrency(List<Account> accounts) {
  final byCurrency = <String, List<Account>>{};
  for (final account in accounts) {
    byCurrency.putIfAbsent(account.currency, () => []).add(account);
  }
  return byCurrency.entries.toList()..sort((a, b) => a.key.compareTo(b.key));
}

/// The accounts read: three group shapes while loading, the true error with nothing to show, and
/// the list — with the stale label once a refresh has failed.
class _AccountsRead extends StatelessWidget {
  const _AccountsRead({required this.snapshot, required this.builder, required this.onRetry});

  final Snapshot<AccountList> snapshot;
  final Widget Function(BuildContext context, AccountList data, Widget? staleBanner) builder;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final data = snapshot.data;
    final error = snapshot.error;
    if (data == null && error != null && !snapshot.loading) {
      return ErrorPanel(error: error, onRetry: onRetry);
    }
    if (data == null) {
      return Semantics(
        label: context.l10n.common_loading,
        excludeSemantics: true,
        child: const Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [_GroupShape(rows: 2), _GroupShape(rows: 2), _GroupShape(rows: 1)],
        ),
      );
    }
    final stale = snapshot.isStale
        ? StaleBanner(fetchedAt: snapshot.fetchedAt!, error: snapshot.error!)
        : null;
    return builder(context, data, stale);
  }
}

class _AccountsBody extends ConsumerWidget {
  const _AccountsBody({
    required this.accounts,
    required this.stale,
    required this.baseCurrency,
    required this.canWrite,
    required this.online,
    required this.checking,
    required this.showArchived,
    required this.onToggleArchived,
    required this.onAddFirst,
    required this.onRow,
    required this.onCorrect,
    required this.onCheckNow,
    required this.onPay,
    required this.onImport,
    required this.onUpdate,
  });

  final AccountList accounts;
  final Widget? stale;
  final String baseCurrency;
  final bool canWrite;
  final bool online;
  final bool checking;
  final bool showArchived;
  final VoidCallback onToggleArchived;
  final VoidCallback onAddFirst;
  final void Function(Account account) onRow;
  final void Function(Account account)? onCorrect;
  final void Function(List<BankConnection> connections) onCheckNow;
  final void Function(Account account) onPay;
  final void Function(Account account) onImport;
  final void Function(Account account) onUpdate;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final active = [
      for (final a in accounts)
        if (!a.archived) a,
    ];
    final archived = [
      for (final a in accounts)
        if (a.archived) a,
    ];
    final notShown = accounts.totalElements - accounts.length;
    // Usage beside the list (#64): a server a release behind has none, and the rows are what they
    // were.
    final usage = ref.watch(cardUsageProvider).data;
    final debts = ref.watch(debtsProvider);
    final bank = ref.watch(bankConnectionsProvider);
    final connections = bank.data ?? const <BankConnection>[];
    final groups = groupAccounts(accounts, debts.data?.debts ?? const [], connections);
    final debtsError = debts.error;
    // The debts' own card says it failed, unless that is only a server a release behind (404) or
    // the screen's stale label already says the phone is offline.
    final debtsFailed =
        debts.data == null &&
        debtsError != null &&
        !debts.loading &&
        debtsError.status != 404 &&
        !(stale != null && debtsError.isConnectivity);
    final tabs = tabsOf(accounts, groups, debtsFailed: debtsFailed);
    final chosen = chosenTab(tabs, ref.watch(accountsTabProvider));
    final tab = tabs.where((t) => t.id == chosen).firstOrNull;
    final totals = [
      if (usage != null)
        for (final currency in {for (final a in active) a.currency}) ?usage.totalIn(currency),
    ];

    final everyDebt = debts.data?.debts ?? const <Debt>[];
    _AccountRow row(Account account, {bool? linked}) => _AccountRow(
      account: account,
      // A hand-kept debt that looks like this card (ADR-0092): the row offers Follow this card.
      follows: account.type == 'CREDIT_CARD' && !account.archived
          ? handKeptLike(account, active, everyDebt)
          : null,
      linked: linked ?? account.bank != null,
      bankName: bankNameOf(account.id, connections),
      baseCurrency: baseCurrency,
      usage: usage?.byCard[account.id],
      canWrite: canWrite,
      onTap: canWrite || account.type == 'CREDIT_CARD' ? onRow : null,
      onCorrect: onCorrect,
      onPay: onPay,
      onImport: onImport,
      onUpdate: onUpdate,
    );

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (stale != null) Gutter(child: stale!),
        if (active.isEmpty)
          _EmptyCard(canWrite: canWrite, onAdd: onAddFirst)
        else ...[
          const _CurrencyCard(),
          if (tabs.isNotEmpty)
            Padding(
              padding: const EdgeInsetsDirectional.fromSTEB(
                SpaceTokens.s4,
                SpaceTokens.s2,
                SpaceTokens.s4,
                SpaceTokens.s2,
              ),
              child: Align(
                alignment: AlignmentDirectional.centerStart,
                child: PlaceTabs(
                  labels: [for (final t in tabs) _tabLabel(l, t.id)],
                  selected: tabs.indexWhere((t) => t.id == chosen),
                  onSelected: (i) => ref.read(accountsTabProvider.notifier).tab = tabs[i].id,
                ),
              ),
            ),
          if (tab != null)
            _TabPanel(
              tab: tab,
              rows: [
                for (final a in tab.accounts) row(a),
                for (final r in tab.owed) _DebtRow(row: r, canWrite: canWrite),
              ],
              connections: bank.data,
              debtsFailed: debtsFailed && tab.id == AccountTab.loans,
              canWrite: canWrite,
              online: online,
              checking: checking,
              onCheckNow: onCheckNow,
              footer: [
                if (tab.id == AccountTab.cards)
                  for (final t in totals) _UsageTotal(t),
              ],
            ),
        ],
        // The mascot's pointer, where there is room for it (accounts.md: desktop only, so a phone
        // leaves it out; a tablet held upright has the width).
        if (active.isNotEmpty && MediaQuery.sizeOf(context).width >= _mascotWidth)
          Gutter(
            child: MascotNote(
              tone: MascotNoteTone.brand,
              title: l.accounts_owl_title,
              text: '${l.accounts_owl_linked} ${l.accounts_owl_hand}',
            ),
          ),
        if (notShown > 0)
          Lede(notShown == 1 ? l.accounts_notShownOne : l.accounts_notShown('$notShown')),
        if (archived.isNotEmpty) ...[
          Gutter(
            child: Align(
              alignment: AlignmentDirectional.centerStart,
              child: TextButton.icon(
                onPressed: onToggleArchived,
                icon: Icon(
                  showArchived ? Icons.visibility_off_outlined : Icons.visibility_outlined,
                ),
                label: Text(
                  showArchived
                      ? l.accounts_hideArchived
                      : l.accounts_showArchived('${archived.length}'),
                ),
              ),
            ),
          ),
          if (showArchived)
            _GroupCard(
              title: l.accounts_archivedHeading,
              lines: [if (canWrite) l.accounts_archivedNoteWritable else l.accounts_archivedNote],
              children: [for (final a in archived) row(a, linked: false)],
            ),
        ],
      ],
    );
  }
}

/// *"Accounts in USD"*: the server's figure for the base currency, how many accounts it covers,
/// and the others **named**, never added. Hidden on an error or a server without net worth.
class _CurrencyCard extends ConsumerWidget {
  const _CurrencyCard();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final worth = ref.watch(netWorthProvider).data;
    final accounts = ref.watch(accountsProvider).data;
    if (worth == null || accounts == null) return const SizedBox.shrink();
    final card = currencyCard(accounts, worth.currency);
    final figure = Money.fromWire(worth.accounts, worth.currency);
    final netWorth = Money.fromWire(worth.netWorth, worth.currency);
    return _CardFrame(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Semantics(
            header: true,
            child: Text(l.accounts_currencyCard_heading(worth.currency), style: text.titleLarge),
          ),
          const SizedBox(height: SpaceTokens.s1),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: AmountText(figure, style: text.headlineMedium),
          ),
          CardNote(
            card.count == 1
                ? l.accounts_currencyCard_acrossOne
                : l.accounts_currencyCard_across('${card.count}'),
          ),
          if (card.apart.length == 1)
            CardNote(l.accounts_currencyCard_apartOne(card.apart.single))
          else if (card.apart.length > 1)
            CardNote(l.accounts_currencyCard_apartMany('${card.apart.length}')),
          const SizedBox(height: SpaceTokens.s3),
          Divider(height: 1, color: c.line),
          _NetWorthLink(worth: worth, netWorth: netWorth),
        ],
      ),
    );
  }
}

class _NetWorthLink extends StatelessWidget {
  const _NetWorthLink({required this.worth, required this.netWorth});

  final NetWorth worth;
  final Money netWorth;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final amount = context.money(netWorth);
    final words = Text(
      l.accounts_currencyCard_netWorth,
      style: Theme.of(context).textTheme.bodyMedium?.copyWith(color: context.colors.ink2),
    );
    return Semantics(
      button: true,
      label: '${l.accounts_currencyCard_netWorth}, $amount',
      excludeSemantics: true,
      child: InkWell(
        onTap: () => context.go('/more/net-worth'),
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: SizeTokens.touchLg),
          child: Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: Row(
              children: [
                Expanded(
                  child: MediaQuery.textScalerOf(context).scale(1) > 1.5
                      ? Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [words, AmountText(netWorth)],
                        )
                      : WordsBesideFigure(words: words, figure: AmountText(netWorth)),
                ),
                BoIcon(
                  Directionality.of(context) == TextDirection.rtl ? BoIcons.chevL : BoIcons.chevR,
                  color: context.colors.ink2,
                  size: SpaceTokens.s5,
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// The type tabs, kept in memory for the app's lifetime and never written anywhere (as the debt
/// page's tabs). `null` until one is chosen: the first tab that holds something.
final class AccountsTabNotifier extends Notifier<AccountTab?> {
  @override
  AccountTab? build() => null;

  AccountTab? get tab => state;

  set tab(AccountTab? tab) => state = tab;
}

final accountsTabProvider = NotifierProvider<AccountsTabNotifier, AccountTab?>(
  AccountsTabNotifier.new,
);

String _tabLabel(AppLocalizations l, AccountTab tab) => switch (tab) {
  AccountTab.cash => l.accounts_tab_cash,
  AccountTab.cards => l.accounts_tab_cards,
  AccountTab.loans => l.accounts_tab_loans,
  AccountTab.investments => l.accounts_tab_investments,
};

String _tabLede(AppLocalizations l, AccountTab tab) => switch (tab) {
  AccountTab.cash => l.accounts_tab_cashLede,
  AccountTab.cards => l.accounts_tab_cardsLede,
  AccountTab.loans => l.accounts_tab_loansLede,
  AccountTab.investments => l.accounts_tab_investmentsLede,
};

String _tabIcon(AccountTab tab) => switch (tab) {
  AccountTab.cash => 'wallet',
  AccountTab.cards => 'card',
  AccountTab.loans => 'trend-down',
  AccountTab.investments => 'chart',
};

/// The chosen tab's card: its heading and line, and — where it holds a linked account — when the
/// bank was last asked and *Check now*; on Loans, the way to the Debt plan. Then the rows.
class _TabPanel extends ConsumerWidget {
  const _TabPanel({
    required this.tab,
    required this.rows,
    required this.connections,
    required this.debtsFailed,
    required this.canWrite,
    required this.online,
    required this.checking,
    required this.onCheckNow,
    required this.footer,
  });

  final AccountTabView tab;
  final List<Widget> rows;

  /// Null before they are read, or from a server without them: no *Check now* then.
  final List<BankConnection>? connections;
  final bool debtsFailed;
  final bool canWrite;
  final bool online;
  final bool checking;
  final void Function(List<BankConnection> connections) onCheckNow;
  final List<Widget> footer;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final now = ref.watch(clockProvider)();
    final linked = [
      for (final a in tab.accounts)
        if (a.bank != null) a,
    ];
    final hasLinked = linked.isNotEmpty;
    final last = newestSync(linked);
    final all = connections;
    final toCheck = all == null || !hasLinked ? const <BankConnection>[] : connectionsToCheck(all);
    final reasons = [for (final c in toCheck) checkHeld(l, c, now, context.localeName)];
    final held = <String>{...reasons.nonNulls};
    final askable = reasons.any((reason) => reason == null);
    final next = all == null || !hasLinked ? null : soonestCheck(all);
    final Widget? action = tab.id == AccountTab.loans
        ? TextButton(
            onPressed: () => context.go('/more/debt-plan'),
            child: Text(l.accounts_owed_plan),
          )
        : canWrite && toCheck.isNotEmpty
        ? TextButton.icon(
            onPressed: checking || !askable ? null : () => onCheckNow(all!),
            style: online ? null : TextButton.styleFrom(foregroundColor: context.colors.ink2),
            icon: const BoIcon(BoIcons.refresh, size: SpaceTokens.s5),
            label: Text(checking ? l.accounts_linked_checking : l.accounts_linked_checkNow),
          )
        : null;
    return _GroupCard(
      icon: _tabIcon(tab.id),
      title: _tabLabel(l, tab.id),
      lines: [
        _tabLede(l, tab.id),
        if (hasLinked)
          [
            l.accounts_linked_every,
            if (last != null && _today(last, now))
              l.accounts_linked_lastToday(_time(context, last))
            else if (last != null)
              l.accounts_linked_lastOn(_day(context, last), _time(context, last)),
          ].join(' '),
      ],
      action: action,
      notes: [if (canWrite) ...held],
      footer: [
        ...footer,
        if (next != null)
          CardNote(
            _today(next, now)
                ? l.accounts_linked_nextToday(_time(context, next))
                : l.accounts_linked_nextOn(_day(context, next), _time(context, next)),
          ),
      ],
      children: [
        ...rows,
        if (debtsFailed) _GroupFailed(onRetry: () => ref.read(debtsProvider.notifier).refresh()),
      ],
    );
  }
}

class _GroupFailed extends StatelessWidget {
  const _GroupFailed({required this.onRetry});

  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      Sentence(context.l10n.accounts_groupFailed),
      Align(
        alignment: AlignmentDirectional.centerStart,
        child: TextButton(onPressed: onRetry, child: Text(context.l10n.common_retry)),
      ),
    ],
  );
}

/// No account yet: what to do, and — where the household uses bank connections — linking one.
class _EmptyCard extends ConsumerWidget {
  const _EmptyCard({required this.canWrite, required this.onAdd});

  final bool canWrite;
  final VoidCallback onAdd;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final bank = ref.watch(bankStatusProvider).data?.listed ?? false;
    return _CardFrame(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Semantics(header: true, child: Text(l.accounts_empty_title, style: text.titleLarge)),
          const SizedBox(height: SpaceTokens.s2),
          Sentence(canWrite ? l.accounts_empty_body : l.accounts_emptyReadOnly),
          if (canWrite) ...[
            const SizedBox(height: SpaceTokens.s4),
            Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s2,
              children: [
                FilledButton(onPressed: onAdd, child: Text(l.accounts_add)),
                if (bank)
                  OutlinedButton(
                    onPressed: () => context.go('/more/bank'),
                    child: Text(l.accounts_empty_linkBank),
                  ),
              ],
            ),
          ],
        ],
      ),
    );
  }
}

/// One account row in a group: the type's icon, the name, one meta fact, the balance with its
/// source chip under it, then what the row offers — the gap with the bank on a linked row, the card
/// usage bar on a card, and the small actions on a kept-by-hand row.
class _AccountRow extends ConsumerWidget {
  const _AccountRow({
    required this.account,
    required this.linked,
    required this.bankName,
    required this.baseCurrency,
    required this.usage,
    required this.canWrite,
    required this.onTap,
    required this.onCorrect,
    required this.onPay,
    required this.onImport,
    required this.onUpdate,
    this.follows,
  });

  final Account account;

  /// The hand-kept debt that looks like this card, or null (ADR-0092).
  final Debt? follows;

  /// In *Linked to your bank*: the bank's name, its sync chip and the gap line.
  final bool linked;
  final String? bankName;
  final String baseCurrency;

  /// The card's usage, when it has a limit (#64): a line and a thin bar.
  final CreditUsage? usage;
  final bool canWrite;
  final void Function(Account account)? onTap;
  final void Function(Account account)? onCorrect;
  final void Function(Account account) onPay;
  final void Function(Account account) onImport;
  final void Function(Account account) onUpdate;

  String _meta(BuildContext context) {
    final l = context.l10n;
    final type = context.message(accountTypeKey(account.type));
    if (account.archived) return l.accounts_linked_meta(type, l.accounts_archivedTag);
    if (linked) return bankName == null ? type : l.accounts_linked_meta(type, bankName!);
    if (baseCurrency.isNotEmpty && account.currency != baseCurrency) {
      return l.accounts_hand_foreign(type, account.currency, baseCurrency);
    }
    if (account.type == 'CREDIT_CARD' && account.balance.isNegative) {
      return l.accounts_hand_cardOwe(
        context.money(Money(-account.balance.amount, account.currency)),
      );
    }
    return type;
  }

  /// A card's terms: *"Due on day 28 · 22.9% APR"*, the statement day when no due day is set.
  String? _terms(BuildContext context) {
    if (account.type != 'CREDIT_CARD') return null;
    final l = context.l10n;
    final parts = [
      if (account.dueDay != null)
        l.accounts_cards_dueOn('${account.dueDay}')
      else if (account.statementDay != null)
        l.card_statementOn('${account.statementDay}'),
      if (account.apr != null) l.accounts_cards_apr(formatRate(account.apr, context.localeName)),
    ];
    return parts.isEmpty ? null : parts.join(' · ');
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final c = context.colors;
    final bank = account.bank;
    final synced = bank?.lastSyncedAt;
    final now = ref.watch(clockProvider)();
    // What the chip says: when the bank was last asked, or that it is kept by hand.
    final chipSaid = account.archived
        ? null
        : linked
        ? (synced == null
              ? null
              : _today(synced, now)
              ? _time(context, synced)
              : _chipDay(context, CalendarDate.of(synced.toLocal()), now))
        : switch (account.lastActivityOn) {
            final CalendarDate day => l.accounts_owed_byHandOn(_chipDay(context, day, now)),
            null => l.accounts_hand_chip,
          };
    final chip = chipSaid == null
        ? null
        : linked
        // Isolated, so a mirrored layout keeps "10:00 AM" in its own order.
        ? StatusChip(tone: ChipTone.bank, label: isolated(chipSaid))
        : StatusChip(tone: ChipTone.byHand, label: chipSaid);
    final difference = bank?.difference;
    final matches = linked && difference != null && difference.amount.sign == 0;
    final actions = handActions(account.type);
    final used = usage;
    final pills = <Widget>[
      // A card the bank sends is still paid from here (the cards tab, 0.9.1).
      if (canWrite && linked && !account.archived && account.type == 'CREDIT_CARD')
        _Pill(label: l.accounts_hand_pay, onPressed: () => onPay(account)),
      if (canWrite && !linked && !account.archived) ...[
        // Every hand-kept account takes a row in the open: the ledger opens on it with the form.
        _Pill(
          label: l.accounts_hand_add,
          icon: BoIcons.plus,
          onPressed: () => context.go(
            '${Routes.transactions}?do=add&accountId=${Uri.encodeQueryComponent(account.id)}',
          ),
        ),
        if (actions.pay) _Pill(label: l.accounts_hand_pay, onPressed: () => onPay(account)),
        if (actions.importStatement)
          _Pill(
            label: l.accounts_hand_import,
            icon: BoIcons.upload,
            onPressed: () => onImport(account),
          ),
        if (actions.updateBalance)
          _Pill(label: l.accounts_hand_update, onPressed: () => onUpdate(account)),
      ],
    ];
    final usedSaid = used == null
        ? ''
        : ', ${l.creditUsage_used(percentOfRatio(context, used.utilization))}';
    final title = accountTitle(context, account);
    final balance = context.money(account.balance);
    final terms = _terms(context);
    final meta = _meta(context);
    return _Row(
      icon: accountIcon(account.type),
      tone: linked ? _Tone.bank : _Tone.neutral,
      title: title,
      meta: meta,
      detail: terms,
      figure: Text(
        balance,
        textDirection: context.amountDirection,
        style: Theme.of(context).textTheme.titleMedium?.copyWith(
          color: account.archived ? c.ink2 : null,
          fontFeatures: const [FontFeature.tabularFigures()],
        ),
      ),
      chips: [?chip],
      semanticLabel: [title, meta, ?terms, balance, ?chipSaid].join(', ') + usedSaid,
      muted: account.archived,
      onTap: onTap == null ? null : () => onTap!(account),
      below: [
        if (follows case final debt? when canWrite)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s1,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                Text(
                  l.accounts_follow_note(debt.name),
                  style: Theme.of(context).textTheme.bodySmall,
                ),
                _Pill(
                  label: l.accounts_follow_action,
                  onPressed: () => context.go(
                    '/more/debt-plan/${Uri.encodeComponent(debt.id)}'
                    '?follow=${Uri.encodeQueryComponent(account.id)}',
                  ),
                ),
              ],
            ),
          ),
        if (matches)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: Row(
              spacing: SpaceTokens.s1,
              children: [
                BoIcon(
                  BoIcons.check,
                  size: MediaQuery.textScalerOf(context).scale(SizeTokens.chipIcon),
                  color: c.positive,
                ),
                Flexible(
                  child: Text(
                    l.accounts_linked_matches,
                    style: Theme.of(context).textTheme.bodySmall?.copyWith(color: c.positive),
                  ),
                ),
              ],
            ),
          ),
        // The row's one bank status line (redesign-a.md, 0.8.2 additions 1, 2 and 4): 0.8.2's
        // BankStatusLine takes this slot whole, and the muted pending rows open under it. Use the
        // bank's balance stays in this note, where its double-count warning goes.
        // Always beside a linked row: with no gap it still says the day of the bank's figure, when
        // that is not the day of the check, and that the bank cannot be reached, when it cannot.
        if (linked && bank != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: BankBalanceNote(
              account: account,
              checkShown: false,
              onCorrect: onCorrect == null || account.archived ? null : () => onCorrect!(account),
            ),
          ),
        if (used != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: CreditUsageView(usage: used, compact: true, name: account.name),
          ),
        if (pills.isNotEmpty)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: Wrap(spacing: SpaceTokens.s2, runSpacing: SpaceTokens.s1, children: pills),
          ),
      ],
    );
  }
}

/// One row of *What you owe*: the debt's icon, name, lender and terms, balance, where its balance
/// comes from, and *Estimate* when it is one (never dropped). Tapping opens the debt's page.
class _DebtRow extends ConsumerWidget {
  const _DebtRow({required this.row, required this.canWrite});

  final OwedRow row;
  final bool canWrite;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final debt = row.debt;
    final now = ref.watch(clockProvider)();
    final apr = debt.apr == null ? '' : formatRate(debt.apr, context.localeName);
    final payment = debt.payment;
    final meta = [
      ?debt.servicer,
      if (apr.isNotEmpty) l.accounts_owed_apr(apr),
      if (payment != null)
        l.accounts_owed_payment(context.money(Money.fromWire(payment, debt.currency)))
      else
        l.accounts_owed_minimum(context.money(Money.fromWire(debt.minimumPayment, debt.currency))),
    ].join(' · ');
    final sourceSaid = row.fromBank
        ? l.accounts_owed_bank
        : l.accounts_owed_byHandOn(_chipDay(context, debt.balanceAsOf, now));
    final source = StatusChip(
      tone: row.fromBank ? ChipTone.bank : ChipTone.byHand,
      label: sourceSaid,
    );
    // Never dropped: an estimate says so (the safety-disclosure rule).
    final estimateSaid = row.estimate ? l.accounts_owed_estimate : null;
    final estimate = estimateSaid == null
        ? null
        : StatusChip(tone: ChipTone.warning, icon: BoIcons.alert, label: estimateSaid);
    final balance = Money.fromWire(debt.balance, debt.currency);
    // *"41% paid · Gone March 2029"*, as the Debt plan's rung says it: each part only when known.
    final f = formatsOf(context);
    final progress = progressShortOf(debt, f);
    final clears = debt.payoffMonth != null || debt.projectionReason == 'never-clears'
        ? clearsOf(debt.payoffMonth, debt.projectionReason, f)
        : null;
    final payoff = [
      if (progress != null) context.said(progress),
      if (clears != null) context.said(clears),
    ].join(' · ');
    final fill = progressFraction(debt);
    final c = context.colors;
    return _Row(
      icon: debtIcon(debt.type),
      tone: _Tone.neutral,
      title: debt.name,
      meta: meta,
      figure: AmountText(balance, style: Theme.of(context).textTheme.titleMedium),
      chips: [source, ?estimate],
      semanticLabel: [
        debt.name,
        meta,
        context.money(balance),
        sourceSaid,
        ?estimateSaid,
        if (payoff.isNotEmpty) payoff,
      ].join(', '),
      onTap: () => context.go('/more/debt-plan/${Uri.encodeComponent(debt.id)}'),
      below: [
        if (payoff.isNotEmpty)
          ExcludeSemantics(
            child: Text(
              payoff,
              style: Theme.of(context).textTheme.bodySmall?.copyWith(color: c.ink2),
            ),
          ),
        if (fill != null && fill > 0)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: ExcludeSemantics(
              child: ClipRRect(
                borderRadius: BorderRadius.circular(RadiusTokens.pill),
                child: LinearProgressIndicator(
                  value: fill,
                  minHeight: SizeTokens.barH,
                  backgroundColor: c.barTrack,
                  color: c.jarFill,
                ),
              ),
            ),
          ),
        // A debt no bank sends, a mortgage say, is kept up from its own page: said in the open.
        if (canWrite && !row.fromBank)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: Wrap(
              children: [
                _Pill(
                  label: l.accounts_hand_update,
                  onPressed: () => context.go('/more/debt-plan/${Uri.encodeComponent(debt.id)}'),
                ),
              ],
            ),
          ),
      ],
    );
  }
}

/// The household's figure (#64): its cards with a limit in one currency, taken together.
class _UsageTotal extends StatelessWidget {
  const _UsageTotal(this.total);

  final CreditUsage total;

  @override
  Widget build(BuildContext context) => CardNote(
    context.l10n.creditUsage_total(
      percentOfRatio(context, total.utilization),
      context.money(total.creditLimit),
      context.money(total.available),
    ),
  );
}

// ---------------------------------------------------------------------------------------------
// The small pieces: the shared `BoIcon` and `StatusChip` draw the icons and the chips.

/// Which colour role pair an icon tile is drawn in. Never the only signal: the words beside it say
/// what it means.
enum _Tone { bank, byHand, neutral }

({Color ground, Color ink}) _toneColors(ColorTokens c, _Tone tone) => switch (tone) {
  _Tone.bank => (ground: c.bankSoft, ink: c.bank),
  _Tone.byHand => (ground: c.byHandSoft, ink: c.byHand),
  _Tone.neutral => (ground: c.surfaceSunk, ink: c.ink2),
};

/// A design icon by its file name in `design/icons/` (`accountIcon`, `debtIcon`).
BoIcons _iconOf(String name) => switch (name) {
  'bank' => BoIcons.bank,
  'piggy' => BoIcons.piggy,
  'card' => BoIcons.card,
  'wallet' => BoIcons.wallet,
  'chart' => BoIcons.chart,
  'car' => BoIcons.car,
  'bulb' => BoIcons.bulb,
  'house' => BoIcons.house,
  'coins' => BoIcons.coins,
  'heart' => BoIcons.heart,
  'link' => BoIcons.link,
  'pencil' => BoIcons.pencil,
  'trend-down' => BoIcons.trendDown,
  _ => BoIcons.receipt,
};

/// The rounded square an icon sits on, at the start of a row or a group's heading. Decorative.
class _IconTile extends StatelessWidget {
  const _IconTile(this.name, this.tone);

  final String name;
  final _Tone tone;

  @override
  Widget build(BuildContext context) {
    final colors = _toneColors(context.colors, tone);
    return Container(
      width: SizeTokens.avatarSm + SpaceTokens.s2,
      height: SizeTokens.avatarSm + SpaceTokens.s2,
      decoration: BoxDecoration(
        color: colors.ground,
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
      ),
      alignment: Alignment.center,
      child: BoIcon(_iconOf(name), color: colors.ink, size: SpaceTokens.s5),
    );
  }
}

/// A row's small outlined action: *Pay this card*, *Import a statement*, *Update the balance*.
class _Pill extends StatelessWidget {
  const _Pill({required this.label, required this.onPressed, this.icon});

  final String label;
  final BoIcons? icon;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    final style = OutlinedButton.styleFrom(
      shape: const StadiumBorder(),
      minimumSize: const Size(SizeTokens.touch, SizeTokens.touch),
      padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s4),
      textStyle: Theme.of(context).textTheme.titleSmall,
      side: BorderSide(color: context.colors.lineStrong),
      foregroundColor: context.colors.ink,
    );
    final glyph = icon;
    return glyph == null
        ? OutlinedButton(onPressed: onPressed, style: style, child: Text(label))
        : OutlinedButton.icon(
            onPressed: onPressed,
            style: style,
            icon: BoIcon(glyph, size: SizeTokens.chipIcon + SpaceTokens.s1),
            label: Text(label),
          );
  }
}

/// A card on the screen's gutters, on the surface, with the design's card radius.
class _CardFrame extends StatelessWidget {
  const _CardFrame({required this.child});

  final Widget child;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.fromSTEB(
      SpaceTokens.s4,
      SpaceTokens.s2,
      SpaceTokens.s4,
      SpaceTokens.s2,
    ),
    child: Card(
      margin: EdgeInsetsDirectional.zero,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(RadiusTokens.lg),
        side: BorderSide(color: context.colors.line),
      ),
      child: Padding(padding: const EdgeInsetsDirectional.all(SpaceTokens.s5), child: child),
    ),
  );
}

/// One group: an icon tile, the heading and its quiet lines, an action at the end (under the
/// heading at large text), the rows divided by hairlines, then any closing notes.
class _GroupCard extends StatelessWidget {
  const _GroupCard({
    required this.title,
    required this.children,
    this.icon,
    this.lines = const [],
    this.action,
    this.notes = const [],
    this.footer = const [],
  });

  final String title;
  final String? icon;
  final List<String> lines;
  final Widget? action;

  /// Sentences under the heading that hold the action back (*Check now*'s reasons).
  final Iterable<String> notes;
  final List<Widget> children;
  final List<Widget> footer;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final c = context.colors;
    final stacked = MediaQuery.textScalerOf(context).scale(1) > 1.5;
    final glyph = icon;
    final control = action;
    // The title and its action share a line where both fit; otherwise the action wraps under it.
    final heading = Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          crossAxisAlignment: WrapCrossAlignment.center,
          spacing: SpaceTokens.s2,
          children: [
            Semantics(header: true, child: Text(title, style: text.titleLarge)),
            ?control,
          ],
        ),
        for (final line in lines) Sentence(line, style: text.bodySmall?.copyWith(color: c.ink2)),
      ],
    );
    return _CardFrame(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              if (glyph != null && !stacked) ...[
                _IconTile(glyph, _Tone.neutral),
                const SizedBox(width: SpaceTokens.s3),
              ],
              Expanded(child: heading),
            ],
          ),
          for (final note in notes) CardNote(note),
          for (var i = 0; i < children.length; i++) ...[
            if (i == 0)
              const SizedBox(height: SpaceTokens.s2)
            else
              Divider(height: SpaceTokens.s4, color: c.line),
            children[i],
          ],
          ...footer,
        ],
      ),
    );
  }
}

/// A row inside a group. Its words and figure share the width; past 1.5× text the figure and
/// chips move under the words, and the decorative tile goes, so a large type size still reads the
/// name and the balance in full.
class _Row extends StatelessWidget {
  const _Row({
    required this.icon,
    required this.tone,
    required this.title,
    required this.meta,
    required this.figure,
    required this.semanticLabel,
    this.detail,
    this.chips = const [],
    this.below = const [],
    this.onTap,
    this.muted = false,
  });

  final String icon;
  final _Tone tone;
  final String title;
  final String meta;

  /// A second quiet line under [meta]: a card's due day and rate.
  final String? detail;
  final Widget figure;
  final List<Widget> chips;
  final String semanticLabel;
  final List<Widget> below;
  final VoidCallback? onTap;
  final bool muted;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final c = context.colors;
    final stacked = MediaQuery.textScalerOf(context).scale(1) > 1.5;
    final words = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(title, style: text.titleMedium?.copyWith(color: muted ? c.ink2 : null)),
        Text(meta, style: text.bodySmall?.copyWith(color: c.ink2)),
        if (detail case final String line)
          Text(line, style: text.bodySmall?.copyWith(color: c.ink2)),
      ],
    );
    final end = Column(
      crossAxisAlignment: stacked ? CrossAxisAlignment.start : CrossAxisAlignment.end,
      mainAxisSize: MainAxisSize.min,
      spacing: SpaceTokens.s1,
      children: [
        figure,
        if (chips.isNotEmpty)
          Wrap(
            alignment: stacked ? WrapAlignment.start : WrapAlignment.end,
            spacing: SpaceTokens.s1,
            runSpacing: SpaceTokens.s1,
            children: chips,
          ),
      ],
    );
    final body = stacked
        ? Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: SpaceTokens.s1,
            children: [words, end],
          )
        : WordsBesideFigure(
            words: words,
            figure: end,
            crossAxisAlignment: CrossAxisAlignment.start,
          );
    final top = Semantics(
      button: onTap != null,
      label: semanticLabel,
      excludeSemantics: true,
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: SizeTokens.touchLg),
          child: Padding(
            padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s1),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                if (!stacked) ...[_IconTile(icon, tone), const SizedBox(width: SpaceTokens.s3)],
                Expanded(child: body),
              ],
            ),
          ),
        ),
      ),
    );
    if (below.isEmpty) return top;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        top,
        Padding(
          padding: EdgeInsetsDirectional.only(
            start: stacked ? 0 : SizeTokens.avatarSm + SpaceTokens.s2 + SpaceTokens.s3,
          ),
          child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: below),
        ),
      ],
    );
  }
}

/// A group's shape while the accounts load.
class _GroupShape extends StatelessWidget {
  const _GroupShape({required this.rows});

  final int rows;

  @override
  Widget build(BuildContext context) {
    final ground = context.colors.surfaceSunk;
    Widget bar(double widthFactor, double height) => FractionallySizedBox(
      alignment: AlignmentDirectional.centerStart,
      widthFactor: widthFactor,
      child: Container(
        height: height,
        decoration: BoxDecoration(
          color: ground,
          borderRadius: BorderRadius.circular(RadiusTokens.xs),
        ),
      ),
    );
    return _CardFrame(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: SpaceTokens.s3,
        children: [
          bar(0.5, SpaceTokens.s5),
          for (var i = 0; i < rows; i++) bar(1, SpaceTokens.s10),
        ],
      ),
    );
  }
}

String _time(BuildContext context, DateTime at) =>
    DateFormat.jm(context.localeName).format(at.toLocal());

String _day(BuildContext context, DateTime at) => context.date(CalendarDate.of(at.toLocal()));

bool _today(DateTime at, DateTime now) =>
    CalendarDate.of(at.toLocal()) == CalendarDate.of(now.toLocal());

/// A chip's day: *"Aug 20"* this year, with the year otherwise.
String _chipDay(BuildContext context, CalendarDate day, DateTime now) =>
    day.year == now.toLocal().year
    ? DateFormat.MMMd(context.localeName).format(DateTime.utc(day.year, day.month, day.day))
    : context.date(day);
