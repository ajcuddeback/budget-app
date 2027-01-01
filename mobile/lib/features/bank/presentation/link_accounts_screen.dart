import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/domain/requests.dart';
import 'package:nightjar/features/accounts/presentation/balance_field.dart';
import 'package:nightjar/features/bank/data/bank_repository.dart';
import 'package:nightjar/features/bank/domain/bank.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/write_failure.dart';

enum _Choice { link, create, invest, loan, skip }

/// The types a new debt from the bank may take (#165): the installment ones.
const _loanTypes = ['PERSONAL_LOAN', 'CAR_LOAN', 'STUDENT_LOAN', 'MORTGAGE', 'MEDICAL', 'OTHER'];

/// What has been chosen for one bank account. "Don't sync" is the default; a linked account starts
/// as linked, and a suggestion is only ever preselected once "Link" is picked.
/// The bank's balance as the field shows it: padded to the currency's decimals (`-523.1` reads
/// `523.10`, as on the web), never rounded, so the figure sent back is the bank's own.
String _prefill(Money? balance) {
  if (balance == null) return '';
  final digits = NumberFormat.simpleCurrency(name: balance.currency).decimalDigits ?? 2;
  final amount = balance.amount;
  return amount.round(scale: digits) == amount ? amount.toStringAsFixed(digits) : amount.toString();
}

final class _Draft {
  _Draft(BankAccountChoice bank)
    : choice = bank.linkedAccountId != null
          ? _Choice.link
          : bank.linkedAssetId != null
          ? _Choice.invest
          : bank.linkedDebtId != null
          ? _Choice.loan
          : _Choice.skip,
      accountId = bank.linkedAccountId,
      assetId = bank.linkedAssetId,
      debtId = bank.linkedDebtId,
      debtName = TextEditingController(
        text: bank.name.length > 60 ? bank.name.substring(0, 60) : bank.name,
      ),
      apr = TextEditingController(),
      minimumPayment = TextEditingController(),
      investName = TextEditingController(
        text: bank.name.length > 60 ? bank.name.substring(0, 60) : bank.name,
      ),
      name = TextEditingController(
        text: bank.name.length > 80 ? bank.name.substring(0, 80) : bank.name,
      ),
      lastFour = TextEditingController(text: bank.lastFour ?? ''),
      // The bank's signed balance is the app's signed value: below zero on a card is owed (#147).
      opening = BalanceController()..fill(_prefill(bank.balance));

  _Choice choice;
  String? accountId;

  /// Track as an investment (#99): the investment, or null for a new one named [investName].
  String? assetId;
  final TextEditingController investName;

  /// Track as a loan (#165): the debt, or null for a new one with the fields below.
  String? debtId;
  String debtType = 'PERSONAL_LOAN';
  final TextEditingController debtName;
  final TextEditingController apr;
  final TextEditingController minimumPayment;

  /// Picked by the person; null shows, and leaves to the server, the default.
  CalendarDate? syncFrom;
  String? type;
  bool move = false;
  final TextEditingController name;
  final TextEditingController lastFour;

  /// The figure and its side; the side follows [type] until somebody picks one.
  final BalanceController opening;

  void dispose() {
    investName.dispose();
    debtName.dispose();
    apr.dispose();
    minimumPayment.dispose();
    name.dispose();
    lastFour.dispose();
    opening.dispose();
  }
}

/// **Link accounts** (rules 6 to 9). The list is asked from the bank when the screen opens, and
/// again only when the person asks: each ask spends one of the day's requests. Saving sends only
/// what changed; the first sync runs inside that request and is never retried by itself.
class LinkAccountsScreen extends ConsumerStatefulWidget {
  const LinkAccountsScreen({required this.connectionId, super.key});

  final String connectionId;

  @override
  ConsumerState<LinkAccountsScreen> createState() => _LinkAccountsScreenState();
}

class _LinkAccountsScreenState extends ConsumerState<LinkAccountsScreen> {
  final _form = GlobalKey<FormState>();
  ProviderList? _list;
  final Map<String, _Draft> _drafts = {};
  bool _loading = true;
  bool _saving = false;
  String? _error;

  /// The opening date the server refused a Sync from before (`sync-from-before-opening`).
  CalendarDate? _refusedBefore;

  /// The save worked but left rows behind: they are listed before the screen closes.
  SavedLinks? _left;

  /// The list the save was checked against is gone: only a new one will do.
  bool _stale = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) => _load());
  }

  @override
  void dispose() {
    for (final draft in _drafts.values) {
      draft.dispose();
    }
    super.dispose();
  }

  Future<void> _load({bool refresh = false}) async {
    if (!mounted) return;
    setState(() {
      _loading = true;
      _error = null;
      _stale = false;
    });
    try {
      final list = await ref
          .read(bankWriterProvider)
          .providerAccounts(widget.connectionId, refresh: refresh);
      if (!mounted) return;
      final old = _drafts.values.toList();
      setState(() {
        _list = list;
        _drafts
          ..clear()
          ..addAll({for (final a in list.accounts) a.accountKey: _Draft(a)});
      });
      WidgetsBinding.instance.addPostFrameCallback((_) {
        for (final draft in old) {
          draft.dispose();
        }
      });
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  List<BankConnection> get _connections =>
      ref.read(bankConnectionsProvider).data ?? const <BankConnection>[];

  BankLink? _linkOf(BankAccountChoice bank) =>
      [for (final c in _connections) ...c.links].where((l) => l.id == bank.linkId).firstOrNull;

  /// Accounts that another bank account holds: by a link this list does not show, or by the
  /// choice made on another card here.
  Set<String> _taken(BankAccountChoice mine) {
    final shown = {for (final a in _list!.accounts) a.linkId};
    return {
      for (final c in _connections)
        for (final link in c.links)
          if (!shown.contains(link.id)) link.accountId,
      for (final a in _list!.accounts)
        if (a.accountKey != mine.accountKey && _drafts[a.accountKey]!.choice == _Choice.link)
          ?_drafts[a.accountKey]!.accountId,
    };
  }

  List<LinkChoice> _choices() => [
    for (final bank in _list!.accounts) ?_choiceFor(bank, _drafts[bank.accountKey]!),
  ];

  LinkChoice? _choiceFor(BankAccountChoice bank, _Draft draft) {
    final current = bank.linkedAccountId;
    switch (draft.choice) {
      case _Choice.skip:
        return current == null && bank.investmentLinkId == null && bank.loanLinkId == null
            ? null
            : DontSync(bank.accountKey);
      case _Choice.loan:
        if (bank.loanLinkId != null && draft.debtId == bank.linkedDebtId) return null;
        return draft.debtId != null
            ? TrackLoan(bank.accountKey, debtId: draft.debtId)
            : TrackLoan(
                bank.accountKey,
                name: draft.debtName.text.trim(),
                debtType: draft.debtType,
                apr: draft.apr.text.trim(),
                minimumPayment: draft.minimumPayment.text.trim(),
              );
      case _Choice.invest:
        if (bank.investmentLinkId != null && draft.assetId == bank.linkedAssetId) return null;
        return draft.assetId != null
            ? TrackInvestment(bank.accountKey, assetId: draft.assetId)
            : TrackInvestment(bank.accountKey, name: draft.investName.text.trim());
      case _Choice.link:
        final account = draft.accountId!;
        if (account == current) {
          final from = draft.syncFrom;
          return from == null || from == bank.syncFrom
              ? null
              : LinkExisting(bank.accountKey, accountId: account, syncFrom: from);
        }
        final opened = _list!.linkableAccounts.where((a) => a.accountId == account).firstOrNull;
        return LinkExisting(
          bank.accountKey,
          accountId: account,
          // Sent when the opening balance sets it, so what was shown is what is saved.
          syncFrom:
              draft.syncFrom ?? (opened?.openedFromBankOn == null ? null : _defaultFrom(opened!)),
          moveSyncedRows:
              draft.move &&
              !_list!.linkableAccounts.any((a) => a.accountId == account && a.openedFromBank),
        );
      case _Choice.create:
        final digits = draft.lastFour.text.trim();
        return CreateAccount(
          bank.accountKey,
          name: draft.name.text.trim(),
          type: draft.type!,
          openingBalance: draft.opening.ledger,
          lastFour: digits.isEmpty ? null : digits,
        );
    }
  }

  /// An account opened with the bank's balance starts no earlier than that day.
  CalendarDate _defaultFrom(LinkableAccount account) {
    final opened = account.openedFromBankOn;
    return opened != null && account.defaultSyncFrom.compareTo(opened) < 0
        ? opened
        : account.defaultSyncFrom;
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    final choices = _choices();
    if (choices.isEmpty) {
      Navigator.of(context).pop();
      return;
    }
    if (choices.any((c) => c is DontSync)) {
      final confirmed = await confirmAction(
        context,
        heading: l.bank_link_unlinkTitle,
        message: l.bank_link_unlinkNote,
        action: l.bank_link_SKIP,
        destructive: true,
      );
      if (!confirmed || !mounted) return;
    }
    setState(() {
      _saving = true;
      _error = null;
      _stale = false;
      _refusedBefore = null;
    });
    try {
      final saved = await ref.read(bankWriterProvider).saveLinks(widget.connectionId, choices);
      if (!mounted) return;
      if (saved.notMoved.isNotEmpty) {
        setState(() => _left = saved);
        return;
      }
      Navigator.of(context).pop(_savedText(saved));
    } on AppError catch (error) {
      if (!mounted) return;
      setState(() {
        _stale = error.code == 'provider-list-stale';
        if (error.code == 'sync-from-before-opening') {
          final day = error.params['openedFromBankOn'];
          if (day is String) _refusedBefore = CalendarDate.parse(day);
        }
        // The links may well be saved: it is the answer that did not come.
        _error = error.kind == AppErrorKind.noAnswer
            ? l.bank_link_noAnswer
            : writeFailureText(context, ref, error);
      });
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  String _savedText(SavedLinks saved) => [
    context.l10n.bank_saved,
    if (saved.moved > 0) context.l10n.bank_link_moved('${saved.moved}'),
  ].join(' ');

  List<Widget> _leftRows(BuildContext context, SavedLinks saved) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    return [
      Semantics(header: true, child: Text(l.bank_notMoved_heading, style: text.titleLarge)),
      CardNote(l.bank_notMoved_lede),
      fieldGap,
      for (final row in saved.notMoved) ...[
        Card(
          margin: EdgeInsetsDirectional.zero,
          child: Padding(
            padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Wrap(
                  alignment: WrapAlignment.spaceBetween,
                  spacing: SpaceTokens.s2,
                  children: [
                    Text(row.payee ?? l.transactions_noPayee, style: text.titleMedium),
                    AmountText(row.amount),
                  ],
                ),
                CardNote(context.date(row.date)),
                CardNote(context.message('bank.notMoved.${row.reason}')),
              ],
            ),
          ),
        ),
        const SizedBox(height: SpaceTokens.s2),
      ],
      FilledButton(
        onPressed: () => Navigator.of(context).pop(_savedText(saved)),
        child: Text(l.common_done),
      ),
    ];
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final list = _list;
    final left = _left;
    // Kept alive for the links' details, and read by the choices.
    ref.watch(bankConnectionsProvider);
    return Scaffold(
      appBar: AppBar(
        title: Text(l.bank_linkAccounts, maxLines: 2),
        leading: IconButton(
          icon: const Icon(Icons.close),
          tooltip: l.common_cancel,
          // Saved already: closing still says so.
          onPressed: _saving
              ? null
              : () => Navigator.of(context).pop(left == null ? null : _savedText(left)),
        ),
      ),
      body: SafeArea(
        child: Form(
          key: _form,
          // Every card is built, so every field is validated, however far down.
          child: SingleChildScrollView(
            padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (left != null) ..._leftRows(context, left),
                if (left == null && _error != null) ...[
                  NoticeBanner(text: _error!, icon: Icons.error_outline),
                  const SizedBox(height: SpaceTokens.s3),
                ],
                if (left == null && _loading) ...[
                  Semantics(liveRegion: true, child: Text(l.bank_link_loading)),
                  const SizedBox(height: SpaceTokens.s3),
                  const LinearProgressIndicator(),
                ] else if (left == null && (list == null || _stale))
                  Align(
                    alignment: AlignmentDirectional.centerStart,
                    child: OutlinedButton(
                      onPressed: online ? _load : null,
                      child: Text(list == null ? l.common_retry : l.bank_link_reload),
                    ),
                  ),
                if (left == null && list != null && !_loading) ...[
                  Sentence(l.bank_link_lede),
                  if (list.accounts.isNotEmpty) CardNote(l.bank_link_vaults),
                  if (list.listedAt case final at?)
                    Row(
                      children: [
                        Expanded(
                          child: CardNote(
                            l.bank_link_listedAt(
                              DateFormat.jm(context.localeName).format(at.toLocal()),
                            ),
                          ),
                        ),
                        TextButton(
                          onPressed: online ? () => _load(refresh: true) : null,
                          child: Text(l.bank_link_refresh),
                        ),
                      ],
                    ),
                  if (list.accounts.isEmpty) Sentence(l.bank_link_empty),
                  // SimpleFIN's own words: one line, or several folded under one.
                  if (list.messages.length == 1)
                    CardNote('${l.bank_messages} ${list.messages.single}')
                  else if (list.messages.length > 1)
                    ExpansionTile(
                      tilePadding: EdgeInsetsDirectional.zero,
                      title: Text(l.bank_messagesCount('${list.messages.length}')),
                      children: [for (final message in list.messages) CardNote(message)],
                    ),
                  fieldGap,
                  for (final bank in list.accounts) ...[
                    _card(context, bank, _drafts[bank.accountKey]!, list),
                    const SizedBox(height: SpaceTokens.s3),
                  ],
                  if (list.accounts.isNotEmpty)
                    FilledButton(
                      onPressed: online && !_saving && !_stale ? _save : null,
                      child: Text(_saving ? l.common_saving : l.bank_link_save),
                    ),
                ],
                const OfflineNote(),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _card(BuildContext context, BankAccountChoice bank, _Draft draft, ProviderList list) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final current = bank.linkedAccountId;
    final currency = bank.currency;
    final link = _linkOf(bank);
    final taken = _taken(bank);
    final accounts = [
      for (final a in list.linkableAccounts)
        if (a.currency == currency && !taken.contains(a.accountId)) a,
    ];
    final options = {
      for (final a in accounts) a.accountId: a.name,
      // An archived account keeps its link and is not offered anew.
      if (current != null && !accounts.any((a) => a.accountId == current))
        current: link?.accountName ?? '—',
    };
    final chosen = list.linkableAccounts.where((a) => a.accountId == draft.accountId).firstOrNull;
    final unchanged = current != null && draft.accountId == current;
    final defaultFrom = unchanged ? bank.syncFrom : (chosen == null ? null : _defaultFrom(chosen));
    final from = draft.syncFrom ?? defaultFrom;
    final opened = chosen?.openedFromBankOn;
    final moveOffered =
        draft.choice == _Choice.link &&
        // Its opening balance already holds those rows.
        !(chosen?.openedFromBank ?? false) &&
        (bank.syncedElsewhere > 0 || (current != null && !unchanged));
    final suggestion = list.linkableAccounts
        .where((a) => a.accountId == bank.suggestedAccountId)
        .firstOrNull;
    final balance = bank.balance;
    final asOf = bank.balanceAsOf == null
        ? null
        : context.date(CalendarDate.of(bank.balanceAsOf!.toLocal()));
    return Card(
      key: ValueKey(bank.accountKey),
      margin: EdgeInsetsDirectional.zero,
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Semantics(header: true, child: Text(bank.name, style: text.titleMedium)),
            CardNote(
              [
                ?bank.bankName,
                if (bank.lastFour != null) l.bank_link_endsIn(bank.lastFour!),
              ].join(' · '),
            ),
            if (balance != null && asOf != null)
              CardNote(l.bank_note_balance(context.money(balance), asOf)),
            if (currency == null)
              CardNote(l.bank_link_noCurrency)
            else
              // One choice per account (0.8.0): a dropdown rather than five radios. Its
              // follow-up fields appear under it; what is sent is the same as before.
              Padding(
                padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
                child: DropdownButtonFormField<_Choice>(
                  key: ValueKey('${bank.accountKey}-choice-${draft.choice.name}'),
                  initialValue: draft.choice,
                  isExpanded: true,
                  decoration: InputDecoration(labelText: l.bank_link_useAs),
                  items: [
                    for (final (value, label) in [
                      (_Choice.skip, l.bank_link_SKIP),
                      (_Choice.link, l.bank_link_option_LINK),
                      (_Choice.create, l.bank_link_option_CREATE),
                      (_Choice.invest, l.bank_link_option_INVEST),
                      (_Choice.loan, l.bank_link_option_LOAN),
                    ])
                      DropdownMenuItem(value: value, child: Text(label)),
                  ],
                  onChanged: _saving
                      ? null
                      : (value) {
                          if (value == null) return;
                          setState(() {
                            draft.choice = value;
                            if (value == _Choice.link && draft.accountId == null) {
                              final s = bank.suggestedAccountId;
                              if (options.containsKey(s)) draft.accountId = s;
                            }
                          });
                        },
                ),
              ),
            if (draft.choice == _Choice.skip && suggestion != null && current == null)
              CardNote(l.bank_link_suggestion(suggestion.name)),
            if (draft.choice == _Choice.link) ...[
              fieldGap,
              DropdownButtonFormField<String>(
                key: ValueKey('${bank.accountKey}-${draft.accountId}'),
                initialValue: options.containsKey(draft.accountId) ? draft.accountId : null,
                isExpanded: true,
                decoration: InputDecoration(labelText: l.bank_link_account),
                items: [
                  for (final option in options.entries)
                    DropdownMenuItem(value: option.key, child: Text(option.value)),
                ],
                validator: (value) => value == null ? l.validation_required : null,
                onChanged: (value) => setState(() {
                  draft
                    ..accountId = value
                    ..syncFrom = null
                    ..move = false;
                }),
              ),
              if (options.isEmpty) CardNote(l.bank_link_noneToLink),
              if (unchanged && bank.createdAccount)
                CardNote(l.bank_link_afterOpening)
              else if (from != null) ...[
                fieldGap,
                InkWell(
                  onTap: () => _pickDate(draft, from, opened),
                  child: Semantics(
                    button: true,
                    label: '${l.bank_link_syncFrom}, ${context.date(from)}',
                    excludeSemantics: true,
                    child: InputDecorator(
                      decoration: InputDecoration(
                        labelText: l.bank_link_syncFrom,
                        // Every Sync from earlier than the day the server named.
                        errorText: _refusedBefore != null && from.compareTo(_refusedBefore!) < 0
                            ? l.bank_link_tooEarly(context.date(_refusedBefore!))
                            : null,
                        errorMaxLines: 3,
                        suffixIcon: const Icon(Icons.calendar_today_outlined),
                      ),
                      child: Text(context.date(from)),
                    ),
                  ),
                ),
                // Nothing older can come into an account opened with the bank's balance.
                if (opened == null && defaultFrom != null && from.compareTo(defaultFrom) < 0)
                  CardNote(l.bank_link_earlier),
                if (opened != null) CardNote(l.bank_link_openedFrom(context.date(opened))),
              ],
            ],
            if (draft.choice == _Choice.invest) ...[
              fieldGap,
              DropdownButtonFormField<String?>(
                key: ValueKey('${bank.accountKey}-invest-${draft.assetId}'),
                initialValue: draft.assetId,
                isExpanded: true,
                decoration: InputDecoration(labelText: l.bank_link_investment),
                items: [
                  DropdownMenuItem(child: Text(l.bank_link_newInvestment)),
                  for (final option in _investmentsFor(bank, list))
                    DropdownMenuItem(value: option.assetId, child: Text(option.name)),
                ],
                onChanged: (value) => setState(() => draft.assetId = value),
              ),
              if (draft.assetId == null) ...[
                fieldGap,
                TextFormField(
                  controller: draft.investName,
                  maxLength: 60,
                  buildCounter: nearLimitCounter,
                  decoration: InputDecoration(labelText: l.bank_link_investmentName),
                  validator: (v) => (v ?? '').trim().isEmpty ? l.validation_required : null,
                ),
              ],
              CardNote(l.bank_link_investHint),
            ],
            if (draft.choice == _Choice.loan) ...[
              fieldGap,
              DropdownButtonFormField<String?>(
                key: ValueKey('${bank.accountKey}-loan-${draft.debtId}'),
                initialValue: draft.debtId,
                isExpanded: true,
                decoration: InputDecoration(labelText: l.bank_link_debt),
                items: [
                  DropdownMenuItem(child: Text(l.bank_link_newDebt)),
                  for (final option in _debtsFor(bank, list))
                    DropdownMenuItem(value: option.debtId, child: Text(option.name)),
                ],
                onChanged: (value) => setState(() => draft.debtId = value),
              ),
              if (draft.debtId == null) ...[
                fieldGap,
                TextFormField(
                  controller: draft.debtName,
                  maxLength: 60,
                  buildCounter: nearLimitCounter,
                  decoration: InputDecoration(labelText: l.bank_link_debtName),
                  validator: (v) => (v ?? '').trim().isEmpty ? l.validation_required : null,
                ),
                DropdownButtonFormField<String>(
                  key: ValueKey('${bank.accountKey}-loan-type'),
                  initialValue: draft.debtType,
                  isExpanded: true,
                  decoration: InputDecoration(labelText: l.bank_link_debtType),
                  items: [
                    for (final type in _loanTypes)
                      DropdownMenuItem(
                        value: type,
                        child: Text(context.message('debt.type.$type')),
                      ),
                  ],
                  onChanged: (value) => setState(() => draft.debtType = value ?? 'PERSONAL_LOAN'),
                ),
                fieldGap,
                TextFormField(
                  controller: draft.apr,
                  keyboardType: const TextInputType.numberWithOptions(decimal: true),
                  decoration: InputDecoration(labelText: l.bank_link_apr),
                  validator: (v) => RegExp(r'^\d{1,3}(\.\d{1,4})?$').hasMatch((v ?? '').trim())
                      ? null
                      : l.validation_required,
                ),
                fieldGap,
                TextFormField(
                  controller: draft.minimumPayment,
                  keyboardType: const TextInputType.numberWithOptions(decimal: true),
                  decoration: InputDecoration(labelText: l.bank_link_minimumPayment),
                  validator: (v) => RegExp(r'^\d{1,15}(\.\d{1,4})?$').hasMatch((v ?? '').trim())
                      ? null
                      : l.validation_required,
                ),
              ],
              CardNote(l.bank_link_loanHint),
            ],
            if (draft.choice == _Choice.create) ...[
              fieldGap,
              TextFormField(
                controller: draft.name,
                maxLength: 80,
                buildCounter: nearLimitCounter,
                decoration: InputDecoration(labelText: l.accounts_name),
                validator: (v) => (v ?? '').trim().isEmpty ? l.validation_required : null,
              ),
              DropdownButtonFormField<String>(
                initialValue: draft.type,
                isExpanded: true,
                decoration: InputDecoration(labelText: l.accounts_type),
                items: [
                  for (final type in accountTypes)
                    DropdownMenuItem(
                      value: type,
                      child: Text(context.message(accountTypeKey(type))),
                    ),
                ],
                validator: (value) => value == null ? l.validation_required : null,
                onChanged: (value) => setState(() {
                  draft.type = value;
                  draft.opening.card = value == 'CREDIT_CARD';
                }),
              ),
              fieldGap,
              TextFormField(
                controller: draft.lastFour,
                keyboardType: TextInputType.number,
                maxLength: 4,
                buildCounter: nearLimitCounter,
                decoration: InputDecoration(labelText: l.accounts_lastFour),
                validator: (v) => isLastFour(v ?? '') ? null : l.validation_required,
              ),
              // The figure and which side of zero it is on, so no keyboard needs a minus (#147).
              BalanceField(
                controller: draft.opening,
                label: draft.type == 'CREDIT_CARD'
                    ? l.accounts_openingOwed
                    : l.accounts_openingBalance,
                helper: asOf == null ? null : l.bank_link_openingHint(asOf),
                validator: (ledger) => draft.opening.figure.text.trim().isEmpty
                    ? l.validation_required
                    : (isOpeningBalance(ledger) ? null : l.validation_amount),
              ),
            ],
            if (moveOffered)
              CheckboxListTile(
                contentPadding: EdgeInsetsDirectional.zero,
                controlAffinity: ListTileControlAffinity.leading,
                value: draft.move,
                onChanged: (v) => setState(() => draft.move = v ?? false),
                // Names which way the rows go.
                title: Text(l.bank_link_move(options[draft.accountId] ?? l.bank_link_account)),
              ),
          ],
        ),
      ),
    );
  }

  /// Debts in the bank account's currency not chosen on another card (#165). The server already
  /// includes the one this bank account keeps.
  List<({String debtId, String name, String type, String currency})> _debtsFor(
    BankAccountChoice bank,
    ProviderList list,
  ) {
    final chosen = {
      for (final a in list.accounts)
        if (a.accountKey != bank.accountKey && _drafts[a.accountKey]!.choice == _Choice.loan)
          ?_drafts[a.accountKey]!.debtId,
    };
    return [
      for (final option in list.linkableDebts)
        if (option.currency == bank.currency && !chosen.contains(option.debtId)) option,
    ];
  }

  /// Investments in the bank account's currency not chosen on another card, and the one it already
  /// tracks (#99).
  List<({String assetId, String name, String currency})> _investmentsFor(
    BankAccountChoice bank,
    ProviderList list,
  ) {
    final chosen = {
      for (final a in list.accounts)
        if (a.accountKey != bank.accountKey && _drafts[a.accountKey]!.choice == _Choice.invest)
          ?_drafts[a.accountKey]!.assetId,
    };
    final own = [for (final c in _connections) ...c.investments]
        .where((link) => link.id == bank.investmentLinkId)
        .firstOrNull;
    return [
      for (final option in list.linkableInvestments)
        if (option.currency == bank.currency && !chosen.contains(option.assetId)) option,
      if (own != null && !list.linkableInvestments.any((o) => o.assetId == own.assetId))
        (assetId: own.assetId, name: own.assetName, currency: own.currency),
    ];
  }

  Future<void> _pickDate(_Draft draft, CalendarDate shown, CalendarDate? earliest) async {
    final today = CalendarDate.of(ref.read(clockProvider)());
    final picked = await showDatePicker(
      context: context,
      initialDate: (earliest != null && shown.compareTo(earliest) < 0 ? earliest : shown).forPicker,
      firstDate: earliest?.forPicker ?? DateTime(1970),
      lastDate: CalendarDate(today.year + 1, today.month, 1).forPicker,
    );
    if (picked != null && mounted) setState(() => draft.syncFrom = CalendarDate.of(picked));
  }
}
