import 'package:flutter_test/flutter_test.dart';

import '../../support/bank_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// Signed in as [who] on the demo household, with the bank routes answered by [shape] (null: a
/// server older than bank connections).
Future<(TestPhone, FixtureServer)> bankPhone(
  WidgetTester tester,
  BankShape? shape, {
  String who = 'owner',
}) async {
  final server = FixtureServer.load('demo', state: 'demo')
    ..bank = shape?.call
    ..transform = shape == null ? null : withBankOnLinked(shape)
    ..intercept = (method, uri, body) => meAs(who, method, uri);
  final phone = TestPhone(server: server)..signedIn('owner');
  await pumpApp(tester, phone);
  return (phone, server);
}

Future<void> openBank(WidgetTester tester) async {
  await openTab(tester, 'More');
  await tapVisible(tester, find.text('Bank connections'));
}
