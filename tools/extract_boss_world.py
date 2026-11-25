"""Cuts the F7/M7 boss arena out of a downloaded world and writes it as region files the mod bundles.

usage: python -I tools/extract_boss_world.py Examples/Data/p3sim.net src/main/resources/data/dungeonsim/boss/region

Only the chunks of the boss arena are kept (blocks x -16..143, z -16..159: the arena is x -8..134, z -8..147),
at their original coordinates, so everything lines up with Hypixel. Chunk data is copied byte for byte.
DungeonSim drops these files into a new dungeon world before it loads (see BossWorld.kt).
"""
import os, struct, sys

SRC, OUT = sys.argv[1], sys.argv[2]
CX = range(-1, 9)    # chunk x
CZ = range(-1, 10)   # chunk z

src_dir = os.path.join(SRC, 'dimensions', 'minecraft', 'overworld', 'region')
if not os.path.isdir(src_dir):
    src_dir = os.path.join(SRC, 'region')  # pre-26.1 world layout
os.makedirs(OUT, exist_ok=True)

total = 0
for rx in sorted({cx >> 5 for cx in CX}):
    for rz in sorted({cz >> 5 for cz in CZ}):
        name = 'r.%d.%d.mca' % (rx, rz)
        path = os.path.join(src_dir, name)
        if not os.path.exists(path):
            continue
        with open(path, 'rb') as f:
            data = f.read()
        locations = bytearray(4096)
        timestamps = bytearray(4096)
        body = bytearray()
        kept = 0
        for i in range(1024):
            cx, cz = rx * 32 + (i & 31), rz * 32 + (i >> 5)
            if cx not in CX or cz not in CZ:
                continue
            off = struct.unpack('>I', data[i * 4:i * 4 + 4])[0]
            if off == 0:
                continue
            start = (off >> 8) * 4096
            length = struct.unpack('>I', data[start:start + 4])[0]
            if data[start + 4] & 0x80:
                raise SystemExit('%s: chunk %d,%d is stored in an external .mcc file, which this tool does not copy' % (name, cx, cz))
            chunk = data[start:start + 4 + length]
            sectors = (len(chunk) + 4095) // 4096
            struct.pack_into('>I', locations, i * 4, ((2 + len(body) // 4096) << 8) | sectors)
            timestamps[i * 4:i * 4 + 4] = data[4096 + i * 4:4096 + i * 4 + 4]
            body += chunk + bytes(sectors * 4096 - len(chunk))
            kept += 1
        if kept == 0:
            continue
        with open(os.path.join(OUT, name), 'wb') as f:
            f.write(locations + timestamps + body)
        total += kept
        print('%s: %d chunks, %d KB' % (name, kept, (8192 + len(body)) // 1024))
print('%d chunks written to %s' % (total, OUT))
