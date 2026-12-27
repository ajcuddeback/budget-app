import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/planned_extra.dart';
import 'package:budget_owl/features/debt/domain/requests.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/said.dart';

/// Which sentence each figure on the debt screens gets — the web pages' view logic, as plain
/// functions so every wording rule has a unit test.
///
/// Four backend facts get their own words rather than an ordinary rendering: a **negative extra**
/// (*"all that is left to clear it"*), a rate that is **not derivable** (*"Rate not available"*,
/// never 0%), a **stale** balance (asks for a statement), and **`never-clears`** (a reason, never a
/// blank). Nothing here computes a figure: the server's strings are formatted and placed.

/// How a figure is put into a sentence: the screen passes its locale's formatters in.
final class Formats {
  const Formats({
    required this.money,
    required this.month,
    required this.rate,
    required this.date,
    required this.count,
    required this.message,
  });

  final String Function(String wire, String currency) money;
  final String Function(String? wire) month;
  final String Function(String? wire) rate;
  final String Function(CalendarDate date) date;
  final String Function(int count) count;

  /// A message by its web key, for a sentence that nests another (a reason inside a headline).
  final String Function(Said said) message;
}

/// "{type} · {servicer}", or the type alone.
Said namingOf(Debt debt, Formats f) => debt.servicer == null || debt.servicer!.isEmpty
    ? Said(debtTypeKey(debt.type))
    : Said('debt.naming', {
        'type': f.message(Said(debtTypeKey(debt.type))),
        'servicer': debt.servicer!,
      });

/// A rate that was neither entered nor derived says so. **Never 0%.**
Said rateOf(String? apr, {required bool derivable, required Formats f}) {
  if (apr != null) return Said('debt.rate.value', {'rate': f.rate(apr)});
  return Said(derivable ? 'debt.rate.notEntered' : 'debt.rate.unavailable');
}

/// When a debt clears, or why it does not — a fact about the terms, not an error.
Said clearsOf(String? payoffMonth, String? reason, Formats f) {
  if (payoffMonth != null) return Said('debt.clears.on', {'month': f.month(payoffMonth)});
  return switch (reason) {
    'never-clears' => const Said('debt.clears.never'),
    _ => const Said('debt.clears.unknown'),
  };
}

/// What a rung is paying, in the allocation rule's own words. A negative extra is a debt that owes
/// less than its minimum: `minimum + extra` is still exactly what is allocated, so that figure is
/// said, and "extra −$65" never is.
Said payingOf(Rung rung, String currency, Formats f) {
  final sign = signOf(rung.extra);
  if (sign != null && sign < 0) {
    return Said('debt.paying.clearsIt', {'amount': f.money(rung.monthlyAmount, currency)});
  }
  if (sign == 0) {
    return Said(rung.rung == 1 ? 'debt.paying.minimumOnly' : 'debt.paying.minimumUntil', {
      'amount': f.money(rung.minimum, currency),
    });
  }
  return Said('debt.paying.minimumPlusExtra', {
    'minimum': f.money(rung.minimum, currency),
    'extra': f.money(rung.extra, currency),
  });
}

/// "$4,470.00 paid off · 42% of $10,650.00" — **absent** without an original balance.
Said? progressOf(Debt debt, Formats f) {
  if (debt.progressPercent == null || debt.paidOffSoFar == null || debt.originalBalance == null) {
    return null;
  }
  return Said('debt.progress', {
    'paid': f.money(debt.paidOffSoFar!, debt.currency),
    'percent': f.rate(debt.progressPercent),
    'original': f.money(debt.originalBalance!, debt.currency),
  });
}

/// "42% paid", for a rung: **absent** without an original balance.
Said? progressShortOf(Debt debt, Formats f) {
  if (debt.progressPercent == null || debt.originalBalance == null) return null;
  return Said('debt.progressShort', {'percent': f.rate(debt.progressPercent)});
}

/// The rung's bar: the server's percentage as a fraction of the bar, for drawing only. Clamped;
/// the percentage beside it is the server's figure either way.
double? progressFraction(Debt debt) {
  if (debt.progressPercent == null || debt.originalBalance == null) return null;
  final fraction = amountFraction(debt.progressPercent!, '100');
  if (fraction == null) return null;
  return fraction < 0 ? 0 : (fraction > 1 ? 1 : fraction);
}

/// What kind of figure the balance is. **No two sources read the same**; a stale estimate is read
/// from the flag first, because past the cap the source comes back `CONFIRMED`.
Said balanceNoteOf(Debt debt, Formats f) {
  if (debt.balanceStale) {
    return Said('debt.balance.stale', {'date': f.date(debt.anchorDate)});
  }
  if (debt.balanceSource == 'ESTIMATED') {
    return Said('debt.balance.estimated', {'months': f.count(debt.estimatedMonths)});
  }
  return Said(balanceSourceKey(debt.balanceSource), {'date': f.date(debt.balanceAsOf)});
}

/// "$26,480.00 to clear · debt-free April 2029 on this plan", or why there is no date.
Said headlineOf(CurrencyGroup group, Formats f) {
  final owed = f.money(group.owed, group.currency);
  final month = group.selected.debtFreeMonth;
  if (month == null) {
    return Said('debt.headline.noDate', {
      'owed': owed,
      'reason': f.message(Said(projectionReasonKey(group.selected.reason))),
    });
  }
  return Said('debt.headline', {'owed': owed, 'month': f.month(month)});
}

/// "$905.00 a month committed · $260.00 of it strategic".
Said headerOf(Plan plan, CurrencyGroup group, Formats f) => Said('debt.header', {
  'committed': f.money(plan.monthlyAmount, plan.currency),
  'strategic': f.money(group.surplus, group.currency),
});

/// "Extra $100.00 · plus $185.00 freed from Visa" — what the strategic part is made of, once a
/// payoff has left a minimum in the plan. Null until one has.
Said? freedLineOf(Plan plan, Formats f) {
  if (plan.freedFrom.isEmpty) return null;
  final params = {
    'extra': f.money(plan.extraAmount, plan.currency),
    'freed': f.money(plan.freedAmount, plan.currency),
  };
  return plan.freedFrom.length == 1
      ? Said('debt.freed.one', {...params, 'name': plan.freedFrom.first.name})
      : Said('debt.freed.many', {...params, 'count': f.count(plan.freedFrom.length)});
}

/// One comparison card's figures.
final class StrategyCard {
  const StrategyCard({
    required this.strategy,
    required this.rationaleKey,
    required this.selected,
    required this.debtFree,
    this.firstWin,
    this.totalInterest,
  });

  final Strategy strategy;
  final String rationaleKey;
  final bool selected;
  final Said debtFree;
  final Said? firstWin;
  final String? totalInterest;
}

/// The two cards — **always avalanche and snowball**, whichever is selected.
List<StrategyCard> cardsOf(Plan plan, CurrencyGroup group, Formats f) => [
  for (final (strategy, projection) in [
    (Strategy.avalanche, group.avalanche),
    (Strategy.snowball, group.snowball),
  ])
    StrategyCard(
      strategy: strategy,
      rationaleKey: 'debt.rationale.${strategy.wire}',
      selected: plan.strategy == strategy.wire,
      debtFree: projection.debtFreeMonth == null
          ? Said('debt.card.noDate', {
              'reason': f.message(Said(projectionReasonKey(projection.reason))),
            })
          : Said('debt.card.debtFree', {'month': f.month(projection.debtFreeMonth)}),
      firstWin: projection.firstWinMonth == null
          ? null
          : Said('debt.card.firstWin', {'month': f.month(projection.firstWinMonth)}),
      totalInterest: projection.totalInterest,
    ),
];

/// What the household's **own** order costs — the two cards never say it. Omitted under the named
/// strategies, where the matching card already does.
Said? selectedSaid(Plan plan, CurrencyGroup group, Formats f) {
  if (plan.strategy != Strategy.custom.wire) return null;
  final month = group.selected.debtFreeMonth;
  final interest = group.selected.totalInterest;
  if (month == null || interest == null) {
    return Said('debt.yourOrder.noDate', {
      'reason': f.message(Said(projectionReasonKey(group.selected.reason))),
    });
  }
  return Said('debt.yourOrder', {
    'month': f.month(month),
    'amount': f.money(interest, group.currency),
  });
}

/// "Avalanche costs less in interest. Snowball clears your first debt 3 months sooner. Either is a
/// good answer." It states which is cheaper and invents **no difference figure**: comparing two
/// totals is exact, subtracting them would be arithmetic on money.
Said? comparisonOf(CurrencyGroup group, Formats f) {
  final avalanche = group.avalanche;
  final snowball = group.snowball;
  if (avalanche.totalInterest == null || snowball.totalInterest == null) return null;
  final cheaper = compareWire(avalanche.totalInterest!, snowball.totalInterest!);
  if (cheaper == null) return null;
  final sooner = monthsBetween(snowball.firstWinMonth, avalanche.firstWinMonth);
  if (cheaper == 0 && (sooner == null || sooner == 0)) return const Said('debt.comparison.same');
  final params = {
    'cheaper': f.message(Said((cheaper <= 0 ? Strategy.avalanche : Strategy.snowball).messageKey)),
    'sooner': f.message(Said(Strategy.snowball.messageKey)),
    'months': f.count(sooner == null ? 0 : sooner.abs()),
  };
  if (sooner == null || sooner <= 0) return Said('debt.comparison.cheaperOnly', params);
  return Said('debt.comparison.both', params);
}

/// The what-if's step, a round figure in the household's own money, never read back.
const String whatIfStep = '50';

/// "Adding $50.00 a month would make you debt-free February 2029 — 2 months sooner." Every figure
/// is the server's: the date from a projection that stored nothing.
Said? whatIfSaid(Plan plan, Plan? alternative, Formats f) {
  if (alternative == null) return null;
  final now = plan.planGroup?.selected.debtFreeMonth;
  final then = alternative.planGroup?.selected.debtFreeMonth;
  final sooner = monthsBetween(then, now);
  if (then == null || sooner == null) return null;
  final params = {
    'step': f.money(whatIfStep, plan.currency),
    'month': f.month(then),
    'months': f.count(sooner),
  };
  // Past a point the ladder is bounded by the smallest debt's own arithmetic, and "0 months sooner"
  // claimed as a win would be a sales pitch.
  if (sooner <= 0) return Said('debt.whatIf.noChange', params);
  return Said(sooner == 1 ? 'debt.whatIf.oneMonth' : 'debt.whatIf.months', params);
}

/// The extra the what-if asks about, or null when the page asks nothing: no debt, or a figure that
/// is not an amount.
String? whatIfAmount(Plan plan) {
  // A server that predates the extra would answer with the plan itself.
  if (plan.planGroup == null || plan.debtCount == 0 || !plan.knowsExtra) return null;
  return addForQuery(plan.extraAmount, whatIfStep);
}

/// "18 months sooner and $2,769.40 less interest than minimums alone." Both figures are the
/// server's; null when it gave none.
Said? extraSavesOf(CurrencyGroup group, Formats f) {
  final months = group.monthsSavedByExtra;
  final saved = group.interestSavedByExtra;
  if (months == null || saved == null) return null;
  final interest = f.money(saved, group.currency);
  if (months > 1) {
    return Said('debt.extraSaves.months', {'months': f.count(months), 'interest': interest});
  }
  return Said(months == 1 ? 'debt.extraSaves.oneMonth' : 'debt.extraSaves.sameMonth', {
    'interest': interest,
  });
}

/// One debt as the ladder shows it. **The dates come from the rung, not the debt**: a debt's own
/// `payoffMonth` is its projection alone at its minimum — the comparison, which belongs on its own
/// page under a label that says so.
final class LadderRow {
  const LadderRow({
    required this.debt,
    required this.naming,
    required this.rate,
    required this.rateSolved,
    required this.clears,
    required this.paying,
    required this.balanceNote,
    required this.canMoveUp,
    required this.canMoveDown,
    this.progress,
    this.rollOver,
  });

  /// When the plan's money starts rolling onto this rung, or that it takes none.
  final Said? rollOver;

  final Debt debt;
  final Said naming;
  final Said rate;

  /// Only beside a rate there is: "Rate not available — Solved" would be a contradiction.
  final bool rateSolved;
  final Said clears;
  final Said paying;
  final Said? progress;
  final Said balanceNote;
  final bool canMoveUp;
  final bool canMoveDown;
}

/// The ranked debts in [group]'s currency, in rung order, each joined to its rung.
List<LadderRow> ladderOf(CurrencyGroup group, DebtList debts, Formats f) {
  final rungs = {for (final r in group.selected.rungs) r.debtId: r};
  final ranked = debts.debts.where((d) => d.currency == group.currency && d.rung != null).toList()
    ..sort((a, b) => a.rung!.compareTo(b.rung!));
  return [
    for (var i = 0; i < ranked.length; i++)
      rowOf(
        ranked[i],
        rungs[ranked[i].id],
        group.selected.reason,
        f,
        canMoveUp: i > 0,
        canMoveDown: i < ranked.length - 1,
      ),
  ];
}

/// Debts outside every ladder — settled, or at zero. Listed, never silently dropped.
List<LadderRow> unrankedOf(DebtList debts, Formats f) => [
  for (final d in debts.debts)
    if (d.rung == null) rowOf(d, null, null, f),
];

LadderRow rowOf(
  Debt debt,
  Rung? rung,
  String? planReason,
  Formats f, {
  bool canMoveUp = false,
  bool canMoveDown = false,
}) => LadderRow(
  debt: debt,
  naming: namingOf(debt, f),
  rate: rateOf(debt.apr, derivable: debt.aprDerivable, f: f),
  rateSolved: debt.aprSource == TermSource.solved && debt.apr != null,
  clears: rung == null
      ? const Said('debt.clears.unknown')
      : clearsOf(rung.payoffMonth, planReason ?? debt.projectionReason, f),
  paying: rung == null
      ? Said('debt.paying.none', {'amount': f.money(debt.minimumPayment, debt.currency)})
      : payingOf(rung, debt.currency, f),
  progress: progressShortOf(debt, f),
  balanceNote: balanceNoteOf(debt, f),
  canMoveUp: canMoveUp,
  canMoveDown: canMoveDown,
  rollOver: rung == null ? null : rollOverOf(rung, debt.currency, f),
);

/// *"From January 2028, when Visa clears, $787.00 a month goes here: its own $342.00 plus $445.00
/// freed and your extra."* — or that the household rolls nothing onto it. Null for rung 1, which
/// gets the extra from month 1.
Said? rollOverOf(Rung rung, String currency, Formats f) {
  if (rung.noRollOver) return const Said('debt.rollOver.skips');
  final rollOver = rung.rollOver;
  if (rollOver == null) return null;
  return Said('debt.rollOver.once', {
    'after': rollOver.afterName,
    'amount': f.money(rollOver.amount, currency),
  });
}

/// *"From February 2029, $787.00 a month is no longer needed by the plan and stays in What's
/// left."* Null while some debt still takes the money.
Said? returnedOf(CurrencyGroup group, Formats f) {
  final returned = group.selected.returned;
  if (returned == null) return null;
  return Said('debt.returned', {
    'month': f.month(returned.fromMonth),
    'amount': f.money(returned.amount, group.currency),
  });
}

/// Whether to say *"Snowball gives the same date"* under the headline: snowball finishes in the
/// plan's own month, and the plan in force is not snowball itself.
bool snowballSameOf(Plan plan, CurrencyGroup group) {
  final month = group.selected.debtFreeMonth;
  return plan.strategy != Strategy.snowball.wire &&
      month != null &&
      month == group.snowball.debtFreeMonth;
}

/// A running total held at its last figure across the months [longer] runs on: interest paid so
/// far stops growing once the plan clears. Only for cumulative series — a balance that ends has
/// ended.
List<SeriesPoint> heldFlat(List<SeriesPoint> total, List<SeriesPoint> longer) {
  if (total.isEmpty) return total;
  final last = total.last;
  return [
    ...total,
    for (final p in longer)
      if (p.month.compareTo(last.month) > 0) SeriesPoint(p.month, last.balance),
  ];
}

/// One kind of debt, as the plan's *By type* list shows it.
final class GroupRow {
  const GroupRow({required this.name, required this.when, required this.owed, this.saves});

  final Said name;
  final Said when;
  final Said owed;
  final Said? saves;
}

/// The plan's debt types in the server's order, soonest cleared first. Grouping changes no order
/// and no payment: every figure is read off the one ladder by the server.
List<GroupRow> groupsOf(Plan plan, Formats f) => [
  for (final g in plan.groups)
    GroupRow(
      name: Said(debtTypeKey(g.type)),
      when: g.paidOffMonth != null
          ? Said('debt.groups.paidOff', {'month': f.month(g.paidOffMonth)})
          : g.debtFreeMonth != null
          ? Said('debt.groups.debtFree', {'month': f.month(g.debtFreeMonth)})
          : const Said('debt.groups.never'),
      owed: g.debtCount == 1
          ? Said('debt.groups.owedOne', {'owed': f.money(g.owed, g.currency)})
          : Said('debt.groups.owedMany', {
              'owed': f.money(g.owed, g.currency),
              'count': f.count(g.debtCount),
            }),
      saves: switch (g.interestSaved) {
        InterestSaved(reason: 'rate-unknown') => const Said('debt.saved.reason.rate-unknown'),
        InterestSaved(:final String saved, reason: null, excludedNoRate: 0) => Said(
          'debt.saved.groupLine',
          {'saved': f.money(saved, g.currency)},
        ),
        InterestSaved(:final String saved, reason: null, excludedNoRate: 1) => Said(
          'debt.saved.groupLineExcludesOne',
          {'saved': f.money(saved, g.currency)},
        ),
        InterestSaved(:final String saved, reason: null, :final excludedNoRate) => Said(
          'debt.saved.groupLineExcludesMany',
          {'saved': f.money(saved, g.currency), 'count': f.count(excludedNoRate)},
        ),
        _ => null,
      },
    ),
];

/// Why a saving has no figure, worded as the web words it.
String savedReasonKey(String? reason) => switch (reason) {
  'baseline-never-clears' => 'debt.saved.reason.baseline-never-clears',
  'rate-unknown' => 'debt.saved.reason.rate-unknown',
  _ => 'debt.saved.reason.never-clears',
};

/// *"This excludes 1 debt with no rate"*, or nothing where a total leaves none out.
Said? excludedNoRateOf(InterestSaved saved, Formats f) => switch (saved.excludedNoRate) {
  0 => null,
  _ when saved.reason == 'rate-unknown' => null,
  1 => const Said('debt.saved.excludesOne'),
  final count => Said('debt.saved.excludesMany', {'count': f.count(count)}),
};

/// Interest saved against each debt at its own minimum, as the web words it: the baseline, the
/// plan, the subtraction written out, and that it is an estimate. Or why there is nothing to show.
/// A total that leaves out a debt with no rate says so.
List<Said> savedOf(InterestSaved? saved, String currency, Formats f) {
  if (saved == null) return const [];
  final baseline = saved.baselineInterest;
  final plan = saved.planInterest;
  final amount = saved.saved;
  final excluded = excludedNoRateOf(saved, f);
  if (saved.reason != null || baseline == null || plan == null || amount == null) {
    return [Said(savedReasonKey(saved.reason)), ?excluded];
  }
  final months = saved.monthsSooner ?? 0;
  return [
    Said('debt.saved.baseline', {
      'interest': f.money(baseline, currency),
      'month': f.month(saved.baselinePayoffMonth),
    }),
    Said('debt.saved.plan', {
      'interest': f.money(plan, currency),
      'month': f.month(saved.planPayoffMonth),
    }),
    Said(
      months > 1
          ? 'debt.saved.months'
          : months == 1
          ? 'debt.saved.oneMonth'
          : 'debt.saved.sameMonth',
      {
        'baseline': f.money(baseline, currency),
        'plan': f.money(plan, currency),
        'saved': f.money(amount, currency),
        'months': f.count(months),
      },
    ),
    ?excluded,
    const Said('debt.saved.estimate'),
  ];
}

/// A mark at each rung's payoff month — the same month as the rung's *Clears* — labelled with its
/// name, *"Visa · January 2028"*, or with its type group's where it is the last of several of that
/// type to clear. A rung that never clears has no mark.
List<(String month, Said label)> payoffMarkersOf(Plan plan, CurrencyGroup group, Formats f) {
  final types = {
    for (final t in plan.groups)
      if (t.currency == group.currency) t.type: t,
  };
  return [
    for (final rung in group.selected.rungs)
      if (rung.payoffMonth case final String month)
        (
          month,
          Said('debt.chart.payoffMarker', {
            'name': switch (types[rung.type]) {
              final TypeGroup t when t.debtCount > 1 && t.debtFreeMonth == month => f.message(
                Said('debt.groups.named', {'type': f.message(Said(debtTypeKey(t.type)))}),
              ),
              _ => rung.name,
            },
            'month': f.month(month),
          }),
        ),
  ];
}

/// The whole order across every currency, with [currency]'s ladder having [id] moved [by] one
/// place, or null when it has nowhere to go. **The whole order**, because the server clears the
/// position of any debt the list leaves out.
List<String>? movedOrder(Plan plan, DebtList debts, String currency, String id, int by, Formats f) {
  final groups = [for (final g in plan.currencies) (g.currency, ladderOf(g, debts, f))];
  final within = [
    for (final (c, rows) in groups)
      if (c == currency) ...rows.map((r) => r.debt.id),
  ];
  final at = within.indexOf(id);
  final to = at + by;
  if (at == -1 || to < 0 || to >= within.length) return null;
  final moved = [...within];
  moved[at] = within[to];
  moved[to] = within[at];
  return [
    for (final (c, rows) in groups)
      if (c == currency) ...moved else ...rows.map((r) => r.debt.id),
  ];
}

/// Every ranked debt in the order on screen — what *Your own order* starts from, so choosing it
/// changes nothing until something is moved.
List<String> rankedOrder(Plan plan, DebtList debts, Formats f) => [
  for (final g in plan.currencies) ...ladderOf(g, debts, f).map((r) => r.debt.id),
];

// ---------------------------------------------------------------------------- redesign (A)

/// A figure on the plan card: its label key, its wire amount, and whether it is our estimate.
typedef PlanFigure = ({String label, String amount, bool estimate});

/// The plan card: the sentence (or null when the plan does not clear), what is left, how much
/// sooner than minimums only (null when none), the four figures, and the other currencies.
typedef PlanCardView = ({
  Said? debtFree,
  Said toGo,
  Said? sooner,
  List<PlanFigure> figures,
  Said? otherCurrencies,
});

/// The plan card, for the plan currency's group and the order in force. Every figure is the
/// server's. Interest saved is left out when the server has none, and it is always an estimate.
PlanCardView? planCardOf(Plan plan, Formats f) {
  final group = plan.planGroup;
  if (group == null) return null;
  final month = group.selected.debtFreeMonth;
  final owed = f.money(group.owed, group.currency);
  final count = group.selected.rungs.length;
  final sooner = group.interestSaved?.monthsSooner;
  final saved = group.interestSaved?.saved;
  final others = plan.currencies.length - 1;
  return (
    debtFree: month == null ? null : Said('debt.plan.debtFree', {'month': f.month(month)}),
    toGo: count == 1
        ? Said('debt.plan.toGoOne', {'owed': owed})
        : Said('debt.plan.toGoMany', {'owed': owed, 'count': f.count(count)}),
    sooner: sooner == null || sooner <= 0
        ? null
        : sooner == 1
        ? const Said('debt.plan.soonerOne')
        : Said('debt.plan.soonerMany', {'count': f.count(sooner)}),
    figures: [
      (label: 'debt.plan.eachMonth', amount: plan.monthlyAmount, estimate: false),
      (label: 'debt.plan.minimums', amount: plan.minimums, estimate: false),
      (label: 'debt.plan.yourExtra', amount: plan.extraAmount, estimate: false),
      if (saved != null) (label: 'debt.plan.interestSaved', amount: saved, estimate: true),
    ],
    otherCurrencies: !plan.mixedCurrency || others < 1
        ? null
        : others == 1
        ? const Said('debt.plan.otherCurrencyOne')
        : Said('debt.plan.otherCurrencyMany', {'count': f.count(others)}),
  );
}

/// The Interest card: minimums only, the plan, and what it saves, each an estimate; or, when there
/// is no saving to show, the reason in its place.
typedef InterestView = ({
  String currency,
  List<({String label, String amount})> rows,
  List<Said> reasons,
});

InterestView? interestOf(Plan plan, Formats f) {
  final group = plan.planGroup;
  final saved = group?.interestSaved;
  if (group == null || saved == null) return null;
  final excluded = excludedNoRateOf(saved, f);
  final amount = saved.saved;
  if (saved.reason != null || amount == null) {
    return (
      currency: group.currency,
      rows: const [],
      reasons: [Said(savedReasonKey(saved.reason)), ?excluded],
    );
  }
  return (
    currency: group.currency,
    rows: [
      (label: 'debt.interest.baseline', amount: saved.baselineInterest ?? '0'),
      (label: 'debt.interest.plan', amount: saved.planInterest ?? '0'),
      (label: 'debt.interest.saved', amount: amount),
    ],
    reasons: [?excluded],
  );
}

/// Where a balance comes from, for its chip.
enum BalanceChip { estimate, bank, byHand }

/// *Estimate* for a figure rolled forward or past its cap, *Bank* for one the bank or a card's
/// ledger keeps, else *By hand* with the day it was true.
({BalanceChip chip, Said said}) balanceChipOf(Debt debt, Formats f) {
  if (debt.estimated) return (chip: BalanceChip.estimate, said: const Said('debt.chip.estimate'));
  if (debt.balanceSource == 'LINKED_STATEMENT' ||
      debt.balanceFromAccount ||
      debt.bankCheck != null) {
    return (chip: BalanceChip.bank, said: const Said('debt.chip.bank'));
  }
  return (
    chip: BalanceChip.byHand,
    said: Said('debt.chip.byHand', {'date': f.date(debt.balanceAsOf)}),
  );
}

/// A planned extra's row in words: its title, its status, the note about the payment it waits
/// for, which debt *I've paid it* opens (this month, unpaid, and a debt to pay only), and the name.
typedef ExtraWords = ({Said title, Said status, Said? asks, String? payDebtId, String goesTo});

ExtraWords extraWordsOf(PlannedExtra extra, {required String thisMonth, required Formats f}) {
  final amount = f.money(extra.amount, extra.currency);
  final month = f.month(extra.month);
  final goesTo = extra.debtId != null ? extra.debtName : extra.target?.name;
  final debtId = extra.debtId ?? extra.target?.debtId;
  final progress = plannedExtraProgress(extra);
  final waiting = progress != PlannedExtraProgress.paid && !extra.notNeeded;
  return (
    title: goesTo != null
        ? Said('debt.extras.to', {'amount': amount, 'name': goesTo})
        : Said('plannedExtra.forDebt', {'name': amount}),
    status: switch (progress) {
      PlannedExtraProgress.paid => Said('debt.extras.paid', {'month': month}),
      PlannedExtraProgress.unpaid => Said('debt.extras.waiting', {'month': month}),
      PlannedExtraProgress.partly => Said('debt.extras.partly', {
        'month': month,
        'paid': f.money(extra.paid, extra.currency),
        'amount': amount,
      }),
    },
    asks: waiting && goesTo != null
        ? Said('debt.extras.note', {
            'amount': f.money(extra.remaining, extra.currency),
            'name': goesTo,
          })
        : null,
    payDebtId: waiting && debtId != null && extra.month == thisMonth ? debtId : null,
    goesTo: goesTo ?? '',
  );
}

/// *"$260.00 every month"*, the plan's own extra, or that there is none yet.
Said monthlyExtraOf(Plan plan, Formats f) => compareWire(plan.extraAmount, '0') == 0
    ? const Said('debt.extras.noMonthly')
    : Said('debt.extras.monthly', {'amount': f.money(plan.extraAmount, plan.currency)});
