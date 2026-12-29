import 'dart:async';

import 'package:budget_owl/core/storage/device_word.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// Whether this phone books card reminders (money-flow.md, "Card reminders"): on unless the person
/// turned them off here, or refused notifications when first asked. Null until it has been read.
///
/// Kept on this phone, as the theme is ([DeviceWord]): reminders are this phone's, so the web has
/// no such switch and the server never hears of it.
final class CardRemindersChoiceNotifier extends Notifier<bool?> {
  static const String fileName = 'budget_owl.card_reminders';

  static const DeviceWord _word = DeviceWord(fileName);

  @override
  bool? build() {
    unawaited(_load());
    return null;
  }

  Future<void> _load() async {
    final stored = await _word.read(ref);
    if (ref.mounted && state == null) state = stored != 'off';
  }

  Future<void> choose({required bool on}) async {
    state = on;
    await _word.write(ref, on ? 'on' : 'off');
  }
}

final cardRemindersChoiceProvider = NotifierProvider<CardRemindersChoiceNotifier, bool?>(
  CardRemindersChoiceNotifier.new,
);

/// Whether this phone's card reminders name the card, "Time to pay Travel Card" (#199): off unless
/// the person turned it on here. Null until it has been read.
///
/// Off by default because the lock screen shows a reminder to whoever holds the phone. Kept on this
/// phone, as [CardRemindersChoiceNotifier] is, and never sent to the server. A reminder names its
/// card when this **or** the member's server-side "Include names and amounts" is on
/// (money-flow.md, "Card reminders"); never an amount, which the phone is never given.
final class CardReminderNamesNotifier extends Notifier<bool?> {
  static const String fileName = 'budget_owl.card_reminder_names';

  static const DeviceWord _word = DeviceWord(fileName);

  @override
  bool? build() {
    unawaited(_load());
    return null;
  }

  Future<void> _load() async {
    final stored = await _word.read(ref);
    if (ref.mounted && state == null) state = stored == 'on';
  }

  Future<void> choose({required bool on}) async {
    state = on;
    await _word.write(ref, on ? 'on' : 'off');
  }
}

final cardReminderNamesProvider = NotifierProvider<CardReminderNamesNotifier, bool?>(
  CardReminderNamesNotifier.new,
);
