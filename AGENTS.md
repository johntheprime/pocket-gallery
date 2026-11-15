# Working rules

- Verify every change with `./gradlew testDebugUnitTest assembleDebug`; build releases with `./scripts/build-release.sh`.
- Ship TODO items one at a time (`docs/TODO.md`): implement → unit-test the logic → build + install → user verifies → check the box → commit for that item.
- Install with `./scripts/adb-wireless.sh install-debug` or `install-release`. Switching debug/release keys needs `ALLOW_UNINSTALL=1` (wipes app data).
- Never add `INTERNET`; use offline/bundled dependencies only.
- Room `IN (...)` queries do not preserve argument order — reorder results to the caller's list.
- Compose: never nest a lazy scrollable inside `verticalScroll`; use one `LazyColumn` with `item`/`items`. Top/bottom bars need opaque backgrounds.
- Record fixes in `docs/FIXES.md`, feature requests in `docs/FEATURES.md`; update docs when behaviour changes.
- One topic per commit; keep Chinese (`values/`) and English (`values-en/`) strings in sync.
