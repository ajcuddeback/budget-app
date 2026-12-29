import 'package:budget_owl/core/http/api_client.dart' show debugLogFailure;
import 'package:flutter_local_notifications/flutter_local_notifications.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:timezone/timezone.dart' as tz;

/// The phone's own notifications, booked and shown by the phone: never a push service, which would
/// route through Google or Apple (ADR-0080). The seam a test stands in for.
abstract interface class ReminderPlatform {
  /// Whether this app may show notifications now.
  Future<bool> allowed();

  /// Asks the person to allow notifications, where the platform still asks; true if allowed.
  Future<bool> askToAllow();

  /// The ids of the reminders booked and not yet shown.
  Future<Set<int>> booked();

  /// Books one to show at [at]. Booking an id again replaces it. [payload] comes back on a tap.
  /// Every reminder shares one group, so several stack together. A [summary] heads that group on
  /// Android, and is not booked where the platform stacks a group without one (iOS).
  Future<void> book({
    required int id,
    required DateTime at,
    required String title,
    required String body,
    required String channel,
    required String payload,
    bool summary = false,
  });

  Future<void> cancel(int id);

  /// Every booked reminder, and every one still showing.
  Future<void> cancelAll();

  /// Calls [onTap] with the payload of the reminder that opened the app, if one did, and of every
  /// one tapped while it runs.
  Future<void> listen(void Function(String payload) onTap);
}

/// flutter_local_notifications. Android books with an inexact alarm (no exact-alarm permission),
/// so a reminder may arrive a little after 9 am; iOS books a calendar trigger.
final class PhoneReminders implements ReminderPlatform {
  final FlutterLocalNotificationsPlugin _plugin = FlutterLocalNotificationsPlugin();
  Future<void>? _started;
  void Function(String payload)? _onTap;

  static const String _channelId = 'card_reminders';

  /// The Android group key and the iOS thread every card reminder shares.
  static const String _groupKey = 'budget_owl.card_reminders';

  /// Starting asks for nothing: permission is asked for only when a reminder is first booked.
  Future<void> _start() => _started ??= _plugin
      .initialize(
        settings: const InitializationSettings(
          android: AndroidInitializationSettings('@drawable/ic_launcher_foreground'),
          iOS: DarwinInitializationSettings(
            requestAlertPermission: false,
            requestBadgePermission: false,
            requestSoundPermission: false,
          ),
        ),
        onDidReceiveNotificationResponse: (response) {
          final payload = response.payload;
          if (payload != null) _onTap?.call(payload);
        },
      )
      .then((_) {});

  AndroidFlutterLocalNotificationsPlugin? get _android =>
      _plugin.resolvePlatformSpecificImplementation<AndroidFlutterLocalNotificationsPlugin>();

  IOSFlutterLocalNotificationsPlugin? get _ios =>
      _plugin.resolvePlatformSpecificImplementation<IOSFlutterLocalNotificationsPlugin>();

  @override
  Future<bool> allowed() async {
    await _start();
    final android = _android;
    if (android != null) return await android.areNotificationsEnabled() ?? false;
    return (await _ios?.checkPermissions())?.isEnabled ?? false;
  }

  @override
  Future<bool> askToAllow() async {
    await _start();
    final android = _android;
    if (android != null) return await android.requestNotificationsPermission() ?? false;
    return await _ios?.requestPermissions(alert: true, sound: true) ?? false;
  }

  @override
  Future<Set<int>> booked() async {
    await _start();
    return {for (final pending in await _plugin.pendingNotificationRequests()) pending.id};
  }

  @override
  Future<void> book({
    required int id,
    required DateTime at,
    required String title,
    required String body,
    required String channel,
    required String payload,
    bool summary = false,
  }) async {
    await _start();
    if (summary && _android == null) return;
    await _plugin.zonedSchedule(
      id: id,
      // The instant, in UTC: DateTime already placed 9 am in the phone's zone, so no zone data is
      // read here.
      scheduledDate: tz.TZDateTime.from(at, tz.UTC),
      notificationDetails: NotificationDetails(
        android: AndroidNotificationDetails(
          _channelId,
          channel,
          groupKey: _groupKey,
          setAsGroupSummary: summary,
        ),
        iOS: const DarwinNotificationDetails(threadIdentifier: _groupKey),
      ),
      androidScheduleMode: AndroidScheduleMode.inexactAllowWhileIdle,
      title: title,
      body: body,
      payload: payload,
    );
  }

  @override
  Future<void> cancel(int id) async {
    await _start();
    await _plugin.cancel(id: id);
  }

  @override
  Future<void> cancelAll() async {
    await _start();
    await _plugin.cancelAll();
  }

  @override
  Future<void> listen(void Function(String payload) onTap) async {
    _onTap = onTap;
    try {
      await _start();
      final launch = await _plugin.getNotificationAppLaunchDetails();
      final payload = launch?.notificationResponse?.payload;
      if ((launch?.didNotificationLaunchApp ?? false) && payload != null) onTap(payload);
    } on Object catch (error) {
      debugLogFailure('reminders: launch details', error);
    }
  }
}

extension AllowReminders on ReminderPlatform {
  /// Whether notifications are allowed, asking the person if they have not said.
  Future<bool> ensureAllowed() async => await allowed() || await askToAllow();
}

final reminderPlatformProvider = Provider<ReminderPlatform>((ref) => PhoneReminders());
