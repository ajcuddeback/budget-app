import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/bills/domain/requests.dart';
import 'package:nightjar/features/bills/presentation/schedule_fields.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/one_time_shape.dart';
import '../plans_harness.dart';

/// Every few months (#210) on the phone: parsed, said with its next date, offered only where the
/// server has it, and sent with its count and first due date and nothing else.
void main() {
  final l = AppLocalizationsEn();
  CalendarDate d(String iso) => CalendarDate.parse(iso);

  group('the kind', () {
    test('EVERY_N_MONTHS is parsed with its count and first due date', () {
      final schedule = Schedule.fromJson({
        'kind': 'EVERY_N_MONTHS',
        'dayOfMonth': null,
        'month': null,
        'dayOfWeek': null,
        'anchorDate': '2027-03-04',
        'everyMonths': 3,
      });

      expect(schedule.kind, ScheduleKind.everyNMonths);
      expect(schedule.kind.wire, 'EVERY_N_MONTHS');
      expect(schedule.kind.messageKey, 'bills.kind.EVERY_N_MONTHS');
      expect(schedule.everyMonths, 3);
      expect(schedule.anchorDate?.iso, '2027-03-04');
      expect(ScheduleKind.everyNMonths.parameters, {
        ScheduleParameter.everyMonths,
        ScheduleParameter.anchorDate,
      });
    });

    test('a schedule from an older server has no count, and reads as before', () {
      final schedule = Schedule.fromJson({
        'kind': 'MONTHLY',
        'dayOfMonth': 4,
        'month': null,
        'dayOfWeek': null,
        'anchorDate': null,
      });
      expect(schedule.everyMonths, isNull);
    });

    test('the next date is clamped to the month as the server does', () {
      expect(nextEveryFewMonths(d('2027-01-31'), 3, d('2026-12-31')).iso, '2027-01-31');
      expect(nextEveryFewMonths(d('2027-01-31'), 3, d('2027-01-31')).iso, '2027-01-31');
      expect(nextEveryFewMonths(d('2027-01-31'), 3, d('2027-02-01')).iso, '2027-04-30');
      expect(nextEveryFewMonths(d('2027-01-31'), 3, d('2027-05-01')).iso, '2027-07-31');
      expect(nextEveryFewMonths(d('2027-08-31'), 6, d('2027-09-01')).iso, '2028-02-29');
      expect(nextEveryFewMonths(d('2026-11-30'), 3, d('2027-02-01')).iso, '2027-02-28');
    });

    test('it is said in one line, with the next date', () {
      final schedule = Schedule(
        kind: ScheduleKind.everyNMonths,
        anchorDate: d('2027-01-31'),
        everyMonths: 3,
      );

      expect(
        scheduleSaid(l, schedule, 'en_US', today: d('2027-02-10')),
        'Every 3 months · next Apr 30',
      );
      expect(scheduleSaid(l, schedule, 'en_US'), 'Every 3 months · next Jan 31');
      expect(l.bills_kind_EVERY_N_MONTHS, 'Every few months');
    });
  });

  group('whether the server has it', () {
    test('a release after 0.11.0 does; 0.11.0, older, or knowing nothing does not', () {
      expect(serverHasEveryFewMonths(['0.12.0', '0.11.0']), isTrue);
      expect(serverHasEveryFewMonths(['1.0.0']), isTrue);
      expect(serverHasEveryFewMonths(['0.11.0', '0.10.1']), isFalse);
      expect(serverHasEveryFewMonths(const []), isFalse);
    });

    test('it is offered right after Every year, and kept for an item that already is one', () {
      final offered = ScheduleKind.offered(oneTime: true, everyFewMonths: true);
      expect(offered.indexOf(ScheduleKind.everyNMonths), offered.indexOf(ScheduleKind.yearly) + 1);
      expect(ScheduleKind.offered(oneTime: true), isNot(contains(ScheduleKind.everyNMonths)));
      expect(
        ScheduleKind.offered(oneTime: false, current: ScheduleKind.everyNMonths),
        contains(ScheduleKind.everyNMonths),
      );
    });
  });

  group('a kind this phone cannot read', () {
    final unread = Schedule(kind: ScheduleKind.unknown, anchorDate: d('2027-03-04'));

    test("is offered as the item's own, so the sheet can save", () {
      expect(
        ScheduleKind.offered(oneTime: true, everyFewMonths: true, current: ScheduleKind.unknown),
        contains(ScheduleKind.unknown),
      );
      expect(ScheduleKind.offered(oneTime: true), isNot(contains(ScheduleKind.unknown)));
    });

    test('is left as it is: an edit of the name sends no schedule', () {
      final form = ScheduleForm.of(unread);
      expect(sameSchedule(unread, scheduleBody(form)), isTrue);
      expect(sameSchedule(unread, scheduleBody(form.withKind(ScheduleKind.monthly))), isFalse);
    });
  });

  group('what is sent', () {
    test('a quarter to start from, with the date kept and the day of the month cleared', () {
      final form = ScheduleForm(
        kind: ScheduleKind.fortnightly,
        dayOfWeek: DayOfWeek.monday,
        anchorDate: d('2027-03-04'),
      ).withKind(ScheduleKind.everyNMonths);

      expect(form.everyMonths, 3);
      expect(scheduleBody(form), {
        'kind': 'EVERY_N_MONTHS',
        'anchorDate': '2027-03-04',
        'everyMonths': 3,
      });
      expect(scheduleBody(form.withKind(ScheduleKind.monthly)).containsKey('everyMonths'), isFalse);
    });

    test('a count outside 2–11, or no first due date, is missing', () {
      const form = ScheduleForm(kind: ScheduleKind.everyNMonths, everyMonths: 12);
      expect(form.missing, {ScheduleParameter.everyMonths, ScheduleParameter.anchorDate});
      expect(
        ScheduleForm(
          kind: ScheduleKind.everyNMonths,
          everyMonths: 11,
          anchorDate: d('2027-03-04'),
        ).missing,
        isEmpty,
      );
    });

    test('an income source sends no start date: its first payday is its start', () {
      final body = createIncomeBody(
        IncomeForm(
          name: 'Dividend',
          amount: '50',
          schedule: ScheduleForm(
            kind: ScheduleKind.everyNMonths,
            everyMonths: 3,
            anchorDate: d('2027-03-04'),
          ),
          startDate: d('2027-01-01'),
        ),
      );
      expect(body.containsKey('startDate'), isFalse);
    });

    test('a bill sends no start date: its first due date is its start', () {
      final body = createBillBody(
        BillForm(
          name: 'Water',
          expectedAmount: '120',
          schedule: ScheduleForm(
            kind: ScheduleKind.everyNMonths,
            everyMonths: 6,
            anchorDate: d('2027-03-04'),
          ),
          startDate: d('2027-01-01'),
        ),
      );
      expect(body.containsKey('startDate'), isFalse);
      expect(body['schedule'], {
        'kind': 'EVERY_N_MONTHS',
        'anchorDate': '2027-03-04',
        'everyMonths': 6,
      });
    });
  });

  group('on the Budget page', () {
    Future<Plans> bills(
      WidgetTester tester, {
      List<String> releases = const ['0.12.0', '0.11.0'],
      HistoryAnswer? Function(String method, Uri uri, Object? body)? also,
      bool withWater = false,
    }) => Plans.open(
      tester,
      file: 'bills',
      prepare: (s) {
        serveReleases(s, releases, also: also);
        if (withWater) s.transform = withQuarterlyWater;
      },
      on: (p) => p.openBills(),
    );

    Future<void> chooseKind(WidgetTester tester, String from, String to) async {
      await tapVisible(tester, find.text(from).last);
      await revealIn(tester, find.text(to));
      await tester.tap(find.text(to).last);
      await settle(tester);
    }

    Future<void> pickDate(WidgetTester tester, String label, String typed) async {
      await tapVisible(tester, find.text(label));
      await tester.pumpAndSettle();
      await tester.tap(find.byIcon(Icons.edit_outlined));
      await tester.pumpAndSettle();
      await tester.enterText(find.byType(TextField).last, typed);
      await tester.tap(find.text('OK'));
      await tester.pumpAndSettle();
    }

    HistoryAnswer? created(String method, Uri uri, Object? body) =>
        method == 'POST' ? (status: 201, body: <String, Object?>{}) : null;

    testWidgets('a bill sheet offers Every few months as one row and a First due date', (
      tester,
    ) async {
      final p = await bills(tester);

      await p.tap('Add a bill');
      await chooseKind(tester, 'Every month', 'Every few months');

      expect(find.text('Every'), findsOneWidget);
      expect(find.text('months'), findsOneWidget);
      expect(
        tester
            .widget<EditableText>(
              find.descendant(
                of: find.byKey(const ValueKey('every-months-field')),
                matching: find.byType(EditableText),
              ),
            )
            .controller
            .text,
        '3',
      );
      expect(find.text('First due'), findsOneWidget);
      expect(find.text('Day of the month'), findsNothing);
      expect(find.text('Starts on'), findsNothing);
    });

    testWidgets('a bill every six months is refused at 12, then sends its count and date', (
      tester,
    ) async {
      final p = await bills(tester, also: created);

      await p.tap('Add a bill');
      await tester.enterText(find.widgetWithText(TextFormField, 'Name'), 'Car insurance');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '480');
      await chooseKind(tester, 'Every month', 'Every few months');
      await tester.enterText(find.byKey(const ValueKey('every-months-field')), '12');
      await pickDate(tester, 'First due', '03/04/2027');
      await p.tap('Save');

      expect(find.text('Enter 2 to 11 months.'), findsOneWidget);
      expect(p.writes, isEmpty);

      await tester.enterText(find.byKey(const ValueKey('every-months-field')), '6');
      // Put the keyboard away, as a person does before Save: the list then stays where it is.
      FocusManager.instance.primaryFocus?.unfocus();
      await settle(tester);
      await p.tap('Save');

      expect(p.writes, ['POST /api/bills']);
      final body = p.server.handBodies.single! as Map<String, Object?>;
      expect(body['schedule'], {
        'kind': 'EVERY_N_MONTHS',
        'anchorDate': '2027-03-04',
        'everyMonths': 6,
      });
      expect(body.containsKey('startDate'), isFalse);
    });

    testWidgets('an income sheet counts from the First payday', (tester) async {
      final p = await bills(tester);

      await p.press('Add');
      await chooseKind(tester, 'Every month', 'Every few months');

      expect(find.text('First payday'), findsOneWidget);
      expect(find.text('First due'), findsNothing);
      expect(find.text('Starts on'), findsNothing);
    });

    testWidgets('Irregular says in one line that it has no set date', (tester) async {
      final p = await bills(tester);

      await p.tap('Add a bill');
      await chooseKind(tester, 'Every month', 'Irregular');
      expect(find.text('No set date. Mark it paid when it comes.'), findsOneWidget);
      await closeSheet(tester);

      await p.press('Add');
      await chooseKind(tester, 'Every month', 'Irregular');
      expect(find.text('No set date. Mark it received when it comes.'), findsOneWidget);
    });

    testWidgets('a bill every three months not due this month says when it next is', (
      tester,
    ) async {
      await bills(tester, withWater: true);

      await revealIn(tester, find.text('Not due this month'));
      expect(find.text('Water', skipOffstage: false), findsOneWidget);
      expect(find.text('Every 3 months · next Oct 4', skipOffstage: false), findsOneWidget);
    });

    testWidgets('a server on 0.11.0 is not offered Every few months', (tester) async {
      final p = await bills(tester, releases: const ['0.11.0', '0.10.1']);

      await p.tap('Add a bill');
      await tapVisible(tester, find.text('Every month').last);
      await tester.pumpAndSettle();

      expect(find.text('Every year'), findsWidgets);
      expect(find.text('Every few months'), findsNothing);
      expect(p.writes, isEmpty);
    });
  });
}

/// A quarterly water bill, first due 4 July 2026, as a server with the kind lists it in August:
/// nothing due in August. Modelled on the recorded bills, so every field is one the API sends.
Object? withQuarterlyWater(String path, Object? body) {
  if (path != '/api/bills' || body is! Map<String, Object?> || body['content'] is! List<Object?>) {
    return null;
  }
  final water = {
    ...oneTimeBill(),
    'id': 'bil-water',
    'name': 'Water',
    'expectedAmount': '120.0000',
    'schedule': {
      'kind': 'EVERY_N_MONTHS',
      'dayOfMonth': null,
      'month': null,
      'dayOfWeek': null,
      'anchorDate': '2026-07-04',
      'everyMonths': 3,
    },
    'occurrences': <Object?>[],
  };
  return {
    ...body,
    'content': [...body['content']! as List<Object?>, water],
  };
}
