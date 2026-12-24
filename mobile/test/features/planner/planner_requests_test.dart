import 'dart:convert';
import 'dart:io';

import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/requests.dart';
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/domain/requests.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_test/flutter_test.dart';

/// The Planner's request bodies and readers, as unit tests: what is sent, and that money is only
/// ever a string.
void main() {
  const monthly1 = ScheduleForm(dayOfMonth: 1);
  final realSalary = RealItem(
    name: 'Salary',
    amount: '3200.0000',
    schedule: Schedule.fromJson({'kind': 'MONTHLY', 'dayOfMonth': 1}),
    version: 4,
  );

  group('the month picker', () {
    test('lists this month and the 24 after it, and opens on next month', () {
      final this_ = YearMonth(2026, 8);
      final months = monthOptions(this_);

      expect(months, hasLength(25));
      expect(months.first.wire, '2026-08');
      expect(months.last.wire, '2028-08');
      expect(defaultMonth(this_).wire, '2026-09');
    });

    test('wraps the year', () {
      expect(defaultMonth(YearMonth(2026, 12)).wire, '2027-01');
      expect(monthOptions(YearMonth(2026, 12)).last.wire, '2028-12');
    });
  });

  group('an edit sends only what differs from the real item', () {
    test('an income amount alone, with the date it applies from', () {
      final payload = buildPayload(
        type: TargetType.income,
        kind: ChangeKind.edit,
        form: ChangeForm(
          name: 'Salary',
          amount: '3600',
          schedule: monthly1,
          date: CalendarDate(2026, 10, 1),
        ),
        real: realSalary,
        month: '2026-09',
      );

      expect(payload, {'amount': '3600', 'effectiveFrom': '2026-10-01'});
    });

    test('the same amount typed another way is no change', () {
      final payload = buildPayload(
        type: TargetType.income,
        kind: ChangeKind.edit,
        form: const ChangeForm(name: 'Salary', amount: '3200.00', schedule: monthly1),
        real: realSalary,
        month: '2026-09',
      );

      expect(payload, isNull, reason: 'the sheet says "Change something first."');
    });

    test('a renamed bill sends its name and nothing else', () {
      final payload = buildPayload(
        type: TargetType.bill,
        kind: ChangeKind.edit,
        form: const ChangeForm(name: 'Rent (new)', amount: '1450', schedule: monthly1),
        real: RealItem(
          name: 'Rent',
          amount: '1450.0000',
          schedule: Schedule.fromJson({'kind': 'MONTHLY', 'dayOfMonth': 1}),
          version: 0,
        ),
        month: '2026-09',
      );

      expect(payload, {'name': 'Rent (new)'});
    });

    test('a changed schedule sends the schedule, with only its own parameters', () {
      final payload = buildPayload(
        type: TargetType.bill,
        kind: ChangeKind.edit,
        form: const ChangeForm(
          name: 'Rent',
          amount: '1450',
          schedule: ScheduleForm(dayOfMonth: 15),
        ),
        real: RealItem(
          name: 'Rent',
          amount: '1450.0000',
          schedule: Schedule.fromJson({'kind': 'MONTHLY', 'dayOfMonth': 1}),
          version: 0,
        ),
        month: '2026-09',
      );

      expect(payload, {
        'schedule': {'kind': 'MONTHLY', 'dayOfMonth': 15},
      });
    });

    test('the debt plan sends its extra, or nothing when it is the real one', () {
      const real = RealItem(name: '', amount: '0.0000', version: 3);

      expect(
        buildPayload(
          type: TargetType.debtPlan,
          kind: ChangeKind.edit,
          form: const ChangeForm(amount: '200'),
          real: real,
          month: '2026-09',
        ),
        {'extraAmount': '200'},
      );
      expect(
        buildPayload(
          type: TargetType.debtPlan,
          kind: ChangeKind.edit,
          form: const ChangeForm(amount: '0'),
          real: real,
          month: '2026-09',
        ),
        isNull,
      );
    });

    test("an envelope edit is its month's amount", () {
      final payload = buildPayload(
        type: TargetType.envelope,
        kind: ChangeKind.edit,
        form: const ChangeForm(amount: '650'),
        real: const RealItem(name: 'Groceries', amount: '600.0000', version: 0),
        month: '2026-09',
      );

      expect(payload, {'amount': '650'});
    });
  });

  group('a dated bill change (#85)', () {
    final rent = RealItem(
      name: 'Rent',
      amount: '1450.0000',
      schedule: Schedule.fromJson({'kind': 'MONTHLY', 'dayOfMonth': 1}),
      version: 3,
    );

    test('a bill amount goes with the date it applies from, an end date on its own', () {
      expect(
        buildPayload(
          type: TargetType.bill,
          kind: ChangeKind.edit,
          form: ChangeForm(
            name: 'Rent',
            amount: '1500',
            schedule: monthly1,
            date: CalendarDate(2027, 3, 1),
          ),
          real: rent,
          month: '2027-01',
        ),
        {'expectedAmount': '1500', 'effectiveFrom': '2027-03-01'},
      );
      expect(
        buildPayload(
          type: TargetType.bill,
          kind: ChangeKind.edit,
          form: ChangeForm(
            name: 'Rent',
            amount: '1450',
            schedule: monthly1,
            date: CalendarDate(2026, 8, 20),
            endDate: CalendarDate(2027, 6, 30),
          ),
          real: rent,
          month: '2027-01',
        ),
        {'endDate': '2027-06-30'},
        reason: 'the date travels only with an amount',
      );
    });

    test('an added bill can end; a one-time one and income never send one', () {
      expect(
        buildPayload(
          type: TargetType.bill,
          kind: ChangeKind.add,
          form: ChangeForm(
            name: 'Course',
            amount: '80',
            schedule: monthly1,
            endDate: CalendarDate(2027, 6, 30),
          ),
          real: null,
          month: '2027-01',
        ),
        containsPair('endDate', '2027-06-30'),
      );
      final once = buildPayload(
        type: TargetType.bill,
        kind: ChangeKind.add,
        form: ChangeForm(
          name: 'Fee',
          amount: '80',
          schedule: ScheduleForm(kind: ScheduleKind.oneTime, anchorDate: CalendarDate(2027, 2, 1)),
          endDate: CalendarDate(2027, 6, 30),
        ),
        real: null,
        month: '2027-01',
      );
      expect(once!.containsKey('endDate'), isFalse);
      final income = buildPayload(
        type: TargetType.income,
        kind: ChangeKind.add,
        form: ChangeForm(
          name: 'Pay',
          amount: '80',
          schedule: monthly1,
          endDate: CalendarDate(2027, 6, 30),
        ),
        real: null,
        month: '2027-01',
      );
      expect(income!.containsKey('endDate'), isFalse);
    });

    test('the apply preview words a bill end as its own field, real beside new', () {
      final change = ScenarioChange.fromJson({
        'id': 'c1',
        'seq': 1,
        'kind': 'EDIT',
        'targetType': 'BILL',
        'targetId': 'b1',
        'targetName': 'Rent',
        'status': 'APPLIES',
        'payload': {'endDate': '2027-06-30'},
        'createdAt': '2026-12-04T09:00:00Z',
      });
      final rows = previewRows(
        change,
        const RealItem(name: 'Rent', amount: '1450', version: 3, endDate: '2027-09-30'),
      );
      expect(rows.single.field, PreviewField.endsOn);
      expect(rows.single.from, '2027-09-30');
      expect(rows.single.to, '2027-06-30');
    });
  });

  group('replacing a dated bill change (#85)', () {
    ScenarioChange billChange(Map<String, Object?> payload, {String type = 'BILL'}) =>
        ScenarioChange.fromJson({
          'id': 'c1',
          'seq': 1,
          'kind': 'EDIT',
          'targetType': type,
          'targetId': 'b1',
          'targetName': 'Rent',
          'status': 'APPLIES',
          'payload': payload,
          'createdAt': '2026-12-04T09:00:00Z',
        });
    final dated = billChange({
      'expectedAmount': '1500',
      'effectiveFrom': '2027-03-01',
      'endDate': '2027-06-30',
    });

    test('a date the sheet now leaves empty is cleared with an explicit null', () {
      expect(clearingDates({'expectedAmount': '1600'}, dated, const ChangeForm(amount: '1600')), {
        'expectedAmount': '1600',
        'effectiveFrom': null,
        'endDate': null,
      });
      expect(
        clearingDates(
          {'expectedAmount': '1600', 'effectiveFrom': '2027-04-01'},
          dated,
          ChangeForm(
            amount: '1600',
            date: CalendarDate(2027, 4, 1),
            endDate: CalendarDate(2027, 6, 30),
          ),
        ),
        {'expectedAmount': '1600', 'effectiveFrom': '2027-04-01'},
        reason: "what is still on the sheet is the server's to keep",
      );
    });

    test('nothing but a bill edit is touched', () {
      final income = billChange({'amount': '1', 'effectiveFrom': '2027-03-01'}, type: 'INCOME');
      expect(clearingDates({'amount': '2'}, income, const ChangeForm()), {'amount': '2'});
      expect(clearingDates({'name': 'x'}, null, const ChangeForm()), {'name': 'x'});
    });
  });

  group('an add sends everything', () {
    test('a bill', () {
      final payload = buildPayload(
        type: TargetType.bill,
        kind: ChangeKind.add,
        form: ChangeForm(
          name: ' Gym ',
          amount: '45.00',
          schedule: const ScheduleForm(dayOfMonth: 10),
          startDate: CalendarDate(2026, 10, 1),
        ),
        real: null,
        month: '2026-09',
      );

      expect(payload, {
        'name': 'Gym',
        'expectedAmount': '45.00',
        'schedule': {'kind': 'MONTHLY', 'dayOfMonth': 10},
        'startDate': '2026-10-01',
      });
    });

    test('income uses `amount`, an envelope its month', () {
      expect(
        buildPayload(
          type: TargetType.income,
          kind: ChangeKind.add,
          form: const ChangeForm(name: 'Side job', amount: '200', schedule: monthly1),
          real: null,
          month: '2026-09',
        ),
        {
          'name': 'Side job',
          'amount': '200',
          'schedule': {'kind': 'MONTHLY', 'dayOfMonth': 1},
        },
      );
      expect(
        buildPayload(
          type: TargetType.envelope,
          kind: ChangeKind.add,
          form: const ChangeForm(name: 'Gifts', amount: '80'),
          real: null,
          month: '2026-09',
        ),
        {'name': 'Gifts', 'month': '2026-09', 'amount': '80'},
      );
    });
  });

  group('a removal', () {
    test('retiring income names its last pay date; a bill or an envelope sends nothing', () {
      expect(
        buildPayload(
          type: TargetType.income,
          kind: ChangeKind.remove,
          form: ChangeForm(date: CalendarDate(2026, 12, 31)),
          real: realSalary,
          month: '2026-09',
        ),
        {'endDate': '2026-12-31'},
      );
      expect(
        buildPayload(
          type: TargetType.bill,
          kind: ChangeKind.remove,
          form: const ChangeForm(),
          real: null,
          month: '2026-09',
        ),
        isEmpty,
      );
    });
  });

  group('the bodies', () {
    test('a change has no target id for the debt plan', () {
      expect(
        createChangeBody(
          kind: ChangeKind.edit,
          type: TargetType.debtPlan,
          payload: {'extraAmount': '200'},
          targetId: 'ignored',
        ),
        {
          'kind': 'EDIT',
          'targetType': 'DEBT_PLAN',
          'payload': {'extraAmount': '200'},
        },
      );
    });

    test('a new scenario copies another only when asked', () {
      expect(createScenarioBody('  Plan B '), {'name': 'Plan B'});
      expect(createScenarioBody('Plan B', copyOf: 'scn-1'), {'name': 'Plan B', 'copyOf': 'scn-1'});
      expect(renameBody(' New ', 3), {'name': 'New', 'version': 3});
    });

    test('apply carries the live version for an edit and none for an add', () {
      final today = CalendarDate(2026, 8, 20);
      ScenarioChange change(ChangeKind kind) => ScenarioChange(
        id: 'c',
        seq: 1,
        kind: kind,
        targetType: TargetType.bill,
        status: ChangeStatus.applies,
        payload: const ChangePayload(),
      );

      expect(applyBody(change(ChangeKind.edit), realSalary, today), {
        'targetVersion': 4,
        'today': '2026-08-20',
      });
      expect(applyBody(change(ChangeKind.add), null, today), {'today': '2026-08-20'});
    });

    test('money is only ever a string on the wire', () {
      final body = jsonEncode(
        createChangeBody(
          kind: ChangeKind.add,
          type: TargetType.bill,
          payload: buildPayload(
            type: TargetType.bill,
            kind: ChangeKind.add,
            form: const ChangeForm(name: 'Gym', amount: '45.10', schedule: monthly1),
            real: null,
            month: '2026-09',
          )!,
        ),
      );

      expect(body, contains('"expectedAmount":"45.10"'));
      expect(RegExp(r'"expectedAmount":\d').hasMatch(body), isFalse);
    });
  });

  group('a difference', () {
    test('says which way it points from its sign, never from arithmetic', () {
      expect(directionOf('355.0000'), Direction.more);
      expect(directionOf('-50.0000'), Direction.less);
      expect(directionOf('0.0000'), Direction.same);
      expect(directionOf('-0.0000'), Direction.same);
      expect(magnitudeOfDifference('-50.0000'), '50.0000');
      expect(magnitudeOfDifference('355.0000'), '355.0000');
    });
  });

  group('the preview of an apply', () {
    test('lists each field the change sets, real beside new', () {
      const change = ScenarioChange(
        id: 'c',
        seq: 1,
        kind: ChangeKind.edit,
        targetType: TargetType.income,
        status: ChangeStatus.applies,
        payload: ChangePayload(amount: '3600.00', effectiveFrom: '2026-10-01'),
      );

      final rows = previewRows(change, realSalary);

      expect(rows.map((r) => r.field), [PreviewField.amount, PreviewField.effectiveFrom]);
      expect(rows.first.from, '3200.0000');
      expect(rows.first.to, '3600.00');
    });
  });

  group('the recorded answers', () {
    final fixture = jsonDecode(
      File('test/fixtures/planner.generated.json').readAsStringSync(),
    ) as Map<String, Object?>;
    final exchanges = [
      for (final e in fixture['exchanges']! as List<Object?>) e! as Map<String, Object?>,
    ];

    test("every comparison the backend recorded is read, and a difference is the server's", () {
      var read = 0;
      for (final e in exchanges) {
        if ((e['path']! as String).contains('/comparison') && e['status'] == 200) {
          final c = Comparison.fromJson(e['body']! as Map<String, Object?>);
          read++;
          expect(c.currency, 'USD');
        }
      }
      expect(read, greaterThan(3));
    });

    test('every scenario the backend recorded is read', () {
      for (final e in exchanges) {
        final path = e['path']! as String;
        final body = e['body'];
        if (e['status'] == 200 &&
            body is Map<String, Object?> &&
            RegExp(r'^/api/scenarios/[^/?]+$').hasMatch(path)) {
          expect(Scenario.fromJson(body).id, isNotEmpty);
        }
      }
    });

    test('an unknown status reads as unreadable, never applied', () {
      expect(ChangeStatus.parse('SOMETHING_NEWER'), ChangeStatus.unreadable);
      expect(ChangeStatus.unreadable.canApply, isFalse);
      expect(ChangeStatus.targetChanged.canApply, isTrue);
      expect(LineMark.parse('SOMETHING_NEWER'), isNull);
    });
  });
}
