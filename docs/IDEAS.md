# Ideas from other mobile phones' galleries

Reviewed 2026-11-18 against the system galleries on other mobile phones.
PocketGallery is fully offline (no INTERNET), so cloud-only features are
listed as “not applicable” unless an offline variant exists.

## What other galleries do well

| Area | Other system galleries | PocketGallery today |
| --- | --- | --- |
| Grid scrubbing | Year/month scrubber with a date bubble | Fast-scroll thumb with month hint |
| Viewer gestures | Swipe down to close, pinch/double-tap zoom | Pull-down close (new), pinch/double-tap |
| Organising | Favourites, hidden album, trash | Custom albums + archive flag |
| Search | OCR/text, objects, places, people | OCR text, filenames, album names |
| Cleanup | “Free up space”, duplicates, blurry shots | Batch compress (size target) |
| Editing | Crop/rotate/filter, collage | None |
| Playback | Video player with gestures, live photos | Video thumbnails, system playback |
| Sharing | Batch share + optional cloud links | Batch share + SAF export (offline) |
| Transitions | Zoom-from-thumb | Instant page |

## Recommended next steps (offline, high value first)

1. **Favourites + hidden album** — a DB flag like `archived` already proves the
   pattern; add a heart toggle and a "Hidden" filter. Zero storage cost.
2. **Recently deleted with restore** — the app already uses the OS trash; add
   a list of recently trashed DB rows (ids kept before sync removes them) and
   a restore path via MediaStore.
3. **Auto albums** — Screenshots, Camera, Downloads, “Large photos”,
   “Not backed up”. The style heuristic (`SCREENSHOTISH`) is already there.
4. **Duplicate / near-duplicate finder** — hash (size + dimensions + optional
   perceptual hash) offline; group by capture time and resolution. Pairs well
   with the compress feature.
5. **Blur / low-quality suggestions** — variance-of-Laplacian on a small
   decode; flags blurry shots for deletion review.
6. **Search by date and album filter chips** — FTS already indexes text;
   add `before:/after:` parsing and per-album filtering.
7. **Viewer transitions** — shared-element zoom from grid cell to viewer
   (Compose `SharedTransitionLayout`), matching the system-gallery feel.
8. **Batch share / export** — implemented in 0.9.0: `ACTION_SEND_MULTIPLE`
   from the selection bar plus a SAF export folder; no network permission
   needed.
9. **Slideshow** — full-screen timed paging with a keep-screen-on flag.
10. **Rotate / crop (non-destructive copy)** — write a new MediaStore item and
    keep the original row untouched; reuse the compression backup pipeline.
11. **Video playback controls** — in-app player with play/pause/seek and
    mute; today videos open the system player.
12. **Storage dashboard** — total indexed size, compressed savings, backup
    folder size, purge action (the data already exists).
13. **Per-photo tags/notes** — free-form text searchable through the same FTS
    index; useful for receipts/documents.
14. **Gesture polish** — pager overscroll bounce at the first/last photo,
    double-tap to fill/fit, and a “back to top” affordance.

## Deliberately skipped

- Cloud sync, shared albums, “Memories” video generation, people/places
  recognition that needs models or network: out of scope while the app is
  offline-only and bundled.
