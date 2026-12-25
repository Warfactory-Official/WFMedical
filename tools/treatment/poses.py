"""Treating body -> assets/wfmedical/animations/treat_{stand,lean,kneel}.glb (AHF pose sets; arms solved in code).

usage: poses.py <AHF stance.glb> <out dir>
"""
import json
import math
import struct
import sys
from pathlib import Path

import numpy as np

KNEEL_DROP = 0.233  # = MedicalPoses.KNEEL_DROP


def kneel(path):
    """Rest frame of AHF's `kneel` legs: {(node, path): value}."""
    b = Path(path).read_bytes()
    n = struct.unpack_from('<I', b, 12)[0]
    doc, data = json.loads(b[20:20 + n]), b[28 + n:]
    clip = next(a for a in doc['animations'] if a['name'] == 'kneel')
    out = {}
    for c in clip['channels']:
        acc = doc['accessors'][clip['samplers'][c['sampler']]['output']]
        view = doc['bufferViews'][acc['bufferView']]
        at = view.get('byteOffset', 0) + acc.get('byteOffset', 0)
        name = doc['nodes'][c['target']['node']]['name']
        if 'leg' in name or 'knee' in name:
            out[name, c['target']['path']] = struct.unpack_from('<4f' if acc['type'] == 'VEC4' else '<3f', data, at)
    return out


def write(path, clips):
    nodes, views, accessors, animations, blob = [], [], [], [], b''

    def accessor(rows, kind):
        nonlocal blob
        raw = np.array(rows, '<f4').tobytes()
        views.append({'buffer': 0, 'byteOffset': len(blob), 'byteLength': len(raw)})
        blob += raw
        accessors.append({'bufferView': len(views) - 1, 'componentType': 5126, 'count': len(rows), 'type': kind,
                          **({'min': [rows[0]], 'max': [rows[-1]]} if kind == 'SCALAR' else {})})
        return len(accessors) - 1
    for name, channels in clips.items():
        samplers, links = [], []
        for (node, target), value in channels.items():
            if node not in nodes:
                nodes.append(node)
            samplers.append({'input': accessor([0.0, 0.05], 'SCALAR'), 'interpolation': 'LINEAR',
                             'output': accessor([value, value], 'VEC4' if len(value) == 4 else 'VEC3')})
            links.append({'sampler': len(samplers) - 1, 'target': {'node': nodes.index(node), 'path': target}})
        animations.append({'name': name, 'samplers': samplers, 'channels': links, 'extras': {
            'ahf': {'loop': True, 'end_tick': 1, 'return_tick': 0, 'stride_rate': 1.0, 'fade_in': 8}}})
    doc = {'asset': {'version': '2.0'}, 'scene': 0, 'scenes': [{'nodes': list(range(len(nodes)))}],
           'nodes': [{'name': n} for n in nodes], 'animations': animations, 'accessors': accessors,
           'bufferViews': views, 'buffers': [{'byteLength': len(blob)}]}
    text = json.dumps(doc, separators=(',', ':')).encode()
    text += b' ' * (-len(text) % 4)
    path.write_bytes(struct.pack('<III', 0x46546C67, 2, 28 + len(text) + len(blob)) + struct.pack('<II', len(text), 0x4E4F534A)
                     + text + struct.pack('<II', len(blob), 0x004E4942) + blob)


def waist(deg):
    a = math.radians(deg) / 2
    return {('waist', 'rotation'): (math.sin(a), 0.0, 0.0, math.cos(a))}


out = Path(sys.argv[2])
write(out / 'treat_stand.glb', {'hold_upper': waist(12)})
write(out / 'treat_lean.glb', {'hold_upper': waist(42)})
write(out / 'treat_kneel.glb', {'hold_upper': waist(28), 'hold_lower': {('body', 'translation'): (0.0, KNEEL_DROP, 0.0), **kneel(sys.argv[1])}})
