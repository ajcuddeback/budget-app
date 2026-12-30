import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/investment_shape.dart';
import '../../support/ledger.dart';

/// A ledger row filed as money moved to or from an investment (#161), from the row's detail sheet.
/// The ledger is the plans recording with one row put first by hand.
void main() {
  final l = AppLocalizationsEn();
  const rowId = 'row-riverbank-1';

  Map<String, Object?> riverbankRow({
    Map<String, Object?>? investment,
    String amount = '-500.0000',
  }) => {
    'id': rowId,
    'accountId': 'acc-0001',
    'accountName': 'Everyday Checking',
    'date': '2026-08-20',
    'amount': amount,
    'currency': 'USD',
    'payeeId': null,
    'payeeName': 'RIVERBANK INVEST',
    'categoryId': null,
    'categoryName': null,
    'categoryParentName': null,
    'note': null,
    'status': 'CLEARED',
    'transferGroupId': null,
    'transfer': false,
    'envelope': null,
    'bill': null,
    'cardItem': null,
    'cardCharge': null,
    'createdAt': '2026-08-20T12:00:00Z',
    'updatedAt': '2026-08-20T12:00:00Z',
    'version': 0,
    'goal': null,
    'income': null,
    'planLink': null,
    'investment': investment,
  };

  const filed = {
    'assetId': InvestmentFake.id,
    'name': 'Retirement brokerage',
    'moveId': 'mov-1',
    'kind': 'CONTRIBUTION',
    'recordedTransaction': false,
  };

  group('the model', () {
    test('a filed row needs no category and takes no other plan link', () {
      final t = Transaction.fromJson(riverbankRow(investment: filed));

      expect(t.investment!.name, 'Retirement brokerage');
      expect(t.investment!.contribution, isTrue);
      expect(t.needsCategory, isFalse);
      expect(t.canPutInEnvelope('USD'), isFalse);
      expect(t.canLinkToPlan('USD'), isFalse);
      expect(t.canMoveToInvestment, isFalse);
    });

    test('a row from an older server is an ordinary one', () {
      final t = Transaction.fromJson(riverbankRow()..remove('investment'));

      expect(t.investment, isNull);
      expect(t.needsCategory, isTrue);
      expect(t.canMoveToInvestment, isTrue);
    });
  });

  Future<List<(String, Object?)>> open(
    WidgetTester tester, {
    Map<String, Object?>? investment,
    String who = 'owner',
  }) async {
    final writes = <(String, Object?)>[];
    final fake = InvestmentFake();
    final assets = fake.assets();
    final server = FixtureServer.load('assets', state: who == 'viewer' ? 'viewer' : 'plans')
      ..transform = ((path, body) {
        if (path == '/api/transactions' && body is Map) {
          final page = body as JsonMap;
          return {
            ...page,
            'content': [riverbankRow(investment: investment), ...page['content']! as List<Object?>],
          };
        }
        return assets(path, body);
      })
      ..intercept = ((method, uri, body) {
        if (!uri.path.endsWith('/investment-move')) return null;
        writes.add(('$method ${uri.path}', body));
        return method == 'DELETE'
            ? (status: 204, body: null)
            : (status: 200, body: <String, Object?>{'id': 'mov-new'});
      });
    await pumpApp(tester, TestPhone(server: server)..signedIn(who));
    await openTab(tester, 'Transactions');
    return writes;
  }

  testWidgets('money out offers Moved to an investment, and saving files the row', (tester) async {
    final writes = await open(tester);

    await openRow(tester, 'RIVERBANK INVEST');
    await inSheet(tester, l.moves_field_movedTo);
    await tapVisible(tester, find.text(l.moves_sheet_chooseInvestment));
    await tapVisible(tester, find.text('Retirement brokerage').last);
    await tapVisible(tester, find.widgetWithText(FilledButton, l.common_save));

    expect(writes.single.$1, 'PUT /api/transactions/$rowId/investment-move');
    expect(writes.single.$2, {'assetId': InvestmentFake.id});
    expect(find.text(l.moves_filed), findsOneWidget);
  });

  testWidgets('a filed row says where it went and offers Not an investment move', (tester) async {
    final writes = await open(tester, investment: filed);

    // The row's one chip.
    expect(find.text(l.moves_row_movedTo('Retirement brokerage')), findsOneWidget);
    await openRow(tester, 'RIVERBANK INVEST');
    expect(inDetail(find.text(l.moves_field_movedTo)), findsNothing);
    // Money moved needs no category: no What was it?.
    expect(inDetail(find.text(l.transactions_panel_whatWasIt)), findsNothing);
    await inSheet(tester, l.moves_notAMove);

    expect(writes.single.$1, 'DELETE /api/transactions/$rowId/investment-move');
  });

  testWidgets('a row Add money wrote is undone from the investment, not here', (tester) async {
    await open(tester, investment: {...filed, 'recordedTransaction': true});

    await openRow(tester, 'RIVERBANK INVEST');
    expect(inDetail(find.text(l.moves_row_movedTo('Retirement brokerage'))), findsOneWidget);
    expect(inDetail(find.text(l.moves_notAMove)), findsNothing);
    expect(inDetail(find.text(l.moves_field_recorded)), findsOneWidget);
    // Said, not offered: nothing there to press.
    expect(
      find.ancestor(
        of: inDetail(find.text(l.moves_field_recorded)),
        matching: find.byType(InkWell),
      ),
      findsNothing,
    );
  });

  testWidgets('a VIEWER sees where it went and is offered no way out', (tester) async {
    await open(tester, investment: filed, who: 'viewer');

    await openRow(tester, 'RIVERBANK INVEST');
    expect(inDetail(find.text(l.moves_row_movedTo('Retirement brokerage'))), findsOneWidget);
    expect(inDetail(find.text(l.moves_notAMove)), findsNothing);
  });
}
