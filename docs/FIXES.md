

## B31 — Compression target no longer adjustable (1.2.1 / 126)

**Symptom.** There was no way in the app to change the compression target.

**Cause.** The F59 Settings restructure removed the Compression section
(including its slider) in favour of a link to the Compress page, but the
Compress page never exposed the target.

**Fix.** Restored the target slider under Settings → Advanced as
`CompressionTargetRow` (40–500 KB, 10 KB steps, snapped and persisted on
release), reusing the localized `settings_compress_*` strings; Compress reads
the persisted value reactively. Verified on device and in the prototype.
