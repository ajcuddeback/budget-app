import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

import '../../tool/l10n/generate_l10n.dart' as l10n;
import '../../tool/tokens/generate_tokens.dart' as tokens;

/// The two generated sources are what their generators produce now — a token or string change is
/// a re-run of a script, never a hand edit (mobile-app.md, Design and Language).
void main() {
  test("tokens.dart is what tools/mobile-tokens.sh generates from the web's token sheet", () {
    final generated = tokens.generateTokens(File(tokens.sourcePath).readAsStringSync());
    expect(File(tokens.outputPath).readAsStringSync(), generated);
  });

  test("the grounds are direction A's: cream in light, warm near-black in dark", () {
    final source = File(tokens.outputPath).readAsStringSync();
    expect(source, contains('bg: Color(0xFFFAF5EC)'));
    expect(source, contains('bg: Color(0xFF191512)'));
    expect(source, contains('surface: Color(0xFF231D18)'));
  });

  test('a negative is brick red, never the olive brand, in both themes', () {
    final source = File(tokens.outputPath).readAsStringSync();
    expect(source, contains('negative: Color(0xFFA23B1F)'));
    expect(source, contains('negative: Color(0xFFF4A38C)'));
    expect(source, contains('brand: Color(0xFF56633F)'));
    // The 0.8.0 names are gone (phase 8): a widget reads the role, or does not compile.
    for (final old in ['accentText', 'muted', 'divider', 'fieldBorder', 'goalTrack']) {
      expect(source, isNot(contains('final Color $old;')));
    }
  });

  test("the type scale is the phone's: display and hero step down below 48 rem", () {
    final source = File(tokens.outputPath).readAsStringSync();
    expect(source, contains('static const double display = 28.0;'));
    expect(source, contains('static const double hero = 36.0;'));
    expect(source, contains('static const double heading = 19.0;'));
    expect(source, contains('static const double body = 15.0;'));
  });

  test('motion, fonts and sizes come from the sheet', () {
    final source = File(tokens.outputPath).readAsStringSync();
    expect(source, contains('Duration slow = Duration(milliseconds: 420);'));
    expect(source, contains('Cubic easeOut = Cubic(0.2, 0.8, 0.2, 1.0);'));
    expect(source, contains("display = 'Fraunces';"));
    expect(source, contains("body = 'Nunito';"));
    expect(source, contains('displaySoft = 100.0;'));
    expect(source, contains('touch = 44.0;'));
  });

  test('a sheet that lacks a role is refused, never guessed', () {
    const css = '''
:root { --a: #102030; --b: var(--a); --s: rgb(0 0 0 / 0.5); }
:root[data-theme='dark'] { --a: #405060; }
''';
    expect(() => tokens.generateTokens(css), throwsStateError);
  });

  test('the ARB and the lookup are what tools/mobile-l10n.sh generates', () {
    final outputs = l10n.generate(_flat(l10n.webPath), _flat(l10n.mobilePath));
    for (final entry in outputs.entries) {
      expect(File(entry.key).readAsStringSync(), entry.value, reason: entry.key);
    }
  });

  test('every web key is carried over, so the two clients stay in step', () {
    final arb = jsonDecode(File(l10n.arbPath).readAsStringSync()) as Map<String, Object?>;
    for (final key in _flat(l10n.webPath).keys) {
      expect(arb.containsKey(l10n.arbKey(key)), isTrue, reason: key);
    }
  });

  test('a mobile key may not fork a web key', () {
    expect(
      () => l10n.generate({'login.title': 'Sign in'}, {'login.title': 'Log in'}),
      throwsStateError,
    );
  });

  test("a mobile key may not repeat a web text in the same screen's namespace", () {
    expect(
      () => l10n.generate({'login.title': 'Sign in'}, {'login.heading': 'Sign in'}),
      throwsStateError,
    );
    expect(
      () => l10n.generate({'common.save': 'Save'}, {'connect.save': 'Save'}),
      throwsStateError,
    );
    expect(
      l10n.generate({'debt.col.balance': 'Balance'}, {'transactions.balance': 'Balance'}),
      isNotEmpty,
    );
  });

  test('two keys that would collide as ARB names are refused', () {
    expect(() => l10n.generate({'a.b-c': 'x', 'a.b.c': 'y'}, {}), throwsStateError);
  });

  test('a placeholder that is a Dart keyword is renamed for gen-l10n only', () {
    final out = l10n.generate({'insights.x': '{in} and {out}'}, {});
    final arb = jsonDecode(out[l10n.arbPath]!) as Map<String, Object?>;
    expect(arb['insights_x'], '{inValue} and {out}');
    expect(out[l10n.lookupPath], contains("l.insights_x(a('in'), a('out'))"));
  });

  test("the lookup is one small switch per key's first segment, never one over every key", () {
    // One switch over all ~4,500 keys crashed the VM's optimising compiler once it ran hot.
    final out = l10n.generate({'bank.a': 'A', 'bank.b': '{n} b', 'home.c': 'C', 'solo': 'S'}, {});
    final lookup = out[l10n.lookupPath]!;
    expect(lookup, contains("'bank' => _group0(l, key, args),"));
    expect(lookup, contains("'home' => _group1(l, key, args),"));
    expect(lookup, contains("'solo' => _group2(l, key, args),"));
    expect(lookup, contains("'bank.b' => l.bank_b(a('n')),"));
    // A group with no placeholder has no argument helper, so the analyzer has nothing unused.
    final home = lookup.substring(lookup.indexOf('String? _group1('));
    expect(home.substring(0, home.indexOf('}\n')), isNot(contains('String a(')));
    // The committed lookup: every group well under the size that crashed.
    final groups = File(l10n.lookupPath).readAsStringSync().split('\nString? _group').skip(1);
    expect(groups, isNotEmpty);
    for (final group in groups) {
      expect(RegExp(r' => l\.').allMatches(group).length, lessThan(1000));
    }
  });
}

Map<String, String> _flat(String path) {
  final out = <String, String>{};
  void walk(Map<String, Object?> node, String prefix) {
    node.forEach((k, v) {
      final key = prefix.isEmpty ? k : '$prefix.$k';
      if (v is String) out[key] = v;
      if (v is Map<String, Object?>) walk(v, key);
    });
  }

  walk(jsonDecode(File(path).readAsStringSync()) as Map<String, Object?>, '');
  return out;
}
