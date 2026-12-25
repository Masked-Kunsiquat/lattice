---
paths:
  - "app/aboutlibraries/**"
  - "**/licences/**"
---

# Open-source licences

Settings → "Open-source licences" (#134) lists every library the build packs. The AboutLibraries Gradle plugin (`com.mikepenz.aboutlibraries.plugin.android`, build-time only, applied to `app`) writes each variant's dependencies to `res/raw/aboutlibraries.json` at build time, in `offlineMode` (no licence or funding lookups), so the list cannot fall out of date. Offline it cannot fetch licence texts: they live in `app/aboutlibraries/licenses/` (Apache 2.0, BSD-3-Clause, SQLCipher's licence, matched by the licence id the export uses), and Material Symbols, not a dependency, is `app/aboutlibraries/libraries/material-symbols.json`. `RawLicenceSource` (app) reads the file for settings' `LicenceSource`. `:app:checkLicenceTexts` (run by `lint` and `check`) fails when a release dependency names a licence with no bundled text, except Google's ML Kit and Android SDK terms, which are links; add the text there when it fails.
