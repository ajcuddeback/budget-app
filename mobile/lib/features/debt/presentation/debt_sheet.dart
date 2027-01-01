import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/debt/data/debt_repository.dart';
import 'package:nightjar/features/debt/domain/debt.dart';
import 'package:nightjar/features/debt/domain/detail_view.dart';
import 'package:nightjar/features/debt/domain/requests.dart';
import 'package:nightjar/features/debt/domain/terms.dart';
import 'package:nightjar/features/debt/presentation/debt_formats.dart';
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/month_picker.dart';
import 'package:nightjar/shared/widgets/pay_link.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/validation.dart';
import 'package:nightjar/shared/year_month.dart';

/// Add a debt, or change its terms (debt-plan.md, "Add a debt / Edit terms").
///
/// - **Every amount and the rate are text with a decimal keyboard**, sent as typed (ADR-0006).
/// - **The balance comes with the date it was true**: the pair is the anchor. On an edit it is
///   shown and **not editable**: the terms `PATCH` never carries it — it moves only through a
///   confirmed statement, which keeps its date and provenance.
/// - **The rate can be handed back to the solver**, on an edit only: an explicit `null` when it was
///   entered, nothing at all when it is already solved.
/// - **A new debt must name its rate**, and an account-linked debt takes the account's currency.
/// - **Changed terms ask "From which month?"** (ADR-0056), defaulting to this month, and the month
///   travels only beside a change to a dated field. Earlier months keep the terms they had.
class DebtSheet extends ConsumerStatefulWidget {
  const DebtSheet({
    required this.accounts,
    required this.bills,
    required this.currency,
    this.debt,
    super.key,
  });

  final Debt? debt;
  final List<Account> accounts;

  /// Bills that could carry this debt's minimum: this month's active ones.
  final List<Bill> bills;

  /// The household's own currency, for the amount hints.
  final String currency;

  @override
  ConsumerState<DebtSheet> createState() => _DebtSheetState();
}

class _DebtSheetState extends ConsumerState<DebtSheet> {
  final _form = GlobalKey<FormState>();
  late final DebtForm _initial = widget.debt == null
      ? DebtForm(
          name: '',
          type: DebtType.creditCard,
          balance: '',
          balanceDate: CalendarDate.of(ref.read(clockProvider)()),
          minimumPayment: '',
        )
      : DebtForm.of(widget.debt!);
  late final _name = TextEditingController(text: _initial.name);
  late final _servicer = TextEditingController(text: _initial.servicer);
  late final _balance = TextEditingController(text: _initial.balance);
  late final _apr = TextEditingController(text: _initial.apr);
  late final _minimum = TextEditingController(text: _initial.minimumPayment);
  late final _original = TextEditingController(text: _initial.originalBalance);
  late final _currency = TextEditingController();
  late final _payUrl = TextEditingController(text: _initial.payUrl);
  late final _extra = TextEditingController(text: _initial.extraPerMonth);
  late final _term = TextEditingController(text: _initial.originalTermMonths);
  late final _limit = TextEditingController(text: _initial.creditLimit ?? '');
  late bool _noRollOver = _initial.noRollOver;
  late DebtType? _type = _initial.type;
  late CalendarDate _balanceDate = _initial.balanceDate;
  late bool _aprSolved = _initial.aprSolved;
  late String? _accountId = _initial.accountId;
  late String? _billId = _initial.billId;
  AppError? _error;
  bool _busy = false;

  /// "From which month?": this month unless somebody says otherwise (ADR-0056).
  late YearMonth _effectiveMonth = _thisMonth;
  Set<String> _refused = const {};

  YearMonth get _thisMonth => YearMonth.of(CalendarDate.of(ref.read(clockProvider)()));

  @override
  void initState() {
    super.initState();
    // The question appears as soon as a typed figure differs from the debt's own.
    for (final c in [_apr, _minimum, _extra, _term]) {
      c.addListener(_typed);
    }
  }

  void _typed() {
    if (mounted && _editing) setState(() {});
  }

  bool get _editing => widget.debt != null;

  /// A card or a line of credit: a balance that can go up again, with no term to check.
  bool get _revolving => (_type?.kind ?? widget.debt?.kind) == 'CREDIT_CARD';

  /// A revolving debt held at a card: its limit is the card's, entered once, on the card (#64).
  bool get _limitFromCard =>
      _revolving &&
      _accountId != null &&
      widget.accounts.any((a) => a.id == _accountId && a.type == 'CREDIT_CARD');

  /// A revolving debt with no card behind it: a line of credit's limit lives on the debt.
  bool get _limitOffered => _revolving && !_limitFromCard;

  @override
  void dispose() {
    for (final c in [
      _name,
      _servicer,
      _balance,
      _apr,
      _minimum,
      _original,
      _currency,
      _extra,
      _term,
      _payUrl,
      _limit,
    ]) {
      c.dispose();
    }
    super.dispose();
  }

  Future<void> _pickDate() async {
    final picked = await showDatePicker(
      context: context,
      initialDate: _balanceDate.forPicker,
      firstDate: DateTime(1970),
      lastDate: DateTime(2100),
    );
    if (picked != null) setState(() => _balanceDate = CalendarDate.of(picked));
  }

  DebtForm _current() => DebtForm(
    name: _name.text,
    type: _type,
    servicer: _servicer.text,
    currency: _accountId == null ? _currency.text : '',
    balance: _balance.text,
    balanceDate: _balanceDate,
    apr: _aprSolved ? '' : _apr.text,
    aprSolved: _aprSolved,
    minimumPayment: _minimum.text,
    originalBalance: _original.text,
    accountId: _accountId,
    billId: _billId,
    payUrl: _payUrl.text,
    extraPerMonth: _extra.text,
    // A revolving balance has no original term: the field is not offered, and nothing is sent.
    originalTermMonths: _revolving ? _initial.originalTermMonths : _term.text,
    noRollOver: _noRollOver,
    effectiveMonth: _effectiveMonth,
    // Not offered, so not sent: a figure in a field the person cannot see is not theirs.
    creditLimit: _limitOffered ? _limit.text : null,
  );

  /// Whether the form changes a field a debt dates — the rate, the minimum, the extra, the term.
  /// Worked out from the patch the form would send, so the question is asked exactly when its
  /// answer would be sent. Never on a new debt: its first terms have no earlier month to keep.
  bool get _asksFromWhich {
    final debt = widget.debt;
    return debt != null && debtPatchChangesTerms(debtPatch(debt, _current()));
  }

  Future<void> _pickMonth() async {
    final picked = await pickTermsMonth(
      context,
      initial: _effectiveMonth,
      now: _thisMonth,
      title: context.l10n.terms_debt_fromWhich,
    );
    if (picked != null && mounted) {
      setState(() {
        _effectiveMonth = picked;
        _refused = _refused.difference({'effectiveMonth'});
      });
      _form.currentState?.validate();
    }
  }

  String? _monthProblem() {
    if (!_asksFromWhich) return null;
    if (_refused.contains('effectiveMonth') || _effectiveMonth < earliestTermsMonth) {
      return context.l10n.terms_debt_fromInvalid;
    }
    return null;
  }

  Widget _monthField(BuildContext context) {
    final l = context.l10n;
    return FormField<YearMonth>(
      // Keyed, as the bill's date is: the error banner can be inserted above the fields.
      key: const ValueKey('debt-effective-month'),
      validator: (_) => _monthProblem(),
      builder: (field) => Semantics(
        button: true,
        label: l.terms_debt_fromWhich,
        child: InkWell(
          onTap: _busy ? null : _pickMonth,
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: l.terms_debt_fromWhich,
              helperText: l.terms_debt_fromWhichHint,
              helperMaxLines: 3,
              // Also read from the state: a field scrolled out of a long sheet loses its own error.
              errorText:
                  field.errorText ?? (_refused.contains('effectiveMonth') ? _monthProblem() : null),
              suffixIcon: const Icon(Icons.calendar_month_outlined),
            ),
            child: Text(_effectiveMonth.long(context.localeName)),
          ),
        ),
      ),
    );
  }

  Future<void> _save() async {
    // Trimmed before it is checked, so a name of nothing but spaces is caught here.
    _name.text = _name.text.trim();
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    final form = _current();
    setState(() {
      _busy = true;
      _error = null;
      _refused = const {};
    });
    try {
      final writer = ref.read(debtWriterProvider);
      final debt = widget.debt;
      if (debt == null) {
        await writer.create(form);
        if (mounted) Navigator.of(context).pop(l.debt_created);
      } else {
        final sent = await writer.update(debt, form);
        // Naming the release is the interaction: hand one back and the screen says it is solved.
        final said = sent == null
            ? null
            : sent.containsKey('apr') && sent['apr'] == null
            ? l.debt_rateReleased
            : l.debt_updated;
        if (mounted) Navigator.of(context).pop(said);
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

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final accountId = _accountId;
    // Only a card holds a debt (#176): net worth counts the card's balance in its place, so a loan
    // "held at" checking would drop out of it. One held elsewhere before stays listed.
    final held = widget.debt?.accountId;
    final open = widget.accounts
        .where((a) => !a.archived && (a.type == 'CREDIT_CARD' || a.id == held))
        .toList();
    final billId = _billId;
    final linked = widget.debt;
    final billExtra = billId != null && linked != null
        ? billExtraOf(linked, formatsOf(context))
        : null;
    String? rate(String? typed) {
      if (_aprSolved) return null;
      final text = (typed ?? '').trim();
      if (text.isEmpty) return l.validation_required;
      return isTypedRate(text) ? null : l.debt_field_aprHint;
    }

    return SheetFrame(
      title: _editing ? l.debt_editTitle : l.debt_addTitle,
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        TextFormField(
          controller: _name,
          maxLength: 60,
          buildCounter: nearLimitCounter,
          decoration: InputDecoration(
            labelText: l.debt_field_name,
            helperText: l.debt_field_nameHint,
          ),
          validator: (value) => (value ?? '').trim().isEmpty ? l.validation_required : null,
        ),
        fieldGap,
        DropdownButtonFormField<DebtType>(
          // Empty for a type this phone does not know: the server's stands until one is chosen.
          initialValue: _type,
          isExpanded: true,
          decoration: InputDecoration(
            labelText: l.debt_field_type,
            helperText: l.debt_field_typeHint,
          ),
          items: [
            for (final type in DebtType.values)
              DropdownMenuItem(value: type, child: Text(context.message(type.messageKey))),
          ],
          onChanged: (type) => setState(() => _type = type ?? _type),
        ),
        fieldGap,
        TextFormField(
          controller: _servicer,
          maxLength: 80,
          buildCounter: nearLimitCounter,
          decoration: InputDecoration(
            labelText: l.debt_field_servicer,
            helperText: l.debt_field_servicerHint,
          ),
        ),
        fieldGap,
        PayUrlField(controller: _payUrl),
        fieldGap,
        if (_editing)
          InputDecorator(
            decoration: InputDecoration(
              labelText: l.debt_field_balance,
              helperText: l.debt_terms_balanceNeverSolved,
              helperMaxLines: 4,
            ),
            child: Text(
              '${context.money(widget.debt!.money(widget.debt!.balance))} · '
              '${context.date(widget.debt!.balanceAsOf)}',
            ),
          )
        else ...[
          TextFormField(
            controller: _balance,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(
              labelText: l.debt_field_balance,
              helperText: l.debt_field_balanceHint(widget.currency),
            ),
            validator: (value) => amountProblem(context, value),
          ),
          fieldGap,
          InkWell(
            onTap: _pickDate,
            child: InputDecorator(
              decoration: InputDecoration(
                labelText: l.debt_field_balanceDate,
                helperText: l.debt_field_balanceDateHint,
                helperMaxLines: 4,
                suffixIcon: const Icon(Icons.calendar_today_outlined),
              ),
              child: Text(context.date(_balanceDate)),
            ),
          ),
        ],
        fieldGap,
        if (_editing)
          CheckboxListTile(
            value: _aprSolved,
            contentPadding: EdgeInsetsDirectional.zero,
            controlAffinity: ListTileControlAffinity.leading,
            title: Text(l.debt_field_aprSolved),
            subtitle: Text(
              widget.debt!.aprSource == TermSource.solved
                  ? l.debt_field_aprAlreadySolved
                  : l.debt_field_aprSolvedHint,
            ),
            onChanged: (on) => setState(() {
              _aprSolved = on ?? false;
              if (_aprSolved) _apr.clear();
            }),
          ),
        if (!_aprSolved) ...[
          TextFormField(
            controller: _apr,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(
              labelText: l.debt_field_apr,
              helperText: l.debt_field_aprHint,
              helperMaxLines: 3,
            ),
            validator: rate,
          ),
          fieldGap,
        ],
        TextFormField(
          controller: _minimum,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: l.debt_field_minimum,
            helperText: l.debt_field_minimumHint,
            helperMaxLines: 3,
          ),
          validator: (value) => amountProblem(context, value),
        ),
        fieldGap,
        TextFormField(
          controller: _original,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: l.debt_field_originalBalance,
            helperText: l.debt_field_originalBalanceHint,
            helperMaxLines: 3,
          ),
          validator: (value) => amountProblem(context, value, required: false),
        ),
        if (_limitOffered) ...[
          fieldGap,
          TextFormField(
            controller: _limit,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(
              labelText: l.debt_creditLimit,
              helperText: l.creditUsage_debtLimitHint,
              helperMaxLines: 3,
            ),
            validator: (value) => amountProblem(context, value, required: false),
          ),
        ],
        fieldGap,
        DropdownButtonFormField<String?>(
          initialValue: accountId,
          isExpanded: true,
          decoration: InputDecoration(
            labelText: l.debt_field_account,
            helperText: l.debt_field_accountHint,
            helperMaxLines: 2,
          ),
          items: [
            // First, and named: a debt held nowhere this household tracks is ordinary.
            DropdownMenuItem<String?>(child: Text(l.debt_field_noAccount)),
            for (final a in open) DropdownMenuItem<String?>(value: a.id, child: Text(a.name)),
            if (accountId != null && open.every((a) => a.id != accountId))
              DropdownMenuItem<String?>(value: accountId, child: const Text('')),
          ],
          onChanged: (id) => setState(() {
            _accountId = id;
            // Naming an account hands it the currency: the account owns that fact.
            if (id != null) _currency.clear();
          }),
        ),
        if (_limitFromCard)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
            child: Text(
              l.creditUsage_limitOnCard,
              style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.ink2),
            ),
          ),
        if (!_editing && accountId == null) ...[
          fieldGap,
          TextFormField(
            controller: _currency,
            maxLength: 3,
            buildCounter: nearLimitCounter,
            textCapitalization: TextCapitalization.characters,
            autocorrect: false,
            decoration: InputDecoration(
              labelText: l.debt_field_currency,
              hintText: l.debt_field_currencyDefault(widget.currency),
              helperText: l.debt_field_currencyHint,
            ),
            validator: (value) =>
                (value ?? '').trim().isEmpty ? null : Rules.currency(l, value ?? ''),
          ),
        ],
        fieldGap,
        DropdownButtonFormField<String?>(
          initialValue: billId,
          isExpanded: true,
          decoration: InputDecoration(
            labelText: l.debt_field_bill,
            helperText: l.debt_field_billHint,
            helperMaxLines: 4,
          ),
          items: [
            DropdownMenuItem<String?>(child: Text(l.debt_field_noBill)),
            for (final b in widget.bills)
              DropdownMenuItem<String?>(value: b.id, child: Text(b.name)),
            if (billId != null && widget.bills.every((b) => b.id != billId))
              DropdownMenuItem<String?>(value: billId, child: const Text('')),
          ],
          onChanged: (id) => setState(() => _billId = id),
        ),
        fieldGap,
        if (billExtra != null) ...[
          // Read-only, not disabled, so a screen reader reads it as a value. The editable field
          // below is for money paid outside the bill.
          TextFormField(
            key: ValueKey('extra-from-bill-${billExtra.extra}'),
            initialValue: l.debt_field_extraFromBillValue(billExtra.extra),
            readOnly: true,
            decoration: InputDecoration(
              labelText: l.debt_field_extraFromBill,
              filled: true,
              fillColor: context.colors.surface,
              helperText: l.debt_field_extraFromBillHint(billExtra.bill),
              helperMaxLines: 3,
            ),
          ),
          fieldGap,
        ],
        TextFormField(
          controller: _extra,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: billExtra == null
                ? l.debt_field_extraPerMonth
                : l.debt_field_extraOnTopOfBill,
            helperText: billExtra == null
                ? l.debt_field_extraPerMonthHint
                : l.debt_field_extraOnTopOfBillHint,
            helperMaxLines: 4,
          ),
          validator: (value) => amountProblem(context, value, required: false),
        ),
        if (!_revolving) ...[
          fieldGap,
          TextFormField(
            controller: _term,
            keyboardType: TextInputType.number,
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(
              labelText: l.debt_field_originalTerm,
              helperText: l.debt_field_originalTermHint,
              helperMaxLines: 3,
            ),
            validator: (value) {
              final text = (value ?? '').trim();
              if (text.isEmpty) return null;
              final months = int.tryParse(text);
              return months == null || months < 1 || months > 600
                  ? l.debt_field_originalTermHint
                  : null;
            },
          ),
        ],
        fieldGap,
        CheckboxListTile(
          value: _noRollOver,
          contentPadding: EdgeInsetsDirectional.zero,
          controlAffinity: ListTileControlAffinity.leading,
          title: Text(l.debt_field_noRollOver),
          subtitle: Text(l.debt_field_noRollOverHint),
          onChanged: (on) => setState(() => _noRollOver = on ?? false),
        ),
        fieldGap,
        if (_asksFromWhich) ...[_monthField(context), fieldGap],
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.common_save),
        ),
        const OfflineNote(),
      ],
    );
  }
}
