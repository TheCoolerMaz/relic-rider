"""Turns body_sdf's distance field into a dense watertight mesh with OpenVDB (Blender's Python has it).

Only blocks near the surface are evaluated: each 32^3 block first checks the distance at its centre
and is skipped when the surface can't reach it; OpenVDB's signed flood fill fills the skipped inside.
"""
import math
import time
import numpy as np
import openvdb as vdb

import body_sdf as B

BLOCK = 32


def polygonize(prims, h, log=print):
    t0 = time.time()
    band = 3.0 * h
    lo, hi = B.bounds(prims)
    half_x = int(math.ceil(max(-lo[0], hi[0]) / h)) + 4
    i_rng = (-half_x, half_x + 1)                       # x = i h: symmetric about x = 0
    j_rng = (int(math.floor(lo[1] / h)) - 4, int(math.ceil(hi[1] / h)) + 5)
    k_rng = (int(math.floor(lo[2] / h)) - 4, int(math.ceil(hi[2] / h)) + 5)
    grid = vdb.FloatGrid(band)
    r_block = 0.5 * math.sqrt(3) * BLOCK * h
    n_eval = n_blocks = 0
    ar = np.arange(BLOCK)
    for i0 in range(i_rng[0], i_rng[1], BLOCK):
        for j0 in range(j_rng[0], j_rng[1], BLOCK):
            for k0 in range(k_rng[0], k_rng[1], BLOCK):
                blo = np.array([i0, j0, k0], float) * h
                bhi = blo + (BLOCK - 1) * h
                ps = B.culled(prims, blo, bhi, band + 2 * r_block)
                if not any(p.op == "add" for p in ps):
                    continue
                c = ((blo + bhi) / 2)[None, :]
                dc = B.evaluate(c, ps)[0]
                if abs(dc) > 1.6 * r_block + band:
                    continue
                ps = B.culled(prims, blo, bhi, band)
                I, J, K = np.meshgrid(ar + i0, ar + j0, ar + k0, indexing="ij")
                pts = np.stack([I.ravel(), J.ravel(), K.ravel()], axis=1) * h
                d = B.evaluate(pts, ps).reshape(BLOCK, BLOCK, BLOCK)
                if d.min() > band or d.max() < -band:
                    continue
                d = np.clip(d, -band, band).astype(np.float32)
                grid.copyFromArray(d, ijk=(i0, j0, k0), tolerance=0.0)
                n_eval += d.size
                n_blocks += 1
    log(f"sdf: {n_blocks} blocks, {n_eval / 1e6:.1f} M voxels at {h * 1000:.1f} mm, {time.time() - t0:.1f} s")
    grid.signedFloodFill()
    pts, tris, quads = grid.convertToPolygons(0.0, 0.0)
    log(f"mesh: {len(pts)} verts, {len(quads)} quads, {len(tris)} tris, {time.time() - t0:.1f} s total")
    return pts.astype(np.float64) * h, tris, quads
