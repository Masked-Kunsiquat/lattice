---
paths:
  - "lattice/app/aboutlibraries/**"
  - "**/licenses/**"
---

# Open-source licenses

Settings → "Open-source licenses" (#134) lists every library the build packs. The AboutLibraries Gradle plugin (`com.mikepenz.aboutlibraries.plugin.android`, build-time only, applied to `app`) writes each variant's dependencies to `res/raw/aboutlibraries.json` at build time, in `offlineMode` (no license or funding lookups), so the list cannot fall out of date. Offline it cannot fetch license texts: they live in `app/aboutlibraries/licenses/` (Apache 2.0, BSD-3-Clause, MIT, SQLCipher's license, matched by the license id the export uses), and Material Symbols, not a dependency, is `app/aboutlibraries/libraries/material-symbols.json`; GTE small, the model in `shared/meaning`, is `gte-small.json` beside it. `RawLicenseSource` (app) reads the file for settings' `LicenseSource`. `:lattice:app:checkLicenseTexts` (run by `lint` and `check`) fails when a release dependency names a license with no bundled text, except Google's ML Kit and Android SDK terms, which are links; add the text there when it fails.
