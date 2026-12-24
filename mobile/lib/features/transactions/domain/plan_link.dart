import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';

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
final class ExistingPayment {
  const ExistingPayment({required this.amount, required this.date});

  static ExistingPayment? fromJson(JsonMap json, String currency) {
    final logged = json.objectOrNull('existingPayment');
    return logged == null
        ? null
        : ExistingPayment(
            amount: Money.fromWire(logged.string('amount'), currency),
            date: CalendarDate.parse(logged.string('date')),
          );
  }

  final Money amount;
  final CalendarDate date;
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
  });

  factory IncomeCandidate.fromJson(JsonMap json, String currency) => IncomeCandidate(
    incomeSourceId: json.string('incomeSourceId'),
    incomeSourceName: json.string('incomeSourceName'),
    payDate: CalendarDate.parse(json.string('payDate')),
    plannedAmount: Money.fromWire(json.string('plannedAmount'), currency),
    amountMatches: json.booleanOr('amountMatches', fallback: true),
    suggested: json.booleanOr('suggested', fallback: false),
    suggestedBy: SuggestedBy.parse(json.stringOrNull('suggestedBy')),
    receivedWithoutDeposit: json.booleanOr('receivedWithoutDeposit', fallback: false),
  );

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

  String get key => 'income|$incomeSourceId|${payDate.iso}';
}

/// What a transaction could be linked to.
final class PlanCandidates {
  const PlanCandidates({
    required this.kind,
    required this.bills,
    required this.income,
    required this.truncated,
    this.reason,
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
    );
  }

  final PlanLinkKind kind;

  /// `TRANSFER`, `FOREIGN_CURRENCY` or `ALREADY_PLANNED`, set only with [PlanLinkKind.none].
  final String? reason;
  final List<BillCandidate> bills;
  final List<IncomeCandidate> income;
  final bool truncated;

  /// Whether there is a question worth asking. `NONE`, or nothing to choose from, is silence.
  bool get hasQuestion =>
      (kind == PlanLinkKind.bill && bills.isNotEmpty) ||
      (kind == PlanLinkKind.income && income.isNotEmpty);

  /// The choice to open on: the server's `suggested` one, else nothing. Never ranked or guessed here.
  String? get suggestedKey {
    for (final bill in bills) {
      if (bill.suggested) return bill.key;
    }
    for (final paycheck in income) {
      if (paycheck.suggested) return paycheck.key;
    }
    return null;
  }

  /// The server's one suggestion, for the single line under the form's field. Never ranked here.
  PlanSuggestion? get suggestion {
    for (final bill in bills) {
      if (bill.suggested) {
        return PlanSuggestion(
          key: bill.key,
          name: bill.billName,
          date: bill.dueDate,
          income: false,
        );
      }
    }
    for (final paycheck in income) {
      if (paycheck.suggested) {
        return PlanSuggestion(
          key: paycheck.key,
          name: paycheck.incomeSourceName,
          date: paycheck.payDate,
          income: true,
        );
      }
    }
    return null;
  }

  /// The listed candidate's name and date for a chosen key, for the collapsed field's summary.
  PlanSuggestion? describe(String? key) {
    for (final bill in bills) {
      if (bill.key == key) {
        return PlanSuggestion(key: key!, name: bill.billName, date: bill.dueDate, income: false);
      }
    }
    for (final paycheck in income) {
      if (paycheck.key == key) {
        return PlanSuggestion(
          key: key!,
          name: paycheck.incomeSourceName,
          date: paycheck.payDate,
          income: true,
        );
      }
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
        if (recordDebt && bill.debtPrompt) 'recordDebtPayment': true,
      };
    }
    for (final paycheck in income) {
      if (paycheck.key == key) {
        return {'incomeSourceId': paycheck.incomeSourceId, 'payDate': paycheck.payDate.iso};
      }
    }
    return const {};
  }
}

/// What the one-line "Looks like Electric, due Dec 12" says.
final class PlanSuggestion {
  const PlanSuggestion({
    required this.key,
    required this.name,
    required this.date,
    required this.income,
  });

  final String key;
  final String name;
  final CalendarDate date;
  final bool income;
}

/// One unowned money-out transaction near a bill's due date, for the bill's own picker.
final class TransactionCandidate {
  const TransactionCandidate({
    required this.id,
    required this.accountId,
    required this.accountName,
    required this.date,
    required this.amount,
    this.payeeName,
  });

  factory TransactionCandidate.fromJson(JsonMap json) => TransactionCandidate(
    id: json.string('id'),
    accountId: json.string('accountId'),
    accountName: json.string('accountName'),
    date: CalendarDate.parse(json.string('date')),
    amount: Money.fromWire(json.string('amount'), json.string('currency')),
    payeeName: json.stringOrNull('payeeName'),
  );

  final String id;
  final String accountId;
  final String accountName;
  final CalendarDate date;
  final Money amount;
  final String? payeeName;

  String get title => payeeName ?? accountName;
}

final class BillTransactionCandidates {
  const BillTransactionCandidates({
    required this.transactions,
    required this.truncated,
    this.debtPrompt,
    this.existingPayment,
  });

  factory BillTransactionCandidates.fromJson(JsonMap json) => BillTransactionCandidates(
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
}

/// What an attach answered. Only whether a debt payment was written matters to the screen.
final class PlanLinked {
  const PlanLinked({required this.debtPaymentRecorded});

  factory PlanLinked.fromJson(JsonMap? json) => PlanLinked(
    debtPaymentRecorded: json?.booleanOr('debtPaymentRecorded', fallback: false) ?? false,
  );

  final bool debtPaymentRecorded;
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
