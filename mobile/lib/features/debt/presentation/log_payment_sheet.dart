import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/bank/presentation/bank_row_offer.dart';
import 'package:nightjar/features/debt/data/debt_repository.dart';
import 'package:nightjar/features/debt/domain/debt.dart';
import 'package:nightjar/features/debt/domain/planned_extra.dart';
import 'package:nightjar/features/debt/domain/requests.dart';
import 'package:nightjar/features/debt/presentation/debt_formats.dart';
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';

/// How long typing settles before the split is asked for: "445" is one question, not four.
const Duration previewSettles = Duration(milliseconds: 350);

/// Log a payment by hand — the slice-10 path (debt-plan.md, Payment actions).
///
/// - **Prefilled with what is scheduled** — the plan's allocation — with that plus fifty one tap
///   away. Neither submits: the figure sent is the one the household says it paid.
/// - **The split is the server's, shown before anything is recorded**: a `POST` preview, through
///   the same code as logging. The phone computes nothing, not even as a fallback. **A late answer
///   is dropped**, **a half-typed amount asks nothing**, and **a failed preview never blocks
///   recording**.
/// - **"Paid from" is not a transaction**, and not where the debt is held. Nothing is written to it.
///
/// It is also the **Pay extra** form (#68): [payExtra] titles it *"Pay extra on Visa"*, leaves the
/// amount empty — **never the regular payment** — or, when the debt has an unpaid planned extra in
/// the payment's month, starts from what is left of it, and links the payment to it by default. A
/// plain payment offers the same link and leaves it off, because a regular payment is not the
/// planned money. The link is sent only when it is on (ADR-0057).
class LogPaymentSheet extends ConsumerStatefulWidget {
  const LogPaymentSheet({
    required this.debt,
    required this.accounts,
    this.payExtra = false,
    this.pickedExtraId,
    super.key,
  });

  final Debt debt;
  final List<Account> accounts;

  /// *Pay extra on {name}*: the same payment, framed as money on top of the plan.
  final bool payExtra;

  /// The planned extra whose *I've paid it* opened this (#186); the month's first when null.
  final String? pickedExtraId;

  @override
  ConsumerState<LogPaymentSheet> createState() => _LogPaymentSheetState();
}

class _LogPaymentSheetState extends ConsumerState<LogPaymentSheet> {
  final _form = GlobalKey<FormState>();
  late final String _scheduled = trimAmount(widget.debt.payment ?? widget.debt.minimumPayment);
  // Fifty more, offered on the plan's first rung only: the plan already sends every extra pound
  // there, and an extra logged against another debt is counted as paid this month (ADR-0043), so
  // on a cheaper debt it makes the plan dearer. Any amount can still be typed.
  late final String? _more = widget.debt.rung != 1
      ? null
      : switch (addForQuery(_scheduled, '50')) {
          final String sum => trimAmount(sum),
          null => null,
        };
  late final _amount = TextEditingController(text: widget.payExtra ? '' : _scheduled);
  final _note = TextEditingController();
  final _part = TextEditingController();
  late CalendarDate _paidDate = CalendarDate.of(ref.read(clockProvider)());
  String? _paidFrom;

  /// "Take it out of {account}": ticked by default whenever an account is chosen (#88).
  bool _takeOut = true;
  Timer? _settle;

  /// The household typed or tapped an amount: Pay extra stops pre-filling it.
  bool _amountDirty = false;

  /// The household edited the part: it stops following the amount.
  bool _partDirty = false;

  /// Counts toward the planned extra on offer.
  bool _linked = false;

  /// Which planned extra the link was last settled for, so a change of date settles it once.
  String? _offeredId;

  /// Which preview is the current one: answers can arrive in any order.
  int _request = 0;
  String _asked = '';
  PaymentPreview? _preview;

  /// Which of the bill's dates this pays, when its month has two (#176); null for none of them.
  CalendarDate? _billDate;

  /// The bill dates this payment answers: only one that moves money does (#176).
  List<CalendarDate> get _billDates => (_bank.tokens.isNotEmpty || (_paidFrom != null && _takeOut))
      ? _preview?.billDatesDue ?? const []
      : const [];
  bool _previewUnavailable = false;

  /// The bill dates still open near a payment typed by hand when two or more are (0.8.3): its
  /// bill date is decided once, as it is logged, so the sheet asks which. Never of a planned extra.
  List<CalendarDate> get _datesNear =>
      _linked && _extra != null ? const [] : _preview?.billDatesNear ?? const [];

  /// The dates the sheet asks between: the month's still due, else the open ones near it.
  List<CalendarDate> get _askedDates => _billDates.length > 1 ? _billDates : _datesNear;

  /// What the debt's bill already recorded that month, when this payment is typed by hand (#176):
  /// not counted toward the planned extra and not the bank's row.
  PaidByItsBill? get _paidByItsBill =>
      (_linked && _extra != null) || _bank.tokens.isNotEmpty ? null : _preview?.paidByItsBill;

  /// "Is this the {date} payment?" (#176): asked of a payment typed by hand near none of its bill's
  /// dates, never of a planned extra. Yes, No (it's extra), or unanswered, for the date asked.
  CalendarDate? get _possibleDue => _linked && _extra != null ? null : _preview?.possibleDueDate;
  bool? _isThatPayment;
  CalendarDate? _askedAbout;

  /// "This is another payment", which a second payment in that month needs.
  bool _another = false;

  /// Record was pressed without it.
  bool _anotherMissing = false;
  AppError? _error;
  bool _busy = false;
  late final BankRows _bank = BankRows.of(ref, () => mounted ? setState(() {}) : null);

  @override
  void initState() {
    super.initState();
    // The sheet opens with a figure in it, so it opens with a question about that figure.
    scheduleMicrotask(() => unawaited(_ask(_amount.text)));
    // After the first build, which is what starts the read of the planned extras.
    WidgetsBinding.instance.addPostFrameCallback((_) => _offer());
  }

  /// The month the payment will carry, `YYYY-MM`: which planned extra it could count toward.
  String get _month => _paidDate.iso.substring(0, 7);

  /// The planned extras from this month on, as read; empty from a server a release behind.
  List<PlannedExtra> get _open => [
    ...?ref.read(openPlannedExtrasProvider(_currentMonth())).data?.content,
  ];

  String _currentMonth() => CalendarDate.of(ref.read(clockProvider)()).iso.substring(0, 7);

  /// The unpaid planned extra in the payment's month, or null: the picked one while it is open.
  PlannedExtra? get _extra => chosenExtra(_open, widget.debt.id, _month, widget.pickedExtraId);

  /// A planned extra appearing for the payment's month (the sheet opening, the rows arriving or the
  /// date moving): Pay extra links it by default and a plain payment offers the link without
  /// taking it. One that goes away takes the link with it.
  void _offer() {
    if (!mounted) return;
    final offered = _extra;
    final id = offered?.id;
    if (id == _offeredId) return;
    _offeredId = id;
    setState(() {
      _linked = id != null && widget.payExtra;
      _part.clear();
      _partDirty = false;
      // Pay extra never starts from the regular payment: it starts from what is left of the
      // planned extra, or blank. Only while the household has not typed an amount.
      if (widget.payExtra && !_amountDirty) {
        final left = offered == null ? '' : trimAmount(offered.remaining);
        _amount.text = left;
        unawaited(_ask(left));
      }
      _followAmount();
    });
  }

  /// The part is pre-filled with what is left of the planned extra, capped at the payment, and
  /// follows the amount until the household sets it themselves.
  void _followAmount() {
    final offered = _extra;
    if (offered == null || _partDirty) return;
    _part.text = defaultExtraPart(offered.remaining, _amount.text);
  }

  @override
  void dispose() {
    _settle?.cancel();
    // A preview belongs to this sheet; an answer arriving after it closed is dropped.
    _request++;
    _amount.dispose();
    _note.dispose();
    _part.dispose();
    _bank.dispose();
    super.dispose();
  }

  void _typed(String value) {
    _amountDirty = true;
    setState(_followAmount);
    _settle?.cancel();
    _settle = Timer(previewSettles, () => unawaited(_ask(value)));
  }

  /// One tap: what is scheduled, or that plus fifty. Asked at once — nobody is typing.
  void _use(String amount) {
    _settle?.cancel();
    _amountDirty = true;
    setState(() {
      _amount.text = amount;
      _followAmount();
    });
    unawaited(_ask(amount));
  }

  Future<void> _ask(String typed) async {
    if (!mounted) return;
    final figure = isTypedAmount(typed) ? typed.trim() : '';
    // The date is part of the question: interest is charged once per debt per month (ADR-0043),
    // so a back-dated payment is asked about in its own month.
    final paidDate = _paidDate;
    final key = '$figure|${paidDate.iso}';
    if (key == _asked) return;
    _asked = key;
    final request = ++_request;
    if (figure.isEmpty) {
      setState(() {
        _preview = null;
        _previewUnavailable = false;
      });
      return;
    }
    try {
      final answer = await ref.read(debtWriterProvider).preview(widget.debt, figure, paidDate);
      if (!mounted || request != _request) return;
      setState(() {
        _preview = answer;
        _previewUnavailable = false;
      });
    } on AppError {
      if (!mounted || request != _request) return;
      setState(() {
        _preview = null;
        _previewUnavailable = true;
      });
    }
  }

  Future<void> _pickDate() async {
    final picked = await showDatePicker(
      context: context,
      initialDate: _paidDate.forPicker,
      firstDate: DateTime(1970),
      // The device's own today: a payment cannot be dated in the future, and the server accepts
      // any date that is today somewhere on Earth, so the household's local date is always fine.
      lastDate: ref.read(clockProvider)(),
    );
    if (picked != null) {
      setState(() => _paidDate = CalendarDate.of(picked));
      // A different date can be a different month, and so a different answer.
      unawaited(_ask(_amount.text));
      _offer();
    }
  }

  Future<void> _save() async {
    if (_busy || _bank.looking || !(_form.currentState?.validate() ?? false)) return;
    final alreadyPaid = _paidByItsBill != null;
    if (alreadyPaid && !_another) {
      setState(() => _anotherMissing = true);
      return;
    }
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    final offered = _extra;
    final link = _linked && offered != null;
    try {
      final logged = await ref
          .read(debtWriterProvider)
          .logPayment(
            widget.debt,
            PaymentForm(
              paidDate: _paidDate,
              amount: _amount.text,
              paidFromAccountId: _paidFrom,
              recordTransaction: _paidFrom != null && _takeOut,
              note: _note.text,
              plannedExtraId: link ? offered.id : null,
              plannedExtraPart: link ? _part.text : '',
              bankMatchToken: _bank.tokens.firstOrNull,
              bankRowsDeclined: _bank.declined,
              billDueDate:
                  _possibleDue != null && _askedAbout == _possibleDue && _isThatPayment == true
                  ? _possibleDue
                  : _askedDates.length > 1 && _askedDates.contains(_billDate)
                  ? _billDate
                  : null,
              confirmSecondPayment: alreadyPaid,
              // "No, it's extra": kept as extra, never asked about later (#176).
              extraPayment:
                  _possibleDue != null && _askedAbout == _possibleDue && _isThatPayment == false,
            ),
          );
      // The split the server recorded, under the rate in force on the day — reported, not predicted.
      if (mounted) {
        Navigator.of(context).pop(
          l.debt_payment_recorded(
            context.money(logged.money(logged.interest)),
            context.money(logged.money(logged.principal)),
            context.money(logged.money(logged.balanceAfter)),
          ),
        );
      }
    } on AppError catch (error) {
      if (error.code == 'bank-match-stale') _bank.again();
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final debt = widget.debt;
    final open = widget.accounts.where((a) => !a.archived).toList();
    final preview = _preview;
    // The rows arriving after the sheet opened, or changing under it, settle the link again.
    ref.listen(openPlannedExtrasProvider(_currentMonth()), (_, _) => _offer());
    final planned = _extra;
    _bank.ask(
      bankLegs([
        bankLeg(
          open.where((a) => a.id == _paidFrom).firstOrNull,
          out: true,
          amount: _amount.text,
          date: _paidDate,
        ),
      ]),
      online: online,
    );
    return SheetFrame(
      title: widget.payExtra ? l.debt_payExtra_title(debt.name) : l.debt_payment_title(debt.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        Sentence(widget.payExtra ? l.debt_payExtra_lede : l.debt_payment_lede),
        fieldGap,
        TextFormField(
          controller: _amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          onChanged: _typed,
          decoration: InputDecoration(
            labelText: l.debt_payment_amount,
            helperText: l.debt_payment_amountHint,
          ),
          validator: (value) => amountProblem(context, value),
        ),
        const SizedBox(height: SpaceTokens.s2),
        // Pay extra is not the regular payment, so it offers neither one-tap amount.
        if (!widget.payExtra) ...[
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s1,
            children: [
              OutlinedButton(
                onPressed: () => _use(_scheduled),
                child: Text(l.debt_payment_useScheduled(context.money(debt.money(_scheduled)))),
              ),
              if (_more != null)
                OutlinedButton(
                  onPressed: () => _use(_more),
                  child: Text(l.debt_payment_useMore(context.money(debt.money(_more)))),
                ),
            ],
          ),
          const SizedBox(height: SpaceTokens.s2),
        ],
        // Beside the amount that changed it, announced as it changes.
        Semantics(
          liveRegion: true,
          child: preview == null
              ? const SizedBox.shrink()
              : Sentence(
                  l.debt_payment_preview(
                    context.money(preview.money(preview.interest)),
                    context.money(preview.money(preview.principal)),
                    context.money(preview.money(preview.balanceAfter)),
                  ),
                  style: Theme.of(context).textTheme.titleSmall,
                ),
        ),
        // Why the interest is what it is, in the server's words: a month's first payment can leave
        // the balance higher than it found it, and that must not read as a mistake (ADR-0043).
        if (preview != null && preview.interestMonth != null)
          switch (preview.monthInterest) {
            'CARRIED' => CardNote(
              l.debt_payment_carriesMonthInterest(
                formatsOf(context).month(preview.interestMonth),
                context.money(preview.money(preview.interest)),
              ),
            ),
            'ALREADY_CARRIED' => CardNote(
              l.debt_payment_monthInterestAlreadyCharged(
                formatsOf(context).month(preview.interestMonth),
              ),
            ),
            _ => const SizedBox.shrink(),
          },
        if (_previewUnavailable)
          // A convenience that failed: it never stops somebody recording a payment.
          CardNote(l.debt_payment_previewUnavailable)
        else if (preview == null)
          CardNote(l.debt_payment_splitNote),
        fieldGap,
        InkWell(
          onTap: _pickDate,
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: l.debt_payment_paidDate,
              suffixIcon: const Icon(Icons.calendar_today_outlined),
            ),
            child: Text(context.date(_paidDate)),
          ),
        ),
        if (_possibleDue case final due?) ...[
          const SizedBox(height: SpaceTokens.s2),
          Text(l.debt_payment_isThatPayment(context.date(due))),
          Wrap(
            spacing: SpaceTokens.s2,
            children: [
              ChoiceChip(
                label: Text(l.debt_payment_isThatPaymentYes),
                selected: _askedAbout == due && _isThatPayment == true,
                onSelected: _busy
                    ? null
                    : (_) => setState(() {
                        _askedAbout = due;
                        _isThatPayment = true;
                      }),
              ),
              ChoiceChip(
                label: Text(l.debt_payment_isThatPaymentNo),
                selected: _askedAbout == due && _isThatPayment == false,
                onSelected: _busy
                    ? null
                    : (_) => setState(() {
                        _askedAbout = due;
                        _isThatPayment = false;
                      }),
              ),
            ],
          ),
        ],
        // The planned extra for this payment's month, if the debt has one unpaid (#68). Optional:
        // the link is what stops a planned extra and the payment that fulfils it both counting.
        if (planned != null) ...[
          fieldGap,
          CheckboxListTile(
            contentPadding: EdgeInsetsDirectional.zero,
            controlAffinity: ListTileControlAffinity.leading,
            value: _linked,
            onChanged: (on) => setState(() => _linked = on ?? false),
            title: Text(l.debt_payment_countsToward(formatsOf(context).month(planned.month))),
            subtitle: Text(
              l.debt_payment_countsTowardHint(
                context.money(Money.fromWire(planned.remaining, planned.currency)),
                context.money(Money.fromWire(planned.amount, planned.currency)),
              ),
            ),
          ),
          if (_linked) ...[
            const SizedBox(height: SpaceTokens.s2),
            TextFormField(
              controller: _part,
              keyboardType: const TextInputType.numberWithOptions(decimal: true),
              autocorrect: false,
              enableSuggestions: false,
              onChanged: (_) => _partDirty = true,
              decoration: InputDecoration(
                labelText: l.debt_payment_extraPart,
                helperText: l.debt_payment_extraPartHint,
                helperMaxLines: 5,
              ),
              validator: (value) => aboveZeroProblem(context, value),
            ),
          ],
        ],
        fieldGap,
        DropdownButtonFormField<String?>(
          initialValue: _paidFrom,
          isExpanded: true,
          decoration: InputDecoration(
            labelText: l.debt_payment_paidFrom,
            // Says nothing is recorded there, which is untrue while the box below is ticked.
            helperText: _paidFrom != null && _takeOut ? null : l.debt_payment_paidFromHint,
            helperMaxLines: 5,
          ),
          items: [
            DropdownMenuItem<String?>(child: Text(l.debt_payment_noAccount)),
            for (final a in open) DropdownMenuItem<String?>(value: a.id, child: Text(a.name)),
          ],
          onChanged: (id) => setState(() => _paidFrom = id),
        ),
        // Only once an account is chosen: the server refuses it without one (#88).
        // The bank's row already took it out, so there is nothing to record.
        if (open.where((a) => a.id == _paidFrom).firstOrNull case final account?
            when _bank.tokens.isEmpty)
          CheckboxListTile(
            value: _takeOut,
            contentPadding: EdgeInsetsDirectional.zero,
            controlAffinity: ListTileControlAffinity.leading,
            title: Text(l.debt_payment_takeFrom(account.name)),
            // Said plainly (0.8.2): ticked, a new payment leaves the account, so one the bank
            // already shows would leave it twice.
            subtitle: Text(l.debt_payment_takeFromHint(account.name)),
            onChanged: _busy ? null : (on) => setState(() => _takeOut = on ?? false),
          ),
        // Two dates it may pay (the month's still due, or the open ones near it, 0.8.3): the
        // person says which, since the claim is decided now and never again.
        if (_askedDates.length > 1)
          DropdownButtonFormField<CalendarDate?>(
            initialValue: _askedDates.contains(_billDate) ? _billDate : null,
            isExpanded: true,
            decoration: InputDecoration(
              labelText: _billDates.length > 1
                  ? l.debt_payment_billDate
                  : l.debt_payment_whichBillDate,
            ),
            items: [
              DropdownMenuItem<CalendarDate?>(child: Text(l.debt_payment_billDateNone)),
              for (final day in _askedDates)
                DropdownMenuItem<CalendarDate?>(value: day, child: Text(context.date(day))),
            ],
            onChanged: _busy ? null : (day) => setState(() => _billDate = day),
          )
        else if (_billDates case [final only])
          Text(
            l.debt_payment_billAnswered(context.date(only)),
            style: Theme.of(context).textTheme.bodySmall,
          ),
        fieldGap,
        TextFormField(
          controller: _note,
          maxLength: 500,
          buildCounter: nearLimitCounter,
          decoration: InputDecoration(labelText: l.debt_payment_note),
        ),
        fieldGap,
        BankRowPicker(rows: _bank, enabled: !_busy),
        // The debt's bill already paid the date this payment pays (#176): said plainly, in the
        // design system's alert (the double-count guard, not a muted hint), and a second payment
        // needs the person to say it is one. One fact per line: what is recorded, then when to tick
        // the box.
        if (_paidByItsBill case final paid?) ...[
          NoticeBanner(
            text: paid.dueDate == null
                ? l.debt_payment_paidByItsBill(
                    context.money(Money.fromWire(paid.amount, debt.currency)),
                    context.date(paid.paidDate),
                  )
                : l.debt_payment_paidByItsBillFor(
                    context.money(Money.fromWire(paid.amount, debt.currency)),
                    context.date(paid.dueDate!),
                    context.date(paid.paidDate),
                  ),
          ),
          CardNote(l.debt_payment_paidByItsBillOnlyIf),
          CheckboxListTile(
            value: _another,
            contentPadding: EdgeInsetsDirectional.zero,
            controlAffinity: ListTileControlAffinity.leading,
            title: Text(l.debt_payment_anotherPayment),
            subtitle: _anotherMissing && !_another
                ? Text(
                    l.debt_payment_anotherPaymentRequired,
                    style: TextStyle(color: Theme.of(context).colorScheme.error),
                  )
                : null,
            onChanged: _busy ? null : (on) => setState(() => _another = on ?? false),
          ),
        ],
        FilledButton(
          onPressed: _busy || !online || _bank.looking ? null : _save,
          child: Text(_busy ? l.common_saving : l.debt_payment_record),
        ),
        const OfflineNote(),
      ],
    );
  }
}
