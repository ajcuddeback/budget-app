import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/server/release_gate.dart';

/// The first release under the new name, Nightjar Budget, whose phone app is a different app
/// (`app.nightjar.night_jar`) that this one cannot update into (mobile-app.md, "Moving to
/// Nightjar").
const String firstNightjarRelease = '0.10.0';

/// How long **Not now** hides the notice before it comes back.
const int nightjarNoticeReturnsAfterDays = 7;

/// Whether the server this phone talks to has been upgraded to Nightjar, read from the versions in
/// its release notes: one at [firstNightjarRelease] or later. **Unknown is "no"**: no notes, a 404,
/// or only versions this app cannot read show nothing, so a phone never tells its household to
/// switch before the new app exists.
bool serverIsNightjar(Iterable<String> releaseVersions) =>
    serverHasReleaseAtLeast(releaseVersions, firstNightjarRelease);

/// Whether the notice is due [today], given the day it was last put off on this phone, if ever.
/// A day in the future (the phone's clock moved back) counts as never put off.
bool nightjarNoticeDue({required CalendarDate today, CalendarDate? putOffOn}) {
  if (putOffOn == null || today.compareTo(putOffOn) < 0) return true;
  return today.compareTo(putOffOn.addDays(nightjarNoticeReturnsAfterDays)) >= 0;
}
