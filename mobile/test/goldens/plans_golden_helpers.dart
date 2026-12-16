import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import 'golden_harness.dart';

/// Shared steps for the Bills & income, debt plan and goals goldens.

/// Scrolls the screen in front until [text] is at the top of the view.
Future<void> scrollTo(WidgetTester tester, String text) async {
  await revealIn(tester, find.text(text).first);
  await tester.drag(find.byType(Scrollable).last, const Offset(0, 120));
  await settle(tester);
  await revealIn(tester, find.text(text).first);
}

/// The phone in [state] of [file], on the screen [open] leads to.
Future<TestPhone> plansPhone(
  WidgetTester tester,
  Variant v, {
  required String file,
  required Future<void> Function(WidgetTester tester) open,
  String state = 'plans',
  String who = 'owner',
}) async {
  final phone = await signedInPhone(tester, v, file: file, state: state, who: who);
  await open(tester);
  return phone;
}

/// The screen's reads fail before it has any copy: the true message and a way to try again.
Future<TestPhone> errorPhone(
  WidgetTester tester,
  Variant v, {
  required String file,
  required Future<void> Function(WidgetTester tester) beforeOpen,
  required Future<void> Function(WidgetTester tester) open,
}) async {
  final phone = await signedInPhone(tester, v, file: file, state: 'plans');
  await beforeOpen(tester);
  (phone.server as FixtureServer).offline = true;
  await open(tester);
  return phone;
}

/// Two hours on, offline, and a refresh that fails: the stale label over the cached copy.
Future<void> goStale(WidgetTester tester, TestPhone phone) async {
  (phone.server as FixtureServer).offline = true;
  phone.now = demoNow.add(const Duration(hours: 2));
  await tester.fling(find.byType(ListView).hitTestable().first, const Offset(0, 400), 1000);
  await settle(tester);
}

/// The first widget matching [target] laid out below the text [anchor] — one occurrence's "Correct
/// this", say — without counting buttons from the top of the page.
Finder below(WidgetTester tester, Finder target, String anchor) {
  final top = tester.getTopLeft(find.text(anchor).first).dy;
  Element? best;
  double? bestY;
  for (final element in target.evaluate()) {
    final box = element.renderObject! as RenderBox;
    final y = box.localToGlobal(Offset.zero).dy;
    if (y > top && (bestY == null || y < bestY)) {
      best = element;
      bestY = y;
    }
  }
  if (best == null) throw StateError('nothing below $anchor');
  final chosen = best;
  return find.byElementPredicate((e) => e == chosen);
}

/// Lets a sheet's preview settle and its answer arrive.
Future<void> settlePreview(WidgetTester tester) async {
  await tester.pump(const Duration(milliseconds: 400));
  await settle(tester);
}

/// The Visa's detail answered with an `inYourPlan` line — the recording predates it. Starts at
/// the pace line and falls faster, reaching zero a few months sooner.
Object? withInYourPlan(String path, Object? body) {
  if (path != '/api/debts/deb-0001' || body is! Map<String, Object?>) return null;
  final pace = body['pace']! as List<Object?>;
  final line = <Map<String, Object?>>[];
  for (var i = 0; i < pace.length; i++) {
    final point = pace[i]! as Map<String, Object?>;
    final fraction = (pace.length - 1 - i * 1.4) / (pace.length - 1);
    // Whole-cent arithmetic on integers: no double ever stands for a balance.
    final cents = BigInt.parse((point['balance']! as String).replaceAll('.', ''));
    final scaled = fraction <= 0
        ? BigInt.zero
        : cents * BigInt.from((fraction * 1000).round()) ~/ BigInt.from(1000);
    final text = scaled.toString().padLeft(5, '0');
    line.add({
      'month': point['month'],
      'balance': '${text.substring(0, text.length - 4)}.${text.substring(text.length - 4)}',
    });
    if (fraction <= 0) break;
  }
  return {...body, 'inYourPlan': line};
}
