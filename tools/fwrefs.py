#!/usr/bin/env python3
"""List framework classes the plugin references but does not define (miui.*, com.miui.*, com.xiaomi.* by default),
with every method and field reference. Use it to see exactly which members a missing class (e.g. miui.util.DeviceLevel) must provide.

  python3 tools/fwrefs.py MIUISystemUIPlugin.apk                       # summary of all matching classes
  python3 tools/fwrefs.py MIUISystemUIPlugin.apk miui.util.DeviceLevel  # members of one class (substring match)
  python3 tools/fwrefs.py MIUISystemUIPlugin.apk --json out.json         # machine-readable

Method refs carry no static/instance flag; decide that from how the real class is used (util classes are normally static).
"""
import json, re, sys, zipfile

def u(b, o, n): return int.from_bytes(b[o:o + n], 'little')

def uleb(b, o):
    r = s = 0
    while True:
        x = b[o]; o += 1; r |= (x & 0x7f) << s; s += 7
        if not x & 0x80: return r, o

def parse(b):
    so, to, po = u(b, 60, 4), u(b, 68, 4), u(b, 76, 4)
    fs, fo = u(b, 80, 4), u(b, 84, 4)
    ms, mo = u(b, 88, 4), u(b, 92, 4)
    cs, co = u(b, 96, 4), u(b, 100, 4)
    def string(i):
        off = u(b, so + 4 * i, 4); _, o = uleb(b, off); e = b.index(b'\0', o); return b[o:e].decode('utf8', 'replace')
    def typ(i): return string(u(b, to + 4 * i, 4))
    def proto(i):
        o = po + 12 * i; ret = typ(u(b, o + 4, 4)); p2 = u(b, o + 8, 4); ps = []
        if p2:
            n = u(b, p2, 4); ps = [typ(u(b, p2 + 4 + 2 * k, 2)) for k in range(n)]
        return "(" + "".join(ps) + ")" + ret
    methods = [(typ(u(b, mo + 8 * i, 2)), string(u(b, mo + 8 * i + 4, 4)), proto(u(b, mo + 8 * i + 2, 2))) for i in range(u(b, 88, 4))]
    fields = [(typ(u(b, fo + 8 * i, 2)), string(u(b, fo + 8 * i + 4, 4)), typ(u(b, fo + 8 * i + 2, 2))) for i in range(fs)]
    defined = [typ(u(b, co + 32 * i, 4)) for i in range(cs)]
    return methods, fields, defined

def load(apk):
    z = zipfile.ZipFile(apk); M = set(); F = set(); D = set()
    for n in z.namelist():
        if re.fullmatch(r'classes\d*\.dex', n):
            m, f, d = parse(z.read(n)); M.update(m); F.update(f); D.update(d)
    return M, F, D

PREFIXES = ("Lmiui/", "Lcom/miui/", "Lcom/xiaomi/", "Lcom/mi/", "Lmi/")

def collect(apk, prefixes=PREFIXES):
    M, F, D = load(apk)
    out = {}
    for c, n, p in M:
        if c.startswith(prefixes) and c not in D: out.setdefault(c, {"methods": [], "fields": []})["methods"].append([n, p])
    for c, n, t in F:
        if c.startswith(prefixes) and c not in D: out.setdefault(c, {"methods": [], "fields": []})["fields"].append([n, t])
    for v in out.values(): v["methods"].sort(); v["fields"].sort()
    return out

if __name__ == "__main__":
    a = sys.argv[1:]
    if not a: sys.exit(__doc__)
    apk = a[0]; rest = a[1:]
    data = collect(apk)
    if "--json" in rest:
        i = rest.index("--json"); json.dump(data, open(rest[i + 1], "w"), indent=1, sort_keys=True)
        print(len(data), "framework classes ->", rest[i + 1]); sys.exit()
    if rest:
        key = rest[0].replace(".", "/")
        for c in sorted(data):
            if key in c:
                print(c); [print("  field  ", n, t) for n, t in data[c]["fields"]]; [print("  method ", n, p) for n, p in data[c]["methods"]]
        sys.exit()
    for c in sorted(data):
        print("%3d m %3d f  %s" % (len(data[c]["methods"]), len(data[c]["fields"]), c[1:-1].replace('/', '.')))
    print(len(data), "referenced framework classes not defined in the plugin")
