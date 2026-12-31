# Offline Visual Search — Expanded Search Scope and Implementation Addendum

**Part of:** the offline image-search docs. The design of record is
[OFFLINE-IMAGE-SEARCH.md](OFFLINE-IMAGE-SEARCH.md) and the model/preprocessing
verification gates are in
[OFFLINE_SIMILAR_PHOTO_IMPLEMENTATION_GUIDE.md](OFFLINE_SIMILAR_PHOTO_IMPLEMENTATION_GUIDE.md).
This file is the forward-looking addendum: it goes past the shipped feature
(similar photos + fused text search) and describes what a practical visual
search engine still needs.

**Status:** roadmap. The query-side ranking, fusion and one-box UX described in
§4–§5 are shipped; the quality boundary in §3.3, the evaluation corpus in §6,
the extended index fields in §7 and the region-aware scoring in §8 are not.

**Purpose:** Extend PocketGallery's offline image-search implementation from "similar photos" into a practical visual search engine. This document supplements the existing `Offline image search — implementation design`; it does not replace its confirmed decisions.

**Core product requirement:** A user should be able to find photos either by selecting a reference image or by describing what is visible in the image. Examples include:

- "Find photos similar to this one."
- "Round-shaped glasses"
- "A tube"
- "A man"
- "Children playing"
- "Stock photos"
- "A man wearing round glasses"
- "A transparent tube on a table"
- "A group of children outdoors"

The system remains fully offline. No cloud inference, remote embeddings, or runtime model downloads.

---

## 1. Product scope: visual search, not just similarity

The product should expose one search experience with two query sources:

| Query source | Example | Query representation |
|---|---|---|
| Reference photo | Find pictures similar to this photo | Image embedding |
| Text description | "round glasses" | Text embedding |
| Combined description | "a man wearing round glasses" | Text embedding, optionally region-aware reranking |
| Existing indexed text | "invoice 2024" or text visible in a screenshot | Existing OCR / filename / album FTS |

These paths should share the same indexed image embeddings. Do not create a separate embedding database for every object category or phrase.

The existing always-fused search decision remains valid: one search box, with semantic visual results fused with OCR, filename, and album matches. The ranking system must nevertheless preserve the source scores and explainable match signals internally; do not collapse every kind of match into an opaque score too early.

## 2. Search categories that must be tested

Treat the following as a minimum acceptance taxonomy, not a hard-coded list of supported labels.

### 2.1 Objects and physical properties

Examples:
- glasses, round glasses, sunglasses
- tube, pipe, straw, bottle, cup
- phone, laptop, keyboard, book
- chair, table, car, bicycle
- round, rectangular, transparent, metallic, wooden
- red object, black bag, white shirt

The model must be tested on both the object name and its descriptive attributes. "Glasses" and "round glasses" are different retrieval tests.

### 2.2 People and groups

Examples:
- man, woman, person
- child, children, baby
- group of people, family, crowd
- person wearing glasses
- children playing outdoors

This is generic visual-content retrieval. Do not implement face recognition, identity matching, or claims about a person's identity. Do not infer precise age, identity, or other sensitive attributes from an image. Search for visibly represented generic concepts only, and describe model results as approximate visual matches.

### 2.3 Actions, scenes, and relationships

Examples:
- children playing
- a person riding a bicycle
- a man holding a cup
- a dog next to a person
- a tube on a table
- people sitting in a restaurant

These queries test relationships and actions, not merely whether the individual nouns appear somewhere in the image. A global embedding may not reliably capture small objects or exact spatial relationships; record those failures rather than assuming the model supports them.

### 2.4 Image genre, purpose, and style

Examples:
- stock photo / stock photography
- screenshot
- scanned document
- chart, diagram, illustration
- meme, poster, product photo
- portrait, landscape, macro / close-up

"Stock photo" is a broad style/genre concept. It is not equivalent to detecting a watermark, licensing status, or the source website. Do not claim that an image is legally licensed stock photography based only on visual similarity.

### 2.5 Text-bearing images

Examples:
- receipt
- invoice
- screenshot of an error dialog
- photo containing the words "meeting notes"

Continue to use OCR/FTS for exact visible text. Semantic visual embeddings complement OCR; they should not replace it.

---

## 3. Model architecture: keep the shared dual-encoder, add a quality boundary

The current MobileCLIP-S0 image + text dual-encoder plan is still the correct first implementation for broad offline text-to-image retrieval and image-to-image similarity, assuming the exported ONNX artifacts are a valid aligned pair.

The basic retrieval flow remains:

```text
Text query
   |
   v
Bundled tokenizer + text ONNX encoder
   |
   v
Normalized text embedding -------------------+
                                               |
Photo library                                  v
   |                                    cosine similarity
   v                                          |
Image preprocessing                           |
   |                                          |
   v                                          |
Bundled image ONNX encoder                     |
   |                                          |
   v                                          |
Normalized image embedding index -------------+
                                               |
                                               v
                                     Top-K candidates
                                               |
                          +--------------------+-------------------+
                          |                    |                   |
                          v                    v                   v
                     OCR / FTS             optional             UI results
                                         fine-grained
                                         reranking
```

### 3.1 What the dual-encoder is expected to do

Use the image/text encoders for:
- Broad concepts: "a man", "children", "a dog on a beach".
- Common objects: "glasses", "bottle", "tube".
- General attributes and styles: "red car", "stock photo", "close-up".
- Image-to-image semantic similarity.
- Cross-modal retrieval in the shared embedding space.

### 3.2 What must not be assumed

A single global image embedding is not a guarantee of:
- Detecting every small object.
- Correctly counting people or objects.
- Distinguishing subtle geometry such as round versus rectangular glasses.
- Reliably understanding object-to-object relationships.
- Locating the object within the image.
- Recognizing an object that occupies only a tiny fraction of the frame.
- Determining stock-photo licensing or provenance.

Do not mark these as supported merely because the model returns some results.

### 3.3 Fine-grained retrieval: staged enhancement

Do not add a second model before the basic dual-encoder pipeline has passed parity and retrieval tests. Instead, create an explicit extension point for candidate reranking.

**Stage A — required baseline**
1. Embed every photo with the image encoder.
2. Embed each text query with the text encoder.
3. Retrieve top-K by cosine similarity.
4. Fuse with OCR/filename/album FTS.
5. Return raw scores and diagnostics during development.

**Stage B — recommended experiment for small objects and attributes**
1. Generate a small set of deterministic crops for each photo (for example, center plus overlapping quadrants), or use a proper region proposal/object detector if one is later selected.
2. Embed crops using the same image encoder, if the model's training and preprocessing make crop embeddings valid.
3. Retain a per-photo maximum or top-region score for text retrieval.
4. Rerank only the top candidate photos, rather than running a much more expensive multi-crop search across the entire library on every query.
5. Evaluate whether the additional recall is worth the extra indexing storage and CPU time.

Important: crop embeddings are not automatically equivalent to object detection. A crop strategy can improve small-object recall but may still miss objects, and crop embeddings should be experimentally validated.

**Stage C — optional dedicated detector**
If tests show that users need reliable object localization, object counts, or small-object detection, evaluate a small fully offline object detector. Keep its output separate from the CLIP embedding index:
- object class
- bounding box
- confidence
- detector/model version
- optional region embedding

Only add this model after measuring APK size, RAM, indexing time, and retrieval improvement on the target phone. Do not silently turn a broad semantic-search feature into a large multi-model project.

---

## 4. Text encoder and tokenizer are first-class production dependencies

A working image encoder alone is sufficient for image-to-image similarity, but it is not sufficient for text-description search.

For natural-language search, verify all of the following:
- The text ONNX model is present in the APK assets.
- The tokenizer vocabulary and merge files match the exact model export.
- Tokenization matches the reference implementation.
- Special tokens, start/end tokens, padding, truncation, attention masks (if required), and maximum sequence length match the exported graph contract.
- Input tensor names, shapes, data types, and output tensor names match the actual ONNX graph.
- The text and image towers are from the same checkpoint/export and produce aligned vectors of the same dimension.
- Both outputs use the same projection space and compatible normalization.
- Text output is finite, non-zero, and has the expected dimension.

Do not assume that a model file called `vision_model.onnx` includes a text tower. Inspect the graph. Record exact SHA-256 hashes and model metadata for every bundled artifact.

### 4.1 Text query normalization

Keep the original query for display and diagnostics. Apply only conservative normalization:
- trim leading/trailing whitespace
- collapse repeated whitespace if the tokenizer expects it
- reject empty input
- preserve meaningful punctuation and words
- do not translate or rewrite the query invisibly

Do not hard-code a synonym dictionary as a substitute for a functioning text encoder.

### 4.2 Language coverage

The original design uses a CLIP-style tokenizer/model pair. Do not assume it supports Chinese and English equally well.

Build separate test sets for:
- English: "round glasses", "a tube", "children playing"
- Simplified Chinese: "圆框眼镜", "一根管子", "孩子们在玩耍"
- Traditional Chinese, if the app promises it
- Mixed-language queries, if users are likely to enter them

If Chinese retrieval quality is poor, document that as a model limitation. Options include a multilingual image-text model or a verified query-translation layer, but either option must remain offline and must be evaluated before adoption. Do not send queries to an online translation service.

**As built (0.30.0).** The bundled text tower stays English-only. Han queries
are bridged by `ChineseVisualLexicon`, a bundled Simplified/Traditional table of
common photo concepts (people, animals, food, scenery, objects, screenshot/UI
terms, colours) that produces an English prompt for the existing encoder;
longest match wins, Latin words in a mixed query survive, and unrecognised
Chinese returns no prompt so the query stays lexical. This is a vocabulary, not
a translator — a multilingual image-text model is still the long-term fix if
users need open-ended Chinese sentences, but it requires a full re-index and a
much larger APK.

---

## 5. Ranking: keep semantic and lexical signals distinct

The existing design proposes a weighted semantic + FTS score. Keep that as a baseline, but do not assume fixed weights work for every query type.

At minimum, preserve:
- `visualScore`: cosine similarity between query text and image embedding
- `ocrScore`: existing OCR/FTS relevance
- `filenameScore`: filename / album match if available
- `regionScore`: optional crop/object-region score
- `finalScore`: calibrated combination used for ordering

A simple initial formula can remain:

```text
finalScore =
    alpha * normalizedVisualScore
  + beta  * normalizedFtsScore
```

If region retrieval is added:

```text
finalScore =
    alpha * normalizedVisualScore
  + beta  * normalizedFtsScore
  + gamma * normalizedRegionScore
```

These are ranking templates, not calibrated constants. Normalize score ranges before combining them. A raw cosine score and a raw BM25 score are not naturally on the same scale.

For visual-only queries such as "round glasses", OCR should not dominate merely because a photo contains unrelated recognized text. For exact text queries such as a receipt number or error message, OCR should remain highly influential. Evaluate query categories separately and tune the fusion strategy using labelled examples.

Do not use a universal cosine threshold such as `0.8` without evaluation. Initially return top-K candidates with raw scores, then calibrate thresholds per model and retrieval task. Always exclude the query photo itself from image-to-image results.

---

## 6. Evaluation dataset: test actual user language, not just "dog on beach"

The reproducible baseline and threshold-data procedure live in
[SEMANTIC-SEARCH-CALIBRATION.md](SEMANTIC-SEARCH-CALIBRATION.md); use that
script's output instead of inventing numbers. Note that current builds answer
Han/Kana/Hangul queries through FTS only (the bundled text tokenizer has no CJK
vocabulary), so keep the Chinese rows below as a tracked gap, not as a
pass/fail gate until a CJK-capable text encoder ships.

Before declaring the feature complete, build a small manually labelled local test corpus. Start with 100–300 representative photos if available; a smaller 20–50 photo smoke test is useful during development but is not enough to establish search quality.

For each query, label:
- relevant photo IDs
- highly relevant versus loosely relevant
- whether the target is prominent or small
- whether the query depends on shape, color, action, relationship, or image genre

Minimum query matrix:

| Query | What it tests |
|---|---|
| "round glasses" | object + geometry |
| "glasses" | broad object category |
| "a tube" | object category |
| "a transparent tube" | object + material/appearance |
| "a man" | generic person concept |
| "children" | generic group/person concept |
| "children playing outdoors" | people + action + scene |
| "a man wearing round glasses" | attribute + relationship |
| "stock photo" | image genre/style |
| "screenshot of an error dialog" | image type + text-bearing content |
| "receipt" | document type |
| "red car" | object + color |
| "圆框眼镜" | Chinese retrieval |
| "一根透明的管子" | Chinese object + attribute |
| "孩子们在户外玩耍" | Chinese people + action + scene |

For every query, record:
- Recall@5 and Recall@10
- Precision@5 where labels are available
- Mean reciprocal rank (MRR) or nDCG@10
- query latency
- whether the correct result appears at all
- failure reason: model semantics, tokenizer, preprocessing, small object, language, ranking, or indexing

Also evaluate image-to-image similarity independently. A model can perform well on similar-photo search and poorly on text-to-image retrieval, or vice versa.

### 6.1 Required diagnostic comparisons

For each test photo/query pair, compare:
1. Reference framework output.
2. Desktop ONNX output.
3. Android ONNX CPU output.
4. Android accelerated provider output, if enabled.

For a text query, verify the text embedding itself before blaming the ranking. For an image query, verify image preprocessing and image embedding parity. Then verify the top-K list.

---

## 7. Index schema and storage implications

The existing `photo_embeddings` table remains the primary index. It should include enough metadata to invalidate incompatible embeddings:

- `photoId`
- vector bytes
- dimension
- model/checkpoint version
- preprocessing version
- embedding type/format
- indexed timestamp

If crop or region embeddings are later adopted, store them in a separate table keyed by photo ID and region/crop ID. Do not overload the one-vector-per-photo row with an undocumented variable-length format.

Any model, tokenizer, projection, or preprocessing change that affects vector compatibility must invalidate or version the corresponding embeddings. Image and text vectors must always be compatible with the same joint-space model version.

For 512-dimensional FP16 embeddings:
- one full-image vector is 1,024 bytes before database overhead
- 10,000 photos are approximately 10 MB of raw vector data
- four crop vectors per photo add approximately another 40 MB for 10,000 photos

The crop count is therefore a product/storage decision, not a free feature. Consider indexing only a small number of crops or generating crop embeddings on demand for top candidates.

---

## 8. UX expectations and honest result presentation

- Keep the existing single search box and always-fused behavior.
- Accept natural phrases, not only fixed category keywords.
- Debounce text input and avoid re-encoding the same query repeatedly.
- Keep the text encoder session warm when practical.
- Show useful results even while the image index is incomplete, using FTS fallback.
- Make it possible to distinguish "index still building" from "no matching photos".
- Do not claim that every result definitely contains the described object. Results are ranked visual matches.
- Do not label a result "contains a tube" as a verified fact unless a detector has actually localized it with an appropriate confidence threshold.
- Keep the query text and score diagnostics available in debug builds.

Possible empty/error states:
- semantic index is still building
- text model unavailable
- text tokenizer/model contract mismatch
- no semantic candidates above the calibrated threshold
- OCR-only results available
- query unsupported by the current model's demonstrated capabilities

---

## 9. Updated implementation sequence

Keep the original phased plan, with these clarifications:

| Phase | Required work | Exit criteria |
|---|---|---|
| P0 | Pure vector math, preprocessing, tokenizer contract tests | Deterministic unit tests pass |
| P1 | Bundle and validate the exact image + text model pair; ONNX CPU inference | Both towers pass reference-vs-ONNX parity |
| P2 | Build image embedding index and similar-photo search | Controlled image-to-image retrieval tests pass |
| P3 | Add text query embedding and semantic text-to-image retrieval | English query matrix returns useful top-K results |
| P3.1 | Add bilingual/multilingual evaluation and OCR/FTS fusion calibration | Chinese/English behavior documented; exact OCR search remains correct |
| P4 | Fine-grained retrieval experiment: crop embeddings or detector | Measurable gain on small-object/attribute test set justifies cost |
| P5 | Device acceleration, performance, storage, release APK validation | CPU baseline remains correct; accelerated path is parity-tested |

Do not start P4 merely because "round glasses" is an example. First measure whether the baseline model fails that query and whether the target is actually visible/prominent in the photo.

---

## 10. Definition of done

The feature is not complete merely because ONNX Runtime loads a model or returns a vector.

A release candidate must demonstrate:

1. No `INTERNET` permission and no network calls during indexing or search.
2. Exact image and text model artifacts are identified by hash and version.
3. Tokenizer and both ONNX graph contracts are verified.
4. Reference, desktop ONNX, and Android CPU embeddings agree within documented tolerances.
5. Image embeddings are indexed and restored correctly from Room.
6. Text queries produce valid embeddings in the same vector space.
7. Image-to-image and text-to-image are evaluated separately.
8. The minimum query matrix is tested, including objects, shape, people, actions, image genre, OCR-bearing images, and Chinese if supported.
9. Ranking does not rely on an unvalidated universal threshold or unnormalized score fusion.
10. Small-object and fine-grained limitations are documented; optional crop/detector work is justified by measured results.
11. Index invalidation works after model/preprocessing changes and media updates/deletions.
12. Release APK works on the target device with CPU inference; optional accelerators are independently verified.

---

## 11. Relationship to the original design

The original architecture remains the foundation:
- one shared image embedding index
- image-to-image similarity and text-to-image search
- full bundled image + text dual encoder
- ONNX Runtime, CPU baseline, optional NNAPI
- Room persistence and resumable background indexing
- always-fused search with OCR/filename/album FTS
- no network dependency
- dHash remains deferred

This addendum expands the search vocabulary and acceptance criteria, and introduces a measured path for fine-grained object retrieval. It does **not** assert that the current model already provides reliable object detection, counting, localization, licensing verification, or multilingual performance.
