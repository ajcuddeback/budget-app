import 'package:budget_owl/shared/widgets/grouped_row.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

void main() {
  Future<void> pump(WidgetTester tester, String note) => tester.pumpWidget(
    MaterialApp(
      home: Scaffold(
        body: Center(
          child: SizedBox(
            width: 360,
            child: WordsBesideFigure(
              words: const Text('Every other Wednesday, counting from Dec 9, 2026', key: Key('w')),
              figure: Text(note, key: const Key('f')),
            ),
          ),
        ),
      ),
    ),
  );

  testWidgets('a long note under an amount wraps instead of squeezing the words', (tester) async {
    await pump(tester, r'Each time $1,536.00 to $1,920.00 and then some more words');

    expect(tester.getSize(find.byKey(const Key('f'))).width, lessThanOrEqualTo(360 * 0.45));
    expect(tester.getSize(find.byKey(const Key('w'))).width, greaterThan(360 * 0.5));
  });

  testWidgets('a short figure takes only what it needs', (tester) async {
    await pump(tester, r'$12.00');

    expect(tester.getSize(find.byKey(const Key('w'))).width, greaterThan(360 * 0.7));
  });
}
