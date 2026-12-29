import 'package:budget_owl/features/transactions/presentation/transaction_detail_sheet.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/ledger.dart';
import '../../support/splits_shape.dart';

/// Splits and tags on the phone (transactions.md, Splits and tags, UI): the entry form's **Split**
/// and **Tags** (in *Add spending*'s fold), the ledger's split rows and tag chips, the **Tag** filter
/// and its total. The
/// ledger is the demo's recording; the #96 routes and rows are the contract's shapes, by hand.
void main() {
  final l = AppLocalizationsEn();

  /// A #96 server: lists its tags, and answers what [answer] answers.
  Future<FixtureServer> open(
    WidgetTester tester, {
    String who = 'owner',
    String state = 'demo',
    bool supported = true,
    List<Map<String, Object?>> rows = const [],
    double textScale = 1,
    HistoryAnswer? Function(String method, Uri uri, Object? body)? answer,
  }) async {
    final server = FixtureServer.load('demo', state: state)
      ..transform = ((path, body) => rows.isEmpty ? null : withRows(path, body, rows))
      ..intercept = ((method, uri, body) {
        final own = answer?.call(method, uri, body);
        if (own != null) return own;
        return supported ? tagsAnswer(method, uri) : null;
      });
    // The demo opens a new entry on Berlin Savings, in euros. A tall phone, so the whole form is built at once: the sheet is a lazy list, and these tests
    // are about what it holds. The large-text test keeps a real phone's height.
    await pumpApp(
      tester,
      TestPhone(server: server)..signedIn(who),
      textScale: textScale,
      size: textScale > 1 ? const Size(390, 844) : const Size(390, 2400),
    );
    await openTab(tester, 'Transactions');
    return server;
  }

  /// The transaction's amount at 0 (*How much?* on Add spending, *Amount* on an edit); a split's
  /// line n at n ("Amount 1").
  Finder amountField([int index = 0]) {
    if (index > 0) return find.widgetWithText(TextFormField, l.transactions_splitAmount('$index'));
    final adding = find.widgetWithText(TextFormField, l.transactions_add_howMuch);
    return adding.evaluate().isNotEmpty
        ? adding
        : find.widgetWithText(TextFormField, l.transactions_amount);
  }

  Finder saveButton() => find.widgetWithText(FilledButton, l.common_save);
  bool saveEnabled(WidgetTester tester) =>
      tester.widget<FilledButton>(saveButton()).onPressed != null;
  Finder splitButton() => find.widgetWithText(OutlinedButton, l.transactions_splitStart);
  Finder tagsField() => find.widgetWithText(TextField, l.transactions_tags);

  /// Add spending, with its fold open: Split and Tags are in it.
  Future<void> openAdd(WidgetTester tester) async {
    await addSpending(tester);
    await openAddMore(tester);
  }

  Future<void> type(WidgetTester tester, Finder field, String text) async {
    await revealIn(tester, field);
    await tester.enterText(field, text);
    await tester.pump();
  }

  Future<void> chooseLineCategory(WidgetTester tester, int line, String name) async {
    final dropdowns = find.byType(DropdownButtonFormField<String?>);
    // The account picker is a String dropdown, not String?: the lines' are the String? ones.
    await tapVisible(tester, dropdowns.at(line));
    await tester.tap(find.text(name).last);
    await settle(tester);
  }

  HistoryAnswer created(Object? body) => (status: 201, body: plainRow());

  group('the entry form', () {
    testWidgets('a server a release behind: no Split and no Tags, so nothing is sent it refuses', (
      tester,
    ) async {
      await open(tester, supported: false);
      await openAdd(tester);

      expect(splitButton(), findsNothing);
      expect(tagsField(), findsNothing);
      expect(
        find.widgetWithText(DropdownButtonFormField<String?>, l.transactions_category),
        findsOneWidget,
      );
    });

    testWidgets(
      'Split opens two lines; Left to split moves live, and Save waits until it adds up',
      (tester) async {
        await open(tester);
        await openAdd(tester);
        await type(tester, amountField(), '100');

        await tapVisible(tester, splitButton());

        expect(find.text(l.transactions_splitLegend), findsOneWidget);
        expect(amountField(2), findsOneWidget);
        expect(amountField(3), findsNothing, reason: 'two lines to start');
        expect(find.text(l.transactions_splitUnknown), findsOneWidget);
        expect(saveEnabled(tester), isFalse);

        await type(tester, amountField(1), '60');
        await type(tester, amountField(2), '15.5');
        expect(find.text('${l.transactions_splitLeft} €24.50'), findsOneWidget);
        expect(saveEnabled(tester), isFalse);

        await type(tester, amountField(2), '45.5');
        expect(
          find.text('${l.transactions_splitLeft} −\u2060€5.50'),
          findsOneWidget,
          reason: 'over, by 5.50',
        );
        expect(saveEnabled(tester), isFalse);

        await type(tester, amountField(2), '40');
        expect(find.text(l.transactions_splitAddsUp), findsOneWidget);
        expect(saveEnabled(tester), isTrue);

        // A remainder past the currency's decimals is shown exactly, never rounded to a zero.
        await type(tester, amountField(2), '39.9999');
        expect(find.text('${l.transactions_splitLeft} 0.0001 EUR'), findsOneWidget);
        expect(saveEnabled(tester), isFalse);
        await type(tester, amountField(2), '40');

        // Changing the main amount keeps the lines, and the remainder moves.
        await type(tester, amountField(), '110');
        expect(find.text('${l.transactions_splitLeft} €10.00'), findsOneWidget);
        expect(tester.widget<TextFormField>(amountField(1)).controller!.text, '60');
        expect(saveEnabled(tester), isFalse);
      },
    );

    testWidgets('the first line keeps the category already chosen; saving sends the lines', (
      tester,
    ) async {
      final posted = <Object?>[];
      await open(
        tester,
        answer: (method, uri, body) {
          if (method != 'POST' || uri.path != '/api/transactions') return null;
          posted.add(body);
          return created(body);
        },
      );
      await openAdd(tester);
      await type(tester, amountField(), '120');
      await tapVisible(
        tester,
        find.widgetWithText(DropdownButtonFormField<String?>, l.transactions_category),
      );
      await tester.tap(find.text('Groceries').last);
      await settle(tester);

      await tapVisible(tester, splitButton());
      expect(find.text('Groceries'), findsOneWidget, reason: 'line 1 keeps it');

      await type(tester, amountField(1), '70');
      await type(tester, amountField(2), '50');
      await chooseLineCategory(tester, 1, 'Home');
      await tapVisible(tester, saveButton());

      expect(posted, hasLength(1));
      final body = posted.single! as Map<String, Object?>;
      expect(body.containsKey('categoryId'), isFalse);
      expect(body.containsKey('tags'), isFalse, reason: 'none were added');
      expect(body['splits'], [
        {'categoryId': 'cat-0006', 'amount': '-70'},
        {'categoryId': 'gen-0010', 'amount': '-50'},
      ]);
      expect(find.text(l.transactions_created), findsOneWidget);
    });

    testWidgets('Add a line up to twenty; remove down to two', (tester) async {
      await open(tester);
      await openAdd(tester);
      await type(tester, amountField(), '20');
      await tapVisible(tester, splitButton());

      Finder removes() => find.byWidgetPredicate(
        (w) => w is IconButton && (w.tooltip?.startsWith('Remove line') ?? false),
      );
      bool removable(WidgetTester tester) =>
          tester.widgetList<IconButton>(removes()).every((b) => b.onPressed != null);

      expect(removable(tester), isFalse, reason: 'two is the fewest');

      for (var i = 0; i < 18; i++) {
        await tapVisible(tester, find.text(l.transactions_splitAddLine));
      }
      expect(find.text(l.transactions_splitAddLine), findsNothing);
      await revealIn(tester, find.text(l.transactions_splitMaxLines('20')));
      expect(find.text(l.transactions_splitMaxLines('20')), findsOneWidget);

      await tapVisible(tester, find.byTooltip(l.transactions_splitRemoveLine('20')));
      await revealIn(tester, find.text(l.transactions_splitAddLine));
      expect(find.text(l.transactions_splitAddLine), findsOneWidget);
      expect(removable(tester), isTrue);
    });

    testWidgets("Don't split returns to one category, the first line's", (tester) async {
      await open(tester);
      await openAdd(tester);
      await type(tester, amountField(), '20');
      await tapVisible(tester, splitButton());
      await chooseLineCategory(tester, 0, 'Home');

      await tapVisible(tester, find.text(l.transactions_splitStop));

      expect(find.text(l.transactions_splitLegend), findsNothing);
      expect(amountField(1), findsNothing);
      expect(splitButton(), findsOneWidget);
      expect(find.text('Home'), findsOneWidget);
      expect(saveEnabled(tester), isTrue);
    });

    testWidgets('a refusal that the lines do not add up shows at the top, keeping every field', (
      tester,
    ) async {
      await open(
        tester,
        answer: (method, uri, body) => method == 'POST' && uri.path == '/api/transactions'
            ? problem(422, 'split-sum-mismatch', {'remainder': '-5.0000'})
            : null,
      );
      await openAdd(tester);
      await type(tester, amountField(), '100');
      await tapVisible(tester, splitButton());
      await type(tester, amountField(1), '50');
      await type(tester, amountField(2), '50');
      await tapVisible(tester, saveButton());

      expect(find.text(l.error_split_sum_mismatch), findsOneWidget);
      expect(tester.widget<TextFormField>(amountField(1)).controller!.text, '50');
      expect(tester.widget<TextFormField>(amountField()).controller!.text, '100');
    });

    for (final (reason, text) in [
      ('envelope', l.error_transaction_split_envelope),
      ('cash-back', l.error_transaction_split_cash_back),
      (null, l.error_transaction_split),
    ]) {
      testWidgets('409 transaction-split ${reason ?? 'with no reason'} says why', (tester) async {
        await open(
          tester,
          answer: (method, uri, body) => method == 'POST' && uri.path == '/api/transactions'
              ? problem(409, 'transaction-split', {'reason': ?reason})
              : null,
        );
        await openAdd(tester);
        await type(tester, amountField(), '10');
        await tapVisible(tester, splitButton());
        await type(tester, amountField(1), '4');
        await type(tester, amountField(2), '6');
        await tapVisible(tester, saveButton());

        expect(find.text(text), findsOneWidget);
        expect(
          find.text(l.transactions_splitLegend),
          findsOneWidget,
          reason: 'the form stays as it was',
        );
      });
    }

    testWidgets('large text: the split lines stack and nothing overflows', (tester) async {
      await open(tester, textScale: 2);
      await openAdd(tester);
      await type(tester, amountField(), '10');
      await tapVisible(tester, splitButton());
      await revealIn(tester, find.text(l.transactions_splitAddLine));

      expect(find.text(l.transactions_splitAddLine), findsOneWidget);
      expect(tester.takeException(), isNull);
    });
  });

  group('tags on the form', () {
    testWidgets(
      'Enter or a comma adds a chip; the household’s tags are suggested; Save sends them',
      (tester) async {
        final posted = <Object?>[];
        await open(
          tester,
          answer: (method, uri, body) {
            if (method != 'POST' || uri.path != '/api/transactions') return null;
            posted.add(body);
            return created(body);
          },
        );
        await openAdd(tester);
        await type(tester, amountField(), '12');

        await type(tester, tagsField(), 'trip,');
        expect(find.widgetWithText(InputChip, 'trip'), findsOneWidget);

        await type(tester, tagsField(), 'VAC');
        expect(find.widgetWithText(ActionChip, 'vacation-2027'), findsOneWidget);
        expect(find.widgetWithText(ActionChip, 'reimbursable'), findsNothing);
        await tapVisible(tester, find.widgetWithText(ActionChip, 'vacation-2027'));
        expect(find.widgetWithText(InputChip, 'vacation-2027'), findsOneWidget);

        await type(tester, tagsField(), 'Trip');
        await tester.testTextInput.receiveAction(TextInputAction.done);
        await settle(tester);
        expect(
          find.widgetWithText(InputChip, 'Trip'),
          findsNothing,
          reason: 'trip, in another case',
        );

        // A name left in the box when Save is pressed was meant.
        await type(tester, tagsField(), 'gift');
        await tapVisible(tester, find.byTooltip(l.transactions_tagRemove('trip')));
        await tapVisible(tester, saveButton());

        expect((posted.single! as Map<String, Object?>)['tags'], ['vacation-2027', 'gift']);
      },
    );

    testWidgets('ten is the most: the field says so and takes no more', (tester) async {
      await open(tester);
      await openAdd(tester);
      await type(tester, tagsField(), List.generate(12, (i) => 't$i').join(','));

      expect(find.byType(InputChip), findsNWidgets(10));
      expect(find.text(l.transactions_tagLimit('10')), findsOneWidget);
      expect(tester.widget<TextField>(tagsField()).enabled, isFalse);
    });

    testWidgets('409 tag-limit-reached is said at the top', (tester) async {
      await open(
        tester,
        answer: (method, uri, body) => method == 'POST' && uri.path == '/api/transactions'
            ? problem(409, 'tag-limit-reached')
            : null,
      );
      await openAdd(tester);
      await type(tester, amountField(), '12');
      await type(tester, tagsField(), 'new-one,');
      await tapVisible(tester, saveButton());

      expect(find.text(l.error_tag_limit_reached), findsOneWidget);
      expect(find.widgetWithText(InputChip, 'new-one'), findsOneWidget);
    });
  });

  group('the ledger', () {
    testWidgets('a split row says Split and its line categories, with its tags as chips', (
      tester,
    ) async {
      await open(tester, rows: [splitRow()]);

      // The row's one chip: two names, then how many more.
      expect(find.text(l.transactions_chip_splitMore('Groceries, Home', '1')), findsOneWidget);
      expect(find.widgetWithText(Container, 'vacation-2027'), findsWidgets);
    });

    testWidgets('a split row with a line in Needs a category is fixed by Edit, not What was it?', (
      tester,
    ) async {
      await open(
        tester,
        rows: [
          splitRow(
            lines: [
              splitLine('a', 'cat-0006', 'Groceries', '-100.0000'),
              splitLine('b', null, null, '-20.0000'),
            ],
          ),
        ],
      );
      // The chip names the lines' categories; the line with none is not one.
      expect(find.text(l.transactions_chip_split('Groceries')), findsOneWidget);

      await openRow(tester, 'Harbour Hardware');

      expect(inDetail(find.text(l.transactions_panel_extras)), findsOneWidget);
      expect(inDetail(find.textContaining(l.transactions_panel_parts('2'))), findsOneWidget);
      expect(inDetail(find.text(l.transactions_panel_whatWasIt)), findsNothing);
      expect(inDetail(find.text(l.transactions_panel_putInEnvelope)), findsNothing);
      expect(
        inDetail(find.text(l.transactions_pair)),
        findsNothing,
        reason: 'never half of a transfer',
      );
    });

    testWidgets('an older server’s row (no splits, no tags) reads as it always did', (
      tester,
    ) async {
      await open(tester, supported: false);

      // The demo's first row: no category, so it needs one, and What was it? fixes it.
      expect(find.text(l.transactions_needsCategory), findsWidgets);
      await openRow(tester, 'Greenfield Market');
      expect(inDetail(find.text(l.transactions_panel_whatWasIt)), findsOneWidget);
      expect(inDetail(find.text(l.transactions_pair)), findsOneWidget);
    });

    testWidgets('Edit opens the lines; untouched, Save sends nothing', (tester) async {
      final patches = <Object?>[];
      await open(
        tester,
        rows: [splitRow()],
        answer: (method, uri, body) {
          if (method == 'PATCH') patches.add(body);
          return null;
        },
      );
      await editRow(tester, 'Harbour Hardware');

      expect(find.text(l.transactions_splitLegend), findsOneWidget);
      expect(
        [
          for (var i = 1; i <= 3; i++)
            tester.widget<TextFormField>(amountField(i)).controller!.text,
        ],
        ['70.00', '30.00', '20.00'],
      );
      expect(find.text(l.transactions_splitAddsUp), findsOneWidget);
      expect(find.widgetWithText(InputChip, 'vacation-2027'), findsOneWidget);

      await tapVisible(tester, saveButton());
      expect(patches, isEmpty);
    });

    testWidgets('changing lines sends them all; Don’t split sends splits: null and the category', (
      tester,
    ) async {
      final patches = <Object?>[];
      await open(
        tester,
        rows: [splitRow()],
        answer: (method, uri, body) {
          if (method != 'PATCH') return null;
          patches.add(body);
          return (status: 200, body: plainRow());
        },
      );
      await editRow(tester, 'Harbour Hardware');
      await type(tester, amountField(1), '60');
      await type(tester, amountField(2), '40');
      await tapVisible(tester, saveButton());

      expect(patches.single, {
        'version': 3,
        'splits': [
          {'categoryId': 'cat-0006', 'amount': '-60'},
          {'categoryId': 'gen-0010', 'amount': '-40'},
          // Untouched, as it was re-opened: the same amount, at the form's scale.
          {'categoryId': 'gen-0014', 'amount': '-20.00'},
        ],
      });

      patches.clear();
      await editRow(tester, 'Harbour Hardware');
      await tapVisible(tester, find.text(l.transactions_splitStop));
      await tapVisible(tester, saveButton());

      expect(patches.single, {'version': 3, 'splits': null, 'categoryId': 'cat-0006'});
    });

    testWidgets('a VIEWER sees the split and its tags, and no way to change them', (tester) async {
      await open(tester, who: 'viewer', state: 'viewer', rows: [splitRow()]);

      expect(find.text(l.transactions_chip_splitMore('Groceries, Home', '1')), findsOneWidget);
      await openRow(tester, 'Harbour Hardware');
      // The facts, and nothing to press.
      expect(inDetail(find.textContaining(l.transactions_panel_parts('3'))), findsOneWidget);
      expect(find.byType(TransactionDetailSheet), findsOneWidget);
      expect(inDetail(find.byType(InkWell)), findsNothing);
      expect(find.text(l.transactions_addSpending), findsNothing);
      expect(find.byTooltip(l.shell_addSpending), findsNothing);
    });
  });

  group('the Tag filter', () {
    Future<List<String>> filterByTag(WidgetTester tester, {String? total, String? currency}) async {
      final asked = <String>[];
      await open(
        tester,
        answer: (method, uri, body) {
          if (method != 'GET' || uri.path != '/api/transactions') return null;
          if (!uri.queryParameters.containsKey('tagId')) return null;
          asked.add(uri.query);
          return (
            status: 200,
            body: {
              'content': [splitRow()],
              'page': 0,
              'size': 50,
              'totalElements': 1,
              'totalPages': 1,
              'pageTotal': '-120.0000',
              'pageTotalCurrency': 'USD',
              'tagTotal': total,
              'tagTotalCurrency': currency,
            },
          );
        },
      );
      await tapVisible(tester, find.widgetWithText(ActionChip, l.transactions_filter_more));
      await tapVisible(
        tester,
        find.widgetWithText(DropdownButtonFormField<String?>, l.transactions_tagFilter),
      );
      await tester.tap(find.text('vacation-2027').last);
      await settle(tester);
      await tapVisible(tester, find.text(l.common_done));
      return asked;
    }

    testWidgets('asks for the tag and says its total across every page', (tester) async {
      final asked = await filterByTag(tester, total: '-480.2500', currency: 'USD');

      expect(asked.single, contains('tagId=tag-1'));
      expect(
        find.text('${l.transactions_tagTotal('vacation-2027')} −\u2060\$480.25'),
        findsOneWidget,
      );
      expect(find.text(l.transactions_phone_tagChosen('vacation-2027')), findsOneWidget);
    });

    testWidgets('mixed currencies: says so, and no figure', (tester) async {
      await filterByTag(tester);

      expect(find.text(l.transactions_tagMixedCurrencies), findsOneWidget);
      expect(find.textContaining('This tag adds up'), findsNothing);
    });

    testWidgets('an older server: no Tag filter to offer', (tester) async {
      await open(tester, supported: false);
      await tapVisible(tester, find.widgetWithText(ActionChip, l.transactions_filter_more));

      expect(find.text(l.transactions_tagFilter), findsNothing);
    });
  });
}
