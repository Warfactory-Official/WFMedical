"""Hand-keyed first-person treatment clips -> assets/wfmedical/treatment/<clip>.json (wflib HandClip).

View space, metres: x right, y up, -z forward. Rotations (pitch, yaw, roll) deg: +pitch up, +yaw left, roll about the view axis.
Hand rotation 0 = forearm forward, thumb up; part rotation 0 = models.py rest (front toward the viewer).
Times 0..1 of the treatment. usage: clips.py <out dir>
"""
import json
import math
import sys
from pathlib import Path

import numpy as np

FPS = 30
NEUTRAL = np.array([[-1.0, 0, 0], [0, 0, -1], [0, -1, 0]])  # columns: palm, fist, pinky
GRIP = (0, 0, 0.045)  # fist end -> fist centre
HELD = {'right': (-0.056, 0, 0.022), 'left': (0.056, 0, 0.022)}  # slim item against the palm, clear of the fist
SLIM = 1.5  # slim item scale
OFF = {'right': ((0.25, -0.62, -0.20), (0, 10, 0)), 'left': ((-0.25, -0.62, -0.20), (0, -10, 0))}


def rot(pitch=0, yaw=0, roll=0):
    p, y, r = np.radians((pitch, yaw, roll))
    x = np.array([[1, 0, 0], [0, math.cos(p), -math.sin(p)], [0, math.sin(p), math.cos(p)]])
    v = np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
    z = np.array([[math.cos(r), -math.sin(r), 0], [math.sin(r), math.cos(r), 0], [0, 0, 1]])
    return v @ x @ z


def quat(m):
    w, v = np.linalg.eigh(np.array([
        [m[0, 0] - m[1, 1] - m[2, 2], 0, 0, 0],
        [m[0, 1] + m[1, 0], m[1, 1] - m[0, 0] - m[2, 2], 0, 0],
        [m[0, 2] + m[2, 0], m[1, 2] + m[2, 1], m[2, 2] - m[0, 0] - m[1, 1], 0],
        [m[2, 1] - m[1, 2], m[0, 2] - m[2, 0], m[1, 0] - m[0, 1], m[0, 0] + m[1, 1] + m[2, 2]]]))
    return v[:, -1]


def matrix(q):
    x, y, z, w = q
    return np.array([[1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
                     [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
                     [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)]])


def slerp(a, b, t):
    p, q = quat(a), quat(b)
    d = p @ q
    if d < 0:
        q, d = -q, -d
    if d > 0.9999:
        o = p + (q - p) * t
    else:
        h = math.acos(d)
        o = (math.sin((1 - t) * h) * p + math.sin(t * h) * q) / math.sin(h)
    return matrix(o / np.linalg.norm(o))


def ease(t):
    return t * t * (3 - 2 * t)


def segment(keys, t):
    i = next((i for i in range(len(keys) - 1) if t < keys[i + 1][0]), len(keys) - 2)
    a, b = keys[i][0], keys[i + 1][0]
    return i, min(max((t - a) / (b - a), 0), 1)


class Clip:
    """right / left: [(t, position, rotation)]; parts: {name: [(t, pose, scale)]}, pose from world / hand / on / stick."""

    def __init__(self, seconds, right, left, parts, cam=lambda t: (0, 0, 0)):
        self.seconds, self.hands, self.parts, self.cam = seconds, {}, parts, cam
        for side, keys in (('right', right), ('left', left)):
            self.hands[side] = [(0, *OFF[side]), *keys, (1, *OFF[side])]

    def hand(self, side, t):
        """Position Catmull-Rom (rest where a key repeats), rotation slerp."""
        keys = self.hands[side]
        i, s = segment(keys, t)
        p = [np.array(k[1], float) for k in keys]
        span = keys[i + 1][0] - keys[i][0]

        def slope(k):
            if k in (0, len(keys) - 1) or np.allclose(p[k], p[k - 1]) or np.allclose(p[k], p[k + 1]):
                return np.zeros(3)
            return (p[k + 1] - p[k - 1]) / (keys[k + 1][0] - keys[k - 1][0]) * span
        a, b = p[i], p[i + 1]
        x = ((2 * s ** 3 - 3 * s * s + 1) * a + (s ** 3 - 2 * s * s + s) * slope(i)
             + (3 * s * s - 2 * s ** 3) * b + (s ** 3 - s * s) * slope(i + 1))
        return x, slerp(rot(*keys[i][2]), rot(*keys[i + 1][2]), ease(s))

    def part(self, name, t):
        keys = self.parts[name]
        if len(keys) == 1:
            return (*keys[0][1](self, t), keys[0][2])
        i, s = segment(keys, t)
        (p, r), (q, u) = keys[i][1](self, t), keys[i + 1][1](self, t)
        s = ease(s)
        return p + (q - p) * s, slerp(r, u, s), keys[i][2] + (keys[i + 1][2] - keys[i][2]) * s

    def bake(self):
        n = round(self.seconds * FPS) + 1
        out = {'fps': FPS, 'duration': self.seconds, 'frames': n}
        times = [i / (n - 1) for i in range(n)]
        for side in ('right', 'left'):
            out[side] = [[round(float(v), 4) for v in (*x, *quat(r @ NEUTRAL))] for x, r in (self.hand(side, t) for t in times)]
        for name in self.parts:
            out[name] = [[round(float(v), 4) for v in (*x, *quat(r), s)] for x, r, s in (self.part(name, t) for t in times)]
        out['cam'] = [[round(float(v), 3) for v in self.cam(t)] for t in times]
        return out


def world(x, r=(0, 0, 0)):
    return lambda c, t: (np.array(x, float), rot(*r))


def hand(side, x=GRIP, r=(0, 0, 0)):
    def pose(c, t):
        p, h = c.hand(side, t)
        return p + h @ np.array(x, float), h @ rot(*r)
    return pose


def on(part, x=(0, 0, 0), r=(0, 0, 0)):
    def pose(c, t):
        p, h, s = c.part(part, t)
        return p + h @ np.array(x, float) * s, h @ rot(*r)
    return pose


def stick(side, at, pose):
    """Rides hand `side` from where `pose` is at time `at`."""
    def follow(c, t):
        (x, r), (p, h), (q, g) = pose(c, at), c.hand(side, at), c.hand(side, t)
        return q + g @ h.T @ (x - p), g @ h.T @ r
    return follow


def pulse(t, at, width):
    return math.exp(-((t - at) / width) ** 2)


# ---------- left forearm held across the view: patient's limb for every limb treatment
ARM, ARM_ROT = np.array((0.07, -0.115, -0.50)), (0, -65, 0)
ALONG = np.array((math.sin(math.radians(65)), 0, -math.cos(math.radians(65))))
TOWARD = np.array((-ALONG[2], 0, ALONG[0]))
MID = ARM - 0.13 * ALONG
LIMB = (0, 25, 0)  # part x along the forearm


def limb(along=0.0, toward=0.0, up=0.0):
    return MID + along * ALONG + toward * TOWARD + np.array((0, up, 0))


def offer(a, b):
    return [(a, ARM, ARM_ROT), (b, ARM, ARM_ROT)]


# ---------- clips
def bandage():
    turns = [(0.24 + 0.46 * i / 16, limb(0.05 - 0.004 * i) + 0.115 * (math.cos(a) * TOWARD + math.sin(a) * np.array((0, 1, 0)))
              + np.array((0.095, 0, 0.02)), (0, 30, 0)) for i, a in ((i, math.radians(70 + 45 * i)) for i in range(17))]
    end = turns[-1][1]
    pat = limb(0.02, 0.05, 0.09) + np.array((0.03, 0, 0))
    grown = stick('left', 0.5, world(limb(), LIMB))
    return Clip(2.0, [*turns, (0.80, pat, (-25, 25, 0)), (0.86, pat - np.array((0, 0.03, 0)), (-25, 25, 0))], offer(0.18, 0.88), {
        'roll': [(0, hand('right', (-0.085, 0, 0.0), (0, -5, 0)), 1), (0.71, hand('right', (-0.085, 0, 0.0), (0, -5, 0)), 1), (0.75, hand('right', (-0.085, 0, 0.0), (0, -5, 0)), 0)],
        'wrap': [(0, grown, 0), (0.33, grown, 0), (0.36, grown, 0.9), (0.70, grown, 1.0)]})


def tourniquet():
    far, near = limb(0.27, 0, 0), limb(-0.02)
    grab = np.array((0.02, -0.01, 0.0)) + 0.125 * TOWARD
    twist = [(0.50 + 0.07 * i, near + grab, (0, 25, -70 if i % 2 else 25)) for i in range(6)]
    seat = stick('left', 0.45, world(near, LIMB))
    ring = [(0, stick('right', 0.18, world(far, LIMB)), 1.2), (0.18, world(far, LIMB), 1.2), (0.42, seat, 1.2), (0.50, seat, 1.12)]
    rod = lambda a: on('strap', (0, 0.004, 0.065), (0, 0, a))
    return Clip(1.5, [(0.18, far + grab, (0, 25, 0)), (0.42, near + grab, (0, 25, 0)), *twist], offer(0.16, 0.90), {
        'strap': ring, 'clip': [(0, on('strap', (0, -0.020, 0.059)), 1.15)],
        'windlass': [(0, rod(0), 1.15), (0.50, rod(0), 1.15), *((0.50 + 0.058 * i, rod(-90 * i), 1.15) for i in range(1, 7))]})


def splint():
    laid, r = limb(0, 0.052), (0, 25, -90)
    held = np.array((0.02, -0.055, 0.02))
    board = stick('left', 0.40, world(laid, r))
    straps = {}
    for name, y, t in (('strap_top', 0.12, 0.52), ('strap_bottom', -0.12, 0.68)):
        ring = on('board', (0, y, -0.026))
        straps[name] = [(0, ring, 0), (t, ring, 0), (t + 0.03, ring, 1.35), (t + 0.10, ring, 1.12)]
    pull = lambda a, up: limb(a, 0.07, up) + np.array((0.02, 0, 0.02))
    return Clip(3.0, [(0.18, laid + held + np.array((0.12, 0.02, 0.10)), (0, 25, 0)), (0.36, laid + held, (0, 25, 0)), (0.44, laid + held, (0, 25, 0)),
                      (0.53, pull(0.12, 0.05), (0, 30, 0)), (0.62, pull(0.12, -0.05), (0, 30, 0)),
                      (0.69, pull(-0.03, 0.04), (0, 30, 0)), (0.79, pull(-0.03, -0.05), (0, 30, 0))], offer(0.22, 0.88), {
        'board': [(0, stick('right', 0.40, world(laid, r)), 1), (0.40, board, 1)], **straps})


def sting(tip, cap_y, push):
    """Uncap, press `tip` (m below the item origin, unscaled) slantwise onto the forearm, hold, withdraw."""
    ready, lean = np.array((0.10, -0.05, -0.46)), (0, 0, -40)
    r = rot(*lean)
    touch = lambda gap: limb(-0.02, 0.01, 0.028) + r @ (np.array((0, tip * SLIM + gap, 0)) - np.array(HELD['right']))
    right = [(0.14, ready, (0, 5, 0)), (0.27, ready, (0, 5, 0)), (0.42, touch(0.05), lean), (0.50, touch(0), lean),
             (0.76, touch(0), lean), (0.86, touch(0.05), lean)]
    pinch = ready + np.array((-0.075, cap_y * SLIM - 0.045, 0.03))
    left = [(0.14, pinch, (10, -45, 0)), (0.18, pinch, (10, -45, 0)), (0.27, pinch + np.array((-0.10, -0.10, 0.02)), (0, -40, 0)), *offer(0.42, 0.82)]
    cap = on('body', (0, cap_y, 0))
    gone = stick('left', 0.18, cap)
    body = {'body': [(0, hand('right', HELD['right']), SLIM)],
            'cap': [(0, cap, SLIM), (0.18, cap, SLIM), (0.181, gone, SLIM), (0.32, gone, SLIM), (0.34, gone, 0)]}
    push = {name: [(t, pose, scale * SLIM) for t, pose, scale in keys] for name, keys in push.items()}
    return Clip(2.0, right, left, {**body, **push}, lambda t: (0, 1.2 * pulse(t, 0.51, 0.035), 0))


def syringe():
    rod, fluid = (lambda y: on('body', (0, y, 0))), on('body', (0, -0.029, 0))
    return sting(0.069, -0.036, {'plunger': [(0, rod(0.002), 1), (0.53, rod(0.002), 1), (0.73, rod(-0.026), 1)],
                                 'fluid': [(0, fluid, 1), (0.53, fluid, 1), (0.73, fluid, 0)]})


def injector():
    at = lambda y: on('body', (0, y, 0))
    return sting(0.060, -0.052, {'tip': [(0, at(-0.052), 1), (0.50, at(-0.052), 1), (0.52, at(-0.046), 1), (0.78, at(-0.046), 1), (0.82, at(-0.052), 1)],
                                 'button': [(0, at(0.047), 1), (0.52, at(0.047), 1), (0.55, at(0.042), 1)]})


def blood_bag():
    up = np.array((-0.16, 0.05, -0.56))
    hang = (0.085, 0.015, 0.0)
    side = up + np.array((0.175, -0.10, 0.04))
    squeeze = [(0.24 + 0.10 * i, side + np.array((-0.03 if i % 2 else 0, 0, 0)), (0, 45, 0)) for i in range(7)]
    bag = hand('left', hang, (0, 0, 0))
    return Clip(6.0, squeeze, [(0.12, up, (0, 0, 0)), (0.50, up + np.array((0, 0.008, 0)), (0, 0, 0)), (0.90, up, (0, 0, 0))], {
        'bag': [(0, bag, 1)], 'line': [(0, on('bag', (0.022, -0.180, 0)), 1)], 'needle': [(0, on('bag', (0, -0.352, 0)), 1)]})


def burn_ointment():
    ready, lean = np.array((0.10, -0.05, -0.46)), (0, 0, -35)
    r = rot(*lean)
    over = lambda a: limb(a, 0.0, 0.052) + r @ (np.array((0, 0.055 * SLIM, 0)) - np.array(HELD['right']))
    rub = [(0.42 + 0.09 * i, over(0.05 if i % 2 else -0.09), lean) for i in range(5)]
    pinch = ready + np.array((-0.075, -0.05 * SLIM - 0.045, 0.03))
    cap = gel = on('tube', (0, -0.046, 0))
    gone = stick('left', 0.16, cap)
    return Clip(3.0, [(0.12, ready, (0, 5, 0)), (0.24, ready, (0, 5, 0)), *rub],
                [(0.12, pinch, (10, -45, 0)), (0.16, pinch, (10, -45, 0)), (0.24, pinch + np.array((-0.10, -0.10, 0.02)), (0, -40, 0)), *offer(0.36, 0.86)], {
        'tube': [(0, hand('right', HELD['right']), SLIM)],
        'cap': [(0, cap, SLIM), (0.16, cap, SLIM), (0.161, gone, SLIM), (0.28, gone, SLIM), (0.30, gone, 0)],
        'gel': [(0, gel, 0), (0.38, gel, 0), (0.42, gel, SLIM), (0.78, gel, SLIM), (0.82, gel, 0)]})


def hemostatic():
    hold, press = np.array((-0.13, -0.10, -0.50)), np.array((0.03, -0.15, -0.52))
    pouch = hand('left', (0.105, 0.0, 0.0))
    top = hold + np.array((0.17, 0.06, 0.02))
    flap, gauze = on('pouch', (0, 0.058, 0)), on('pouch', (0, 0.040, 0))
    torn, pulled = stick('right', 0.20, flap), hand('right', (-0.05, -0.02, -0.01))
    push = [(0.64 + 0.08 * i, press + np.array((0, -0.025 if i % 2 else 0, 0)), (-35, 15, 0)) for i in range(4)]
    return Clip(2.5, [(0.15, top, (0, 35, 0)), (0.20, top, (0, 35, 0)), (0.28, top + np.array((0.10, 0.03, 0.02)), (0, 25, -20)),
                      (0.38, top, (0, 35, 0)), (0.42, top, (0, 35, 0)), (0.52, top + np.array((0.05, 0.05, 0)), (0, 30, 0)), *push],
                [(0.15, hold, (0, -10, 0)), (0.54, hold, (0, -10, 0)), (0.66, press + np.array((-0.10, 0.0, 0.02)), (-35, -20, 0)),
                 (0.88, press + np.array((-0.10, 0.0, 0.02)), (-35, -20, 0))], {
        'pouch': [(0, pouch, 1.2), (0.54, pouch, 1.2), (0.60, pouch, 0)],
        'flap': [(0, flap, 1.2), (0.20, flap, 1.2), (0.201, torn, 1.2), (0.29, torn, 1.2), (0.31, torn, 0)],
        'gauze': [(0, gauze, 1.14), (0.42, gauze, 1.14), (0.50, pulled, 1.2)]})


def painkillers():
    hold = np.array((-0.10, -0.08, -0.46))
    axis = hold + np.array(HELD['left'])
    top = axis + np.array((0.055, 0.027 * SLIM + 0.02, 0.01))
    palm = axis + np.array((0.10, -0.07, 0.01))
    mouth = np.array((0.02, -0.13, -0.12))
    bottle = hand('left', HELD['left'])
    cap = lambda a: on('bottle', (0, 0.027, 0), (0, a, 0))
    gone, pill = stick('right', 0.30, cap(120)), hand('right', (-0.05, 0.0, 0.02))
    tip = (0, -10, -100)
    return Clip(1.5, [(0.14, top, (0, 50, 0)), (0.30, top, (0, 25, 0)), (0.38, top + np.array((0.10, -0.04, 0.02)), (0, 25, 0)),
                      (0.48, palm, (0, 30, -90)), (0.62, palm, (0, 30, -90)), (0.76, mouth, (55, 25, -60)), (0.84, mouth, (60, 25, -60))],
                [(0.14, hold, (0, -10, 0)), (0.40, hold, (0, -10, 0)), (0.50, hold, tip), (0.60, hold, tip), (0.70, hold, (0, -10, 0))], {
        'bottle': [(0, bottle, SLIM)],
        'cap': [(0, cap(0), SLIM), (0.16, cap(0), SLIM), (0.30, cap(120), SLIM), (0.301, gone, SLIM), (0.38, gone, SLIM), (0.41, gone, 0)],
        'pill': [(0, pill, 0), (0.55, pill, 0), (0.58, pill, 1.8), (0.78, pill, 1.8), (0.80, pill, 0)]}, lambda t: (0, -5 * pulse(t, 0.82, 0.07), 0))


def medkit():
    rest, tilt = np.array((-0.01, -0.20, -0.56)), (22, 0, 0)
    r = rot(*tilt)
    at = lambda *p: rest + r @ np.array(p)
    left = at(-0.115, 0.0, 0.05)
    latch, back = at(0.03, 0.02, 0.125), at(0.03, 0.17, -0.03)
    dips = []
    for i, x in enumerate((-0.03, 0.06, -0.05)):
        dips += [(0.32 + 0.14 * i, at(x, 0.11, 0.07), (-20, 15, 0)), (0.38 + 0.14 * i, at(x, 0.045, 0.02), (-35, 15, 0))]
    case = stick('left', 0.5, world(rest, tilt))
    lid = lambda a: on('case', (0, 0, -0.073), (a, 0, 0))
    return Clip(9.0, [(0.09, latch, (0, 15, 0)), (0.12, latch, (0, 15, 0)), (0.21, back, (10, 15, 0)), *dips,
                      (0.78, back, (10, 15, 0)), (0.87, latch, (0, 15, 0)), (0.91, latch, (0, 15, 0))],
                [(0.08, left, (5, -25, 0)), (0.93, left, (5, -25, 0))], {
        'case': [(0, case, 1)], 'lid': [(0, lid(0), 1), (0.12, lid(0), 1), (0.22, lid(-108), 1), (0.77, lid(-108), 1), (0.87, lid(0), 1)]})


def suture_kit():
    rest = np.array((-0.11, -0.14, -0.50))
    tray = hand('left', (0.075, 0.03, -0.02), (-48, 10, 0))
    seat = on('tray', (0.012, 0.016, 0.006))
    held = hand('right', (-0.14, -0.02, -0.02), (0, 195, 15))
    pick = rest + np.array((0.115, 0.045, 0.02))
    work = np.array((0.10, -0.13, -0.50))
    stitch = [(0.34 + 0.07 * i, work + np.array(((0.03, 0.035, 0.02) if i % 2 else (-0.01, -0.015, -0.01))), (-15, 25, 25 if i % 2 else -20))
              for i in range(8)]
    jaw = lambda a: on('holder', (0, 0, 0), (0, 0, a))
    small = lambda x, y: on('tray', (x, y, 0.005))
    return Clip(3.0, [(0.14, pick, (-15, 35, 0)), (0.20, pick, (-15, 35, 0)), *stitch], [(0.12, rest, (0, -15, 0)), (0.88, rest, (0, -15, 0))], {
        'tray': [(0, tray, 1)], 'holder': [(0, seat, 1), (0.19, seat, 1), (0.25, held, 1.7)],
        'jaw': [(0, jaw(0), 1), (0.19, jaw(0), 1), (0.25, jaw(0), 1.7), *((0.34 + 0.07 * i, jaw(0 if i % 2 else -14), 1.7) for i in range(8))],
        'needle': [(0, small(-0.020, -0.022), 1)], 'thread': [(0, small(-0.030, -0.026), 1)]})


def resuscitate():
    down, beats = np.array((0.0, -0.14, -0.60)), 8
    pump = [(0.10 + 0.80 * i / (2 * beats), down - np.array((0, 0.055 if i % 2 else 0, 0))) for i in range(2 * beats + 1)]
    return Clip(4.0, [(t, x + np.array((0.015, 0.045, 0.02)), (-30, 6, 0)) for t, x in pump],
                [(t, x + np.array((-0.015, 0, 0)), (-30, -6, 0)) for t, x in pump], {},
                lambda t: (0, 0.9 * math.sin((t - 0.10) / 0.80 * beats * 2 * math.pi - math.pi / 2) + 0.9 if 0.10 < t < 0.90 else 0, 0))


CLIPS = (bandage, tourniquet, splint, syringe, injector, blood_bag, burn_ointment, hemostatic, painkillers, medkit, suture_kit, resuscitate)

if __name__ == '__main__':
    out = Path(sys.argv[1])
    for make in CLIPS:
        data = make().bake()
        (out / f'{make.__name__}.json').write_text(json.dumps(data, separators=(',', ':')))
        step = max(math.dist(a[:3], b[:3]) for s in ('right', 'left') for a, b in zip(data[s], data[s][1:]))
        print(f'{make.__name__:14} {data["frames"]:4} frames, fastest hand {step * FPS:.2f} m/s')
