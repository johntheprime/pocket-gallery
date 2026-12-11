# Offline Similar-Photo Search --- Implementation Guardrails & Production Verification

**Part of:** the offline image-search docs. The design of record is
[OFFLINE-IMAGE-SEARCH.md](OFFLINE-IMAGE-SEARCH.md); this file is the
implementation checklist that was used to ship P0–P2 and the forward roadmap
lives in [OFFLINE_VISUAL_SEARCH_EXPANSION.md](OFFLINE_VISUAL_SEARCH_EXPANSION.md).

**Purpose:** Supplement and tighten the existing *Offline image search
--- implementation design*. This document is an implementation checklist
and verification guide, not a replacement for the original architecture.

**Scope:** Offline image-to-image similarity using a bundled ONNX vision
encoder. Natural-language search now shares the same image index, but its
query-side gates live in the design of record; the checks below apply to the
image tower and the stored vectors.

**Status:** Engineering addendum, verified against the shipped artifact
(`mobileclip-s0-256-v6`). Repeat these gates whenever the model file,
preprocessing, storage codec or validation guards change.

------------------------------------------------------------------------

## 1. Non-negotiable rule: prove the model before indexing the library

A model file being present in the APK, an ONNX session being created, or
inference returning an array does **not** prove that the feature works.

The implementation must independently prove:

1.  The ONNX artifact is the intended model and has the expected graph
    contract.
2.  Android preprocessing matches the model's reference preprocessing.
3.  ONNX inference returns the intended projected image embedding.
4.  Android embeddings agree with a reference implementation within
    measured tolerances.
5.  Embeddings survive serialization and Room round-tripping.
6.  Similarity ranking returns sensible results on a small labelled test
    collection.
7.  The same behavior works in the actual release APK on the target
    device.

Do not start full-library indexing until these checks pass.

## 2. Resolve the model artifact and contract first

The original design names two files:

``` text
mobileclip_s0_image.onnx
mobileclip_s0_text.onnx
```

The application currently refers to `vision_model.onnx`. These names
alone do not establish that the files are equivalent.

Before writing or changing the Kotlin wrapper, record the exact artifact
identity:

-   File name, byte size and SHA-256.
-   Model family, variant and source checkpoint.
-   Export tool and version.
-   Whether the graph is FP32, FP16, dynamic INT8 or another
    quantization.
-   Whether the graph includes preprocessing or expects preprocessed
    tensors.
-   Whether the graph includes the final projection layer.
-   Input and output names, types, ranks and dimensions.
-   Required opset and ONNX Runtime compatibility.
-   Whether the model is image-only or includes a text tower.

### 2.1 Inspect the ONNX graph

Run this on the development machine against the exact file intended for
the APK:

``` python
import hashlib
from pathlib import Path
import onnx

path = Path("vision_model.onnx")
blob = path.read_bytes()

print("file:", path)
print("bytes:", len(blob))
print("sha256:", hashlib.sha256(blob).hexdigest())

model = onnx.load(str(path))
onnx.checker.check_model(model)

def describe(value_info):
    tensor = value_info.type.tensor_type
    dims = []
    for dim in tensor.shape.dim:
        dims.append(dim.dim_value if dim.dim_value > 0 else dim.dim_param or "?")
    return {
        "name": value_info.name,
        "elem_type": tensor.elem_type,
        "shape": dims,
    }

print("inputs:", [describe(x) for x in model.graph.input])
print("outputs:", [describe(x) for x in model.graph.output])
print("opsets:", [(x.domain, x.version) for x in model.opset_import])
print("nodes:", len(model.graph.node))
```

Also inspect the model with ONNX Runtime itself. ONNX graph metadata and
runtime session metadata should agree.

### 2.2 Define a real model contract

Do not copy illustrative dimensions from this document into code. Fill
this contract from the inspected artifact and the original model
implementation:

``` text
Artifact SHA-256:
Model/checkpoint:
Quantization:
Input name:
Input type:
Input shape:
Input layout:
Input value range:
Preprocessing performed inside graph?:
Output name:
Output type:
Output shape:
Output meaning:
Projection head included?:
Expected embedding dimension:
Normalize in graph or application?:
```

For MobileCLIP/CLIP retrieval, the image representation must be the
intended projected image embedding used by the contrastive model---not
an arbitrary intermediate visual-backbone feature. Confirm this from the
export implementation and reference model API.

An image-only encoder is sufficient for image-to-image similarity. A
text encoder and tokenizer are not required for this first milestone.
Natural-language search must not be enabled until the text encoder is
proven to share the same embedding space.

## 3. Preprocessing must be specified exactly

The original design says:

> Decode → resize (short side → 256) → center-crop 256×256 → normalize
> with the model's mean/std.

Treat this as a provisional outline, not a complete specification. Do
not assume that 256×256, a particular mean/std, or a particular resize
method applies to the actual artifact.

Record and implement the exact reference pipeline:

-   EXIF orientation handling.
-   Color conversion and channel order (RGB/BGR).
-   Alpha/transparency handling and background color.
-   Decode behavior and source color space.
-   Resize algorithm and interpolation.
-   Resize geometry: short-side resize, direct resize, or another rule.
-   Crop dimensions and crop position.
-   Pixel scaling (for example, 0--1 versus 0--255).
-   Per-channel mean and standard deviation.
-   Tensor layout (NCHW versus NHWC).
-   Tensor data type.
-   Batch dimension and any padding behavior.

### 3.1 Avoid double preprocessing

Determine whether normalization, resizing, or channel conversion is
embedded in the ONNX graph. Apply each operation exactly once.

A common failure is feeding raw 0--255 pixels to a graph expecting
normalized 0--1 input, or normalizing in Kotlin when the graph already
normalizes internally.

### 3.2 Build a preprocessing parity test

Use a fixed set of source images, including:

-   Landscape, portrait and square images.
-   EXIF-rotated JPEGs.
-   PNG with transparency.
-   Small and very large images.
-   Different color content.

For each image, save or export the final tensor from Python and Android.
Compare:

-   Tensor shape and data type.
-   Minimum and maximum.
-   Mean and standard deviation.
-   Per-element absolute difference.
-   Maximum absolute difference and mean absolute difference.

The tensor comparison is more diagnostic than comparing only the final
embedding. If tensors differ, fix preprocessing before investigating
ONNX Runtime.

## 4. Verify inference independently of the app pipeline

Create a small internal diagnostic path that accepts one image and
returns a structured result. It must not depend on Room, WorkManager,
search UI, or the full indexing pipeline.

For each inference, capture:

``` text
artifact_sha256
runtime_version
execution_provider
input_name
input_shape
input_type
output_name
output_shape
output_type
embedding_dimension
embedding_min
embedding_max
embedding_norm_before_normalization
embedding_norm_after_normalization
nan_count
infinity_count
inference_duration_ms
```

### 4.1 Validate every embedding

The following is an example for a model whose verified contract says the
output is a one-dimensional embedding of `expectedDim`. Change the
dimension only after inspecting the actual model.

``` kotlin
fun validateEmbedding(
    vector: FloatArray,
    expectedDim: Int
) {
    require(vector.size == expectedDim) {
        "Expected $expectedDim values, got ${vector.size}"
    }

    require(vector.all { it.isFinite() }) {
        "Embedding contains NaN or Infinity"
    }

    val norm = kotlin.math.sqrt(
        vector.sumOf { it.toDouble() * it.toDouble() }
    )

    require(norm.isFinite() && norm > 1e-8) {
        "Embedding has zero or invalid norm: $norm"
    }
}

fun l2Normalize(vector: FloatArray): FloatArray {
    val norm = kotlin.math.sqrt(
        vector.sumOf { it.toDouble() * it.toDouble() }
    ).toFloat()

    require(norm.isFinite() && norm > 1e-8f)

    return FloatArray(vector.size) { index ->
        vector[index] / norm
    }
}
```

Do not silently replace invalid vectors with zero vectors or silently
omit inference errors. Surface a typed error with the photo ID and
diagnostic context.

### 4.2 Compare reference and Android output

For the same original image:

1.  Run the original reference model in evaluation/inference mode.
2.  Run the exported ONNX model on the development machine.
3.  Run the same ONNX artifact through Android ONNX Runtime.
4.  Compare all three outputs.

Record:

-   Embedding dimensions.
-   L2 norms.
-   Cosine similarity between outputs.
-   Maximum and mean absolute element-wise error.
-   Top-K ranking agreement over a fixed image corpus.

Set tolerances based on measured FP32/quantized behavior and the model's
numerical characteristics. Do not invent a universal tolerance and do
not require bit-for-bit equality across different execution providers.

Interpretation:

  -----------------------------------------------------------------------
  Comparison                          Likely investigation area
  ----------------------------------- -----------------------------------
  Reference framework vs desktop ONNX Export, model graph, preprocessing,
  differs                             output selection

  Desktop ONNX vs Android differs     Android tensor construction,
                                      runtime version, provider, output
                                      extraction

  FP32 agrees but INT8 differs        Quantization configuration or
  substantially                       unsupported/altered operations

  All implementations agree but       Model retrieval suitability,
  results are poor                    dataset, ranking, threshold or
                                      product expectations
  -----------------------------------------------------------------------

## 5. ONNX Runtime and Android packaging

### 5.1 Start with CPU

Use the default CPU execution provider as the correctness baseline. Do
not introduce NNAPI or another accelerator until CPU results pass parity
tests.

Then benchmark optional execution providers separately:

1.  CPU baseline.
2.  XNNPACK, if explicitly configured and supported by the selected
    runtime.
3.  NNAPI on the target device.

For each provider, compare output vectors and top-K rankings against
CPU. Record provider configuration and actual runtime behavior. Do not
describe provider selection as automatic fallback unless the code
explicitly implements and tests it.

### 5.2 Asset loading

Android assets are not ordinary filesystem paths. Verify that the model
is read from the packaged APK using a supported ONNX Runtime API, such
as a byte array or an appropriately managed file descriptor/path
strategy supported by the chosen runtime.

Test the exact release APK, not only Android Studio's debug deployment.

Check:

-   Asset path and exact case.
-   Asset byte count and SHA-256 at runtime (or an equivalent integrity
    check).
-   ABI filters/splits and native library packaging.
-   ONNX Runtime version.
-   R8/ProGuard rules.
-   Session options and thread counts.
-   Session close/release lifecycle.
-   Memory use under repeated inference.

Do not assume that the presence of the ONNX file in the APK proves that
native ONNX Runtime libraries are packaged correctly.

### 5.3 Session lifecycle and concurrency

The original design proposes a separate session per batch worker but
includes:

``` kotlin
fun newSession(): EmbeddingEngine = this
```

That default returns the same object; it does not create an independent
session.

Make session ownership explicit. Either:

-   Use one deliberately shared session with serialized access if
    supported and validated for the selected runtime/model; or
-   Create a real independent session per worker and close it
    deterministically.

Do not create an unbounded number of native sessions. Benchmark memory
and throughput on the target phone. Ensure sessions and results are
released when workers finish or are cancelled.

## 6. Vector storage, decoding and ranking

### 6.1 Storage size correction

For 512 dimensions:

  Representation     Bytes per photo   10,000 photos
  ---------------- ----------------- ---------------
  FP16                   1,024 bytes      \~10.24 MB
  FP32                   2,048 bytes      \~20.48 MB
  INT8                     512 bytes       \~5.12 MB

These are raw vector payload estimates and exclude SQLite row, index and
database overhead.

If vectors are stored as FP16 `ByteArray` but loaded into Kotlin
`FloatArray`, the in-memory matrix uses FP32: approximately 20.48 MB for
10,000 512-dimensional vectors, not 10.24 MB.

Implement and test explicit serialization/deserialization. Specify byte
order, dimension, representation, quantization scale/zero point where
relevant, and model version. Do not reinterpret arbitrary bytes as
floats.

### 6.2 Validate Room round-trip

For a known vector:

1.  Normalize it.
2.  Serialize it to the chosen storage format.
3.  Insert it into Room.
4.  Read it back.
5.  Decode it.
6.  Compare it with the original normalized vector.
7.  Recompute cosine similarity and compare the result.

Test FP16 conversion error and INT8 dequantization independently. Store
enough metadata to decode the representation correctly.

### 6.3 Similarity calculation

For unit-normalized vectors, cosine similarity is their dot product:

``` kotlin
fun cosineOfNormalized(a: FloatArray, b: FloatArray): Float {
    require(a.size == b.size)
    return a.indices.sumOf { (a[it] * b[it]).toDouble() }.toFloat()
}
```

If vectors are not normalized, calculate the full cosine formula or
normalize them first. Check dimensions and finite values before
comparison.

Unit-test:

-   Identical vectors → cosine near 1.
-   Orthogonal vectors → cosine near 0.
-   Opposite vectors → cosine near -1.
-   Unequal dimensions → explicit failure.
-   Zero vectors → explicit failure.
-   NaN/Infinity → explicit failure.

### 6.4 Do not ship an uncalibrated 0.8 threshold

The original design proposes `cosine >= 0.8`. This is a hypothesis, not
a universal CLIP threshold.

Initially return top-K results without a hard similarity cutoff. Log raw
scores and inspect labelled examples. Calibrate thresholds separately
for the intended task and dataset.

CLIP semantic similarity is not the same as exact duplicate detection or
same-instance recognition. If exact/near-duplicate discovery becomes a
requirement, evaluate a perceptual-hash or dedicated retrieval approach
as a separate feature.

## 7. Indexing and database correctness

Keep the original design's incremental, resumable indexing approach, but
make states and failure handling explicit.

For each photo, distinguish at least:

-   Not indexed.
-   Pending.
-   Running.
-   Indexed successfully.
-   Failed (with reason).
-   Stale because model/version or preprocessing changed.
-   No longer available/deleted.

A missing embedding row alone cannot distinguish a never-processed photo
from a repeatedly failing photo. Persist failure information or an
explicit status so retries do not loop invisibly.

Verify:

-   Only eligible image media are indexed.
-   Videos are excluded as intended.
-   MediaStore IDs are still valid before/after decode.
-   Decode failures are recorded.
-   Cancellation is checked between photos.
-   A process death does not mark an unfinished photo as successful.
-   A model/preprocessing version change invalidates old embeddings.
-   Deletion cascades or cleanup remove orphaned vectors.
-   New photos are discovered after the initial scan.
-   Cache invalidation occurs after insert, update, delete and re-index.
-   Paging does not skip or repeat IDs.
-   Room migration works on an existing version-7 database.

### 7.1 Version more than the model filename

A vector is valid only for the complete embedding pipeline that created
it. Use a version/fingerprint that changes when any of these change:

-   Model artifact/checkpoint.
-   Model export or quantization.
-   Preprocessing implementation/configuration.
-   Output selection/projection behavior.
-   Embedding normalization or storage encoding, where it affects
    interpretation.

For example:

``` text
embeddingPipelineVersion =
    modelSha256 + preprocessingVersion + outputContractVersion
```

A filename such as `vision_model.onnx` is not a sufficient version
identifier.

## 8. Build a controlled retrieval test set

Before indexing thousands of personal photos, create a small labelled
test corpus of approximately 20--50 images.

Include several groups:

-   Same image re-encoded or resized.
-   Same scene from slightly different crops.
-   Same object/person across different scenes (only use appropriately
    consented test images).
-   Different examples of the same broad category.
-   Visually unrelated photographs.
-   Screenshots and documents if they are important to the product.

For each query, write down expected relevant results before running the
search. Evaluate:

-   Whether expected matches appear in top 5 and top 10.
-   Ranking of same-scene versus merely same-category images.
-   False positives.
-   Score distribution.
-   Repeatability across app launches.
-   Ranking agreement between Python and Android.

Do not tune a threshold on a single attractive example.

## 9. Diagnostic states: never hide model failure behind FTS fallback

The original design says semantic search falls back to FTS when the
index or model is unavailable. Retain graceful fallback for users, but
expose the reason in diagnostics.

Recommended internal status/error categories:

``` text
MODEL_ASSET_MISSING
MODEL_HASH_MISMATCH
MODEL_SESSION_CREATE_FAILED
MODEL_INPUT_CONTRACT_MISMATCH
MODEL_OUTPUT_CONTRACT_MISMATCH
PREPROCESS_FAILED
INFERENCE_FAILED
INVALID_EMBEDDING
EMBEDDING_SERIALIZATION_FAILED
EMBEDDING_INDEX_NOT_READY
EMBEDDING_INDEX_STALE
NO_SIMILAR_RESULTS
```

The user-facing app may still show FTS results, but debug logs and an
internal diagnostics screen must state that semantic search was
unavailable and why.

Do not turn an inference exception into an empty result list. Do not
report indexing as complete if photos failed without a visible failure
count.

## 10. Required acceptance gates

Do not proceed to the next gate until the previous gate passes.

  -----------------------------------------------------------------------
  Gate                                Acceptance condition
  ----------------------------------- -----------------------------------
  G0 --- Artifact                     Exact ONNX file identified, hash
                                      recorded, graph checked,
                                      input/output contract documented

  G1 --- Reference inference          Original framework produces finite,
                                      non-zero embeddings for fixed test
                                      images

  G2 --- ONNX parity                  Desktop ONNX agrees with reference
                                      within measured tolerance and
                                      preserves ranking

  G3 --- Android parity               Android CPU ONNX agrees with
                                      desktop ONNX for the same input
                                      tensor

  G4 --- Preprocessing                Python and Android input tensors
                                      agree within measured tolerance

  G5 --- Persistence                  Room round-trip preserves vectors
                                      within storage-format tolerance

  G6 --- Retrieval                    Controlled test set produces useful
                                      top-K results without an arbitrary
                                      cutoff

  G7 --- Indexing                     Incremental scan, cancellation,
                                      restart, deletion and model-version
                                      invalidation work

  G8 --- Release                      Actual release APK works on the
                                      target device with correct native
                                      libraries and acceptable
                                      memory/performance

  G9 --- Optional acceleration        NNAPI/other provider matches CPU
                                      within accepted numerical and
                                      ranking tolerances
  -----------------------------------------------------------------------

The order of G3 and G4 can be adapted to the test harness, but tensor
parity must be established before attributing embedding differences to
the model.

## 11. Revised phased implementation plan

Keep the original P0--P4 product plan, but split the risky model
integration phase into verifiable milestones.

  -----------------------------------------------------------------------
  Phase                   Work                    Deliverable
  ----------------------- ----------------------- -----------------------
  P0                      Vector math and         Unit tests plus fixed
                          preprocessing           tensor fixtures

  P1.0                    Inspect exact model     Model manifest and
                          artifact and contract   SHA-256

  P1.1                    Reference framework and Reproducible embedding
                          desktop ONNX inference  comparison

  P1.2                    Android single-image    Internal diagnostic
                          inference on CPU        action/screen

  P1.3                    Python/Android          Parity report
                          preprocessing and       
                          embedding parity        

  P1.4                    FP32 vs INT8 evaluation Quantization report and
                                                  selected artifact

  P1.5                    Room storage and        Persistence tests
                          round-trip              

  P1.6                    Small-corpus retrieval  Top-K evaluation report

  P1.7                    WorkManager indexing    Resumable, observable
                                                  indexing

  P2                      Similar-photo UI and    Image-to-image search
                          repository integration  

  P3                      Text encoder, tokenizer Natural-language search
                          and hybrid search       

  P4                      Provider and            Measured production
                          performance             configuration
                          optimization            
  -----------------------------------------------------------------------

Do not let P2/P3 UI work conceal a failing P1 model pipeline.

## 12. Release checklist

### Artifact and model

-   [ ] Exact production ONNX artifact and SHA-256 recorded.
-   [ ] Model source/checkpoint and export procedure documented.
-   [ ] Graph input/output contract inspected.
-   [ ] Projection output verified.
-   [ ] FP32 baseline evaluated before quantization.
-   [ ] INT8 model compared against FP32, if used.

### Preprocessing and inference

-   [ ] Reference preprocessing documented precisely.
-   [ ] Python and Android tensor fixtures compared.
-   [ ] EXIF, transparency and image orientation tested.
-   [ ] CPU inference works on target device.
-   [ ] Output dimension and finite-value validation enabled.
-   [ ] Embedding parity report saved.
-   [ ] Session lifecycle and cancellation tested.

### Storage and retrieval

-   [ ] Serialization format and byte order documented.
-   [ ] Room round-trip tested.
-   [ ] Model/preprocessing version invalidation tested.
-   [ ] Top-K ranking tested on labelled corpus.
-   [ ] Threshold calibrated or omitted.
-   [ ] Cache invalidation tested.

### Android production

-   [ ] Release APK contains the intended model asset.
-   [ ] Runtime model hash matches expected hash.
-   [ ] ONNX Runtime native libraries load on target ABI.
-   [ ] R8/minification release build tested.
-   [ ] Memory, battery and indexing duration measured.
-   [ ] Failures are visible in diagnostics.
-   [ ] Offline operation verified with network disabled.

------------------------------------------------------------------------

## 13. First debugging session: minimum evidence to collect

If the feature currently does not work, collect these items before
changing architecture:

1.  Exact `vision_model.onnx` file size and SHA-256.
2.  ONNX input/output names, types and shapes.
3.  ONNX Runtime version and configured execution provider.
4.  Logcat from session creation.
5.  Logcat from inference on one fixed photograph.
6.  Input tensor shape, min/max, mean/std and data type.
7.  Output vector dimension, min/max, norm, NaN count and Infinity
    count.
8.  The same image's reference embedding from Python, if available.
9.  The embedding before and after Room storage.
10. Top 10 raw cosine scores for one query image.

A successful session creation is only the beginning. The first decisive
milestone is a valid Android embedding that agrees with the reference
implementation for the same photograph.

## 14. Relationship to the original design

This addendum does not change the original product decisions:

-   Offline operation; no `INTERNET` permission or cloud inference.
-   Bundled model artifacts.
-   One shared image-embedding index for image similarity and later text
    search.
-   Automatic, cancellable and resumable indexing.
-   Room persistence.
-   Hybrid OCR/FTS plus semantic ranking for the later natural-language
    search.
-   No automatic deletion.
-   dHash remains deferred unless separately approved.

It adds verification requirements and corrects implementation
ambiguities. Where this addendum uses example dimensions, filenames or
code, the actual ONNX artifact and its reference implementation remain
authoritative.

**Implementation principle:** Do not infer that the model works because
the app builds, the asset exists, the session loads, or inference
returns a vector. Prove the complete path---from source pixels to
reference-equivalent embedding to correct retrieval---one gate at a
time.
