#!/usr/bin/env python3
"""Calibrate visual-similarity thresholds against a pulled PocketGallery DB.

Reads `photo_embeddings` (float16 little-endian CLIP vectors) and, when present
(Room v13+, F104) and `--clip-only` is not passed, automatically loads
`photo_shape_features` (`canonical-hog-v1`) and evaluates the exact shipped
foreground-gated `HybridSimilarityScorer` (`max_w=0.65`, `clip_gate=0.55`,
`clip_ramp=0.12`, `fg_floor=0.50`, `fg_ramp=0.25`).

Malformed / odd-length / non-finite / zero-norm blobs are safely skipped
(mirroring `VectorMath.decodeNormalizedInto` in the Android app).

Usage:
    ./scripts/calibrate-similar.py /tmp/pocketgallery.db
    ./scripts/calibrate-similar.py /tmp/pocketgallery.db --clip-only
    ./scripts/calibrate-similar.py /tmp/pocketgallery.db --pairs 101:102,101:103
    ./scripts/calibrate-similar.py /tmp/pocketgallery.db --json > /tmp/cal.json
"""

from __future__ import annotations

import argparse
import json
import sqlite3
import sys
from pathlib import Path
from typing import Dict, Optional, Tuple

import numpy as np

DEFAULT_MODEL = "mobileclip-s0-136-v8"
DEFAULT_SHAPE_VERSION = "canonical-hog-v1"
DEFAULT_SAMPLE = 2000
DEFAULT_MIN_SCORE = 0.78
DEFAULT_RELATIVE_MIN = 0.88

# Exact HybridSimilarityScorer.kt constants
MAX_SHAPE_WEIGHT = 0.65
CLIP_GATE = 0.55
CLIP_RAMP = 0.12
FOREGROUND_FLOOR = 0.50
FOREGROUND_RAMP = 0.25


def die(msg: str) -> None:
    print(f"error: {msg}", file=sys.stderr)
    sys.exit(2)


def decode_f16_unit(blob: Optional[bytes], expected_dim: Optional[int] = None) -> Optional[np.ndarray]:
    """Safely decode a little-endian float16 blob into a unit float32 vector."""
    if not blob or not isinstance(blob, (bytes, bytearray, memoryview)):
        return None
    raw = bytes(blob)
    if len(raw) == 0 or (len(raw) % 2) != 0:
        return None
    if expected_dim is not None and len(raw) != expected_dim * 2:
        return None
    vec = np.frombuffer(raw, dtype="<f2").astype(np.float32)
    if vec.size == 0 or not np.all(np.isfinite(vec)):
        return None
    norm = float(np.linalg.norm(vec))
    if not np.isfinite(norm) or norm <= 1e-6:
        return None
    return vec / norm


def hybrid_score(
    clip_score: float,
    shape_score: Optional[float],
    src_fg: float,
    cand_fg: float,
) -> float:
    c = float(np.clip(clip_score, 0.0, 1.0)) if np.isfinite(clip_score) else 0.0
    if shape_score is None or not np.isfinite(shape_score):
        return c
    s = float(np.clip(shape_score, 0.0, 1.0))
    pair_fg = min(
        float(np.clip(src_fg, 0.0, 1.0)) if np.isfinite(src_fg) else 0.0,
        float(np.clip(cand_fg, 0.0, 1.0)) if np.isfinite(cand_fg) else 0.0,
    )
    ramp_c = float(np.clip((c - CLIP_GATE) / CLIP_RAMP, 0.0, 1.0))
    ramp_fg = float(np.clip((pair_fg - FOREGROUND_FLOOR) / max(1e-4, FOREGROUND_RAMP), 0.0, 1.0))
    eff_w = float(np.clip(MAX_SHAPE_WEIGHT * ramp_c * ramp_fg, 0.0, 1.0))
    return float(np.clip((1.0 - eff_w) * c + eff_w * s, 0.0, 1.0))


def has_table(con: sqlite3.Connection, table_name: str) -> bool:
    row = con.execute(
        "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",
        (table_name,),
    ).fetchone()
    return row is not None


def has_columns(con: sqlite3.Connection, table_name: str, cols: Tuple[str, ...]) -> bool:
    if not has_table(con, table_name):
        return False
    existing = {r[1] for r in con.execute(f"PRAGMA table_info({table_name})")}
    return all(c in existing for c in cols)


def load_embeddings(
    con: sqlite3.Connection,
    model_version: str,
    sample: int,
    seed: int,
) -> Tuple[list[int], np.ndarray, int]:
    fresh_emb = has_columns(con, "photo_embeddings", ("sourceModifiedMs", "sourceSizeBytes")) and has_columns(con, "photos", ("dateModifiedMs", "sizeBytes"))
    fresh_clause = (
        "AND (e.sourceModifiedMs > 0 OR e.sourceSizeBytes > 0) "
        "AND e.sourceModifiedMs = p.dateModifiedMs AND e.sourceSizeBytes = p.sizeBytes"
        if fresh_emb else ""
    )
    rows = con.execute(
        f"""
        SELECT e.photoId, e.vector, e.dim
        FROM photo_embeddings e
        INNER JOIN photos p ON p.id = e.photoId
        WHERE e.modelVersion = ?
          AND p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          {fresh_clause}
        ORDER BY e.photoId
        """,
        (model_version,),
    ).fetchall()
    if not rows:
        die(f"no active embeddings found for modelVersion={model_version!r}")

    if sample > 0 and len(rows) > sample:
        rng = np.random.default_rng(seed)
        chosen = rng.choice(len(rows), size=sample, replace=False)
        chosen.sort()
        rows = [rows[int(i)] for i in chosen]

    ids: list[int] = []
    vectors: list[np.ndarray] = []
    dropped = 0
    expected_dim: Optional[int] = None
    for photo_id, blob, dim in rows:
        vec = decode_f16_unit(blob, expected_dim=int(dim) if dim and dim > 0 else None)
        if vec is None:
            dropped += 1
            continue
        if expected_dim is None:
            expected_dim = int(vec.size)
        elif vec.size != expected_dim:
            dropped += 1
            continue
        ids.append(int(photo_id))
        vectors.append(vec)
    if not vectors:
        die("every sampled row decoded to a degenerate or malformed vector")
    return ids, np.stack(vectors), dropped


def load_shapes_for_ids(
    con: sqlite3.Connection,
    photo_ids: list[int],
    shape_version: str,
) -> Dict[int, Tuple[np.ndarray, float]]:
    if not photo_ids or not has_table(con, "photo_shape_features"):
        return {}
    out: Dict[int, Tuple[np.ndarray, float]] = {}
    chunk_size = 500
    for start in range(0, len(photo_ids), chunk_size):
        chunk = photo_ids[start : start + chunk_size]
        placeholders = ",".join("?" for _ in chunk)
        fresh_sh = has_columns(con, "photo_shape_features", ("sourceModifiedMs", "sourceSizeBytes")) and has_columns(con, "photos", ("dateModifiedMs", "sizeBytes"))
        if fresh_sh:
            rows = con.execute(
                f"""
                SELECT s.photoId, s.vector, s.dim, s.foregroundConfidence
                FROM photo_shape_features s
                INNER JOIN photos p ON p.id = s.photoId
                WHERE s.featureVersion = ?
                  AND s.photoId IN ({placeholders})
                  AND p.backupOfPhotoId IS NULL
                  AND p.isVideo = 0
                  AND (s.sourceModifiedMs > 0 OR s.sourceSizeBytes > 0)
                  AND s.sourceModifiedMs = p.dateModifiedMs
                  AND s.sourceSizeBytes = p.sizeBytes
                """,
                [shape_version, *chunk],
            ).fetchall()
        else:
            rows = con.execute(
                f"""
                SELECT photoId, vector, dim, foregroundConfidence
                FROM photo_shape_features
                WHERE featureVersion = ? AND photoId IN ({placeholders})
                """,
                [shape_version, *chunk],
            ).fetchall()
        for pid, blob, dim, fg in rows:
            vec = decode_f16_unit(blob, expected_dim=int(dim) if dim and dim > 0 else None)
            if vec is None:
                continue
            fg_f = float(fg) if fg is not None and np.isfinite(float(fg)) else 0.0
            out[int(pid)] = (vec, float(np.clip(fg_f, 0.0, 1.0)))
    return out


def compute_similarity_matrix(
    ids: list[int],
    clip_mat: np.ndarray,
    shapes: Dict[int, Tuple[np.ndarray, float]],
    clip_only: bool,
) -> Tuple[np.ndarray, int]:
    with np.errstate(all="ignore"):
        clip_sims = np.clip(clip_mat @ clip_mat.T, 0.0, 1.0)
    if clip_only or not shapes:
        return clip_sims, 0

    n = len(ids)
    # Build aligned shape matrix & fg vector for rows that have valid shape sidecars
    shape_dim = next(iter(shapes.values()))[0].size
    s_mat = np.zeros((n, shape_dim), dtype=np.float32)
    fg = np.zeros(n, dtype=np.float32)
    has_shape = np.zeros(n, dtype=bool)
    for idx, pid in enumerate(ids):
        entry = shapes.get(pid)
        if entry is not None and entry[0].size == shape_dim:
            s_mat[idx] = entry[0]
            fg[idx] = entry[1]
            has_shape[idx] = True

    with np.errstate(all="ignore"):
        shape_sims = np.clip(s_mat @ s_mat.T, 0.0, 1.0)
    both_have = has_shape[:, None] & has_shape[None, :]
    pair_fg = np.minimum(fg[:, None], fg[None, :])
    ramp_c = np.clip((clip_sims - CLIP_GATE) / CLIP_RAMP, 0.0, 1.0)
    ramp_fg = np.clip((pair_fg - FOREGROUND_FLOOR) / max(1e-4, FOREGROUND_RAMP), 0.0, 1.0)
    eff_w = np.where(both_have, np.clip(MAX_SHAPE_WEIGHT * ramp_c * ramp_fg, 0.0, 1.0), 0.0)
    sims = np.clip((1.0 - eff_w) * clip_sims + eff_w * shape_sims, 0.0, 1.0)
    return sims.astype(np.float32), int(has_shape.sum())


def percentiles(values: np.ndarray, points=(1, 5, 25, 50, 75, 95, 99)) -> dict:
    return {f"p{p}": round(float(np.percentile(values, p)), 4) for p in points}


def report_distribution(
    sims: np.ndarray,
    min_score: float,
    relative_min: float,
) -> dict:
    n = sims.shape[0]
    if n < 2:
        die("need at least 2 valid embeddings to compute nearest-neighbour distribution")
    work = sims.copy()
    np.fill_diagonal(work, -np.inf)
    top1 = work.max(axis=1)
    top2 = np.partition(work, -2, axis=1)[:, -2] if n >= 3 else top1.copy()
    kept = (work >= min_score) & (work >= top1[:, None] * relative_min)
    kept_per_photo = kept.sum(axis=1)
    return {
        "photos": int(n),
        "top1": percentiles(top1),
        "top2": percentiles(top2),
        "top1_minus_top2": percentiles(top1 - top2),
        "share_top1_at_or_above_min_score": round(float((top1 >= min_score).mean()), 4),
        "kept_per_photo": percentiles(kept_per_photo.astype(np.float64)),
        "share_with_no_result": round(float((kept_per_photo == 0).mean()), 4),
        "thresholds": {"min_score": min_score, "relative_min": relative_min},
    }


def pair_clip_vector(con: sqlite3.Connection, model_version: str, photo_id: int) -> Optional[np.ndarray]:
    if has_columns(con, "photo_embeddings", ("sourceModifiedMs", "sourceSizeBytes")) and has_columns(con, "photos", ("dateModifiedMs", "sizeBytes")):
        row = con.execute(
            """
            SELECT e.vector, e.dim
            FROM photo_embeddings e
            INNER JOIN photos p ON p.id = e.photoId
            WHERE e.photoId = ? AND e.modelVersion = ?
              AND (e.sourceModifiedMs > 0 OR e.sourceSizeBytes > 0)
              AND e.sourceModifiedMs = p.dateModifiedMs
              AND e.sourceSizeBytes = p.sizeBytes
            """,
            (photo_id, model_version),
        ).fetchone()
    else:
        row = con.execute(
            "SELECT vector, dim FROM photo_embeddings WHERE photoId = ? AND modelVersion = ?",
            (photo_id, model_version),
        ).fetchone()
    if row is None:
        return None
    return decode_f16_unit(row[0], expected_dim=int(row[1]) if row[1] and row[1] > 0 else None)


def pair_shape_entry(
    con: sqlite3.Connection,
    shape_version: str,
    photo_id: int,
) -> Optional[Tuple[np.ndarray, float]]:
    if not has_table(con, "photo_shape_features"):
        return None
    if has_columns(con, "photo_shape_features", ("sourceModifiedMs", "sourceSizeBytes")) and has_columns(con, "photos", ("dateModifiedMs", "sizeBytes")):
        row = con.execute(
            """
            SELECT s.vector, s.dim, s.foregroundConfidence
            FROM photo_shape_features s
            INNER JOIN photos p ON p.id = s.photoId
            WHERE s.photoId = ? AND s.featureVersion = ?
              AND (s.sourceModifiedMs > 0 OR s.sourceSizeBytes > 0)
              AND s.sourceModifiedMs = p.dateModifiedMs
              AND s.sourceSizeBytes = p.sizeBytes
            """,
            (photo_id, shape_version),
        ).fetchone()
    else:
        row = con.execute(
            "SELECT vector, dim, foregroundConfidence FROM photo_shape_features WHERE photoId = ? AND featureVersion = ?",
            (photo_id, shape_version),
        ).fetchone()
    if row is None:
        return None
    vec = decode_f16_unit(row[0], expected_dim=int(row[1]) if row[1] and row[1] > 0 else None)
    if vec is None:
        return None
    fg = float(row[2]) if row[2] is not None and np.isfinite(float(row[2])) else 0.0
    return vec, float(np.clip(fg, 0.0, 1.0))


def report_pairs(
    con: sqlite3.Connection,
    model_version: str,
    shape_version: str,
    pairs: str,
    clip_only: bool,
) -> list[dict]:
    out = []
    for spec in pairs.split(","):
        spec = spec.strip()
        if not spec:
            continue
        try:
            left, right = (int(part) for part in spec.split(":"))
        except ValueError:
            die(f"bad --pairs entry {spec!r} (expected id:id)")
        lv = pair_clip_vector(con, model_version, left)
        rv = pair_clip_vector(con, model_version, right)
        if lv is None or rv is None:
            missing = [str(p) for p, v in ((left, lv), (right, rv)) if v is None]
            out.append({"pair": [left, right], "error": f"no valid vector for {', '.join(missing)}"})
            continue
        if lv.size != rv.size:
            out.append({"pair": [left, right], "error": "dimension mismatch"})
            continue
        clip_cos = float(np.dot(lv, rv))
        entry: dict = {"pair": [left, right], "clip_cosine": round(clip_cos, 4)}
        if not clip_only:
            ls = pair_shape_entry(con, shape_version, left)
            rs = pair_shape_entry(con, shape_version, right)
            if ls is not None and rs is not None and ls[0].size == rs[0].size:
                sh_cos = float(np.dot(ls[0], rs[0]))
                hyb = hybrid_score(clip_cos, sh_cos, ls[1], rs[1])
                entry["shape_cosine"] = round(sh_cos, 4)
                entry["pair_foreground"] = round(min(ls[1], rs[1]), 4)
                entry["hybrid_score"] = round(hyb, 4)
                entry["cosine"] = round(hyb, 4)
            else:
                entry["hybrid_score"] = round(float(np.clip(clip_cos, 0.0, 1.0)), 4)
                entry["cosine"] = round(clip_cos, 4)
        else:
            entry["cosine"] = round(clip_cos, 4)
        out.append(entry)
    return out


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("database", help="pulled pocketgallery.db")
    parser.add_argument("--model-version", default=DEFAULT_MODEL)
    parser.add_argument("--shape-version", default=DEFAULT_SHAPE_VERSION)
    parser.add_argument("--clip-only", action="store_true", help="ignore photo_shape_features and score pure CLIP")
    parser.add_argument("--sample", type=int, default=DEFAULT_SAMPLE, help="random photos to compare (0 = all)")
    parser.add_argument("--seed", type=int, default=0, help="sampling seed (reproducible runs)")
    parser.add_argument("--min-score", type=float, default=DEFAULT_MIN_SCORE)
    parser.add_argument("--relative-min", type=float, default=DEFAULT_RELATIVE_MIN)
    parser.add_argument("--pairs", help="labelled id:id pairs to score directly")
    parser.add_argument("--json", action="store_true", help="print machine-readable JSON")
    args = parser.parse_args()

    db_path = Path(args.database)
    if not db_path.exists():
        die(f"database not found: {db_path}")

    con = sqlite3.connect(f"file:{db_path}?mode=ro", uri=True)
    try:
        if args.pairs:
            result = {
                "mode": "clip_only" if args.clip_only else "hybrid",
                "model_version": args.model_version,
                "shape_version": args.shape_version,
                "pairs": report_pairs(con, args.model_version, args.shape_version, args.pairs, args.clip_only),
            }
        else:
            ids, clip_mat, dropped = load_embeddings(con, args.model_version, args.sample, args.seed)
            shapes = {} if args.clip_only else load_shapes_for_ids(con, ids, args.shape_version)
            sims, shape_hits = compute_similarity_matrix(ids, clip_mat, shapes, args.clip_only)
            result = report_distribution(sims, args.min_score, args.relative_min)
            result["mode"] = "clip_only" if (args.clip_only or shape_hits == 0) else "hybrid"
            result["model_version"] = args.model_version
            result["shape_version"] = args.shape_version
            result["shape_rows_used"] = shape_hits
            result["dropped_malformed_rows"] = dropped
    finally:
        con.close()

    if args.json:
        print(json.dumps(result, indent=2))
    else:
        print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
