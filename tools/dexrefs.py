import struct, sys, zipfile, re, json
def u(b,o,n): return int.from_bytes(b[o:o+n],'little')
def uleb(b,o):
    r=0;s=0
    while True:
        x=b[o];o+=1;r|=(x&0x7f)<<s;s+=7
        if not x&0x80:return r,o
def parse(b):
    ss,so=u(b,56,4),u(b,60,4); ts,to=u(b,64,4),u(b,68,4); ps,po=u(b,72,4),u(b,76,4)
    ms,mo=u(b,88,4),u(b,92,4); cs,co=u(b,96,4),u(b,100,4)
    def string(i):
        off=u(b,so+4*i,4); _,o=uleb(b,off); e=b.index(b'\0',o); return b[o:e].decode('utf8','replace')
    def typ(i): return string(u(b,to+4*i,4))
    def proto(i):
        o=po+12*i; ret=typ(u(b,o+4,4)); po2=u(b,o+8,4); ps_=[]
        if po2:
            n=u(b,po2,4); ps_=[typ(u(b,po2+4+2*k,2)) for k in range(n)]
        return "("+"".join(ps_)+")"+ret
    methods=[(typ(u(b,mo+8*i,2)),string(u(b,mo+8*i+4,4)),proto(u(b,mo+8*i+2,2))) for i in range(ms)]
    defined=[typ(u(b,co+32*i,4)) for i in range(cs)]
    return methods,defined
def load(apk):
    z=zipfile.ZipFile(apk); M=set(); D=set()
    for n in z.namelist():
        if re.fullmatch(r'classes\d*\.dex',n):
            m,d=parse(z.read(n)); M.update(m); D.update(d)
    return M,D
if __name__=="__main__":
    M,D=load(sys.argv[1])
    json.dump({"methods":sorted(M),"defined":sorted(D)},open(sys.argv[2],"w"))
    print(len(M),"method refs;",len(D),"defined classes")
