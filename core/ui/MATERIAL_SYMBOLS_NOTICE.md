# Material Symbols

The XML vector drawables in `src/commonMain/composeResources/drawable/` are Material Symbols (Rounded, weight 400, 24 px) by Google, from https://github.com/google/material-design-icons, licensed under the Apache License, Version 2.0 (full text in `src/commonMain/composeResources/files/licenses/material-symbols-LICENSE.txt`, which Compose resources package into the APK; also https://www.apache.org/licenses/LICENSE-2.0)

They were changed for Compose Multiplatform: every `android:fillColor` is set to `#000000` and the `android:tint` attribute is removed.

To add or refresh icons:

```bash
python -I tools/fetch_icons.py core/ui/src/commonMain/composeResources/drawable <name>[:fill] ...
```
