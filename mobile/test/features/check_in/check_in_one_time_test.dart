import 'package:flutter_test/flutter_test.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/one_time_shape.dart';

/// The weekly check-in tags a one-time paycheck (#104). Its lines carry no schedule, so the tag
/// comes from the month's income list; where that cannot be read, there is no tag.
void main() {
  Future<FixtureServer> openCheckIn(WidgetTester tester, {required bool listed}) async {
    final server = FixtureServer.load('check-in', state: 'started');
    if (listed) {
      server.intercept = (method, uri, body) {
        if (method != 'GET' || uri.path != '/api/income') return null;
        return (
          status: 200,
          body: {
            'content': [
              {...oneTimeIncome(), 'id': 'income-northwind-systems'},
            ],
            'total': '640.0000',
            'currency': 'USD',
          },
        );
      };
    }
    final phone = TestPhone(server: server)
      ..signedIn('owner')
      ..now = DateTime.utc(2026, 8, 21, 12);
    await pumpApp(tester, phone);
    await tester.tap(find.text('More'));
    await settle(tester);
    await tester.tap(find.text('Check-in'));
    await settle(tester);
    return server;
  }

  testWidgets('a one-time paycheck carries the One time tag', (tester) async {
    await openCheckIn(tester, listed: true);

    expect(find.text('Paycheck not marked received yet'), findsOneWidget);
    expect(find.text('One time'), findsOneWidget);
  });

  testWidgets('without the income list there is no tag, and the line is as it was', (tester) async {
    await openCheckIn(tester, listed: false);

    expect(find.text('Paycheck not marked received yet'), findsOneWidget);
    expect(find.text('One time'), findsNothing);
  });
}
