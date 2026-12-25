import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/plan_view.dart';
import 'package:budget_owl/features/debt/domain/requests.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/said.dart';

/// The debt detail page's view logic (debt-plan.md, `/debt-plan/{id}`), as plain functions.

/// One cell of the solver panel, and **which of three kinds of figure** it is: entered (no tag),
/// `SOLVED`, or *from your plan*. A cell with no figure has no source and no tag — there is nothing
/// to have been worked out.
final class TermCell {
  const TermCell({required this.labelKey, required this.value, this.source, this.missingKey});

  final String labelKey;
  final String value;
  final TermSource? source;
  final String? missingKey;
}

/// The seven cells, in the web's order (the payoff month is in the header and Overview). The count
/// above them is derived from these.
List<TermCell> termsOf(Debt debt, Formats f) {
  String money(String? wire) => wire == null ? '' : f.money(wire, debt.currency);
  String noHorizon() =>
      debt.projectionReason == 'never-clears' ? 'debt.term.neverClears' : 'debt.term.noValue';
  return [
    TermCell(
      labelKey: 'debt.term.originalBalance',
      value: money(debt.originalBalance),
      source: debt.originalBalance == null ? null : TermSource.entered,
      missingKey: debt.originalBalance == null ? 'debt.term.noOriginal' : null,
    ),
    // Never solved, ever: the one number a household can read off a statement.
    TermCell(labelKey: 'debt.term.balance', value: money(debt.balance), source: TermSource.entered),
    TermCell(
      labelKey: 'debt.term.apr',
      value: debt.apr == null ? '' : '${f.rate(debt.apr)}%',
      source: debt.apr == null ? null : debt.aprSource,
      missingKey: debt.apr == null ? 'debt.rate.unavailable' : null,
    ),
    // Always entered: the floor the plan allocates, never part of this debt's own projection.
    TermCell(
      labelKey: 'debt.term.minimum',
      value: money(debt.minimumPayment),
      source: TermSource.entered,
    ),
    TermCell(
      labelKey: 'debt.term.payment',
      value: money(debt.payment),
      source: debt.payment == null ? null : debt.paymentSource,
      missingKey: debt.payment == null ? 'debt.term.noPayment' : null,
    ),
    TermCell(
      labelKey: 'debt.term.monthsLeft',
      value: debt.monthsLeft == null ? '' : f.count(debt.monthsLeft!),
      source: debt.monthsLeft == null ? null : debt.horizonSource,
      missingKey: debt.monthsLeft == null ? noHorizon() : null,
    ),
    // Always derived: a sum over the projection. Its own words when there is none — "never, at
    // this payment" answers when, and this cell asks how much.
    TermCell(
      labelKey: 'debt.term.totalInterest',
      value: money(debt.totalInterestLeft),
      source: debt.totalInterestLeft == null ? null : TermSource.solved,
      missingKey: debt.totalInterestLeft == null
          ? (debt.projectionReason == 'never-clears'
                ? 'debt.term.noInterestTotal'
                : 'debt.term.noValue')
          : null,
    ),
  ];
}

/// "4 entered · 2 solved.", counted from the cells rather than asserted.
Said termCountOf(List<TermCell> cells, Formats f) => Said('debt.terms.count', {
  'entered': f.count(cells.where((c) => c.source == TermSource.entered).length),
  'solved': f.count(cells.where((c) => c.source == TermSource.solved).length),
});

/// Where the balance came from, named. Stale is read from the flag first.
Said balanceLineOf(Debt debt, Formats f) {
  final anchor = f.money(debt.anchorBalance, debt.currency);
  final date = f.date(debt.anchorDate);
  if (debt.balanceStale) {
    return Said('debt.balance.staleLine', {'amount': anchor, 'date': date});
  }
  if (debt.balanceSource == 'ESTIMATED') {
    return Said('debt.balance.estimatedLine', {
      'months': f.count(debt.estimatedMonths),
      'amount': anchor,
      'date': date,
    });
  }
  if (debt.balanceSource == 'LINKED_STATEMENT') {
    // Kept by a loan at the bank (#165): one line, nothing the household confirmed.
    return Said(balanceSourceKey(debt.balanceSource), {'date': f.date(debt.balanceAsOf)});
  }
  return Said('debt.balance.confirmedLine', {
    'source': f.message(
      Said(balanceSourceKey(debt.balanceSource), {'date': f.date(debt.balanceAsOf)}),
    ),
    'amount': anchor,
    'date': date,
  });
}

/// The short word beside the headline balance. **No two sources read the same.**
String balanceLabelKey(Debt debt) {
  if (debt.balanceStale) return 'debt.balance.staleLabel';
  return debt.balanceSource == 'ESTIMATED' ? 'debt.balance.estimatedLabel' : 'debt.balance.owedNow';
}

/// "Paying $260.00 extra is buying you 5 months: gone by December 2027 instead of May 2028."
///
/// **Months only**: the designs also name a money saving, which would be a subtraction of two
/// interest totals on the phone. Both ends are read off the series the same way, and for the line
/// being paid that reproduces `payoffMonth` — which is what makes it a reading, not a guess.
Said? buyingOf(DebtDetail detail, Formats f) {
  final debt = detail.debt;
  if (detail.atMinimumIsTheSameLine) return null;
  final extra = debt.planExtra;
  final paceEnd = debt.payoffMonth ?? clearedMonth(detail.pace);
  final minimumEnd = clearedMonth(detail.atMinimum);
  final sooner = monthsBetween(paceEnd, minimumEnd);
  if (extra == null || sooner == null || sooner <= 0) return null;
  if ((signOf(extra) ?? 0) <= 0) return null;
  return Said('debt.chart.buying', {
    'extra': f.money(extra, debt.currency),
    'months': f.count(sooner),
    'soon': f.month(paceEnd),
    'late': f.month(minimumEnd),
  });
}

/// "6 you logged · 1 from a statement", counted from the rows on screen.
Said historyCountOf(List<DebtPayment> payments, Formats f) => Said('debt.history.counts', {
  'logged': f.count(payments.where((p) => p.provenance == 'USER_LOGGED').length),
  'corrections': f.count(payments.where((p) => p.provenance == 'STATEMENT_CORRECTION').length),
});

/// The header's summary: *"$6,180.00 owed · Gone by May 2052"*, or what stands in for the month
/// when the debt never clears, or just the balance owed. The debt's own date, not the plan's.
Said summaryOf(Debt debt, Formats f) {
  final amount = f.money(debt.balance, debt.currency);
  final own = debt.payoffMonth;
  if (own != null) return Said('debt.detail.summary', {'amount': amount, 'month': f.month(own)});
  return debt.projectionReason == 'never-clears'
      ? Said('debt.detail.summaryNever', {
          'amount': amount,
          'reason': f.message(const Said('debt.term.neverClears')),
        })
      : Said('debt.detail.summaryOwed', {'amount': amount});
}

/// *"Gone by May 2052 on its own payment · April 2035 in your plan (roll-over from Dec 2030)"*.
/// Null when the debt is not in the plan or both dates are the same month.
Said? bothDatesOf(Debt debt, Formats f) {
  final plan = debt.planPayoffMonth;
  final own = debt.payoffMonth;
  if (plan == null || own == null || plan == own) return null;
  final params = {'own': f.month(own), 'plan': f.month(plan)};
  final rollOver = debt.rollOver;
  return rollOver == null
      ? Said('debt.bothDates', params)
      : Said('debt.bothDatesRollOver', {...params, 'from': f.month(rollOver.fromMonth)});
}

/// What one payment of the linked bill is made of, worded (ADR-0047). The server's figures.
/// Empty while the question is still open: until it is answered, only the minimum counts.
List<Said> splitOf(Debt debt, Formats f) {
  final bill = debt.billPayment;
  if (bill == null || bill.needsConfirming) return const [];
  String money(String wire) => f.money(wire, debt.currency);
  final named = [
    for (final (key, amount) in [
      ('debt.split.escrow', bill.escrow),
      ('debt.split.insurance', bill.insurance),
      ('debt.split.fees', bill.fees),
    ])
      if ((signOf(amount) ?? 0) != 0) f.message(Said(key, {'amount': money(amount)})),
  ];
  return [
    if (bill.partsExceedBill)
      Said('debt.split.exceeds', {'bill': money(bill.billAmount)})
    else
      Said('debt.split.line', {
        'bill': money(bill.billAmount),
        'toward': money(bill.towardTheLoan),
        'extra': money(bill.extraPerPayment),
      }),
    if (!bill.partsExceedBill && bill.schedule == 'MONTHLY')
      Said('debt.split.extraLine', {
        'fromBill': money(bill.extraPerPayment),
        'own': money(debt.extraPerMonth ?? '0'),
      }),
    if (named.isNotEmpty) Said('debt.split.parts', {'parts': named.join(', ')}),
    Said('debt.split.cadence.${bill.schedule}'),
  ];
}

/// What the linked bill already pays above the minimum, once its split is confirmed: the debt
/// form shows it read-only and says the editable extra is for money paid outside the bill. Only
/// for a monthly bill, whose extra is a monthly figure; null when there is none above zero.
({String bill, String extra})? billExtraOf(Debt debt, Formats f) {
  final bill = debt.billPayment;
  if (bill == null ||
      bill.needsConfirming ||
      bill.partsExceedBill ||
      bill.schedule != 'MONTHLY' ||
      (signOf(bill.extraPerPayment) ?? 0) <= 0) {
    return null;
  }
  return (
    bill: f.money(bill.billAmount, debt.currency),
    extra: f.money(bill.extraPerPayment, debt.currency),
  );
}

/// *"Your $2,100.00 bill is $753.32 more than the $1,346.68 minimum. What is the rest?"*
Said? splitQuestionOf(Debt debt, Formats f) {
  final bill = debt.billPayment;
  if (bill == null || !bill.needsConfirming) return null;
  return Said('debt.split.ask', {
    'bill': f.money(bill.billAmount, debt.currency),
    'unexplained': f.money(bill.unexplained, debt.currency),
    'minimum': f.money(bill.minimumPerPayment, debt.currency),
  });
}

/// The minimum against the formula for the original terms. It never replaces the minimum.
Said? originationOf(Debt debt, Formats f) {
  final check = debt.originationCheck;
  if (check == null) return null;
  return Said(check.agrees ? 'debt.origination.agrees' : 'debt.origination.differs', {
    'original': f.money(check.originalBalance, debt.currency),
    'term': f.count(check.termMonths),
    'rate': trimAmount(check.apr),
    'formula': f.money(check.formulaPayment, debt.currency),
    'minimum': f.money(check.minimumPayment, debt.currency),
  });
}

/// The schedule's note and total, or why there is none.
List<Said> scheduleNotesOf(DebtSchedule schedule, Formats f) => [
  if (schedule.years.isEmpty)
    Said('debt.schedule.none', {'reason': f.message(Said(projectionReasonKey(schedule.reason)))})
  else
    Said(schedule.source == 'PLAN' ? 'debt.schedule.notePlan' : 'debt.schedule.noteOwn'),
  if (schedule.totalInterest case final String interest)
    if (schedule.payoffMonth != null)
      Said('debt.schedule.total', {
        'interest': f.money(interest, schedule.currency),
        'month': f.month(schedule.payoffMonth),
      }),
];

/// One year's line: *"2026: paid $1,780.00, of which $433.81 interest — $4,833.81 owed at the
/// end"*.
Said scheduleYearOf(ScheduleYear year, String currency, Formats f) => Said('debt.schedule.year', {
  'year': '${year.year}',
  'paid': f.money(year.paid, currency),
  'interest': f.money(year.interest, currency),
  'closing': f.money(year.closingBalance, currency),
});
