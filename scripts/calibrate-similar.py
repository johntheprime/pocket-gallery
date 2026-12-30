#!/usr/bin/env python3
"""Calibrate the semantic-search thresholds against a pulled database.

The app stores L2-normalized embeddings as little-endian float16, so the
similarity of two photos is the dot product of their vectors. This script
measures what those scores actually look like on *your* library, which is what
`SIMILAR_MIN_SCORE` / `SIMILAR_RELATIVE_MIN` must be chosen against (see
docs/SEMANTIC-SEARCH-CALIBRATION.md).

Pull the database first (device must be rooted or debuggable):

    adb shell 'su -c "cp /data/data/com.pocketgallery/databases/pocketgallery.db* /data/local/tmp/"'
    adb pull /data/local/tmp/pocketgallery.db /tmp/pocketgallery.db
    adb pull /data/local/tmp/pocketgallery.db-wal /tmp/pocketgallery.db-wal

Usage:
    ./scripts/calibrate-similar.py /tmp/pocketgallery.db
    ./scripts/calibrate-similar.py /tmp/pocketgallery.db --sample 3000
    ./scripts/calibrate-similar.py /tmp/pocketgallery.db --pairs 1001682658:1001682659
    ./scripts/calibrate-similar.py /tmp/pocketgallery.db --model-version mobileclip-s0-136-v8 --json

Requires: python3 + numpy.
"""

from __future__ import annotations

import argparse
import json
import sqlite3
import sys

import numpy as np

DEFAULT_MODEL = "mobileclip-s0-136-v8"
DEFAULT_SAMPLE = 2000
DEFAULT_MIN_SCORE = 0.78
DEFAULT_RELATIVE_MIN = 0.88


def die(message: str) -> "None":
    print(f"error: {message}", file=sys.stderr)
    raise SystemExit(1)


def load_vectors(
    con: sqlite3.Connection, model_version: str, sample: int, seed: int
):
    rows = con.execute(
        """
        SELECT e.photoId, e.vector
        FROM photo_embeddings e
        JOIN photos p ON p.id = e.photoId
        WHERE e.modelVersion = ?
          AND p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
        """,
        (model_version,),
    ).fetchall()
    if not rows:
        die(f"no rows for modelVersion={model_version} (wrong --model-version?)")

    rng = np.random.default_rng(seed)
    if 0 < sample < len(rows):
        keep = np.sort(rng.choice(len(rows), size=sample, replace=False))
        rows = [rows[i] for i in keep]

    ids: list[int] = []
    vectors: list[np.ndarray] = []
    dropped = 0
    for photo_id, blob in rows:
        vector = np.frombuffer(blob, dtype="<f2").astype(np.float32)
        norm = float(np.linalg.norm(vector))
        if vector.size == 0 or not np.isfinite(norm) or norm <= 1e-6:
            dropped += 1
            continue
        ids.append(photo_id)
        vectors.append(vector / norm)
    if not vectors:
        die("every sampled row decoded to a degenerate vector")
    return ids, np.stack(vectors), dropped


def percentiles(values: np.ndarray, points=(1, 5, 25, 50, 75, 95, 99)) -> dict:
    return {f"p{p}": round(float(np.percentile(values, p)), 4) for p in points}


def report_distribution(matrix: np.ndarray, min_score: float, relative_min: float) -> dict:
    # Cosine between every sampled pair; drop the self-match from the top-1.
    # BLAS may raise spurious floating-point flags on some CPUs; the values
    # themselves are checked for finiteness below.
    with np.errstate(all="ignore"):
        sims = matrix @ matrix.T
    np.fill_diagonal(sims, -np.inf)
    top1 = sims.max(axis=1)
    top2 = np.partition(sims, -2, axis=1)[:, -2]

    # How many results each photo would show at the shipped thresholds
    # (absolute floor first, then the relative-to-best cut).
    kept = (sims >= min_score) & (sims >= top1[:, None] * relative_min)
    kept_per_photo = kept.sum(axis=1)

    return {
        "photos": int(matrix.shape[0]),
        "top1": percentiles(top1),
        "top2": percentiles(top2),
        "top1_minus_top2": percentiles(top1 - top2),
        "share_top1_at_or_above_min_score": round(float((top1 >= min_score).mean()), 4),
        "kept_per_photo": percentiles(kept_per_photo.astype(np.float64)),
        "share_with_no_result": round(float((kept_per_photo == 0).mean()), 4),
        "thresholds": {"min_score": min_score, "relative_min": relative_min},
    }


def pair_vector(con: sqlite3.Connection, model_version: str, photo_id: int):
    row = con.execute(
        "SELECT vector FROM photo_embeddings WHERE photoId = ? AND modelVersion = ?",
        (photo_id, model_version),
    ).fetchone()
    if row is None:
        return None
    vector = np.frombuffer(row[0], dtype="<f2").astype(np.float32)
    norm = float(np.linalg.norm(vector))
    if vector.size == 0 or not np.isfinite(norm) or norm <= 1e-6:
        return None
    return vector / norm


def report_pairs(con: sqlite3.Connection, model_version: str, pairs: str) -> list[dict]:
    """Score labelled pairs directly (independent of --sample)."""
    out = []
    for spec in pairs.split(","):
        spec = spec.strip()
        if not spec:
            continue
        try:
            left, right = (int(part) for part in spec.split(":"))
        except ValueError:
            die(f"bad --pairs entry {spec!r} (expected id:id)")
        left_vec = pair_vector(con, model_version, left)
        right_vec = pair_vector(con, model_version, right)
        if left_vec is None or right_vec is None:
            missing = [str(p) for p, v in ((left, left_vec), (right, right_vec)) if v is None]
            out.append({"pair": [left, right], "error": f"no vector for {', '.join(missing)}"})
            continue
        if left_vec.size != right_vec.size:
            out.append({"pair": [left, right], "error": "dimension mismatch"})
            continue
        out.append({"pair": [left, right], "cosine": round(float(np.dot(left_vec, right_vec)), 4)})
    return out


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("database", help="pulled pocketgallery.db")
    parser.add_argument("--model-version", default=DEFAULT_MODEL)
    parser.add_argument("--sample", type=int, default=DEFAULT_SAMPLE, help="random photos to compare (0 = all)")
    parser.add_argument("--seed", type=int, default=0, help="sampling seed (reproducible runs)")
    parser.add_argument("--min-score", type=float, default=DEFAULT_MIN_SCORE)
    parser.add_argument("--relative-min", type=float, default=DEFAULT_RELATIVE_MIN)
    parser.add_argument("--pairs", help="labelled id:id pairs to score directly")
    parser.add_argument("--json", action="store_true", help="machine-readable output")
    args = parser.parse_args()

    try:
        con = sqlite3.connect(f"file:{args.database}?mode=ro", uri=True)
    except sqlite3.Error as exc:
        die(f"cannot open {args.database}: {exc}")

    ids, matrix, dropped = load_vectors(con, args.model_version, args.sample, args.seed)
    result: dict = {
        "database": args.database,
        "model_version": args.model_version,
        "sample": len(ids),
        "dropped_degenerate": dropped,
        "distribution": report_distribution(matrix, args.min_score, args.relative_min),
    }
    if args.pairs:
        result["pairs"] = report_pairs(con, args.model_version, args.pairs)

    if args.json:
        print(json.dumps(result, indent=2))
        return

    dist = result["distribution"]
    print(f"database       : {args.database}")
    print(f"model version  : {args.model_version}")
    print(f"sample         : {len(ids)} photos ({dropped} degenerate rows dropped)")
    print(f"thresholds     : min_score={args.min_score} relative_min={args.relative_min}")
    print()
    print("nearest-neighbour cosine (self excluded):")
    for name in ("top1", "top2", "top1_minus_top2"):
        print(f"  {name:16s} " + "  ".join(f"{k}={v}" for k, v in dist[name].items()))
    print()
    print(f"photos whose best match clears min_score : {dist['share_top1_at_or_above_min_score']:.1%}")
    print(f"photos with no result at these thresholds: {dist['share_with_no_result']:.1%}")
    print("results kept per photo:")
    print("  " + "  ".join(f"{k}={v}" for k, v in dist["kept_per_photo"].items()))
    if "pairs" in result:
        print()
        print("labelled pairs:")
        for row in result["pairs"]:
            if "error" in row:
                print(f"  {row['pair'][0]}:{row['pair'][1]}  {row['error']}")
            else:
                print(f"  {row['pair'][0]}:{row['pair'][1]}  cosine={row['cosine']}")


if __name__ == "__main__":
    main()
