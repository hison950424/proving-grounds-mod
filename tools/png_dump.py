import zipfile,zlib,struct,sys
def png(data):
    p=8;idat=b'';w=h=ct=0
    while p<len(data):
        l,t=struct.unpack('>I4s',data[p:p+8]);d=data[p+8:p+8+l];p+=12+l
        if t==b'IHDR': w,h,bd,ct=struct.unpack('>IIBB',d[:10])
        elif t==b'IDAT': idat+=d
        elif t==b'PLTE': pal=d
        elif t==b'tRNS': trns=d
    raw=zlib.decompress(idat);bpp={6:4,2:3,0:1,4:2,3:1}[ct];st=w*bpp;rows=[];prev=bytearray(st);i=0
    for y in range(h):
        f=raw[i];line=bytearray(raw[i+1:i+1+st]);i+=1+st
        for x in range(st):
            a=line[x-bpp] if x>=bpp else 0;b=prev[x];c=prev[x-bpp] if x>=bpp else 0
            if f==1:line[x]=(line[x]+a)&255
            elif f==2:line[x]=(line[x]+b)&255
            elif f==3:line[x]=(line[x]+(a+b)//2)&255
            elif f==4:
                pa=abs(b-c);pb=abs(a-c);pc=abs(a+b-2*c);pr=a if pa<=pb and pa<=pc else (b if pb<=pc else c);line[x]=(line[x]+pr)&255
        rows.append(line);prev=line
    return w,h,ct,rows,(pal if ct==3 else None),(trns if ct==3 and 'trns' in dir() else None)
if __name__=='__main__':
    z=zipfile.ZipFile('C:/Users/assas/.gradle/caches/forge_gradle/minecraft_repo/versions/1.20.1/client-extra.jar')
    for n in sorted(x for x in z.namelist() if 'textures/block/' in x and x.endswith('.png') and ('door' in x or 'trapdoor' in x)):
        print(n.split('/')[-1],png(z.read(n))[:3])
