#!/usr/bin/env python3
"""Reproducible offline visual-similarity benchmark and candidate-study harness.

Generates a deterministic, zero-private-data synthetic evaluation corpus with
strict entity-grouped validation vs held-out test splits covering:
  1. Reported hard case: eyeglasses with same frame shape + different texture/color
     (positives) vs different frame shape + same/similar texture/color (hard negatives),
     rendered across varied backgrounds, scales, slight off-center shifts, rotations,
     and JPEG qualities. Validation and held-out test use disjoint texture/background
     families and include unseen frame geometries in test.
  2. Non-glasses shape-vs-appearance objects (mugs, bottles, watches).
  3. General photo similarity categories:
     - near_duplicates (crop/brightness/JPEG bursts)
     - same_scene (framed variations of the same synthetic scene)
     - screenshots_same_app (same UI chrome/theme, different content -> negatives)
     - screenshots_diff_app (different UI chrome & content -> negatives)
     - unrelated pairs (cross-category negatives)

Evaluates the bundled MobileCLIP-S0 ONNX vision model (`vision_model.onnx`,
136x136 INT8 QDQ) alongside offline candidate classes:
  (a) Calibration / ranking-only: threshold sweep, global centering, PCA whitening,
      reciprocal query expansion.
  (b) Preprocessing / input representation: aspect-preserving letterbox to CLIP,
      5-crop CLIP averaging, grayscale/edge-channel input to CLIP.
  (c) Lightweight offline shape/structure descriptors + gated hybrid reranking:
      color histogram (ablation), perceptual dHash, edge-magnitude grid, ORB keypoints,
      128d HOG-like orientation histogram (4x4x8) and multi-scale/pyramid HOG variants
      (pure-math, Kotlin-identical float16 sidecar).
  (d) Offline metric-learning linear projection adapter (512->64) trained on val
      and tested on held-out test (plus documented architectural analysis of
      alternative ONNX encoders).

Usage:
    python3 scripts/benchmark-similarity.py \\
        --model app/src/main/assets/models/vision_model.onnx \\
        --json-out /tmp/similarity-benchmark.json

Requires: python3 (3.10+), numpy, pillow, onnxruntime, opencv-python-headless (optional for ORB).
"""

from __future__ import annotations

import argparse
import hashlib
import io
import json
import math
import platform
import time
from dataclasses import dataclass, asdict
from pathlib import Path
from typing import Callable, Dict, List, Optional, Sequence, Tuple

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

try:
    import cv2  # type: ignore
except ImportError:
    cv2 = None

import onnxruntime as ort


BENCHMARK_VERSION = "pg-sim-bench-v1"
CLIP_INPUT_SIZE = 136
SHAPE_SIZE = 64
SHAPE_CELLS = 4
SHAPE_BINS = 8
SHAPE_DIM = SHAPE_CELLS * SHAPE_CELLS * SHAPE_BINS  # 128


# ---------------------------------------------------------------------------
# Deterministic synthetic corpus generator (zero private data)
# ---------------------------------------------------------------------------


@dataclass
class SampleMeta:
    sample_id: str
    split: str          # "val" or "test"
    category: str       # glasses | object | scene | screenshot | burst
    entity_key: str     # e.g. "glasses:round", "object:mug_tall", "scene:alpine_0"
    style_key: str      # e.g. texture/color family or app theme
    bg_key: str
    rotation_deg: float
    off_center: Tuple[float, float]


@dataclass
class PairSpec:
    left_idx: int
    right_idx: int
    label: int          # 1 = positive (should rank higher), 0 = negative
    group: str          # glasses_pos, glasses_hard_neg, glasses_easy_neg, object_pos, ...


def _make_background(
    w: int, h: int, bg_key: str, rng: np.random.Generator
) -> Image.Image:
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    xn = xx / max(1, w - 1)
    yn = yy / max(1, h - 1)
    if bg_key == "studio_white":
        base = np.full((h, w, 3), 240.0, dtype=np.float32)
        vig = 1.0 - 0.12 * ((xn - 0.5) ** 2 + (yn - 0.5) ** 2)
        arr = base * vig[:, :, None]
    elif bg_key == "warm_wood":
        grain = 14.0 * np.sin(yn * 48.0 + 3.0 * np.sin(xn * 9.0)) + 6.0 * np.sin(yn * 110.0)
        arr = np.stack([
            172.0 + grain + 12.0 * xn,
            132.0 + 0.8 * grain + 8.0 * xn,
            92.0 + 0.5 * grain,
        ], axis=-1)
    elif bg_key == "linen_grid":
        weave = 8.0 * (np.sin(xx * 0.9) + np.sin(yy * 0.9))
        arr = np.stack([224.0 + weave, 218.0 + weave, 206.0 + weave], axis=-1)
    elif bg_key == "marble":
        vein = np.abs(np.sin((xn * 5.0 + yn * 3.0 + 0.4 * np.sin(xn * 12.0)) * math.pi))
        vein = np.power(vein, 8.0) * 35.0
        arr = np.stack([232.0 - vein, 232.0 - vein * 0.95, 235.0 - vein * 0.85], axis=-1)
    elif bg_key == "dark_slate":
        grad = 18.0 * yn + 10.0 * xn
        arr = np.stack([52.0 + grad, 58.0 + grad, 68.0 + grad], axis=-1)
    elif bg_key == "fabric_stripes":
        st = 14.0 * np.sin((xn * 18.0 + yn * 12.0) * math.pi)
        arr = np.stack([188.0 + st, 196.0 + st * 0.8, 206.0 + st * 0.6], axis=-1)
    else:  # warm_linen
        grad = 15.0 * (xn - 0.5) + 12.0 * (yn - 0.5)
        arr = np.stack([228.0 + grad, 216.0 + grad, 198.0 + grad], axis=-1)
    noise = rng.normal(0.0, 2.5, size=(h, w, 3)).astype(np.float32)
    arr = np.clip(arr + noise, 0, 255).astype(np.uint8)
    return Image.fromarray(arr, mode="RGB")


def _make_texture_tile(w: int, h: int, style_key: str, rng: np.random.Generator) -> np.ndarray:
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    if style_key == "matte_black":
        arr = np.full((h, w, 3), [30, 32, 36], dtype=np.float32)
    elif style_key == "gold_metal":
        shine = 28.0 * np.sin((xx + yy) * 0.08)
        arr = np.stack([212 + shine, 175 + shine * 0.8, 78 + shine * 0.4], axis=-1)
    elif style_key == "cobalt_blue":
        shine = 18.0 * np.cos(xx * 0.06)
        arr = np.stack([36 + shine * 0.4, 92 + shine * 0.7, 196 + shine], axis=-1)
    elif style_key == "emerald_stripe":
        stripe = ((xx + yy) % 14 < 7).astype(np.float32)
        arr = np.stack([
            28 + 30 * stripe,
            118 + 52 * stripe,
            88 + 36 * stripe,
        ], axis=-1)
    elif style_key == "tortoiseshell":
        blob = np.sin(xx * 0.17 + np.cos(yy * 0.13) * 2.0) * np.cos(yy * 0.19)
        amber = (blob > 0.1).astype(np.float32)
        arr = np.stack([
            68 + 115 * amber,
            38 + 68 * amber,
            20 + 24 * amber,
        ], axis=-1)
    elif style_key == "silver_wire":
        shine = 24.0 * np.sin((xx - yy) * 0.1)
        arr = np.stack([186 + shine, 192 + shine, 202 + shine], axis=-1)
    elif style_key == "crimson_acetate":
        shine = 18.0 * np.sin(yy * 0.07)
        arr = np.stack([182 + shine, 36 + shine * 0.4, 48 + shine * 0.4], axis=-1)
    elif style_key == "amber_crystal":
        shine = 20.0 * np.sin((xx + 0.5 * yy) * 0.06)
        arr = np.stack([218 + shine, 152 + shine * 0.7, 68 + shine * 0.4], axis=-1)
    else:
        arr = np.full((h, w, 3), [120, 120, 120], dtype=np.float32)
    arr += rng.normal(0.0, 2.0, size=(h, w, 3)).astype(np.float32)
    return np.clip(arr, 0, 255).astype(np.uint8)


def _lens_polygon(shape_name: str, cx: float, cy: float, rw: float, rh: float, side: int) -> List[Tuple[float, float]]:
    """side = -1 for left lens, +1 for right lens."""
    pts: List[Tuple[float, float]] = []
    if shape_name == "round":
        r = min(rw, rh) * 0.96
        for i in range(48):
            a = 2.0 * math.pi * i / 48
            pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    elif shape_name == "rectangular":
        hw, hh = rw * 1.08, rh * 0.66
        pts = [
            (cx - hw, cy - hh), (cx + hw, cy - hh),
            (cx + hw, cy + hh), (cx - hw, cy + hh),
        ]
    elif shape_name == "cat_eye":
        # Distinct upswept outer upper corner, narrower rounded bottom
        outer = side
        pts = [
            (cx - outer * rw * 0.92, cy - rh * 0.52),
            (cx + outer * rw * 0.25, cy - rh * 0.70),
            (cx + outer * rw * 1.24, cy - rh * 1.08),
            (cx + outer * rw * 1.02, cy + rh * 0.12),
            (cx + outer * rw * 0.52, cy + rh * 0.74),
            (cx - outer * rw * 0.48, cy + rh * 0.68),
            (cx - outer * rw * 0.95, cy + rh * 0.10),
        ]
    elif shape_name == "aviator":
        # Teardrop drooping down-and-outward, flat top bar
        outer = side
        pts = [
            (cx - outer * rw * 0.92, cy - rh * 0.74),
            (cx + outer * rw * 0.96, cy - rh * 0.76),
            (cx + outer * rw * 1.08, cy - rh * 0.10),
            (cx + outer * rw * 0.88, cy + rh * 0.78),
            (cx + outer * rw * 0.28, cy + rh * 1.12),
            (cx - outer * rw * 0.44, cy + rh * 0.84),
            (cx - outer * rw * 0.86, cy + rh * 0.18),
        ]
    elif shape_name == "hexagonal":
        for i in range(6):
            a = math.pi / 6.0 + i * math.pi / 3.0
            pts.append((cx + rw * 1.02 * math.cos(a), cy + rh * 0.92 * math.sin(a)))
    elif shape_name == "browline":
        # Bold flat top, tapered bottom curve
        pts = [
            (cx - rw * 1.04, cy - rh * 0.78),
            (cx + rw * 1.04, cy - rh * 0.78),
            (cx + rw * 0.96, cy + rh * 0.08),
            (cx + rw * 0.66, cy + rh * 0.68),
            (cx, cy + rh * 0.82),
            (cx - rw * 0.66, cy + rh * 0.68),
            (cx - rw * 0.96, cy + rh * 0.08),
        ]
    elif shape_name == "oval":
        for i in range(48):
            a = 2.0 * math.pi * i / 48
            pts.append((cx + rw * 1.12 * math.cos(a), cy + rh * 0.62 * math.sin(a)))
    else:  # oversized_square (trapezoidal tall square)
        pts = [
            (cx - rw * 1.06, cy - rh * 0.94),
            (cx + rw * 1.06, cy - rh * 0.94),
            (cx + rw * 0.94, cy + rh * 0.96),
            (cx - rw * 0.94, cy + rh * 0.96),
        ]
    return pts


def _render_glasses(
    shape_name: str,
    style_key: str,
    bg_key: str,
    rng: np.random.Generator,
    w: int = 320,
    h: int = 240,
) -> Tuple[Image.Image, float, Tuple[float, float]]:
    bg = _make_background(w, h, bg_key, rng)
    tex = _make_texture_tile(w, h, style_key, rng)

    # Create frame mask and lens-tint mask on a high-res canvas, then rotate/place
    frame_mask = Image.new("L", (w, h), 0)
    lens_mask = Image.new("L", (w, h), 0)
    draw_f = ImageDraw.Draw(frame_mask)
    draw_l = ImageDraw.Draw(lens_mask)

    scale = float(rng.uniform(0.76, 1.04))
    dx = float(rng.uniform(-16.0, 16.0))
    dy = float(rng.uniform(-12.0, 12.0))
    cx0, cy0 = w * 0.5 + dx, h * 0.5 + dy
    lens_sep = 62.0 * scale
    rw = 42.0 * scale
    rh = 36.0 * scale
    stroke = max(5, int(round((9.5 if shape_name != "browline" else 6.0) * scale)))

    left_pts = _lens_polygon(shape_name, cx0 - lens_sep, cy0, rw, rh, side=-1)
    right_pts = _lens_polygon(shape_name, cx0 + lens_sep, cy0, rw, rh, side=+1)

    for pts in (left_pts, right_pts):
        draw_l.polygon(pts, fill=255)
        draw_f.line(pts + [pts[0]], fill=255, width=stroke, joint="curve")

    # Browline extra thick top bar; aviator double bridge
    if shape_name == "browline":
        for pts in (left_pts, right_pts):
            draw_f.line([pts[0], pts[1]], fill=255, width=int(stroke * 2.2))
    if shape_name == "aviator":
        draw_f.line(
            [(cx0 - lens_sep + rw * 0.2, cy0 - rh * 0.74), (cx0 + lens_sep - rw * 0.2, cy0 - rh * 0.74)],
            fill=255, width=max(4, stroke - 1),
        )
    # Center bridge
    bridge_y = cy0 - rh * 0.24
    draw_f.arc(
        [cx0 - lens_sep * 0.36, bridge_y - 12 * scale, cx0 + lens_sep * 0.36, bridge_y + 16 * scale],
        start=180, end=360, fill=255, width=stroke,
    )
    # Subtle temples peeking at edges
    temple_y = cy0 - rh * 0.36
    draw_f.line([(cx0 - lens_sep - rw * 1.02, temple_y), (cx0 - lens_sep - rw * 1.38, temple_y - 8 * scale)],
                fill=255, width=max(4, stroke - 2))
    draw_f.line([(cx0 + lens_sep + rw * 1.02, temple_y), (cx0 + lens_sep + rw * 1.38, temple_y - 8 * scale)],
                fill=255, width=max(4, stroke - 2))

    # Drop shadow
    rot = float(rng.uniform(-9.0, 9.0))
    frame_mask = frame_mask.rotate(rot, resample=Image.BILINEAR, center=(cx0, cy0))
    lens_mask = lens_mask.rotate(rot, resample=Image.BILINEAR, center=(cx0, cy0))
    shadow = frame_mask.filter(ImageFilter.GaussianBlur(radius=3.5))

    bg_arr = np.array(bg, dtype=np.float32)
    sh_arr = (np.array(shadow, dtype=np.float32) / 255.0)[:, :, None]
    # Offset shadow slightly down-right
    sh_roll = np.roll(np.roll(sh_arr, 4, axis=0), 3, axis=1)
    bg_arr = bg_arr * (1.0 - 0.28 * sh_roll)

    # Subtle glass reflection tint inside lenses
    l_arr = (np.array(lens_mask, dtype=np.float32) / 255.0)[:, :, None]
    tint = np.array([215.0, 230.0, 240.0], dtype=np.float32)
    bg_arr = bg_arr * (1.0 - 0.18 * l_arr) + tint * (0.18 * l_arr)

    # Composite textured frame
    f_arr = (np.array(frame_mask, dtype=np.float32) / 255.0)[:, :, None]
    out = bg_arr * (1.0 - f_arr) + tex.astype(np.float32) * f_arr
    img = Image.fromarray(np.clip(out, 0, 255).astype(np.uint8), mode="RGB")

    # Apply realistic JPEG compression
    buf = io.BytesIO()
    img.save(buf, format="JPEG", quality=int(rng.integers(78, 95)))
    buf.seek(0)
    return Image.open(buf).convert("RGB"), rot, (dx / w, dy / h)


def _render_non_glasses_object(
    obj_shape: str, style_key: str, bg_key: str, rng: np.random.Generator, w: int = 320, h: int = 240
) -> Image.Image:
    bg = _make_background(w, h, bg_key, rng)
    tex = _make_texture_tile(w, h, style_key, rng)
    mask = Image.new("L", (w, h), 0)
    draw = ImageDraw.Draw(mask)
    cx, cy = w * 0.5 + float(rng.uniform(-14, 14)), h * 0.5 + float(rng.uniform(-10, 10))
    sc = float(rng.uniform(0.82, 1.04))
    if obj_shape == "mug":
        draw.rounded_rectangle([cx - 48 * sc, cy - 52 * sc, cx + 36 * sc, cy + 56 * sc], radius=10, fill=255)
        draw.arc([cx + 16 * sc, cy - 30 * sc, cx + 68 * sc, cy + 28 * sc], start=-90, end=90, fill=255, width=10)
    elif obj_shape == "bottle":
        draw.rounded_rectangle([cx - 32 * sc, cy - 26 * sc, cx + 32 * sc, cy + 78 * sc], radius=14, fill=255)
        draw.rectangle([cx - 14 * sc, cy - 76 * sc, cx + 14 * sc, cy - 20 * sc], fill=255)
        draw.rectangle([cx - 17 * sc, cy - 84 * sc, cx + 17 * sc, cy - 72 * sc], fill=255)
    elif obj_shape == "watch":
        draw.rectangle([cx - 18 * sc, cy - 88 * sc, cx + 18 * sc, cy + 88 * sc], fill=255)
        draw.ellipse([cx - 40 * sc, cy - 40 * sc, cx + 40 * sc, cy + 40 * sc], fill=255)
        draw.ellipse([cx - 30 * sc, cy - 30 * sc, cx + 30 * sc, cy + 30 * sc], fill=0)
    else:  # triangle_stand
        draw.polygon([(cx, cy - 70 * sc), (cx + 72 * sc, cy + 62 * sc), (cx - 72 * sc, cy + 62 * sc)], fill=255)
    rot = float(rng.uniform(-8, 8))
    mask = mask.rotate(rot, resample=Image.BILINEAR, center=(cx, cy))
    m_arr = (np.array(mask, dtype=np.float32) / 255.0)[:, :, None]
    out = np.array(bg, dtype=np.float32) * (1.0 - m_arr) + tex.astype(np.float32) * m_arr
    return Image.fromarray(np.clip(out, 0, 255).astype(np.uint8), mode="RGB")


def _render_scene(scene_id: int, variant: int, rng: np.random.Generator, w: int = 320, h: int = 240) -> Image.Image:
    # Deterministic scenic landscape with slight framing/brightness shifts for near-dups & same-scene
    local_rng = np.random.default_rng(1000 + scene_id * 37)
    sky_top = local_rng.integers(60, 210, size=3).astype(np.float32)
    sky_bot = local_rng.integers(140, 245, size=3).astype(np.float32)
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    t = (yy / h)[:, :, None]
    img = sky_top * (1.0 - t) + sky_bot * t

    shift_x = float(rng.uniform(-14, 14)) if variant > 0 else 0.0
    horizon = int(h * local_rng.uniform(0.48, 0.68))
    # Mountain silhouette
    xs = np.arange(w, dtype=np.float32) + shift_x
    freq1 = local_rng.uniform(0.015, 0.035)
    freq2 = local_rng.uniform(0.04, 0.09)
    amp1 = local_rng.uniform(24, 52)
    amp2 = local_rng.uniform(8, 22)
    ridge = horizon - amp1 * np.abs(np.sin(xs * freq1)) - amp2 * np.cos(xs * freq2)
    mtn_col = local_rng.integers(30, 120, size=3).astype(np.float32)
    fg_col = local_rng.integers(40, 160, size=3).astype(np.float32)
    for x in range(w):
        ry = int(np.clip(ridge[x], 0, h - 1))
        img[ry:horizon, x] = mtn_col
        img[horizon:, x] = fg_col * (0.85 + 0.3 * (np.arange(h - horizon) / max(1, h - horizon)))[:, None]

    # Sun/moon circle
    sun_x = int(local_rng.uniform(0.2, 0.8) * w - shift_x * 0.6)
    sun_y = int(local_rng.uniform(0.15, 0.35) * h)
    sun_r = int(local_rng.uniform(14, 24))
    pil = Image.fromarray(np.clip(img, 0, 255).astype(np.uint8), mode="RGB")
    draw = ImageDraw.Draw(pil)
    draw.ellipse([sun_x - sun_r, sun_y - sun_r, sun_x + sun_r, sun_y + sun_r], fill=(252, 238, 185))
    # Brightness / minor crop perturbation
    arr = np.array(pil, dtype=np.float32) * float(rng.uniform(0.92, 1.08))
    arr += rng.normal(0.0, 2.0, size=arr.shape)
    return Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), mode="RGB")


def _render_screenshot(app_theme: str, content_seed: int, w: int = 240, h: int = 360) -> Image.Image:
    rng = np.random.default_rng(5000 + content_seed)
    themes = {
        "bank_white": ((248, 249, 251), (25, 102, 210), (235, 239, 245)),
        "chat_green": ((242, 245, 243), (27, 107, 88), (225, 238, 231)),
        "feed_dark": ((22, 25, 30), (224, 96, 62), (38, 43, 52)),
    }
    bg_c, acc_c, card_c = themes[app_theme]
    img = Image.new("RGB", (w, h), bg_c)
    draw = ImageDraw.Draw(img)
    # App top bar
    draw.rectangle([0, 0, w, 46], fill=acc_c)
    # Distinct card blocks / fake text lines per content_seed
    y = 60
    for _ in range(int(rng.integers(3, 6))):
        ch = int(rng.integers(36, 72))
        if y + ch > h - 20:
            break
        draw.rounded_rectangle([12, y, w - 12, y + ch], radius=8, fill=card_c)
        # Simulated text bars
        n_lines = int(rng.integers(2, 4))
        for li in range(n_lines):
            lw = int(rng.uniform(0.35, 0.85) * (w - 48))
            ly = y + 10 + li * 12
            if ly + 6 < y + ch:
                bar_c = (155, 165, 175) if app_theme != "feed_dark" else (120, 130, 145)
                draw.rectangle([22, ly, 22 + lw, ly + 5], fill=bar_c)
        y += ch + 10
    return img


def _render_burst_variant(base_img: Image.Image, rng: np.random.Generator) -> Image.Image:
    """Near-duplicate rapid camera burst shot: tiny crop/shift, mild exposure jitter, JPEG re-encode."""
    w, h = base_img.size
    dx = int(rng.integers(-6, 7))
    dy = int(rng.integers(-5, 6))
    inset = int(rng.integers(4, 10))
    x0 = max(0, min(w - 16, inset + dx))
    y0 = max(0, min(h - 16, inset + dy))
    x1 = max(x0 + 16, min(w, w - inset + dx))
    y1 = max(y0 + 16, min(h, h - inset + dy))
    cropped = base_img.crop((x0, y0, x1, y1)).resize((w, h), Image.BILINEAR)
    arr = np.asarray(cropped, dtype=np.float32) * float(rng.uniform(0.95, 1.05))
    arr += rng.normal(0.0, 2.0, size=arr.shape)
    out = Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), mode="RGB")
    buf = io.BytesIO()
    out.save(buf, format="JPEG", quality=int(rng.integers(80, 95)))
    buf.seek(0)
    return Image.open(buf).convert("RGB")


def build_corpus() -> Tuple[List[Image.Image], List[SampleMeta], List[PairSpec], str]:
    images: List[Image.Image] = []
    metas: List[SampleMeta] = []
    hasher = hashlib.sha256()

    def add_sample(img: Image.Image, meta: SampleMeta) -> int:
        idx = len(images)
        images.append(img)
        metas.append(meta)
        hasher.update(meta.sample_id.encode("utf-8"))
        hasher.update(img.tobytes())
        return idx

    # --- Split 1: Validation (seed 101) ---
    rng_val = np.random.default_rng(101)
    val_shapes = ["round", "rectangular", "cat_eye", "aviator"]
    val_styles = ["matte_black", "gold_metal", "cobalt_blue", "emerald_stripe"]
    val_bgs = ["studio_white", "warm_wood", "linen_grid"]
    for sh in val_shapes:
        for st in val_styles:
            bg = val_bgs[int(rng_val.integers(0, len(val_bgs)))]
            img, rot, oc = _render_glasses(sh, st, bg, rng_val)
            add_sample(img, SampleMeta(f"val_gl_{sh}_{st}", "val", "glasses", f"glasses:{sh}", st, bg, rot, oc))

    for obj in ("mug", "bottle"):
        for st in val_styles[:3]:
            bg = val_bgs[int(rng_val.integers(0, len(val_bgs)))]
            img = _render_non_glasses_object(obj, st, bg, rng_val)
            add_sample(img, SampleMeta(f"val_obj_{obj}_{st}", "val", "object", f"object:{obj}", st, bg, 0.0, (0.0, 0.0)))

    for sid in range(4):
        for v in range(2):
            img = _render_scene(sid, v, rng_val)
            add_sample(img, SampleMeta(f"val_sc_{sid}_v{v}", "val", "scene", f"scene:{sid}", f"v{v}", "scene", 0.0, (0.0, 0.0)))

    for bid in range(3):
        base_b = _render_scene(100 + bid, 0, rng_val)
        add_sample(base_b, SampleMeta(f"val_burst_{bid}_0", "val", "burst", f"burst:{bid}", "shot0", "burst", 0.0, (0.0, 0.0)))
        for shot in range(1, 3):
            b_img = _render_burst_variant(base_b, rng_val)
            add_sample(b_img, SampleMeta(f"val_burst_{bid}_{shot}", "val", "burst", f"burst:{bid}", f"shot{shot}", "burst", 0.0, (0.0, 0.0)))

    for app_t in ("bank_white", "chat_green"):
        for cs in range(3):
            img = _render_screenshot(app_t, cs + (0 if app_t == "bank_white" else 50))
            add_sample(img, SampleMeta(f"val_ss_{app_t}_{cs}", "val", "screenshot", f"ss:{app_t}:{cs}", app_t, "ui", 0.0, (0.0, 0.0)))

    # --- Split 2: Held-out Test (seed 202, disjoint styles, backgrounds, + 4 unseen shapes) ---
    rng_test = np.random.default_rng(202)
    test_shapes = [
        "round", "rectangular", "cat_eye", "aviator",
        "hexagonal", "browline", "oval", "oversized_square",
    ]
    test_styles = ["tortoiseshell", "silver_wire", "crimson_acetate", "amber_crystal"]
    test_bgs = ["marble", "dark_slate", "fabric_stripes", "warm_linen"]
    for sh in test_shapes:
        for st in test_styles:
            bg = test_bgs[int(rng_test.integers(0, len(test_bgs)))]
            img, rot, oc = _render_glasses(sh, st, bg, rng_test)
            add_sample(img, SampleMeta(f"test_gl_{sh}_{st}", "test", "glasses", f"glasses:{sh}", st, bg, rot, oc))

    for obj in ("mug", "bottle", "watch", "triangle_stand"):
        for st in test_styles[:3]:
            bg = test_bgs[int(rng_test.integers(0, len(test_bgs)))]
            img = _render_non_glasses_object(obj, st, bg, rng_test)
            add_sample(img, SampleMeta(f"test_obj_{obj}_{st}", "test", "object", f"object:{obj}", st, bg, 0.0, (0.0, 0.0)))

    for sid in range(10, 16):
        for v in range(2):
            img = _render_scene(sid, v, rng_test)
            add_sample(img, SampleMeta(f"test_sc_{sid}_v{v}", "test", "scene", f"scene:{sid}", f"v{v}", "scene", 0.0, (0.0, 0.0)))

    for bid in range(10, 14):
        base_b = _render_scene(200 + bid, 0, rng_test)
        add_sample(base_b, SampleMeta(f"test_burst_{bid}_0", "test", "burst", f"burst:{bid}", "shot0", "burst", 0.0, (0.0, 0.0)))
        for shot in range(1, 3):
            b_img = _render_burst_variant(base_b, rng_test)
            add_sample(b_img, SampleMeta(f"test_burst_{bid}_{shot}", "test", "burst", f"burst:{bid}", f"shot{shot}", "burst", 0.0, (0.0, 0.0)))

    for app_t in ("bank_white", "chat_green", "feed_dark"):
        for cs in range(3):
            img = _render_screenshot(app_t, 200 + cs + (0 if app_t == "bank_white" else 20 if app_t == "chat_green" else 40))
            add_sample(img, SampleMeta(f"test_ss_{app_t}_{cs}", "test", "screenshot", f"ss:{app_t}:{cs}", app_t, "ui", 0.0, (0.0, 0.0)))

    # Build labelled pairs separately within val and within test
    pairs: List[PairSpec] = []
    for split in ("val", "test"):
        idxs = [i for i, m in enumerate(metas) if m.split == split]
        for a_pos in range(len(idxs)):
            i = idxs[a_pos]
            mi = metas[i]
            for b_pos in range(a_pos + 1, len(idxs)):
                j = idxs[b_pos]
                mj = metas[j]
                if mi.category == "glasses" and mj.category == "glasses":
                    if mi.entity_key == mj.entity_key and mi.style_key != mj.style_key:
                        pairs.append(PairSpec(i, j, 1, "glasses_same_frame_diff_tex"))
                    elif mi.entity_key != mj.entity_key and mi.style_key == mj.style_key:
                        pairs.append(PairSpec(i, j, 0, "glasses_diff_frame_same_tex"))
                    elif mi.entity_key != mj.entity_key and mi.style_key != mj.style_key:
                        pairs.append(PairSpec(i, j, 0, "glasses_diff_frame_diff_tex"))
                elif mi.category == "object" and mj.category == "object":
                    if mi.entity_key == mj.entity_key and mi.style_key != mj.style_key:
                        pairs.append(PairSpec(i, j, 1, "object_same_shape_diff_tex"))
                    elif mi.entity_key != mj.entity_key and mi.style_key == mj.style_key:
                        pairs.append(PairSpec(i, j, 0, "object_diff_shape_same_tex"))
                elif mi.category == "scene" and mj.category == "scene":
                    if mi.entity_key == mj.entity_key:
                        pairs.append(PairSpec(i, j, 1, "scene_same_or_burst"))
                    else:
                        pairs.append(PairSpec(i, j, 0, "scene_unrelated"))
                elif mi.category == "burst" and mj.category == "burst":
                    if mi.entity_key == mj.entity_key:
                        pairs.append(PairSpec(i, j, 1, "burst_near_duplicate"))
                    else:
                        pairs.append(PairSpec(i, j, 0, "burst_unrelated"))
                elif mi.category == "screenshot" and mj.category == "screenshot":
                    if mi.style_key == mj.style_key:
                        pairs.append(PairSpec(i, j, 0, "screenshot_same_app_diff_content"))
                    else:
                        pairs.append(PairSpec(i, j, 0, "screenshot_diff_app"))
                else:
                    # Cross-category negatives (subsample deterministically to keep pair balance clean)
                    if (i * 31 + j * 17) % 11 == 0:
                        pairs.append(PairSpec(i, j, 0, "cross_category_unrelated"))

    return images, metas, pairs, hasher.hexdigest()[:16]


# ---------------------------------------------------------------------------
# Exact Android-parity MobileCLIP preprocessing & inference
# ---------------------------------------------------------------------------


def clip_preprocess_center_crop(img: Image.Image, target: int = CLIP_INPUT_SIZE) -> np.ndarray:
    w, h = img.size
    if w < h:
        sw = target
        sh = max(target, int((h / float(w)) * target))
    else:
        sh = target
        sw = max(target, int((w / float(h)) * target))
    resized = img.resize((sw, sh), Image.BILINEAR)
    cx = max(0, (sw - target) // 2)
    cy = max(0, (sh - target) // 2)
    crop = resized.crop((cx, cy, cx + target, cy + target))
    arr = np.asarray(crop, dtype=np.float32) / 255.0  # raw 0..1 (graph bakes CLIP mean/std)
    return np.transpose(arr, (2, 0, 1))[None, :, :, :].copy()


def clip_preprocess_letterbox(img: Image.Image, target: int = CLIP_INPUT_SIZE) -> np.ndarray:
    w, h = img.size
    scale = target / float(max(w, h))
    nw = max(1, int(round(w * scale)))
    nh = max(1, int(round(h * scale)))
    resized = img.resize((nw, nh), Image.BILINEAR)
    canvas = Image.new("RGB", (target, target), (128, 128, 128))
    canvas.paste(resized, ((target - nw) // 2, (target - nh) // 2))
    arr = np.asarray(canvas, dtype=np.float32) / 255.0
    return np.transpose(arr, (2, 0, 1))[None, :, :, :].copy()


def clip_preprocess_5crop(img: Image.Image, target: int = CLIP_INPUT_SIZE) -> List[np.ndarray]:
    w, h = img.size
    big = int(round(target * 1.25))
    if w < h:
        sw, sh = big, max(big, int((h / float(w)) * big))
    else:
        sh, sw = big, max(big, int((w / float(h)) * big))
    r = img.resize((sw, sh), Image.BILINEAR)
    coords = [
        ((sw - target) // 2, (sh - target) // 2),
        (0, 0),
        (sw - target, 0),
        (0, sh - target),
        (sw - target, sh - target),
    ]
    out = []
    for cx, cy in coords:
        crop = r.crop((cx, cy, cx + target, cy + target))
        arr = np.asarray(crop, dtype=np.float32) / 255.0
        out.append(np.transpose(arr, (2, 0, 1))[None, :, :, :].copy())
    return out


def clip_preprocess_edge_rgb(img: Image.Image, target: int = CLIP_INPUT_SIZE) -> np.ndarray:
    lb = clip_preprocess_letterbox(img, target)[0]  # 3xHxW
    gray = 0.299 * lb[0] + 0.587 * lb[1] + 0.114 * lb[2]
    gx = np.zeros_like(gray)
    gy = np.zeros_like(gray)
    gx[:, 1:-1] = gray[:, 2:] - gray[:, :-2]
    gy[1:-1, :] = gray[2:, :] - gray[:-2, :]
    mag = np.sqrt(gx * gx + gy * gy)
    mx = float(mag.max())
    if mx > 1e-6:
        mag = mag / mx
    rgb = np.stack([mag, mag, mag], axis=0)[None, :, :, :].astype(np.float32)
    return rgb


def l2_normalize(v: np.ndarray) -> np.ndarray:
    n = float(np.linalg.norm(v))
    return v / n if n > 1e-12 else np.zeros_like(v)


def fp16_roundtrip(v: np.ndarray) -> np.ndarray:
    return l2_normalize(v.astype(np.float16).astype(np.float32))


# ---------------------------------------------------------------------------
# Pure-math Kotlin-parity descriptors (Class 3 candidates)
# ---------------------------------------------------------------------------


def _letterbox_gray(img: Image.Image, size: int = SHAPE_SIZE) -> np.ndarray:
    w, h = img.size
    scale = size / float(max(w, h))
    nw = max(1, int(round(w * scale)))
    nh = max(1, int(round(h * scale)))
    resized = img.resize((nw, nh), Image.BILINEAR)
    # Pad with border-median luminance so letterbox edges never create fake strong contours
    r_arr = np.asarray(resized, dtype=np.float32)
    gray_r = (0.299 * r_arr[:, :, 0] + 0.587 * r_arr[:, :, 1] + 0.114 * r_arr[:, :, 2]) / 255.0
    border_vals = np.concatenate([gray_r[0, :], gray_r[-1, :], gray_r[:, 0], gray_r[:, -1]])
    pad_val = float(np.median(border_vals))
    canvas = np.full((size, size), pad_val, dtype=np.float32)
    ox = (size - nw) // 2
    oy = (size - nh) // 2
    canvas[oy : oy + nh, ox : ox + nw] = gray_r
    return canvas


def extract_hog_128(img: Image.Image, size: int = SHAPE_SIZE, cells: int = SHAPE_CELLS, bins: int = SHAPE_BINS) -> np.ndarray:
    """128d pure-math HOG-like unsigned gradient orientation histogram (4x4x8).

    Invariant to polarity (light-on-dark vs dark-on-light frames produce identical
    unsigned angles in [0, pi)), contrast-normalized per cell + global L2.
    """
    gray = _letterbox_gray(img, size)
    # Sobel 3x3
    gx = (
        -gray[:-2, :-2] + gray[:-2, 2:]
        - 2.0 * gray[1:-1, :-2] + 2.0 * gray[1:-1, 2:]
        - gray[2:, :-2] + gray[2:, 2:]
    )
    gy = (
        -gray[:-2, :-2] - 2.0 * gray[:-2, 1:-1] - gray[:-2, 2:]
        + gray[2:, :-2] + 2.0 * gray[2:, 1:-1] + gray[2:, 2:]
    )
    mag = np.sqrt(gx * gx + gy * gy)
    ang = np.arctan2(gy, gx)
    ang = np.where(ang < 0.0, ang + math.pi, ang)  # unsigned [0, pi)
    bin_f = (ang / math.pi) * bins

    h_in, w_in = mag.shape  # (size-2, size-2)
    cell_h = h_in / float(cells)
    cell_w = w_in / float(cells)
    desc = np.zeros((cells, cells, bins), dtype=np.float32)
    for y in range(h_in):
        cy = min(cells - 1, int(y / cell_h))
        for x in range(w_in):
            m = float(mag[y, x])
            if m <= 1e-6:
                continue
            cx = min(cells - 1, int(x / cell_w))
            bf = float(bin_f[y, x])
            b0 = int(bf) % bins
            b1 = (b0 + 1) % bins
            w1 = bf - math.floor(bf)
            w0 = 1.0 - w1
            desc[cy, cx, b0] += m * w0
            desc[cy, cx, b1] += m * w1

    # Soft per-cell L2-Hys normalization reduces lighting/background gradient dominance
    for cy in range(cells):
        for cx in range(cells):
            cell_v = desc[cy, cx]
            n = float(np.linalg.norm(cell_v)) + 1e-5
            cell_v = np.minimum(cell_v / n, 0.35)
            desc[cy, cx] = cell_v / (float(np.linalg.norm(cell_v)) + 1e-5)
    return fp16_roundtrip(desc.reshape(-1))


def extract_hog_pyramid_160(img: Image.Image) -> np.ndarray:
    """Multi-scale pyramid HOG: 4x4x8 (128d) + 2x2x8 (32d) = 160d."""
    h4 = extract_hog_128(img, size=64, cells=4, bins=8)
    h2 = extract_hog_128(img, size=64, cells=2, bins=8)
    return fp16_roundtrip(np.concatenate([h4 * 0.80, h2 * 0.60]))


def extract_hog_fg_128(img: Image.Image) -> np.ndarray:
    """Foreground-cropped 128d HOG: locate high-gradient bounding box before 4x4x8 HOG.

    Gives scale and translation invariance for small/off-center objects (e.g., glasses)
    without running any extra neural network or object detector.
    """
    gray = _letterbox_gray(img, 96)
    gx = (
        -gray[:-2, :-2] + gray[:-2, 2:]
        - 2.0 * gray[1:-1, :-2] + 2.0 * gray[1:-1, 2:]
        - gray[2:, :-2] + gray[2:, 2:]
    )
    gy = (
        -gray[:-2, :-2] - 2.0 * gray[:-2, 1:-1] - gray[:-2, 2:]
        + gray[2:, :-2] + 2.0 * gray[2:, 1:-1] + gray[2:, 2:]
    )
    mag = np.sqrt(gx * gx + gy * gy)
    # Suppress border 2px ring and threshold at top gradient energy
    inner = mag.copy()
    inner[:2, :] = 0.0
    inner[-2:, :] = 0.0
    inner[:, :2] = 0.0
    inner[:, -2:] = 0.0
    thr = float(np.percentile(inner, 82))
    ys, xs = np.where(inner >= max(thr, 0.08))
    if ys.size >= 16:
        y0 = max(0, int(np.percentile(ys, 3)) - 3)
        y1 = min(gray.shape[0], int(np.percentile(ys, 97)) + 5)
        x0 = max(0, int(np.percentile(xs, 3)) - 3)
        x1 = min(gray.shape[1], int(np.percentile(xs, 97)) + 5)
        if (y1 - y0) >= 12 and (x1 - x0) >= 12:
            sub = gray[y0:y1, x0:x1]
            sub_img = Image.fromarray(np.clip(sub * 255.0, 0, 255).astype(np.uint8), mode="L").convert("RGB")
            return extract_hog_128(sub_img, size=64, cells=4, bins=8)
    return extract_hog_128(img, size=64, cells=4, bins=8)


def _box_blur_3x3(rgb: np.ndarray) -> np.ndarray:
    """Separable [1, 2, 1]/4 blur with edge replication (matches ShapeDescriptor.kt)."""
    pad_x = np.pad(rgb, ((0, 0), (1, 1), (0, 0)), mode="edge")
    tmp = 0.25 * pad_x[:, :-2, :] + 0.50 * pad_x[:, 1:-1, :] + 0.25 * pad_x[:, 2:, :]
    pad_y = np.pad(tmp, ((1, 1), (0, 0), (0, 0)), mode="edge")
    return (0.25 * pad_y[:-2, :, :] + 0.50 * pad_y[1:-1, :, :] + 0.25 * pad_y[2:, :, :]).astype(np.float32)


def _bilinear_resize_rgb_exact(src: np.ndarray, dst_w: int, dst_h: int) -> np.ndarray:
    """Half-pixel-center bilinear resize matching ShapeDescriptor.kt."""
    src_h, src_w, _ = src.shape
    scale_x = src_w / float(dst_w)
    scale_y = src_h / float(dst_h)
    sy = np.clip((np.arange(dst_h, dtype=np.float32) + 0.5) * scale_y - 0.5, 0.0, float(src_h - 1))
    sx = np.clip((np.arange(dst_w, dtype=np.float32) + 0.5) * scale_x - 0.5, 0.0, float(src_w - 1))
    y0 = np.clip(np.floor(sy).astype(np.int32), 0, src_h - 1)
    x0 = np.clip(np.floor(sx).astype(np.int32), 0, src_w - 1)
    y1 = np.minimum(src_h - 1, y0 + 1)
    x1 = np.minimum(src_w - 1, x0 + 1)
    fy = (sy - y0)[:, None, None]
    fx = (sx - x0)[None, :, None]
    c00 = src[y0[:, None], x0[None, :], :]
    c01 = src[y0[:, None], x1[None, :], :]
    c10 = src[y1[:, None], x0[None, :], :]
    c11 = src[y1[:, None], x1[None, :], :]
    return ((c00 * (1.0 - fx) + c01 * fx) * (1.0 - fy) + (c10 * (1.0 - fx) + c11 * fx) * fy).astype(np.float32)


def extract_canonical_hog_128_from_rgb(rgb_u8: np.ndarray) -> Tuple[np.ndarray, float]:
    """Kotlin-identical `canonical-hog-v1` (ShapeDescriptor.kt) returning (vec128, fg_conf)."""
    h, w, _ = rgb_u8.shape
    work_size = 80
    out_size = 64
    if max(w, h) > work_size or w < 8 or h < 8:
        scale = work_size / float(max(w, h))
        nw = max(8, int(round(w * scale)))
        nh = max(8, int(round(h * scale)))
    else:
        nw, nh = w, h

    full = rgb_u8.astype(np.float32) / 255.0
    rgb = full if (nw == w and nh == h) else _bilinear_resize_rgb_exact(full, nw, nh)
    rgb_s = _box_blur_3x3(rgb)

    border_count = float(2 * nw + 2 * nh)
    top = rgb_s[0, :, :]
    bot = rgb_s[nh - 1, :, :]
    left = rgb_s[:, 0, :]
    right = rgb_s[:, nw - 1, :]
    bg = (top.sum(axis=0) + bot.sum(axis=0) + left.sum(axis=0) + right.sum(axis=0)) / border_count
    dev = (
        np.abs(top - bg).sum(axis=0)
        + np.abs(bot - bg).sum(axis=0)
        + np.abs(left - bg).sum(axis=0)
        + np.abs(right - bg).sum(axis=0)
    ) / border_count

    tb_drift = float(np.linalg.norm(top.mean(axis=0) - bot.mean(axis=0)))
    lr_drift = float(np.linalg.norm(left.mean(axis=0) - right.mean(axis=0)))
    edge_drift = max(tb_drift, lr_drift)
    border_dev = float(np.linalg.norm(dev))
    border_coherence = float(np.clip(1.0 - (edge_drift * 1.8 + border_dev * 2.0), 0.0, 1.0))

    denom = dev * 2.5 + 0.08
    u = (np.arange(nw, dtype=np.float32) / max(1, nw - 1) - 0.5) * 2.0
    v = (np.arange(nh, dtype=np.float32) / max(1, nh - 1) - 0.5) * 2.0
    wx = 1.0 - 0.55 * (u ** 4)
    wy = 1.0 - 0.55 * (v ** 4)
    diff = (rgb_s - bg[None, None, :]) / denom[None, None, :]
    sal = np.sqrt(np.sum(diff * diff, axis=-1)) * wy[:, None] * wx[None, :]
    sal_max = float(sal.max())
    sal_mean = float(sal.mean())
    sal_std = float(sal.std())

    fg_conf = 0.0
    roi = None
    if sal_max > 0.25:
        thr = max(sal_mean + 1.15 * sal_std, sal_max * 0.34)
        ys, xs = np.where(sal >= thr)
        if ys.size >= 12:
            x0 = max(0, int(xs.min()) - 2)
            x1 = min(nw, int(xs.max()) + 3)
            y0 = max(0, int(ys.min()) - 2)
            y1 = min(nh, int(ys.max()) + 3)
            bw, bh = x1 - x0, y1 - y0
            area_frac = float(bw * bh) / float(nw * nh)
            if bw >= 8 and bh >= 8 and area_frac < 0.90:
                loc_score = float(np.clip((0.90 - area_frac) / 0.35, 0.0, 1.0))
                peak_score = float(np.clip((sal_max - 0.4) / 2.5, 0.0, 1.0))
                fg_conf = float(np.clip(
                    border_coherence * (0.4 + 0.6 * loc_score) * (0.4 + 0.6 * peak_score),
                    0.0, 1.0,
                ))
                side = max(bw, bh) * 1.15
                cx = (x0 + x1) * 0.5
                cy = (y0 + y1) * 0.5
                step = side / float(out_size - 1)
                gx = cx - side * 0.5 + np.arange(out_size, dtype=np.float32) * step
                gy = cy - side * 0.5 + np.arange(out_size, dtype=np.float32) * step
                ix = np.floor(gx).astype(np.int32)
                iy = np.floor(gy).astype(np.int32)
                fx = (gx - ix)[None, :, None]
                fy = (gy - iy)[:, None, None]
                valid = (iy[:, None] >= 0) & (iy[:, None] < nh - 1) & (ix[None, :] >= 0) & (ix[None, :] < nw - 1)
                ix_c = np.clip(ix, 0, nw - 2)
                iy_c = np.clip(iy, 0, nh - 2)
                c00 = rgb[iy_c[:, None], ix_c[None, :], :]
                c01 = rgb[iy_c[:, None], ix_c[None, :] + 1, :]
                c10 = rgb[iy_c[:, None] + 1, ix_c[None, :], :]
                c11 = rgb[iy_c[:, None] + 1, ix_c[None, :] + 1, :]
                interp = (c00 * (1.0 - fx) + c01 * fx) * (1.0 - fy) + (c10 * (1.0 - fx) + c11 * fx) * fy
                roi = np.where(valid[:, :, None], interp, bg[None, None, :]).astype(np.float32)

    if roi is None:
        sc = out_size / float(max(nw, nh))
        rw = max(1, int(round(nw * sc)))
        rh = max(1, int(round(nh * sc)))
        resized = rgb if (rw == nw and rh == nh) else _bilinear_resize_rgb_exact(rgb, rw, rh)
        roi = np.broadcast_to(bg[None, None, :], (out_size, out_size, 3)).copy().astype(np.float32)
        ox = (out_size - rw) // 2
        oy = (out_size - rh) // 2
        roi[oy : oy + rh, ox : ox + rw, :] = resized

    roi_s = _box_blur_3x3(roi)
    gx_c = (
        -roi_s[:-2, :-2, :] + roi_s[:-2, 2:, :]
        - 2.0 * roi_s[1:-1, :-2, :] + 2.0 * roi_s[1:-1, 2:, :]
        - roi_s[2:, :-2, :] + roi_s[2:, 2:, :]
    )
    gy_c = (
        -roi_s[:-2, :-2, :] - 2.0 * roi_s[:-2, 1:-1, :] - roi_s[:-2, 2:, :]
        + roi_s[2:, :-2, :] + 2.0 * roi_s[2:, 1:-1, :] + roi_s[2:, 2:, :]
    )
    mag2_c = gx_c * gx_c + gy_c * gy_c
    best_c = np.argmax(mag2_c, axis=-1)
    yy, xx = np.indices(best_c.shape)
    gx = gx_c[yy, xx, best_c]
    gy = gy_c[yy, xx, best_c]
    mag = np.sqrt(np.maximum(0.0, mag2_c[yy, xx, best_c]))

    thr_m = max(float(mag.mean()) + 0.55 * float(mag.std()), float(mag.max()) * 0.16)
    gh, gw = mag.shape
    cell_h = gh / float(SHAPE_CELLS)
    cell_w = gw / float(SHAPE_CELLS)
    desc = np.zeros((SHAPE_CELLS, SHAPE_CELLS, SHAPE_BINS), dtype=np.float32)
    for y in range(gh):
        cy = min(SHAPE_CELLS - 1, int(y / cell_h))
        for x in range(gw):
            w_mag = float(mag[y, x]) - thr_m
            if w_mag <= 1e-6:
                continue
            cx = min(SHAPE_CELLS - 1, int(x / cell_w))
            ang = math.atan2(float(gy[y, x]), float(gx[y, x]))
            if ang < 0.0:
                ang += math.pi
            bf = (ang / math.pi) * SHAPE_BINS
            b0 = int(math.floor(bf)) % SHAPE_BINS
            b1 = (b0 + 1) % SHAPE_BINS
            f1 = bf - math.floor(bf)
            desc[cy, cx, b0] += w_mag * (1.0 - f1)
            desc[cy, cx, b1] += w_mag * f1

    return fp16_roundtrip(desc.reshape(-1)), fg_conf


def extract_canonical_hog_128(img: Image.Image) -> Tuple[np.ndarray, float]:
    return extract_canonical_hog_128_from_rgb(np.asarray(img.convert("RGB"), dtype=np.uint8))


def extract_edge_grid_128(img: Image.Image) -> np.ndarray:
    """8x16 pooled Sobel edge-magnitude grid (no orientation bins)."""
    gray = _letterbox_gray(img, 64)
    gx = gray[1:-1, 2:] - gray[1:-1, :-2]
    gy = gray[2:, 1:-1] - gray[:-2, 1:-1]
    mag = np.sqrt(gx * gx + gy * gy)
    pil_m = Image.fromarray(np.clip(mag * 255.0, 0, 255).astype(np.uint8), mode="L").resize((16, 8), Image.BILINEAR)
    return fp16_roundtrip(np.asarray(pil_m, dtype=np.float32).reshape(-1))


def extract_color_hist_64(img: Image.Image) -> np.ndarray:
    """4x4x4 RGB histogram ablation (pure color, no geometry)."""
    arr = np.asarray(img.resize((64, 64), Image.BILINEAR), dtype=np.uint8)
    r = arr[:, :, 0] >> 6
    g = arr[:, :, 1] >> 6
    b = arr[:, :, 2] >> 6
    bins = (r << 4) | (g << 2) | b
    hist = np.bincount(bins.reshape(-1), minlength=64).astype(np.float32)
    return fp16_roundtrip(hist)


def extract_dhash_64(img: Image.Image) -> np.ndarray:
    g = np.asarray(img.convert("L").resize((9, 8), Image.BILINEAR), dtype=np.float32)
    bits = (g[:, 1:] > g[:, :-1]).astype(np.float32).reshape(-1)
    # Map {0,1} -> {-1,+1} so dot/64 equals 1 - 2*hamming_rate
    return l2_normalize(bits * 2.0 - 1.0)


def orb_pair_score(img_a: Image.Image, img_b: Image.Image) -> float:
    if cv2 is None:
        return 0.0
    orb = cv2.ORB_create(nfeatures=250)
    ga = np.asarray(img_a.convert("L"))
    gb = np.asarray(img_b.convert("L"))
    _, da = orb.detectAndCompute(ga, None)
    _, db = orb.detectAndCompute(gb, None)
    if da is None or db is None or len(da) == 0 or len(db) == 0:
        return 0.0
    bf = cv2.BFMatcher(cv2.NORM_HAMMING, crossCheck=True)
    matches = bf.match(da, db)
    good = [m for m in matches if m.distance < 48]
    return float(len(good)) / float(max(1, min(len(da), len(db))))


# ---------------------------------------------------------------------------
# Metrics
# ---------------------------------------------------------------------------


def roc_auc(labels: Sequence[int], scores: Sequence[float]) -> float:
    pos = [s for y, s in zip(labels, scores) if y == 1]
    neg = [s for y, s in zip(labels, scores) if y == 0]
    if not pos or not neg:
        return 0.5
    wins = 0.0
    for p in pos:
        for n in neg:
            if p > n:
                wins += 1.0
            elif p == n:
                wins += 0.5
    return wins / (len(pos) * len(neg))


def evaluate_score_matrix(
    sim_mat: np.ndarray,
    metas: List[SampleMeta],
    pairs: List[PairSpec],
    split: str,
) -> Dict[str, object]:
    sp_pairs = [p for p in pairs if metas[p.left_idx].split == split]
    all_labels = [p.label for p in sp_pairs]
    all_scores = [float(sim_mat[p.left_idx, p.right_idx]) for p in sp_pairs]

    by_group: Dict[str, List[float]] = {}
    for p, sc in zip(sp_pairs, all_scores):
        by_group.setdefault(p.group, []).append(sc)

    gl_pos = by_group.get("glasses_same_frame_diff_tex", [])
    gl_hneg = by_group.get("glasses_diff_frame_same_tex", [])
    gl_eneg = by_group.get("glasses_diff_frame_diff_tex", [])
    obj_pos = by_group.get("object_same_shape_diff_tex", [])
    obj_hneg = by_group.get("object_diff_shape_same_tex", [])
    sc_pos = by_group.get("scene_same_or_burst", [])
    sc_neg = by_group.get("scene_unrelated", []) + by_group.get("screenshot_same_app_diff_content", [])
    burst_pos = by_group.get("burst_near_duplicate", [])
    burst_neg = by_group.get("burst_unrelated", []) + by_group.get("screenshot_same_app_diff_content", [])

    # Retrieval metrics (Precision@3, Recall@3, mAP) for glasses queries within split
    split_idxs = [i for i, m in enumerate(metas) if m.split == split]
    gl_queries = [i for i in split_idxs if metas[i].category == "glasses"]
    p_at_3, r_at_3, aps = [], [], []
    top1_hard_wins = 0
    for q in gl_queries:
        cands = [j for j in split_idxs if j != q]
        cands.sort(key=lambda j: float(sim_mat[q, j]), reverse=True)
        rel = [1 if (metas[j].category == "glasses" and metas[j].entity_key == metas[q].entity_key) else 0 for j in cands]
        total_rel = sum(rel)
        if total_rel == 0:
            continue
        p_at_3.append(sum(rel[:3]) / 3.0)
        r_at_3.append(sum(rel[:3]) / float(total_rel))
        hits = 0
        ap = 0.0
        for rank, r_i in enumerate(rel, start=1):
            if r_i:
                hits += 1
                ap += hits / float(rank)
        aps.append(ap / float(total_rel))
        # Check if best same-frame/diff-tex beats best diff-frame/same-tex for this query
        same_f = [float(sim_mat[q, j]) for j in cands if metas[j].category == "glasses" and metas[j].entity_key == metas[q].entity_key]
        diff_f_same_t = [float(sim_mat[q, j]) for j in cands if metas[j].category == "glasses" and metas[j].entity_key != metas[q].entity_key and metas[j].style_key == metas[q].style_key]
        if same_f and diff_f_same_t and max(same_f) > max(diff_f_same_t):
            top1_hard_wins += 1

    # General retrieval mAP across scenes + bursts + objects + glasses
    gen_queries = [i for i in split_idxs if metas[i].category in ("glasses", "object", "scene", "burst")]
    gen_aps = []
    for q in gen_queries:
        cands = [j for j in split_idxs if j != q]
        cands.sort(key=lambda j: float(sim_mat[q, j]), reverse=True)
        rel = [1 if metas[j].entity_key == metas[q].entity_key else 0 for j in cands]
        total_rel = sum(rel)
        if total_rel == 0:
            continue
        hits = 0
        ap = 0.0
        for rank, r_i in enumerate(rel, start=1):
            if r_i:
                hits += 1
                ap += hits / float(rank)
        gen_aps.append(ap / float(total_rel))

    gl_hard_auc = roc_auc([1] * len(gl_pos) + [0] * len(gl_hneg), gl_pos + gl_hneg)
    gl_margin = (float(np.mean(gl_pos)) - float(np.mean(gl_hneg))) if (gl_pos and gl_hneg) else 0.0
    obj_hard_auc = roc_auc([1] * len(obj_pos) + [0] * len(obj_hneg), obj_pos + obj_hneg)
    obj_margin = (float(np.mean(obj_pos)) - float(np.mean(obj_hneg))) if (obj_pos and obj_hneg) else 0.0
    sc_auc = roc_auc([1] * len(sc_pos) + [0] * len(sc_neg), sc_pos + sc_neg)
    burst_auc = roc_auc([1] * len(burst_pos) + [0] * len(burst_neg), burst_pos + burst_neg)

    # Optimal threshold sweep on general pairs (F1 / no-result rate)
    overall_auc = roc_auc(all_labels, all_scores)
    return {
        "split": split,
        "overall_auc": round(overall_auc, 4),
        "overall_mAP": round(float(np.mean(gen_aps)) if gen_aps else 0.0, 4),
        "glasses_hard_auc": round(gl_hard_auc, 4),
        "glasses_hard_margin": round(gl_margin, 4),
        "glasses_pos_mean": round(float(np.mean(gl_pos)) if gl_pos else 0.0, 4),
        "glasses_hard_neg_mean": round(float(np.mean(gl_hneg)) if gl_hneg else 0.0, 4),
        "glasses_easy_neg_mean": round(float(np.mean(gl_eneg)) if gl_eneg else 0.0, 4),
        "glasses_p_at_3": round(float(np.mean(p_at_3)) if p_at_3 else 0.0, 4),
        "glasses_r_at_3": round(float(np.mean(r_at_3)) if r_at_3 else 0.0, 4),
        "glasses_mAP": round(float(np.mean(aps)) if aps else 0.0, 4),
        "glasses_query_hard_win_rate": round(top1_hard_wins / float(max(1, len(gl_queries))), 4),
        "object_hard_auc": round(obj_hard_auc, 4),
        "object_hard_margin": round(obj_margin, 4),
        "scene_auc": round(sc_auc, 4),
        "burst_auc": round(burst_auc, 4),
        "group_means": {k: round(float(np.mean(v)), 4) for k, v in sorted(by_group.items())},
    }


def hybrid_matrix(
    clip_mat: np.ndarray,
    shape_mat: np.ndarray,
    alpha: float,
    gate: float,
) -> np.ndarray:
    """Gated hybrid score preserving [0, 1] scale and avoiding unrelated shape collisions."""
    c = np.clip(clip_mat, 0.0, 1.0)
    s = np.clip(shape_mat, 0.0, 1.0)
    # Smooth gate ramp over [gate, gate + 0.12] so scores stay continuous without step jumps
    ramp = np.clip((c - gate) / 0.12, 0.0, 1.0)
    eff_w = (1.0 - alpha) * ramp
    return (1.0 - eff_w) * c + eff_w * s


def hybrid_matrix_fg_gated(
    clip_mat: np.ndarray,
    shape_mat: np.ndarray,
    fg_confs: np.ndarray,
    max_w: float = 0.65,
    clip_gate: float = 0.55,
    clip_ramp: float = 0.12,
    fg_floor: float = 0.50,
    fg_ramp: float = 0.25,
) -> np.ndarray:
    """Foreground-aware gated hybrid scorer matching HybridSimilarityScorer.kt."""
    c = np.clip(clip_mat, 0.0, 1.0)
    s = np.clip(shape_mat, 0.0, 1.0)
    pair_fg = np.minimum(fg_confs[:, None], fg_confs[None, :])
    ramp_c = np.clip((c - clip_gate) / clip_ramp, 0.0, 1.0)
    ramp_fg = np.clip((pair_fg - fg_floor) / max(1e-4, fg_ramp), 0.0, 1.0)
    eff_w = np.clip(max_w * ramp_c * ramp_fg, 0.0, 1.0)
    return np.clip((1.0 - eff_w) * c + eff_w * s, 0.0, 1.0)


def fit_whitening(val_vecs: np.ndarray, reg: float = 1e-2) -> Tuple[np.ndarray, np.ndarray]:
    mean = val_vecs.mean(axis=0, keepdims=True)
    xc = val_vecs - mean
    cov = (xc.T @ xc) / max(1, xc.shape[0] - 1)
    eigvals, eigvecs = np.linalg.eigh(cov)
    inv_sqrt = 1.0 / np.sqrt(np.maximum(eigvals, reg))
    w_mat = (eigvecs * inv_sqrt[None, :]) @ eigvecs.T
    return mean, w_mat.astype(np.float32)


def fit_linear_adapter(
    vecs: np.ndarray,
    pairs: List[PairSpec],
    metas: List[SampleMeta],
    out_dim: int = 64,
    steps: int = 300,
    lr: float = 0.08,
) -> np.ndarray:
    """Simple offline contrastive linear projection (512->64) trained strictly on val split."""
    rng = np.random.default_rng(7)
    w = (rng.normal(0.0, 1.0 / math.sqrt(vecs.shape[1]), size=(vecs.shape[1], out_dim))).astype(np.float32)
    val_pairs = [p for p in pairs if metas[p.left_idx].split == "val"]
    pos_idx = np.array([(p.left_idx, p.right_idx) for p in val_pairs if p.label == 1], dtype=np.int64)
    neg_idx = np.array([(p.left_idx, p.right_idx) for p in val_pairs if p.label == 0], dtype=np.int64)
    for _ in range(steps):
        z = vecs @ w
        norms = np.linalg.norm(z, axis=1, keepdims=True) + 1e-8
        zn = z / norms
        # Margin loss pushing pos cosine -> 1, neg cosine -> 0
        grad_z = np.zeros_like(zn)
        if len(pos_idx) > 0:
            pi, pj = pos_idx[:, 0], pos_idx[:, 1]
            diff = (zn[pi] - zn[pj]) * (2.0 / len(pos_idx))
            np.add.at(grad_z, pi, diff)
            np.add.at(grad_z, pj, -diff)
        if len(neg_idx) > 0:
            ni, nj = neg_idx[:, 0], neg_idx[:, 1]
            dots = np.sum(zn[ni] * zn[nj], axis=1, keepdims=True)
            active = (dots > 0.2).astype(np.float32)
            scale = active * (2.0 / len(neg_idx))
            np.add.at(grad_z, ni, scale * zn[nj])
            np.add.at(grad_z, nj, scale * zn[ni])
        grad_w = vecs.T @ grad_z + 1e-3 * w
        w -= lr * grad_w
    return w


def run_benchmark(
    model_path: Path,
    json_out: Optional[Path],
    parity_out: Optional[Path] = None,
) -> Dict[str, object]:
    images, metas, pairs, corpus_hash = build_corpus()
    so = ort.SessionOptions()
    so.intra_op_num_threads = 1
    so.inter_op_num_threads = 1
    so.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
    sess = ort.InferenceSession(str(model_path), sess_options=so, providers=["CPUExecutionProvider"])
    in_name = sess.get_inputs()[0].name

    def run_clip_set(preproc: Callable[[Image.Image], np.ndarray]) -> Tuple[np.ndarray, float]:
        vecs = []
        t0 = time.perf_counter()
        for img in images:
            x = preproc(img)
            out = sess.run(None, {in_name: x})[0][0]
            vecs.append(fp16_roundtrip(out))
        dt_ms = (time.perf_counter() - t0) * 1000.0 / len(images)
        return np.stack(vecs), dt_ms

    # Warm up ORT once
    _ = sess.run(None, {in_name: clip_preprocess_center_crop(images[0])})

    # 1. Baseline: MobileCLIP-S0 136x136 center-crop
    clip_base, clip_ms = run_clip_set(clip_preprocess_center_crop)
    sim_base = clip_base @ clip_base.T

    # 2. Class 1: Calibration / centering / whitening / query expansion
    val_mask = np.array([m.split == "val" for m in metas])
    val_mean = clip_base[val_mask].mean(axis=0, keepdims=True)
    clip_centered = np.stack([l2_normalize(v - val_mean[0]) for v in clip_base])
    sim_centered = clip_centered @ clip_centered.T

    w_mean, w_mat = fit_whitening(clip_base[val_mask])
    clip_white = np.stack([l2_normalize((v - w_mean[0]) @ w_mat) for v in clip_base])
    sim_white = clip_white @ clip_white.T

    # Query expansion (alpha-QE top-3 average within each split)
    clip_qe = clip_base.copy()
    for split in ("val", "test"):
        idxs = [i for i, m in enumerate(metas) if m.split == split]
        sub = clip_base[idxs]
        smat = sub @ sub.T
        for pos_i, global_i in enumerate(idxs):
            order = np.argsort(-smat[pos_i])[:4]  # self + top 3
            weights = np.maximum(smat[pos_i, order], 0.0) ** 3
            clip_qe[global_i] = l2_normalize((weights[:, None] * sub[order]).sum(axis=0))
    sim_qe = clip_qe @ clip_qe.T

    # 3. Class 2: Preprocessing variants
    clip_lb, clip_lb_ms = run_clip_set(clip_preprocess_letterbox)
    sim_lb = clip_lb @ clip_lb.T

    t0 = time.perf_counter()
    vecs_5c = []
    for img in images:
        crops = clip_preprocess_5crop(img)
        embs = [l2_normalize(sess.run(None, {in_name: c})[0][0]) for c in crops]
        vecs_5c.append(fp16_roundtrip(np.mean(embs, axis=0)))
    clip_5c_ms = (time.perf_counter() - t0) * 1000.0 / len(images)
    clip_5c = np.stack(vecs_5c)
    sim_5c = clip_5c @ clip_5c.T

    clip_edge, clip_edge_ms = run_clip_set(clip_preprocess_edge_rgb)
    sim_edge = clip_edge @ clip_edge.T

    # 4. Class 3: Lightweight offline visual descriptors + hybrid reranking
    def extract_set(fn: Callable[[Image.Image], np.ndarray]) -> Tuple[np.ndarray, float]:
        t0 = time.perf_counter()
        vs = [fn(img) for img in images]
        dt = (time.perf_counter() - t0) * 1000.0 / len(images)
        return np.stack(vs), dt

    hog128, hog128_ms = extract_set(extract_hog_128)
    sim_hog128 = hog128 @ hog128.T

    hog_fg, hog_fg_ms = extract_set(extract_hog_fg_128)
    sim_hog_fg = hog_fg @ hog_fg.T

    hog_pyr, hog_pyr_ms = extract_set(extract_hog_pyramid_160)
    sim_hog_pyr = hog_pyr @ hog_pyr.T

    # Winning candidate: canonical foreground-ROI multi-channel 128d HOG (`canonical-hog-v1`)
    t0 = time.perf_counter()
    canon_vecs, canon_fgs = [], []
    for img in images:
        cv_vec, cv_fg = extract_canonical_hog_128(img)
        canon_vecs.append(cv_vec)
        canon_fgs.append(cv_fg)
    canon_ms = (time.perf_counter() - t0) * 1000.0 / len(images)
    canon_mat = np.stack(canon_vecs)
    canon_fg_arr = np.array(canon_fgs, dtype=np.float32)
    sim_canon_only = canon_mat @ canon_mat.T
    sim_hyb_canon_ungated = hybrid_matrix(sim_base, sim_canon_only, alpha=0.35, gate=0.55)
    sim_hyb_canon_fg = hybrid_matrix_fg_gated(
        sim_base, sim_canon_only, canon_fg_arr,
        max_w=0.65, clip_gate=0.55, clip_ramp=0.12, fg_floor=0.50,
    )

    edge_grid, edge_grid_ms = extract_set(extract_edge_grid_128)
    sim_edge_grid = edge_grid @ edge_grid.T

    color_hist, color_ms = extract_set(extract_color_hist_64)
    sim_color = color_hist @ color_hist.T

    dhash, dhash_ms = extract_set(extract_dhash_64)
    sim_dhash = dhash @ dhash.T

    # Tune (alpha, gate) strictly on validation split for each HOG hybrid
    def tune_hybrid(shape_sim: np.ndarray) -> Tuple[float, float, np.ndarray]:
        best_score = -1e9
        best_cfg = (0.75, 0.55)
        for alpha in (0.50, 0.55, 0.60, 0.65, 0.70, 0.75, 0.80, 0.85):
            for gate in (0.45, 0.55, 0.60, 0.65, 0.70):
                hm = hybrid_matrix(sim_base, shape_sim, alpha=alpha, gate=gate)
                m = evaluate_score_matrix(hm, metas, pairs, "val")
                # Multi-objective on val: glasses hard AUC + glasses mAP + general scene preservation
                obj = 0.45 * m["glasses_hard_auc"] + 0.35 * m["glasses_mAP"] + 0.20 * m["scene_auc"]
                if obj > best_score:
                    best_score = obj
                    best_cfg = (alpha, gate)
        return best_cfg[0], best_cfg[1], hybrid_matrix(sim_base, shape_sim, *best_cfg)

    a_hog128, g_hog128, sim_hyb_hog128 = tune_hybrid(sim_hog128)
    a_hog_fg, g_hog_fg, sim_hyb_hog_fg = tune_hybrid(sim_hog_fg)
    a_hog_pyr, g_hog_pyr, sim_hyb_hog_pyr = tune_hybrid(sim_hog_pyr)
    a_edge, g_edge, sim_hyb_edge = tune_hybrid(sim_edge_grid)
    a_color, g_color, sim_hyb_color = tune_hybrid(sim_color)

    # ORB pair ablation on held-out glasses pairs only (measure query latency)
    orb_info: Dict[str, object] = {"available": cv2 is not None}
    if cv2 is not None:
        gl_test_pairs = [
            p for p in pairs
            if metas[p.left_idx].split == "test" and p.group in ("glasses_same_frame_diff_tex", "glasses_diff_frame_same_tex")
        ][:120]
        t0 = time.perf_counter()
        orb_scores = [orb_pair_score(images[p.left_idx], images[p.right_idx]) for p in gl_test_pairs]
        orb_pair_ms = (time.perf_counter() - t0) * 1000.0 / max(1, len(gl_test_pairs))
        orb_labels = [p.label for p in gl_test_pairs]
        orb_info = {
            "available": True,
            "glasses_hard_auc_subset": round(roc_auc(orb_labels, orb_scores), 4),
            "ms_per_pair": round(orb_pair_ms, 3),
        }

    # 5. Class 4: Offline-trained 512->64 linear projection adapter (trained on val only)
    adapter_w = fit_linear_adapter(clip_base, pairs, metas, out_dim=64)
    t0 = time.perf_counter()
    ad_vecs = np.stack([fp16_roundtrip(v @ adapter_w) for v in clip_base])
    ad_ms = (time.perf_counter() - t0) * 1000.0 / len(images)
    sim_adapter = ad_vecs @ ad_vecs.T

    candidates = [
        ("baseline_clip_136_center", "baseline", sim_base, clip_ms, 1024, "MobileCLIP-S0 136x136 center-crop INT8"),
        ("c1_centering", "calibration", sim_centered, clip_ms + 0.01, 1024, "Val mean-centering on CLIP"),
        ("c1_pca_whitening", "calibration", sim_white, clip_ms + 0.15, 1024, "PCA/ZCA whitening fit on val"),
        ("c1_query_expansion", "calibration", sim_qe, clip_ms + 0.05, 1024, "Alpha-QE top-3 average"),
        ("c2_clip_letterbox", "preprocessing", sim_lb, clip_lb_ms, 1024, "Aspect-preserving 136x136 letterbox to CLIP"),
        ("c2_clip_5crop", "preprocessing", sim_5c, clip_5c_ms, 1024, "5-crop CLIP averaging (~5x slower)"),
        ("c2_clip_edge_rgb", "preprocessing", sim_edge, clip_edge_ms, 1024, "Sobel edge magnitude replicated to RGB for CLIP"),
        ("c3_color_hist_ablation", "descriptor", sim_hyb_color, clip_ms + color_ms, 1024 + 128, f"CLIP + 64d color hist (alpha={a_color}, gate={g_color})"),
        ("c3_dhash_only", "descriptor", sim_dhash, dhash_ms, 8, "64-bit perceptual dHash only"),
        ("c3_clip_plus_edge_grid", "descriptor", sim_hyb_edge, clip_ms + edge_grid_ms, 1024 + 256, f"CLIP + 128d edge grid (alpha={a_edge}, gate={g_edge})"),
        ("c3_clip_plus_hog128", "descriptor", sim_hyb_hog128, clip_ms + hog128_ms, 1024 + 256, f"CLIP + 128d 4x4x8 HOG sidecar (alpha={a_hog128}, gate={g_hog128})"),
        ("c3_clip_plus_hog_fg128", "descriptor", sim_hyb_hog_fg, clip_ms + hog_fg_ms, 1024 + 256, f"CLIP + 128d gradient-crop HOG (alpha={a_hog_fg}, gate={g_hog_fg})"),
        ("c3_clip_plus_hog_pyr160", "descriptor", sim_hyb_hog_pyr, clip_ms + hog_pyr_ms, 1024 + 320, f"CLIP + 160d pyramid HOG sidecar (alpha={a_hog_pyr}, gate={g_hog_pyr})"),
        ("c3_canonical_hog_only", "descriptor", sim_canon_only, canon_ms, 256, "Pure 128d canonical-hog-v1 shape descriptor only"),
        ("c3_clip_plus_canonical_ungated", "descriptor", sim_hyb_canon_ungated, clip_ms + canon_ms, 1024 + 256, "CLIP + canonical-hog-v1 WITHOUT foreground gate (ablation)"),
        ("c3_clip_plus_canonical_fg_gated", "descriptor", sim_hyb_canon_fg, clip_ms + canon_ms, 1024 + 256, "SELECTED: CLIP + canonical-hog-v1 with fg-confidence gate (max_w=0.65, gate=0.55, fg>=0.50)"),
        ("c4_linear_adapter_64d", "model_adapter", sim_adapter, clip_ms + ad_ms, 1024 + 128, "Val-trained 512->64 contrastive linear adapter"),
    ]

    results = []
    for name, cls, smat, ms_per_photo, bytes_per_photo, note in candidates:
        results.append({
            "name": name,
            "solution_class": cls,
            "note": note,
            "host_ms_per_photo": round(ms_per_photo, 3),
            "bytes_per_photo": bytes_per_photo,
            "val": evaluate_score_matrix(smat, metas, pairs, "val"),
            "test": evaluate_score_matrix(smat, metas, pairs, "test"),
        })

    # Synthetic 28k query-latency benchmark (Python proxy comparing full scan vs bounded top-K + K sidecar rerank)
    rng_q = np.random.default_rng(999)
    n_lib = 28_000
    lib_clip = rng_q.standard_normal((n_lib, 512)).astype(np.float32)
    lib_clip /= np.linalg.norm(lib_clip, axis=1, keepdims=True)
    lib_shape = rng_q.standard_normal((n_lib, 128)).astype(np.float32)
    lib_shape /= np.linalg.norm(lib_shape, axis=1, keepdims=True)
    q_clip = lib_clip[0]
    q_shape = lib_shape[0]
    base_lat, hyb_lat = [], []
    for _ in range(30):
        t0 = time.perf_counter()
        s = lib_clip @ q_clip
        _ = np.argpartition(-s, 200)[:200]
        base_lat.append((time.perf_counter() - t0) * 1000.0)
        t0 = time.perf_counter()
        s = lib_clip @ q_clip
        top_k = np.argpartition(-s, 256)[:256]
        sh_s = lib_shape[top_k] @ q_shape
        _ = 0.70 * s[top_k] + 0.30 * sh_s
        hyb_lat.append((time.perf_counter() - t0) * 1000.0)

    # Foreground-confidence calibration diagnostics by category
    fg_by_cat: Dict[str, List[float]] = {}
    for m, fg in zip(metas, canon_fgs):
        fg_by_cat.setdefault(m.category, []).append(float(fg))
    fg_stats = {
        cat: {
            "count": len(vals),
            "min": round(min(vals), 4),
            "mean": round(float(np.mean(vals)), 4),
            "max": round(max(vals), 4),
        }
        for cat, vals in sorted(fg_by_cat.items())
    }

    # Optional cross-language parity fixture export for JVM unit test
    if parity_out is not None:
        pick_ids = [
            "test_gl_round_tortoiseshell",
            "test_gl_round_silver_wire",
            "test_gl_rectangular_tortoiseshell",
            "test_obj_mug_tortoiseshell",
            "test_sc_10_v0",
            "test_ss_bank_white_0",
        ]
        id_to_idx = {m.sample_id: idx for idx, m in enumerate(metas)}
        samples_payload = []
        for sid in pick_ids:
            idx = id_to_idx[sid]
            arr = np.asarray(images[idx].convert("RGB"), dtype=np.uint8)
            # Downsample to exact work_size first so fixture JSON stays compact while exercising identical path
            h0, w0, _ = arr.shape
            sc0 = 80.0 / float(max(w0, h0))
            nw0, nh0 = max(8, int(round(w0 * sc0))), max(8, int(round(h0 * sc0)))
            rgb_small = np.clip(
                np.round(_bilinear_resize_rgb_exact(arr.astype(np.float32) / 255.0, nw0, nh0) * 255.0),
                0, 255,
            ).astype(np.uint8)
            vec_s, fg_s = extract_canonical_hog_128_from_rgb(rgb_small)
            samples_payload.append({
                "sample_id": sid,
                "width": nw0,
                "height": nh0,
                "rgb_hex": rgb_small.tobytes().hex(),
                "foreground_confidence": round(float(fg_s), 6),
                "vector": [round(float(x), 6) for x in vec_s.tolist()],
            })
        parity_out.parent.mkdir(parents=True, exist_ok=True)
        parity_out.write_text(json.dumps({"feature_version": "canonical-hog-v1", "samples": samples_payload}, indent=2), encoding="utf-8")

    report = {
        "benchmark_version": BENCHMARK_VERSION,
        "corpus_hash": corpus_hash,
        "environment": {
            "platform": platform.system(),
            "machine": platform.machine(),
            "python": platform.python_version(),
            "onnxruntime": ort.__version__,
            "note": "Host CPU proxy benchmark (not equivalent to reference ARM64 Android 13 phone)",
        },
        "corpus_counts": {
            "total_images": len(images),
            "val_images": sum(1 for m in metas if m.split == "val"),
            "test_images": sum(1 for m in metas if m.split == "test"),
            "val_pairs": sum(1 for p in pairs if metas[p.left_idx].split == "val"),
            "test_pairs": sum(1 for p in pairs if metas[p.left_idx].split == "test"),
        },
        "foreground_confidence_by_category": fg_stats,
        "orb_ablation": orb_info,
        "synthetic_28k_query_proxy_ms": {
            "clip_only_p50": round(float(np.percentile(base_lat, 50)), 3),
            "clip_only_p95": round(float(np.percentile(base_lat, 95)), 3),
            "clip_plus_topk_shape_p50": round(float(np.percentile(hyb_lat, 50)), 3),
            "clip_plus_topk_shape_p95": round(float(np.percentile(hyb_lat, 95)), 3),
        },
        "candidates": results,
    }
    if json_out is not None:
        json_out.parent.mkdir(parents=True, exist_ok=True)
        json_out.write_text(json.dumps(report, indent=2), encoding="utf-8")
    return report


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--model", type=Path, default=Path("app/src/main/assets/models/vision_model.onnx"))
    ap.add_argument("--json-out", type=Path, default=None)
    ap.add_argument("--export-parity-json", type=Path, default=None)
    args = ap.parse_args()
    rep = run_benchmark(args.model, args.json_out, args.export_parity_json)
    print(f"Benchmark {rep['benchmark_version']} | hash={rep['corpus_hash']} | counts={rep['corpus_counts']}")
    print()
    hdr = f"{'Candidate':28s} {'ms/img':>7s} {'B/img':>6s} | {'Val glAUC':>9s} {'Test glAUC':>10s} {'Test glMgn':>10s} {'Test glMAP':>10s} {'Test Win%':>9s} {'Test ScAUC':>10s}"
    print(hdr)
    print("-" * len(hdr))
    for c in rep["candidates"]:
        v = c["val"]
        t = c["test"]
        print(
            f"{c['name']:28s} {c['host_ms_per_photo']:7.2f} {c['bytes_per_photo']:6d} | "
            f"{v['glasses_hard_auc']:9.4f} {t['glasses_hard_auc']:10.4f} {t['glasses_hard_margin']:+10.4f} "
            f"{t['glasses_mAP']:10.4f} {t['glasses_query_hard_win_rate']*100:8.1f}% {t['scene_auc']:10.4f}"
        )
    print()
    print("ORB ablation:", rep["orb_ablation"])
    print("28k query proxy (ms):", rep["synthetic_28k_query_proxy_ms"])


if __name__ == "__main__":
    main()
