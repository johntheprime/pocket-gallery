# docs/ index

What lives where, and why. New material goes to the owning ledger file (see
`AGENTS.md`); when a plan fully ships, move it to `archive/` (or `reference/`
if it stays the design/procedure of record) instead of leaving it at the top
level.

**Chinese copies.** Every doc that has no Chinese content of its own keeps a
Chinese translation next to it as `*-zh.md` (`BRANDING-ZH.md`, `pgyer/*` and
the prototype need none). The English original is always authoritative; when
an original changes, refresh its `-zh.md` copy. The two append-only ledgers
(`FEATURES.md`, `FIXES.md`) intentionally have no `-zh.md` copies. 中文版索引见 [`README-zh.md`](README-zh.md)。

## Active ledgers (always current, top level)

| File | Owns |
| --- | --- |
| `FEATURES.md` | Feature ledger (`F-xxx`, proposed backlog, reusable pieces). |
| `FIXES.md` | Fix ledger (`B-xx`, newest first) + release/CI/signing notes. |
| `TODO.md` | In-flight work and pending on-device verification items. |
| `PHASE4-REVIEW.md` | Engineering review register (findings, decisions; §9 holds the merged 2026-11-21 general review, formerly `ENGINEERING-REVIEW.md`). |

## Living context & assets (top level)

| File | Why it stays |
| --- | --- |
| `CONTEXT.md` | Locked product decisions and background; referenced by code comments and the READMEs. |
| `IDEAS.md` | Open ideas pool from other system galleries; adoption is decided via `FEATURES.md`/`TODO.md`. |
| `ux-prototype.html` | Actively maintained interactive prototype (updated alongside shipped features, e.g. B98); linked from both READMEs as a try-before-install demo. |

## Active plans / pending decisions (top level, not fully implemented)

| File | Status |
| --- | --- |
| `BRANDING-ZH.md` | Chinese branding/naming decision report (2026-12-30). Recommendations (e.g. renaming, store copy) are **not implemented yet** — awaiting approval; §9.8 lists the future implementation PRs. Kept because it is a live decision input, not history. |
| `MULTI-OCR-PLAN.md` | F72 (multi-OCR engines) shipped; §2–§7 (per-engine calibration, memory tuning, custom-model lifecycle hardening, UX follow-ups, open questions) are **follow-ups not yet implemented**. Kept as the owning doc for that roadmap; referenced by `OcrEngineAttribution.kt`. |
| `SIMILARITY-PRECISION-ROADMAP.md` | Precision roadmap after F111/F112 (`1.49.0`/`1.50.0`): R-0 recalibrate the texture/ROI channels on the benchmark harness, R-1 expand + de-synthesize the corpus, R-2 learned reranker, R-3 stronger encoder behind a user setting — each with an implementation guide. Not yet implemented. |

## `reference/` — implemented designs & measurement records

Features below are **shipped**; the docs stay as design-of-record or
re-measurement procedures. The offline image-search family cross-links with
relative paths, so it moved as one unit.

| File | Shipped as | Still useful for |
| --- | --- | --- |
| `OFFLINE-IMAGE-SEARCH.md` | Similar photos + fused text search (`0.25.12`, P0–P4) | Design of record for the embedding pipeline. |
| `OFFLINE_SIMILAR_PHOTO_IMPLEMENTATION_GUIDE.md` | P0–P2 gates | Repeatable model/preprocessing verification gates when the model or codec changes. |
| `OFFLINE_VISUAL_SEARCH_EXPANSION.md` | §4–§5 shipped | **Roadmap; §3.3, §6–§8 (quality boundary, evaluation corpus, extended index, region-aware scoring) are not implemented** — the surviving forward roadmap for visual search. |
| `SEMANTIC-SEARCH-CALIBRATION.md` | Thresholds shipped (F104, 1.42.0) | Living procedure: re-run `scripts/calibrate-similar.py` when model/preprocessing/library change. |
| `SIMILARITY-ACCURACY-STUDY.md` | F104 (`1.42.0`) | Root-cause study behind shape-first reranking. |
| `SIMILARITY-ACCURACY-BENCHMARK.md` | F104 (`1.42.0`) | Benchmark corpus, harness and regression baselines (`scripts/benchmark-similarity.py`). |
| `EMBEDDING-SPEEDUP-WIP.md` | 10× target reached (`1.35.2`, B81) | Measurement record; remaining optional calibration work noted inside. |
| `COMPRESSION-PERFORMANCE.md` | Timing instrumentation + metadata handover shipped | Explains why compress is slower than OCR and the metadata-preservation contract (`MetadataCopier`). |

## `archive/` — completed plans and superseded reviews

| File | Why archived |
| --- | --- |
| `ROUND2-PLAN.md` | All items shipped (`0.6.0`–`0.6.13`); historical checklist only. |
| `ROUND3-PLAN.md` | All items shipped (`0.6.16`–`0.6.1x`); historical checklist only. |
| `UX-REFACTOR-PLAN.md` | Shipped & reconciled with `v1.41.1` (`F45`–`F52`); kept for design history of the Photos/Compress/Search surface. Linked from `TODO.md`. |

## Distribution assets

`pgyer/` — Pgyer store listing copy, release notes and Chinese screenshots
(see `pgyer/README.md`).

## History note

Historical rows in `FEATURES.md`/`FIXES.md` may mention pre-move paths such as
`docs/EMBEDDING-SPEEDUP-WIP.md`; navigational pointers have been updated to
the new locations. Never renumber ledger IDs or rewrite resolved history.
