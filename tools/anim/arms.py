import json, numpy as np, math
B='C:/mcdatapack/proving-grounds-mod/src/main/resources/assets/provinggrounds/'
SC=1.7; CAM_Y=13.0; CAM_Z=33.0; L=12.0*SC; SCALE=[SC,SC,SC]
PR=np.array([6,19,-4.]); PL=np.array([-6,19,-4.])
RR=(-281.24538,-24.3683,5.7632); LR=(-298.06145,27.51235,-12.45891)
def rx(a): c,s=math.cos(a),math.sin(a); return np.array([[1,0,0],[0,c,-s],[0,s,c]])
def ry(a): c,s=math.cos(a),math.sin(a); return np.array([[c,0,s],[0,1,0],[-s,0,c]])
def rz(a): c,s=math.cos(a),math.sin(a); return np.array([[c,-s,0],[s,c,0],[0,0,1]])
def M(e): x,y,z=[math.radians(v) for v in e]; return rz(-z)@ry(y)@rx(-x)
def euler(m):
    b=-math.asin(max(-1,min(1,m[2][0])))
    a=math.atan2(m[1][0],m[0][0]); c=math.atan2(m[2][1],m[2][2])
    return [round(math.degrees(-c),4),round(math.degrees(b),4),round(math.degrees(-a),4)]
def unit(v): return v/np.linalg.norm(v)
def short(u,v):
    u,v=unit(u),unit(v); c=float(u@v)
    if c>0.999999: return np.eye(3)
    ax=np.cross(u,v); s=np.linalg.norm(ax)
    if s<1e-9: ax=np.array([1.,0,0]); 
    ax=ax/np.linalg.norm(ax); ang=math.acos(max(-1,min(1,c)))
    K=np.array([[0,-ax[2],ax[1]],[ax[2],0,-ax[0]],[-ax[1],ax[0],0]])
    return np.eye(3)+math.sin(ang)*K+(1-math.cos(ang))*K@K
def dirv(e): return M(e)@np.array([0,-1.,0])
class Arm:
    def __init__(s,pivot,old,hand_idle,towards,S):
        s.pivot=pivot; s.S=S
        s.Hb=S+L*unit(hand_idle-S)           # 待機手端：投影到以肩為圓心、半徑 12 的球面
        db=unit(S-s.Hb)                      # 手→肩（方塊延伸方向）
        s.rot=euler(short(dirv(old),db)@M(old))
        s.pos=[round(float(v),4) for v in (s.Hb-pivot)]
        s.u0=unit(s.Hb-S)
    def rel(s,T):
        u=unit(T-s.S); return euler(short(s.u0,u))
    def hand(s,T): return s.S+L*unit(T-s.S)
# 右手：以待機手端與預設下垂方向求肩點
HbR=PR+np.array([-6.6,-13.2,5.8])
SR=HbR+L*unit(np.array([-0.45,-0.5,0.74]))
right=Arm(PR,RR,HbR,None,SR)
pin=np.array([2.3,11.5,0.5])
HidleL=np.array([20-HbR[0],HbR[1],HbR[2]])   # 左手＝右手的左右鏡射（以畫面中線 x=10）
SL=np.array([20-SR[0],SR[1],SR[2]])
left=Arm(PL,LR,HidleL,None,SL)
def Rr(off):  # 右臂：手往 Hb+off 的位置轉去時，整包（雞蛋＋右手）的旋轉矩陣
    T=right.Hb+np.array(off,float); return short(right.u0,unit(T-SR))
def trackpt(P,off):  # 手榴彈上的點 P 隨右臂轉動後的位置
    R=Rr(off); return R@(P-SR)+SR
def rarm(off): return {"rotation":right.rel(right.Hb+np.array(off,float))}
def larm(T): return {"rotation":left.rel(np.array(T,float))}
POINT=np.array([10,CAM_Y,-3.])
def build():
    A={}
    def bones(rk,lk,extra=None,hs=None):
        b={"rarm":rk,"larm":lk,
           "righthand":{"rotation":right.rot,"position":right.pos,"scale":SCALE},
           "lefthand":{"rotation":left.rot,"position":left.pos,"scale":SCALE}}
        if hs:
            b['righthand']['scale']=hs; b['lefthand']['scale']=hs
        if extra: b.update(extra)
        return b
    def kf(rows,key):  # rows: list of (t, spec) -> {"t": rotation}
        return {"rotation":{str(t):v["rotation"] for t,v in rows}} if len(rows)>1 else rows[0][1]
    zero={"rotation":[0,0,0]}
    IDL=(0,-6,0); idr=rarm(IDL)
    A['static_idle']={"loop":True,"animation_length":1.0,"bones":bones(idr,zero)}
    under=np.array([2.0,2.0,1.0])
    lowR=(0,-31,2); midR=(0,-4,1)
    down0=SL+L*unit(np.array([0.1,-0.9,0.4]))
    def lt(P,off): return larm(trackpt(P,off))
    HS=lambda rows:{str(t):v for t,v in rows}
    GS=lambda rows:{"grenade":{"scale":{str(t):v for t,v in rows}}}
    A['draw']={"loop":"hold_on_last_frame","animation_length":0.5,"bones":bones(
        kf([(0.0,rarm(lowR)),(0.275,rarm(midR)),(0.5,idr)],0),
        kf([(0.0,lt(under,lowR)),(0.275,lt(under,midR)),(0.5,zero)],0),
        GS([(0.0,[0,0,0]),(0.14,[1,1,1])]),HS([(0.0,[0,0,0]),(0.14,SCALE)]))}
    A['put_away']={"loop":"hold_on_last_frame","animation_length":0.375,"bones":bones(
        kf([(0.0,idr),(0.2,rarm(midR)),(0.375,rarm(lowR))],0),
        kf([(0.0,zero),(0.2,lt(under,midR)),(0.375,lt(under,lowR))],0),
        GS([(0.22,[1,1,1]),(0.375,[0,0,0])]),HS([(0.22,SCALE),(0.375,[0,0,0])]))}
    # 拔銷之後（左手已經垂下）收起：左手直接從垂下的位置往下收，不要先回到待機位置（會往上偏）
    A['put_away_dn']={"loop":"hold_on_last_frame","animation_length":0.375,"bones":bones(
        kf([(0.0,rarm(midR)),(0.375,rarm(lowR))],0),
        kf([(0.0,larm(down0)),(0.15,lt(under,midR)),(0.375,lt(under,lowR))],0),
        GS([(0.22,[1,1,1]),(0.375,[0,0,0])]),HS([(0.22,SCALE),(0.375,[0,0,0])]))}
    ringoff=np.array([5.7,-1.5,0.])
    PO=(6,-5,11)                      # 拔銷時右手（連雷）往左下移，讓左手碰得到插銷
    R=Rr(PO); pinW=trackpt(pin,PO)
    down=SL+L*unit(np.array([0.1,-0.9,0.4]))
    dn=larm(down)
    hand_dn=left.hand(down)
    def ringpos(world,Rm): return [round(float(v),4) for v in (Rm.T@(world-(Rm@(pin-SR)+SR)))]
    Z=np.eye(3)
    p42=ringpos(pinW,R); p62=ringpos(pinW+ringoff,R); p80=ringpos(hand_dn,Z)
    A['pull_pin']={"loop":"hold_on_last_frame","animation_length":0.4,"bones":bones(
        kf([(0.0,idr),(0.15,rarm(PO)),(0.31,rarm(PO)),(0.4,zero)],0),
        kf([(0.0,zero),(0.15,larm(pinW)),(0.21,larm(pinW)),(0.31,larm(pinW+ringoff)),(0.4,dn)],0),
        {"ring":{"position":{"0.0":[0,0,0],"0.21":p42,"0.31":p62,"0.4":p80},"scale":[1,1,1]}})}
    ringhid={"ring":{"scale":[0,0,0]}}
    hiH=(4,18,-10); loH=(-5.5,-11,6)
    def hold(off):
        o=np.array(off,float)
        return {"loop":True,"animation_length":0.5,"bones":bones(
            {"rotation":{"0.0":right.rel(right.Hb+o),"0.25":right.rel(right.Hb+o+np.array([0,0.4,0])),"0.5":right.rel(right.Hb+o)}},
            dn,ringhid)}
    A['pin_hold']=hold(hiH); A['pin_hold_low']=hold(loH)
    def thr(seq,start):
        rows=[(t,rarm(o)) for t,o in seq]
        gr={"grenade":{"scale":{"0.0":[1,1,1],"0.115":[1,1,1],"0.12":[0,0,0]}}}
        gr.update(ringhid)
        return {"loop":"hold_on_last_frame","animation_length":0.5,"bones":bones(kf(rows,0),
            dn,gr)}
    A['throw']=thr([(0.0,hiH),(0.06,(0,10,5)),(0.12,(-4,-4,-14)),(0.2,(-4,-6,-15)),(0.35,(-2,-12,-4)),(0.5,lowR)],0)
    A['throw_low']=thr([(0.0,loH),(0.06,(-4,-10,6.5)),(0.12,(-4,14,-12)),(0.2,(-4,19,-13)),(0.35,(-2,2,-5)),(0.5,lowR)],0)
    return A
WRITE=globals().get('WRITE',True)
d=json.load(open(B+'animations/throwable/frag_grenade.animation.json'))
A_=build(); d['animations']=A_
if WRITE: json.dump(d,open(B+'animations/throwable/frag_grenade.animation.json','w'),indent=1)
g=json.load(open(B+'geo_models/throwable/frag_grenade_geo.json'))
bs=g['minecraft:geometry'][0]['bones']
bs=[b for b in bs if b['name'] not in ('rarm','larm')]
for b in bs:
    if b['name']=='r': b['parent']='rarm'
    if b['name']=='l': b['parent']='larm'
    if b['name'] in ('idle_view','camera'): b['pivot']=[10,CAM_Y,CAM_Z]
out=[]
for b in bs:
    if b['name']=='r': out.append({"name":"rarm","parent":"root","pivot":[round(float(v),4) for v in SR]})
    if b['name']=='l': out.append({"name":"larm","parent":"root","pivot":[round(float(v),4) for v in SL]})
    out.append(b)
g['minecraft:geometry'][0]['bones']=out
if WRITE: json.dump(g,open(B+'geo_models/throwable/frag_grenade_geo.json','w'),indent=1)
print('SR',SR,'SL',SL,'right base',right.rot,right.pos,'left base',left.rot,left.pos)
for T in (pin,POINT):
    print('left reach',T,np.linalg.norm(T-SL),left.hand(T))
# 肩端是否在畫面外：肩端＝手端+12*d（d=手→肩），基底
for n,a in (('R',right),('L',left)):
    sh=a.S; dep=CAM_Z-sh[2]; print(n,'shoulder up/dep',(sh[1]-CAM_Y)/dep,'right/dep',(10-sh[0])/dep,'depth',dep)
