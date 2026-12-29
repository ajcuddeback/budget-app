import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/splits_shape.dart';

/// Insights' **Tag** choice (transactions.md rule 22, UI): both reports are asked again with the
/// tag's id, and then count only its rows. The reports' bodies are the ones DemoFixtureIT recorded
/// for the untagged question: what is asserted is the question, not the figures.
void main() {
  final l = AppLocalizationsEn();
  const income = '/api/reports/income-and-spending?from=2025-09&to=2026-08';
  const where = '/api/reports/spending-by-category?from=2026-07&to=2026-07';

  Future<(FixtureServer, List<String>)> open(WidgetTester tester, {bool supported = true}) async {
    final tagged = <String>[];
    final server = FixtureServer.load('insights', state: 'demo')
      ..intercept = ((method, uri, body) {
        if (method == 'GET' && uri.queryParameters.containsKey('tagId')) {
          tagged.add('${uri.path}?${uri.query}');
          final untagged = Uri(
            path: uri.path,
            queryParameters: {...uri.queryParameters}..remove('tagId'),
          );
          return (
            status: 200,
            body: fixtureBody('insights', state: 'demo', path: untagged.toString()),
          );
        }
        return supported ? tagsAnswer(method, uri) : null;
      });
    await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
    await tester.tap(find.text('More'));
    await settle(tester);
    await tapVisible(tester, find.text('Insights'));
    return (server, tagged);
  }

  testWidgets('choosing a tag asks both reports for it, and says only it is counted', (
    tester,
  ) async {
    final (_, tagged) = await open(tester);

    await tapVisible(
      tester,
      find.widgetWithText(DropdownButtonFormField<String?>, l.insights_tag_label),
    );
    await tester.tap(find.text('vacation-2027').last);
    await settle(tester);

    expect(tagged, containsAll(['$income&tagId=tag-1', '$where&tagId=tag-1']));
    expect(find.text(l.insights_tag_note('vacation-2027')), findsOneWidget);
    expect(find.text('Coming in and going out'), findsOneWidget);
  });

  testWidgets('All tags goes back to every transaction', (tester) async {
    final (server, tagged) = await open(tester);
    await tapVisible(
      tester,
      find.widgetWithText(DropdownButtonFormField<String?>, l.insights_tag_label),
    );
    await tester.tap(find.text('vacation-2027').last);
    await settle(tester);
    await tapVisible(
      tester,
      find.widgetWithText(DropdownButtonFormField<String?>, l.insights_tag_label),
    );
    await tester.tap(find.text(l.insights_tag_all).last);
    await settle(tester);

    expect(find.text(l.insights_tag_note('vacation-2027')), findsNothing);
    expect(server.served.where((s) => s.startsWith('GET $income')), isNotEmpty);
    expect(tagged.where((s) => !s.contains('tagId=tag-1')), isEmpty);
  });

  testWidgets('a server a release behind: no Tag choice, and no tagId is ever sent', (
    tester,
  ) async {
    final (_, tagged) = await open(tester, supported: false);

    expect(find.text(l.insights_tag_label), findsNothing);
    expect(tagged, isEmpty);
  });
}
