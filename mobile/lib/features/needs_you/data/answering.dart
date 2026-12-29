import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// One answer in flight at a time across every kind of *Needs you*, and every read re-read once it
/// lands, refused or not: an answer to one kind can settle another (a bank row a bill question
/// also asks about), and a stale list invites a second answer to a question already gone.
final class NeedsYouAnswering extends Notifier<bool> {
  @override
  bool build() => false;

  /// Claims the one answer; false while another is in flight.
  bool begin() {
    if (state) return false;
    state = true;
    return true;
  }

  void end() {
    state = false;
    ref.read(dataRevisionProvider.notifier).bump();
  }
}

final needsYouAnsweringProvider = NotifierProvider<NeedsYouAnswering, bool>(NeedsYouAnswering.new);
