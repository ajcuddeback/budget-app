import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/accounts/presentation/account_choice.dart';
import 'package:nightjar/features/bills/data/bill_suggestions.dart';
import 'package:nightjar/features/bills/data/bills_repository.dart';
import 'package:nightjar/features/bills/data/statement_names.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/bills/domain/requests.dart';
import 'package:nightjar/features/bills/domain/terms.dart';
import 'package:nightjar/features/bills/presentation/schedule_fields.dart';
import 'package:nightjar/features/bills/presentation/statement_names_field.dart';
import 'package:nightjar/features/categories/data/categories.dart';
import 'package:nightjar/features/debt/data/debt_repository.dart';
import 'package:nightjar/features/debt/domain/debt.dart';
import 'package:nightjar/features/debt/presentation/debt_formats.dart';
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/pay_link.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/terms_history_list.dart';

/// Set a bill up, or change your mind about one (bills-and-income.md, UI).
///
/// - **Amounts are text with a decimal keyboard**, sent as typed — never a number field (ADR-0006).
/// - **Changing the schedule's kind clears the parameters that stopped applying.**
/// - **A tolerance appears only when the amount varies**, and the two are sent together.
/// - **An edit sends only what changed**; an untouched sheet sends nothing.
/// - **A changed amount asks "From when?"** (ADR-0056), defaulting to today, and the date travels
///   only beside that change. **Amount history** lists what the amount has been, newest first, and
///   removes a later change after a confirm — the server keeps the first row.
class BillSheet extends ConsumerStatefulWidget {
  const BillSheet({
    required this.categories,
    required this.currency,
    this.accounts = const [],
    this.bill,
    this.suggestion,
    this.saveUpOffered = false,
    super.key,
  });

  /// Whether the server offers "Save up for it" (#212): `saveUpOffered` on the bills list. Off, the
  /// switch is not shown and the sheet sends exactly what it sent before.
  final bool saveUpOffered;

  final Bill? bill;

  /// #98: the steady charge a new bill is started from. It fills the form, and once the bill is
  /// saved the payee is linked to it, so it is not offered again.
  final BillSuggestion? suggestion;
  final List<Category> categories;

  /// Every account; "Paid from" offers the open ones in [currency].
  final List<Account> accounts;
  final String currency;

  @override
  ConsumerState<BillSheet> createState() => _BillSheetState();
}

class _BillSheetState extends ConsumerState<BillSheet> {
  final _form = GlobalKey<FormState>();
  late final BillSuggestion? _from = widget.bill == null ? widget.suggestion : null;

  /// "How it shows on your statement" (#163): what the sheet shows, and what was there before (null
  /// while an edit's own have not been read). A new bill from a suggestion starts with what its
  /// link will save, so saving it as it stands sends nothing more.
  late List<StatementNameDraft> _names = _from == null
      ? const []
      : [
          StatementNameDraft(
            matchText: _from.payeeName,
            matchKind: MatchKind.exact,
            accountId: _from.accountId,
          ),
        ];
  late List<StatementNameDraft>? _namesBefore = widget.bill == null ? _names : null;
  late final TextEditingController _name = TextEditingController(
    text: widget.bill?.name ?? _cut(_from?.payeeName ?? ''),
  );
  late final TextEditingController _amount = TextEditingController(
    text: widget.bill != null
        ? trimAmount(widget.bill!.expectedAmount)
        : (_from == null ? '' : trimAmount(_from.amount)),
  );
  late final TextEditingController _tolerance = TextEditingController(
    text: widget.bill?.tolerance != null
        ? trimAmount(widget.bill!.tolerance!)
        : (_from?.tolerance == null ? '' : trimAmount(_from!.tolerance!)),
  );
  late ScheduleForm _schedule = widget.bill != null
      ? ScheduleForm.of(widget.bill!.schedule)
      : (_from == null ? const ScheduleForm() : ScheduleForm.of(_from.schedule));
  late String? _categoryId = widget.bill?.categoryId ?? _from?.categoryId;
  late bool _varies = widget.bill?.amountVaries ?? _from?.amountVaries ?? false;

  /// A payee may be longer than a bill's name.
  static String _cut(String name) => name.length > 60 ? name.substring(0, 60) : name;
  late CalendarDate? _startDate = widget.bill?.startDate;

  /// "Ends on" (#85): from the bill, so an edit that leaves it sends nothing about it.
  late CalendarDate? _endDate = widget.bill?.endDate;
  late String? _paidFrom =
      widget.bill?.paidFromAccountId ??
      // A suggestion's account, when it is one "Paid from" offers.
      payableAccounts(
        widget.accounts,
        widget.currency,
      ).where((a) => a.id == _from?.accountId).firstOrNull?.id;
  late final TextEditingController _payUrl = TextEditingController(text: widget.bill?.payUrl ?? '');

  /// "Save up for it" (#212): on for a bill already saving up, with its account.
  late bool _saveUpOn = widget.bill?.saveUp?.open ?? false;
  late String? _saveUpAccount = (widget.bill?.saveUp?.open ?? false)
      ? widget.bill?.saveUp?.accountId
      : null;
  final TextEditingController _alreadySaved = TextEditingController();

  /// "This bill pays off a debt": null for no, else whether it creates one (true) or links one.
  bool? _debtCreates;
  String? _debtId;
  DebtType? _debtType;
  final TextEditingController _debtName = TextEditingController();
  final TextEditingController _debtBalance = TextEditingController();
  final TextEditingController _debtApr = TextEditingController();
  late CalendarDate _debtBalanceDate = CalendarDate.of(DateTime.now());
  AppError? _error;
  bool _busy = false;

  /// "From when?": today unless somebody says otherwise (ADR-0056).
  late CalendarDate _effectiveFrom = CalendarDate.of(ref.read(clockProvider)());
  Set<String> _refused = const {};

  @override
  void initState() {
    super.initState();
    // An edit's own names, read once: what the sheet starts from and compares with at save.
    if (widget.bill case final bill?) {
      ref.listenManual(statementNamesProvider(bill.id), (_, next) {
        final loaded = next.data;
        if (_namesBefore == null && loaded != null && mounted) {
          setState(() {
            _names = loaded;
            _namesBefore = loaded;
          });
        }
      }, fireImmediately: true);
    }
  }

  @override
  void dispose() {
    _name.dispose();
    _amount.dispose();
    _tolerance.dispose();
    _payUrl.dispose();
    _debtName.dispose();
    _debtBalance.dispose();
    _debtApr.dispose();
    _alreadySaved.dispose();
    super.dispose();
  }

  BillDebtForm? get _debt => switch (_debtCreates) {
    null => null,
    true => BillDebtForm.create(
      name: _debtName.text,
      type: _debtType!.wire,
      balance: _debtBalance.text,
      balanceDate: _debtBalanceDate,
      apr: _debtApr.text,
    ),
    false => BillDebtForm.link(_debtId!),
  };

  BillForm _current({required bool withDebt}) => BillForm(
    name: _name.text,
    expectedAmount: _amount.text,
    schedule: _schedule,
    categoryId: _categoryId,
    amountVaries: _varies,
    tolerance: _varies ? _tolerance.text : '',
    startDate: _startDate,
    endDate: _endDate,
    paidFromAccountId: _paidFrom,
    debt: withDebt ? _debt : null,
    payUrl: _payUrl.text,
    effectiveFrom: _effectiveFrom,
    // Only when the switch could be shown: a server that does not offer it is sent nothing new.
    saveUp: _offersSaveUp || (widget.bill?.saveUp?.open ?? false)
        ? BillSaveUpForm(on: _savingUp, accountId: _saveUpAccount, alreadySaved: _alreadySaved.text)
        : null,
  );

  /// The switch is shown when the server offers it (or the bill already saves up), the schedule
  /// allows it (D3) and the bill pays off no debt (D4).
  bool get _offersSaveUp =>
      (widget.saveUpOffered || (widget.bill?.saveUp?.open ?? false)) &&
      saveUpAllowed(_schedule.kind, hasDate: _schedule.anchorDate != null) &&
      widget.bill?.debtId == null &&
      _debtCreates == null;

  bool get _savingUp => _offersSaveUp && _saveUpOn;

  List<Widget> _saveUpFields(BuildContext context) {
    if (!_offersSaveUp) return const [];
    final l = context.l10n;
    final own = widget.bill?.saveUp;
    final saving = own != null && own.open;
    final into = [
      for (final account in payableAccounts(widget.accounts, widget.currency))
        if (account.type != 'CREDIT_CARD') account,
    ];
    // The account it already saves into when the list no longer offers it (archived, say): still
    // named, so keeping it changes nothing and sends nothing, as on the web.
    final kept = own != null && own.open && !into.any((a) => a.id == own.accountId) ? own : null;
    return [
      SwitchListTile(
        value: _saveUpOn,
        contentPadding: EdgeInsetsDirectional.zero,
        title: Text(l.bills_saveUp_switch),
        onChanged: (on) => setState(() => _saveUpOn = on),
      ),
      if (_saveUpOn) ...[
        DropdownButtonFormField<String?>(
          initialValue:
              into.any((a) => a.id == _saveUpAccount) ||
                  (kept != null && kept.accountId == _saveUpAccount)
              ? _saveUpAccount
              : null,
          isExpanded: true,
          decoration: InputDecoration(
            labelText: l.bills_saveUp_into,
            helperText: saving
                ? l.bills_saveUp_plan(
                    context.money(Money.fromWire(own.monthly, widget.currency)),
                    context.date(own.dueOn),
                  )
                : l.bills_saveUp_hint,
            helperMaxLines: 2,
          ),
          hint: Text(l.bills_saveUp_choose),
          items: [
            for (final account in into)
              DropdownMenuItem<String?>(value: account.id, child: Text(account.name)),
            if (kept != null)
              DropdownMenuItem<String?>(
                value: kept.accountId,
                child: Text(
                  kept.accountArchived
                      ? l.bills_paidFromArchived(kept.accountName)
                      : kept.accountName,
                ),
              ),
          ],
          onChanged: (id) => setState(() => _saveUpAccount = id),
          validator: (id) => id == null ? l.validation_required : null,
        ),
        if (!saving) ...[
          fieldGap,
          TextFormField(
            controller: _alreadySaved,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(labelText: l.bills_saveUp_alreadySaved, hintText: '0.00'),
            validator: (value) =>
                (value ?? '').trim().isEmpty ? null : amountProblem(context, value),
          ),
        ],
      ] else if (saving)
        Text(
          l.bills_saveUp_offStays(
            context.money(Money.fromWire(own.saved, widget.currency)),
            own.accountName,
          ),
          style: Theme.of(context).textTheme.bodySmall,
        ),
      fieldGap,
    ];
  }

  /// Whether the form changes a field a bill dates — the amount, or whether and by how much it
  /// varies. Worked out from the patch the form would send, so the question is asked exactly when
  /// its answer would be sent. Never on a new bill, whose first amount has no earlier date to keep.
  bool get _asksFromWhen {
    final bill = widget.bill;
    return bill != null && billPatchChangesAmount(billPatch(bill, _current(withDebt: false)));
  }

  Future<void> _pickFrom() async {
    final picked = await showDatePicker(
      context: context,
      initialDate: _effectiveFrom.forPicker,
      firstDate: DateTime(1900),
      lastDate: DateTime(2100, 12, 31),
    );
    if (picked != null) {
      setState(() {
        _effectiveFrom = CalendarDate.of(picked);
        _refused = _refused.difference({'effectiveFrom'});
      });
      _form.currentState?.validate();
    }
  }

  String? _fromProblem() {
    if (!_asksFromWhen) return null;
    if (_refused.contains('effectiveFrom') || _effectiveFrom.year < 1900) {
      return context.l10n.terms_bill_fromInvalid;
    }
    return null;
  }

  /// Asks, then removes one change of amount by its own id. The amount falls back to the row before
  /// it, so the sheet closes and the screen re-reads rather than showing a form for an amount that
  /// is no longer the bill's. A refusal is said at the top of the sheet.
  Future<void> _removeTerms(String termsId) async {
    final bill = widget.bill;
    if (bill == null || _busy) return;
    final l = context.l10n;
    if (!canWriteNow(ref)) {
      setState(() => _error = const AppError.offline());
      return;
    }
    final sure = await confirmAction(
      context,
      heading: l.terms_bill_removeTitle,
      message: l.terms_bill_removeBody,
      action: l.terms_remove,
      destructive: true,
    );
    if (!sure || !mounted) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(billsWriterProvider).removeTerms(bill.id, termsId);
      if (mounted) Navigator.of(context).pop(l.terms_removed);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// *Amount history*, once there is more than the starting amount to say. Absent for a new bill
  /// and for a server a release behind (404), which is no error.
  List<Widget> _history(BuildContext context) {
    final bill = widget.bill;
    if (bill == null) return const [];
    final snapshot = ref.watch(billTermsProvider(bill.id));
    final rows = snapshot.error?.status == 404 ? null : snapshot.data;
    if (rows == null || rows.length < 2) return const [];
    final l = context.l10n;
    return [
      fieldGap,
      Semantics(
        header: true,
        child: Text(l.terms_bill_heading, style: Theme.of(context).textTheme.titleSmall),
      ),
      CardNote(l.terms_bill_lede),
      TermsHistoryList(
        rows: billTermsHistory(rows, formatsOf(context)),
        label: l.terms_bill_heading,
        canRemove: true,
        busy: _busy,
        onRemove: _removeTerms,
      ),
    ];
  }

  Widget _fromField(BuildContext context) {
    final l = context.l10n;
    return FormField<CalendarDate>(
      // Keyed: an error banner can be inserted above the fields, and a field that moved down the
      // list would be rebuilt without the sentence the server just earned it.
      key: const ValueKey('bill-effective-from'),
      validator: (_) => _fromProblem(),
      builder: (field) => Semantics(
        button: true,
        label: l.terms_bill_fromWhen,
        child: InkWell(
          onTap: _busy ? null : _pickFrom,
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: l.terms_bill_fromWhen,
              helperText: l.terms_bill_fromWhenHint,
              helperMaxLines: 3,
              // Also read from the state: a field scrolled out of a long sheet loses its own error.
              errorText:
                  field.errorText ?? (_refused.contains('effectiveFrom') ? _fromProblem() : null),
              suffixIcon: const Icon(Icons.calendar_today_outlined),
            ),
            child: Text(context.date(_effectiveFrom)),
          ),
        ),
      ),
    );
  }

  /// A name whose kind this app does not know: saving would rewrite it as *contains*.
  bool _unknownKind = false;

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    if (_namesChanged && _names.any((name) => name.unknownKind != null)) {
      setState(() => _unknownKind = true);
      return;
    }
    final form = _current(withDebt: true);
    setState(() {
      _busy = true;
      _error = null;
      _refused = const {};
    });
    try {
      final writer = ref.read(billsWriterProvider);
      final bill = widget.bill;
      if (bill == null) {
        final created = await writer.createBill(form);
        final from = _from;
        if (from != null && created != null) {
          // The bill exists either way; the link only stops it being offered again and lets later
          // charges attach themselves, so a refusal here is not the save's failure.
          try {
            await ref.read(billSuggestionsWriterProvider).link(from, created);
          } on AppError {
            // Said nowhere: the suggestion simply stays until answered.
          }
        }
        final names = created == null || await _saveNames(created);
        if (mounted) {
          Navigator.of(context).pop(names ? l.bills_created : l.billMatch_field_saveFailed);
        }
      } else {
        final sent = await writer.updateBill(bill, form);
        final names = await _saveNames(bill.id);
        final changed = sent || _namesChanged;
        if (mounted) {
          Navigator.of(context)
              .pop(!names ? l.billMatch_field_saveFailed : (changed ? l.bills_updated : null));
        }
      }
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) {
        setState(() {
          _error = error;
          _refused = error.fields.toSet();
        });
        _form.currentState?.validate();
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// The names as they would be sent: trimmed, blanks left out.
  List<StatementNameDraft> get _cleanNames => [
    for (final name in _names)
      if (name.matchText.trim().isNotEmpty) name.copyWith(matchText: name.matchText.trim()),
  ];

  bool get _namesChanged {
    final before = _namesBefore;
    return before != null && !sameNames(before, _cleanNames);
  }

  /// "How it shows on your statement", after the bill is saved: the bill exists either way, so a
  /// refusal here says so plainly rather than failing the save. True when nothing was refused.
  Future<bool> _saveNames(String billId) async {
    if (!_namesChanged) return true;
    try {
      await ref.read(statementNamesWriterProvider).replace(billId, _cleanNames);
      return true;
    } on AppError {
      return false;
    }
  }

  /// "This bill pays off a debt": create it from the bill, or link one no bill pays yet. A bill
  /// already paying a debt names it instead; the link is changed on the debt.
  List<Widget> _debtFields(BuildContext context) {
    final l = context.l10n;
    final linked = widget.bill?.debtName;
    if (linked != null) return [Text(l.bills_debt_linked(linked)), fieldGap];
    final creates = _debtCreates;
    // Read only once linking is chosen: the debts are this choice's alone.
    final linkable = creates != false
        ? const <Debt>[]
        : [
            for (final debt in ref.watch(debtsProvider).data?.debts ?? const <Debt>[])
              if (debt.billId == null && !debt.archived && !debt.balanceFromAccount) debt,
          ];
    String? required(String? value) => (value ?? '').trim().isEmpty ? l.validation_required : null;
    return [
      CheckboxListTile(
        value: creates != null,
        contentPadding: EdgeInsetsDirectional.zero,
        controlAffinity: ListTileControlAffinity.leading,
        title: Text(l.bills_debt_paysOff),
        onChanged: (on) => setState(() {
          _debtCreates = (on ?? false) ? true : null;
          // Prefilled from the bill: the name, editable. The minimum is the bill's amount.
          if (_debtCreates == true && _debtName.text.isEmpty) _debtName.text = _name.text;
        }),
      ),
      if (creates != null) ...[
        SegmentedButton<bool>(
          segments: [
            ButtonSegment(value: true, label: Text(l.bills_debt_create)),
            ButtonSegment(value: false, label: Text(l.bills_debt_link)),
          ],
          selected: {creates},
          onSelectionChanged: (chosen) => setState(() => _debtCreates = chosen.first),
        ),
        fieldGap,
      ],
      if (creates == true) ...[
        Text(l.bills_debt_createHint, style: Theme.of(context).textTheme.bodySmall),
        fieldGap,
        TextFormField(
          controller: _debtName,
          maxLength: 60,
          buildCounter: nearLimitCounter,
          decoration: InputDecoration(labelText: l.debt_field_name),
        ),
        fieldGap,
        DropdownButtonFormField<DebtType>(
          initialValue: _debtType,
          isExpanded: true,
          hint: Text(l.bills_choose),
          decoration: InputDecoration(labelText: l.debt_field_type),
          items: [
            for (final type in DebtType.values)
              DropdownMenuItem(value: type, child: Text(context.message(type.messageKey))),
          ],
          onChanged: (type) => setState(() => _debtType = type),
          validator: (type) => type == null ? l.validation_required : null,
        ),
        fieldGap,
        TextFormField(
          controller: _debtBalance,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          decoration: InputDecoration(labelText: l.debt_field_balance),
          validator: (value) => amountProblem(context, value),
        ),
        fieldGap,
        InkWell(
          onTap: () async {
            final picked = await showDatePicker(
              context: context,
              initialDate: _debtBalanceDate.forPicker,
              firstDate: DateTime(1970),
              lastDate: DateTime.now(),
            );
            if (picked != null) setState(() => _debtBalanceDate = CalendarDate.of(picked));
          },
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: l.debt_field_balanceDate,
              suffixIcon: const Icon(Icons.calendar_today_outlined),
            ),
            child: Text(context.date(_debtBalanceDate)),
          ),
        ),
        fieldGap,
        TextFormField(
          controller: _debtApr,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          decoration: InputDecoration(labelText: l.debt_field_apr),
          validator: required,
        ),
        fieldGap,
      ],
      if (creates == false) ...[
        DropdownButtonFormField<String>(
          initialValue: _debtId,
          isExpanded: true,
          hint: Text(l.bills_choose),
          decoration: InputDecoration(
            labelText: l.bills_debt_which,
            helperText: linkable.isEmpty ? l.bills_debt_noneToLink : null,
            helperMaxLines: 3,
          ),
          items: [
            for (final debt in linkable) DropdownMenuItem(value: debt.id, child: Text(debt.name)),
          ],
          onChanged: (id) => setState(() => _debtId = id),
          validator: (id) => id == null ? l.validation_required : null,
        ),
        fieldGap,
      ],
    ];
  }

  Widget _paidFromField(BuildContext context) {
    final l = context.l10n;
    final payable = payableAccounts(widget.accounts, widget.currency);
    final bill = widget.bill;
    // The bill's own account when it is archived: still named, so keeping it changes nothing.
    final archived = bill != null && bill.paidFromAccountArchived ? bill : null;
    return DropdownButtonFormField<String?>(
      initialValue: _paidFrom,
      isExpanded: true,
      decoration: InputDecoration(
        labelText: l.bills_paidFrom,
        helperText: l.bills_billPaidFromHint,
        helperMaxLines: 3,
      ),
      items: [
        DropdownMenuItem<String?>(child: Text(l.bills_paidFromNone)),
        for (final account in payable)
          DropdownMenuItem<String?>(value: account.id, child: Text(account.name)),
        if (archived != null)
          DropdownMenuItem<String?>(
            value: archived.paidFromAccountId,
            child: Text(l.bills_paidFromArchived(archived.paidFromAccountName ?? '')),
          ),
      ],
      onChanged: (id) => setState(() => _paidFrom = id),
    );
  }

  Widget _startField(BuildContext context) {
    final l = context.l10n;
    final start = _startDate;
    return InkWell(
      onTap: () async {
        final picked = await showDatePicker(
          context: context,
          initialDate: (start ?? CalendarDate.of(DateTime.now())).forPicker,
          firstDate: DateTime(1970),
          lastDate: DateTime(2100),
        );
        if (picked != null) setState(() => _startDate = CalendarDate.of(picked));
      },
      child: InputDecorator(
        decoration: InputDecoration(
          labelText: l.bills_startsOn,
          helperText: l.bills_startsOnHint,
          helperMaxLines: 3,
          suffixIcon: start == null
              ? const Icon(Icons.calendar_today_outlined)
              : IconButton(
                  tooltip: MaterialLocalizations.of(context).deleteButtonTooltip,
                  icon: const Icon(Icons.clear),
                  onPressed: () => setState(() => _startDate = null),
                ),
        ),
        child: Text(start == null ? '' : context.date(start)),
      ),
    );
  }

  /// The day the bill starts: its own start date, or a fortnightly bill's first payment, or the
  /// first due date of one every few months.
  CalendarDate? get _startsOn =>
      _schedule.kind.firstDateIsStart ? _schedule.anchorDate : _startDate;

  String? _endProblem() {
    final end = _endDate;
    final start = _startsOn;
    if (end != null && start != null && end.compareTo(start) < 0) {
      return context.l10n.bills_endBeforeStart;
    }
    if (_refused.contains('endDate')) return context.l10n.bills_endBeforeStart;
    return null;
  }

  /// "Ends on" (#85): the last day it falls due. Cleared with the button, it goes on.
  Widget _endField(BuildContext context) {
    final l = context.l10n;
    final end = _endDate;
    return FormField<CalendarDate>(
      key: const ValueKey('bill-end-date'),
      validator: (_) => _endProblem(),
      builder: (field) => InkWell(
        onTap: _busy
            ? null
            : () async {
                final picked = await showDatePicker(
                  context: context,
                  initialDate: (end ?? CalendarDate.of(ref.read(clockProvider)())).forPicker,
                  firstDate: DateTime(1900),
                  lastDate: DateTime(2100, 12, 31),
                );
                if (picked != null) {
                  setState(() {
                    _endDate = CalendarDate.of(picked);
                    _refused = _refused.difference({'endDate'});
                  });
                  field.validate();
                }
              },
        child: InputDecorator(
          decoration: InputDecoration(
            labelText: l.bills_endsOn,
            helperText: l.bills_endsOnHint,
            helperMaxLines: 3,
            // Said at once, also when the start moved past it: read from the state.
            errorText: field.errorText ?? _endProblem(),
            suffixIcon: end == null
                ? const Icon(Icons.calendar_today_outlined)
                : IconButton(
                    tooltip: MaterialLocalizations.of(context).deleteButtonTooltip,
                    icon: const Icon(Icons.clear),
                    onPressed: () => setState(() {
                      _endDate = null;
                      _refused = _refused.difference({'endDate'});
                    }),
                  ),
          ),
          child: Text(end == null ? '' : context.date(end)),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final choosable = pickableCategories(widget.categories);
    final categoryId = _categoryId;
    return SheetFrame(
      title: widget.bill == null ? l.bills_addTitle : l.bills_editTitle,
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        TextFormField(
          controller: _name,
          maxLength: 80,
          buildCounter: nearLimitCounter,
          decoration: InputDecoration(labelText: l.bills_name, helperText: l.bills_nameHint),
          validator: (value) => (value ?? '').trim().isEmpty ? l.validation_required : null,
        ),
        fieldGap,
        TextFormField(
          controller: _amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          // "From when?" appears as soon as the amount differs from the bill's.
          onChanged: (_) => setState(() {}),
          decoration: InputDecoration(
            labelText: l.bills_expectedAmount,
            helperText: l.bills_expectedAmountHint(widget.currency),
          ),
          validator: (value) => amountProblem(context, value),
        ),
        fieldGap,
        ScheduleFields(
          heading: l.bills_schedule,
          value: _schedule,
          firstPayment: true,
          onChanged: (next) => setState(() => _schedule = next),
        ),
        // A fortnightly bill starts on its first payment, one every few months on its first due
        // date, and a one-time bill on its one date, so none has a separate "Starts on".
        if (_current(withDebt: false).startsOnItsOwn) ...[fieldGap, _startField(context)],
        // A one-time bill's date is its end too, so only a repeating bill asks when it stops.
        if (_current(withDebt: false).endsOnItsOwn) ...[fieldGap, _endField(context)],
        fieldGap,
        _paidFromField(context),
        fieldGap,
        PayUrlField(controller: _payUrl),
        fieldGap,
        ..._saveUpFields(context),
        if (!_savingUp) ..._debtFields(context),
        DropdownButtonFormField<String?>(
          initialValue: categoryId,
          isExpanded: true,
          decoration: InputDecoration(labelText: l.bills_category),
          items: [
            // First, and named: a bill with no category is ordinary, not a missing choice.
            DropdownMenuItem<String?>(child: Text(l.bills_noCategory)),
            for (final c in choosable)
              DropdownMenuItem<String?>(
                value: c.id,
                child: Text(
                  c.parentName == null
                      ? c.name
                      : l.transactions_categoryTrail(c.parentName!, c.name),
                ),
              ),
            if (categoryId != null && choosable.every((c) => c.id != categoryId))
              DropdownMenuItem<String?>(
                value: categoryId,
                child: Text(widget.bill?.categoryName ?? ''),
              ),
          ],
          onChanged: (id) => setState(() => _categoryId = id),
        ),
        fieldGap,
        CheckboxListTile(
          value: _varies,
          contentPadding: EdgeInsetsDirectional.zero,
          controlAffinity: ListTileControlAffinity.leading,
          title: Text(l.bills_amountVaries),
          subtitle: Text(l.bills_amountVariesHint),
          onChanged: (on) => setState(() {
            _varies = on ?? false;
            if (!_varies) _tolerance.clear();
          }),
        ),
        if (_varies) ...[
          fieldGap,
          TextFormField(
            controller: _tolerance,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            onChanged: (_) => setState(() {}),
            decoration: InputDecoration(
              labelText: l.bills_tolerance,
              helperText: l.bills_toleranceHint(widget.currency),
              helperMaxLines: 4,
            ),
            validator: (value) => amountProblem(context, value),
          ),
        ],
        fieldGap,
        StatementNamesField(
          names: _names,
          onChanged: (names) => setState(() => _names = names),
          billName: _name.text,
          currency: widget.currency,
          accounts: [
            for (final account in widget.accounts)
              if (!account.archived) account,
          ],
          enabled: !_busy,
        ),
        if (_asksFromWhen) ...[fieldGap, _fromField(context)],
        ..._history(context),
        fieldGap,
        if (_unknownKind && _names.any((name) => name.unknownKind != null)) ...[
          NoticeBanner(text: l.billMatch_field_unknownKind),
          fieldGap,
        ],
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.common_save),
        ),
        const OfflineNote(),
      ],
    );
  }
}
