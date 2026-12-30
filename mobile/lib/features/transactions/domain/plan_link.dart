import 'package:decimal/decimal.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/shared/debt_box.dart';

/// Settling a transaction already recorded against the bill or paycheck it paid (#112).
///
/// Shapes are what `GET /api/transactions/{id}/plan-candidates` and `POST .../plan-link` speak.
/// Amounts are strings ([Money.fromWire]), never a `double` (ADR-0006). Every field a release
/// behind might not send is read leniently: a missing flag is false, a missing list is empty.
enum PlanLinkKind {
  bill,
  income,
  none;

  static PlanLinkKind parse(String? wire) => switch (wire) {
    'BILL' => bill,
    'INCOME' => income,
    _ => none,
  };
}

/// Which rule picked the suggestion; absent when nothing was suggested.
///
/// **A value this phone does not know is [other], not null and not an error**: the suggestion is
/// still the server's and is still shown, with a plain "Suggested" tag. `AMOUNT_MATCH` is such a
/// value now: the server stopped suggesting on the amount alone (#115) and a release that still
/// does is simply "suggested".
enum SuggestedBy {
  ruleMatch,
  nameMatch,
  other;

  static SuggestedBy? parse(String? wire) => switch (wire) {
    null => null,
    'RULE_MATCH' => ruleMatch,
    'NAME_MATCH' => nameMatch,
    _ => other,
  };
}

/// A debt payment already logged that may be the one a bill is about to record (#113).
final class ExistingPayment implements MayBeOnTheLoan {
  const ExistingPayment({required this.amount, required this.date, this.mayBe = false});

  static ExistingPayment? fromJson(JsonMap json, String currency) {
    final logged = json.objectOrNull('existingPayment');
    return logged == null
        ? null
        : ExistingPayment(
            amount: Money.fromWire(logged.string('amount'), currency),
            date: CalendarDate.parse(logged.string('date')),
            // Absent from an older server, and from a payment known to be on the loan (0.8.3).
            mayBe: logged.booleanOr('mayBe', fallback: false),
          );
  }

  final Money amount;
  final CalendarDate date;

  /// It only may be this row's payment, and the server asks in Needs you (0.8.3).
  @override
  final bool mayBe;
}

/// An unpaid bill occurrence a transaction could settle.
final class BillCandidate {
  const BillCandidate({
    required this.billId,
    required this.billName,
    required this.dueDate,
    required this.expectedAmount,
    required this.overdue,
    required this.amountMatches,
    required this.suggested,
    required this.debtPrompt,
    this.suggestedBy,
    this.debtId,
    this.debtName,
    this.paidWithoutTransaction = false,
    this.existingPayment,
  });

  factory BillCandidate.fromJson(JsonMap json, String currency) {
    final debtId = json.stringOrNull('debtId');
    final debtName = json.stringOrNull('debtName');
    return BillCandidate(
      billId: json.string('billId'),
      billName: json.string('billName'),
      dueDate: CalendarDate.parse(json.string('dueDate')),
      expectedAmount: Money.fromWire(json.string('expectedAmount'), currency),
      overdue: json.booleanOr('overdue', fallback: false),
      amountMatches: json.booleanOr('amountMatches', fallback: true),
      suggested: json.booleanOr('suggested', fallback: false),
      suggestedBy: SuggestedBy.parse(json.stringOrNull('suggestedBy')),
      debtId: debtId,
      debtName: debtName,
      // Only ever true with a debt to name: a prompt with nothing to say is no prompt.
      debtPrompt: json.booleanOr('debtPrompt', fallback: false) && debtName != null,
      // Absent from a server a release behind: read as false.
      paidWithoutTransaction: json.booleanOr('paidWithoutTransaction', fallback: false),
      existingPayment: ExistingPayment.fromJson(json, currency),
    );
  }

  final String billId;
  final String billName;
  final CalendarDate dueDate;
  final Money expectedAmount;
  final bool overdue;
  final bool amountMatches;
  final bool suggested;
  final SuggestedBy? suggestedBy;
  final String? debtId;
  final String? debtName;
  final bool debtPrompt;

  /// Already paid and nothing records it (#115); linking fills it in.
  final bool paidWithoutTransaction;

  /// Logged on the debt this month already: ask about the debt unticked.
  final ExistingPayment? existingPayment;

  String get key => 'bill|$billId|${dueDate.iso}';
}

/// An expected paycheck a deposit could settle.
final class IncomeCandidate {
  const IncomeCandidate({
    required this.incomeSourceId,
    required this.incomeSourceName,
    required this.payDate,
    required this.plannedAmount,
    required this.amountMatches,
    required this.suggested,
    this.suggestedBy,
    this.receivedWithoutDeposit = false,
    this.amountDifference,
  });

  factory IncomeCandidate.fromJson(JsonMap json, String currency) {
    final difference = json.stringOrNull('amountDifference');
    return IncomeCandidate(
      incomeSourceId: json.string('incomeSourceId'),
      incomeSourceName: json.string('incomeSourceName'),
      payDate: CalendarDate.parse(json.string('payDate')),
      plannedAmount: Money.fromWire(json.string('plannedAmount'), currency),
      amountMatches: json.booleanOr('amountMatches', fallback: true),
      suggested: json.booleanOr('suggested', fallback: false),
      suggestedBy: SuggestedBy.parse(json.stringOrNull('suggestedBy')),
      receivedWithoutDeposit: json.booleanOr('receivedWithoutDeposit', fallback: false),
      // 0.10.2; absent from an older server, and within the plan.
      amountDifference: difference == null ? null : Money.fromWire(difference, currency),
    );
  }

  final String incomeSourceId;
  final String incomeSourceName;
  final CalendarDate payDate;

  /// The plan figure, or what was marked received when [receivedWithoutDeposit].
  final Money plannedAmount;
  final bool amountMatches;
  final bool suggested;
  final SuggestedBy? suggestedBy;

  /// Already received with no deposit behind it (#116): linking fills it in. False from an older
  /// server, which does not offer such a paycheck at all.
  final bool receivedWithoutDeposit;

  /// The deposit less the plan figure, signed: what linking adds to (or takes from) the month's
  /// income (0.10.2). Null within the plan, and from an older server.
  final Money? amountDifference;

  /// The difference, when there is one worth saying.
  Money? get differs {
    final difference = amountDifference;
    return difference == null || difference.amount == Decimal.zero ? null : difference;
  }

  String get key => 'income|$incomeSourceId|${payDate.iso}';
}

/// Why a paycheck's recorded deposit cannot give way to this row (0.10.2).
enum NotReplaceable {
  reconciled,
  fromBank,
  edited,
  transfer;

  /// An unknown reason from a newer server reads as [edited]: the swap is still refused.
  static NotReplaceable? parse(String? wire) => switch (wire) {
    null => null,
    'RECONCILED' => reconciled,
    'FROM_BANK' => fromBank,
    'TRANSFER' => transfer,
    _ => edited,
  };
}

/// A paycheck already marked received whose receipt recorded its own deposit, which this row may
/// replace: "Use this bank deposit instead" (0.10.2). Only from a server that sends `received`.
final class ReceivedPaycheck {
  const ReceivedPaycheck({
    required this.incomeSourceId,
    required this.incomeSourceName,
    required this.payDate,
    required this.receivedAmount,
    required this.depositDate,
    required this.replaceable,
    this.depositAccountName,
    this.notReplaceable,
  });

  factory ReceivedPaycheck.fromJson(JsonMap json, String currency) {
    final refusal = NotReplaceable.parse(json.stringOrNull('notReplaceable'));
    return ReceivedPaycheck(
      incomeSourceId: json.string('incomeSourceId'),
      incomeSourceName: json.string('incomeSourceName'),
      payDate: CalendarDate.parse(json.string('payDate')),
      receivedAmount: Money.fromWire(json.string('receivedAmount'), currency),
      depositDate: CalendarDate.parse(json.string('depositDate')),
      depositAccountName: json.stringOrNull('depositAccountName'),
      // Never offered unless the server says it may, and never when it gives a reason not to.
      replaceable: json.booleanOr('replaceable', fallback: false) && refusal == null,
      notReplaceable: refusal,
    );
  }

  final String incomeSourceId;
  final String incomeSourceName;
  final CalendarDate payDate;
  final Money receivedAmount;
  final CalendarDate depositDate;
  final String? depositAccountName;
  final bool replaceable;
  final NotReplaceable? notReplaceable;

  String get key => 'replace|$incomeSourceId|${payDate.iso}';
}

/// What a transaction could be linked to.
final class PlanCandidates {
  const PlanCandidates({
    required this.kind,
    required this.bills,
    required this.income,
    required this.truncated,
    this.reason,
    this.received = const [],
    this.wider = false,
  });

  factory PlanCandidates.fromJson(JsonMap json) {
    final currency = json.stringOrNull('currency') ?? '';
    return PlanCandidates(
      kind: PlanLinkKind.parse(json.stringOrNull('kind')),
      reason: json.stringOrNull('reason'),
      bills: json['bills'] == null
          ? const []
          : [for (final one in json.objects('bills')) BillCandidate.fromJson(one, currency)],
      income: json['income'] == null
          ? const []
          : [for (final one in json.objects('income')) IncomeCandidate.fromJson(one, currency)],
      truncated: json.booleanOr('truncated', fallback: false),
      // 0.10.2; an older server sends neither.
      received: json['received'] == null
          ? const []
          : [for (final one in json.objects('received')) ReceivedPaycheck.fromJson(one, currency)],
      wider: json.booleanOr('wider', fallback: false),
    );
  }

  final PlanLinkKind kind;

  /// `TRANSFER`, `FOREIGN_CURRENCY` or `ALREADY_PLANNED`, set only with [PlanLinkKind.none].
  final String? reason;
  final List<BillCandidate> bills;
  final List<IncomeCandidate> income;
  final bool truncated;

  /// Paychecks already received whose recorded deposit this row may replace (0.10.2).
  final List<ReceivedPaycheck> received;

  /// This is the wider list asked for with `wider=true` (0.10.2).
  final bool wider;

  /// The same answer, marked as the wider one: a server a release behind ignores the ask.
  PlanCandidates asWider() => PlanCandidates(
    kind: kind,
    bills: bills,
    income: income,
    truncated: truncated,
    reason: reason,
    received: received,
    wider: true,
  );

  /// Whether there is a question worth asking. `NONE`, or nothing to choose from, is silence.
  bool get hasQuestion =>
      (kind == PlanLinkKind.bill && bills.isNotEmpty) ||
      (kind == PlanLinkKind.income && (income.isNotEmpty || received.isNotEmpty));

  /// The server's `suggested` candidate and why, else null: the choice to open on. Never ranked
  /// or guessed here.
  ({String key, SuggestedBy? by})? get suggestion {
    for (final bill in bills) {
      if (bill.suggested) return (key: bill.key, by: bill.suggestedBy);
    }
    for (final paycheck in income) {
      if (paycheck.suggested) return (key: paycheck.key, by: paycheck.suggestedBy);
    }
    return null;
  }

  /// Each bill on the date it is offered on first (0.8.2): the server lists the dates nearest the
  /// transaction first, so a bill's first candidate is the open date nearest the payment (the
  /// earlier of two as near, so an overdue date before it wins over one two weeks ahead). The
  /// AutoFin loan's $852.40 on Dec 25 was linked to Jan 7 from a list that offered Dec 24, Jan 7 and
  /// Jan 21 as equals.
  List<BillCandidate> get nearestBills {
    final seen = <String>{};
    return [
      for (final bill in bills)
        if (seen.add(bill.billId)) bill,
    ];
  }

  /// Every bill date [nearestBills] leaves out, in the server's order: behind "Another date".
  List<BillCandidate> get otherBills {
    final first = nearestBills.toSet();
    return [
      for (final bill in bills)
        if (!first.contains(bill)) bill,
    ];
  }

  /// Whether [key] is one of the listed candidates.
  bool offers(String? key) =>
      bills.any((bill) => bill.key == key) ||
      income.any((paycheck) => paycheck.key == key) ||
      received.any((paycheck) => paycheck.replaceable && paycheck.key == key);

  /// The open paycheck behind a chosen key, if it is one.
  IncomeCandidate? incomeFor(String? key) {
    for (final paycheck in income) {
      if (paycheck.key == key) return paycheck;
    }
    return null;
  }

  /// The received paycheck behind a chosen key, if it may be replaced.
  ReceivedPaycheck? replaceFor(String? key) {
    for (final paycheck in received) {
      if (paycheck.replaceable && paycheck.key == key) return paycheck;
    }
    return null;
  }

  BillCandidate? billFor(String? key) {
    for (final bill in bills) {
      if (bill.key == key) return bill;
    }
    return null;
  }

  /// The request for a chosen key, built from what the server listed and never from the key text.
  Map<String, Object> attachBody(
    String? key, {
    bool rememberRule = false,
    bool recordDebt = false,
  }) {
    final bill = billFor(key);
    if (bill != null) {
      return {
        'billId': bill.billId,
        'dueDate': bill.dueDate.iso,
        if (rememberRule) 'rememberRule': true,
        // Said either way when the box is offered (0.8.2): absent now means "pay the loan down
        // when that is certain", so an unticked box sends false rather than nothing.
        if (bill.debtPrompt) 'recordDebtPayment': recordDebt,
        // Ticked past the "already logged" note: the person says it is another payment (0.8.2).
        if (bill.debtPrompt && recordDebt && knownOnTheLoan(bill.existingPayment) != null)
          'secondDebtPayment': true,
      };
    }
    for (final paycheck in income) {
      if (paycheck.key == key) {
        return {'incomeSourceId': paycheck.incomeSourceId, 'payDate': paycheck.payDate.iso};
      }
    }
    // Only one the server says may be replaced: a refused one is shown, never sent.
    final replacing = replaceFor(key);
    if (replacing != null) {
      return {
        'incomeSourceId': replacing.incomeSourceId,
        'payDate': replacing.payDate.iso,
        'replaceRecordedDeposit': true,
      };
    }
    return const {};
  }
}

/// One unowned transaction near a bill's due date (money out) or a paycheck's pay date (money in),
/// for the bill's or the paycheck's own picker.
final class TransactionCandidate {
  const TransactionCandidate({
    required this.id,
    required this.accountId,
    required this.accountName,
    required this.date,
    required this.amount,
    this.payeeName,
    this.suggestedBy,
    this.existingPayment,
  });

  factory TransactionCandidate.fromJson(JsonMap json) => TransactionCandidate(
    id: json.string('id'),
    accountId: json.string('accountId'),
    accountName: json.string('accountName'),
    date: CalendarDate.parse(json.string('date')),
    amount: Money.fromWire(json.string('amount'), json.string('currency')),
    payeeName: json.stringOrNull('payeeName'),
    // Absent from a server a release behind: nothing is suggested.
    suggestedBy: SuggestedBy.parse(json.stringOrNull('suggestedBy')),
    // 0.8.2; absent from an older server, and when the loan has nothing for this row.
    existingPayment: ExistingPayment.fromJson(json, json.string('currency')),
  );

  final String id;
  final String accountId;
  final String accountName;
  final CalendarDate date;
  final Money amount;
  final String? payeeName;

  /// Set on at most one row: the one Mark paid or Received offers to use (#115).
  final SuggestedBy? suggestedBy;

  /// With a debt prompt (0.8.2): the payment already on the loan that answers this row's real
  /// payment, so linking it records none.
  final ExistingPayment? existingPayment;

  String get title => payeeName ?? accountName;
}

/// `GET .../transaction-candidates` (a bill) or `.../deposit-candidates` (a paycheck): the same
/// shape, nearest first.
final class RecordedCandidates {
  const RecordedCandidates({
    required this.transactions,
    required this.truncated,
    this.debtPrompt,
    this.existingPayment,
  });

  factory RecordedCandidates.fromJson(JsonMap json) => RecordedCandidates(
    transactions: json['transactions'] == null
        ? const []
        : [for (final one in json.objects('transactions')) TransactionCandidate.fromJson(one)],
    truncated: json.booleanOr('truncated', fallback: false),
    debtPrompt: json['debtPrompt'] == null ? null : json.booleanOr('debtPrompt', fallback: false),
    existingPayment: ExistingPayment.fromJson(json, json.stringOrNull('currency') ?? ''),
  );

  /// Whether to ask about the bill's debt; null from a server that does not say.
  final bool? debtPrompt;
  final ExistingPayment? existingPayment;

  final List<TransactionCandidate> transactions;
  final bool truncated;

  /// The row the server suggests using, never picked here by amount or date.
  TransactionCandidate? get suggested =>
      transactions.where((row) => row.suggestedBy != null).firstOrNull;
}

/// What an attach, or the occurrence `PUT` (0.8.2), answered: whether a debt payment was written,
/// and why not when one was asked for or certain. A server that says nothing is read as nothing.
final class PlanLinked {
  const PlanLinked({
    required this.debtPaymentRecorded,
    this.alreadyLogged = false,
    this.asked = false,
    this.response,
  });

  factory PlanLinked.fromJson(JsonMap? json) => PlanLinked(
    debtPaymentRecorded: json?.booleanOr('debtPaymentRecorded', fallback: false) ?? false,
    // Absent from an older server (0.8.2): read as false.
    alreadyLogged: json?.stringOrNull('debtPaymentSkipped') == 'ALREADY_LOGGED',
    asked: json?.stringOrNull('debtPaymentSkipped') == 'ASKED',
    response: json,
  );

  final bool debtPaymentRecorded;

  /// A payment on the loan already answers this real payment, so none was logged.
  final bool alreadyLogged;

  /// A payment on the loan may be this one: none was logged, and Needs you asks (0.8.3).
  final bool asked;

  /// The server's whole answer: for the occurrence `PUT`, the occurrence as it now stands, which an
  /// Undo compares with before it forgets anything (`BillsWriter.forgetIfUnchanged`).
  final JsonMap? response;
}

/// One row already recorded that looks like the one about to be saved (#115, "Already recorded?").
final class LikelyDuplicate {
  const LikelyDuplicate({
    required this.id,
    required this.accountName,
    required this.date,
    required this.amount,
    this.payeeName,
  });

  factory LikelyDuplicate.fromJson(JsonMap json) => LikelyDuplicate(
    id: json.string('id'),
    accountName: json.string('accountName'),
    date: CalendarDate.parse(json.string('date')),
    amount: Money.fromWire(json.string('amount'), json.string('currency')),
    payeeName: json.stringOrNull('payeeName'),
  );

  final String id;
  final String accountName;
  final CalendarDate date;
  final Money amount;
  final String? payeeName;
}

/// `GET /api/transactions/duplicates`: what the server found within three days either side.
final class DuplicateCheck {
  const DuplicateCheck({required this.duplicates, required this.truncated});

  factory DuplicateCheck.fromJson(JsonMap json) => DuplicateCheck(
    duplicates: json['duplicates'] == null
        ? const []
        : [for (final one in json.objects('duplicates')) LikelyDuplicate.fromJson(one)],
    truncated: json.booleanOr('truncated', fallback: false),
  );

  static const none = DuplicateCheck(duplicates: [], truncated: false);

  final List<LikelyDuplicate> duplicates;
  final bool truncated;
}
