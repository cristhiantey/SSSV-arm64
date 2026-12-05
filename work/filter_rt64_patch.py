#!/usr/bin/env python3
"""Filter the donor's rt64.patch down to the generic Android/Mali hunks for SSSV.

Reads the donor patch, keeps only the wanted files/hunks, writes a filtered patch.
Hunks are dropped when any added line contains one of the SKIP markers.
"""
import re, sys

SRC = "/home/hatch/workspace/conker-recompilador-apk/work/repos/CBFD-Recompiled-Android-Evolved/recomp/rt64.patch"
DST = "/tmp/rt64_sssv_mali.patch"

# file -> mode: 'all' (whole file diff) or 'filter' (drop hunks with SKIP markers)
WANTED = {
    "CMakeLists.txt": "nd_only",
    "src/render/rt64_framebuffer_renderer.cpp": "filter",
    "src/render/rt64_framebuffer_renderer.h": "all",
    "src/render/rt64_native_target.cpp": "all",
    "src/render/rt64_native_target.h": "all",
    "src/render/rt64_raster_shader.cpp": "all",
    "src/render/rt64_raster_shader.h": "all",
    "src/render/rt64_raster_shader_cache.cpp": "all",
    "src/render/rt64_raster_shader_cache.h": "all",
    "src/render/rt64_shader_library.cpp": "filter",
    "src/render/rt64_shader_library.h": "all",
    "src/hle/rt64_application.cpp": "all",
    "src/shaders/RasterPS.hlsl": "all",
}

# Markers that make a hunk Conker-specific / debug-only -> drop the hunk.
SKIP_MARKERS = ["FbLog", "CoversWidth", "wideRectScissor", "G_EX_ASPECT_ZOOM",
                "stretchAspect", "RT_ENABLED"]

with open(SRC, encoding="utf-8", errors="replace") as f:
    text = f.read()

# Split into per-file diffs.
parts = re.split(r"(?m)^(?=diff --git )", text)
out = []
kept_files, dropped_hunks = [], []
for part in parts:
    if not part.startswith("diff --git "):
        continue
    m = re.match(r"diff --git a/(\S+) b/(\S+)\n", part)
    if not m:
        continue
    path = m.group(1)
    if path not in WANTED:
        continue
    mode = WANTED[path]
    if mode == "all":
        out.append(part)
        kept_files.append(path)
        continue
    # Split into hunks, keeping the header (diff/index/---/+++ lines).
    header_end = part.index("@@")
    header, body = part[:header_end], part[header_end:]
    hunks = re.split(r"(?m)^(?=@@ )", body)
    kept = []
    for hunk in hunks:
        if not hunk.startswith("@@"):
            continue
        added = [ln for ln in hunk.splitlines() if ln.startswith("+") and not ln.startswith("+++")]
        if mode == "nd_only":
            if not any(("RasterPSDynamicND" in ln) or ("SpecConstantND" in ln) for ln in added):
                dropped_hunks.append((path, hunk.splitlines()[0][:60]))
                continue
        elif mode == "filter":
            if any(any(mk in ln for mk in SKIP_MARKERS) for ln in added):
                dropped_hunks.append((path, hunk.splitlines()[0][:60]))
                continue
        kept.append(hunk)
    if kept:
        out.append(header + "".join(kept))
        kept_files.append(path)

with open(DST, "w", encoding="utf-8") as f:
    f.write("".join(out))

print("KEPT FILES:", len(kept_files))
for p in kept_files:
    print("  ", p)
print("DROPPED HUNKS:", len(dropped_hunks))
for p, h in dropped_hunks:
    print("  ", p, "|", h)
print("WROTE", DST)
