#!/usr/bin/env bash
# Builds "Schedule Tracker.app" and a .dmg for Apple Silicon into target/release.
#
#   scripts/release/package-macos.sh                 # ad-hoc signed; runs on this Mac only
#   source packaging/macos/signing.env && scripts/release/package-macos.sh   # Developer ID + notarization
#
# Environment: DEVELOPER_ID, NOTARY_PROFILE or APPLE_ID/APPLE_TEAM_ID/APPLE_APP_PASSWORD (see
# packaging/macos/signing.env.example), APP_VERSION (defaults to the pom version without -SNAPSHOT),
# BUILD_NUMBER (CFBundleVersion, defaults to APP_VERSION), SKIP_TESTS=1.
set -euo pipefail
cd "$(dirname "$0")/../.."

APP_NAME="Schedule Tracker"
MAIN_CLASS="app.App"
BUNDLE_ID="$(sed -n 's/^bundleId=//p' src/main/resources/app/build.properties)"
POM_VERSION="$(mvn -q -B -ntp org.apache.maven.plugins:maven-help-plugin:3.5.1:evaluate -Dexpression=project.version -DforceStdout)"
APP_VERSION="${APP_VERSION:-${POM_VERSION%-SNAPSHOT}}"
BUILD_NUMBER="${BUILD_NUMBER:-${APP_VERSION}}"
DEVELOPER_ID="${DEVELOPER_ID:-}"
ENTITLEMENTS="packaging/macos/entitlements.plist"
WORK="target/package"
OUT="target/release"
APP="${WORK}/image/${APP_NAME}.app"
DMG="${OUT}/ScheduleTracker-${APP_VERSION}-arm64.dmg"
# JDK modules: java.base/java.desktop/java.sql come from jdeps; the rest are reached reflectively or via
# ServiceLoader (Logback, Flyway, JNA, Jackson), and jdk.localedata gives non-English date/time formats.
MODULES="java.base,java.desktop,java.sql,java.logging,java.naming,java.management,jdk.unsupported,jdk.localedata,javafx.controls,javafx.fxml"

log() { printf '\n==> %s\n' "$*"; }

[ "$(uname -m)" = "arm64" ] || { echo "Build on Apple Silicon: the bundled runtime is arm64." >&2; exit 1; }

if [ "${SKIP_TESTS:-0}" != "1" ]; then
    log "Running tests"
    mvn -B -ntp verify
fi

log "Collecting jars"
rm -rf "${WORK}" "${OUT}"
mkdir -p "${WORK}/input/native" "${OUT}"
mvn -q -B -ntp -DskipTests package dependency:copy-dependencies \
    -DincludeScope=runtime -DexcludeGroupIds=org.openjfx -DoutputDirectory="${WORK}/input"
cp "target/schedule-tracker-${POM_VERSION}.jar" "${WORK}/input/"

log "Moving native libraries out of jars"
# Apple's notary service inspects jars and rejects unsigned native code inside them, and libraries
# extracted to /tmp at run time would be unsigned. The arm64 libraries are pulled out to app/native,
# signed with the app, and loaded from there (see the --java-options below); all others are removed.
unzip -p "${WORK}"/input/sqlite-jdbc-*.jar org/sqlite/native/Mac/aarch64/libsqlitejdbc.dylib \
    > "${WORK}/input/native/libsqlitejdbc.dylib"
unzip -p "${WORK}"/input/jna-*.jar com/sun/jna/darwin-aarch64/libjnidispatch.jnilib \
    > "${WORK}/input/native/libjnidispatch.jnilib"
for lib in "${WORK}"/input/native/*; do
    file -b "${lib}" | grep -q 'Mach-O.*arm64' || { echo "Not an arm64 library: ${lib}" >&2; exit 1; }
done
for jar in "${WORK}"/input/*.jar; do
    natives="$(unzip -Z1 "${jar}" | grep -E '\.(dylib|jnilib|so|dll|a)$' || true)"
    if [ -n "${natives}" ]; then
        # Entry names in these jars contain no spaces.
        # shellcheck disable=SC2086
        zip -q -d "${jar}" ${natives}
    fi
done

log "Building runtime image"
JMODS="$(scripts/release/fetch-javafx-jmods.sh)"
jlink --module-path "${JMODS}" --add-modules "${MODULES}" \
    --strip-debug --no-header-files --no-man-pages --strip-native-commands --compress zip-6 \
    --output "${WORK}/runtime"

log "Building app bundle"
jpackage --type app-image \
    --name "${APP_NAME}" \
    --app-version "${APP_VERSION}" \
    --vendor "Schedule Tracker" \
    --copyright "Copyright © $(date +%Y) Schedule Tracker" \
    --input "${WORK}/input" \
    --main-jar "schedule-tracker-${POM_VERSION}.jar" \
    --main-class "${MAIN_CLASS}" \
    --runtime-image "${WORK}/runtime" \
    --icon packaging/macos/ScheduleTracker.icns \
    --mac-package-identifier "${BUNDLE_ID}" \
    --mac-package-name "${APP_NAME}" \
    --mac-app-category productivity \
    --java-options '-Dfile.encoding=UTF-8' \
    --java-options '-Xmx768m' \
    --java-options '-Djna.nounpack=true' \
    --java-options '-Djna.boot.library.path=$APPDIR/native' \
    --java-options '-Dorg.sqlite.lib.path=$APPDIR/native' \
    --java-options '-Dorg.sqlite.lib.name=libsqlitejdbc.dylib' \
    --dest "${WORK}/image"

log "Writing Info.plist entries"
PLIST="${APP}/Contents/Info.plist"
plutil -replace CFBundleDisplayName -string "${APP_NAME}" "${PLIST}"
plutil -replace CFBundleVersion -string "${BUILD_NUMBER}" "${PLIST}"
plutil -replace LSMinimumSystemVersion -string "12.0" "${PLIST}"
plutil -replace LSApplicationCategoryType -string "public.app-category.productivity" "${PLIST}"
plutil -replace NSHighResolutionCapable -bool YES "${PLIST}"
plutil -replace NSSupportsAutomaticGraphicsSwitching -bool YES "${PLIST}"
# Opt in to dark mode for native chrome (title bars, menus, dialogs).
plutil -replace NSRequiresAquaSystemAppearance -bool NO "${PLIST}"
plutil -replace NSHumanReadableCopyright -string "Copyright © $(date +%Y) Schedule Tracker" "${PLIST}"
plutil -lint "${PLIST}"

if [ -n "${DEVELOPER_ID}" ]; then
    IDENTITY="${DEVELOPER_ID}"
    SIGN_OPTIONS=(--options runtime --timestamp)
else
    # Apple Silicon refuses to run unsigned code; ad-hoc signing makes a local, non-distributable build.
    echo "DEVELOPER_ID not set: ad-hoc signing (this build runs on this Mac only)."
    IDENTITY="-"
    SIGN_OPTIONS=()
fi

sign_app() {
    log "Signing ${APP} as ${IDENTITY}"
    # Inside out: every Mach-O file, then the runtime bundle, then the app with its entitlements.
    while IFS= read -r -d '' file; do
        if file -b "${file}" | grep -q 'Mach-O'; then
            codesign --force "${SIGN_OPTIONS[@]+"${SIGN_OPTIONS[@]}"}" --sign "${IDENTITY}" "${file}"
        fi
    done < <(find "${APP}/Contents/app" "${APP}/Contents/runtime" "${APP}/Contents/MacOS" -type f -print0)
    codesign --force "${SIGN_OPTIONS[@]+"${SIGN_OPTIONS[@]}"}" --sign "${IDENTITY}" "${APP}/Contents/runtime"
    codesign --force "${SIGN_OPTIONS[@]+"${SIGN_OPTIONS[@]}"}" --entitlements "${ENTITLEMENTS}" \
        --sign "${IDENTITY}" "${APP}"
    codesign --verify --deep --strict --verbose=2 "${APP}"
}

can_notarize() {
    [ -n "${DEVELOPER_ID}" ] && { [ -n "${NOTARY_PROFILE:-}" ] \
        || { [ -n "${APPLE_ID:-}" ] && [ -n "${APPLE_TEAM_ID:-}" ] && [ -n "${APPLE_APP_PASSWORD:-}" ]; }; }
}

notarize() {
    local file="$1" result="${WORK}/notary-$(basename "$1").json"
    log "Notarizing $(basename "${file}") (this can take a few minutes)"
    local credentials=()
    if [ -n "${NOTARY_PROFILE:-}" ]; then
        credentials=(--keychain-profile "${NOTARY_PROFILE}")
    else
        credentials=(--apple-id "${APPLE_ID}" --team-id "${APPLE_TEAM_ID}" --password "${APPLE_APP_PASSWORD}")
    fi
    xcrun notarytool submit "${file}" "${credentials[@]}" --wait --output-format json > "${result}" || true
    local status id
    status="$(plutil -extract status raw -o - "${result}" 2>/dev/null || echo unknown)"
    if [ "${status}" != "Accepted" ]; then
        id="$(plutil -extract id raw -o - "${result}" 2>/dev/null || true)"
        echo "Notarization ${status}." >&2
        [ -n "${id}" ] && xcrun notarytool log "${id}" "${credentials[@]}" >&2 || cat "${result}" >&2
        exit 1
    fi
}

sign_app

if can_notarize; then
    # The app is notarized and stapled on its own first, so it also opens offline once copied out of the dmg.
    ditto -c -k --keepParent "${APP}" "${WORK}/app.zip"
    notarize "${WORK}/app.zip"
    xcrun stapler staple "${APP}"
elif [ -n "${DEVELOPER_ID}" ]; then
    echo "Notarization credentials not set: skipping notarization." >&2
fi

log "Building disk image"
STAGING="${WORK}/dmg"
mkdir -p "${STAGING}"
ditto "${APP}" "${STAGING}/${APP_NAME}.app"
ln -s /Applications "${STAGING}/Applications"
hdiutil create -quiet -volname "${APP_NAME}" -srcfolder "${STAGING}" -fs HFS+ -format UDZO -ov "${DMG}"

if [ -n "${DEVELOPER_ID}" ]; then
    codesign --force --timestamp --sign "${IDENTITY}" "${DMG}"
fi
if can_notarize; then
    notarize "${DMG}"
    xcrun stapler staple "${DMG}"
    spctl --assess --type open --context context:primary-signature --verbose=2 "${DMG}"
fi

log "Verifying the app inside the disk image"
MOUNT="$(mktemp -d)"
hdiutil attach -quiet -nobrowse -readonly -mountpoint "${MOUNT}" "${DMG}"
trap 'hdiutil detach -quiet "${MOUNT}" 2>/dev/null || true' EXIT
codesign --verify --deep --strict "${MOUNT}/${APP_NAME}.app"
if can_notarize; then
    spctl --assess --type execute --verbose=2 "${MOUNT}/${APP_NAME}.app"
fi
hdiutil detach -quiet "${MOUNT}"
trap - EXIT

(cd "${OUT}" && shasum -a 256 "$(basename "${DMG}")" > "$(basename "${DMG}").sha256")
log "Done"
echo "App: ${APP}"
echo "Disk image: ${DMG} ($(du -h "${DMG}" | cut -f1))"
cat "${DMG}.sha256"
