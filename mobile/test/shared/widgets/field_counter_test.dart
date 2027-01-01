import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';

import 'component_harness.dart';

/// The "78/80" counter is drawn only as the text nears the limit, and the limit is still kept.
void main() {
  Future<TextEditingController> field(WidgetTester tester, int maxLength) async {
    final controller = TextEditingController();
    addTearDown(controller.dispose);
    await pumpComponent(
      tester,
      TextFormField(
        controller: controller,
        maxLength: maxLength,
        buildCounter: nearLimitCounter,
        decoration: const InputDecoration(labelText: 'Name'),
      ),
    );
    return controller;
  }

  testWidgets('an empty or short entry shows no counter', (tester) async {
    await field(tester, 80);
    expect(find.text('0/80'), findsNothing);

    await tester.enterText(find.byType(TextFormField), 'a' * 69);
    await tester.pump();
    expect(find.text('69/80'), findsNothing);
  });

  testWidgets('within ten characters of the limit it says how many, and read as what is left', (
    tester,
  ) async {
    await field(tester, 80);
    await tester.enterText(find.byType(TextFormField), 'a' * 70);
    await tester.pump();
    expect(find.text('70/80'), findsOneWidget);
    expect(find.bySemanticsLabel('10 characters remaining'), findsOneWidget);
  });

  testWidgets('still stops at the limit', (tester) async {
    final controller = await field(tester, 80);
    await tester.enterText(find.byType(TextFormField), 'a' * 90);
    await tester.pump();
    expect(controller.text, hasLength(80));
    expect(find.text('80/80'), findsOneWidget);
  });

  testWidgets('a short field, a currency or the last four digits, is never counted', (
    tester,
  ) async {
    final controller = await field(tester, 4);
    expect(find.text('0/4'), findsNothing);
    await tester.enterText(find.byType(TextFormField), '441799');
    await tester.pump();
    expect(controller.text, '4417');
    expect(find.text('4/4'), findsNothing);
  });
}
