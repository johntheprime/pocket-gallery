# Offline image search — implementation design

**Status: draft for review — no code written yet.**

Goal: add two offline search features to PocketGallery, reusing the app's
existing OCR/FTS infrastructure and conventions:

1. **Similar pictures search** — given a photo, find visually similar photos
   (near-duplicates and/or same-scene-different-framing).
2. **Natural-language picture search** — type "dog on a beach", "IKEA receipt",
   "screenshot of an error dialog" and get matching photos.

Both must work with **no `INTERNET` permission** and no cloud calls: models and
indexes are bundled in the APK or generated on-device (the same constraint that
drove the bundled ML Kit OCR engine — see `docs/CONTEXT.md` §2 and the manifest
comment in `app/src/main/AndroidManifest.xml`).

Research that predates this design is in `docs/IDEAS.md` ("Offline semantic
photo search — research"). This document turns that research into a concrete,
codebase-grounded build plan.

---

## 1. How the two features relate

Both features are "nearest neighbour over a vector space". The only difference
is where the query vector comes from:

| Feature | Query vector | Index vectors | Shared? |
| --- | --- | --- | --- |
| Similar pictures | image embedding of the *query photo* | image embedding of every photo | yes — same image embeddings |
| Natural-language search | text embedding of the *query phrase* | image embedding of every photo | yes — same image embeddings |

So a single **image-embedding index** is the core asset. The two features are
thin layers on top of it:

- Similar-pictures = `topK(cosine(embed(queryPhoto), embed(eachPhoto)))`.
- NL-search = `topK(cosine(embed(queryText), embed(eachPhoto)))`, then fuse with
  the existing OCR FTS score.

Because they share the index, they should be built as one subsystem with two
entry points, not two independent features.

There is also a much cheaper, model-free technique that overlaps with
"similar pictures": **perceptual hashing** (dHash/aHash). It detects
*near-duplicates / re-encoded copies* but not *semantic* similarity (a dog
photo and a different dog photo are far apart under dHash). This design keeps
both, because dHash is nearly free and the app already tracks it as a deferred
idea (`PLAN.md` §"Deferred": *"dHash dedup (technique proven in
a local desktop screenshot pipeline)"*).

**Recommendation — layered:**

- **dHash** → cheap exact/near-duplicate detection (find duplicates, "this file
  was re-saved"), ~64-bit per photo, no model.
- **CLIP image embeddings** → semantic similarity and natural-language search,
  one shared index, one bundled model.

---

## 2. Hard constraints (from `docs/CONTEXT.md`, `AGENTS.md`, `PLAN.md`)

| Constraint | Consequence for this feature |
| --- | --- |
| No `INTERNET`, manifest declares none | Model + tokenizer + vocab bundled in `assets/`; no "thin"/"latest" variants that download at runtime |
| Offline/bundled deps only | ONNX Runtime / TFLite from Maven is fine (it never phones home); any model conversion happens on the dev Mac, not on-device |
| `minSdk 31` (Android 12+), phone = rooted Android phone (China ROM, Android 13) | NNAPI available; CPU fallback mandatory (GPU delegate is unreliable on this ROM) |
| Single `:app` module, Kotlin + Compose M3 + Room, manual service locator (`Container`) | New code follows the `OcrEngine`/`OcrPipeline`/`OcrScanWorker` patterns verbatim |
| One commit per topic; `./gradlew testDebugUnitTest assembleDebug` before each | Ship in small phases (see §10); pure logic must stay framework-free and unit-testable (like `ParallelBatch`, `CompressionMath`, `WatermarkFilter`) |
| Feature → minor version bump; `versionCode` always +1 | This is a feature: `0.18.0/62 → 0.19.0/63` (and +1 per shipped phase) |
| Bilingual strings (`values/`, `values-en/`, `values-zh-rCN/`, `values-zh-rTW/`) in sync | Every new string in all four locales |
| Room `IN (...)` does not preserve argument order | Re-sort result ids to the caller's list (already done in `GalleryRepository.photos`) |
| Room 10k-row `SELECT *` overflows CursorWindow | Page all bulk reads (already done via `PagedIds`) |

---

## 3. Model & runtime decision

### 3.1 Candidate models

| Model | Image encoder | Text encoder | Joint dim | Size (approx, quantized) | Notes |
| --- | --- | --- | --- | --- | --- |
| **MobileCLIP-S0** | ~11M params | ~20M params | 512 | **~50–70 MB INT8** total | Built for mobile; the strongest size/quality trade-off; 256×256 input |
| OpenCLIP ViT-B/32 | 151M | 63M | 512 | ~150 MB fp16, larger INT8 | Better zero-shot, clearly too big to bundle comfortably |
| MobileNet + USE (MediaPipe embedders) | — | — | — | — | **Rejected**: image & text embedders are *not* aligned in one space, so cross-modal search would be meaningless |

**Recommendation: MobileCLIP-S0**, exported to ONNX with INT8 weights, bundled
in `app/src/main/assets/`. The closest runnable Android reference is
`shubham0204/CLIP-Android` (CLIP image/text encoders on ONNX Runtime with a
bundled tokenizer), which this design follows.

If size is unacceptable, fall back to a CLIP ViT-B/32 **image-encoder-only**
first for similar-pictures, and add the text tower later for NL search. But
MobileCLIP-S0's whole dual-encoder at ~60 MB is already acceptable (the bundled
ML Kit Chinese OCR model already costs ~20–40 MB and that was accepted).

### 3.2 Runtime: ONNX Runtime vs TFLite

| | ONNX Runtime (Android) | TensorFlow Lite |
| --- | --- | --- |
| CLIP support | ✓ (reference project uses it) | ✓ but Transformer ops need care |
| NNAPI / GPU delegate | NNAPI + XNNPACK; CPU solid | NNAPI + GPU; CPU solid |
| Dep size | ~30–50 MB AAR (all ABIs) | ~few MB (bundles per-ABI) |
| Text tokenizer | bring your own (bundled) | bring your own |

**Recommendation: ONNX Runtime** (`com.microsoft.onnxruntime:onnxruntime-android`),
because the reference implementation and MobileCLIP export path are proven with
it. Keep CPU/XNNPACK as the primary execution provider and try NNAPI behind a
feature flag — MIUI NNAPI on this device is not guaranteed.

> Important: ONNX Runtime AARs ship all four ABIs. The release build can use
> `abiFilters`/splits to keep the APK to arm64 only (the target phone) — the
> project already accepts large bundled models, but this is worth doing.

### 3.3 Model artifacts to bundle (`assets/models/`)

```
assets/
  models/
    mobileclip_s0_image.onnx        # image encoder (indexing + similar-pic query)
    mobileclip_s0_text.onnx         # text encoder  (NL query only)
    bpe_vocab.json                  # CLIP BPE vocabulary
    bpe_merges.txt                  # CLIP BPE merges
  (optional) quantized variants if ONNX dynamic-quant is not enough
```

The text encoder is only needed for NL search; similar-pictures alone needs only
the image encoder. Keep them as two files so a future "similar-pictures-only"
build can drop the text tower.

Image preprocessing must match MobileCLIP-S0: decode → resize (short side →
256) → center-crop 256×256 → normalize with the model's mean/std. This is pure,
testable code and belongs in an `ImagePreprocessor` (framework-free like
`CompressionMath`), taking a decoded `Bitmap`/pixel buffer.

---

## 4. Shared subsystem: the embedding index

Mirror the OCR subsystem almost one-for-one. This is the strongest argument for
the design being low-risk: every moving part already has a proven twin in the
codebase.

| OCR subsystem (existing) | Embedding subsystem (new) |
| --- | --- |
| `OcrEngine` (`data/ocr/OcrModels.kt`) | `EmbeddingEngine` — `imageEmbed()` / `textEmbed()` |
| `OcrPipeline` (`data/ocr/OcrPipeline.kt`) | `EmbeddingPipeline` — `scanAll()`, `pendingCount()`, per-photo encode |
| `OcrScanWorker` (`ocr/OcrScanWorker.kt`) | `EmbeddingIndexWorker` |
| `OcrLineEntity` / `OcrLineDao` | `PhotoEmbeddingEntity` / `EmbeddingDao` |
| `ocr_lines` rows + `engine_version` | `photo_embeddings` rows + `modelVersion` |
| `OcrStatus` per photo | `embedStatus` per photo (or reuse a status enum) |
| ML Kit bundled dep | ONNX Runtime + bundled assets |
| `ParallelBatch` | reused as-is |

### 4.1 `EmbeddingEngine` interface

```kotlin
// data/embedding/EmbeddingEngine.kt
interface EmbeddingEngine {
    /** e.g. "mobileclip-s0-int8-256" — stored on every embedding row so a
     *  model upgrade can lazily re-encode, exactly like OCR engine_version. */
    val version: String
    val dim: Int                     // 512 for MobileCLIP-S0

    suspend fun embedImage(pixels: FloatArray, width: Int, height: Int): FloatArray
    suspend fun embedText(text: String): FloatArray

    /** Separate session per batch worker (native sessions are not thread-safe). */
    fun newSession(): EmbeddingEngine = this
    fun close() = Unit
}
```

`embedImage` takes a *preprocessed* pixel buffer (not a `Uri`), so the pure
preprocessing is tested without the runtime and the engine stays a thin ONNX
wrapper — mirroring how `OcrEngine` takes a normalized `OcrInput`.

### 4.2 `PhotoEmbeddingEntity` + `EmbeddingDao` (Room schema v7)

```kotlin
@Entity(
    tableName = "photo_embeddings",
    indices = [Index("photoId"), Index("embedStatus")],
    foreignKeys = [ForeignKey(
        entity = PhotoEntity::class, parentColumns = ["id"],
        childColumns = ["photoId"], onDelete = ForeignKey.CASCADE)],
)
data class PhotoEmbeddingEntity(
    @PrimaryKey val photoId: Long,          // = MediaStore _ID (mirrors PhotoEntity)
    val vector: ByteArray,                  // fp16 or int8, little-endian, dim*2 bytes
    val dim: Int,
    val modelVersion: String,
    val indexedAtMs: Long,
)
```

Storage size: 512-dim **fp16** = 1024 bytes/photo. 10k photos ≈ 10 MB; 50k ≈
50 MB — fine in SQLite as a BLOB. fp32 (2 KB/photo) is also acceptable at 10k
but fp16 halves it with negligible ranking loss. Consider **int8** (512 B/photo)
only after measuring; it needs a per-model scale factor.

A separate `dHash` column or table for perceptual hashes (64-bit `Long` per
photo) is even cheaper and can live on `PhotoEntity` directly or a tiny
`photo_hashes` table.

```kotlin
@Dao
interface EmbeddingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<PhotoEmbeddingEntity>)

    @Query("SELECT * FROM photo_embeddings WHERE photoId = :photoId")
    suspend fun byPhoto(photoId: Long): PhotoEmbeddingEntity?

    /** Paged bulk read for the scan queue — never an unbounded SELECT *. */
    @Query("SELECT * FROM photo_embeddings LIMIT :limit OFFSET :offset")
    suspend fun page(limit: Int, offset: Int): List<PhotoEmbeddingEntity>

    @Query("SELECT photoId FROM photo_embeddings WHERE modelVersion != :modelVersion")
    suspend fun stalePhotoIds(modelVersion: String): List<Long>
}
```

For similar-pictures and NL search, the query side needs *all* vectors in memory.
Load them once into a `FloatArray` matrix on first use and keep it cached (10k ×
512 × 2 bytes = 10 MB — acceptable). Invalidate the cache when the DAO changes.

### 4.3 `EmbeddingPipeline` (mirror `OcrPipeline`)

```kotlin
// data/embedding/EmbeddingPipeline.kt
class EmbeddingPipeline(
    context: Context,
    engine: EmbeddingEngine,
    private val photoDao: PhotoDao,
    private val embeddingDao: EmbeddingDao,
    private val engineFactory: () -> EmbeddingEngine = { engine },
) {
    val engineVersion = engine.version

    suspend fun pendingCount(): Int           // photos without an embedding
    suspend fun scanAll(onProgress: (Int, Int) -> Unit, isCancelled: () -> Boolean): EmbedSummary

    // per-photo: mark RUNNING → decode → preprocess → embedImage → upsert
    suspend fun embedPhoto(photoId: Long)
}
```

Reuse `ParallelBatch.forEach` and `PagedIds.load` exactly as `OcrPipeline` does
(workers sized from cores/RAM, cancellation polled per item, sessions released
in `finally`). The per-photo flow is: `PhotoDao.allImageIds` paged → skip videos
→ decode via `BitmapFactory` with `inSampleSize` → `ImagePreprocessor` →
`engine.embedImage` → `EmbeddingDao.upsertAll`.

### 4.4 `EmbeddingIndexWorker` (mirror `OcrScanWorker`)

A `CoroutineWorker` with a foreground notification ("正在建立图片索引…" /
"Indexing photos…"), resumable by construction (status persisted per photo),
`setForeground`, `isStopped` cancellation. Identical shape to
`OcrScanWorker`; new `UNIQUE_WORK = "embed-index"`, new notification channel.

Indexing is **manual-only by default** (mirror OCR's locked decision) and also
offered as an opt-in "index for visual search" toggle in Settings → Automation,
so it never silently burns battery over 10k photos.

---

## 5. Ranking & query

### 5.1 Cosine similarity (shared)

```kotlin
// data/embedding/VectorMath.kt  — pure, unit-tested
object VectorMath {
    fun dot(a: FloatArray, b: FloatArray): Float
    fun cosine(a: FloatArray, b: FloatArray): Float   // L2-normalize once, then dot
    fun topK(query: FloatArray, matrix: List<FloatArray>, k: Int): List<Pair<Int, Float>>
}
```

Normalize vectors to unit length **at index time** (store L2-normalized), so
query = a single dot product per photo. Brute force over 10k photos is ~5M
multiply-adds ≈ a few ms single-threaded; parallelize over coroutines and it's
well under one frame of jank. An IVF/PQ ANN index is **not** needed until the
library is past ~50k — note it as a later option only.

### 5.2 Hybrid ranking (NL search fuses with OCR FTS)

Pure CLIP has no idea about OCR text inside a screenshot, and the existing FTS
index is excellent at exact words. Fuse them, like `docs/IDEAS.md` recommends:

```
rank(photo) = α * cosine(textEmbed, imageEmbed[photo])
            + β * ftsScore(photo, query)          // existing SearchDao + BigramTokenizer
```

- `ftsScore` = 1.0 if the photo has an OCR/album/filename FTS hit, else 0 (or a
  BM25-style score).
- α/β tunable constants (start `α=0.7, β=0.3`). Pure, unit-testable.

This matters for the app's actual content: **screenshot-heavy Chinese technical
photos** where the OCR words are the ground truth and CLIP is secondary.

---

## 6. Feature A — similar pictures search

### 6.1 Entry points

- **From the detail viewer**: a "find similar" action in the viewer's bottom
  bar (`DetailScreen`), next to compress/archive/link. It swaps the viewer's
  photo list to the top-N similar photos (reusing the existing
  `enterNeighbors`/`exitNeighbors` list-swap pattern in `DetailViewModel`), or
  pushes a results list.
- **From a photo's long-press / selection overflow** (optional, later).
- **A "duplicates" finder in Settings → Cleanup** (dHash-based, see §6.3).

### 6.2 Embedding-based similarity

Given the current photo `p`:
1. Get/encode `embed(p)` (already indexed, or encode on the fly if missing).
2. `topK(embed(p), matrix, k=20)` excluding `p` itself.
3. Re-sort ids to display order (`GalleryRepository.photos` already handles the
   `IN (...)` ordering pitfall), filter out archived if the viewer came from the
   gallery, drop videos by default.

Threshold: show only results with cosine ≥ `0.8` (tunable) or "no similar
photos found". Exact threshold tuning happens on-device.

### 6.3 dHash near-duplicate detection (cheap, no model)

This is the "duplicates" feature that pairs with the compress/save-space story
(already in `docs/IDEAS.md` item 4 and `PLAN.md` deferred list):

- `dHash` on a small 9×8 grayscale decode → 64-bit fingerprint; Hamming
  distance ≤ `N` (e.g. 5) = near-duplicate.
- Storage: one `Long` per photo (`photo_hashes` table or a column on
  `PhotoEntity`).
- Query: brute-force Hamming over 10k `Long`s is microseconds.
- UX: "Find duplicates" groups photos by capture-time + resolution, flags
  clusters for review (never auto-delete — the app has no delete, see
  `docs/FEATURES.md` B25).

This is fully independent of the embedding model and can ship first with zero
APK growth, de-risking the whole effort.

---

## 7. Feature B — natural-language picture search

### 7.1 Query flow

In `SearchViewModel`, add a **mode** alongside the existing FTS text search:

1. User types a phrase and toggles "按语义搜索 / Search by meaning" (or it's
   always on, see §7.2).
2. `Container.embeddingEngine.embedText(phrase)` → text vector.
3. `topK` over the image matrix → photo ids.
4. Fuse with FTS (§5.2), re-sort, emit results.

Text encoding is one forward pass (~few–tens of ms), fast enough to run on every
debounced query. Keep the text-encoder session warm.

### 7.2 UX decision (needs user confirmation)

Two options:

- **(a) A toggle** "meaning / text" in the Search screen — keeps exact FTS and
  semantic search clearly separated; lowest surprise.
- **(b) Always fused** — one box, hybrid ranking; simplest UX but exact-word
  hits and semantic hits mix in one list, which can confuse.

**Recommend (a)**: a segmented control "文字 / 语义" (Text / Meaning) in the
Search top bar. Text mode = today's FTS. Meaning mode = §7.1 + §5.2 hybrid.
Results reuse the existing grid + viewer + search-hit highlight (a semantic hit
has no OCR line to highlight, so the amber-box overlay simply shows nothing in
meaning mode — the viewer already treats `highlightQuery` as optional).

### 7.3 Indexing prerequisite

Meaning mode needs embeddings to exist. If the user searches before indexing:
show a progress chip + "建立索引" (Build index) button, exactly like the OCR
auto-scan chip, backed by `EmbeddingIndexWorker`.

---

## 8. Data model & migration (concrete)

Room `AppDatabase` is currently **version 6**. This feature adds:

1. `photo_embeddings` table (and optionally `photo_hashes`).
2. A per-photo status so indexing is incremental/resumable. Options:
   - a new `embedStatus` column on `photos` (mirrors `ocrStatus`), **or**
   - infer status from the presence/absence of a `photo_embeddings` row + a
     `modelVersion` mismatch (no schema change to `photos` needed).

   **Recommend the second**: `stalePhotoIds(modelVersion)` in `EmbeddingDao`
   gives incremental + model-upgrade rescan for free, and avoids touching the
   heavily-used `photos` table. Only a new table + migration `6 → 7`:

```kotlin
private val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS photo_embeddings (
                photoId INTEGER NOT NULL PRIMARY KEY,
                vector BLOB NOT NULL,
                dim INTEGER NOT NULL,
                modelVersion TEXT NOT NULL,
                indexedAtMs INTEGER NOT NULL,
                FOREIGN KEY(photoId) REFERENCES photos(id) ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_photo_embeddings_modelVersion ON photo_embeddings(modelVersion)")
    }
}
```

`photo_hashes` (dHash) can be a second table in the same migration, or a
`dHash` `Long?` column on `photos` (v7). Prefer a separate table to keep the
`photos` upsert path untouched (concurrent OCR/compression state must not be
reverted — see `docs/FEATURES.md` F31).

### 8.1 Dependency wiring (`Container`)

```kotlin
val embeddingEngine: EmbeddingEngine by lazy {
    OnnxEmbeddingEngine(appContext)  // loads assets/models/*.onnx, NNAPI→CPU fallback
}
val embeddingPipeline: EmbeddingPipeline by lazy {
    EmbeddingPipeline(appContext, embeddingEngine, db.photoDao(), db.embeddingDao(),
        engineFactory = { OnnxEmbeddingEngine(appContext) })
}
```

`GalleryRepository` gains `searchByText(query)`, `similarPhotos(photoId)`,
`findDuplicates()`, mirroring its existing `search(query)`.

### 8.2 New dependencies (`app/build.gradle.kts`)

```kotlin
// ONNX Runtime Android — local inference only, no network.
implementation("com.microsoft.onnxruntime:onnxruntime-android:1.17.x")
// (no ML Kit change; existing OCR stack stays as-is)
```

Verify the ONNX Runtime AAR does not add `INTERNET` (it does not) and that
release minification keeps its native libs (add keep rules to
`proguard-rules.pro`).

---

## 9. Size & performance budget

| Item | Estimate | Notes |
| --- | --- | --- |
| APK growth | ~50–90 MB (MobileCLIP-S0 INT8 ×2 towers + ONNX Runtime AAR) | arm64-only split cuts this; ML Kit already ~20–40 MB |
| Index storage | 1 KB/photo fp16 (10k → ~10 MB) | BLOB in SQLite |
| Indexing time | ~15–40 ms/photo on NNAPI/XNNPACK, slower pure CPU | 10k photos ≈ 4–11 min on a mid-range phone; cancellable, resumable |
| Query (NL) | text encode ~tens of ms + topK ~few ms | runs per debounced keystroke |
| Query (similar) | topK ~few ms if query photo already indexed | on-the-fly image encode if missing |
| dHash | 64-bit/photo + microseconds/query | negligible |

Mitigations for indexing cost: incremental by `modelVersion`, `ParallelBatch`
worker pool, charging-constrained `WorkManager`, cancellable progress chip —
all already proven by OCR and compression.

---

## 10. Phased rollout (one commit per topic)

Each phase ends green `./gradlew testDebugUnitTest assembleDebug` and a commit,
per `AGENTS.md`. Version bump at the *feature* boundary, not per phase.

| Phase | Scope | Ships | Version |
| --- | --- | --- | --- |
| P0 | dHash table + `VectorMath`/`dHash` pure code + unit tests; `findDuplicates()` in repository behind no UI yet | no UI | patch? (internal only) |
| P1 | "Find duplicates" UI (Settings → Cleanup, read-only clusters) | feature | 0.19.0 / 63 |
| P2 | Model pipeline: ONNX Runtime dep + bundled MobileCLIP-S0 + `ImagePreprocessor` + `EmbeddingEngine` (image only) + `photo_embeddings` schema v7 + `EmbeddingIndexWorker` | hidden behind flag | — |
| P3 | Similar-pictures: `similarPhotos()` + "find similar" in the viewer | feature | 0.20.0 / 64 |
| P4 | Text tower: bundle text encoder + tokenizer, `embedText`, hybrid ranking, Search "meaning" mode | feature | 0.21.0 / 65 |
| P5 | Model-upgrade lazy re-encode + NNAPI flag + on-device perf tuning | polish | — |

Order matters: P0/P1 de-risk with zero model risk; P2 is the risky middle; P3
proves the embedding pipeline end-to-end before P4 adds the cross-modal text
tower. Each phase can be cut guilt-free (the "attempt, cut if stuck" rule from
`CONTEXT.md` applies to the ONNX wrapper exactly as it did to the Paddle root
engine).

---

## 11. Risks & mitigations

| Risk | Mitigation |
| --- | --- |
| ONNX Runtime native issues on MIUI/NNAPI | CPU/XNNPACK is the primary path; NNAPI behind a flag; fall back to TFLite export if needed |
| APK too large | arm64-only ABI split; int8 quantization; image-encoder-only build for P2/P3 |
| Indexing 10k photos is slow | incremental + `ParallelBatch` + charging constraint + cancellable chip (all proven patterns) |
| Model quality disappoints on screenshots/Chinese content | hybrid ranking keeps OCR FTS dominant for text-heavy photos; MobileCLIP handles scenery/objects |
| `IN (...)` / CursorWindow regressions | reuse `PagedIds` + `photos()` re-sort; never unbounded `SELECT *` |
| Silent model download temptation | no "thin"/"latest" runtime paths; assets only; manifest stays INTERNET-free |
| Stale embeddings after model upgrade | `modelVersion` on every row + `stalePhotoIds()` lazy re-encode (mirrors OCR `engine_version`) |

---

## 12. Decisions to confirm with the user before building

Following the project's up-front-grilling convention, these need explicit
answers (not re-asked later):

1. **Model size trade-off**: accept ~50–90 MB APK growth for MobileCLIP-S0
   full dual-encoder, or start image-encoder-only (~smaller) and add text later?
2. **Search UX**: segmented "文字 / 语义" toggle (recommended) vs always-fused
   results?
3. **Indexing trigger**: manual-only + opt-in Settings toggle (recommended,
   mirrors OCR) vs automatic after indexing?
4. **Similar-pictures scope**: semantic similarity (CLIP) + near-duplicate
   (dHash) both in scope, or near-duplicate dHash first?
5. **Duplicates finder**: read-only clusters only (never delete, consistent
   with the removed-delete decision)?

---

## 13. References

- `docs/IDEAS.md` — "Offline semantic photo search — research" (upstream
  projects, model table, initial architecture sketch).
- `docs/CONTEXT.md` — locked decisions, OCR engine research, the dHash/deferred
  note, architecture sketch.
- `PLAN.md` — "Deferred (not scheduled): … dHash dedup".
- `docs/FEATURES.md` B25 — delete removed (no auto-delete in any cleanup UI).
- Upstream: `shubham0204/CLIP-Android` (CLIP + ONNX Runtime Android),
  `slavabarkov/tidy` (MobileCLIP on-device search UX), `greyovo/PicQuery`
  (hybrid OCR + semantic local search).
