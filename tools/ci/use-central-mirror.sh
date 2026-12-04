#!/usr/bin/env bash
# Route CI dependency downloads through Google's Maven Central mirror.
#
# Why: Maven Central answers GitHub-hosted runners with 429 Too Many Requests at busy times. A
# cache only saves after a green run, so a job that always 429s never warms it. Google's mirror
# is listed by Sonatype as an official Central mirror, needs no account and is free.
#
# CI ONLY. Never run this on a developer machine or the owner's server: those talk to Central.
# (Nothing here is read by the app; Dockerfile builds use the MAVEN_MIRROR_URL build arg.)
#
# What it writes:
#   ~/.m2/settings.xml                                  a <mirror> of `central` (Maven)
#   ~/.gradle/init.d/central-mirror.init.gradle.kts     mirror FIRST in plugin and project
#                                                       repositories (Gradle); Gradle falls back
#                                                       to mavenCentral()/gradlePluginPortal()
#
# Trust model: the mirror is a plain HTTPS cache, not a trust anchor.
#   - Gradle: mobile/android/gradle/verification-metadata.xml enforces SHA-256 on every artifact,
#     whichever host served it.
#   - Maven: a mirror cannot set checksumPolicy in settings.xml, so this script also sets
#     MAVEN_ARGS=--strict-checksums (via $GITHUB_ENV) and Maven then fails on a checksum
#     mismatch instead of warning. The checksum files come from the same host as the jars, so
#     this catches corruption, not a malicious mirror; that residual risk is accepted for CI.
#
# Idempotent. The URL must be https; override with CENTRAL_MIRROR_URL.
set -euo pipefail

MIRROR_URL="${CENTRAL_MIRROR_URL:-https://maven-central.storage-download.googleapis.com/maven2/}"

# One allowlist, the same as backend/Dockerfile's: https, a host and a path, nothing that could
# break out of the XML or the Kotlin string, no user info (it would be echoed to the job log), and
# no newline (bash's =~ matches the whole value, not line by line).
if [[ ! "$MIRROR_URL" =~ ^https://[A-Za-z0-9._~/-]+(:[0-9]{1,5})?(/[A-Za-z0-9._~/-]*)?$ ]]; then
  echo "use-central-mirror: CENTRAL_MIRROR_URL must be a plain https URL" >&2
  exit 1
fi

# --- Maven -------------------------------------------------------------------------------------
m2="$HOME/.m2"
settings="$m2/settings.xml"
mkdir -p "$m2"
mirror_xml="    <mirror>
      <id>central-mirror</id>
      <name>Maven Central mirror (CI)</name>
      <url>$MIRROR_URL</url>
      <mirrorOf>central</mirrorOf>
    </mirror>"

if [ ! -f "$settings" ]; then
  cat > "$settings" <<XML
<?xml version="1.0" encoding="UTF-8"?>
<settings xmlns="http://maven.apache.org/SETTINGS/1.2.0">
  <mirrors>
$mirror_xml
  </mirrors>
</settings>
XML
elif ! grep -q '<id>central-mirror</id>' "$settings"; then
  # setup-java writes a settings.xml (servers); keep it and add the mirror.
  MIRROR_XML="$mirror_xml" python3 -I - "$settings" <<'PY'
import os, sys
p = sys.argv[1]
s = open(p, encoding="utf-8").read()
m = os.environ["MIRROR_XML"]
if "<mirrors>" in s:
    s = s.replace("<mirrors>", "<mirrors>\n" + m, 1)
elif "</settings>" in s:
    s = s.replace("</settings>", "  <mirrors>\n" + m + "\n  </mirrors>\n</settings>", 1)
else:
    sys.exit("use-central-mirror: unrecognised settings.xml")
open(p, "w", encoding="utf-8").write(s)
PY
fi

# --- Gradle ------------------------------------------------------------------------------------
init_dir="${GRADLE_USER_HOME:-$HOME/.gradle}/init.d"
mkdir -p "$init_dir"
cat > "$init_dir/central-mirror.init.gradle.kts" <<KTS
// Written by tools/ci/use-central-mirror.sh. CI only.
val mirrorUrl = "$MIRROR_URL"

fun RepositoryHandler.mirrorFirst() {
    val mirror = maven {
        name = "centralMirror"
        setUrl(mirrorUrl)
        // Plugin marker artifacts (<plugin id>.gradle.plugin) are generated per host: the portal's
        // bytes differ from Central's, and verification-metadata.xml holds the portal's. Leave
        // markers to the portal; everything they point at (the real jars) comes from the mirror.
        content {
            excludeModuleByRegex(".*", ".*[.]gradle[.]plugin")
            // Google's own artifacts come from Google's repository, never the mirror: some (such as
            // com.android.tools.build:transform-api) exist on both with different bytes, and
            // verification-metadata.xml holds Google's. Google's repository doesn't rate-limit CI.
            excludeGroupByRegex("com[.]android([.].*)?")
            excludeGroupByRegex("androidx([.].*)?")
            excludeGroupByRegex("com[.]google[.]android([.].*)?")
            excludeGroupByRegex("com[.]google[.]firebase([.].*)?")
        }
    }
    remove(mirror)
    addFirst(mirror)
}

// A settings file (or a settings plugin: Flutter's does this) can centralise repositories with
// dependencyResolutionManagement. Then Gradle rejects repositories added to a project, so the
// mirror goes there instead. Only PREFER_PROJECT, the default, still reads project repositories.
var projectRepositoriesAllowed = true

// Plugin repositories. The mirror goes in front before the settings file runs (beforeSettings),
// because the settings file's own plugins {} block resolves before settingsEvaluated; the file's
// pluginManagement { repositories { ... } } then appends after it, so ITS order is kept
// (google(), mavenCentral(), the portal ...). Nothing of ours is added in between. Only when the
// file declared none, which means "Gradle's default" (the plugin portal; Flutter's included build
// does this), is the portal added back afterwards: the mirror alone would replace the default, and
// plugin marker artifacts exist only on the portal.
beforeSettings {
    pluginManagement.repositories.mirrorFirst()
}

settingsEvaluated {
    if (pluginManagement.repositories.size == 1) pluginManagement.repositories.gradlePluginPortal()

    dependencyResolutionManagement.repositories.mirrorFirst()
    projectRepositoriesAllowed =
        dependencyResolutionManagement.repositoriesMode.get() == RepositoriesMode.PREFER_PROJECT
}

allprojects {
    buildscript.repositories.mirrorFirst()
    if (projectRepositoriesAllowed) {
        repositories.mirrorFirst()
    }
}
KTS

# --- Strict checksums for Maven (CI only) ------------------------------------------------------
if [ -n "${GITHUB_ENV:-}" ]; then
  echo "MAVEN_ARGS=--strict-checksums" >> "$GITHUB_ENV"
fi

echo "use-central-mirror: Maven and Gradle now ask $MIRROR_URL first"
