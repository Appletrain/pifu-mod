"""Render a Minecraft Java item model orthographically, for eyeballing a submission.

Rotation: single axis {angle,axis,origin} or Euler {x,y,z,origin}. Per-face uv in 0..16 texture space.
Usage: python _preview_java.py model.json out.png "0=img0.png,1=img1.png" [yaw list]
"""
import json
import math
import os
import sys

import numpy as np
from PIL import Image

FACES = {
    "north": ((0, 1, 2, 3), (0, 0, -1)),
    "south": ((4, 5, 6, 7), (0, 0, 1)),
    "west": ((0, 4, 7, 3), (-1, 0, 0)),
    "east": ((1, 5, 6, 2), (1, 0, 0)),
    "up": ((3, 7, 6, 2), (0, 1, 0)),
    "down": ((0, 4, 5, 1), (0, -1, 0)),
}
# per-face (u at min corner, u at max corner, v at top, v at bottom) expressed as corner uv list
UV_ORDER = {
    "north": [(0, 1), (1, 1), (1, 0), (0, 0)],
    "south": [(1, 1), (0, 1), (0, 0), (1, 0)],
    "west": [(0, 1), (1, 1), (1, 0), (0, 0)],
    "east": [(1, 1), (0, 1), (0, 0), (1, 0)],
    "up": [(0, 0), (0, 1), (1, 1), (1, 0)],
    "down": [(0, 1), (0, 0), (1, 0), (1, 1)],
}


def rot_matrix(rotation):
    if not rotation:
        return np.eye(3)
    if "axis" in rotation:
        ang = math.radians(float(rotation.get("angle") or 0.0))
        c, s = math.cos(ang), math.sin(ang)
        axis = rotation["axis"]
        if axis == "x":
            return np.array([[1, 0, 0], [0, c, -s], [0, s, c]])
        if axis == "y":
            return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])
        return np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]])
    rx = math.radians(float(rotation.get("x") or 0.0))
    ry = math.radians(float(rotation.get("y") or 0.0))
    rz = math.radians(float(rotation.get("z") or 0.0))
    cx, sx = math.cos(rx), math.sin(rx)
    cy, sy = math.cos(ry), math.sin(ry)
    cz, sz = math.cos(rz), math.sin(rz)
    mx = np.array([[1, 0, 0], [0, cx, -sx], [0, sx, cx]])
    my = np.array([[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]])
    mz = np.array([[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]])
    return mz @ my @ mx


def load_model(path, texmap):
    data = json.load(open(path, encoding="utf-8"))
    allpts, quads = [], []
    for el in data.get("elements", []):
        fr = np.array(el["from"], dtype=float)
        to = np.array(el["to"], dtype=float)
        lo, hi = np.minimum(fr, to), np.maximum(fr, to)
        pts = np.array([
            [lo[0], lo[1], lo[2]], [hi[0], lo[1], lo[2]], [hi[0], hi[1], lo[2]], [lo[0], hi[1], lo[2]],
            [lo[0], lo[1], hi[2]], [hi[0], lo[1], hi[2]], [hi[0], hi[1], hi[2]], [lo[0], hi[1], hi[2]],
        ])
        rot = el.get("rotation")
        if rot:
            origin = np.array(rot.get("origin") or [8, 8, 8], dtype=float)
            m = rot_matrix(rot)
            pts = (pts - origin) @ m.T + origin
        allpts.append(pts)
        for fname, (idx, nrm) in FACES.items():
            face = el.get("faces", {}).get(fname)
            if not face:
                continue
            n = np.array(nrm, dtype=float)
            nr = (m @ n) if rot else n
            if nr[1] > 0.5:
                shade = 1.0
            elif nr[1] < -0.5:
                shade = 0.55
            elif abs(nr[2]) > abs(nr[0]):
                shade = 0.8
            else:
                shade = 0.68
            quads.append(([pts[i] for i in idx], face.get("uv"), texmap.get(face.get("texture")), shade))
    pts = np.concatenate(allpts, axis=0)
    return quads, pts.min(axis=0), pts.max(axis=0)


def render(quads, lo, hi, yaw, size=700, margin=0.9):
    center = (lo + hi) / 2.0
    span = max(float((hi - lo).max()), 1e-3)
    ppu = size * margin / span
    ang = math.radians(yaw)
    ca, sa = math.cos(ang), math.sin(ang)
    ry = np.array([[ca, 0, -sa], [0, 1, 0], [sa, 0, ca]])
    px = np.full((size, size, 3), (32, 34, 40), dtype=np.float32)
    zbuf = np.full((size, size), -1e9, dtype=np.float32)

    for quad, uv, tex, shade in quads:
        pr = (np.array(quad, dtype=float) - center) @ ry.T
        if np.cross(pr[1] - pr[0], pr[2] - pr[0])[2] > 0:
            continue
        sx = size / 2.0 + pr[:, 0] * ppu
        sy = size / 2.0 - pr[:, 1] * ppu
        sz = pr[:, 2]
        tris = [(0, 1, 2, 0, 1, 2), (0, 2, 3, 0, 2, 3)]
        for a, b, c, ia, ib, ic in tris:
            x0, y0, z0 = sx[a], sy[a], sz[a]
            x1, y1, z1 = sx[b], sy[b], sz[b]
            x2, y2, z2 = sx[c], sy[c], sz[c]
            minx = max(0, int(math.floor(min(x0, x1, x2))))
            maxx = min(size - 1, int(math.ceil(max(x0, x1, x2))))
            miny = max(0, int(math.floor(min(y0, y1, y2))))
            maxy = min(size - 1, int(math.ceil(max(y0, y1, y2))))
            if minx > maxx or miny > maxy:
                continue
            xs = np.arange(minx, maxx + 1)[None, :]
            ys = np.arange(miny, maxy + 1)[:, None]
            denom = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2)
            if abs(denom) < 1e-9:
                continue
            w0 = ((y1 - y2) * (xs - x2) + (x2 - x1) * (ys - y2)) / denom
            w1 = ((y2 - y0) * (xs - x2) + (x0 - x2) * (ys - y2)) / denom
            w2 = 1.0 - w0 - w1
            inside = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
            if not inside.any():
                continue
            z = w0 * z0 + w1 * z1 + w2 * z2
            sub = zbuf[miny:maxy + 1, minx:maxx + 1]
            mask = inside & (z > sub)
            if not mask.any():
                continue
            if tex is None or not uv:
                col = np.array([220, 60, 220], dtype=np.float32)
                block = np.empty((maxy - miny + 1, maxx - minx + 1, 3), dtype=np.float32)
                block[:] = col
            else:
                th, tw = tex.shape[0], tex.shape[1]
                u0, v0, u1, v1 = [float(v) for v in uv]
                uvs = [(u0, v1), (u1, v1), (u1, v0), (u0, v0)]
                order = UV_ORDER  # corner uv in quad order, independent of triangle split
                cu = np.array([uvs[0][0], uvs[1][0], uvs[2][0], uvs[3][0]], dtype=np.float32)
                cv = np.array([uvs[0][1], uvs[1][1], uvs[2][1], uvs[3][1]], dtype=np.float32)
                tu = np.array([cu[ia], cu[ib], cu[ic]], dtype=np.float32) / 16.0 * tw
                tv = np.array([cv[ia], cv[ib], cv[ic]], dtype=np.float32) / 16.0 * th
                uu = w0 * tu[0] + w1 * tu[1] + w2 * tu[2]
                vv = w0 * tv[0] + w1 * tv[1] + w2 * tv[2]
                xi = np.clip(uu.astype(int), 0, tw - 1)
                yi = np.clip(vv.astype(int), 0, th - 1)
                block = tex[yi, xi, :3]
            region = px[miny:maxy + 1, minx:maxx + 1, :]
            region[mask] = np.clip(block[mask] * shade, 0, 255)
            sub[mask] = z[mask]
    return Image.fromarray(px.astype(np.uint8), "RGB")


def main():
    model, out = sys.argv[1], sys.argv[2]
    texspec = sys.argv[3] if len(sys.argv) > 3 else ""
    yaws = [float(v) for v in (sys.argv[4].split(",") if len(sys.argv) > 4 else ["0", "90", "180", "35"])]
    base = os.path.dirname(os.path.abspath(model))
    texmap = {}
    for part in texspec.split(","):
        if not part.strip():
            continue
        key, _, path = part.partition("=")
        p = path if os.path.isabs(path) else os.path.join(base, path)
        texmap["#" + key.strip()] = np.array(Image.open(p).convert("RGBA"), dtype=np.float32)
    quads, lo, hi = load_model(model, texmap)
    imgs = [render(quads, lo, hi, y) for y in yaws]
    w, h = imgs[0].size
    sheet = Image.new("RGB", (w * len(imgs), h), (16, 16, 18))
    for i, im in enumerate(imgs):
        sheet.paste(im, (i * w, 0))
    sheet.save(out)
    print(out, sheet.size, "quads:", len(quads))


if __name__ == "__main__":
    main()
