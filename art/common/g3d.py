"""Export Blender meshes as libGDX G3D models (binary .g3db, plus a readable .g3dj twin).

No fbx-conv: the dict below is G3dModelLoader's own schema (version 0.1), written straight to JSON
and to UBJSON. One mesh per piece (G3D indices are 16-bit, so a piece stays under 65,536 vertices),
one part and one node per piece; the node id is the piece's name, the game looks pieces up by it.

Vertex layout: POSITION, NORMAL, COLOR. Normals are flat (per face, the game's low-poly look).
COLOR carries masks for the world shader, not a colour: r = band, g = metal, b = wear, a = spare,
read from the mesh's float colour attribute "mask" (corner or point domain); missing = 0.

Axes: Blender is Z-up, the game Y-up; (x, y, z) -> (x, z, -y), so Blender's -Y (front) is the
game's +Z and Blender's +Z is the pillar's up.

    import g3d
    g3d.export("/abs/assets/models/spike", [obj_a, obj_b], material_id="rock")
"""
import json
import struct

import bpy

VERSION = [0, 1]


def _mesh_arrays(obj, local=False, mesh=None):
    """Indexed (vertices, indices) for one object: evaluated, triangulated, flat normals, masks.
    `local`: in the object's own space (its location ignored); `mesh`: export this mesh instead."""
    from mathutils import Matrix
    ev = None
    if mesh is not None:
        me = mesh
    else:
        dg = bpy.context.evaluated_depsgraph_get()
        ev = obj.evaluated_get(dg)
        me = ev.to_mesh()
    me.calc_loop_triangles()
    mx = Matrix.Identity(4) if local or mesh is not None else obj.matrix_world
    nmx = mx.to_3x3().inverted_safe().transposed()
    mask = me.color_attributes.get("mask")
    corner = mask is not None and mask.domain == "CORNER"
    verts, index, lookup = [], [], {}
    for tri in me.loop_triangles:
        n = (nmx @ tri.normal).normalized()
        for li in tri.loops:
            vi = me.loops[li].vertex_index
            p = mx @ me.vertices[vi].co
            c = (0.0, 0.0, 0.0, 0.0)
            if mask is not None:
                c = tuple(mask.data[li if corner else vi].color)
            key = (round(p.x, 5), round(p.y, 5), round(p.z, 5), round(n.x, 4), round(n.y, 4), round(n.z, 4),
                   round(c[0], 3), round(c[1], 3), round(c[2], 3), round(c[3], 3))
            k = lookup.get(key)
            if k is None:
                k = len(verts) // 10
                lookup[key] = k
                # Blender (x, y, z) -> game (x, z, -y), for positions and normals alike.
                verts += [p.x, p.z, -p.y, n.x, n.z, -n.y, c[0], c[1], c[2], c[3]]
            index.append(k)
    if ev is not None:
        ev.to_mesh_clear()
    if len(verts) // 10 > 65535:
        raise ValueError(f"{obj.name}: {len(verts) // 10} vertices, G3D indices are 16-bit")
    return verts, index


def model_dict(objects, material_id="rock", diffuse=(0.62, 0.6, 0.56), arrays=None):
    """`arrays`: optional {name: (verts, indices)} already extracted (objects then just give names)."""
    meshes, nodes = [], []
    for obj in objects:
        verts, index = arrays[obj.name] if arrays else _mesh_arrays(obj)
        part = obj.name + "_part"
        meshes.append({
            "attributes": ["POSITION", "NORMAL", "COLOR"],
            "vertices": [round(v, 5) for v in verts],
            "parts": [{"id": part, "type": "TRIANGLES", "indices": index}],
        })
        nodes.append({"id": obj.name, "parts": [{"meshpartid": part, "materialid": material_id}]})
    return {
        "version": VERSION,
        "id": "",
        "meshes": meshes,
        "materials": [{"id": material_id, "diffuse": list(diffuse)}],
        "nodes": nodes,
        "animations": [],
    }


# ---- UBJSON, as libGDX's UBJsonReader reads it -----------------------------------------------------
# G3dModelLoader's reader runs in its "old format": an 'i' value is int16 and 'I' int32 there (not
# int8 / int16 as in the UBJSON spec), while lengths and counts always read 'i' as uint8, 'I' as
# uint16, 'l' as uint32. So integer values always go out as 'l' (int32 in both readings), lengths
# as the smallest unsigned size. Checked by KitLoadTest (binary and JSON load the same).

def _int(n):
    if -2**31 <= n < 2**31:
        return b"l" + struct.pack(">i", n)
    return b"L" + struct.pack(">q", n)


def _size(n):
    if n < 256:
        return b"i" + struct.pack(">B", n)
    if n < 65536:
        return b"I" + struct.pack(">H", n)
    return b"l" + struct.pack(">I", n)


def _str(s):
    b = s.encode("utf-8")
    return _size(len(b)) + b


def _ub(v, out):
    if v is None:
        out.append(b"Z")
    elif v is True:
        out.append(b"T")
    elif v is False:
        out.append(b"F")
    elif isinstance(v, int):
        out.append(_int(v))
    elif isinstance(v, float):
        out.append(b"d" + struct.pack(">f", v))
    elif isinstance(v, str):
        out.append(b"S" + _str(v))
    elif isinstance(v, dict):
        out.append(b"{")
        for k, x in v.items():
            out.append(_str(k))
            _ub(x, out)
        out.append(b"}")
    elif isinstance(v, (list, tuple)):
        if v and all(isinstance(x, float) for x in v):
            # Typed and counted: 4 bytes a float instead of 5.
            out.append(b"[$d#" + _size(len(v)) + struct.pack(f">{len(v)}f", *v))
        elif v and all(isinstance(x, int) and not isinstance(x, bool) and -2**31 <= x < 2**31 for x in v):
            out.append(b"[$l#" + _size(len(v)) + struct.pack(f">{len(v)}i", *v))
        else:
            out.append(b"[")
            for x in v:
                _ub(x, out)
            out.append(b"]")
    else:
        raise TypeError(type(v))


def ubjson(v):
    out = []
    _ub(v, out)
    return b"".join(out)


def export(path_base, objects, material_id="rock", diffuse=(0.62, 0.6, 0.56), arrays=None, json_twin=True):
    """Write path_base.g3db (and .g3dj); returns {piece name: triangle count}."""
    d = model_dict(objects, material_id, diffuse, arrays)
    # Indices above 32767 go out as shorts all the same (libGDX reads them as unsigned).
    for m in d["meshes"]:
        for p in m["parts"]:
            p["indices"] = [i - 65536 if i > 32767 else i for i in p["indices"]]
        m["vertices"] = [float(x) for x in m["vertices"]]
    with open(path_base + ".g3db", "wb") as f:
        f.write(ubjson(d))
    if json_twin:
        with open(path_base + ".g3dj", "w") as f:
            json.dump(d, f, separators=(",", ":"))
    return {n["id"]: len(m["parts"][0]["indices"]) // 3 for n, m in zip(d["nodes"], d["meshes"])}
