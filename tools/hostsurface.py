import sys, os, zipfile, re, json
ROOT=os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from dexrefs import u, uleb
def parse_defs(b):
    ss,so=u(b,56,4),u(b,60,4); ts,to=u(b,64,4),u(b,68,4); ps,po=u(b,72,4),u(b,76,4)
    ms,mo=u(b,88,4),u(b,92,4); cs,co=u(b,96,4),u(b,100,4)
    def string(i):
        off=u(b,so+4*i,4); _,o=uleb(b,off); e=b.index(b'\0',o); return b[o:e].decode('utf8','replace')
    def typ(i): return string(u(b,to+4*i,4))
    def proto(i):
        o=po+12*i; ret=typ(u(b,o+4,4)); p2=u(b,o+8,4); l=[]
        if p2: n=u(b,p2,4); l=[typ(u(b,p2+4+2*k,2)) for k in range(n)]
        return "("+"".join(l)+")"+ret
    def meth(i): return (typ(u(b,mo+8*i,2)),string(u(b,mo+8*i+4,4)),proto(u(b,mo+8*i+2,2)))
    defs={}
    for i in range(cs):
        o=co+32*i; cn=typ(u(b,o,4)); acc=u(b,o+4,4); sup=u(b,o+8,4); sup=typ(sup) if sup!=0xffffffff else None
        io=u(b,o+12,4); ifs=[]
        if io: n=u(b,io,4); ifs=[typ(u(b,io+4+2*k,2)) for k in range(n)]
        cd=u(b,o+24,4); methods=set()
        if cd:
            p=cd; sf,p=uleb(b,p); inf,p=uleb(b,p); dm,p=uleb(b,p); vm,p=uleb(b,p)
            for _ in range(sf+inf): _,p=uleb(b,p); _,p=uleb(b,p)
            for cnt in (dm,vm):
                idx=0
                for _ in range(cnt):
                    d,p=uleb(b,p); _,p=uleb(b,p); _,p=uleb(b,p); idx+=d
                    methods.add(meth(idx)[1:])
        defs[cn]={"acc":acc,"super":sup,"ifaces":ifs,"methods":methods}
    return defs
def load_defs(apk):
    z=zipfile.ZipFile(apk); D={}
    for n in z.namelist():
        if re.fullmatch(r'classes\d*\.dex',n): D.update(parse_defs(z.read(n)))
    return D
if __name__=="__main__":
    pl=load_defs(os.path.join(ROOT,"inputs/MIUISystemUIPlugin.apk"))
    host=load_defs(os.path.join(ROOT,"inputs/MiuiSystemUI.apk"))
    refs=json.load(open(os.path.join(ROOT,"data/plugin_refs.json")))["methods"]
    need={}
    for c,m,p in refs:
        if (c.startswith("Lcom/android/systemui/") or c.startswith("Lmiui/systemui/")) and c not in pl:
            need.setdefault(c,set()).add((m,p))
    out=[]
    for c,ms in sorted(need.items()):
        h=host.get(c); present=h is not None
        miss=[x for x in ms if not (present and x in h["methods"])]
        out.append({"class":c,"iface_of_plugin":any(c in v["ifaces"] for v in pl.values()),"in_host":present,"refs":len(ms),"missing":len(miss),"methods":sorted(ms)})
    json.dump(out,open(os.path.join(ROOT,"data/host_surface.json"),"w"),indent=1)
    tot=len(out); inh=sum(1 for o in out if o["in_host"]); full=sum(1 for o in out if o["in_host"] and o["missing"]==0)
    print("classes host-provided & referenced:",tot,"| present in Android10 host:",inh,"| fully matching:",full)
    print("method refs total:",sum(o["refs"] for o in out),"| missing:",sum(o["missing"] for o in out))
    print("\nNot in host (top by refs):")
    for o in sorted([o for o in out if not o["in_host"]],key=lambda o:-o["refs"])[:45]:
        print(f'  {o["refs"]:3d}  {o["class"][1:-1].replace("/",".")}{"  [plugin implements]" if o["iface_of_plugin"] else ""}')
