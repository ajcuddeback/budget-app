import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/balance_correction_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// A balance correction in the ledger (accounts.md, #133): a row that reads **Balance correction**,
/// never needs a category, and offers only its note and Delete. The ledger is the demo's recording
/// with the correction put first by hand.
void main() {
  final l = AppLocalizationsEn();

  group('the model', () {
    final plain = Map<String, Object?>.from(correctionRow())..remove('balanceCorrection');

    test('reads balanceCorrection when present', () {
      final t = Transaction.fromJson(correctionRow());

      expect(t.balanceCorrection, isTrue);
      expect(t.needsCategory, isFalse, reason: 'no category, and never needs one');
      expect(t.canPutInEnvelope('USD'), isFalse);
      expect(t.canLinkToPlan('USD'), isFalse);
    });

    test('a missing field is an ordinary row (an older server)', () {
      final t = Transaction.fromJson(plain);

      expect(t.balanceCorrection, isFalse);
      expect(t.needsCategory, isTrue);
    });

    test('false is false', () {
      expect(
        Transaction.fromJson({...plain, 'balanceCorrection': false}).balanceCorrection,
        isFalse,
      );
    });
  });

  Future<FixtureServer> open(
    WidgetTester tester, {
    String who = 'owner',
    double textScale = 1,
    HistoryAnswer? Function(String, Uri, Object?)? answer,
  }) async {
    final server = FixtureServer.load('demo', state: 'demo')
      ..transform = ((path, body) => withCorrection(path, body, note: 'Bank statement'))
      ..intercept = ((method, uri, body) => answer?.call(method, uri, body));
    await pumpApp(tester, TestPhone(server: server)..signedIn(who), textScale: textScale);
    await openTab(tester, 'Transactions');
    return server;
  }

  testWidgets('the row says Balance correction, with the hint, and no Needs a category', (
    tester,
  ) async {
    await open(tester);

    expect(find.text(l.transactions_balanceCorrection), findsOneWidget);
    expect(find.textContaining(l.transactions_balanceCorrectionHint), findsOneWidget);
    expect(find.text('Bank statement'), findsOneWidget);
    expect(find.text(l.transactions_noPayee), findsNothing);
    // Scoped to the correction's own row: the demo's other rows may still need a category.
    expect(
      find.descendant(
        of: find.ancestor(
          of: find.text(l.transactions_balanceCorrection),
          matching: find.byType(InkWell),
        ),
        matching: find.text(l.transactions_needsCategory),
      ),
      findsNothing,
    );
  });

  testWidgets('the row offers only Edit (the note) and Delete', (tester) async {
    await open(tester);

    await tapVisible(tester, find.text(l.transactions_balanceCorrection));

    expect(find.text(l.common_edit), findsOneWidget);
    expect(find.text(l.common_delete), findsOneWidget);
    expect(find.text(l.transactions_categorise), findsNothing);
    expect(find.text(l.transactions_putInEnvelope), findsNothing);
    expect(find.text(l.transactions_pair), findsNothing);
    expect(find.text(l.transactions_split), findsNothing);
    expect(find.textContaining('bill', findRichText: true), findsNothing);
  });

  testWidgets('Edit opens a note-only sheet, and saving sends just the note and version', (
    tester,
  ) async {
    final bodies = <Object?>[];
    await open(
      tester,
      answer: (method, uri, body) {
        if (method != 'PATCH') return null;
        bodies.add(body);
        return (status: 200, body: correctionRow(note: 'New'));
      },
    );
    await tapVisible(tester, find.text(l.transactions_balanceCorrection));
    await tapVisible(tester, find.text(l.common_edit));

    expect(find.widgetWithText(TextFormField, l.transactions_note), findsOneWidget);
    expect(find.widgetWithText(TextFormField, 'Amount'), findsNothing);
    expect(find.widgetWithText(TextFormField, 'Who it was with'), findsNothing);

    await tester.enterText(find.widgetWithText(TextFormField, l.transactions_note), ' New ');
    await tapVisible(tester, find.widgetWithText(FilledButton, l.common_save));

    expect(bodies, [
      {'version': 0, 'note': 'New'},
    ]);
    expect(find.text(l.transactions_updated), findsOneWidget);
  });

  testWidgets('Delete asks first, then deletes the correction row only', (tester) async {
    final deleted = <String>[];
    await open(
      tester,
      answer: (method, uri, body) {
        if (method != 'DELETE') return null;
        deleted.add(uri.path);
        return (status: 204, body: null);
      },
    );
    await tapVisible(tester, find.text(l.transactions_balanceCorrection));
    await tapVisible(tester, find.text(l.common_delete));
    await tapVisible(tester, find.text(l.common_delete).last);

    expect(deleted, ['/api/transactions/$correctionId']);
  });

  testWidgets('large text: the row grows and keeps its label', (tester) async {
    await open(tester, textScale: 2);

    expect(find.text(l.transactions_balanceCorrection), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
