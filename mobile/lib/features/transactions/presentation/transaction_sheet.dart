import 'dart:async';

import 'package:decimal/decimal.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/session/last_account.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/bills/presentation/match_to_bill.dart';
import 'package:nightjar/features/categories/data/categories.dart';
import 'package:nightjar/features/envelopes/data/envelopes.dart';
import 'package:nightjar/features/envelopes/domain/envelope.dart';
import 'package:nightjar/features/rules/data/rules.dart';
import 'package:nightjar/features/rules/presentation/rules_screen.dart';
import 'package:nightjar/features/tags/data/tags.dart';
import 'package:nightjar/features/transactions/data/plan_link_repository.dart';
import 'package:nightjar/features/transactions/data/transactions_repository.dart';
import 'package:nightjar/features/transactions/domain/requests.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/features/transactions/presentation/delete_message.dart';
import 'package:nightjar/features/transactions/presentation/duplicate_dialog.dart';
import 'package:nightjar/features/transactions/presentation/plan_link_field.dart';
import 'package:nightjar/features/transactions/presentation/split_editor.dart';
import 'package:nightjar/features/transactions/presentation/tags_field.dart';
import 'package:nightjar/l10n/gen/app_localizations.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/write_failure.dart';

/// Opens the entry sheet: [editing] null records a new transaction.
///
/// Returns the notice to show when something was saved, or null when nothing was.
Future<String?> showTransactionSheet(
  BuildContext context, {
  required List<Account> accounts,
  required List<Category> categories,
  Transaction? editing,
  String? defaultAccountId,
}) => Navigator.of(context, rootNavigator: true).push<String>(
  MaterialPageRoute(
    fullscreenDialog: true,
    builder: (_) => TransactionSheet(
      accounts: accounts,
      categories: categories,
      editing: editing,
      defaultAccountId: defaultAccountId,
    ),
  ),
);

/// Recording or correcting one transaction (transactions.md, UI).
///
/// - **The amount is typed unsigned and the direction is a separate choice**, "Money out" first
///   because it is the common case. The field is text with a decimal keyboard, never a number
///   field: what is typed is sent as typed, as a string (ADR-0006).
/// - **"Needs a category" is the first category**, and a choice — recording is never gated on
///   tidying up.
/// - **An edit cannot move the transaction to another account**, and says so instead of hiding it.
/// - **An edit sends only what changed**; an untouched sheet sends nothing.
/// - Archived accounts are not offered for a new entry, and archived categories not at all.
/// - **"Envelope" files new spending in one of its month's envelopes in the same save**, offered
///   only for money leaving an account in the household's currency — the server refuses the rest.
///   Nothing is chosen for the person: a transaction never files itself.
/// - **"Pays a bill" / "Paycheck" links it to what it settles in the same save** (#115), an optional
///   field that opens on nothing unless the server suggests a bill by rule or name (a new
///   transaction only, before an envelope is chosen). It and "Envelope" rule each other out: choosing one hides the
///   other, because a transaction has one owner. A refusal keeps the form filled in.
/// - **A new transaction asks "Already recorded?" first** when the server finds the same payment
///   within three days. Advisory: if it cannot be asked, the save goes ahead.
/// - **"Split" sits beside the category** (#96): two or more lines of amount and category, typed
///   unsigned, and Save waits until they add up. Not offered for a row in an envelope (or with one
///   chosen), and **neither Split nor Tags is offered on a server that has not listed its tags** —
///   a release-behind server refuses both fields, so they are only sent when used.
class TransactionSheet extends ConsumerStatefulWidget {
  const TransactionSheet({
    required this.accounts,
    required this.categories,
    this.editing,
    this.defaultAccountId,
    super.key,
  });

  final List<Account> accounts;
  final List<Category> categories;
  final Transaction? editing;
  final String? defaultAccountId;

  @override
  ConsumerState<TransactionSheet> createState() => _TransactionSheetState();
}

class _TransactionSheetState extends ConsumerState<TransactionSheet> {
  final _form = GlobalKey<FormState>();
  final _amount = TextEditingController();
  final _payee = TextEditingController();
  final _note = TextEditingController();
  final _scroll = ScrollController();
  final _tagText = TextEditingController();

  /// The split's lines; null is one category.
  List<SplitLineDraft>? _lines;
  int _nextLine = 0;
  List<String> _tags = const [];
  late String? _accountId;
  late CalendarDate _date;
  late Direction _direction;
  String? _categoryId;
  String? _envelopeId;

  /// The person has used the envelope field: the bill field is no longer filled in for them.
  bool _envelopeChosen = false;

  /// The body of `planLink` for the chosen bill or paycheck; null is nothing linked.
  Map<String, Object>? _planLink;

  /// The field is re-checking its choice against a form that just changed: not the moment to save.
  bool _planPending = false;
  TransactionStatus _status = TransactionStatus.cleared;
  List<String> _suggestions = const [];
  Timer? _debounce;
  String? _error;
  bool _busy = false;

  Transaction? get _editing => widget.editing;

  /// "Change it anyway" was pressed. The lock is the screen's, never the server's: a synced row's
  /// amount, date and account can still be changed, the person just has to mean it.
  bool _unlocked = false;

  /// Editing a row the bank wrote: its amount, date and account read as the bank's until unlocked.
  bool get _locked => (_editing?.synced ?? false) && !_unlocked;

  Future<void> _delete(Transaction row) async {
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.transactions_deleteHeading,
      message: l.transactions_deleteMessage,
      fuller: fullerDeleteMessage(context, ref, row),
      action: l.common_delete,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(transactionsWriterProvider).delete(row);
      if (mounted) Navigator.of(context).pop(l.transactions_deleted);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// Whether "Pays a bill" / "Paycheck" is offered: a new transaction, or an edit of an ordinary
  /// row nothing counts yet (a linked row has its own "See bill link"). The household's currency
  /// and the rest are the server's to say, and it answers with nothing to choose.
  bool get _offersPlanLink {
    final editing = _editing;
    if (editing == null) return true;
    return !editing.transfer && !editing.linkedToPlan && editing.envelope == null;
  }

  List<Account> get _openAccounts => widget.accounts.where((a) => !a.archived).toList();

  @override
  void initState() {
    super.initState();
    final editing = _editing;
    if (editing != null) {
      final form = TransactionForm.of(editing);
      _accountId = form.accountId;
      _date = form.date;
      _direction = form.direction;
      _amount.text = form.amount.text;
      _payee.text = form.payeeName;
      _categoryId = form.categoryId;
      _note.text = form.note;
      _status = form.status;
      _tags = form.tags ?? const [];
      // Editing a split row opens its lines.
      if (editing.isSplit) {
        _lines = [
          for (final line in editing.splits)
            SplitLineDraft(
              key: _nextLine++,
              categoryId: line.categoryId,
              categoryName: line.categoryName,
              amount: magnitudeOf(line.wireAmount),
            ),
        ];
      }
    } else {
      final open = _openAccounts;
      final preferred = widget.defaultAccountId;
      _accountId = open.any((a) => a.id == preferred)
          ? preferred
          : (open.isEmpty ? null : open.first.id);
      _date = CalendarDate.of(ref.read(clockProvider)());
      _direction = Direction.out;
    }
  }

  @override
  void dispose() {
    _debounce?.cancel();
    _amount.dispose();
    _payee.dispose();
    _note.dispose();
    _scroll.dispose();
    _tagText.dispose();
    for (final line in _lines ?? const <SplitLineDraft>[]) {
      line.dispose();
    }
    super.dispose();
  }

  /// Money out unless the person said otherwise: a typed minus sign wins over the toggle, as it
  /// does when saving.
  /// The debt whose payment only names this row (#170), so its amount is changed there (#176).
  String? get _amountLockedBy => switch (widget.editing?.debtPayment) {
    final payment? when !payment.recordedTransaction => payment.name,
    _ => null,
  };

  bool get _outgoing => _amount.text.trim().startsWith('-') || _direction == Direction.out;

  Account? get _account {
    for (final a in widget.accounts) {
      if (a.id == _accountId) return a;
    }
    return null;
  }

  /// The open envelopes "Envelope" may name for the sheet as it stands, or none when it is not
  /// offered: an edit, money arriving, or an account outside the household's currency. Read for
  /// the month the date is in, so moving the date to another month lists that month's.
  List<Envelope> _offeredEnvelopes({required bool watch}) {
    final base = ref.read(signedInProvider)?.membership?.baseCurrency;
    if (_editing != null || _direction != Direction.out || _account?.currency != base) {
      return const [];
    }
    final period = _date.iso.substring(0, 7);
    final page = watch
        ? ref.watch(envelopesProvider(period)).data
        : ref.read(envelopesProvider(period)).data;
    return [
      for (final envelope in page?.envelopes ?? const <Envelope>[])
        if (!envelope.archived) envelope,
    ];
  }

  /// The chosen envelope while it is still offered: one of another month is not left chosen.
  String? _envelopeIn(List<Envelope> offered) =>
      offered.any((envelope) => envelope.id == _envelopeId) ? _envelopeId : null;

  /// Whether this server has splits and tags: it has listed its tags, or the row already has them.
  bool _splitsAndTags({required bool watch}) {
    final editing = _editing;
    if (editing != null && (editing.isSplit || editing.tags.isNotEmpty)) return true;
    return tagsSupported(watch ? ref.watch(tagsProvider) : ref.read(tagsProvider));
  }

  /// "Split" is offered for money in or out that nothing owns whole (rule 15).
  bool _offersSplit(List<Envelope> envelopes, {required bool watch}) {
    final editing = _editing;
    if (editing != null && !editing.canSplit) return false;
    return _splitsAndTags(watch: watch) && _envelopeIn(envelopes) == null;
  }

  void _split() => setState(() {
    // Two lines; the first keeps the category already chosen.
    _lines = [
      SplitLineDraft(key: _nextLine++, categoryId: _categoryId),
      SplitLineDraft(key: _nextLine++),
    ];
  });

  void _unsplit() => setState(() {
    final lines = _lines ?? const <SplitLineDraft>[];
    if (lines.isNotEmpty) _categoryId = lines.first.categoryId;
    for (final line in lines) {
      line.dispose();
    }
    _lines = null;
  });

  Decimal? get _remainder => switch (_lines) {
    final List<SplitLineDraft> lines => splitRemainder(_amount.text, [
      for (final line in lines) line.amount.text,
    ]),
    null => null,
  };

  /// Save waits for a split that adds up.
  bool get _splitReady => _lines == null || _remainder == Decimal.zero;

  /// The chips, plus a name still in the box: a person who typed one and pressed Save meant it.
  List<String> get _tagsToSend =>
      addTagNames(_tags, _tagText.text).take(maxTagsPerTransaction).toList();

  void _payeeTyped(String typed) {
    // The "Pays a bill" field follows the payee; it waits a moment of its own before asking.
    setState(() {});
    _debounce?.cancel();
    if (typed.trim().length < 2) {
      setState(() => _suggestions = const []);
      return;
    }
    _debounce = Timer(const Duration(milliseconds: 350), () async {
      final found = await ref.read(transactionsWriterProvider).suggestPayees(typed.trim());
      if (mounted) {
        setState(() => _suggestions = found.where((s) => s != _payee.text.trim()).take(5).toList());
      }
    });
  }

  Future<void> _pickDate() async {
    final picked = await showDatePicker(
      context: context,
      initialDate: _date.forPicker,
      firstDate: DateTime(1970),
      lastDate: DateTime(2100),
    );
    if (picked != null) setState(() => _date = CalendarDate.of(picked));
  }

  /// "Already recorded?": asks the server for the same payment within three days, and if it finds
  /// one lets the person decide. **Advisory**: a check that cannot be made, or a server without it,
  /// is no reason to refuse a save, so this answers yes. Only a new transaction is checked.
  Future<bool> _confirmNotDuplicate(TransactionForm form) async {
    final found = await ref
        .read(planLinkApiProvider)
        .duplicates(
          accountId: form.accountId,
          amount: form.signedAmount,
          date: form.date,
          payeeName: form.payeeName,
        );
    if (found.duplicates.isEmpty || !mounted) return true;
    final save = await showDialog<bool>(
      context: context,
      builder: (_) => DuplicateDialog(matches: found.duplicates),
    );
    return save ?? false;
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false) || _planPending || !_splitReady) return;
    final accountId = _accountId;
    final amount = parseAmountInput(_amount.text, allowSign: true);
    if (accountId == null || amount is! ValidAmount) return;
    final splitsAndTags = _splitsAndTags(watch: false);
    final lines = _lines;
    final form = TransactionForm(
      accountId: accountId,
      date: _date,
      direction: _amount.text.trim().startsWith('-') ? Direction.out : _direction,
      amount: amount,
      payeeName: _payee.text,
      categoryId: _categoryId,
      note: _note.text,
      status: _status,
      envelopeId: _planLink == null && lines == null
          ? _envelopeIn(_offeredEnvelopes(watch: false))
          : null,
      planLink: _offersPlanLink ? _planLink : null,
      splits: lines == null
          ? null
          : [
              for (final line in lines)
                SplitForm(
                  amount: parseAmountInput(line.amount.text) as ValidAmount,
                  categoryId: line.categoryId,
                ),
            ],
      tags: splitsAndTags ? _tagsToSend : null,
    );
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final writer = ref.read(transactionsWriterProvider);
      final editing = _editing;
      if (editing == null) {
        if (!await _confirmNotDuplicate(form)) return;
        final linked = await writer.create(form);
        unawaited(
          ref.read(lastAccountProvider.notifier).remember(AccountAction.transaction, accountId),
        );
        if (mounted) {
          // The link found the loan already had this payment, so logged none (0.8.2).
          Navigator.of(context).pop(
            linked.alreadyLogged
                ? l.transactions_createdLinkedAlreadyLogged
                : linked.asked
                ? l.transactions_createdLinkedAsked
                : l.transactions_created,
          );
        }
      } else {
        final sent = await writer.update(editing, form);
        if (mounted) {
          Navigator.of(context).pop(
            sent == null
                ? null
                : sent.alreadyLogged
                ? l.transactions_updatedLinkedAlreadyLogged
                : sent.asked
                ? l.transactions_updatedLinkedAsked
                : l.transactions_updated,
          );
        }
      }
    } on AppError catch (error) {
      // A 409 is shown, and the ledger behind the sheet re-reads (mobile-app.md, Writes).
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
      // The refusal is at the top of the form and the person is at the Save button: bring it into
      // view, keeping everything they typed or chose.
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted && _scroll.hasClients) {
          _scroll.animateTo(0, duration: const Duration(milliseconds: 200), curve: Curves.easeOut);
        }
      });
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  List<CategoryChoice> _choices(List<Category> choosable) => [
    for (final cat in choosable)
      (
        id: cat.id,
        label: cat.parentName == null
            ? cat.name
            : context.l10n.transactions_categoryTrail(cat.parentName!, cat.name),
      ),
  ];

  Widget _categoryField(BuildContext context, List<Category> choosable) {
    final l = context.l10n;
    return DropdownButtonFormField<String?>(
      initialValue: _categoryId,
      isExpanded: true,
      decoration: InputDecoration(labelText: l.transactions_category),
      items: [
        DropdownMenuItem<String?>(child: Text(l.transactions_needsCategory)),
        for (final choice in _choices(choosable))
          DropdownMenuItem<String?>(value: choice.id, child: Text(choice.label)),
        // A row filed under a category since archived keeps it: it is offered so the sheet can
        // show it, and an edit that does not touch it does not send it.
        if (_categoryId != null && choosable.every((cat) => cat.id != _categoryId))
          DropdownMenuItem<String?>(value: _categoryId, child: Text(_editing?.categoryName ?? '')),
      ],
      onChanged: (value) => setState(() => _categoryId = value),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final editing = _editing;
    final online = canWriteNow(ref);
    final account = _account;
    final choosable = pickableCategories(widget.categories);
    final allEnvelopes = _offeredEnvelopes(watch: true);
    final lines = _lines;
    // A split row is not put in an envelope (rule 15): splitting hides the field.
    final envelopes = lines == null ? allEnvelopes : const <Envelope>[];
    final splitsAndTags = _splitsAndTags(watch: true);
    final offersSplit = _offersSplit(envelopes, watch: true);
    final knownTags = [
      for (final tag in ref.watch(tagsProvider).data?.tags ?? const <HouseholdTag>[]) tag.name,
    ];
    final error = _error;
    const gap = SizedBox(height: SpaceTokens.s4);
    final outgoing = _direction == Direction.out;

    final direction = Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(l.transactions_direction, style: text.labelLarge),
        const SizedBox(height: SpaceTokens.s2),
        SegmentedButton<Direction>(
          segments: [
            ButtonSegment(value: Direction.out, label: Text(l.transactions_directionOut)),
            ButtonSegment(value: Direction.into, label: Text(l.transactions_directionIn)),
          ],
          selected: {_direction},
          showSelectedIcon: false,
          onSelectionChanged: (s) => setState(() => _direction = s.first),
        ),
      ],
    );

    final amount = TextFormField(
      controller: _amount,
      // A row a debt payment only names (#170): its amount is the payment's (#176).
      readOnly: _amountLockedBy != null,
      keyboardType: const TextInputType.numberWithOptions(decimal: true),
      autocorrect: false,
      enableSuggestions: false,
      onChanged: (_) => setState(() {}),
      style: editing == null ? text.headlineSmall : null,
      decoration: InputDecoration(
        labelText: editing == null ? l.transactions_add_howMuch : l.transactions_amount,
        helperText: switch (_amountLockedBy) {
          final debt? => l.transactions_amountLockedByDebt(debt),
          null => account == null ? null : l.transactions_amountHint(account.currency),
        },
        helperMaxLines: 2,
      ),
      validator: (value) => parseAmountInput(value ?? '', allowSign: true) is ValidAmount
          ? null
          : l.validation_amount,
    );

    final payee = Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        TextFormField(
          controller: _payee,
          maxLength: 80,
          buildCounter: nearLimitCounter,
          autocorrect: false,
          onChanged: _payeeTyped,
          decoration: InputDecoration(
            labelText: editing != null
                ? l.transactions_payee
                : outgoing
                ? l.transactions_add_where
                : l.transactions_add_from,
            helperText: l.transactions_payeeHint,
          ),
        ),
        if (_suggestions.isNotEmpty)
          Wrap(
            spacing: SpaceTokens.s2,
            children: [
              for (final s in _suggestions)
                ActionChip(
                  label: Text(s),
                  onPressed: () => setState(() {
                    _payee.text = s;
                    _suggestions = const [];
                  }),
                ),
            ],
          ),
      ],
    );

    final remembered = ref.read(lastAccountProvider.notifier).pick(AccountAction.transaction, [
      for (final a in _openAccounts) a.id,
    ]);
    final accountField = editing == null
        ? DropdownButtonFormField<String>(
            initialValue: _accountId,
            isExpanded: true,
            decoration: InputDecoration(
              labelText: outgoing ? l.transactions_add_paidWith : l.transactions_add_into,
              helperText: _accountId != null && _accountId == remembered
                  ? l.transactions_add_lastUsed
                  : null,
            ),
            items: [
              for (final a in _openAccounts)
                DropdownMenuItem(value: a.id, child: Text('${a.label} (${a.currency})')),
            ],
            onChanged: (value) => setState(() => _accountId = value),
            validator: (value) => value == null ? l.validation_required : null,
          )
        : InputDecorator(
            decoration: InputDecoration(
              labelText: l.transactions_account,
              helperText: l.transactions_accountFixedHint,
            ),
            child: Text(account?.label ?? editing.accountName),
          );

    final dateField = InkWell(
      onTap: _pickDate,
      child: InputDecorator(
        decoration: InputDecoration(
          labelText: editing == null ? l.transactions_add_when : l.transactions_date,
          suffixIcon: const Icon(Icons.calendar_today_outlined),
        ),
        child: Text(context.date(_date)),
      ),
    );

    // The bank's three facts, each with its padlock, and the quiet way past them.
    Widget lockedLine(String label, String value) => Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
      child: Row(
        children: [
          Icon(Icons.lock_outline, size: SizeTokens.chipIcon, color: c.ink3),
          const SizedBox(width: SpaceTokens.s2),
          Expanded(child: Text(l.transactions_edit_locked(label, value))),
        ],
      ),
    );
    final locked = DecoratedBox(
      decoration: BoxDecoration(
        color: c.bankSoft,
        borderRadius: BorderRadius.circular(RadiusTokens.lg),
      ),
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(l.transactions_edit_syncedNote, style: text.bodyMedium),
            lockedLine(l.transactions_amount, _amount.text),
            lockedLine(l.transactions_date, context.date(_date)),
            lockedLine(l.transactions_account, account?.label ?? editing?.accountName ?? ''),
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: TextButton(
                onPressed: () => setState(() => _unlocked = true),
                child: Text(l.transactions_edit_changeAnyway),
              ),
            ),
          ],
        ),
      ),
    );

    final category = lines != null
        ? SplitEditor(
            lines: lines,
            categories: _choices(choosable),
            remainder: _remainder,
            currency: account?.currency,
            onChanged: () => setState(() {}),
            onAdd: () => setState(() => lines.add(SplitLineDraft(key: _nextLine++))),
            onRemove: (line) => setState(() {
              lines.remove(line);
              line.dispose();
            }),
            onUnsplit: _unsplit,
          )
        : Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Expanded(child: _categoryField(context, choosable)),
              if (offersSplit) ...[
                const SizedBox(width: SpaceTokens.s2),
                Padding(
                  padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
                  child: OutlinedButton.icon(
                    onPressed: _split,
                    icon: const Icon(Icons.call_split),
                    label: Text(l.transactions_splitStart),
                  ),
                ),
              ],
            ],
          );

    final tags = splitsAndTags
        ? Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s4),
            child: TagsField(
              controller: _tagText,
              chosen: _tags,
              known: knownTags,
              onChanged: (next) => setState(() => _tags = next),
            ),
          )
        : null;

    final offersEnvelope = envelopes.isNotEmpty && _planLink == null;
    final chosenEnvelope = _envelopeIn(envelopes);
    void chooseEnvelope(String? id) => setState(() {
      _envelopeId = id;
      _envelopeChosen = true;
    });
    final envelopeDropdown = offersEnvelope
        ? Padding(
            padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s4),
            child: DropdownButtonFormField<String?>(
              key: ValueKey('envelope-$chosenEnvelope'),
              initialValue: chosenEnvelope,
              isExpanded: true,
              decoration: InputDecoration(
                labelText: l.transactions_envelope,
                helperText: l.transactions_envelopeHint,
                helperMaxLines: 6,
              ),
              items: [
                DropdownMenuItem<String?>(child: Text(l.transactions_noEnvelope)),
                for (final envelope in envelopes)
                  DropdownMenuItem<String?>(value: envelope.id, child: Text(envelope.name)),
              ],
              onChanged: chooseEnvelope,
            ),
          )
        : null;
    // Adding: the envelopes as chips with what each has left, so the choice is one tap.
    final envelopeChips = offersEnvelope
        ? Padding(
            padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s4),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(l.transactions_add_whichEnvelope, style: text.labelLarge),
                const SizedBox(height: SpaceTokens.s2),
                Wrap(
                  spacing: SpaceTokens.s2,
                  runSpacing: SpaceTokens.s2,
                  children: [
                    for (final envelope in envelopes)
                      ChoiceChip(
                        label: Text(
                          l.transactions_add_envelopeLeft(
                            envelope.name,
                            context.money(envelope.remaining),
                          ),
                        ),
                        selected: chosenEnvelope == envelope.id,
                        onSelected: (_) => chooseEnvelope(envelope.id),
                      ),
                    ChoiceChip(
                      label: Text(l.transactions_add_none),
                      selected: chosenEnvelope == null,
                      onSelected: (_) => chooseEnvelope(null),
                    ),
                  ],
                ),
              ],
            ),
          )
        : null;

    // One owner per transaction: a chosen envelope hides this, and a chosen bill hides the
    // envelope above.
    final planField = _offersPlanLink && chosenEnvelope == null
        ? PlanLinkField(
            // Stable across the envelope field coming and going above it, or the choice is lost.
            key: const ValueKey('plan-link-field'),
            date: _date,
            outgoing: _outgoing,
            accountId: _accountId,
            currency: account?.currency,
            accountName: account?.name,
            amount: () => _amount.text,
            payeeName: _payee.text,
            prefill: _editing == null && !_envelopeChosen,
            onChanged: (body) => setState(() => _planLink = body),
            onPending: ({required pending}) => setState(() => _planPending = pending),
          )
        : null;

    final note = TextFormField(
      controller: _note,
      maxLength: 500,
      buildCounter: nearLimitCounter,
      decoration: InputDecoration(
        labelText: l.transactions_note,
        helperText: l.transactions_noteHint,
      ),
    );

    final status = <Widget>[
      Text(l.transactions_statusLabel, style: text.labelLarge),
      const SizedBox(height: SpaceTokens.s2),
      SegmentedButton<TransactionStatus>(
        segments: [
          for (final s in TransactionStatus.settable)
            ButtonSegment(value: s, label: Text(context.message(s.messageKey))),
        ],
        selected: {_status},
        showSelectedIcon: false,
        onSelectionChanged: (s) => setState(() => _status = s.first),
      ),
      Padding(
        padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
        child: Text(l.transactions_statusHint, style: text.bodySmall?.copyWith(color: c.ink2)),
      ),
    ];

    return Scaffold(
      appBar: AppBar(
        title: Text(
          editing == null ? l.transactions_addSpending : l.transactions_editTitle,
          maxLines: 2,
        ),
        leading: IconButton(
          icon: const Icon(Icons.close),
          tooltip: l.common_cancel,
          onPressed: _busy ? null : () => Navigator.of(context).pop(),
        ),
      ),
      body: SafeArea(
        child: Form(
          key: _form,
          child: ListView(
            controller: _scroll,
            padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
            children: [
              if (error != null) ...[NoticeBanner(text: error), gap],
              if (editing == null) ...[
                // Add spending: how much and where first, the rest folded away (transactions.md).
                direction,
                gap,
                amount,
                gap,
                payee,
                gap,
                ?envelopeChips,
                accountField,
                gap,
                dateField,
                gap,
                ?planField,
                ExpansionTile(
                  // No divider lines above and below the fold, open or shut.
                  shape: const Border(),
                  collapsedShape: const Border(),
                  tilePadding: EdgeInsetsDirectional.zero,
                  childrenPadding: EdgeInsetsDirectional.zero,
                  expandedCrossAxisAlignment: CrossAxisAlignment.stretch,
                  // Open when something in it was already chosen, so nothing is hidden.
                  initiallyExpanded: lines != null || _tags.isNotEmpty || _categoryId != null,
                  title: Text('+ ${l.transactions_add_more}', style: text.labelLarge),
                  children: [gap, category, ?tags, gap, note, gap, ...status],
                ),
                gap,
              ] else ...[
                if (_locked) ...[
                  locked,
                  gap,
                ] else ...[
                  accountField,
                  gap,
                  dateField,
                  gap,
                  direction,
                  gap,
                  amount,
                  gap,
                ],
                payee,
                gap,
                category,
                ?tags,
                gap,
                ?envelopeDropdown,
                ?planField,
                note,
                gap,
                ...status,
                gap,
              ],
              FilledButton(
                onPressed: _busy || !online || _planPending || !_splitReady ? null : _save,
                child: Text(_busy ? l.common_saving : l.common_save),
              ),
              const OfflineNote(),
              // #97: a rule from this row, prefilled. The row itself is not changed.
              if (editing case final row?
                  when row.payeeName != null && !row.transfer && !row.balanceCorrection)
                Align(
                  alignment: AlignmentDirectional.centerStart,
                  child: TextButton(
                    onPressed: _busy
                        ? null
                        : () => Navigator.of(context).pushReplacement(
                            MaterialPageRoute<void>(
                              builder: (_) => RulesScreen(
                                pushed: true,
                                draft: RuleDraft(
                                  matchText: row.payeeName!,
                                  categoryId: row.categoryId,
                                ),
                              ),
                            ),
                          ),
                    child: Text(l.rules_fromRow),
                  ),
                ),
              // #163, #170: "Match to a bill or debt", for money out. A bill needs the payee (it
              // saves the name); a debt needs a row nothing else owns.
              if (editing case final row?
                  when !row.transfer &&
                      !row.balanceCorrection &&
                      row.amount.isNegative &&
                      // A split row's lines divide it: no one bill or debt takes the whole of it.
                      !row.isSplit &&
                      (row.payeeName != null || row.debtPayment != null || row.canBeDebtPayment))
                MatchToBill(
                  transactionId: row.id,
                  payee: row.payeeName,
                  date: row.date,
                  amount: row.amount,
                  debtsAllowed: row.canBeDebtPayment,
                  debtPayment: row.debtPayment,
                  enabled: !_busy,
                ),
              // Delete lives here now, out of the row: a correction and a transfer leg are
              // removed from the detail sheet, where their own rules are said.
              if (editing case final row? when !row.transfer && !row.balanceCorrection)
                Align(
                  alignment: AlignmentDirectional.centerStart,
                  child: TextButton(
                    style: TextButton.styleFrom(foregroundColor: c.negative),
                    onPressed: _busy || !online ? null : () => _delete(row),
                    child: Text(l.common_delete),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

/// The sentence for an amount the person typed, when it cannot be sent.
String amountProblemText(AppLocalizations l, AmountProblem problem, {bool unsigned = false}) =>
    unsigned ? l.validation_positiveAmount : l.validation_amount;
