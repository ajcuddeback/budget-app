import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/pay_link.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

/// "Pay at tesla.com ↗" (bills-and-income.md, "Where to pay"): the host as its text, and the
/// address handed to the phone's own browser, never anything but http or https.
void main() {
  Future<List<Uri>> pump(WidgetTester tester, String url) async {
    final opened = <Uri>[];
    await tester.pumpWidget(
      ProviderScope(
        overrides: [payLinkOpenerProvider.overrideWithValue((uri) async => opened.add(uri))],
        child: MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: Scaffold(
            body: PayLink(url: url, host: 'tesla.com'),
          ),
        ),
      ),
    );
    return opened;
  }

  testWidgets('shows the host and opens the address outside the app', (tester) async {
    final opened = await pump(tester, 'https://www.tesla.com/pay');

    await tester.tap(find.text('Pay at tesla.com ↗'));

    expect(opened, [Uri.parse('https://www.tesla.com/pay')]);
  });

  testWidgets('shows nothing for an address that is not http or https', (tester) async {
    for (final url in ['javascript:alert(1)', 'data:text/html,hi', 'file:///etc/passwd', 'x']) {
      await pump(tester, url);
      expect(find.byType(TextButton), findsNothing, reason: url);
    }
  });

  test('the field accepts only an http or https address with a host', () {
    expect(payLinkUri('https://tesla.com'), isNotNull);
    expect(payLinkUri('http://nas.local'), isNotNull);
    expect(payLinkUri('javascript:alert(1)'), isNull);
    expect(payLinkUri('tesla.com'), isNull);
    expect(payLinkUri(null), isNull);
  });
}
