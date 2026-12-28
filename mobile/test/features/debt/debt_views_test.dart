import 'dart:convert';

import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/detail_view.dart';
import 'package:budget_owl/features/debt/domain/plan_view.dart';
import 'package:budget_owl/features/debt/domain/planned_extra.dart';
import 'package:budget_owl/features/debt/domain/requests.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:flutter_test/flutter_test.dart';

import '../recorded.dart';

/// The roll-over, the two baselines, groups, payoff markers, the bill's split and the schedule,
/// each worded from what the real API answered in `debt.generated.json`.
void main() {
  final recorded = Recorded('debt');
  final f = Formats(
    money: (wire, currency) => '$currency $wire',
    month: (wire) => wire ?? '-',
    rate: (wire) => '$wire%',
    date: (date) => date.iso,
    count: (n) => '$n',
    message: (said) => said.key,
  );

  Plan plan(String state) => Plan.fromJson(recorded.answer(state, '/api/debt-plan'));
  DebtDetail detail(String state, String id) =>
      DebtDetail.fromJson(recorded.answer(state, '/api/debts/$id'));

  group('the loan terms', () {
    test('do not repeat Gone by, and the count still adds up from the cells', () {
      final debt = detail('plans', 'deb-0001').debt;
      final cells = termsOf(debt, f);

      expect(cells.map((c) => c.labelKey), [
        'debt.term.originalBalance',
        'debt.term.balance',
        'debt.term.apr',
        'debt.term.minimum',
        'debt.term.payment',
        'debt.term.monthsLeft',
        'debt.term.totalInterest',
      ]);
      // The horizon is still counted, through Months left.
      final monthsLeft = cells.firstWhere((c) => c.labelKey == 'debt.term.monthsLeft');
      expect(monthsLeft.source, debt.horizonSource);
      final said = termCountOf(cells, f);
      expect(
        int.parse(said.params['entered']!) + int.parse(said.params['solved']!),
        cells.where((c) => c.source == TermSource.entered || c.source == TermSource.solved).length,
      );
    });
  });

  group('the plan', () {
    test('each payoff marker sits in the month its rung clears, named for it', () {
      final p = plan('plans');
      final group = p.planGroup!;
      final markers = payoffMarkersOf(p, group, f);

      expect(markers.map((m) => m.$1), [
        for (final rung in group.selected.rungs)
          if (rung.payoffMonth != null) rung.payoffMonth,
      ]);
      for (final (i, rung) in group.selected.rungs.indexed) {
        expect(markers[i].$2.key, 'debt.chart.payoffMarker');
        expect(markers[i].$2.params['name'], rung.name);
        expect(markers[i].$2.params['month'], rung.payoffMonth);
      }
    });

    test('a lower rung says when the roll-over reaches it, and from whom', () {
      final group = plan('plans').planGroup!;
      final second = group.selected.rungs[1];
      final said = rollOverOf(second, group.currency, f)!;

      expect(said.key, 'debt.rollOver.once');
      expect(said.params['after'], group.selected.rungs[0].name);
      expect(said.params['amount'], isNotEmpty);
      expect(rollOverOf(group.selected.rungs[0], group.currency, f), isNull);
    });

    test('interest saved is the server’s subtraction, written out', () {
      final group = plan('plans').planGroup!;
      final saved = group.interestSaved!;
      final lines = savedOf(saved, group.currency, f);

      expect(lines.map((s) => s.key), [
        'debt.saved.baseline',
        'debt.saved.plan',
        'debt.saved.months',
        'debt.saved.estimate',
      ]);
      expect(lines[2].params['baseline'], f.money(saved.baselineInterest!, group.currency));
      expect(lines[2].params['plan'], f.money(saved.planInterest!, group.currency));
      expect(lines[2].params['saved'], f.money(saved.saved!, group.currency));
    });

    test('a debt with no rate asks for one instead of showing a saving', () {
      const noRate = InterestSaved(reason: 'rate-unknown');

      expect(savedOf(noRate, 'GBP', f).map((s) => s.key), ['debt.saved.reason.rate-unknown']);
    });

    test('a total that leaves out a debt with no rate says so, and a type with only it asks', () {
      final json = Map<String, Object?>.of(recorded.answer('plans', '/api/debt-plan'));
      final saved = Map<String, Object?>.of(
        json.objects('currencies').first.object('interestSaved'),
      )..['excludedNoRate'] = 1;
      final total = InterestSaved.fromJson(saved);

      expect(savedOf(total, 'GBP', f).map((s) => s.key), [
        'debt.saved.baseline',
        'debt.saved.plan',
        'debt.saved.months',
        'debt.saved.excludesOne',
        'debt.saved.estimate',
      ]);
      final many = InterestSaved.fromJson({...saved, 'excludedNoRate': 2});
      expect(savedOf(many, 'GBP', f)[3].params['count'], '2');

      final p = plan('plans');
      final types = Map<String, Object?>.of(json)
        ..['groups'] = [
          {...json.objects('groups').first, 'interestSaved': saved},
          {
            ...json.objects('groups').first,
            'type': 'PERSONAL_LOAN',
            'interestSaved': {'reason': 'rate-unknown', 'excludedNoRate': 1},
          },
        ];
      final rows = groupsOf(Plan.fromJson(types), f);
      expect(rows[0].saves!.key, 'debt.saved.groupLineExcludesOne');
      expect(rows[1].saves!.key, 'debt.saved.reason.rate-unknown');
      expect(p.groups, isNotEmpty);
    });

    test('a saving from a server a release behind leaves nothing out', () {
      final json = recorded.answer('plans', '/api/debt-plan');
      final saved = Map<String, Object?>.of(
        json.objects('currencies').first.object('interestSaved'),
      )..remove('excludedNoRate');

      expect(InterestSaved.fromJson(saved).excludedNoRate, 0);
      expect(savedOf(InterestSaved.fromJson(saved), 'GBP', f), hasLength(4));
    });

    test('types come in the server’s order, soonest first', () {
      final p = plan('plans');
      final rows = groupsOf(p, f);

      expect(rows.map((r) => r.name.key), [for (final g in p.groups) debtTypeKey(g.type)]);
      expect(rows.first.when.key, 'debt.groups.debtFree');
    });

    test('snowball is said to give the same date only when it does, and not under snowball', () {
      final p = plan('plans');
      final group = p.planGroup!;

      expect(
        snowballSameOf(p, group),
        group.snowball.debtFreeMonth == group.selected.debtFreeMonth,
      );
      expect(snowballSameOf(plan('snowball'), plan('snowball').planGroup!), isFalse);
    });

    test('a plan from a server a release behind still reads, with nothing new', () {
      final json = Map<String, Object?>.of(recorded.answer('plans', '/api/debt-plan'))
        ..remove('groups');
      final groups = [
        for (final g in json.objects('currencies'))
          Map<String, Object?>.of(g)
            ..remove('interestSaved')
            ..remove('beforeAfter'),
      ];
      json['currencies'] = groups;

      final old = Plan.fromJson(json);
      expect(old.groups, isEmpty);
      expect(old.planGroup!.interestSaved, isNull);
      expect(savedOf(old.planGroup!.interestSaved, old.currency, f), isEmpty);
    });

    test('the plan’s interest is held at its last figure, not dropped, once it clears', () {
      const plan = [SeriesPoint('2026-08', '10.0000'), SeriesPoint('2026-09', '19.0000')];
      const baseline = [
        SeriesPoint('2026-08', '12.0000'),
        SeriesPoint('2026-09', '23.0000'),
        SeriesPoint('2026-10', '33.0000'),
      ];

      expect(heldFlat(plan, baseline).map((p) => (p.month, p.balance)), [
        ('2026-08', '10.0000'),
        ('2026-09', '19.0000'),
        ('2026-10', '19.0000'),
      ]);
      expect(heldFlat(const [], baseline), isEmpty);
    });
  });

  group('the chart', () {
    test('markers are labelled with their list number, close ones share a label', () {
      final points = [
        for (var m = 1; m <= 12; m++) ChartPoint('2027-${'$m'.padLeft(2, '0')}', '${13 - m}00'),
      ];
      final plot = plotOf(
        [ChartSeries(id: 'a', name: 'a', said: 'a', points: points, compared: false)],
        null,
        markers: const [
          ChartMarker('2027-02', 'Visa'),
          ChartMarker('2027-04', 'Car'),
          ChartMarker('2027-04', 'Tesla'),
          ChartMarker('2027-03', 'Loan'),
        ],
      )!;

      // In month order; the list under the chart keeps the order given.
      expect(plot.markers.map((m) => m.label), ['1', '4', '2, 3', '2, 3']);
      expect(plot.markers.map((m) => m.labelled), [true, true, true, false]);
      expect([for (final m in plot.markers.where((m) => m.labelled)) m.row], [0, 1, 0]);
    });
  });

  group('a debt paid by a bill above its minimum', () {
    test('asks what the rest is, and counts none of it until answered', () {
      final mortgage = detail('mortgage', 'deb-0009').debt;
      final question = splitQuestionOf(mortgage, f)!;

      expect(question.key, 'debt.split.ask');
      expect(question.params['unexplained'], 'USD 753.3200');
      expect(question.params['minimum'], 'USD 1346.6800');
      expect(splitOf(mortgage, f), isEmpty);
      expect(mortgage.billPayment!.towardTheLoan, mortgage.billPayment!.minimumPerPayment);
    });

    test('the answer is the body the API took', () {
      final mortgage = detail('mortgage', 'deb-0009').debt;
      expect(
        splitAnswerBody(mortgage.version, escrow: '600'),
        recorded.sent('mortgage', 'PATCH', '/api/debts/deb-0009'),
      );
    });

    test(r'once answered, the split: $1,500.00 to the loan, $153.32 of it extra', () {
      final mortgage = detail('mortgage-answered', 'deb-0009').debt;
      final lines = splitOf(mortgage, f);

      expect(splitQuestionOf(mortgage, f), isNull);
      expect(lines.first.key, 'debt.split.line');
      expect(lines.first.params['toward'], 'USD 1500.0000');
      expect(lines.first.params['extra'], 'USD 153.3200');
      expect(lines[1].key, 'debt.split.extraLine');
      expect(lines[1].params, {'fromBill': 'USD 153.3200', 'own': 'USD 0'});
      expect(billExtraOf(mortgage, f), (bill: 'USD 2100.0000', extra: 'USD 153.3200'));
      expect(lines[2].params['parts'], 'debt.split.escrow');
      expect(lines.last.key, 'debt.split.cadence.MONTHLY');
      expect(originationOf(mortgage, f)!.key, 'debt.origination.differs');
    });

    test('its page gives both dates when the plan clears it sooner', () {
      final mortgage = detail('mortgage-answered', 'deb-0009').debt;
      final said = bothDatesOf(mortgage, f);

      expect(said, isNotNull);
      expect(said!.params['own'], mortgage.payoffMonth);
      expect(said.params['plan'], mortgage.planPayoffMonth);
    });

    test('the schedule ends at nothing owed, in the month it clears', () {
      final schedule = DebtSchedule.fromJson(
        recorded.answer('mortgage-answered', '/api/debts/deb-0009/schedule'),
      );
      final last = schedule.years.last.months.last;

      expect(last.month, schedule.payoffMonth);
      expect(double.parse(last.closingBalance), 0);
      expect(scheduleNotesOf(schedule, f).map((s) => s.key), [
        'debt.schedule.notePlan',
        'debt.schedule.total',
      ]);
    });
  });

  group('the edit sheet', () {
    test('sends the newer fields only when they change', () {
      final mortgage = detail('mortgage-answered', 'deb-0009').debt;
      final form = DebtForm.of(mortgage);

      expect(patchIsEmpty(debtPatch(mortgage, form)), isTrue);
      final edited = DebtForm(
        name: form.name,
        type: form.type,
        servicer: form.servicer,
        currency: form.currency,
        balance: form.balance,
        balanceDate: form.balanceDate,
        apr: form.apr,
        aprSolved: form.aprSolved,
        minimumPayment: form.minimumPayment,
        originalBalance: form.originalBalance,
        accountId: form.accountId,
        billId: form.billId,
        // The original term left empty: cleared.
        extraPerMonth: '50',
        noRollOver: true,
      );
      expect(debtPatch(mortgage, edited), {
        'version': mortgage.version,
        'extraPerMonth': '50',
        'originalTermMonths': null,
        'noRollOver': true,
      });
    });
  });

  group('a debt a bank loan keeps (#165)', () {
    test('says where its balance came from in one line, nothing confirmed by the household', () {
      final json = Map<String, Object?>.of(recorded.answer('plans', '/api/debts/deb-0001'));
      json['debt'] = {
        ...json['debt']! as Map<String, Object?>,
        'balanceSource': 'LINKED_STATEMENT',
        'balanceStale': false,
      };
      final debt = DebtDetail.fromJson(json).debt;

      final said = balanceLineOf(debt, f);

      expect(said.key, 'debt.balanceSource.LINKED_STATEMENT');
      expect(said.params.keys, ['date']);
    });

    test(
      'reads when its bank was last reached, and none from a server a release behind (#174)',
      () {
        final json = Map<String, Object?>.of(recorded.answer('plans', '/api/debts/deb-0001'));
        final recordedDebt = json['debt']! as Map<String, Object?>;
        json['debt'] = {
          ...recordedDebt,
          'balanceSource': 'LINKED_STATEMENT',
          'bankCheck': {'checkedAt': '2026-08-02T15:12:00Z', 'failing': true},
        };
        final check = DebtDetail.fromJson(json).debt.bankCheck!;

        expect(check.checkedAt, DateTime.utc(2026, 8, 2, 15, 12));
        expect(check.failing, isTrue);

        json['debt'] = {...recordedDebt}..remove('bankCheck');
        expect(DebtDetail.fromJson(json).debt.bankCheck, isNull);
      },
    );
  });

  group('redesign (A): the plan card', () {
    JsonMap planJson() =>
        jsonDecode(jsonEncode(recorded.answer('plans', '/api/debt-plan'))) as JsonMap;
    JsonMap groupOf(JsonMap json) => (json['currencies']! as List<Object?>)
        .cast<JsonMap>()
        .firstWhere((g) => g['planCurrency'] == true);

    test('says the debt-free month, what is left, and how much sooner', () {
      final card = planCardOf(plan('plans'), f)!;
      final group = plan('plans').planGroup!;

      expect(card.debtFree!.key, 'debt.plan.debtFree');
      expect(card.debtFree!.params['month'], group.selected.debtFreeMonth);
      expect(card.toGo.key, 'debt.plan.toGoMany');
      expect(card.sooner!.key, 'debt.plan.soonerMany');
      expect(card.sooner!.params['count'], '${group.interestSaved!.monthsSooner}');
      expect(
        [for (final figure in card.figures) (figure.label, figure.estimate)],
        [
          ('debt.plan.eachMonth', false),
          ('debt.plan.minimums', false),
          ('debt.plan.yourExtra', false),
          ('debt.plan.interestSaved', true),
        ],
      );
    });

    test('a plan that does not clear has no debt-free month', () {
      final json = planJson();
      (groupOf(json)['selected']! as JsonMap)['debtFreeMonth'] = null;

      expect(planCardOf(Plan.fromJson(json), f)!.debtFree, isNull);
    });

    for (final months in [null, 0]) {
      test('leaves out how much sooner when it is $months', () {
        final json = planJson();
        (groupOf(json)['interestSaved']! as JsonMap)['monthsSooner'] = months;

        expect(planCardOf(Plan.fromJson(json), f)!.sooner, isNull);
      });
    }

    test('one month sooner is said in the singular', () {
      final json = planJson();
      (groupOf(json)['interestSaved']! as JsonMap)['monthsSooner'] = 1;

      expect(planCardOf(Plan.fromJson(json), f)!.sooner!.key, 'debt.plan.soonerOne');
    });

    test('with no saving to show, Interest saved is left out and the reason is said', () {
      final json = planJson();
      final saved = groupOf(json)['interestSaved']! as JsonMap;
      saved['saved'] = null;
      saved['reason'] = 'baseline-never-clears';
      final changed = Plan.fromJson(json);

      expect(
        planCardOf(changed, f)!.figures.map((figure) => figure.label),
        isNot(contains('debt.plan.interestSaved')),
      );
      final interest = interestOf(changed, f)!;
      expect(interest.rows, isEmpty);
      expect(interest.reasons.first.key, savedReasonKey('baseline-never-clears'));
    });

    test("the Interest card is three figures, the server's own", () {
      final interest = interestOf(plan('plans'), f)!;
      final saved = plan('plans').planGroup!.interestSaved!;

      expect(
        [for (final row in interest.rows) (row.label, row.amount)],
        [
          ('debt.interest.baseline', saved.baselineInterest),
          ('debt.interest.plan', saved.planInterest),
          ('debt.interest.saved', saved.saved),
        ],
      );
    });
  });

  group('redesign (A): a planned extra in words', () {
    PlannedExtra extra(Map<String, Object?> over) => PlannedExtra.fromJson({
      'id': 'pe-1',
      'debtId': 'deb-0001',
      'debtName': 'Visa',
      'month': '2026-08',
      'currency': 'USD',
      'amount': '500.0000',
      'note': null,
      'paid': '0.0000',
      'remaining': '500.0000',
      'counted': '500.0000',
      'target': {'debtId': 'deb-0001', 'name': 'Visa', 'reason': null},
      'version': 0,
      ...over,
    });

    test("offers I've paid it on this month's unpaid extra, for its debt", () {
      final words = extraWordsOf(extra({}), thisMonth: '2026-08', f: f);

      expect(words.title.key, 'debt.extras.to');
      expect(words.status.key, 'debt.extras.waiting');
      expect(words.asks!.key, 'debt.extras.note');
      expect(words.payDebtId, 'deb-0001');
    });

    test('a Let the plan decide extra pays the debt the plan gives it', () {
      final words = extraWordsOf(
        extra({
          'debtId': null,
          'debtName': null,
          'target': {'debtId': 'deb-0002', 'name': 'Car loan', 'reason': null},
        }),
        thisMonth: '2026-08',
        f: f,
      );

      expect(words.payDebtId, 'deb-0002');
      expect(words.goesTo, 'Car loan');
    });

    test('offers none on a later month, a paid one, or one not needed', () {
      expect(
        extraWordsOf(extra({'month': '2026-09'}), thisMonth: '2026-08', f: f).payDebtId,
        isNull,
      );
      final paid = extraWordsOf(
        extra({'paid': '500.0000', 'remaining': '0.0000'}),
        thisMonth: '2026-08',
        f: f,
      );
      expect(paid.payDebtId, isNull);
      expect(paid.status.key, 'debt.extras.paid');
      expect(paid.asks, isNull);
      expect(
        extraWordsOf(extra({'notNeeded': true}), thisMonth: '2026-08', f: f).payDebtId,
        isNull,
      );
    });

    test('says the part paid', () {
      final words = extraWordsOf(
        extra({'paid': '200.0000', 'remaining': '300.0000'}),
        thisMonth: '2026-08',
        f: f,
      );

      expect(words.status.key, 'debt.extras.partly');
      expect(words.asks!.params['amount'], 'USD 300.0000');
    });
  });

  group('redesign (A): where a balance comes from', () {
    test('an estimate is Estimate, a bank figure Bank, else By hand with its day', () {
      final debts = DebtList.fromJson(
        recorded.answer('debt-added', '/api/debts?includeArchived=false'),
      );
      final store = debts.debts.firstWhere((d) => d.name == 'Store card');
      final visa = debts.debts.firstWhere((d) => d.name == 'Visa');

      expect(balanceChipOf(store, f).chip, BalanceChip.estimate);
      expect(
        balanceChipOf(visa, f).chip,
        visa.bankCheck == null ? BalanceChip.byHand : BalanceChip.bank,
      );
      expect(monthlyExtraOf(plan('plans'), f).key, 'debt.extras.monthly');
    });
  });
}
