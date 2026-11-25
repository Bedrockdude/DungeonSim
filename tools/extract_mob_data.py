"""Extracts per-room mob spawns and per-mob appearance from recorded Hypixel runs.

usage: python -I tools/extract_mob_data.py Examples/DungeonData-main/room_data src/main/resources/data/dungeonsim Examples/Data/*.json

Room name + rotation are found by matching each recorded 32x32 cell against every room template; mob names and
stars come from the armor stand above each mob. Only each room's first batch of mobs is kept (later ones are summons).
"""
import sys, json, base64, gzip, re, os, glob, collections
import numpy as np

sys.stdout.reconfigure(encoding='utf-8')
ROOM_DIR, OUT = sys.argv[1], sys.argv[2]
RUNS = sys.argv[3:]
ORIGIN = -200
MODIFIERS = {'Speedy', 'Healthy', 'Stormy', 'Fortified', 'Flaming', 'Healing', 'Golden', 'Boomer', 'Stealthy', 'Super'}
# "Super" is a modifier only when the rest is a real mob ("Super Archer"/"Super Tank Zombie" are mobs themselves).
NOT_MOBS = {'minecraft:armor_stand', 'minecraft:item', 'minecraft:item_frame', 'minecraft:wither_skull', 'minecraft:arrow',
            'minecraft:minecart', 'minecraft:item_display', 'minecraft:block_display', 'minecraft:fishing_bobber',
            'minecraft:experience_orb', 'minecraft:text_display', 'minecraft:falling_block', 'minecraft:bat',
            'minecraft:snowball', 'minecraft:fireball', 'minecraft:small_fireball', 'minecraft:lightning_bolt'}


def load_rooms():
    rooms = []
    for f in glob.glob(os.path.join(ROOM_DIR, '*.json')):
        d = json.load(open(f, encoding='utf-8'))
        if d['type'] in ('entrance',):
            pass
        hx = d['block_data']
        arr = np.frombuffer(bytes.fromhex(hx), dtype='>u2').astype(np.int32)
        n = len(arr) // (d['width'] * d['length']); d['height'] = n; occ = (arr[:n * d['width'] * d['length']] != 0).reshape(n, d['length'], d['width'])  # y, z, x
        rooms.append(dict(name=d['name'], shape=d['shape'], type=d['type'], bottom=d['bottom'], w=d['width'], l=d['length'],
                          h=d['height'], occ=occ))
    return rooms


def unrotate(rot, x, z):
    return {0: (x, z), 1: (z, -x), 2: (-x, -z), 3: (-z, x)}[rot]


def corner(rot, mcx, mcz, w, l):
    x = mcx * 32 + ORIGIN; z = mcz * 32 + ORIGIN
    cx = {0: x, 3: x, 1: x + l - 1, 2: x + w - 1}[rot]
    cz = {0: z, 1: z, 2: z + l - 1, 3: z + w - 1}[rot]
    return cx, cz


def decode_cell(r):
    raw = gzip.decompress(base64.b64decode(r['blocks']))
    out = []; i = 0; n = len(raw)
    vals = np.empty(len(raw), dtype=np.int32); k = 0
    while i < n:
        v = 0; s = 0
        while True:
            c = raw[i]; i += 1; v |= (c & 127) << s; s += 7
            if c < 128: break
        vals[k] = v; k += 1
    pal = r['palette']
    air = np.array([p.startswith('minecraft:air') or p.startswith('minecraft:cave_air') for p in pal])
    h = k // (r['size'] * r['size'])
    occ = np.zeros((256, 32, 32), dtype=bool)
    occ[r['minY']:r['minY'] + h, :r['size'], :r['size']] = ~air[vals[:k].reshape(h, r['size'], r['size'])]  # y, z, x
    return occ


rng = np.random.default_rng(1)


def match_cell(rooms, cell, occ):
    """Best (room, rot, cornerX, cornerZ) for one recorded 32x32 cell."""
    cx, cz = cell % 6, cell // 6
    ys = rng.integers(60, 100, 3000); zs = rng.integers(0, 31, 3000); xs = rng.integers(0, 31, 3000)
    rec = occ[ys, zs, xs]
    wx = cx * 32 + ORIGIN + xs; wz = cz * 32 + ORIGIN + zs
    best = (-1, None)
    for R in rooms:
        for rot in range(4):
            for i in range(4):
                for j in range(4):
                    ox, oz = corner(rot, cx - i, cz - j, R['w'], R['l'])
                    lx, lz = unrotate(rot, wx - ox, wz - oz)
                    ly = ys - R['bottom']
                    inside = (lx >= 0) & (lx < R['w']) & (lz >= 0) & (lz < R['l'])
                    if inside.mean() < 0.95: continue
                    iny = inside & (ly >= 0) & (ly < R['h'])
                    tmpl = np.zeros_like(rec)
                    tmpl[iny] = R['occ'][ly[iny], lz[iny], lx[iny]]
                    score = (tmpl == rec)[inside].mean()
                    if score > best[0]: best = (score, (R, rot, ox, oz))
    return best


def clean_name(text):
    t = text.strip()
    if '❤' not in t: return None, None
    starred = '✯' in t
    if '[Lv' in t: return None, None  # summons (Undead Skeleton, Skeletor Prime), not room mobs
    t = t.replace('✯', '').strip()
    t = re.sub(r'\s+[\d.,]+[kMB]?(/[\d.,]+[kMB]?)?❤.*$', '', t).strip()
    t = re.sub(r"[^A-Za-z0-9 .'\-]", ' ', t)
    words = t.split()
    while len(words) > 1 and words[0] in MODIFIERS and ' '.join(words[1:]) not in ('Archer', 'Tank Zombie'):
        words = words[1:]
    return ' '.join(words), starred


def simplify_item(it):
    if not it: return None
    full = it.get('full', it)
    comps = full.get('components', {})
    o = {'id': full['id']}
    if 'minecraft:dyed_color' in comps: o['color'] = comps['minecraft:dyed_color']
    prof = comps.get('minecraft:profile')
    if prof:
        for p in prof.get('properties', []):
            if p.get('name') == 'textures': o['texture'] = p['value']
    if 'minecraft:enchantment_glint_override' in comps or comps.get('minecraft:enchantments'): o['glint'] = True
    return o


ROOM_MOBS = {'Crypt Lurker', 'Crypt Dreadlord', 'Crypt Souleater', 'Zombie Grunt', 'Zombie Soldier', 'Zombie Knight',
             'Zombie Commander', 'Zombie Lord', 'Tank Zombie', 'Super Tank Zombie', 'Skeleton Grunt', 'Skeleton Soldier',
             'Skeleton Master', 'Skeleton Lord', 'Skeletor', 'Sniper', 'Super Archer', 'Withermancer', 'Lonely Spider',
             'Cellar Spider', 'Fels', 'Deathmite', 'Lost Adventurer', 'Frozen Adventurer', 'Angry Archaeologist',
             'Shadow Assassin', 'King Midas'}
rooms = load_rooms()
print('room templates', len(rooms))
spawns = collections.defaultdict(lambda: collections.defaultdict(dict))  # room -> run -> key -> spawn
looks = collections.defaultdict(collections.Counter)
look_store = {}
unmatched = collections.Counter()
crypts = collections.defaultdict(dict)  # room -> json(block list) -> None (insertion-ordered set)

for run in RUNS:
    d = json.load(open(run, encoding='utf-8'))
    cells = {}
    for r in d['rooms']:
        score, m = match_cell(rooms, r['cell'], decode_cell(r))
        cells[r['cell']] = m if score > 0.9 else None
        print(f"  {os.path.basename(run)} cell {r['cell']:2}: {m[0]['name'] if m else '-':20} rot {m[1] if m else '-'} score {score:.3f}")
    # Crypts: the slab-topped stair tombs a Superboom blows up (the tab's Crypts count goes up right after).
    # Breakable walls (cracked bricks) and anything else caught in the blast are left out.
    for e in d['events']:
        if e['type'] != 'superboom': continue
        tomb = {tuple(x['p']) for x in e['removed'] if x['block'].startswith(('minecraft:smooth_stone_slab', 'minecraft:stone_brick_stairs'))}
        while tomb:
            group = set(); todo = [tomb.pop()]
            while todo:
                p = todo.pop(); group.add(p)
                for q in [q for q in tomb if max(abs(q[i] - p[i]) for i in range(3)) <= 1]: tomb.discard(q); todo.append(q)
            bx, by, bz = min(group)
            m = cells.get(((bz - ORIGIN) // 32) * 6 + (bx - ORIGIN) // 32)
            if not m or len(group) < 6: continue
            R, rot, ox, oz = m
            local = sorted([*unrotate(rot, x - ox, z - oz), y] for x, y, z in group)
            crypts[R['name']][json.dumps([[x, y, z] for x, z, y in local])] = None
    ents = {}; pos = {}; first = {}; names = {}; equip = collections.defaultdict(dict)
    stand_of = {}
    for e in d['events']:
        t = e['type']
        if t == 'entity_spawn':
            x = e['e']; ents[x['id']] = x; pos[x['id']] = x['p']
            first.setdefault(x['id'], (x['p'], x['yaw'], e['t']))
            for k, v in (x.get('equipment') or {}).items(): equip[x['id']][k] = v
        elif t == 'entity_move':
            pos[e['id']] = e['p']
        elif t == 'entity_equipment':
            for k, v in e['equipment'].items(): equip[e['id']][k] = v
        elif t == 'entity_name':
            sid = e['id']
            if sid not in ents or ents[sid]['type'] != 'minecraft:armor_stand': continue
            nm, starred = clean_name(e.get('text', ''))
            if not nm: continue
            if sid in stand_of:
                if starred: names[stand_of[sid]] = (names[stand_of[sid]][0], True)
                continue
            sp = pos.get(sid)
            # Name stand sits right above its mob (Hypixel stand ids are mob id + 1..3 too)
            best = None
            for mid in (sid - 1, sid - 2, sid - 3):
                if mid in ents and ents[mid]['type'] not in NOT_MOBS and mid not in names:
                    mp = pos.get(mid)
                    if mp and abs(mp[0] - sp[0]) < 1.5 and abs(mp[2] - sp[2]) < 1.5 and -1 < sp[1] - mp[1] < 4:
                        best = mid; break
            if best is None:
                for mid, x in ents.items():
                    if x['type'] in NOT_MOBS or mid in names: continue
                    mp = pos.get(mid)
                    if mp and abs(mp[0] - sp[0]) < 0.8 and abs(mp[2] - sp[2]) < 0.8 and -1 < sp[1] - mp[1] < 4:
                        best = mid; break
            if best is not None: names[best] = (nm, starred); stand_of[sid] = best
    room_first = {}
    for mid in names:
        p0 = first[mid]
        c = ((int(np.floor(p0[0][2])) - ORIGIN) // 32) * 6 + (int(np.floor(p0[0][0])) - ORIGIN) // 32
        m = cells.get(c)
        if m: room_first[m[0]['name']] = min(room_first.get(m[0]['name'], 1e9), p0[2])
    for mid, (nm, starred) in names.items():
        if nm not in ROOM_MOBS: continue
        x = ents[mid]
        eq = {k: simplify_item(v) for k, v in equip[mid].items() if v}
        if x['type'] in NOT_MOBS: continue
        look = {'entity': x['type'], 'baby': x.get('baby', False), 'invisible': x.get('invisible', False),
                'equipment': {k: v for k, v in eq.items() if v}}
        key = json.dumps(look, sort_keys=True)
        looks[nm][key] += 1; look_store[key] = look
        (px, py, pz), yaw, t0 = first[mid]
        bx, by, bz = int(np.floor(px)), int(np.floor(py + 0.01)), int(np.floor(pz))
        cell = ((bz - ORIGIN) // 32) * 6 + (bx - ORIGIN) // 32
        m = cells.get(cell)
        if not m: unmatched[nm] += 1; continue
        R, rot, ox, oz = m
        lx, lz = unrotate(rot, bx - ox, bz - oz)
        if R['type'] in ('blood',) or t0 > room_first[R['name']] + 40: continue
        k = (lx, by, lz)
        # Hypixel rolls each room's mobs fresh every run, so every run is kept as its own set (merging runs would
        # stack two rolls into one room).
        prev = spawns[R['name']][run].get(k)
        if not prev or (starred and not prev['starred']):
            spawns[R['name']][run][k] = {'x': lx, 'y': by, 'z': lz, 'mob': nm, 'starred': starred,
                                    'yaw': round((yaw - [0, 90, 180, 270][rot]) % 360, 1)}

appearance = {}
for nm, c in looks.items():
    key, n = c.most_common(1)[0]
    appearance[nm] = dict(look_store[key], seen=sum(c.values()), variants=len(c))
for runs in spawns.values():
    for v in runs.values():
        # The recording only saw this room's late unstarred mobs (teammates had already killed the starred ones).
        if not any(x['starred'] for x in v.values()):
            for x in v.values(): x['starred'] = True
# room -> list of sets, one per recorded run; the mod picks one at random.
out_spawns = {r: [sorted(v.values(), key=lambda s: (s['x'], s['z'], s['y'])) for v in runs.values()] for r, runs in sorted(spawns.items())}
json.dump(out_spawns, open(os.path.join(OUT, 'mob_spawns.json'), 'w', encoding='utf-8'), indent=1, ensure_ascii=False)
json.dump({r: [json.loads(k) for k in v] for r, v in sorted(crypts.items())}, open(os.path.join(OUT, 'crypts.json'), 'w', encoding='utf-8'))
json.dump(appearance, open(os.path.join(OUT, 'mob_appearance.json'), 'w', encoding='utf-8'), indent=1, ensure_ascii=False)
print('rooms with spawns', len(out_spawns), 'sets', sum(len(v) for v in out_spawns.values()))
print('unmatched', dict(unmatched))
print('crypts', {r: len(v) for r, v in crypts.items()})
for nm, a in sorted(appearance.items()):
    print(f"{nm:28} {a['entity'][10:]:16} seen {a['seen']:3} var {a['variants']}  " +
          ' '.join(f"{k}={v['id'][10:]}{'#%06x' % v['color'] if 'color' in v else ''}{'+skin' if 'texture' in v else ''}" for k, v in a['equipment'].items()))

