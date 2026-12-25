# Treatment animation

- 1P: clips `tools/treatment/clips.py <assets/wfmedical/treatment>`. Kind from the main-hand item, not the packet: treatment started from another slot => wrong / vanilla hands, and 3P draws the main-hand item. TODO item id in `ActiveTreatmentPacket`.
- 3P: body `tools/treatment/poses.py <AHF stance.glb> <assets/wfmedical/animations>`; hands `TreatmentReach`, no clip.
- Kneel or stand fixed at treatment start: patient downed / revived meanwhile => body keeps its pose. Patient out of arm's reach => arms straight towards the limb.
- Models: `tools/treatment/{labels,models}.py`. `tourniquet_worn` life size on the body, others 1.25x in hand.
