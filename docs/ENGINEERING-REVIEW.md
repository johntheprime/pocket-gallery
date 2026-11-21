# Engineering Review — pocket-gallery

Date: 2026-11-21

## Strengths
- Offline-only (no INTERNET permission), bundled ML Kit, Room + Compose M3.
- Tested core logic (BatchLoop, MonthSections, SelectionSwipe, etc.).
- Strong i18n (zh-CN/zh-TW/en), thorough docs.

## Suggested improvements / enhancements
1. Modularize: split single `:app` module into `:core`, `:data`, `:ui`.
2. Testing: add Compose UI tests + Room migration tests; raise coverage.
3. Compression: verify background dispatcher, cancellation, progress granularity.
4. MediaStore writes: centralize in `MediaWriter` with retry + consent flow.
5. OCR pipeline: WorkManager auto-scan retry/backoff + resumable chunking.
6. Search: FTS5 hit highlighting + pagination + query sanitization tests.
7. Root extras: implement or cut experimental Paddle engine.
8. Performance: Coil cache sizing, memory pressure handling, scroll jank profiling.
9. Security/privacy: audit `su` shell + backup purge retention; verify ProGuard.
10. CI: GitHub Actions running test + assemble + lint on PRs.
11. Docs: architecture diagram + module boundaries; keep TODO/FEATURES in sync.
12. Versioning: validate versionCode increment in release script.
