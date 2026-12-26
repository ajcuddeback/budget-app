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
