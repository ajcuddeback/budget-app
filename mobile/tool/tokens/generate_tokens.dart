// Generates lib/core/theme/tokens.dart from the web's token sheet.
//
// Run through tools/mobile-tokens.sh, never by hand-editing the output: a token change is a re-run
// (docs/features/mobile-app.md, Design). The source is frontend/src/styles/tokens.css, which is
// itself copied from design/tokens/warm.css (direction A, ADR-0085), so the phone and the web read
// one sheet and cannot drift.
//
//   dart run tool/tokens/generate_tokens.dart          writes the file
//   dart run tool/tokens/generate_tokens.dart --check  fails if the committed file is stale
import 'dart:io';

/// Where the tokens come from, relative to mobile/.
const String sourcePath = '../frontend/src/styles/tokens.css';

/// Where they go.
const String outputPath = 'lib/core/theme/tokens.dart';

/// Direction A's colour roles, in the order they are emitted. Each is `--<name>` in the sheet.
/// Widgets read these (design/README.md, "Direction A tokens"), never a ramp and never a hex.
const List<String> roles = [
  'bg',
  'surface',
  'surface-sunk',
  'surface-raised',
  'scrim',
  'line',
  'line-strong',
  'ink',
  'ink-2',
  'ink-3',
  'brand',
  'brand-strong',
  'brand-soft',
  'brand-softer',
  'on-brand',
  'accent',
  'accent-soft',
  'accent-ink',
  'positive',
  'positive-soft',
  'negative',
  'negative-soft',
  'warning',
  'warning-soft',
  'info',
  'info-soft',
  'bank',
  'bank-soft',
  'by-hand',
  'by-hand-soft',
  'jar-fill',
  'jar-fill-top',
  'jar-low',
  'jar-track',
  'jar-over',
  'bar-track',
  'chart-1',
  'chart-2',
  'chart-3',
  'chart-grid',
  'focus',
  'mono-1-bg',
  'mono-1-ink',
  'mono-2-bg',
  'mono-2-ink',
  'mono-3-bg',
  'mono-3-ink',
  'mono-4-bg',
  'mono-4-ink',
  'mono-5-bg',
  'mono-5-ink',
  'mono-6-bg',
  'mono-6-ink',
  'mono-7-bg',
  'mono-7-ink',
  'mono-8-bg',
  'mono-8-ink',
];

/// The 0.8.0 names a widget still reads until its screen is rebuilt, each through the sheet's
/// compatibility block (design/README.md, "Mapping"): Dart name → CSS custom property. The 0.8.0
/// `--color-accent` is not here: on the phone its name would collide with the new apricot
/// `accent`, so its readers moved to `brand`, which is what the web's alias points at.
const Map<String, String> compatibility = {
  'card': 'color-card',
  'text': 'color-text',
  'accent-2': 'color-accent-2',
  'divider': 'color-divider',
  'accent-text': 'color-accent-text',
  'muted': 'color-muted',
  'primary': 'color-primary',
  'primary-hover': 'color-primary-hover',
  'primary-active': 'color-primary-active',
  'on-primary': 'color-on-primary',
  'goal-track': 'color-goal-track',
  'field-border': 'field-border',
  'metal-gold': 'color-metal-gold',
  'metal-silver': 'color-metal-silver',
  'metal-platinum': 'color-metal-platinum',
  'metal-palladium': 'color-metal-palladium',
};

/// The ramps that feed the roles. Emitted for the theme file only: a widget that reads one fails
/// tools/token-roles-check.sh.
const List<String> ramps = ['olive', 'apricot', 'cream', 'stone', 'cocoa'];

/// The type scale, the leading and the weights, as the sheet names them.
const List<String> typeScale = [
  'hero',
  'hero-sentence',
  'display',
  'title',
  'heading',
  'body-lg',
  'body',
  'small',
  'micro',
];
const List<String> leading = ['tight', 'snug', 'body'];
const List<String> weights = ['regular', 'medium', 'bold', 'display', 'hero'];

/// The sizes a phone screen uses, in the order they are emitted.
const List<String> sizes = [
  'touch',
  'touch-lg',
  'bottom-bar-h',
  'avatar-sm',
  'avatar-md',
  'avatar-lg',
  'avatar-badge',
  'chip-h',
  'chip-pad-x',
  'chip-icon',
  'jar-sm-w',
  'jar-sm-h',
  'jar-lg-w',
  'jar-lg-h',
  'jar-edge',
  'bar-h',
  'owl-sm',
  'owl-lg',
];

/// The at-rule whose `:root` carries the phone's type sizes (the sheet's "phone" breakpoint).
const String phoneQuery = '@media (max-width: 47.99rem)';

/// One root em in logical pixels: the sheet's rem values at a 16 px root, as on the web.
const double rootEm = 16;

Future<void> main(List<String> args) async {
  final generated = generateTokens(File(sourcePath).readAsStringSync());
  final output = File(outputPath);
  if (args.contains('--check')) {
    if (!output.existsSync() || output.readAsStringSync() != generated) {
      stderr.writeln('$outputPath is stale: run tools/mobile-tokens.sh and commit the result.');
      exit(1);
    }
    return;
  }
  output.writeAsStringSync(generated);
}

/// The whole output file, deterministically, from the sheet's text.
String generateTokens(String css) {
  final rules = _rules(css);
  Map<String, String> merged(String media, String selector) => {
    for (final rule in rules.where((r) => r.media == media && r.selector == selector)) ...rule.vars,
  };
  final light = merged('', ':root');
  final dark = merged('', ":root[data-theme='dark']");
  if (light.isEmpty || dark.isEmpty) {
    throw StateError('the sheet has no :root block or no dark block');
  }
  final darkVars = {...light, ...dark};
  final phone = {...light, ...merged(phoneQuery, ':root')};

  final colourNames = [...roles, ...compatibility.keys];
  String cssName(String dart) => compatibility[dart] ?? dart;

  final out = StringBuffer()
    ..writeln('// GENERATED by tools/mobile-tokens.sh from')
    ..writeln('// frontend/src/styles/tokens.css (copied from design/tokens/warm.css). Do not edit')
    ..writeln('// by hand: change warm.css, copy it into the web sheet, and re-run the script.')
    ..writeln('//')
    ..writeln('// ignore_for_file: prefer_int_literals')
    ..writeln()
    ..writeln("import 'package:flutter/animation.dart';")
    ..writeln()
    ..writeln("/// One theme's colour roles. Widgets read these, never a literal colour.")
    ..writeln('///')
    ..writeln(
      "/// First direction A's roles, then the 0.8.0 names, which the sheet's compatibility",
    )
    ..writeln('/// block points at those roles until each screen is rebuilt.')
    ..writeln('final class ColorTokens {')
    ..writeln('  const ColorTokens({');
  for (final name in colourNames) {
    out.writeln('    required this.${_camel(name)},');
  }
  out
    ..writeln('  });')
    ..writeln();
  for (final name in colourNames) {
    if (name == compatibility.keys.first) {
      out
        ..writeln()
        ..writeln('  // The 0.8.0 names (the compatibility block).');
    }
    out.writeln('  final Color ${_camel(name)};');
  }
  out
    ..writeln('}')
    ..writeln()
    ..writeln('/// The light theme.')
    ..writeln('const ColorTokens lightColors = ColorTokens(');
  for (final name in colourNames) {
    out.writeln('  ${_camel(name)}: ${_dart(_colour(_value(cssName(name), light)))},');
  }
  out
    ..writeln(');')
    ..writeln()
    ..writeln('/// The dark theme: warm near-black grounds, never a grey.')
    ..writeln('const ColorTokens darkColors = ColorTokens(');
  for (final name in colourNames) {
    out.writeln('  ${_camel(name)}: ${_dart(_colour(_value(cssName(name), darkVars)))},');
  }
  out
    ..writeln(');')
    ..writeln()
    ..writeln(
      '/// The ramps that feed the roles, the same in both themes. For lib/core/theme only:',
    )
    ..writeln('/// a widget reads a role (tools/token-roles-check.sh).')
    ..writeln('abstract final class RampTokens {');
  for (final ramp in ramps) {
    for (final key in light.keys.where((k) => RegExp('^$ramp-[0-9]+\$').hasMatch(k))) {
      out.writeln('  static const Color ${_camel(key)} = ${_dart(_colour(_value(key, light)))};');
    }
  }
  out
    ..writeln('}')
    ..writeln()
    ..writeln('/// Spacing, in logical pixels (4 px base).')
    ..writeln('abstract final class SpaceTokens {');
  for (final key in light.keys.where((k) => k.startsWith('space-'))) {
    out.writeln('  static const double s${key.substring(6)} = ${_length(_value(key, light))};');
  }
  out
    ..writeln('}')
    ..writeln()
    ..writeln('/// Corner radii, in logical pixels. For `pill`, use a StadiumBorder.')
    ..writeln('abstract final class RadiusTokens {');
  for (final key in light.keys.where((k) => k.startsWith('radius-'))) {
    out.writeln(
      '  static const double ${_camel(key.substring(7))} = ${_length(_value(key, light))};',
    );
  }
  out
    ..writeln('}')
    ..writeln()
    ..writeln('/// Font families, the first name in each web stack, bundled and never fetched. The')
    ..writeln(
      '/// display face sets titles and a lone hero figure, from the heading size up; the body',
    )
    ..writeln('/// face sets everything else, every column of money included. The display axes are')
    ..writeln("/// the web's --display-axes.")
    ..writeln('abstract final class FontTokens {')
    ..writeln("  static const String display = '${_family(_value('font-display', light))}';")
    ..writeln("  static const String body = '${_family(_value('font-body', light))}';");
  for (final axis in _axes(_value('display-axes', light)).entries) {
    out.writeln('  static const double display${_title(axis.key)} = ${axis.value};');
  }
  out
    ..writeln('}')
    ..writeln()
    ..writeln("/// Font weights, on the variable fonts' `wght` axis.")
    ..writeln('abstract final class WeightTokens {');
  for (final weight in weights) {
    out.writeln('  static const int ${_camel(weight)} = ${_value('weight-$weight', light)};');
  }
  out
    ..writeln('}')
    ..writeln()
    ..writeln("/// The type scale in logical pixels, at the phone's breakpoint (below 48 rem).")
    ..writeln('abstract final class TypeScaleTokens {');
  for (final name in typeScale) {
    out.writeln('  static const double ${_camel(name)} = ${_length(_value('text-$name', phone))};');
  }
  out
    ..writeln('}')
    ..writeln()
    ..writeln('/// Line heights, as multiples of the font size.')
    ..writeln('abstract final class LeadingTokens {');
  for (final name in leading) {
    out.writeln(
      '  static const double ${_camel(name)} = ${_number(_value('leading-$name', light))};',
    );
  }
  out
    ..writeln('}')
    ..writeln()
    ..writeln(
      '/// Motion. When the platform asks for less of it (`MediaQuery.disableAnimations`, the',
    )
    ..writeln("/// web's prefers-reduced-motion), every duration is zero.")
    ..writeln('abstract final class MotionTokens {');
  for (final key in light.keys.where((k) => k.startsWith('dur-'))) {
    out.writeln(
      '  static const Duration ${_camel(key.substring(4))} = '
      'Duration(milliseconds: ${_ms(_value(key, light))});',
    );
  }
  for (final key in light.keys.where((k) => k.startsWith('ease-'))) {
    out.writeln('  static const Cubic ${_camel(key)} = ${_cubic(_value(key, light))};');
  }
  out
    ..writeln('}')
    ..writeln()
    ..writeln('/// Sizes, in logical pixels.')
    ..writeln('abstract final class SizeTokens {');
  for (final name in sizes) {
    out.writeln('  static const double ${_camel(name)} = ${_length(_value(name, light))};');
  }
  out.writeln('}');
  return out.toString();
}

/// One rule of the sheet: its at-rule ('' at the top level), its selector and its declarations.
final class _Rule {
  const _Rule(this.media, this.selector, this.vars);
  final String media;
  final String selector;
  final Map<String, String> vars;
}

/// Every rule in [css], at the top level and one level inside an at-rule, comments removed.
List<_Rule> _rules(String css) {
  final text = css.replaceAll(RegExp(r'/\*.*?\*/', dotAll: true), '');
  final rules = <_Rule>[];
  void parse(String body, String media) {
    var i = 0;
    while (true) {
      final open = body.indexOf('{', i);
      if (open < 0) {
        return;
      }
      final selector = body.substring(i, open).trim().replaceAll(RegExp(r'\s+'), ' ');
      var depth = 0;
      var close = body.length;
      for (var j = open; j < body.length; j++) {
        if (body[j] == '{') depth++;
        if (body[j] == '}' && --depth == 0) {
          close = j;
          break;
        }
      }
      final inner = body.substring(open + 1, close);
      if (selector.startsWith('@')) {
        parse(inner, selector);
      } else {
        rules.add(
          _Rule(media, selector, {
            for (final m in RegExp(r'--([a-z0-9-]+)\s*:\s*([^;]+);').allMatches(inner))
              m.group(1)!: m.group(2)!.trim(),
          }),
        );
      }
      i = close + 1;
    }
  }

  parse(text, '');
  return rules;
}

/// The value of `--name`, following a whole-value `var()` reference through [vars].
String _value(String name, Map<String, String> vars) {
  final value = vars[name];
  if (value == null) {
    throw StateError('token --$name is not defined');
  }
  final reference = RegExp(r'^var\(--([a-z0-9-]+)\)$').firstMatch(value);
  return reference == null ? value : _value(reference.group(1)!, vars);
}

/// A colour as 0xAARRGGBB: `#rrggbb` or `rgb(r g b / a)`.
int _colour(String value) {
  final v = value.trim();
  final hex = RegExp(r'^#([0-9a-fA-F]{6})$').firstMatch(v);
  if (hex != null) {
    return 0xFF000000 | int.parse(hex.group(1)!, radix: 16);
  }
  final rgb = RegExp(r'^rgb\((\d+)\s+(\d+)\s+(\d+)(?:\s*/\s*([0-9.]+))?\)$').firstMatch(v);
  if (rgb != null) {
    final alpha = rgb.group(4) == null ? 255 : (double.parse(rgb.group(4)!) * 255).round();
    return (alpha << 24) |
        (int.parse(rgb.group(1)!) << 16) |
        (int.parse(rgb.group(2)!) << 8) |
        int.parse(rgb.group(3)!);
  }
  throw StateError('cannot read a colour from "$value"');
}

String _dart(int argb) => 'Color(0x${argb.toRadixString(16).padLeft(8, '0').toUpperCase()})';

/// A length in logical pixels: px as it is, rem at [rootEm].
String _length(String value) {
  final v = value.trim();
  if (v.endsWith('rem')) {
    return _number('${double.parse(v.substring(0, v.length - 3)) * rootEm}');
  }
  if (v.endsWith('px')) {
    return _number(v.substring(0, v.length - 2));
  }
  throw StateError('cannot read a length from "$value"');
}

/// A number as a Dart double literal.
String _number(String value) {
  final text = double.parse(value.trim()).toString();
  return text.contains('.') ? text : '$text.0';
}

int _ms(String value) {
  final v = value.trim();
  if (!v.endsWith('ms')) {
    throw StateError('cannot read a duration from "$value"');
  }
  return int.parse(v.substring(0, v.length - 2));
}

String _cubic(String value) {
  final match = RegExp(r'^cubic-bezier\(([^)]+)\)$').firstMatch(value.trim());
  if (match == null) {
    throw StateError('cannot read an easing from "$value"');
  }
  return 'Cubic(${match.group(1)!.split(',').map(_number).join(', ')})';
}

/// `'SOFT' 100, 'WONK' 0` → {soft: 100.0, wonk: 0.0}.
Map<String, String> _axes(String value) => {
  for (final m in RegExp(r"'([A-Za-z]{4})'\s+([0-9.]+)").allMatches(value))
    m.group(1)!.toLowerCase(): _number(m.group(2)!),
};

String _family(String stack) =>
    stack.split(',').first.trim().replaceAll("'", '').replaceAll('"', '');

String _title(String word) => word[0].toUpperCase() + word.substring(1);

String _camel(String kebab) {
  final parts = kebab.split('-');
  return parts.first +
      parts.skip(1).map((p) => p.isEmpty ? '' : p[0].toUpperCase() + p.substring(1)).join();
}
