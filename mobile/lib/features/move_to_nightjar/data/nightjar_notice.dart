import 'dart:async';

import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/storage/device_word.dart';
import 'package:budget_owl/features/move_to_nightjar/domain/nightjar_switch.dart';
import 'package:budget_owl/features/whats_new/data/release_notes.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The day Home's "Budget Owl is now Nightjar Budget" notice was last put off on this phone, or
/// null when it never was (or the file cannot be read). `loaded` is false until it has been read,
/// and nothing is shown until then.
///
/// A one-line file in Application Support beside the theme choice: not a secret, kept for the life
/// of the installation and not wiped by a sign-out, never sent to the server.
final class NightjarNoticePutOffNotifier extends Notifier<({bool loaded, CalendarDate? on})> {
  static const String fileName = 'budget_owl.nightjar_notice';

  static const DeviceWord _word = DeviceWord(fileName);

  @override
  ({bool loaded, CalendarDate? on}) build() {
    unawaited(_load());
    return (loaded: false, on: null);
  }

  Future<void> _load() async {
    final stored = await _word.read(ref);
    CalendarDate? on;
    try {
      on = stored == null ? null : CalendarDate.parse(stored);
    } on FormatException {
      // A garbled file is nothing put off: the notice shows.
      on = null;
    }
    if (ref.mounted && !state.loaded) state = (loaded: true, on: on);
  }

  /// **Not now**: hidden on this phone for [nightjarNoticeReturnsAfterDays], then back.
  Future<void> putOff() async {
    final today = CalendarDate.of(ref.read(clockProvider)());
    state = (loaded: true, on: today);
    await _word.write(ref, today.iso);
  }
}

final nightjarNoticePutOffProvider =
    NotifierProvider<NightjarNoticePutOffNotifier, ({bool loaded, CalendarDate? on})>(
      NightjarNoticePutOffNotifier.new,
    );

/// Whether the server has become Nightjar ([serverIsNightjar]), from `GET /api/release-notes`, the
/// signal every "does the server have it yet" check reads (`release_gate.dart`). False while the
/// notes are unread or unreadable; the cached copy answers when the phone is offline.
final serverIsNightjarProvider = Provider.autoDispose<bool>((ref) {
  final releases = ref.watch(releaseNotesProvider.select((s) => s.data));
  return releases != null && serverIsNightjar([for (final r in releases) r.version]);
});

/// Whether Home shows the notice now: the server is Nightjar, and it has not been put off in the
/// last [nightjarNoticeReturnsAfterDays] days on this phone.
final nightjarNoticeShownProvider = Provider.autoDispose<bool>((ref) {
  if (!ref.watch(serverIsNightjarProvider)) return false;
  final putOff = ref.watch(nightjarNoticePutOffProvider);
  if (!putOff.loaded) return false;
  return nightjarNoticeDue(today: CalendarDate.of(ref.watch(clockProvider)()), putOffOn: putOff.on);
});
