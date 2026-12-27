import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

/// One shared component on its own, in the app's real theme and strings: for widget tests and the
/// component goldens. [width] is the screen's; the component sits in its padding on the page ground.
Future<void> pumpComponent(
  WidgetTester tester,
  Widget child, {
  bool dark = false,
  double textScale = 1,
  double width = 390,
  double height = 640,
  TextDirection direction = TextDirection.ltr,
  bool disableAnimations = false,
}) async {
  tester.view
    ..physicalSize = Size(width, height)
    ..devicePixelRatio = 1;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(
    MaterialApp(
      debugShowCheckedModeBanner: false,
      theme: buildTheme(Brightness.light),
      darkTheme: buildTheme(Brightness.dark),
      themeMode: dark ? ThemeMode.dark : ThemeMode.light,
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      builder: (context, page) => MediaQuery(
        data: MediaQuery.of(
          context,
        ).copyWith(textScaler: TextScaler.linear(textScale), disableAnimations: disableAnimations),
        child: Directionality(textDirection: direction, child: page!),
      ),
      home: Scaffold(
        body: SingleChildScrollView(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
          child: child,
        ),
      ),
    ),
  );
  await settleSvgs(tester);
}

/// Lets every `SvgPicture` read its asset and draw: the asset bundle answers outside the test's
/// fake clock.
Future<void> settleSvgs(WidgetTester tester) async {
  await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 20)));
  await tester.pumpAndSettle();
}
