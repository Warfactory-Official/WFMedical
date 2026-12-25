"""Treatment item models -> assets/wfmedical/models/treatment/<item>.glb + textures/treatment/<item>.png.

Metres; authored Z up / front -Y => glTF +Y up / front +Z. One node per moving part, origin = its pivot.
Minecraft look (user): TEXEL mm per texel (or COARSE), UV islands on whole texels, stepped hue-shifted shade, flat facets.
usage: blender -b --python models.py -- <labels dir> <out dir> [item ...]
"""
import json
import math
import struct
import sys
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Matrix, Vector

LABELS, OUT, *ONLY = sys.argv[sys.argv.index('--') + 1:]
LABELS, OUT = Path(LABELS), Path(OUT)
MM = 0.001
TEXEL = 2.5
COARSE = {**dict.fromkeys(('bandage', 'bandage_wrap', 'splint', 'suture_kit', 'blood_bag', 'hemostatic', 'medkit'), 4),
          'tourniquet_worn': 12}
GUTTER = 2
SIDES = 10
# mm: least rod radius, least strap thickness
THIN, STRAP = 1.4, 2.4
# dark -> light: cold shadows, warm lights
STEPS = np.array([(0.42, 0.39, 0.54), (0.55, 0.52, 0.66), (0.69, 0.67, 0.78), (0.83, 0.82, 0.88), (0.95, 0.95, 0.96),
                  (1.05, 1.04, 1.00), (1.15, 1.13, 1.04)])
LIGHT = np.array((-0.40, -0.55, 0.73))
labelled = set()
_islands = iter(range(1, 1 << 30))


def material(name, colour, label=None, alpha=1.0):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    t = m.node_tree
    t.nodes.clear()
    emit, out = t.nodes.new('ShaderNodeEmission'), t.nodes.new('ShaderNodeOutputMaterial')
    t.links.new(emit.outputs[0], out.inputs['Surface'])
    if label:
        tex, uv = t.nodes.new('ShaderNodeTexImage'), t.nodes.new('ShaderNodeUVMap')
        tex.image = bpy.data.images.load(str(LABELS / f'{label}.png'), check_existing=True)
        tex.interpolation = 'Closest'
        uv.uv_map = 'label'
        t.links.new(uv.outputs[0], tex.inputs['Vector'])
        t.links.new(tex.outputs['Color'], emit.inputs['Color'])
    else:
        rgb = [int(colour[i:i + 2], 16) / 255 for i in (1, 3, 5)]
        emit.inputs['Color'].default_value = [c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in rgb] + [1]
    m['alpha'] = alpha
    return m


# ---------- shapes: `atlas` uv in mm, `island` face id; `label` uv 0..1
class Shape:
    def __init__(self):
        self.bm = bmesh.new()
        self.label = self.bm.loops.layers.uv.new('label')
        self.atlas = self.bm.loops.layers.uv.new('atlas')
        self.island = self.bm.faces.layers.int.new('island')

    def face(self, verts, island=0, atlas=None, label=None):
        """atlas / label: one (u, v) per vert."""
        f = self.bm.faces.new(verts)
        f[self.island] = island
        if label:
            labelled.add(island)
        for loop in f.loops:
            k = next(i for i, v in enumerate(verts) if v is loop.vert)
            if atlas:
                loop[self.atlas].uv = atlas[k]
            if label:
                loop[self.label].uv = label[k]

    def object(self, mat, matrix=Matrix(), outward=True):
        """Island 0 => cube projection by dominant normal."""
        bm = self.bm
        if outward:
            bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
        bm.normal_update()
        sides = {}
        for f in bm.faces:
            if f[self.island]:
                continue
            k = max(range(3), key=lambda i: abs(f.normal[i]))
            key = k, f.normal[k] > 0
            if key not in sides:
                sides[key] = next(_islands)
            f[self.island] = sides[key]
            a, b = ((1, 2), (0, 2), (0, 1))[k]
            for loop in f.loops:
                loop[self.atlas].uv = loop.vert.co[a] / MM, loop.vert.co[b] / MM
        me = bpy.data.meshes.new('shape')
        bm.to_mesh(me)
        bm.free()
        me.materials.append(mat)
        me.shade_flat()
        me.transform(matrix)
        o = bpy.data.objects.new('shape', me)
        bpy.context.collection.objects.link(o)
        return o


def at(centre, turn=Matrix()):
    return Matrix.Translation(Vector(centre) * MM) @ turn


def lathe(mat, profile, seg=SIDES, centre=(0, 0, 0), axis='Z', arc=None, label=False):
    """profile: [(radius, z)] bottom -> top, mm. arc: (from, to) deg => open band."""
    s = Shape()
    wide = max(r for r, _ in profile)
    seg = max(2, round(SIDES * (arc[1] - arc[0]) / 360)) if arc else 4 if wide < 3 else min(seg, SIDES)
    a0, a1 = arc or (0, 360)
    # facets of an arc coincide with a full lathe's
    n = seg + 1 if arc else seg
    rings = []
    for r, z in profile:
        r = max(r, THIN) if r > 0 else 0
        rings.append([s.bm.verts.new((r * MM * math.cos(a), r * MM * math.sin(a), z * MM))
                      for a in (math.radians(a0 + (a1 - a0) * i / seg) for i in range(n if r else 1))])
    side, run, step = next(_islands), 0, 2 * math.pi * wide * (a1 - a0) / 360 / seg
    z0, height = profile[0][1], profile[-1][1] - profile[0][1]
    for lo, hi, (r_lo, z_lo), (r_hi, z_hi) in zip(rings, rings[1:], profile, profile[1:]):
        steep = abs(z_hi - z_lo) >= abs(r_hi - r_lo)
        top = run + math.hypot(z_hi - z_lo, r_hi - r_lo)
        for i in range(seg):
            j = (i + 1) % n
            corner = [(lo, i, i, run, z_lo), (lo, j, i + 1, run, z_lo), (hi, j, i + 1, top, z_hi), (hi, i, i, top, z_hi)]
            if len(lo) == 1:
                corner = corner[1:]
            elif len(hi) == 1:
                corner = corner[:3]
            verts = [ring[k if len(ring) > 1 else 0] for ring, k, *_ in corner]
            s.face(verts, side if steep else 0, [(c * step, v) for *_, c, v, _ in corner],
                   [(c / seg, (z - z0) / height) for *_, c, _, z in corner] if label else None)
        if steep:
            run = top
    turn = {'Z': Matrix(), 'X': Matrix.Rotation(math.pi / 2, 4, 'Y'), 'Y': Matrix.Rotation(-math.pi / 2, 4, 'X')}[axis]
    o = s.object(mat, at(centre, turn), outward=arc is None)
    return o


def box(mat, size, centre=(0, 0, 0), taper=(1, 1)):
    s = Shape()
    bmesh.ops.create_cube(s.bm, size=1.0)
    for v in s.bm.verts:
        k = taper if v.co.z > 0 else (1, 1)
        v.co = Vector((v.co.x * size[0] * k[0], v.co.y * size[1] * k[1], v.co.z * size[2])) * MM
    return s.object(mat, at(centre))


def plate(mat, w, h, centre, normal='-Y'):
    s = Shape()
    c = [(-w / 2, -h / 2), (w / 2, -h / 2), (w / 2, h / 2), (-w / 2, h / 2)]
    s.face([s.bm.verts.new((x * MM, 0, z * MM)) for x, z in c], next(_islands), c, [(0, 0), (1, 0), (1, 1), (0, 1)])
    return s.object(mat, at(centre, Matrix.Rotation(-math.pi / 2, 4, 'X') if normal == 'Z' else Matrix()), outward=False)


def sweep(mat, path, section, closed=False, up=(1, 0, 0)):
    """section [(a, b)] mm in (up, up x tangent) carried along path [(x, y, z)] mm."""
    s = Shape()
    pts = [Vector(p) * MM for p in path]
    n, k = len(pts), len(section)
    rings = []
    for i, p in enumerate(pts):
        a, b = (pts[(i - 1) % n], pts[(i + 1) % n]) if closed else (pts[max(i - 1, 0)], pts[min(i + 1, n - 1)])
        t = (b - a).normalized()
        u = Vector(up)
        u = (u - t * u.dot(t)).normalized()
        w = u.cross(t)
        rings.append([s.bm.verts.new(p + (u * x + w * y) * MM) for x, y in section])
    around = [0]
    for a, b in zip(section, section[1:] + section[:1]):
        around.append(around[-1] + math.dist(a, b))
    side, run = next(_islands), 0
    for i in range(n if closed else n - 1):
        lo, hi = rings[i], rings[(i + 1) % n]
        top = run + (pts[(i + 1) % n] - pts[i]).length / MM
        for j in range(k):
            s.face([lo[j], lo[(j + 1) % k], hi[(j + 1) % k], hi[j]], side,
                   [(around[j], run), (around[j + 1], run), (around[j + 1], top), (around[j], top)])
        run = top
    if not closed:
        s.face(rings[0])
        s.face(rings[-1])
    return s.object(mat)


def loft(mat, sections, seg=SIDES, arc=None, label=False):
    """Ellipses [(z, rx, ry)] mm; label => open band over arc deg."""
    s = Shape()
    a0, a1 = arc or (0, 360)
    n = seg + 1 if arc else seg
    rings = [[s.bm.verts.new((rx * MM * math.cos(a), ry * MM * math.sin(a), z * MM))
              for a in (math.radians(a0 + (a1 - a0) * i / seg) for i in range(n))] for z, rx, ry in sections]
    side, step = next(_islands), 2 * math.pi * 16 * (a1 - a0) / 360 / seg
    z0, height = sections[0][0], sections[-1][0] - sections[0][0]
    for lo, hi, (za, *_), (zb, *_) in zip(rings, rings[1:], sections, sections[1:]):
        for i in range(seg):
            c = [(i, za), (i + 1, za), (i + 1, zb), (i, zb)]
            s.face([lo[i], lo[(i + 1) % n], hi[(i + 1) % n], hi[i]], side, [(u * step, z) for u, z in c],
                   [(u / seg, (z - z0) / height) for u, z in c] if label else None)
    if not arc:
        s.face(rings[-1])
    return s.object(mat, outward=arc is None)


def between(sections, z0, z1, lift):
    zs = [z0] + [z for z, *_ in sections if z0 < z < z1] + [z1]
    return [(z, *(float(np.interp(z, [q[0] for q in sections], [q[k] for q in sections])) + lift for k in (1, 2))) for z in zs]


def ring(rx, ry, n, centre=(0, 0), plane=lambda a, b: (0, a, b)):
    return [plane(centre[0] + rx * math.cos(a), centre[1] + ry * math.sin(a)) for a in (2 * math.pi * i / n for i in range(n))]


def bow(r, a0, a1, n, plane=lambda a, b: (0, a, b)):
    return [plane(r * math.cos(a), r * math.sin(a)) for a in (math.radians(a0 + (a1 - a0) * i / n) for i in range(n + 1))]


def rod(r):
    r = max(r, THIN)
    return [(-r, -r), (r, -r), (r, r), (-r, r)]


def flat(w, t=STRAP):
    return [(-w / 2, -t / 2), (w / 2, -t / 2), (w / 2, t / 2), (-w / 2, t / 2)]


def chunky(k, *groups):
    for o in (o for g in groups for o in g):
        o.data.transform(Matrix.Diagonal((k, k, 1, 1)))


def ribs(mat, r, z, height, n, size=3):
    return [box(mat, (size, size, height), (r * math.cos(a), r * math.sin(a), z)) for a in (2 * math.pi * (i + 0.5) / n for i in range(n))]


# ---------- items: {part: (objects, pivot mm, parent)}
def syringe(liquid, label, cap):
    glass, white = material('glass', '#cfe6f0', alpha=0.4), material('white', '#eef0ea')
    lab = material('label', '', label)
    body = [lathe(glass, [(6.6, -30), (6.6, 32)]), lathe(white, [(0, -36), (3, -36), (6.8, -29), (6.8, -27)]),
            box(white, (22, 10, 3), (0, 0, 33)), lathe(lab, [(6.9, -21), (6.9, 14)], arc=(180, 360), label=True)]
    needle = [lathe(material('steel', '#b4bfc8'), [(0, -69), (1, -69), (1, -42), (0, -42)]),
              lathe(material('hub', cap), [(0, -44), (3, -44), (3, -34), (0, -34)])]
    push = [box(white, (3, 3, 58), (0, 0, 37)), lathe(white, [(0, 65), (8, 65), (8, 68), (0, 68)]),
            lathe(material('rubber', '#2a2d35'), [(0, 2), (6, 2), (6, 9), (0, 9)])]
    fluid = [lathe(material('fluid', liquid), [(0, -29), (5.8, -29), (5.8, 2), (0, 2)])]
    sheath = [lathe(material('sheath', cap), [(0, -76), (3, -76), (4, -40), (4.4, -36), (4.4, -33), (0, -33)])]
    chunky(1.4, body, needle, push, fluid, sheath)
    return {'body': (body + needle, (0, 0, 0), None), 'plunger': (push, (0, 0, 2), 'body'),
            'fluid': (fluid, (0, 0, -29), 'body'), 'cap': (sheath, (0, 0, -36), 'body')}


def injector(shell, dark, cap, label):
    s, d, c = material('shell', shell), material('dark', dark), material('cap', cap)
    body = [lathe(s, [(0, -52), (10.5, -52), (10.5, 47), (0, 47)]),
            lathe(d, [(10.5, -31), (12, -31), (12, -26), (10.5, -26)]), lathe(d, [(10.5, 22), (12, 22), (12, 27), (10.5, 27)]),
            lathe(material('label', '', label), [(10.9, -24), (10.9, 20)], arc=(180, 360), label=True), *ribs(d, 10, 35, 13, 5)]
    tip = [lathe(material('tip', '#dfe4e8'), [(0, -60), (4.6, -60), (4.6, -52), (0, -52)])]
    button = [lathe(c, [(0, 47), (6.4, 47), (6.4, 54), (0, 54)])]
    top = [lathe(c, [(0, -69), (7.6, -69), (9.4, -51), (0, -51)])]
    chunky(1.25, body, tip, button, top)
    return {'body': (body, (0, 0, 0), None), 'tip': (tip, (0, 0, -52), 'body'), 'button': (button, (0, 0, 47), 'body'),
            'cap': (top, (0, 0, -52), 'body')}


def bandage():
    gauze, edge = material('gauze', '#ece4c8'), material('edge', '#c4b88f')
    roll = [lathe(gauze, [(0, -48), (26, -48), (26, 48), (0, 48)], axis='X'),
            lathe(material('label', '', 'bandage'), [(26.4, -24), (26.4, 24)], axis='X', arc=(-36, 72), label=True)]
    for x in (-48.6, 48.6):
        for r in (7, 14, 21):
            roll.append(sweep(edge, [(x, y, z) for _, y, z in ring(r, r, SIDES)], flat(1.4, 2.4), closed=True))
    drop = [(0, -26, 0), (0, -26, -30), (0, -28, -65), (0, -29.5, -100), (0, -28, -140), (0, -26, -180)]
    tail = [sweep(gauze, drop, flat(94)), box(material('pad', '#fbf7ea'), (86, 6, 58), (0, -30, -140))]
    return {'roll': (roll, (0, 0, 0), None), 'tail': (tail, (0, -26, 0), None)}


def bandage_wrap():
    gauze, edge = material('gauze', '#ece4c8'), material('edge', '#c4b88f')
    square = lambda x, h, c: [(x, a, b) for a, b in ((h, -c), (h, c), (c, h), (-c, h), (-h, c), (-h, -c), (-c, -h), (c, -h))]
    wrap = [sweep(gauze if i % 2 else edge, square(x, 55 + i % 2, 44), flat(38), closed=True) for i, x in enumerate((-48, -16, 16, 48))]
    return {'wrap': (wrap, (0, 0, 0), None)}


def tourniquet():
    web, black = material('web', '#3a3f4a'), material('plastic', '#23262e')
    strap = [sweep(web, ring(52, 52, 14, plane=lambda a, b: (0, a, b)), flat(38, 3), closed=True),
             sweep(material('fold', '#4a505d'), bow(55, 60, 205, 6), flat(34)),
             sweep(material('red', '#cc3328'), bow(55, 207, 222, 1), flat(34)),
             box(black, (42, 8, 26), (0, -53, -22)), box(black, (44, 5, 62), (0, -57, 4))]
    windlass = [lathe(black, [(0, -46), (5, -46), (5, -8), (3.6, -4), (3.6, 4), (5, 8), (5, 46), (0, 46)], 8, (0, -65, 4), axis='X')]
    clip = [box(black, (5, 11, 14), (x, -64, -20)) for x in (-17, 17)] + [box(material('tab', '#f0ede2'), (29, 3, 12), (0, -61, -21))]
    return {'strap': (strap, (0, 0, 0), None), 'windlass': (windlass, (0, -65, 4), 'strap'), 'clip': (clip, (0, -59, -20), 'strap')}


def tourniquet_worn():
    """Vanilla 4 px limb (1 px = 62.5 mm) + sleeve, axis Z."""
    web, black = material('web', '#3a3f4a'), material('plastic', '#23262e')
    r, c = 150, 128
    path = [(-c, -r, 0), (c, -r, 0), (r, -c, 0), (r, c, 0), (c, r, 0), (-c, r, 0), (-r, c, 0), (-r, -c, 0)]
    strap = [sweep(web, path, flat(74, 12), closed=True, up=(0, 0, 1)),
             box(material('red', '#cc3328'), (30, 5, 74), (-92, -158, 0)),
             box(black, (150, 12, 88), (18, -160, 0)),
             *(box(black, (14, 26, 30), (76, -174, z)) for z in (-26, 26)),
             lathe(black, [(0, -80), (11, -80), (11, 80), (0, 80)], 8, (10, -176, 0), axis='X')]
    return {'strap': (strap, (0, 0, 0), None)}


def splint():
    foam, back = material('foam', '#e87a2a'), material('foam_back', '#46546e')
    path = [(0, y, z) for z, y in ((-200, -4), (-120, 0), (0, -4), (120, 0), (200, -4))]
    curve = [(-52, 9), (-30, 0), (30, 0), (52, 9)]
    board = [sweep(foam, path, curve + [(x, y + 3) for x, y in reversed(curve)]),
             sweep(back, path, [(x, y - 3) for x, y in curve] + curve[::-1]),
             plate(material('label', '', 'splint'), 40, 20, (0, -7.4, 0))]
    wrap = material('wrap', '#ece4c8')
    straps = {k: ([sweep(wrap, ring(57, 40, 12, (0, 26), lambda a, b, z=z: (a, b, z)), flat(46), closed=True, up=(0, 0, 1))],
                  (0, 26, z), 'board') for k, z in (('strap_top', 120), ('strap_bottom', -120))}
    return {'board': (board, (0, 0, 0), None), **straps}


def suture_kit():
    tray, steel = material('tray', '#dbe6ec'), material('steel', '#8f9ba8')
    base = [box(tray, (150, 5, 90)), *(box(tray, (150, 13, 5), (0, -5, z)) for z in (43, -43)),
            *(box(tray, (5, 13, 81), (x, -5, 0)) for x in (72.4, -72.4)),
            plate(material('label', '', 'suture'), 60, 30, (36, -2.8, -22)), box(material('gauze', '#fbf7ea'), (46, 7, 34), (42, -6, 20))]
    p = (12, -6, 16)

    def limb(s):
        path = [(-52, 5 * s), (-28, 5 * s), (0, 0), (28, -2 * s)]
        eye = ring(9, 8, 8, (-60, 8 * s), lambda a, b: (p[0] + a, p[1], p[2] + b))
        return [sweep(steel, [(p[0] + x, p[1], p[2] + z) for x, z in path], rod(1.7), up=(0, 1, 0)),
                sweep(steel, eye, rod(1.6), closed=True, up=(0, 1, 0))]
    n = (-20, -5, -22)
    needle = [sweep(steel, bow(11, 200, 340, 5, lambda a, b: (n[0] + a, n[1], n[2] + b)), rod(1.4), up=(0, 1, 0))]
    thread = [sweep(material('thread', '#27407a'), [(n[0] - 10 - 6 * i, n[1], n[2] - 4 + 5 * (i % 2)) for i in range(7)], rod(1.4), up=(0, 1, 0))]
    pin = [box(steel, (7, 6, 7), p)]
    return {'tray': (base, (0, 0, 0), None), 'holder': (limb(1) + pin, p, None), 'jaw': (limb(-1), p, 'holder'),
            'needle': (needle, n, None), 'thread': (thread, (n[0] - 10, n[1], n[2] - 4), 'needle')}


def blood_bag():
    skin, tube, hub = material('skin', '#eadfd6'), material('tube', '#a3202a'), material('hub', '#e0483c')
    bag = [box(material('blood', '#a3151f'), (112, 26, 138), (0, 0, -4), (0.94, 0.8)), box(skin, (126, 4, 168), (0, 0, 4)),
           plate(material('label', '', 'blood'), 78, 62, (0, -13.4, 2)), box(skin, (44, 5, 14), (0, 0, 92)),
           *(box(skin, (8, 8, 14), (x, 0, -85)) for x in (-22, 22))]
    drop = [(22, 0, -90), (22, 0, -112), (18, -3, -145), (8, -5, -180), (-2, -4, -220), (0, 0, -262)]
    line = [sweep(tube, drop, rod(2.4)), box(material('clamp', '#3a72c8'), (14, 10, 20), (12, -4, -166))]
    needle = [box(hub, (8, 8, 26), (0, 0, -272)), box(hub, (30, 3, 12), (0, 0, -270)),
              lathe(material('steel', '#b4bfc8'), [(0, -312), (1, -312), (1, -285), (0, -285)])]
    return {'bag': (bag, (0, 0, 90), None), 'line': (line, (22, 0, -90), 'bag'), 'needle': (needle, (0, 0, -262), None)}


def burn_ointment():
    white = material('tube', '#f2f3ec')
    shape = [(-34, 15, 15), (10, 17.5, 9.5), (42, 20, 3), (56, 20.5, 2)]
    tube = [loft(white, shape), lathe(white, [(0, -46), (5, -46), (5, -39), (15, -34)]),
            loft(material('label', '', 'ointment'), between(shape, -26, 10, 0.6), 3, (216, 324), True)]
    cap = [lathe(material('cap', '#2f9a8c'), [(0, -62), (10, -62), (10, -42), (0, -42)])]
    gel = [box(material('gel', '#a8efe4'), (8, 8, 7), (0, 0, -49))]
    return {'tube': (tube, (0, 0, 0), None), 'cap': (cap, (0, 0, -46), 'tube'), 'gel': (gel, (0, 0, -46), 'tube')}


def hemostatic():
    foil, gold = material('foil', '#5f7040'), material('notch', '#d8c25a')
    pouch = [box(foil, (90, 14, 104), (0, 0, -8)), box(foil, (100, 4, 124), (0, 0, -4)),
             plate(material('label', '', 'hemostatic'), 68, 54, (0, -7.4, -12))]
    flap = [box(foil, (100, 4, 20), (0, 0, 68)), box(gold, (100, 4.6, 4), (0, 0, 60))]
    gauze = [sweep(material('gauze', '#fbf3da'), [(0, 1.2 * (-1) ** i, 50 - 12 * i) for i in range(7)], flat(70))]
    return {'pouch': (pouch, (0, 0, 0), None), 'flap': (flap, (0, 0, 58), 'pouch'), 'gauze': (gauze, (0, 0, 50), None)}


def painkillers():
    white = material('white', '#f4f1e4')
    bottle = [lathe(material('amber', '#e0762a'), [(0, -36), (20, -36), (20, 20), (14.5, 27), (14.5, 34), (0, 34)]),
              lathe(material('label', '', 'painkillers'), [(20.6, -30), (20.4, 14)], arc=(180, 360), label=True)]
    cap = [lathe(white, [(0, 27), (17.4, 27), (17.4, 42), (0, 42)]), *ribs(white, 16.6, 34.5, 13, SIDES, 4)]
    pill = [lathe(white, [(0, -2.5), (5, -2.5), (5, 2.5), (0, 2.5)], 8)]
    return {'bottle': (bottle, (0, 0, 0), None), 'cap': (cap, (0, 0, 27), 'bottle'), 'pill': (pill, (0, 0, 0), None)}


def medkit():
    red, dark, web = material('case', '#b52a2c'), material('dark', '#2a2d35'), material('web', '#3a3f4a')
    gauze = material('gauze', '#ece4c8')
    case = [box(red, (214, 146, 44), (0, 0, -22)), box(material('lining', '#565c6a'), (196, 128, 3), (0, 0, 0)),
            box(dark, (218, 150, 5), (0, 0, -2.6)),
            *(lathe(gauze, [(0, -26), (r, -26), (r, 26), (0, 26)], centre=(-62, y, 9), axis='X') for y, r in ((24, 15), (-20, 13))),
            box(material('box', '#eef3f4'), (52, 74, 16), (0, 8, 9)), box(material('foil', '#5f7040'), (48, 60, 12), (60, 22, 7)),
            lathe(material('vial', '#8ccbe8'), [(0, -20), (6, -20), (6, 20), (0, 20)], centre=(58, -34, 7), axis='X'),
            box(material('tape', '#3a72c8'), (40, 14, 12), (2, -46, 7)),
            sweep(web, [(-46, -74, -14), (-44, -92, -14), (44, -92, -14), (46, -74, -14)], flat(16, 6), up=(0, 0, 1))]
    lid = [box(red, (214, 146, 30), (0, 0, 15)), box(dark, (218, 150, 5), (0, 0, 2.6)),
           plate(material('label', '', 'medkit'), 78, 78, (0, 0, 30.4), 'Z'), box(web, (34, 6, 26), (0, -75, 8))]
    return {'case': (case, (0, 0, 0), None), 'lid': (lid, (0, 73, 0), 'case')}


ITEMS = {
    'bandage': bandage, 'bandage_wrap': bandage_wrap, 'tourniquet': tourniquet, 'tourniquet_worn': tourniquet_worn, 'splint': splint, 'suture_kit': suture_kit, 'blood_bag': blood_bag,
    'burn_ointment': burn_ointment, 'hemostatic': hemostatic, 'painkillers': painkillers, 'medkit': medkit,
    'morphine_syringe': lambda: syringe('#f0dc8a', 'morphine', '#cc3328'),
    'naloxone_syringe': lambda: syringe('#d9c2f2', 'naloxone', '#8a4cc4'),
    'local_anesthetic': lambda: syringe('#a8dcf4', 'anesthetic', '#3a72c8'),
    'combat_stimulant_i': lambda: injector('#4a5344', '#23262e', '#f0ac22', 'stim'),
    'antirad_shot': lambda: injector('#dfe2d8', '#33373f', '#f0d62e', 'antirad'),
}


# ---------- assembly, atlas, export
def join(name, objects, pivot):
    bpy.ops.object.select_all(action='DESELECT')
    for o in objects:
        o.select_set(True)
    bpy.context.view_layer.objects.active = objects[0]
    if len(objects) > 1:
        bpy.ops.object.join()
    o = bpy.context.view_layer.objects.active
    o.name = o.data.name = name
    p = Vector(pivot) * MM
    o.data.transform(Matrix.Translation(-p))
    o.location = p
    return o


def loops(parts):
    """(island, uv element) of every face corner."""
    for o in parts:
        uv, ids = o.data.uv_layers['atlas'].uv, o.data.attributes['island'].data
        for f in o.data.polygons:
            for i in f.loop_indices:
                yield ids[f.index].value, uv[i]


def pack(parts, texel):
    """`atlas` mm -> whole-texel shelves; GUTTER = both neighbours' bake margins. Returns atlas side, {island: texel rect}."""
    span = {}
    for k, e in loops(parts):
        u, v = e.vector
        b = span.setdefault(k, [u, v, u, v])
        b[:] = min(b[0], u), min(b[1], v), max(b[2], u), max(b[3], v)
    size = {k: tuple(max(1, round((b[i + 2] - b[i]) / texel)) for i in (0, 1)) for k, b in span.items()}
    order = sorted(size, key=lambda k: (-size[k][1], -size[k][0]))
    for side in (32, 64, 128, 256, 512):
        place, x, y, shelf = {}, 1, 1, 0
        for k in order:
            w, h = size[k]
            if x + w + 1 > side:
                x, y, shelf = 1, y + shelf + GUTTER, 0
            place[k] = x, y
            x, shelf = x + w + GUTTER, max(shelf, h)
            if x - GUTTER + 1 > side or y + shelf + 1 > side:
                break
        else:
            break
    else:
        raise SystemExit('atlas overflow')
    for k, e in loops(parts):
        e.vector = [(place[k][i] + (e.vector[i] - span[k][i]) / max(span[k][i + 2] - span[k][i], 1e-6) * size[k][i]) / side
                    for i in (0, 1)]
    return side, {k: (*place[k], *size[k]) for k in order}


def bake(parts, kind, samples, side):
    im = bpy.data.images.new(f'atlas_{kind}', side, side, float_buffer=True)
    im.colorspace_settings.name = 'Non-Color'
    for m in {s.material for o in parts for s in o.material_slots}:
        n = m.node_tree.nodes.get('bake') or m.node_tree.nodes.new('ShaderNodeTexImage')
        n.name, n.image = 'bake', im
        m.node_tree.nodes.active = n
    bpy.context.scene.cycles.samples = samples
    for i, o in enumerate(parts):
        for q in parts:
            q.hide_render = q is not o
        bpy.ops.object.select_all(action='DESELECT')
        o.select_set(True)
        bpy.context.view_layer.objects.active = o
        bpy.ops.object.bake(type=kind, margin=1, use_clear=i == 0, normal_space='OBJECT')
    a = np.empty(side * side * 4, np.float32)
    im.pixels.foreach_get(a)
    return a.reshape(side, side, 4)


def smooth(a, rect):
    """3x3 mean inside one island: sampling error must not flip shade steps."""
    x, y, w, h = rect
    q = np.pad(a[y:y + h, x:x + w], 1, mode='edge')
    a[y:y + h, x:x + w] = sum(q[1 + j:1 + j + h, 1 + i:1 + i + w] for j in (-1, 0, 1) for i in (-1, 0, 1)) / 9


def paint(name, parts, side, rects):
    colour = np.clip(bake(parts, 'EMIT', 1, side)[..., :3], 0, 1)
    ao, height = bake(parts, 'AO', 256, side)[..., 0], bake(parts, 'POSITION', 1, side)[..., 2]
    lit = (bake(parts, 'NORMAL', 1, side)[..., :3] * 2 - 1) @ LIGHT
    z = [(o.matrix_world @ v.co).z for o in parts for v in o.data.vertices]
    up = np.clip((height - min(z)) / (max(z) - min(z)), 0, 1)
    for r in rects.values():
        smooth(ao, r)
    shade = 0.9 + 3.0 * np.clip(ao, 0, 1) + 1.3 * lit + 0.9 * (up - 0.5)
    level = np.rint(shade).astype(int)
    for k, (x, y, w, h) in rects.items():
        if k not in labelled and min(w, h) >= 4:
            level[y + h - 1, x:x + w] += 1
    level = np.clip(level, 0, len(STEPS) - 1)
    # margin texels repeat the island border
    for x, y, w, h in rects.values():
        level[y - 1, x:x + w], level[y + h, x:x + w] = level[y, x:x + w], level[y + h - 1, x:x + w]
        level[y - 1:y + h + 1, x - 1], level[y - 1:y + h + 1, x + w] = level[y - 1:y + h + 1, x], level[y - 1:y + h + 1, x + w - 1]
    srgb = np.where(colour <= 0.0031308, colour * 12.92, 1.055 * np.power(np.maximum(colour, 1e-8), 1 / 2.4) - 0.055)
    atlas = bpy.data.images.new(name, side, side, alpha=False)
    atlas.pixels.foreach_set(np.dstack((np.clip(srgb * STEPS[level], 0, 1), np.ones((side, side)))).astype(np.float32).ravel())
    atlas.filepath_raw, atlas.file_format = str(OUT / f'{name}.png'), 'PNG'
    atlas.save()
    return atlas


def textured(key, atlas, alpha):
    m = bpy.data.materials.new(key)
    m.use_nodes = True
    t = m.node_tree
    p = next(n for n in t.nodes if n.type == 'BSDF_PRINCIPLED')
    tex = t.nodes.new('ShaderNodeTexImage')
    tex.image, tex.interpolation = atlas, 'Closest'
    t.links.new(tex.outputs['Color'], p.inputs['Base Color'])
    p.inputs['Metallic'].default_value, p.inputs['Roughness'].default_value = 0.0, 1.0
    p.inputs['Alpha'].default_value = alpha
    return m


def externalise(path, name):
    """Embedded atlas -> resource pack texture (GemRender reads image extras `resourceLocation` only)."""
    blob = path.read_bytes()
    size = struct.unpack_from('<I', blob, 12)[0]
    doc, data = json.loads(blob[20:20 + size]), blob[28 + size:]
    drop = doc['images'][0]['bufferView']
    location = f'treatment/{name}.png'
    doc['images'] = [{'name': name, 'uri': f'../../textures/{location}',
                      'extras': {'resourceLocation': f'wfmedical:textures/{location}'}}]
    out = b''
    doc['samplers'] = [{'magFilter': 9728, 'minFilter': 9728, 'wrapS': 33071, 'wrapT': 33071}]
    views = []
    for i, v in enumerate(doc['bufferViews']):
        if i != drop:
            at_ = v.get('byteOffset', 0)
            views.append({**v, 'byteOffset': len(out)})
            out += data[at_:at_ + v['byteLength']]
            out += bytes(-len(out) % 4)
    for a in doc['accessors']:
        a['bufferView'] -= a['bufferView'] > drop
    doc['bufferViews'], doc['buffers'] = views, [{'byteLength': len(out)}]
    text = json.dumps(doc, separators=(',', ':')).encode()
    text += b' ' * (-len(text) % 4)
    path.write_bytes(struct.pack('<III', 0x46546C67, 2, 28 + len(text) + len(out)) + struct.pack('<II', len(text), 0x4E4F534A)
                     + text + struct.pack('<II', len(out), 0x004E4942) + out)


def build(name):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.render.engine = 'CYCLES'
    scene.world = bpy.data.worlds.new('w')
    scene.world.light_settings.distance = 0.03
    spec = ITEMS[name]()
    parts = {part: join(part, objects, pivot) for part, (objects, pivot, _) in spec.items()}
    every = list(parts.values())
    side, rects = pack(every, COARSE.get(name, TEXEL))
    for o in every:
        o.data.uv_layers.active = o.data.uv_layers['atlas']
        o.data.uv_layers['atlas'].active_render = True
    atlas = paint(name, every, side, rects)
    final = {}
    for o in every:
        o.hide_render = False
        for s in o.material_slots:
            a = s.material['alpha']
            if a not in final:
                final[a] = textured('solid' if a == 1 else 'glass', atlas, a)
            s.material = final[a]
        o.data.uv_layers.remove(o.data.uv_layers['label'])
        o.data.attributes.remove(o.data.attributes['island'])
    root = bpy.data.objects.new(name, None)
    scene.collection.objects.link(root)
    for part, (_, pivot, parent) in spec.items():
        parts[part].parent = parts[parent] if parent else root
        if parent:
            parts[part].location = (Vector(pivot) - Vector(spec[parent][1])) * MM
    bpy.ops.export_scene.gltf(filepath=str(OUT / f'{name}.glb'), export_format='GLB', export_yup=True, export_apply=True,
                              export_animations=False, export_image_format='AUTO')
    externalise(OUT / f'{name}.glb', name)
    bpy.context.view_layer.update()
    pts = [o.matrix_world @ v.co for o in every for v in o.data.vertices]
    ext = [round((max(p[i] for p in pts) - min(p[i] for p in pts)) * 1000) for i in range(3)]
    print('ITEM', name, 'mm', ext, 'tris', sum(len(p.vertices) - 2 for o in every for p in o.data.polygons), 'atlas', side, 'parts', list(parts))


OUT.mkdir(parents=True, exist_ok=True)
for item in ONLY or ITEMS:
    build(item)
