#!/usr/bin/env bash
# Downloads the JavaFX jmods for Apple Silicon (once, into a cache) and prints their directory.
# jlink needs jmods rather than the Maven jars so JavaFX's native libraries live inside the runtime
# image, where they are signed with the app, instead of being extracted to ~/.openjfx at run time.
set -euo pipefail

VERSION="21.0.13"
SHA256="e7c4ac8e05e853bbef59a8cef4a7210118341ad81455a468f0abca3d3fb37347"
ARCHIVE="openjfx-${VERSION}_osx-aarch64_bin-jmods.zip"
URL="https://download2.gluonhq.com/openjfx/${VERSION}/${ARCHIVE}"
CACHE="${JAVAFX_JMODS_CACHE:-${HOME}/Library/Caches/schedule-tracker-build}/javafx-${VERSION}"

if [ ! -f "${CACHE}/javafx.controls.jmod" ]; then
    mkdir -p "${CACHE}"
    tmp="$(mktemp -d)"
    trap 'rm -rf "$tmp"' EXIT
    curl --fail --silent --show-error --location --output "${tmp}/${ARCHIVE}" "${URL}"
    echo "${SHA256}  ${tmp}/${ARCHIVE}" | shasum -a 256 --check --status \
        || { echo "Checksum mismatch for ${ARCHIVE}" >&2; exit 1; }
    unzip -q -o "${tmp}/${ARCHIVE}" -d "${tmp}"
    cp "${tmp}"/javafx-jmods-"${VERSION}"/*.jmod "${CACHE}/"
fi
echo "${CACHE}"
