import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/errors/error_text.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/requests.dart';
import 'package:budget_owl/features/bills/presentation/schedule_fields.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/one_time_shape.dart';
import '../bills_finders.dart';
import '../planner/planner_hand.dart';
import '../plans_harness.dart';

/// One-time income and bills (#104) on the phone: the kind is parsed, said, offered only where the
/// server has it, and sent with its date and nothing else.
void main() {
  final l = AppLocalizationsEn();

  group('the kind', () {
    test('ONE_TIME is parsed, and its date is the anchor', () {
      final schedule = Schedule.fromJson({
        'kind': 'ONE_TIME',
        'dayOfMonth': null,
        'month': null,
        'dayOfWeek': null,
        'anchorDate': '2026-03-14',
      });

      expect(schedule.kind, ScheduleKind.oneTime);
      expect(schedule.kind.wire, 'ONE_TIME');
      expect(schedule.kind.messageKey, 'bills.kind.ONE_TIME');
      expect(schedule.anchorDate?.iso, '2026-03-14');
    });

    test('a kind this phone does not know is still unknown, and still never throws', () {
      expect(ScheduleKind.parse('EVERY_FULL_MOON'), ScheduleKind.unknown);
      expect(ScheduleKind.parse('ONE_TIME'), isNot(ScheduleKind.unknown));
      expect(ScheduleKind.parse('IRREGULAR'), ScheduleKind.irregular);
    });

    test('it uses the date and nothing else', () {
      expect(ScheduleKind.oneTime.parameters, {ScheduleParameter.anchorDate});
    });

    test('it is said as "Once, on" and its date', () {
      final schedule = Schedule(
        kind: ScheduleKind.oneTime,
        anchorDate: CalendarDate.parse('2026-03-14'),
      );

      expect(scheduleSaid(l, schedule, 'en_US'), 'Once, on Mar 14, 2026');
      expect(l.bills_kind_ONE_TIME, 'One time');
    });
  });

  group('whether the server has it', () {
    test('a release after 0.6.0 does', () {
      expect(serverHasOneTime(['0.7.0', '0.6.0', '0.5.4']), isTrue);
      expect(serverHasOneTime(['0.6.1']), isTrue);
      expect(serverHasOneTime(['0.10.0']), isTrue);
      expect(serverHasOneTime(['1.0.0']), isTrue);
    });

    test('0.6.0 and anything older does not, and nor does knowing nothing', () {
      expect(serverHasOneTime(['0.6.0', '0.5.4']), isFalse);
      expect(serverHasOneTime(['0.6.0+1a2b3c4']), isFalse);
      expect(serverHasOneTime(const []), isFalse);
      expect(serverHasOneTime(['soon', '0.7']), isFalse);
    });

    test('One time is offered last, and kept for an item that already is one', () {
      expect(ScheduleKind.offered(oneTime: false), ScheduleKind.choosable);
      expect(ScheduleKind.offered(oneTime: true).last, ScheduleKind.oneTime);
      expect(
        ScheduleKind.offered(oneTime: false, current: ScheduleKind.oneTime).last,
        ScheduleKind.oneTime,
      );
    });
  });

  group('what is sent', () {
    final date = CalendarDate.parse('2026-03-14');

    test('a schedule carries the kind and the date, never a day or a month', () {
      final form = const ScheduleForm(
        dayOfMonth: 5,
        month: 3,
        dayOfWeek: DayOfWeek.monday,
      ).withKind(ScheduleKind.oneTime).copyWith(anchorDate: () => date);

      expect(scheduleBody(form), {'kind': 'ONE_TIME', 'anchorDate': '2026-03-14'});
    });

    test('a one-time form without its date is missing it', () {
      expect(const ScheduleForm(kind: ScheduleKind.oneTime).missing, {
        ScheduleParameter.anchorDate,
      });
    });

    test('a bill sends no start date, though one was typed before the kind changed', () {
      final body = createBillBody(
        BillForm(
          name: 'Car registration',
          expectedAmount: '215.50',
          schedule: ScheduleForm(kind: ScheduleKind.oneTime, anchorDate: date),
          startDate: CalendarDate.parse('2026-01-01'),
        ),
      );

      expect(body['schedule'], {'kind': 'ONE_TIME', 'anchorDate': '2026-03-14'});
      expect(body.containsKey('startDate'), isFalse);
    });

    test('an income source is fixed pay, with no start date', () {
      final body = createIncomeBody(
        IncomeForm(
          name: 'Tax refund',
          amount: '640',
          schedule: ScheduleForm(kind: ScheduleKind.oneTime, anchorDate: date),
          startDate: CalendarDate.parse('2026-01-01'),
        ),
      );

      expect(body['payKind'], 'FIXED');
      expect(body['amount'], '640');
      expect(body['schedule'], {'kind': 'ONE_TIME', 'anchorDate': '2026-03-14'});
      expect(body.containsKey('startDate'), isFalse);
    });
  });

  group('the refusals are said where they happen', () {
    for (final (code, said) in [
      (
        'bill-payment-transaction-linked',
        "This payment is matched to your bank, so it can't be undone here.",
      ),
      (
        'envelope-entry-transaction-linked',
        "This entry is matched to your bank, so it can't be removed here.",
      ),
      (
        'one-time-already-settled',
        'This one-time item is already received or paid. Undo that first.',
      ),
    ]) {
      test(code, () {
        final error = AppError.fromProblem(409, {'code': code});

        expect(errorText(l, error, 'en_US'), said);
      });
    }
  });

  group('on the Budget page', () {
    Future<Plans> bills(
      WidgetTester tester, {
      List<String> releases = const ['0.7.0', '0.6.0'],
      String state = 'plans',
      HistoryAnswer? Function(String method, Uri uri, Object? body)? also,
      bool withItems = false,
    }) => Plans.open(
      tester,
      file: 'bills',
      state: state,
      prepare: (s) {
        serveReleases(s, releases, also: also);
        if (withItems) s.transform = withOneTimeItems;
      },
      on: (p) => p.tap('Budget'),
    );

    Future<void> chooseKind(WidgetTester tester, String from, String to) async {
      await tapVisible(tester, find.text(from).last);
      await revealIn(tester, find.text(to));
      await tester.tap(find.text(to).last);
      await settle(tester);
    }

    /// Answers the date picker with [typed] (`MM/DD/YYYY`).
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

    testWidgets('a one-time bill and source show a One time marker and say when', (tester) async {
      await bills(tester, withItems: true);

      expect(find.text('Car registration', skipOffstage: false), findsWidgets);
      expect(find.textContaining('Tax refund', skipOffstage: false), findsWidgets);
      // The marker and the date are among each one's facts, in its More (as on the web).
      await tapVisible(tester, more('Car registration').first);
      expect(find.text('One time'), findsOneWidget);
      expect(find.text('Once, on Aug 27, 2026'), findsOneWidget);
      await tester.tapAt(const Offset(10, 10));
      await settle(tester);
      await tapVisible(tester, more('Tax refund · Aug 14, 2026').first);
      expect(find.text('One time'), findsOneWidget);
      expect(find.text('Once, on Aug 14, 2026'), findsOneWidget);
    });

    testWidgets('a one-time source shows its date beside its name; a recurring one does not', (
      tester,
    ) async {
      await bills(tester, withItems: true);

      expect(find.text('Tax refund · Aug 14, 2026', skipOffstage: false), findsOneWidget);
      expect(find.text('Salary', skipOffstage: false), findsWidgets);
      expect(find.textContaining('Salary ·', skipOffstage: false), findsNothing);
    });

    testWidgets('two one-time sources called Bonus are told apart by their dates', (tester) async {
      final p = await Plans.open(
        tester,
        file: 'bills',
        prepare: (s) {
          serveReleases(s, const ['0.7.0', '0.6.0']);
          s.transform = withSameNamedBonuses;
        },
        on: (p) => p.tap('Budget'),
      );

      expect(find.text('Bonus · Aug 3, 2026', skipOffstage: false), findsOneWidget);
      expect(find.text('Bonus · Aug 21, 2026', skipOffstage: false), findsOneWidget);
      // Each More reads for its own one, so a screen reader tells them apart too.
      await tapVisible(tester, more('Bonus · Aug 3, 2026').first);
      expect(find.text('Once, on Aug 3, 2026'), findsOneWidget);
      expect(p.writes, isEmpty);
    });

    testWidgets('a bill sheet offers One time and asks for its date alone', (tester) async {
      final p = await bills(tester);

      await p.tap('Add a bill');
      await chooseKind(tester, 'Every month', 'One time');

      expect(find.text('Day of the month'), findsNothing);
      expect(find.text('Starts on'), findsNothing);
      expect(find.text('Date'), findsOneWidget);
      expect(
        find.text('The day it is due or arrives. It counts in that month only.'),
        findsOneWidget,
      );
    });

    testWidgets('a one-time bill is not saved without its date, then sends only the date', (
      tester,
    ) async {
      final p = await bills(tester, also: created);

      await p.tap('Add a bill');
      await tester.enterText(find.widgetWithText(TextFormField, 'Name'), 'Car registration');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '215.50');
      await chooseKind(tester, 'Every month', 'One time');
      await p.tap('Save');

      expect(find.text('This field is required.'), findsOneWidget);
      expect(p.writes, isEmpty);

      await pickDate(tester, 'Date', '08/27/2026');
      await p.tap('Save');

      expect(p.writes, ['POST /api/bills']);
      final body = p.server.handBodies.single! as Map<String, Object?>;
      expect(body['schedule'], {'kind': 'ONE_TIME', 'anchorDate': '2026-08-27'});
      expect(body['expectedAmount'], '215.50');
      expect(body.containsKey('startDate'), isFalse);
    });

    testWidgets('an income sheet drops Hourly and Starts on, and sends fixed pay', (tester) async {
      final p = await bills(tester, also: created);

      await p.press('Add');
      await tapVisible(tester, find.text('Hourly'));
      expect(find.text('Take-home per hour'), findsOneWidget);

      await chooseKind(tester, 'Every month', 'One time');

      expect(find.text('Hourly'), findsNothing);
      expect(find.text('Take-home per hour'), findsNothing);
      expect(find.text('Starts on'), findsNothing);
      expect(find.text('One-time income is a fixed amount. Hourly pay is not offered.'), findsOne);

      await tester.enterText(find.widgetWithText(TextFormField, 'Name'), 'Tax refund');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount each time'), '640');
      await pickDate(tester, 'Date', '08/14/2026');
      await p.tap('Save');

      expect(p.writes, ['POST /api/income']);
      final body = p.server.handBodies.single! as Map<String, Object?>;
      expect(body['payKind'], 'FIXED');
      expect(body['amount'], '640');
      expect(body['schedule'], {'kind': 'ONE_TIME', 'anchorDate': '2026-08-14'});
      expect(body.containsKey('hourlyRate'), isFalse);
    });

    testWidgets('a server on 0.6.0 is not offered One time, and nothing is sent to it', (
      tester,
    ) async {
      final p = await bills(tester, releases: const ['0.6.0', '0.5.4']);

      await p.tap('Add a bill');
      await tapVisible(tester, find.text('Every month').last);
      await tester.pumpAndSettle();

      expect(find.text('Every other week'), findsWidgets);
      expect(find.text('One time'), findsNothing);
      expect(p.writes, isEmpty);
    });

    testWidgets('a server whose notes cannot be read is not offered One time either', (
      tester,
    ) async {
      final p = await Plans.open(tester, file: 'bills', on: (p) => p.tap('Budget'));

      await p.press('Add');
      await tapVisible(tester, find.text('Every month').last);
      await tester.pumpAndSettle();

      expect(find.text('Every other week'), findsWidgets);
      expect(find.text('One time'), findsNothing);
    });

    testWidgets('an item that is already one-time can still be opened, whatever the server says', (
      tester,
    ) async {
      final p = await bills(tester, releases: const ['0.6.0'], withItems: true);

      await tapVisible(tester, more('Car registration').first);
      await p.tap('Edit');

      expect(find.text('One time'), findsWidgets);
      expect(find.text('Date'), findsOneWidget);
      expect(find.text('Aug 27, 2026'), findsWidgets);
    });

    testWidgets('a one-time item already settled is refused in words', (tester) async {
      final p = await bills(
        tester,
        withItems: true,
        also: (method, uri, body) => method == 'PATCH'
            ? (status: 409, body: problem(409, 'one-time-already-settled'))
            : null,
      );

      await tapVisible(tester, more('Car registration').first);
      await p.tap('Edit');
      await tester.enterText(find.widgetWithText(TextFormField, 'Name'), 'Car rego');
      await tester.drag(find.byType(Scrollable).first, const Offset(0, -3000));
      await settle(tester);
      await p.tap('Save');

      expect(
        find.text('This one-time item is already received or paid. Undo that first.'),
        findsOneWidget,
      );
    });
  });

  group('in the Planner', () {
    Future<Plans> scenario(WidgetTester tester, List<String> releases) => openScenario(
      tester,
      state: 'raise-added',
      month: true,
      prepare: (s) => serveReleases(
        s,
        releases,
        also: (method, uri, body) =>
            method == 'POST' ? (status: 201, body: <String, Object?>{}) : null,
      ),
    );

    testWidgets('a scenario adds a one-time income, with its date and no start date', (
      tester,
    ) async {
      final p = await scenario(tester, const ['0.7.0']);

      await p.tap('Add income');
      await tester.enterText(find.widgetWithText(TextFormField, 'Name'), 'Bonus');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '1200');
      await tapVisible(tester, find.text('Every month').last);
      await revealIn(tester, find.text('One time'));
      await tester.tap(find.text('One time').last);
      await tester.pumpAndSettle();

      expect(find.text('Day of the month'), findsNothing);
      expect(find.text('Starts on'), findsNothing);

      await tapVisible(tester, find.text('Date'));
      await tester.pumpAndSettle();
      await tester.tap(find.byIcon(Icons.edit_outlined));
      await tester.pumpAndSettle();
      await tester.enterText(find.byType(TextField).last, '10/09/2026');
      await tester.tap(find.text('OK'));
      await tester.pumpAndSettle();
      await p.press('Save');

      final body = p.server.handBodies.single! as Map<String, Object?>;
      final payload = body['payload']! as Map<String, Object?>;
      expect(payload['schedule'], {'kind': 'ONE_TIME', 'anchorDate': '2026-10-09'});
      expect(payload['amount'], '1200');
      expect(payload.containsKey('startDate'), isFalse);
    });

    testWidgets('a scenario on a server without it is not offered One time', (tester) async {
      final p = await scenario(tester, const ['0.6.0']);

      await p.tap('Add a bill');
      await tapVisible(tester, find.text('Every month').last);
      await tester.pumpAndSettle();

      expect(find.text('One time'), findsNothing);
    });
  });
}
