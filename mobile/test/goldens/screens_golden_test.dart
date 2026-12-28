import 'dart:io';
import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/ledger.dart';
import 'golden_harness.dart';

/// The mobile equivalent of tools/ui-check.sh (CLAUDE.md rule 8): every built screen rendered at
/// 390×844 with the real fonts, from the generated fixtures, in light and dark, right-to-left and
/// at text scale 2.0 — and the states that matter where a screen has them: `VIEWER`, offline with
/// a stale copy, and an error. `tools/mobile-check.sh` renders them; **read them**.
///
/// A golden is a picture somebody looked at. Updating one (`--update-goldens`) without opening the
/// PNG is the same as not having it.
void main() => runGoldens(scenarios);

final List<Scenario> scenarios = [
  Scenario('connect', everyWay, (tester, v) {
    return pumpPhone(tester, v, TestPhone(server: FixtureServer.load('demo', state: 'connect')));
  }),

  Scenario('connect-cleartext-refused', bothThemes, (tester, v) async {
    final phone = await pumpPhone(
      tester,
      v,
      TestPhone(server: FixtureServer.load('demo', state: 'connect')),
    );
    await tester.enterText(find.byType(TextField), 'http://192.168.1.20:8080');
    await tapText(tester, 'Connect');
    return phone;
  }),

  Scenario('connect-certificate-untrusted', bothThemes, (tester, v) async {
    final phone = await pumpPhone(tester, v, TestPhone(server: const _UntrustedCertificate()));
    await tester.enterText(find.byType(TextField), 'owl.example.test');
    await tapText(tester, 'Connect');
    return phone;
  }),

  Scenario('connect-choices', everyWay, (tester, v) {
    final phone = TestPhone(server: FixtureServer.load('demo', state: 'connect'))..connected();
    return pumpPhone(tester, v, phone);
  }),

  Scenario('connect-choices-fresh', bothThemes, (tester, v) {
    final phone = TestPhone(server: FixtureServer.load('first-run', state: 'fresh'))..connected();
    return pumpPhone(tester, v, phone);
  }),

  Scenario('sign-in', everyWay, (tester, v) async {
    final phone = TestPhone(server: FixtureServer.load('demo', state: 'connect'))..connected();
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'Sign in with my account');
    return phone;
  }),

  Scenario('sign-in-refused', bothThemes, (tester, v) async {
    final phone = TestPhone(server: FixtureServer.load('demo', state: 'connect'))..connected();
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'Sign in with my account');
    await tester.enterText(find.widgetWithText(TextField, 'Email address'), 'ada@example.com');
    await tester.enterText(find.widgetWithText(TextField, 'Password'), 'wrong-guess-1');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Sign in'));
    return phone;
  }),

  Scenario('setup', everyWay, (tester, v) async {
    final phone = TestPhone(server: FixtureServer.load('first-run', state: 'fresh'))..connected();
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'Set up a new server');
    return phone;
  }),

  Scenario('setup-household', bothThemes, (tester, v) async {
    final phone = TestPhone(server: FixtureServer.load('first-run', state: 'fresh'))..connected();
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'Set up a new server');
    await fillSetupYou(tester);
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Continue'));
    return phone;
  }),

  Scenario('setup-ready', bothThemes, (tester, v) async {
    final phone = TestPhone(server: FixtureServer.load('first-run', state: 'fresh'))..connected();
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'Set up a new server');
    await fillSetupYou(tester);
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Continue'));
    await tester.enterText(
      find.widgetWithText(TextFormField, 'Household name'),
      'Rivera Household',
    );
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Continue'));
    return phone;
  }),

  Scenario('join-paste', bothThemes, (tester, v) async {
    final phone = TestPhone(server: FixtureServer.load('first-run', state: 'invited'))..connected();
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'I have an invitation link');
    return phone;
  }),

  Scenario('join-other-host', bothThemes, (tester, v) async {
    final phone = TestPhone(server: FixtureServer.load('first-run', state: 'invited'))..connected();
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'I have an invitation link');
    await tester.enterText(
      find.byType(TextField),
      'https://other.example.test/join/fixture-invitation',
    );
    await tapText(tester, 'Connect');
    return phone;
  }),

  Scenario('join-disclosure', everyWay, (tester, v) async {
    final phone = TestPhone(server: FixtureServer.load('first-run', state: 'invited'))..connected();
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'I have an invitation link');
    await tester.enterText(find.byType(TextField), '$testServerOrigin/join/fixture-invitation');
    await tapText(tester, 'Connect');
    return phone;
  }),

  Scenario('no-household', everyWay, (tester, v) {
    return signedInPhone(tester, v, state: 'no-household', who: 'member');
  }),

  const Scenario('transactions', everyWay, ledgerPhone),

  Scenario('transactions-empty', bothThemes, (tester, v) {
    return ledgerPhone(tester, v, file: 'first-run', state: 'empty');
  }),

  Scenario('transactions-viewer', everyWay, (tester, v) {
    return ledgerPhone(tester, v, state: 'viewer', who: 'viewer');
  }),

  Scenario('transactions-account', bothThemes, (tester, v) async {
    final phone = await ledgerPhone(tester, v);
    await filterAccount(tester, 'Everyday Checking •4417');
    return phone;
  }),

  Scenario('transactions-mixed-currencies', bothThemes, (tester, v) {
    return ledgerPhone(tester, v, state: 'crossed');
  }),

  Scenario('transactions-offline-stale', everyWay, (tester, v) async {
    final phone = await ledgerPhone(tester, v);
    (phone.server as FixtureServer).offline = true;
    phone.now = demoNow.add(const Duration(hours: 2));
    await tester.fling(find.byType(ListView).hitTestable().first, const Offset(0, 400), 1000);
    await settle(tester);
    return phone;
  }),

  Scenario('transactions-error', bothThemes, (tester, v) async {
    final server = FixtureServer.load('demo', state: 'demo')..offlineAfter = 'GET /api/auth/me';
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await openTab(tester, 'Transactions');
    return phone;
  }),

  // The row's detail sheet: where it came from, then a row for each thing to do.
  Scenario('transactions-row-actions', bothThemes, (tester, v) async {
    final phone = await ledgerPhone(tester, v);
    await openRow(tester, 'Corner Kitchen');
    return phone;
  }),

  Scenario('transactions-stale-edit', bothThemes, (tester, v) async {
    final phone = await ledgerPhone(tester, v);
    await editRow(tester, 'Greenfield Market');
    await revealIn(tester, find.widgetWithText(TextFormField, 'Note'));
    await tester.enterText(find.widgetWithText(TextFormField, 'Note'), 'weekly shop');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));
    // Back to the top of the sheet, where the refusal is.
    await tester.drag(find.byType(Scrollable).last, const Offset(0, 3000));
    await settle(tester);
    return phone;
  }),

  Scenario('transaction-add', everyWay, (tester, v) async {
    final phone = await ledgerPhone(tester, v);
    await addSpending(tester);
    return phone;
  }),

  Scenario('transfer-add', bothThemes, (tester, v) async {
    final phone = await ledgerPhone(tester, v);
    await moreAction(tester, 'Move money');
    return phone;
  }),

  Scenario('transfer-edit-cross-currency', bothThemes, (tester, v) async {
    final phone = await ledgerPhone(tester, v, state: 'crossed');
    // One row for both legs, unfiltered; its sheet offers Edit.
    await tapVisible(tester, find.textContaining('Moved to').first);
    await inSheet(tester, 'Edit');
    return phone;
  }),

  Scenario('pair', bothThemes, (tester, v) async {
    final phone = await ledgerPhone(tester, v);
    await openRow(tester, 'Corner Kitchen');
    await inSheet(tester, 'This is a transfer…');
    return phone;
  }),

  Scenario('devices', everyWay, (tester, v) async {
    final phone = await signedInPhone(tester, v);
    await tapText(tester, 'More');
    await tapText(tester, 'Devices');
    return phone;
  }),

  Scenario('devices-household', everyWay, (tester, v) async {
    final phone = await signedInPhone(tester, v);
    await tapText(tester, 'More');
    await tapText(tester, 'Devices');
    await revealIn(tester, find.text('Alan'));
    return phone;
  }),

  Scenario('more', everyWay, (tester, v) async {
    final phone = await signedInPhone(tester, v);
    await tapText(tester, 'More');
    return phone;
  }),
];

/// A server whose certificate this phone does not trust: the handshake fails before HTTP.
final class _UntrustedCertificate implements HttpClientAdapter {
  const _UntrustedCertificate();

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) => throw DioException(
    requestOptions: options,
    error: const HandshakeException(
      'Handshake error in client',
      OSError('CERTIFICATE_VERIFY_FAILED: unable to get local issuer certificate'),
    ),
  );

  @override
  void close({bool force = false}) {}
}

/// The first setup step, filled with the demo owner as the web's capture fills it.
Future<void> fillSetupYou(WidgetTester tester) async {
  await tester.enterText(find.widgetWithText(TextFormField, 'Your name'), 'Ada Rivera');
  await tester.enterText(find.widgetWithText(TextFormField, 'Email address'), 'ada@example.com');
  await tester.enterText(find.widgetWithText(TextFormField, 'Password'), 'correct-horse-battery');
}
