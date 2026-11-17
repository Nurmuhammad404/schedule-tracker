# Releasing

Builds are Apple Silicon only (arm64, macOS 12+). Everything runs from `scripts/release/`.

## Local build

```sh
scripts/release/package-macos.sh   # tests, runtime image, app bundle, dmg → target/release/
scripts/release/verify-app.sh      # launches the bundle against a throwaway data folder
```

Without `DEVELOPER_ID` the app is ad-hoc signed: it runs on the Mac that built it, but Gatekeeper
blocks it elsewhere.

## Signed and notarized build

1. Install a **Developer ID Application** certificate in your login keychain and find its name:
   `security find-identity -v -p codesigning`.
2. Store notarization credentials once (an app-specific password from appleid.apple.com):
   `xcrun notarytool store-credentials schedule-tracker-notary --apple-id YOU@EXAMPLE.COM --team-id TEAMID1234`
3. `cp packaging/macos/signing.env.example packaging/macos/signing.env`, fill in the placeholders
   (the copy is git-ignored), then:
   ```sh
   source packaging/macos/signing.env && scripts/release/package-macos.sh
   ```
   The script signs every native binary inside out with the hardened runtime, notarizes and staples the
   app, builds the dmg, then signs, notarizes and staples the dmg, and finishes with `spctl` checks.

## CI

`.github/workflows/build.yml` runs on every push and pull request (macos-15, Apple Silicon): tests,
packaging, a launch check, and the dmg as a build artifact. Pushing a tag `vX.Y.Z` sets that version
and publishes a GitHub release with the dmg.

Signing and notarization in CI are enabled by these repository secrets; without them CI produces an
ad-hoc signed dmg:

| Secret | Value |
| --- | --- |
| `MACOS_CERTIFICATE` | The Developer ID Application certificate and key as a `.p12`, base64-encoded (`base64 -i cert.p12 \| pbcopy`) |
| `MACOS_CERTIFICATE_PASSWORD` | The `.p12` password |
| `MACOS_KEYCHAIN_PASSWORD` | Any random string; protects the temporary CI keychain |
| `DEVELOPER_ID` | `Developer ID Application: YOUR NAME (TEAMID1234)` |
| `APPLE_ID`, `APPLE_TEAM_ID`, `APPLE_APP_PASSWORD` | Notarization credentials |

## What the packaging does, and why

- **JavaFX from jmods, not jars**: jlink puts JavaFX's native libraries inside the runtime image, where
  they are signed with the app. With the Maven jars JavaFX would extract unsigned libraries to
  `~/.openjfx` at run time, which the hardened runtime and notarization reject.
- **Native libraries out of jars**: sqlite-jdbc and JNA ship native code inside their jars, which the
  notary service inspects and rejects when unsigned. The arm64 libraries are moved to
  `Contents/app/native`, signed, and loaded from there via `org.sqlite.lib.path` and
  `jna.boot.library.path`; every other platform's libraries are deleted from the jars.
- **Runtime modules**: from `jdeps`, plus modules used reflectively (Logback, Flyway, JNA, Jackson) and
  `jdk.localedata` for localized dates and times. A missing module shows up in `verify-app.sh`.
- **Icon**: drawn in code by `app.tools.IconGenerator`; regenerate with `scripts/release/make-icon.sh`.
