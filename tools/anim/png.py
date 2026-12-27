import zlib,struct
def read(p):
    d=open(p,'rb').read(); i=8; idat=b''; w=h=0
    while i<len(d):
        n,t=struct.unpack('>I4s',d[i:i+8]); c=d[i+8:i+8+n]; i+=12+n
        if t==b'IHDR': w,h,bd,ct=struct.unpack('>IIBB',c[:10])
        if t==b'IDAT': idat+=c
        if t==b'PLTE': pal=c
    raw=zlib.decompress(idat); bpp={6:4,2:3,0:1,4:2}.get(ct)
    if bpp is None or bd!=8: raise Exception(f'unsupported ct={ct} bd={bd}')
    st=w*bpp; rows=[]; prev=bytearray(st); pos=0
    for y in range(h):
        f=raw[pos]; line=bytearray(raw[pos+1:pos+1+st]); pos+=1+st
        for x in range(st):
            a=line[x-bpp] if x>=bpp else 0; b=prev[x]; c2=prev[x-bpp] if x>=bpp else 0
            if f==1: line[x]=(line[x]+a)&255
            elif f==2: line[x]=(line[x]+b)&255
            elif f==3: line[x]=(line[x]+(a+b)//2)&255
            elif f==4:
                pa=abs(b-c2);pb=abs(a-c2);pc=abs(a+b-2*c2)
                pr=a if pa<=pb and pa<=pc else (b if pb<=pc else c2)
                line[x]=(line[x]+pr)&255
        rows.append(bytes(line)); prev=line
    px=[[tuple(r[x*bpp:(x+1)*bpp]) for x in range(w)] for r in rows]
    return w,h,ct,px
def write(p,w,h,px):
    raw=b''.join(b'\x00'+bytes(v for q in row for v in q) for row in px)
    def ch(t,d): c=struct.pack('>I',len(d))+t+d; return c+struct.pack('>I',zlib.crc32(t+d)&0xffffffff)
    open(p,'wb').write(b'\x89PNG\r\n\x1a\n'+ch(b'IHDR',struct.pack('>IIBBBBB',w,h,8,6,0,0,0))+ch(b'IDAT',zlib.compress(raw))+ch(b'IEND',b''))
