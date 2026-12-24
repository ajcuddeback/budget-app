import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/server/server_address.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// A member's calendar link as the list shows it: never the token (ADR-0075).
final class CalendarFeed {
  const CalendarFeed({
    required this.id,
    required this.createdAt,
    required this.includeAmounts,
    this.lastUsedAt,
  });

  factory CalendarFeed.fromJson(JsonMap json) => CalendarFeed(
    id: json.string('id'),
    createdAt: DateTime.parse(json.string('createdAt')),
    lastUsedAt: switch (json.stringOrNull('lastUsedAt')) {
      final String at => DateTime.parse(at),
      null => null,
    },
    includeAmounts: json.boolean('includeAmounts'),
  );

  final String id;
  final DateTime createdAt;

  /// When a calendar app last read it; null until one has. Recorded at most hourly.
  final DateTime? lastUsedAt;
  final bool includeAmounts;
}

/// Whether the administrator has turned links on, and the member's own link if any.
final class CalendarFeeds {
  const CalendarFeeds({required this.available, required this.feed});

  factory CalendarFeeds.fromJson(JsonMap json) {
    final feeds = json.objects('feeds');
    return CalendarFeeds(
      available: json.boolean('available'),
      feed: feeds.isEmpty ? null : CalendarFeed.fromJson(feeds.first),
    );
  }

  final bool available;
  final CalendarFeed? feed;
}

/// `GET /api/calendar-feeds`. Not kept on the phone: it is read when it is shown, and a server a
/// release behind answers 404, which the section reads as "not on this server".
final class CalendarFeedsResource extends CachedResource<CalendarFeeds> {
  @override
  String get path => '/api/calendar-feeds';

  @override
  bool get cacheable => false;

  @override
  CalendarFeeds decode(JsonMap json) => CalendarFeeds.fromJson(json);
}

final calendarFeedsProvider =
    NotifierProvider.autoDispose<CalendarFeedsResource, Snapshot<CalendarFeeds>>(
      CalendarFeedsResource.new,
    );

/// Makes a link, replacing any the member had: the old one stops working at once. Returns the
/// full link, built from the server this phone is connected to, held only by the caller.
Future<String> createCalendarLink(WidgetRef ref, {required bool includeAmounts}) async {
  if (!ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
  final api = ref.read(apiClientProvider);
  final server = ref.read(signedInProvider)?.server;
  if (api == null || server == null) throw const AppError.unexpected();
  final body = await api.write(
    'POST',
    '/api/calendar-feeds',
    body: {'includeAmounts': includeAmounts},
  );
  final String path;
  try {
    path = (body ?? const <String, Object?>{}).string('path');
  } on UnexpectedJson {
    throw const AppError.unexpected();
  }
  final link = buildCalendarLink(path, server);
  if (link == null) throw const AppError.unexpected();
  await ref.read(calendarFeedsProvider.notifier).refresh();
  return link;
}

/// Ends the member's link (`DELETE /api/calendar-feeds/{id}`). Immediate on the server.
Future<void> turnOffCalendarLink(WidgetRef ref, CalendarFeed feed) async {
  if (!ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
  final api = ref.read(apiClientProvider);
  if (api == null) throw const AppError.unexpected();
  await api.write('DELETE', '/api/calendar-feeds/${Uri.encodeComponent(feed.id)}');
  await ref.read(calendarFeedsProvider.notifier).refresh();
}

/// The absolute link, on **the server this phone is connected to** — never an origin the server
/// named, for the reason `buildInviteLink` gives. Only `/cal/<token>.ics` on that origin is
/// accepted; anything else is null, and the section says it could not make the link.
String? buildCalendarLink(String path, ServerAddress server) {
  if (!path.startsWith('/') || path.startsWith('//')) return null;
  final Uri link;
  try {
    link = server.origin.resolve(path);
  } on FormatException {
    return null;
  }
  if (link.origin != server.origin.origin) return null;
  if (link.hasQuery || link.hasFragment) return null;
  final segments = link.pathSegments;
  if (segments.length != 2 || segments.first != 'cal') return null;
  if (!RegExp(r'^[A-Za-z0-9_-]{43}\.ics$').hasMatch(segments[1])) return null;
  return link.toString();
}
