# -*- coding: utf-8 -*-
"""把 Bedrock 1.12 geo 模型粗略光栅化成 PNG 预览（只看外观，不追求精确）。

用法: python _preview_geo.py <geo.json> <texture.png> <out.png> [views]
"""
import json, io, math, sys
import numpy as np
from PIL import Image

GEO = sys.argv[1] if len(sys.argv) > 1 else r'E:\pifu\临时\_wukong\assets\guerreros_elementales\geo\armadura_del_rey_mono.geo.json'
TEX = sys.argv[2] if len(sys.argv) > 2 else r'E:\pifu\临时\_wukong\assets\guerreros_elementales\textures\entities\armadura_de_rey_mono.png'
OUT = sys.argv[3] if len(sys.argv) > 3 else r'E:\pifu\临时\_wukong\preview\render.png'
VIEWS = sys.argv[4].split(',') if len(sys.argv) > 4 else ['0', '90', '180', '270', '35']

doc = json.load(io.open(GEO, encoding='utf-8'))
geo = doc['minecraft:geometry'][0]
desc = geo.get('description', {})
TW = float(desc.get('texture_width', 64))
TH = float(desc.get('texture_height', 64))
tex = Image.open(TEX).convert('RGBA')
TEXW, TEXH = tex.size
TEXA = np.array(tex)
SU, SV = TEXW / TW, TEXH / TH


def rotmat(rx, ry, rz):
    # Bedrock 用 ZYX？这里按 X→Y→Z 顺序（Blockbench 显示顺序），预览足够
    a, b, c = (math.radians(rx), math.radians(ry), math.radians(rz))
    Rx = np.array([[1, 0, 0], [0, math.cos(a), -math.sin(a)], [0, math.sin(a), math.cos(a)]])
    Ry = np.array([[math.cos(b), 0, math.sin(b)], [0, 1, 0], [-math.sin(b), 0, math.cos(b)]])
    Rz = np.array([[math.cos(c), -math.sin(c), 0], [math.sin(c), math.cos(c), 0], [0, 0, 1]])
    return Rz @ Ry @ Rx


def face_quads(o, s, infl):
    x1, y1, z1 = o[0] - infl, o[1] - infl, o[2] - infl
    x2, y2, z2 = o[0] + s[0] + infl, o[1] + s[1] + infl, o[2] + s[2] + infl
    # 每个面：四条边角点（顺序 = 从外面看 左上→右上→右下→左下），配合 uv 左上/右下
    return {
        'north': [(x2, y2, z1), (x1, y2, z1), (x1, y1, z1), (x2, y1, z1)],
        'south': [(x1, y2, z2), (x2, y2, z2), (x2, y1, z2), (x1, y1, z2)],
        'east':  [(x2, y2, z2), (x2, y2, z1), (x2, y1, z1), (x2, y1, z2)],
        'west':  [(x1, y2, z1), (x1, y2, z2), (x1, y1, z2), (x1, y1, z1)],
        'up':    [(x1, y2, z1), (x2, y2, z1), (x2, y2, z2), (x1, y2, z2)],
        'down':  [(x1, y1, z2), (x2, y1, z2), (x2, y1, z1), (x1, y1, z1)],
    }


NORMALS = {'north': (0, 0, -1), 'south': (0, 0, 1), 'east': (1, 0, 0),
           'west': (-1, 0, 0), 'up': (0, 1, 0), 'down': (0, -1, 0)}


def collect():
    out = []
    for bone in geo.get('bones', []):
        for cube in bone.get('cubes', []):
            infl = float(cube.get('inflate', 0) or 0)
            quads = face_quads(cube['origin'], cube['size'], infl)
            uvd = cube['uv']
            if not isinstance(uvd, dict):
                continue  # 只处理逐面 uv 的模型
            r = rotmat(*cube.get('rotation', [0, 0, 0])) if cube.get('rotation') else None
            piv = np.array(cube.get('pivot', [0, 0, 0]), dtype=float)
            for name, corners in quads.items():
                if name not in uvd:
                    continue
                info = uvd[name]
                u, v = info['uv']
                su, sv = info['uv_size']
                uv = [(u, v), (u + su, v), (u + su, v + sv), (u, v + sv)]
                pts = np.array(corners, dtype=float)
                if r is not None:
                    pts = (pts - piv) @ r.T + piv
                out.append((name, pts, uv))
    return out


FACES = collect()


ALLPTS = np.concatenate([p for _, p, _ in FACES], axis=0) if FACES else np.zeros((1, 3))
LO, HI = ALLPTS.min(axis=0), ALLPTS.max(axis=0)
CENTER = (LO + HI) / 2.0
SPAN = max(HI[0] - LO[0], HI[1] - LO[1], HI[2] - LO[2], 1e-3)


def render(yaw_deg, size=760, px_per_unit=None, center=CENTER):
    if px_per_unit is None:
        px_per_unit = size * 0.92 / SPAN
    yaw = math.radians(yaw_deg)
    Ry = np.array([[math.cos(yaw), 0, math.sin(yaw)], [0, 1, 0], [-math.sin(yaw), 0, math.cos(yaw)]])
    img = np.zeros((size, size, 3), dtype=np.uint8)
    img[:, :] = (32, 34, 40)
    zbuf = np.full((size, size), np.inf, dtype=np.float32)
    cx, cy, cz = center
    for name, pts, uv in FACES:
        n = np.array(NORMALS[name], dtype=float)
        nr = n @ Ry.T
        if nr[2] > -0.02:      # 背面剔除：相机在 -z 方向
            continue
        pr = (pts - np.array([cx, cy, cz])) @ Ry.T
        sx = size / 2.0 + pr[:, 0] * px_per_unit
        sy = size / 2.0 - pr[:, 1] * px_per_unit
        sz = pr[:, 2]
        tri = [(0, 1, 2), (0, 2, 3)]
        for a, b, c in tri:
            X = np.array([sx[a], sx[b], sx[c]])
            Y = np.array([sy[a], sy[b], sy[c]])
            Z = np.array([sz[a], sz[b], sz[c]])
            U = np.array([uv[a][0], uv[b][0], uv[c][0]]) * SU
            V = np.array([uv[a][1], uv[b][1], uv[c][1]]) * SV
            minx = max(int(np.floor(X.min())), 0)
            maxx = min(int(np.ceil(X.max())) + 1, size)
            miny = max(int(np.floor(Y.min())), 0)
            maxy = min(int(np.ceil(Y.max())) + 1, size)
            if minx >= maxx or miny >= maxy:
                continue
            det = (Y[1] - Y[2]) * (X[0] - X[2]) + (X[2] - X[1]) * (Y[0] - Y[2])
            if abs(det) < 1e-9:
                continue
            ys, xs = np.mgrid[miny:maxy, minx:maxx]
            px = xs + 0.5
            py = ys + 0.5
            w0 = ((Y[1] - Y[2]) * (px - X[2]) + (X[2] - X[1]) * (py - Y[2])) / det
            w1 = ((Y[2] - Y[0]) * (px - X[2]) + (X[0] - X[2]) * (py - Y[2])) / det
            w2 = 1.0 - w0 - w1
            eps = -1e-6
            mask = (w0 >= eps) & (w1 >= eps) & (w2 >= eps)
            if not mask.any():
                continue
            depth = w0 * Z[0] + w1 * Z[1] + w2 * Z[2]
            sub_z = zbuf[miny:maxy, minx:maxx]
            better = mask & (depth < sub_z)
            if not better.any():
                continue
            uu = np.clip((w0 * U[0] + w1 * U[1] + w2 * U[2]).astype(int), 0, TEXW - 1)
            vv = np.clip((w0 * V[0] + w1 * V[1] + w2 * V[2]).astype(int), 0, TEXH - 1)
            col = TEXA[vv, uu]
            alpha = col[..., 3] > 16
            put = better & alpha
            if not put.any():
                continue
            sub_img = img[miny:maxy, minx:maxx]
            sub_img[put] = col[..., :3][put]
            sub_z[put] = depth[put]
    return Image.fromarray(img, 'RGB')


tiles = [render(float(v)) for v in VIEWS]
W = sum(t.width for t in tiles)
H = max(t.height for t in tiles)
canvas = Image.new('RGB', (W, H), (32, 34, 40))
x = 0
for t in tiles:
    canvas.paste(t, (x, 0))
    x += t.width
canvas.save(OUT)
print(OUT, canvas.size, 'faces:', len(FACES))
