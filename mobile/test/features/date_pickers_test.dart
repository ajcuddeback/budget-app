import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/requests.dart';
import 'package:budget_owl/features/bills/presentation/schedule_fields.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';

/// A date picker with nothing chosen opens on the app's today (`clockProvider`), never the
/// device's, so a phone whose clock is set elsewhere — and every test — sees the same month.
void main() {
  final l = AppLocalizationsEn();
  final elsewhere = DateTime.utc(2031, 3, 15, 12);

  testWidgets("the schedule editor's first payment opens on the app's today", (tester) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [clockProvider.overrideWithValue(() => elsewhere)],
        child: MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: Scaffold(
            body: ScheduleFields(
              heading: 'When it is due',
              firstPayment: true,
              value: const ScheduleForm(kind: ScheduleKind.fortnightly),
              onChanged: (_) {},
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.text(l.bills_firstPayment));
    await tester.pumpAndSettle();

    expect(find.byType(DatePickerDialog), findsOneWidget);
    expect(find.text('March 2031'), findsOneWidget);
  });

  testWidgets("the ledger's date filters open on the app's today", (tester) async {
    // The demo's day, which the recorded fixtures stand on; the device's own date is later.
    final phone = TestPhone(server: FixtureServer.load('demo', state: 'demo'))..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'Transactions');
    // Any time first: the ledger otherwise opens on this month, and From would open on its 1st.
    await tapVisible(tester, find.widgetWithText(ActionChip, 'August 2026'));
    await tapVisible(tester, find.text(l.transactions_filter_anyTime).last);
    await tapVisible(tester, find.widgetWithText(ActionChip, l.transactions_filter_more));

    await tapVisible(tester, find.text(l.transactions_from));

    expect(find.byType(DatePickerDialog), findsOneWidget);
    expect(find.text('August 2026'), findsOneWidget);
  });
}
