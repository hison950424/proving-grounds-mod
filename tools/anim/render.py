import numpy as np, math, runpy, sys
sys.path.insert(0,'.')
import png
ns=runpy.run_path('arms.py',init_globals={'WRITE':False})
M=ns['M'];right=ns['right'];left=ns['left'];SR=ns['SR'];SL=ns['SL'];A=ns['A_'];CAM_Y=ns['CAM_Y'];CAM_Z=ns['CAM_Z'];SC=ns['SC'];L=ns['L']
euler=ns['euler']
W,H=640,360; F=2.2
def interp(v,t):
    if isinstance(v,list): return np.array(v,float)
    ks=sorted((float(k),np.array(x,float)) for k,x in v.items())
    if t<=ks[0][0]: return ks[0][1]
    for (t0,a),(t1,b) in zip(ks,ks[1:]):
        if t<=t1: return a+(b-a)*(t-t0)/(t1-t0)
    return ks[-1][1]
def proj(p):
    dep=CAM_Z-p[2]
    if dep<0.5: dep=0.5
    return (W/2+(10-p[0])/dep*F*H/2, H/2-(p[1]-CAM_Y)/dep*F*H/2, dep)
def box(c,axes,half,col):
    pts=[]
    for sx in (-1,1):
        for sy in (-1,1):
            for sz in (-1,1):
                pts.append(c+axes[0]*half[0]*sx+axes[1]*half[1]*sy+axes[2]*half[2]*sz)
    faces=[(0,1,3,2),(4,5,7,6),(0,1,5,4),(2,3,7,6),(0,2,6,4),(1,3,7,5)]
    out=[]
    for f in faces:
        q=[proj(pts[i]) for i in f]; out.append((sum(x[2] for x in q)/4,[(x[0],x[1]) for x in q],col))
    return out
def fill(img,poly,col):
    xs=[p[0] for p in poly]; ys=[p[1] for p in poly]
    x0,x1=max(0,int(min(xs))),min(W-1,int(max(xs))+1); y0,y1=max(0,int(min(ys))),min(H-1,int(max(ys))+1)
    if x0>x1 or y0>y1: return
    X,Y=np.meshgrid(np.arange(x0,x1+1)+.5,np.arange(y0,y1+1)+.5)
    inside=np.ones(X.shape,bool); n=len(poly); sgn=0
    area=sum(poly[i][0]*poly[(i+1)%n][1]-poly[(i+1)%n][0]*poly[i][1] for i in range(n))
    s=1 if area>0 else -1
    for i in range(n):
        a=poly[i];b=poly[(i+1)%n]
        e=(b[0]-a[0])*(Y-a[1])-(b[1]-a[1])*(X-a[0])
        inside&=(e*s>=0)
    sub=img[y0:y1+1,x0:x1+1]
    for c in range(3): sub[...,c]=np.where(inside,col[c],sub[...,c])
def frame(name,t):
    a=A[name]['bones']
    rr=interp(a['rarm']['rotation'],t); lr=interp(a['larm']['rotation'],t)
    gs=interp(a['grenade']['scale'],t) if 'grenade' in a else np.array([1,1,1.])
    faces=[]
    for arm,S,rel,colb in ((right,SR,rr,(70,90,160)),(left,SL,lr,(160,90,70))):
        Rm=M(rel); Hh=S+Rm@(arm.Hb-S); R=Rm@M(arm.rot)
        d=R@np.array([0,-1.,0]); ax=R@np.array([1.,0,0]); az=R@np.array([0,0,1.])
        c=Hh+d*L/2
        faces+=box(c,(ax,d,az),(2*SC,L/2,2*SC),colb)
        if arm is right and gs[0]>0.05:
            Gc=Rm@(np.array([8,7,0.])-S)+S
            faces+=box(Gc,(Rm@np.array([1.,0,0]),Rm@np.array([0,1.,0]),Rm@np.array([0,0,1.])),(3.5,6,3.5),(60,140,60))
    img=np.full((H,W,3),200,np.uint8)
    for dep,poly,col in sorted(faces,key=lambda f:-f[0]):
        shade=0.75+0.25*((hash(tuple(round(v) for p in poly for v in p))%7)/7)
        fill(img,poly,tuple(int(c*shade) for c in col))
    # 快捷欄
    img[H-22:H-2, W//2-182//1:W//2+182]=(90,90,90)
    img[H//2-1:H//2+2, W//2-8:W//2+9]=(255,255,255); img[H//2-8:H//2+9,W//2-1:W//2+2]=(255,255,255)
    return img
shots=[('static_idle',0),('draw',0.15),('draw',0.35),('pull_pin',0.3),('pull_pin',0.62),('pin_hold',0.0),('pin_hold_low',0.0),('throw',0.06),('throw',0.12),('throw',0.3),('throw_low',0.06),('throw_low',0.12),('throw_low',0.2),('put_away',0.2),('put_away',0.375),('draw',0.0)]
cols=4; rows=(len(shots)+cols-1)//cols
sheet=np.zeros((rows*H,cols*W,3),np.uint8)
for i,(n,t) in enumerate(shots):
    sheet[(i//cols)*H:(i//cols+1)*H,(i%cols)*W:(i%cols+1)*W]=frame(n,t)
px=[[tuple(sheet[y,x])+(255,) for x in range(sheet.shape[1])] for y in range(sheet.shape[0])]
png.write('sheet.png',sheet.shape[1],sheet.shape[0],px)
print('ok')
