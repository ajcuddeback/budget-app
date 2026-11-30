import 'package:budget_owl/core/json/json.dart';

/// One released version and what changed in it, as plain text the server has already stripped of
/// Markdown. Shown as it is, never interpreted.
final class Release {
  const Release({
    required this.version,
    required this.date,
    required this.whatsNew,
    required this.fixed,
  });

  factory Release.fromJson(JsonMap json) => Release(
    version: json.string('version'),
    date: DateTime.parse(json.string('date')),
    whatsNew: json.strings('whatsNew'),
    fixed: json.strings('fixed'),
  );

  final String version;
  final DateTime date;
  final List<String> whatsNew;
  final List<String> fixed;
}
