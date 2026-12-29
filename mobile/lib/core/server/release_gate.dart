/// Whether the server this phone talks to is newer than a given release, read from the versions in
/// its release notes (`GET /api/release-notes`, readable by every member). `/api/meta` carries no
/// capability flags and the server version is an administrator's to read, so this is the signal a
/// feature that needs a newer server gates on (One time, #104; Sell, #103).
///
/// True only when a listed release is newer than [lastReleaseWithout]. **Unknown is "no"**: a phone
/// that sends a field the server refuses is worse than a choice that appears a moment later. A
/// server running an unreleased build of `main` reads as its last release until the next is cut.
bool serverHasReleaseAfter(Iterable<String> releaseVersions, String lastReleaseWithout) {
  final floor = _versionParts(lastReleaseWithout);
  if (floor == null) return false;
  for (final version in releaseVersions) {
    final parts = _versionParts(version);
    if (parts != null && _after(parts, floor)) return true;
  }
  return false;
}

/// Whether a listed release is [release] or newer: the server has been upgraded to it (the newest
/// release in its notes is its own version). The same reading as [serverHasReleaseAfter]: unknown,
/// unreadable or garbled versions count as "no", and a pre-release suffix (`-rc.1`) is ignored.
bool serverHasReleaseAtLeast(Iterable<String> releaseVersions, String release) {
  final floor = _versionParts(release);
  if (floor == null) return false;
  for (final version in releaseVersions) {
    final parts = _versionParts(version);
    if (parts != null && !_after(floor, parts)) return true;
  }
  return false;
}

List<int>? _versionParts(String version) {
  final core = version.split(RegExp('[-+]')).first.split('.');
  if (core.length != 3) return null;
  final parts = [for (final part in core) int.tryParse(part)];
  return parts.contains(null) ? null : [for (final part in parts) part!];
}

bool _after(List<int> a, List<int> b) {
  for (var i = 0; i < 3; i++) {
    if (a[i] != b[i]) return a[i] > b[i];
  }
  return false;
}
