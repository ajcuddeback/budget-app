import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/bills/domain/terms.dart' show billPatchChangesAmount;

/// The request bodies Bills & income sends, built exactly as the web's `bill-patch.ts` builds them.
///
/// Two rules carry the weight, and each has its own test:
///
/// - **A schedule sends only its own parameters.** The server refuses a parameter the kind has no
///   use for, so changing the kind clears what stopped applying and the body is built from the same
///   table the editor reads ([ScheduleKind.parameters]).
/// - **A patch sends only what changed**, `version` always. `categoryId` and `accountId` are
///   three-way (absent keeps, null clears); `amountVaries` and `tolerance` travel together.

/// What the schedule editor holds. A parameter is null until chosen.
final class ScheduleForm {
  const ScheduleForm({
    this.kind = ScheduleKind.monthly,
    this.dayOfMonth,
    this.month,
    this.dayOfWeek,
    this.anchorDate,
    this.everyMonths,
  });

  /// The server's schedule, for an edit.
  factory ScheduleForm.of(Schedule schedule) => ScheduleForm(
    kind: schedule.kind,
    dayOfMonth: schedule.dayOfMonth,
    month: schedule.month,
    dayOfWeek: schedule.dayOfWeek,
    anchorDate: schedule.anchorDate,
    everyMonths: schedule.everyMonths,
  );

  final ScheduleKind kind;
  final int? dayOfMonth;
  final int? month;
  final DayOfWeek? dayOfWeek;
  final CalendarDate? anchorDate;

  /// Every few months: how many (#210). Null for every other kind.
  final int? everyMonths;

  /// The same form pointed at [next], with **the parameters [next] does not use cleared**: a weekly
  /// bill does not have a day of the month that is merely hidden.
  ScheduleForm withKind(ScheduleKind next) => ScheduleForm(
    kind: next,
    dayOfMonth: next.parameters.contains(ScheduleParameter.dayOfMonth) ? dayOfMonth : null,
    month: next.parameters.contains(ScheduleParameter.month) ? month : null,
    dayOfWeek: next.parameters.contains(ScheduleParameter.dayOfWeek) ? dayOfWeek : null,
    anchorDate: next.parameters.contains(ScheduleParameter.anchorDate) ? anchorDate : null,
    // A quarter to start from, so the row reads "Every 3 months" the moment it is chosen.
    everyMonths: next.parameters.contains(ScheduleParameter.everyMonths)
        ? everyMonths ?? everyMonthsDefault
        : null,
  );

  ScheduleForm copyWith({
    int? Function()? dayOfMonth,
    int? Function()? month,
    DayOfWeek? Function()? dayOfWeek,
    CalendarDate? Function()? anchorDate,
    int? Function()? everyMonths,
  }) => ScheduleForm(
    kind: kind,
    dayOfMonth: dayOfMonth == null ? this.dayOfMonth : dayOfMonth(),
    month: month == null ? this.month : month(),
    dayOfWeek: dayOfWeek == null ? this.dayOfWeek : dayOfWeek(),
    anchorDate: anchorDate == null ? this.anchorDate : anchorDate(),
    everyMonths: everyMonths == null ? this.everyMonths : everyMonths(),
  );

  /// The parameters the kind needs and the form does not have yet. Empty when it can be sent.
  Set<ScheduleParameter> get missing => {
    for (final p in kind.parameters)
      if (switch (p) {
        ScheduleParameter.dayOfMonth => dayOfMonth == null,
        ScheduleParameter.month => month == null,
        ScheduleParameter.dayOfWeek => dayOfWeek == null,
        ScheduleParameter.anchorDate => anchorDate == null,
        ScheduleParameter.everyMonths =>
          everyMonths == null || everyMonths! < everyMonthsMin || everyMonths! > everyMonthsMax,
      })
        p,
  };
}

/// The schedule as a body: the kind, and only the parameters that kind uses. A blank one is left
/// out rather than sent as zero, so a half-filled form fails the form's own check, not the server.
Map<String, Object?> scheduleBody(ScheduleForm form) {
  final uses = form.kind.parameters;
  return {
    'kind': form.kind.wire,
    if (uses.contains(ScheduleParameter.dayOfMonth) && form.dayOfMonth != null)
      'dayOfMonth': form.dayOfMonth,
    if (uses.contains(ScheduleParameter.month) && form.month != null) 'month': form.month,
    if (uses.contains(ScheduleParameter.dayOfWeek) && form.dayOfWeek != null)
      'dayOfWeek': form.dayOfWeek!.wire,
    if (uses.contains(ScheduleParameter.anchorDate) && form.anchorDate != null)
      'anchorDate': form.anchorDate!.iso,
    if (uses.contains(ScheduleParameter.everyMonths) && form.everyMonths != null)
      'everyMonths': form.everyMonths,
  };
}

/// Whether [body] says the same schedule the server already has.
///
/// A schedule this phone cannot read, left as it was, is the same: the form keeps it and the edit
/// sends no schedule, so a newer server's kind survives an edit of the name or amount.
bool sameSchedule(Schedule schedule, Map<String, Object?> body) =>
    (schedule.kind == ScheduleKind.unknown && body['kind'] == ScheduleKind.unknown.wire) ||
    schedule.kind.wire == body['kind'] &&
        schedule.dayOfMonth == body['dayOfMonth'] &&
        schedule.month == body['month'] &&
        schedule.dayOfWeek?.wire == body['dayOfWeek'] &&
        schedule.anchorDate?.iso == body['anchorDate'] &&
        schedule.everyMonths == body['everyMonths'];

/// What the bill sheet holds. Amounts are the text typed, already checked.
final class BillForm {
  const BillForm({
    required this.name,
    required this.expectedAmount,
    required this.schedule,
    this.categoryId,
    this.amountVaries = false,
    this.tolerance = '',
    this.startDate,
    this.endDate,
    this.paidFromAccountId,
    this.debt,
    this.payUrl = '',
    this.effectiveFrom,
    this.saveUp,
  });

  /// "Save up for it" (#212), or null when the sheet did not offer it: nothing is sent then, as
  /// before. Switched off, it is [BillSaveUpForm.off].
  final BillSaveUpForm? saveUp;

  /// "Ends on" (#85): nothing falls after it. Null for none. Never sent for a one-time item,
  /// whose date is its end.
  final CalendarDate? endDate;

  bool get endsOnItsOwn => schedule.kind != ScheduleKind.oneTime;

  /// "From when?": the first due date a changed amount applies to (ADR-0056). Sent only beside a
  /// change to a dated field, because the server refuses a date with nothing to date; null sends
  /// nothing, which the server reads as today.
  final CalendarDate? effectiveFrom;

  /// "Where to pay", `''` for none.
  final String payUrl;

  /// "Paid from": the account Mark paid preselects. Null for none.
  final String? paidFromAccountId;

  /// "This bill pays off a debt", or null when it does not.
  final BillDebtForm? debt;

  final String name;
  final String expectedAmount;
  final ScheduleForm schedule;
  final String? categoryId;
  final bool amountVaries;

  /// Only meaningful when [amountVaries].
  final String tolerance;

  /// "Starts on". Never sent for a fortnightly bill, whose first payment is its start.
  final CalendarDate? startDate;

  bool get startsOnItsOwn =>
      !schedule.kind.firstDateIsStart && schedule.kind != ScheduleKind.oneTime;
}

/// "Save up for it" (#212): whether it is on, the savings account, and what is already saved.
final class BillSaveUpForm {
  const BillSaveUpForm({required this.on, this.accountId, this.alreadySaved = ''});

  static const off = BillSaveUpForm(on: false);

  final bool on;
  final String? accountId;

  /// Unsigned, as typed; `''` or zero sends nothing.
  final String alreadySaved;
}

/// The `saveUp` body the form asks for, or null when it is off or the schedule no longer allows it.
Map<String, Object?>? saveUpBody(BillForm form) {
  final saveUp = form.saveUp;
  final account = saveUp?.accountId;
  if (saveUp == null || !saveUp.on || account == null || account.isEmpty) return null;
  final schedule = form.schedule;
  if (!saveUpAllowed(schedule.kind, hasDate: schedule.anchorDate != null)) return null;
  final already = saveUp.alreadySaved.trim();
  return {
    'accountId': account,
    if (already.isNotEmpty && !RegExp(r'^0+(\.0+)?$').hasMatch(already)) 'alreadySaved': already,
  };
}

/// "This bill pays off a debt": link one by [debtId], or create one from the bill with the type,
/// balance, its date and the rate. The minimum, currency and payment day come from the bill.
final class BillDebtForm {
  const BillDebtForm.link(String this.debtId)
    : name = '',
      type = null,
      balance = '',
      balanceDate = null,
      apr = '';

  const BillDebtForm.create({
    required this.name,
    required String this.type,
    required this.balance,
    required CalendarDate this.balanceDate,
    required this.apr,
  }) : debtId = null;

  final String? debtId;
  final String name;

  /// As the API spells it, `CAR_LOAN`.
  final String? type;
  final String balance;
  final CalendarDate? balanceDate;
  final String apr;

  Map<String, Object?> get body => debtId != null
      ? {'debtId': debtId}
      : {
          'create': {
            if (name.trim().isNotEmpty) 'name': name.trim(),
            'type': type,
            'balance': balance.trim(),
            'balanceDate': balanceDate!.iso,
            'apr': apr.trim(),
          },
        };
}

/// `POST /api/bills`. Optional fields are left out rather than sent empty; the amount varying and
/// its tolerance are sent together or not at all.
Map<String, Object?> createBillBody(BillForm form) => {
  'name': form.name.trim(),
  'expectedAmount': form.expectedAmount.trim(),
  'schedule': scheduleBody(form.schedule),
  if (form.categoryId != null) 'categoryId': form.categoryId,
  if (form.amountVaries) ...{'amountVaries': true, 'tolerance': form.tolerance.trim()},
  if (form.startsOnItsOwn && form.startDate != null) 'startDate': form.startDate!.iso,
  if (form.endsOnItsOwn && form.endDate != null) 'endDate': form.endDate!.iso,
  if (form.paidFromAccountId != null) 'paidFromAccountId': form.paidFromAccountId,
  if (form.debt != null) 'paysOffDebt': form.debt!.body,
  if (form.payUrl.trim().isNotEmpty) 'payUrl': form.payUrl.trim(),
  'saveUp': ?saveUpBody(form),
};

/// `PATCH /api/bills/{id}`: the version and only what changed.
Map<String, Object?> billPatch(Bill original, BillForm form) {
  final patch = <String, Object?>{'version': original.version};
  final name = form.name.trim();
  if (name != original.name) patch['name'] = name;
  final amount = form.expectedAmount.trim();
  if (!sameAmount(amount, original.expectedAmount)) patch['expectedAmount'] = amount;
  final schedule = scheduleBody(form.schedule);
  if (!sameSchedule(original.schedule, schedule)) patch['schedule'] = schedule;
  if (form.categoryId != original.categoryId) patch['categoryId'] = form.categoryId;
  // Together in both directions: a tolerance without the flag is refused, and so is the flag
  // without a tolerance.
  final tolerance = form.tolerance.trim();
  final toleranceChanged = form.amountVaries && !sameAmount(tolerance, original.tolerance ?? '');
  if (form.amountVaries != original.amountVaries || toleranceChanged) {
    patch['amountVaries'] = form.amountVaries;
    if (form.amountVaries) patch['tolerance'] = tolerance;
  }
  if (form.startsOnItsOwn && form.startDate != original.startDate) {
    patch['startDate'] = form.startDate?.iso;
  }
  // Only when it changed: an edit that leaves it says nothing, so it is never dropped (#85).
  if (form.endsOnItsOwn && form.endDate != original.endDate) {
    patch['endDate'] = form.endDate?.iso;
  }
  if (form.paidFromAccountId != original.paidFromAccountId) {
    patch['paidFromAccountId'] = form.paidFromAccountId;
  }
  final payUrl = form.payUrl.trim().isEmpty ? null : form.payUrl.trim();
  if (payUrl != original.payUrl) patch['payUrl'] = payUrl;
  // Only for a bill that pays off no debt yet: a linked one names its debt instead.
  if (form.debt != null && original.debtId == null) patch['paysOffDebt'] = form.debt!.body;
  // "Save up for it" (#212), three-way: only when it changed. Off, or a schedule that no longer
  // allows it, sends null in the same edit, which the server asks for (M6).
  if (form.saveUp != null) {
    final saving = original.saveUp?.open ?? false;
    final wanted = saveUpBody(form);
    if (wanted != null && (!saving || wanted['accountId'] != original.saveUp?.accountId)) {
      patch['saveUp'] = wanted;
    } else if (wanted == null && saving) {
      patch['saveUp'] = null;
    }
  }
  // "From when?" travels only with a change to a dated field: a stale date left in a hidden
  // control must never reach the body, because the server answers 400 to one with nothing to date.
  if (billPatchChangesAmount(patch) && form.effectiveFrom != null) {
    patch['effectiveFrom'] = form.effectiveFrom!.iso;
  }
  return patch;
}

/// What the income sheet holds.
///
/// Only the pay kind's own figures are sent: [amount] for a fixed amount, the rate and hours for
/// hourly pay. [effectiveFrom] answers "from when?" for changed pay; null is the next paycheck.
final class IncomeForm {
  const IncomeForm({
    required this.name,
    required this.amount,
    required this.schedule,
    this.hourly = false,
    this.hourlyRate = '',
    this.minHours = '',
    this.maxHours = '',
    this.startDate,
    this.effectiveFrom,
    this.accountId,
  });

  final String name;

  /// What arrives each time; the month's total is the server's arithmetic.
  final String amount;
  final bool hourly;

  /// Take-home per hour, and usual hours per week as a range.
  final String hourlyRate;
  final String minHours;
  final String maxHours;
  final CalendarDate? startDate;
  final CalendarDate? effectiveFrom;
  final ScheduleForm schedule;
  final String? accountId;

  /// "Starts on". A one-time source's date is its own start, and one every few months starts on
  /// its first payday (#210), so neither sends one.
  bool get startsOnItsOwn =>
      schedule.kind != ScheduleKind.oneTime && schedule.kind != ScheduleKind.everyNMonths;
}

/// The pay terms, wholesale: `FIXED` with its amount, or `HOURLY` with its rate and hours.
Map<String, Object?> payTermsBody(IncomeForm form) => form.hourly
    ? {
        'payKind': 'HOURLY',
        'hourlyRate': form.hourlyRate.trim(),
        'minHours': form.minHours.trim(),
        'maxHours': form.maxHours.trim(),
      }
    : {'payKind': 'FIXED', 'amount': form.amount.trim()};

/// Whether the form's pay differs from the terms the source showed — the "from when?" question.
bool payTermsChanged(IncomeSource original, IncomeForm form) {
  if (form.hourly != original.hourly) return true;
  if (!form.hourly) return !sameAmount(form.amount.trim(), original.amount);
  return !sameAmount(form.hourlyRate.trim(), original.hourlyRate ?? '') ||
      !sameAmount(form.minHours.trim(), original.minHours ?? '') ||
      !sameAmount(form.maxHours.trim(), original.maxHours ?? '');
}

Map<String, Object?> createIncomeBody(IncomeForm form) => {
  'name': form.name.trim(),
  ...payTermsBody(form),
  'schedule': scheduleBody(form.schedule),
  if (form.accountId != null) 'accountId': form.accountId,
  // A one-time source's date is its own start: the server ignores a start date, so none is sent.
  if (form.startDate != null && form.startsOnItsOwn) 'startDate': form.startDate!.iso,
};

/// [today] is the phone's own date: "from the next paycheck" is from today, and the server would
/// otherwise use its own (UTC) one.
Map<String, Object?> incomePatch(IncomeSource original, IncomeForm form, CalendarDate today) {
  final patch = <String, Object?>{'version': original.version};
  final name = form.name.trim();
  if (name != original.name) patch['name'] = name;
  // Terms move wholesale and dated: each paycheck uses the terms in effect on its pay date.
  if (payTermsChanged(original, form)) {
    patch.addAll(payTermsBody(form));
    patch['effectiveFrom'] = (form.effectiveFrom ?? today).iso;
  }
  if (form.startsOnItsOwn && form.startDate != original.startDate) {
    patch['startDate'] = form.startDate?.iso;
  }
  final schedule = scheduleBody(form.schedule);
  if (!sameSchedule(original.schedule, schedule)) patch['schedule'] = schedule;
  if (form.accountId != original.accountId) patch['accountId'] = form.accountId;
  return patch;
}

/// One paycheck's plan figure, changed from its own pay date: a fixed amount from [payDate] on
/// (ADR-0044). The server replaces any terms that started on or after it, so later paychecks plan
/// this too, and earlier ones keep theirs. A pay change set for a later date is replaced.
///
/// **No `payKind`**: the amount alone, as an older client sends, so the server's guard refuses it
/// (`409 income-pay-kind-required`) rather than replace hourly pay set for a later date.
Map<String, Object?> plannedFromPatch(int version, String amount, CalendarDate payDate) => {
  'version': version,
  'amount': amount.trim(),
  'effectiveFrom': payDate.iso,
};

/// Retiring a source: paychecks on or before [endDate] still count (ADR-0044).
Map<String, Object?> retireIncomePatch(int version, CalendarDate endDate) => {
  'version': version,
  'active': false,
  'endDate': endDate.iso,
};

/// Marking a paycheck received. **No version**, as for an occurrence: the same statement twice is
/// the same statement. [recordDeposit] (#87) writes the deposit in the source's account; it is
/// left out when the source has no account to write it in (a deposit already recorded is linked
/// instead, [linkDepositBody]). `requireDeposit` is always sent (#115): a receipt that would leave
/// no deposit is refused (`422 paycheck-needs-deposit`) instead of ticked.
///
/// [keepTransactionId] is the deposit a received paycheck is already linked to (and did not
/// record): sent back with a changed amount, it keeps the link. Never with [recordDeposit].
Map<String, Object?> receiveBody(
  String receivedAmount, {
  bool recordDeposit = false,
  String? keepTransactionId,
  String? bankMatchToken,
  bool bankRowsDeclined = false,
}) => {
  'receivedAmount': receivedAmount.trim(),
  'transactionId': ?keepTransactionId,
  if (bankRowsDeclined) 'bankRowsDeclined': true,
  // Using the bank's row records nothing, so it never goes with `recordDeposit` (rule 30).
  'bankMatchToken': ?bankMatchToken,
  if (recordDeposit && bankMatchToken == null && keepTransactionId == null) 'recordDeposit': true,
  'requireDeposit': true,
};

/// "Use a deposit already recorded": the transaction alone. The amount is the deposit's own, and
/// `recordDeposit` is never sent with it (`400 one-or-the-other`).
Map<String, Object?> linkDepositBody(String transactionId) => {
  'transactionId': transactionId,
  'requireDeposit': true,
};

/// Retiring or restoring: the version and the flag, nothing else.
Map<String, Object?> activePatch(int version, {required bool active}) => {
  'version': version,
  'active': active,
};

/// One-tap Skip and Mark as due: the status alone. **No version**: the URL is valid before
/// anything exists at it, and recording the same status twice is the same request twice.
Map<String, Object?> statusBody(OccurrenceStatus status) => {'status': status.wire};

/// One-tap Mark paid: what was budgeted, on [today], the phone's own date, **recorded in
/// [paidFromAccountId]** (#115). The server's clock is UTC, so without [today] the morning of the
/// 1st east of UTC is recorded in the month before.
///
/// `requireTransaction` is always sent: Mark paid on Budget means money moved, so a payment that
/// would leave no transaction is refused (`422 bill-paid-needs-transaction`) instead of ticked.
///
/// [recordDebtPayment] (#127) is sent only when true, and only the server decides whether the bill
/// pays a debt: an older server ignores the key and a phone that never sets it behaves as before.
Map<String, Object?> markPaidBody(
  CalendarDate today, {
  required String paidFromAccountId,
  bool recordDebtPayment = false,
  // The bank's row instead of a new one (rule 30); the server finds it by this amount.
  String? bankMatchToken,
  String? actualAmount,
  bool bankRowsDeclined = false,
  // "Also move $600 from Savings" (#212): sent only when shown and left ticked.
  bool moveFromSavings = false,
}) => {
  'status': OccurrenceStatus.paid.wire,
  if (bankRowsDeclined) 'bankRowsDeclined': true,
  'bankMatchToken': ?bankMatchToken,
  if (bankMatchToken != null && actualAmount != null) 'actualAmount': actualAmount,
  'today': today.iso,
  'paidFromAccountId': paidFromAccountId,
  'requireTransaction': true,
  if (recordDebtPayment) 'recordDebtPayment': true,
  if (moveFromSavings) 'moveFromSavings': true,
};

/// `POST /api/bills/{id}/occurrences/{date}/move-from-savings` (#212): `{}` records the move (or
/// the server links the bank's transfer it finds); `{transactionId}` links that transfer, the one
/// the read offered (N8), or is refused (`not-the-move`) rather than recording a second move.
Map<String, Object?> moveFromSavingsBody([String? transactionId]) => {
  'transactionId': ?transactionId,
};

/// `POST /api/bills/{id}/set-asides` (#212): record a transfer of [amount] from [fromAccountId].
Map<String, Object?> setAsideBody(
  CalendarDate today, {
  required CalendarDate date,
  required String amount,
  required String fromAccountId,
}) => {
  'date': date.iso,
  'amount': amount.trim(),
  'fromAccountId': fromAccountId,
  'today': today.iso,
};

/// The same, linking the bank's money-in row in the savings account instead (D9).
Map<String, Object?> setAsideLinkBody(CalendarDate today, String transactionId) => {
  'date': today.iso,
  'transactionId': transactionId,
  'today': today.iso,
};

/// "Use a transaction already recorded": the transaction alone. Its amount and date are the
/// payment's, so nothing else is sent (the server refuses more with a `400`).
///
/// [recordDebtPayment] is the debt box when it was shown, sent either way (0.8.2): an absent one
/// now pays the loan down when that is certain. Null when no box was shown.
Map<String, Object?> linkPaidBody(
  String transactionId, {
  bool? recordDebtPayment,
  // The box ticked past "already logged" (0.8.2): a second payment on the loan, on purpose.
  bool secondDebtPayment = false,
}) => {
  'status': OccurrenceStatus.paid.wire,
  'transactionId': transactionId,
  'requireTransaction': true,
  'recordDebtPayment': ?recordDebtPayment,
  if (recordDebtPayment == true && secondDebtPayment) 'secondDebtPayment': true,
};

/// A payment that was not simply "what was budgeted, today". Both figures are left out when empty.
/// "Paid from" is left out when `''`, which keeps whatever is already linked. `requireTransaction`
/// is always sent (#115), so a payment with no account and none already kept is refused, not ticked.
Map<String, Object?> paidBody({
  required String actualAmount,
  CalendarDate? paidDate,
  String paidFromAccountId = '',
  bool recordDebtPayment = false,
  String? bankMatchToken,
  bool bankRowsDeclined = false,
}) => {
  'status': OccurrenceStatus.paid.wire,
  if (bankRowsDeclined) 'bankRowsDeclined': true,
  'bankMatchToken': ?bankMatchToken,
  if (actualAmount.trim().isNotEmpty) 'actualAmount': actualAmount.trim(),
  if (paidDate != null) 'paidDate': paidDate.iso,
  if (paidFromAccountId.isNotEmpty) 'paidFromAccountId': paidFromAccountId,
  'requireTransaction': true,
  if (recordDebtPayment) 'recordDebtPayment': true,
};

/// Whether a patch would change anything beyond the version it carries.
bool patchIsEmpty(Map<String, Object?> patch) => patch.length == 1;
