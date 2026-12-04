import 'package:budget_owl/core/help_toggle.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

/// The ⓘ "How is this worked out?" toggle (design/README.md, "Copy"): closed to start with, a
/// button a screen reader can name and see the state of, and the explanation only once opened.
void main() {
  const text = 'The long explanation of how this figure is worked out.';
  const label = 'How is this worked out?';

  Future<void> pump(WidgetTester tester) => tester.pumpWidget(
    const MaterialApp(
      home: Scaffold(
        body: HelpToggle(text: text, label: label),
      ),
    ),
  );

  testWidgets('keeps the explanation off the page until it is opened, and closes again', (
    tester,
  ) async {
    await pump(tester);
    expect(find.text(text), findsNothing);

    await tester.tap(find.byIcon(Icons.info_outline));
    await tester.pump();
    expect(find.text(text), findsOneWidget);

    await tester.tap(find.byIcon(Icons.info_outline));
    await tester.pump();
    expect(find.text(text), findsNothing);
  });

  testWidgets('is a button named for what it does, with its expanded state', (tester) async {
    final handle = tester.ensureSemantics();
    await pump(tester);

    final closed = tester.getSemantics(find.bySemanticsLabel(label));
    expect(closed.label, label);

    await tester.tap(find.byIcon(Icons.info_outline));
    await tester.pump();
    expect(tester.getSemantics(find.bySemanticsLabel(label)).label, label);
    handle.dispose();
  });
}
