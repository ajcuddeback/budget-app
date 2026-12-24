import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/preferences/domain/notification_settings.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// `GET /api/notification-settings`: the signed-in member's own (ADR-0074). The response carries
/// no URL, topic or token, so caching it caches no secret.
final class NotificationSettingsResource extends CachedResource<NotificationSettings> {
  @override
  String get path => '/api/notification-settings';

  @override
  NotificationSettings decode(JsonMap json) => NotificationSettings.fromJson(json);
}

final notificationSettingsProvider =
    NotifierProvider.autoDispose<NotificationSettingsResource, Snapshot<NotificationSettings>>(
      NotificationSettingsResource.new,
    );

/// Every write the Notifications screen makes, each sent only when the last request reached the
/// server and never queued: a destination's URL and token are never held for later.
final class NotificationsWriter {
  NotificationsWriter(this._ref);

  final Ref _ref;

  Future<NotificationSettings> update(Map<String, Object?> patch) =>
      _settings('PATCH', '/api/notification-settings', patch);

  /// Sends the destination as typed. It goes out in the body, never a path or a query, and comes
  /// back only as its kind and host.
  Future<NotificationSettings> setDestination(Map<String, Object?> body) =>
      _settings('PUT', '/api/notification-settings/destination', body);

  Future<NotificationSettings> removeDestination() =>
      _settings('DELETE', '/api/notification-settings/destination', null);

  Future<TestResult> test() async {
    final body = await _write('POST', '/api/notification-settings/test', const <String, Object?>{});
    try {
      if (body == null) throw const UnexpectedJson('no body');
      return TestResult.fromJson(body);
    } on UnexpectedJson {
      throw const AppError.unexpected();
    } finally {
      await _ref.read(notificationSettingsProvider.notifier).refresh();
    }
  }

  Future<NotificationSettings> _settings(String method, String path, Object? body) async {
    final answer = await _write(method, path, body);
    try {
      if (answer == null) throw const UnexpectedJson('no body');
      return NotificationSettings.fromJson(answer);
    } on UnexpectedJson {
      throw const AppError.unexpected();
    } finally {
      await _ref.read(notificationSettingsProvider.notifier).refresh();
    }
  }

  Future<JsonMap?> _write(String method, String path, Object? body) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    return await api.write(method, path, body: body);
  }
}

final notificationsWriterProvider = Provider<NotificationsWriter>(NotificationsWriter.new);
