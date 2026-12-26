import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/terms.dart' show debtPatchChangesTerms;
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/year_month.dart';

/// The debt request bodies, built exactly as the web's `debt-patch.ts` builds them — and in
/// particular **the three-way `PATCH`** (debt-plan.md, API):
///
/// | the body carries | it means |
/// |---|---|
/// | the key is **absent** | leave the field exactly as it is |
/// | the key is **`null`** | **release** it: the server solves it, and it reads `Solved` |
/// | the key carries a **value** | enter it, and the solver works around it |
///
/// So a key is added only when a change says so; nothing is inferred from emptiness. A client that
/// sent the whole form would release every field the household had entered, silently.

/// What a form says about one solver field.
sealed class TermChange<T> {
  const TermChange();
}

/// Not mentioned: the stored value stands, and no key is sent.
final class Unchanged<T> extends TermChange<T> {
  const Unchanged();
}

/// Handed back to the solver: sent as an explicit `null`.
final class Released<T> extends TermChange<T> {
  const Released();
}

/// The household typed it.
final class Entered<T> extends TermChange<T> {
  const Entered(this.value);
  final T value;
}

/// A `PATCH` body carrying the version and exactly the solver instructions it was given.
Map<String, Object?> termsPatch(
  int version, {
  TermChange<String> apr = const Unchanged(),
  TermChange<String> payment = const Unchanged(),
  TermChange<int> monthsLeft = const Unchanged(),
  TermChange<String> payoffMonth = const Unchanged(),
}) {
  final patch = <String, Object?>{'version': version};
  void put<T>(String key, TermChange<T> change) {
    switch (change) {
      case Unchanged():
        break;
      case Released():
        patch[key] = null;
      case Entered(:final value):
        patch[key] = value;
    }
  }

  put('apr', apr);
  put('payment', payment);
  put('monthsLeft', monthsLeft);
  put('payoffMonth', payoffMonth);
  return patch;
}

/// What the add / edit sheet holds. Every amount is the text typed.
final class DebtForm {
  const DebtForm({
    required this.name,
    required this.balance,
    required this.balanceDate,
    required this.minimumPayment,
    this.type,
    this.servicer = '',
    this.currency = '',
    this.apr = '',
    this.aprSolved = false,
    this.originalBalance = '',
    this.accountId,
    this.billId,
    this.payUrl = '',
    this.extraPerMonth = '',
    this.originalTermMonths = '',
    this.noRollOver = false,
    this.effectiveMonth,
    this.creditLimit,
  });

  /// The server's debt, for an edit. A solved rate opens empty with the box ticked, so the field
  /// never presents a figure the household did not assert as though they had.
  factory DebtForm.of(Debt debt) => DebtForm(
    name: debt.name,
    // A type this phone has never heard of stays the server's: null here, and never sent back.
    type: DebtType.parse(debt.type),
    servicer: debt.servicer ?? '',
    currency: debt.currency,
    balance: trimAmount(debt.balance),
    balanceDate: debt.balanceAsOf,
    apr: debt.aprSource == TermSource.entered ? trimAmount(debt.apr ?? '') : '',
    aprSolved: debt.aprSource != TermSource.entered,
    minimumPayment: trimAmount(debt.minimumPayment),
    originalBalance: debt.originalBalance == null ? '' : trimAmount(debt.originalBalance!),
    accountId: debt.accountId,
    billId: debt.billId,
    payUrl: debt.payUrl ?? '',
    extraPerMonth: debt.extraPerMonth == null ? '' : trimAmount(debt.extraPerMonth!),
    originalTermMonths: debt.originalTermMonths?.toString() ?? '',
    noRollOver: debt.noRollOver,
    creditLimit: debt.creditLimit == null ? '' : trimAmount(debt.creditLimit!),
  );

  /// "From which month?": the first month changed terms apply to (ADR-0056). Sent only beside a
  /// change to a dated field, because the server refuses a month with nothing to date; null sends
  /// nothing, which the server reads as the current month.
  final YearMonth? effectiveMonth;

  /// The household's own regular extra on this debt; empty means none.
  final String extraPerMonth;

  /// From the loan papers, in months; empty means none. Used only to check the minimum.
  final String originalTermMonths;

  /// Roll nothing onto this debt.
  final bool noRollOver;

  final String name;

  /// Null on an edit of a debt whose type this phone does not know: left as it is. A new debt's
  /// is always set, and one left null is sent as `OTHER`.
  final DebtType? type;

  /// Empty means none — on an edit, a **clear**.
  final String servicer;

  /// Empty means the household's own; offered only when creating, with no account named.
  final String currency;
  final String balance;

  /// The date the balance was true: with the balance, the anchor.
  final CalendarDate balanceDate;
  final String apr;

  /// "Work the rate out for me" — the release, as an interaction. Edit only.
  final bool aprSolved;
  final String minimumPayment;

  /// Empty means absent, and progress is then absent rather than 0%.
  final String originalBalance;
  final String? accountId;

  /// The bill that pays its minimum, so the minimum is counted once.
  final String? billId;

  /// "Where to pay"; empty means none — on an edit, a **clear**.
  final String payUrl;

  /// A revolving debt's own credit limit (#64); empty means none — on an edit, a **clear**. Null
  /// when the sheet does not offer it (an installment type, or a debt held at a card, whose limit
  /// is the card's): nothing is sent.
  final String? creditLimit;
}

/// `POST /api/debts`. **The rate is required here**: solving for one needs a payment and a
/// horizon, which this form does not collect.
Map<String, Object?> createDebtBody(DebtForm form) => {
  'name': form.name.trim(),
  // The kind beside the type that decides it, for the server's required field.
  'kind': (form.type ?? DebtType.other).kind,
  'type': (form.type ?? DebtType.other).wire,
  'balance': form.balance.trim(),
  'balanceDate': form.balanceDate.iso,
  'minimumPayment': form.minimumPayment.trim(),
  if (form.apr.trim().isNotEmpty) 'apr': form.apr.trim(),
  if (form.servicer.trim().isNotEmpty) 'servicer': form.servicer.trim(),
  if (form.currency.trim().isNotEmpty && form.accountId == null)
    'currency': form.currency.trim().toUpperCase(),
  if (form.originalBalance.trim().isNotEmpty) 'originalBalance': form.originalBalance.trim(),
  if (form.accountId != null) 'accountId': form.accountId,
  if (form.billId != null) 'billId': form.billId,
  if (form.payUrl.trim().isNotEmpty) 'payUrl': form.payUrl.trim(),
  // Optional, and sent only when given: a server a release behind refuses no field it lacks, so
  // a phone ahead of it stays as close as it can to what it sent before.
  if (form.extraPerMonth.trim().isNotEmpty) 'extraPerMonth': form.extraPerMonth.trim(),
  if (form.originalTermMonths.trim().isNotEmpty)
    'originalTermMonths': int.parse(form.originalTermMonths.trim()),
  if (form.noRollOver) 'noRollOver': true,
  if ((form.type ?? DebtType.other).kind == 'CREDIT_CARD' &&
      (form.creditLimit?.trim() ?? '').isNotEmpty)
    'creditLimit': form.creditLimit!.trim(),
};

/// `PATCH /api/debts/{id}` answering the bill-split question: the parts given, the split
/// confirmed, and whatever is left counted as extra (ADR-0047).
Map<String, Object?> splitAnswerBody(
  int version, {
  String escrow = '',
  String insurance = '',
  String fees = '',
}) => {
  'version': version,
  'billSplitConfirmed': true,
  if (escrow.trim().isNotEmpty) 'escrowPerPayment': escrow.trim(),
  if (insurance.trim().isNotEmpty) 'insurancePerPayment': insurance.trim(),
  if (fees.trim().isNotEmpty) 'feesPerPayment': fees.trim(),
};

/// `PATCH /api/debts/{id}`: only what changed, with the rate's three-way answer made explicit.
///
/// **The balance is not here.** It is never solved and never patched — it moves through
/// `POST /api/debts/{id}/balance`, which keeps its date and its provenance.
Map<String, Object?> debtPatch(Debt original, DebtForm form) {
  final patch = termsPatch(original.version, apr: _aprChange(original, form));
  final name = form.name.trim();
  if (name != original.name) patch['name'] = name;
  final type = form.type;
  if (type != null && type.wire != original.type) patch['type'] = type.wire;
  final minimum = form.minimumPayment.trim();
  if (!sameAmount(minimum, original.minimumPayment)) patch['minimumPayment'] = minimum;
  // Nullable text and the links: absent keeps them, null clears them.
  final servicer = form.servicer.trim().isEmpty ? null : form.servicer.trim();
  if (servicer != original.servicer) patch['servicer'] = servicer;
  final payUrl = form.payUrl.trim().isEmpty ? null : form.payUrl.trim();
  if (payUrl != original.payUrl) patch['payUrl'] = payUrl;
  final originalBalance = form.originalBalance.trim();
  if (originalBalance.isEmpty) {
    if (original.originalBalance != null) patch['originalBalance'] = null;
  } else if (original.originalBalance == null ||
      !sameAmount(originalBalance, original.originalBalance!)) {
    patch['originalBalance'] = originalBalance;
  }
  if (form.accountId != original.accountId) patch['accountId'] = form.accountId;
  if (form.billId != original.billId) patch['billId'] = form.billId;
  // The newer fields: sent only when changed, empty clearing what was there.
  final extra = form.extraPerMonth.trim();
  if (extra.isEmpty) {
    if (original.extraPerMonth != null) patch['extraPerMonth'] = null;
  } else if (original.extraPerMonth == null || !sameAmount(extra, original.extraPerMonth!)) {
    patch['extraPerMonth'] = extra;
  }
  final term = int.tryParse(form.originalTermMonths.trim());
  if (term != original.originalTermMonths) patch['originalTermMonths'] = term;
  if (form.noRollOver != original.noRollOver) patch['noRollOver'] = form.noRollOver;
  // Only on a revolving type: moving to an installment one, the server clears it itself.
  final limit = form.creditLimit?.trim();
  final revolving = (form.type?.kind ?? original.kind) == 'CREDIT_CARD';
  if (limit != null && revolving) {
    if (limit.isEmpty) {
      if (original.creditLimit != null) patch['creditLimit'] = null;
    } else if (original.creditLimit == null || !sameAmount(limit, original.creditLimit!)) {
      patch['creditLimit'] = limit;
    }
  }
  // A stale month left in a hidden control must never reach the body: the server answers 400 to a
  // month with no dated change beside it.
  if (debtPatchChangesTerms(patch) && form.effectiveMonth != null) {
    patch['effectiveMonth'] = form.effectiveMonth!.wire;
  }
  return patch;
}

/// What the form says about the rate. The two middle cases are the ones a careless client gets
/// wrong: ticked on an entered rate **releases** it (explicit null); ticked on an already-solved
/// rate says **nothing** (no key); the same figure says nothing either.
TermChange<String> _aprChange(Debt original, DebtForm form) {
  final typed = form.apr.trim();
  if (form.aprSolved) {
    return original.aprSource == TermSource.entered ? const Released() : const Unchanged();
  }
  if (typed.isEmpty) return const Unchanged();
  final stored = original.aprSource == TermSource.entered ? original.apr : null;
  return stored != null && sameAmount(typed, stored) ? const Unchanged() : Entered(typed);
}

/// What the log-a-payment sheet holds.
final class PaymentForm {
  const PaymentForm({
    required this.paidDate,
    required this.amount,
    this.paidFromAccountId,
    this.recordTransaction = false,
    this.note = '',
    this.plannedExtraId,
    this.plannedExtraPart = '',
    this.bankMatchToken,
    this.bankRowsDeclined = false,
    this.transactionId,
    this.billDueDate,
    this.confirmSecondPayment = false,
    this.extraPayment = false,
  });

  /// Which of the bill's dates this pays, when its month has more than one (#176).
  final CalendarDate? billDueDate;

  /// The person said this is another payment, in a month the debt's bill already paid (#176).
  final bool confirmSecondPayment;

  /// "No, it's extra" to "Is this the {date} payment?" (#176): on top of the regular payment, it
  /// pays no bill date and is never asked about. False sends nothing, as an older phone does.
  final bool extraPayment;

  /// A row already in the ledger that is this payment's money (#170, "Match to a bill or debt"):
  /// the payment links it and records nothing, so no account moves.
  final String? transactionId;

  /// The bank's row was offered and a new one is recorded instead (rule 28a).
  final bool bankRowsDeclined;

  /// The bank's row as this payment (rule 30); then nothing is recorded in the account.
  final String? bankMatchToken;

  final CalendarDate paidDate;
  final String amount;

  /// The planned extra this payment counts toward, and how much of it does, as typed (ADR-0057).
  /// Null or empty is not linked. A link with no part is what is left of the row, capped at the
  /// payment, by the server.
  final String? plannedExtraId;
  final String plannedExtraPart;

  /// Where the money left — **not** a transaction, and not where the debt is held.
  final String? paidFromAccountId;

  /// "Take it out of {account}" (#88): also record the money-out transaction. Only meaningful with
  /// [paidFromAccountId] (the server refuses it otherwise), so the body drops it without one.
  final bool recordTransaction;
  final String note;
}

/// `POST /api/debts/{id}/payments`. **The split is not sent and never computed here**: the server
/// works out the interest and the principal under the rate in force and reports them back.
Map<String, Object?> logPaymentBody(PaymentForm form) => {
  'paidDate': form.paidDate.iso,
  'amount': form.amount.trim(),
  if (form.paidFromAccountId != null) 'paidFromAccountId': form.paidFromAccountId,
  // Absent unless ticked, so an unticked box sends exactly the body an older phone sent.
  if (form.bankRowsDeclined) 'bankRowsDeclined': true,
  if (form.transactionId != null) ...{
    'transactionId': form.transactionId,
    'recordTransaction': false,
  } else if (form.bankMatchToken != null)
    'bankMatchToken': form.bankMatchToken
  else if (form.paidFromAccountId != null && form.recordTransaction)
    'recordTransaction': true,
  if (form.note.trim().isNotEmpty) 'note': form.note.trim(),
  if (form.billDueDate case final day?) 'billDueDate': day.iso,
  if (form.confirmSecondPayment) 'confirmSecondPayment': true,
  if (form.extraPayment) 'extraPayment': true,
  // Only when the household linked it, and a part never without its id (that is a 400).
  if (form.plannedExtraId != null && form.plannedExtraId!.isNotEmpty) ...{
    'plannedExtraId': form.plannedExtraId,
    if (form.plannedExtraPart.trim().isNotEmpty) 'plannedExtraPart': form.plannedExtraPart.trim(),
  },
};

/// `POST /api/debts/{id}/payments/preview`: the amount in a body, never a URL, and the date the
/// payment will carry — which month's interest it carries depends on it (ADR-0043).
Map<String, Object?> previewBody(String amount, CalendarDate paidDate) => {
  'amount': amount.trim(),
  'paidDate': paidDate.iso,
};

/// `POST /api/debts/{id}/balance`: what a statement says, and when that was true. A statement wins.
Map<String, Object?> confirmBalanceBody({
  required String balance,
  required CalendarDate balanceDate,
  String note = '',
}) => {
  'balance': balance.trim(),
  'balanceDate': balanceDate.iso,
  if (note.trim().isNotEmpty) 'note': note.trim(),
};

/// `PUT /api/debt-plan`, choosing a named strategy.
Map<String, Object?> strategyBody(int version, Strategy strategy) => {
  'version': version,
  'strategy': strategy.wire,
};

/// `PUT /api/debt-plan` with **the whole order**: a debt the list leaves out has its position
/// cleared, so one currency's ladder alone would unplace the other's.
Map<String, Object?> customOrderBody(int version, List<String> order) => {
  'version': version,
  'strategy': Strategy.custom.wire,
  'customOrder': order,
};

/// `PUT /api/debt-plan`, the extra on top of the minimums. The server adds the minimums, which are
/// always paid; this phone needs a server that reads `extraAmount`.
Map<String, Object?> extraAmountBody(int version, String amount) => {
  'version': version,
  'extraAmount': amount.trim(),
};

/// Whether a patch would change anything beyond the version it carries.
bool patchIsEmpty(Map<String, Object?> patch) => patch.length == 1;

/// How many months from one `YYYY-MM` to another — the only delta the what-if states. Date
/// arithmetic, never money. Null when either is absent: an unknown delta is left out, not a zero.
int? monthsBetween(String? from, String? to) {
  final start = YearMonth.tryParse(from);
  final end = YearMonth.tryParse(to);
  return start == null || end == null ? null : start.monthsUntil(end);
}

/// The month a line reaches zero in. A point is what is owed at the **start** of its month, so the
/// first point at zero is the month after it cleared — the month before that is the answer, which
/// for a debt's own pace reproduces `payoffMonth` exactly.
String? clearedMonth(List<SeriesPoint> points) {
  for (final point in points) {
    if (signOf(point.balance) == 0) return YearMonth.tryParse(point.month)?.shift(-1).wire;
  }
  return null;
}

/// What the *Add an old statement* sheet holds: what the debt owed on an earlier date.
final class PastBalanceForm {
  const PastBalanceForm({required this.date, required this.balance});

  final CalendarDate date;

  /// The figure as typed. It stays a string from the keystroke to the server (ADR-0006).
  final String balance;
}

/// `POST /api/debts/{id}/past-balances`: the web's body, with the balance a trimmed string.
Map<String, Object?> pastBalanceBody(PastBalanceForm form) => {
  'date': form.date.iso,
  'balance': form.balance.trim(),
};

/// The server's floor for any debt date (`DebtDates.requirePlausible`).
final CalendarDate earliestStatement = CalendarDate(1900, 1, 1);

/// `2026-09-01` → `2026-08-31`. A calendar question, not money.
CalendarDate dayBefore(CalendarDate date) {
  final before = DateTime.utc(date.year, date.month, date.day - 1);
  return CalendarDate(before.year, before.month, before.day);
}

/// The newest date an old statement may carry: the day before the current balance's, and never
/// later than today.
CalendarDate latestStatement(CalendarDate currentBalanceOn, CalendarDate today) {
  final before = dayBefore(currentBalanceOn);
  return before.compareTo(today) < 0 ? before : today;
}

/// Why a statement date cannot be sent.
enum StatementDateProblem { required, tooEarly, future, tooLate }

/// The statement's date rules, mirroring the server's so the person finds out before submitting:
/// not before 1900, not in the future, and before the debt's current balance date. The server still
/// decides. Checked in that order, as the web's `statementDate` does.
StatementDateProblem? statementDateProblem(
  CalendarDate? date, {
  required CalendarDate currentBalanceOn,
  required CalendarDate today,
}) {
  if (date == null) return StatementDateProblem.required;
  if (date.compareTo(earliestStatement) < 0) return StatementDateProblem.tooEarly;
  if (date.compareTo(today) > 0) return StatementDateProblem.future;
  if (date.compareTo(dayBefore(currentBalanceOn)) > 0) return StatementDateProblem.tooLate;
  return null;
}
