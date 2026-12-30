import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/core/platform/shared_file.dart';
import 'package:nightjar/features/import/data/imports_repository.dart';
import 'package:nightjar/features/import/data/statement_file.dart';
import 'package:nightjar/shared/widgets/bo_icon.dart';

import '../features/import/import_test.dart' show FakePicker, recordedFile;
import '../support/fake_shared_file.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/import_questions_shape.dart';
import 'golden_harness.dart';

/// Import a statement, from the exchanges the real API recorded (MobileWeeklyFixtureIT), with the
/// platform picker stood in for. The questions of #57 and #65 (Same one, card payments) and the
/// commit that answers them are written by hand (import_questions_shape.dart): the recordings are
/// the older protocol's. `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

Future<TestPhone> _import(
  WidgetTester tester,
  Variant v, {
  String state = 'ready',
  String who = 'owner',
  String? format,
  FixtureServer? server,
  Object? Function(String path, Object? body)? shape,
  bool commits = false,
}) async {
  final served = server ?? FixtureServer.load('import', state: state);
  if (shape != null) served.transform = shape;
  if (commits) ImportCommits(served);
  final phone = TestPhone(server: served)..signedIn(who);
  await pumpApp(
    tester,
    phone,
    themeMode: v.dark ? ThemeMode.dark : ThemeMode.light,
    direction: v.rtl ? TextDirection.rtl : null,
    textScale: v.textScale,
    overrides: [
      if (format != null)
        statementPickerProvider.overrideWithValue(
          FakePicker(
            PickedStatement(
              bytes: recordedFile(format),
              name: format == 'CSV' ? 'export.csv' : 'aug.ofx',
            ),
          ),
        ),
    ],
  );
  await openTab(tester, 'More');
  await tapVisible(tester, find.byWidgetPredicate((w) => w is BoIcon && w.icon == BoIcons.upload));
  return phone;
}

Future<void> _pickAndPreview(WidgetTester tester) async {
  await tapVisible(tester, find.text('Choose an account'));
  await tapVisible(tester, find.text('Everyday Checking •4417').last);
  await tapVisible(tester, find.text('Choose a file'));
  await tapVisible(tester, find.text('Preview the import'));
}

Future<void> _show(WidgetTester tester, Finder target) async {
  await revealIn(tester, target);
  await tester.drag(target, const Offset(0, 300));
  await settle(tester);
}

/// The Travel Card's page with its import rules (#65), by hand: the recordings predate the route.
Future<TestPhone> _cardRules(
  WidgetTester tester,
  Variant v, {
  required List<String> patterns,
  String state = 'card',
  String who = 'owner',
}) async {
  final server = FixtureServer.load('cards', state: state)
    ..cardRules = (method, accountId, ruleId, body) => (
      status: 200,
      body: {
        'content': [
          for (final (i, pattern) in patterns.indexed)
            {
              'id': 'r-$i',
              'cardAccountId': accountId,
              'pattern': pattern,
              'createdAt': '2026-08-1${i + 1}T12:00:00Z',
            },
        ],
        'page': 0,
        'size': 200,
        'totalElements': patterns.length,
        'totalPages': 1,
      },
    );
  final phone = TestPhone(server: server)..signedIn(who);
  await pumpPhone(tester, v, phone);
  await tapVisible(tester, find.text('Accounts').last);
  await showAccountsTab(tester, 'Credit cards');
  await tapVisible(tester, find.text('Travel Card •8820').last);
  if (who != 'viewer') await tapVisible(tester, find.text('Open the card').last);
  await revealIn(tester, find.text('Import rules'));
  await tester.drag(find.byType(Scrollable).last, const Offset(0, -330));
  await settle(tester);
  return phone;
}

/// A statement shared from another app (#119): the app opens on Import with the file loaded.
Future<TestPhone> _shared(WidgetTester tester, Variant v, SharedArrival arrival) async {
  final phone = TestPhone(server: FixtureServer.load('import', state: 'ready'))..signedIn('owner');
  await pumpApp(
    tester,
    phone,
    themeMode: v.dark ? ThemeMode.dark : ThemeMode.light,
    direction: v.rtl ? TextDirection.rtl : null,
    textScale: v.textScale,
    overrides: [sharedFilePlatformProvider.overrideWithValue(FakeSharedFilePlatform(arrival))],
  );
  await settle(tester);
  return phone;
}

final List<Scenario> scenarios = [
  const Scenario('import', everyWay, _import),

  // Opened from another app's share sheet: the file is loaded, the account is still to choose.
  Scenario(
    'import-shared',
    bothThemes,
    (tester, v) => _shared(tester, v, sharedStatement(recordedFile('CSV'), name: 'export.csv')),
  ),

  // The same share, too large: the message, and no file.
  Scenario(
    'import-shared-too-large',
    bothThemes,
    (tester, v) => _shared(tester, v, const SharedFileRefused(SharedFileProblem.tooLarge)),
  ),

  Scenario('import-chosen', bothThemes, (tester, v) async {
    final phone = await _import(tester, v, format: 'OFX');
    await tapVisible(tester, find.text('Choose an account'));
    await tapVisible(tester, find.text('Everyday Checking •4417').last);
    await tapVisible(tester, find.text('Choose a file'));
    return phone;
  }),

  Scenario('import-preview', everyWay, (tester, v) async {
    final phone = await _import(tester, v, format: 'OFX');
    await _pickAndPreview(tester);
    await _show(tester, find.text('What will be added'));
    return phone;
  }),

  Scenario('import-preview-attention', bothThemes, (tester, v) async {
    final phone = await _import(tester, v, format: 'OFX');
    await _pickAndPreview(tester);
    await tapVisible(tester, find.text('Same one'));
    await _show(tester, find.text('Needs a look'));
    return phone;
  }),

  // #57: Skip is chosen, Same one is offered.
  Scenario('import-same-one', bothThemes, (tester, v) async {
    final phone = await _import(tester, v, format: 'OFX');
    await _pickAndPreview(tester);
    await _show(tester, find.text('Same one?').first);
    return phone;
  }),

  // #57: the recorded row came from a statement, so Same one is not offered.
  Scenario('import-same-one-not-offered', bothThemes, (tester, v) async {
    final phone = await _import(tester, v, format: 'OFX', shape: previewWith(sameOffered: false));
    await _pickAndPreview(tester);
    await tapVisible(tester, find.text('New one'));
    await _show(tester, find.text('Same one?').first);
    return phone;
  }),

  // #65: a suggested card, pre-selected; a card with its own matching row, so "same payment?".
  Scenario('import-cards', bothThemes, (tester, v) async {
    final phone = await _import(
      tester,
      v,
      format: 'OFX',
      shape: previewWith(
        cardPayments: [
          bankCardRow(row: 3, amount: '-300.0000', suggested: 'acc-visa'),
          bankCardRow(row: 4, amount: '-85.2000', payee: 'NORTHBANK CRCARDPMT'),
        ],
        truncated: true,
      ),
    );
    await _pickAndPreview(tester);
    await _show(tester, find.text('Card payments'));
    return phone;
  }),

  // #65: a question with no suggestion holds the commit, and the notice about the cut-off list.
  Scenario('import-cards-unresolved', bothThemes, (tester, v) async {
    final phone = await _import(
      tester,
      v,
      format: 'OFX',
      shape: previewWith(
        cardPayments: [bankCardRow(row: 4, amount: '-85.2000', payee: 'NORTHBANK CRCARDPMT')],
        truncated: true,
      ),
    );
    await _pickAndPreview(tester);
    await _show(tester, find.text('Answer 1 more to import.'));
    return phone;
  }),

  // #65: a split being filled in: what is left to assign, and the commit waiting.
  Scenario('import-cards-split', bothThemes, (tester, v) async {
    final phone = await _import(
      tester,
      v,
      format: 'OFX',
      shape: previewWith(
        cardPayments: [bankCardRow(row: 3, amount: '-300.0000', suggested: 'acc-travel-card')],
      ),
    );
    await _pickAndPreview(tester);
    await tapVisible(tester, find.text('Split across cards'));
    await tester.enterText(find.widgetWithText(TextField, 'Amount for part 1'), '120.50');
    await tester.pump();
    await _show(tester, find.text('Split across cards'));
    return phone;
  }),

  // #65: a card's own statement asks "same payment?" and nothing else.
  Scenario('import-cards-card-side', bothThemes, (tester, v) async {
    final phone = await _import(
      tester,
      v,
      format: 'OFX',
      shape: previewWith(cardPayments: [cardSideRow(row: 3, amount: '300.0000')]),
    );
    await _pickAndPreview(tester);
    await tapVisible(tester, find.text('Same payment'));
    await _show(tester, find.text('Card payments'));
    return phone;
  }),

  Scenario('import-mapping', bothThemes, (tester, v) async {
    final phone = await _import(tester, v, format: 'CSV');
    await _pickAndPreview(tester);
    await _show(tester, find.text('How to read it'));
    return phone;
  }),

  Scenario('import-done', bothThemes, (tester, v) async {
    final phone = await _import(tester, v, format: 'OFX', commits: true);
    await _pickAndPreview(tester);
    await tapVisible(tester, find.text('New one'));
    await tapVisible(tester, find.text('Import 4 transactions into Everyday Checking •4417'));
    await tester.drag(find.text('Import a statement').first, const Offset(0, 3000));
    await settle(tester);
    return phone;
  }),

  // #57 and #65: a statement that matched a row and recorded card payments says so.
  Scenario('import-done-counts', bothThemes, (tester, v) async {
    final server = FixtureServer.load('import', state: 'ready')
      ..transform = previewWith(
        cardPayments: [bankCardRow(row: 3, amount: '-300.0000', suggested: 'acc-travel-card')],
      );
    ImportCommits(
      server,
      batch: {
        ...recordedBody(state: 'ready', method: 'POST', path: '/api/imports')! as JsonMap,
        'adopted': 1,
        'cardPayments': 2,
      },
    );
    final phone = await _import(tester, v, format: 'OFX', server: server);
    await _pickAndPreview(tester);
    await tapVisible(tester, find.text('Same one'));
    await tapVisible(tester, find.text('Import 3 transactions into Everyday Checking •4417'));
    await tester.drag(find.byType(Scrollable).last, const Offset(0, 3000));
    await settle(tester);
    return phone;
  }),

  // #65: undoing is refused because a card payment it wrote has since paid other items.
  Scenario('import-undo-blocked', bothThemes, (tester, v) async {
    final server = FixtureServer.load('import', state: 'ready');
    ImportCommits(server, undoStatus: 409);
    final phone = await _import(tester, v, format: 'OFX', server: server);
    await _pickAndPreview(tester);
    await tapVisible(tester, find.text('Import 3 transactions into Everyday Checking •4417'));
    await tapVisible(tester, find.text('Undo this import').first);
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Undo this import').last);
    await tester.drag(find.text('Import a statement').first, const Offset(0, 3000));
    await settle(tester);
    return phone;
  }),

  Scenario('import-history', bothThemes, (tester, v) async {
    final phone = await _import(tester, v, state: 'imported');
    await _show(tester, find.text('Recent imports'));
    return phone;
  }),

  Scenario('import-stale', bothThemes, (tester, v) async {
    final server = FixtureServer.load('import', state: 'undone');
    ImportCommits(server, status: 409, then: 'stale');
    final phone = await _import(tester, v, format: 'OFX', server: server);
    await _pickAndPreview(tester);
    await tapVisible(tester, find.text('Import 3 transactions into Everyday Checking •4417'));
    await _show(tester, find.text('What will be added'));
    return phone;
  }),

  Scenario('import-viewer', bothThemes, (tester, v) {
    return _import(tester, v, state: 'viewer', who: 'viewer');
  }),

  Scenario('import-offline-stale', bothThemes, (tester, v) async {
    final phone = await _import(tester, v, state: 'imported');
    (phone.server as FixtureServer).offline = true;
    phone.now = demoNow.add(const Duration(hours: 2));
    final container = ProviderScope.containerOf(tester.element(find.byType(MaterialApp)));
    await tester.runAsync(() => container.read(importHistoryProvider.notifier).refresh());
    await settle(tester);
    return phone;
  }),

  Scenario('import-error', bothThemes, (tester, v) {
    final server = FixtureServer.load('import', state: 'ready')
      ..offlineAfter = 'GET /api/transactions';
    return _import(tester, v, server: server);
  }),

  // #65: the card's page lists what an import has learned, each with Remove.
  Scenario('card-import-rules', bothThemes, (tester, v) {
    return _cardRules(tester, v, patterns: ['CITI EPAYMENT', 'NORTHBANK CRCARDPMT']);
  }),

  Scenario('card-import-rules-empty', bothThemes, (tester, v) {
    return _cardRules(tester, v, patterns: []);
  }),

  // A viewer reads the rules and is offered no Remove.
  Scenario('card-import-rules-viewer', bothThemes, (tester, v) {
    return _cardRules(tester, v, patterns: ['CITI EPAYMENT'], state: 'card-viewer', who: 'viewer');
  }),
];
