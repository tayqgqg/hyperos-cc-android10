import json, re, os, sys
ROOT=os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC=os.path.join(ROOT,"host-interfaces/src")
PKGS=("controlcenter","qs","settings","shade","dump","statusbar")
surf=json.load(open(os.path.join(ROOT,"data/host_surface.json")))
# also include implemented-but-never-called types
extra=["controlcenter/ControlCenterPlugin","controlcenter/ControlCenterContent","controlcenter/ToggleSliderBase","dump/Dumpable",
       "shade/PanelExpandController","shade/ShadeHeader","qs/MiuiQSHost","settings/IUserTracker","settings/SuperSaveModeController",
       "shade/ShadeSwitchController","shade/ShadeHeaderController","statusbar/MiuiSecurityController","controlcenter/ControlCenterHeader",
       "controlcenter/ControlCenterSecondary","controlcenter/BrightnessControllerBase","dump/PluginDumpManager"]
base="com/android/systemui/plugins/miui/"
classes={}   # internal name -> set(methods)
for o in surf:
    c=o["class"][1:-1]
    if c.startswith(base) and c[len(base):].split("/")[0] in PKGS and "dynamicisland" not in c:
        classes.setdefault(c,set()).update(map(tuple,o["methods"]))
for e in extra: classes.setdefault(base+e,set())
# add nested parents
for c in list(classes):
    if "$" in c: classes.setdefault(c.split("$")[0],set())
def referenced():
    out=set()
    for ms in classes.values():
        for (n,p) in ms:
            for t in re.findall(r'L([^;]+);',p):
                if t.startswith(base): out.add(t)
    return out
for t in referenced():
    classes.setdefault(t,set())
    if "$" in t: classes.setdefault(t.split("$")[0],set())
def jt(d,known):
    arr=0
    while d.startswith("["): arr+=1; d=d[1:]
    m={"V":"void","I":"int","J":"long","Z":"boolean","B":"byte","C":"char","S":"short","F":"float","D":"double"}
    if d in m: t=m[d]
    else:
        n=d[1:-1]
        t=n.replace("/",".").replace("$",".")
    return t+"[]"*arr
def parse_proto(p):
    args=re.findall(r'\[*(?:[VIJZBCSFD]|L[^;]+;)',p[1:p.index(")")]); ret=p[p.index(")")+1:]
    return args,ret
byouter={}
for c in sorted(classes): 
    outer=c.split("$")[0]; byouter.setdefault(outer,{})[c]=classes[c]
def body(c,methods,indent):
    s=[]; seen=set()
    for (n,p) in sorted(methods):
        if n in("<init>","<clinit>"): continue
        args,ret=parse_proto(p)
        sig=f"{jt(ret,0)} {n}("+", ".join(f"{jt(a,0)} p{i}" for i,a in enumerate(args))+");"
        if sig in seen: continue
        seen.add(sig); s.append(indent+"    "+sig)
    return s
n_files=0;n_methods=0
for outer,group in byouter.items():
    pkg=os.path.dirname(outer).replace("/","."); name=os.path.basename(outer)
    lines=[f"package {pkg};","","// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;",
           "// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.","",f"public interface {name} {{"]
    lines+=body(outer,group.get(outer,set()),"")
    for c,ms in sorted(group.items()):
        if c==outer: continue
        nn=c.split("$",1)[1].replace("$",".")
        lines.append(f"    interface {nn.split('.')[-1]} {{"); lines+=body(c,ms,"    "); lines.append("    }")
        n_methods+=len(ms)
    n_methods+=len(group.get(outer,set()))
    lines.append("}")
    path=os.path.join(SRC,outer+".java"); os.makedirs(os.path.dirname(path),exist_ok=True)
    if os.path.exists(path) and "INFERRED" in open(path).read(): print("keep hand-completed:",path); continue
    open(path,"w").write("\n".join(lines)+"\n"); n_files+=1
print(n_files,"stub files,",n_methods,"method signatures")
