# 繃帶／針頭第一人稱動畫產生器（0.89.5 之三）：python mkmed2.py bandage|syringe [preview]
import json, math, runpy, sys
import numpy as np
sys.path.insert(0,'.')
src=open('render.py',encoding='utf-8').read().split("shots=[")[0]
src=src.replace('np.array([8,7,0.])','np.array([0,6,0.])')
src=src.replace("    gs=interp(a['grenade']['scale'],t) if 'grenade' in a else np.array([1,1,1.])",
"""    gs=interp(a['grenade']['scale'],t) if 'grenade' in a else np.array([1,1,1.])
    G_=a.get('grenade',{})
    grot=interp(G_['rotation'],t) if 'rotation' in G_ else np.zeros(3)
    gpos=interp(G_['position'],t) if 'position' in G_ else np.zeros(3)
    pl=a.get('plunger',{}); push=-interp(pl['position'],t)[1] if 'position' in pl else 0.0
    cp=a.get('cap',{}); capoff=interp(cp['position'],t) if 'position' in cp else np.zeros(3); caps=interp(cp['scale'],t)[0] if 'scale' in cp else 1.0""")
src=src.replace("""            Gc=Rm@(np.array([0,6,0.])-S)+S
            faces+=box(Gc,(Rm@np.array([1.,0,0]),Rm@np.array([0,1.,0]),Rm@np.array([0,0,1.])),(3.5,6,3.5),(60,140,60))""","""            Gc=Rm@(np.array([0,6,0.])+gpos-S)+S
            Rt=Rm@M(grot); ax_,ay_,az_=Rt[:,0],Rt[:,1],Rt[:,2]
            faces+=box(Gc,(ax_,ay_,az_),(1.3,5.2,1.3),(60,140,60))
            faces+=box(Gc-ay_*(5.6+2.0),(ax_,ay_,az_),(0.4,2.0,0.4),(230,230,230))   # 針
            if caps>0.05: faces+=box(Gc-ay_*(5.6+1.0)+Rt@capoff,(ax_,ay_,az_),(0.9,1.6,0.9),(240,200,40)) # 針帽
            faces+=box(Gc+ay_*(7.0-push),(ax_,ay_,az_),(1.6,0.4,1.6),(210,40,40))  # 推桿壓盤""")
import os
LX=float(os.environ.get("LX","1.0"))
GRIP=4.5   # 反握時握點離物品中心的距離（geo）
BIG=1.7   # 治療用品在使用動畫中放大（實機測試發現太小看不清楚）
src=src.replace("Hh=S+Rm@(arm.Hb-S); R=Rm@M(arm.rot)","Hh=S+Rm@((arm.Hb-S)*LX); R=Rm@M(arm.rot)").replace("c=Hh+d*L/2","c=Hh+d*L*LX/2").replace("(2*SC,L/2,2*SC)","(2*SC,L*LX/2,2*SC)")
g={'LX':LX}; exec(compile(src,'render_head','exec'),g)
ns=runpy.run_path('arms.py',init_globals={'WRITE':False})
SC=ns['SC'];right=ns['right'];left=ns['left'];SR=ns['SR'];SL=ns['SL'];SCALE=ns['SCALE'];L=ns['L'];M=ns['M'];euler=ns['euler'];short=ns['short']
G0=np.array([0,6.,0])
def unit(v): return v/np.linalg.norm(v)
DR=(LX-1)*L*right.u0   # 右手往外延伸量（與物品一起位移，保持握著）
DL=(LX-1)*L*left.u0
def arm_bones(ext):
    """ext：{時間: 0~1} 延伸進度；回傳 righthand／lefthand 的 position／scale 關鍵幀（0＝原長、1＝加長）"""
    def kf(base,delta,scale):
        return ({str(t):[round(float(base[i]+delta[i]*v),4) for i in range(3)] for t,v in ext.items()},
                {str(t):[SC, round(SC*(1+(LX-1)*v),4), SC] for t,v in ext.items()})
    rp,rs=kf(right.pos,DR,1); lp,ls=kf(left.pos,DL,1)
    return {"righthand":{"rotation":right.rot,"position":rp,"scale":rs},"lefthand":{"rotation":left.rot,"position":lp,"scale":ls}}
EXT={0.0:0.0,0.08:1.0,1.0:1.0}
def rarm_rot(Dir):  # 右手朝 Dir 方向（以肩為起點）
    return euler(short(right.u0,unit(Dir)))
def Rm_of(rot): return M(rot)
def larm_to(T): return {"rotation":left.rel(np.array(T,float))}
IDL=(0,-6,0)
idr={"rotation":right.rel(right.Hb+np.array(IDL,float))}
zero={"rotation":[0,0,0]}
def bones(rk,lk,extra=None):
    b={"rarm":rk,"larm":lk}; b.update(arm_bones(EXT))
    if extra: b.update(extra)
    return b
GE=[round(float(v),3) for v in DR]   # grenade 骨固定位移（與手同量）
def rigid(W):
    """物品中心（含手臂外移量）落在 W：只轉右臂，物品與右手相對位置不變。"""
    Ge=G0+DR; T=np.array(W,float)
    for _ in range(60):
        rot=rarm_rot(T-SR); Rm=M(rot)
        C=Rm@(Ge-SR)+SR
        T=T+(np.array(W)-C)*0.8
    return rot
def place(P,Dir=None):
    """物品中心放到世界座標 P：右手臂朝 Dir（預設朝 P）轉，再用 grenade 位移補到 P。回傳 (rarm 旋轉, grenade 位移)"""
    D=unit(P-SR) if Dir is None else Dir
    rot=rarm_rot(D); Rm=M(rot)
    off=Rm.T@(P-SR)+SR-G0
    return rot,[round(float(v),3) for v in off]
def tilt_z(deg): return [0,0,deg]

def key(rows): return {str(round(t,3)):v for t,v in rows}

def gpk(ts_vals):  # grenade 位移：基準 GE（手臂延伸後與手同步），加上額外位移
    return {str(round(t,3)):[round(GE[k]*e+extra[k],3) for k in range(3)] for t,(e,extra) in ts_vals}

def syringe():
    rz_left=-75
    Wa=np.array([11.0,9.0,10.0]); Wb=np.array([10.0,6.5,13.0]); Wfar=Wb+np.array([0.5,1.5,-5.0])
    ra=rigid(Wa); rb=rigid(Wb); rf=rigid(Wfar)
    idle=idr["rotation"]
    # 針尖直指胸口（+z 略往下）：在 rb 下窮舉 grenade 骨 x／z 旋轉找最接近的
    T=unit(np.array([0,-0.15,1.0])); best=None
    for rx in range(-120,121,5):
        for rz in range(-60,61,5):
            d=-(M(rb)@M([rx,0,rz]))[:,1]; sc=float(d@T)
            if best is None or sc>best[0]: best=(sc,rx,rz)
    _,RX,RZ=best; gtip=[RX,0,RZ]
    PUSH0=0.33
    rr={0.0:idle,0.06:ra,0.2:ra,0.235:rf,0.27:rf,0.29:rb,PUSH0:rb,1.0:rb}
    gr={0.0:[0,0,0],0.06:[0,0,rz_left],0.2:[0,0,rz_left],0.235:gtip,1.0:gtip}
    def axis_y(rot,grot): return (M(rot)@M(grot))[:,1]
    Ge=G0+DR
    def center(rot): return M(rot)@(Ge-SR)+SR
    SH=GRIP*BIG   # 反握：物品沿自身軸往針尖方向移，拳頭握在推桿桿身，筒身與針露在拳外
    ca=center(ra)-axis_y(ra,gr[0.06])*SH; cb=center(rb)-axis_y(rb,gtip)*SH; cf=center(rf)-axis_y(rf,gtip)*SH
    tipA=ca-axis_y(ra,gr[0.06])*6.8
    push=4.5
    topAt=lambda c,r,p:c+axis_y(r,gtip)*(7.4-p)+axis_y(r,gtip)*1.8
    Pout=tipA+np.array([22,-13,4])
    ll={0.0:[0,0,0],0.05:left.rel(tipA+np.array([5,2,2])),0.085:left.rel(tipA),0.115:left.rel(Pout),
        0.15:left.rel(topAt(cf,rf,0)+np.array([14,6,0])),0.235:left.rel(topAt(cf,rf,0)),0.27:left.rel(topAt(cf,rf,0)),
        0.29:left.rel(topAt(cb,rb,0)),PUSH0:left.rel(topAt(cb,rb,0)),1.0:left.rel(topAt(cb,rb,push))}
    def shift(g_,t_):
        v=-GRIP*BIG*(M(M_r[t_])@M(g_))[:,1]   # 父骨架座標下的位移（物品軸向 -y）
        # 位移加在 grenade 骨的 position（父骨架空間），需與右臂旋轉同框：用 r 骨的局部軸
        return [round(float(x),3) for x in (M(g_)@np.array([0,-GRIP*BIG,0.]))]
    M_r=rr
    gp={0.0:(0.0,[0,0,0])}
    for t_,g_ in sorted(gr.items()):
        if t_>=0.06: gp[t_]=(1.0,shift(g_,t_))
    gp[0.08]=(1.0,shift(gr[0.06],0.06)); gp[1.0]=(1.0,shift(gtip,1.0))
    gscale={"0.0":[1,1,1],"0.06":[BIG,BIG,BIG],"0.995":[BIG,BIG,BIG],"1.0":[0,0,0]}
    plunger={"position":{"0.0":[0,0,0],str(PUSH0):[0,0,0],"1.0":[0,-push,0]}}
    fluid={"scale":{"0.0":[1,1,1],str(PUSH0):[1,1,1],"1.0":[1,0.02,1]}}
    R=M(ra)@M(gr[0.06])
    def loc(wd): return [round(float(v),3) for v in R.T@np.array(wd)]
    cp={"0.0":[0,0,0],"0.085":[0,0,0],"0.115":loc(Pout-tipA),"0.14":loc(np.array([34,-24,7])),
        "0.17":loc(np.array([52,-56,9])),"0.195":loc(np.array([62,-96,9]))}
    cap={"position":cp,"rotation":{"0.085":[0,0,0],"0.195":[720,0,540]},"scale":{"0.0":[1,1,1],"0.195":[1,1,1],"0.2":[0,0,0]}}
    k=lambda d:{str(t):v for t,v in sorted(d.items())}
    print('針尖朝向',gtip,'cos=%.2f'%best[0])
    return {"loop":"hold_on_last_frame","animation_length":1.0,"bones":bones({"rotation":k(rr)},{"rotation":k(ll)},
        {"grenade":{"rotation":k(gr),"position":gpk(sorted(gp.items())),"scale":gscale},"plunger":plunger,"fluid":fluid,"cap":cap})}

WRAP_N=6              # 左前臂上的繃帶層數
WRAP_W=5.5            # 每層帶寬（geo 單位，沿手臂軸向）
RB_Y=15.5             # 繞行繃帶捲的軸向位置（geo y，手臂方塊 y 8~20，20 為手端）
CONTACT=3.0           # 繃帶捲貼著手臂的半徑（geo，手臂斷面半寬 1.5×2.0，角落 2.5）
def local2world(handL,R0,p):
    """左前臂 geo 局部座標 p → 世界座標（lefthand 樞軸 [-6,19,-4] 在手端 handL，尺度 SC）"""
    return handL+R0@((np.array(p,float)-np.array([-6,19,-4.]))*SC)
def bandage(report=False):
    """繃帶沿左前臂纏繞（0.89.7 重做）：
    繞行用的繃帶捲 rollb 掛在左前臂骨架（orb→rollb）底下，座標用手臂自己的局部座標，
    所以軸線必平行手臂、半徑貼著手臂表面，不依賴世界座標估算（先前穿進手裡就是估算誤差）；
    orb 繞手臂 y 軸轉，rollb 的 x／z 縮放（以貼手臂的那一點為中心）讓捲越纏越細、帶寬（y）不變；
    每轉約 2/3 圈在手臂上多一層繃帶（wrap0..N，縮放 0→1）；右手臂朝繃帶捲的世界位置伸去。"""
    Hl=np.array([9.0,7.0,8.0])
    handL=SL+L*unit(Hl-SL)                                   # 左前臂不加長
    Rm0=M(left.rel(handL)); R0=Rm0@M(left.rot)
    rr={0.0:idr["rotation"]}; ll={0.0:[0,0,0]}
    t0,t1=0.16,0.84; n=48; turns=4.0
    orb={}; rollsc={}; worst=0.0
    for i in range(n+1):
        t=round(t0+(t1-t0)*i/n,3); phi=360.0*turns*i/n
        st=1.0-0.65*(i/n)
        orb[str(t)]=[0,round(phi,2),0]; rollsc[str(t)]=[round(st,3),1,round(st,3)]
        ex=M([0,phi,0])@np.array([CONTACT+2.5*st,0,0])      # 繃帶捲中心（以貼手臂點為縮放中心）在局部的位置
        C=local2world(handL,R0,np.array([-5.5,RB_Y,-4.])+ex)
        rot=rarm_rot(C-SR); rr[t]=rot
        Rr=M(rot); reach=float(np.linalg.norm(Rr@(G0+DR-SR)+SR-SR)); worst=max(worst,abs(float(np.linalg.norm(C-SR))-reach))
    if report: print('右手臂搆不到的最大差距',round(worst,2),'LX',LX)
    C0=local2world(handL,R0,np.array([-5.5,RB_Y,-4.])+np.array([CONTACT+2.5+2,0,0]))
    rr[0.1]=rigid(C0); ll[0.06]=left.rel(handL+np.array([3,-2,0])); ll[0.12]=left.rel(handL); ll[0.9]=left.rel(handL)
    rr[0.93]=rigid(C0+np.array([4,-3,0])); rr[1.0]=idr["rotation"]; ll[1.0]=[0,0,0]
    orb["0.0"]=[0,0,0]; orb["1.0"]=[0,0,0]
    gp={0.0:(0.0,[0,0,0]),0.08:(1.0,[0,0,0]),0.94:(1.0,[0,0,0]),1.0:(0.0,[0,0,0])}
    k=lambda d_:{str(t):v for t,v in sorted(d_.items())}
    B=1.5
    # 右手拿著的繃帶捲：只在纏繞前後出現（纏繞中換成繞行的那捲）
    gscale={"0.0":[1,1,1],"0.08":[B,B,B],"0.15":[B,B,B],"0.155":[0,0,0],"0.925":[0,0,0],"0.93":[B*0.4,B,B*0.4],"0.97":[0.1,0.1,0.1],"1.0":[0,0,0]}
    gs={"scale":gscale,"position":gpk(sorted(gp.items()))}
    orbsc={"0.0":[0,0,0],str(round(t0-0.005,3)):[0,0,0],str(t0):[1,1,1],str(round(t1+0.005,3)):[1,1,1],str(round(t1+0.01,3)):[0,0,0],"1.0":[0,0,0]}
    rollsc={"0.0":[0,0,0],str(round(t0-0.005,3)):[0,0,0],**rollsc,str(round(t1+0.01,3)):[0,0,0],"1.0":[0,0,0]}
    extra={"grenade":gs,"orb":{"rotation":orb,"scale":orbsc},"rollb":{"scale":rollsc}}
    for j in range(WRAP_N):
        ta=t0+(t1-t0)*(j+1)/WRAP_N*0.97; tb=ta+0.025
        extra["wrap%d"%j]={"scale":{"0.0":[0,0,0],str(round(ta,3)):[0,0,0],str(round(tb,3)):[1,1,1],"0.97":[1,1,1],"1.0":[0,0,0]}}
    bn=bones({"rotation":k(rr)},{"rotation":k(ll)},extra)
    # 只有右臂加長；左前臂維持原長（手臂幾何要與 geo 局部座標一致）
    bn["lefthand"]={"rotation":left.rot,"position":left.pos,"scale":[SC,SC,SC]}
    return {"loop":"hold_on_last_frame","animation_length":1.0,"bones":bn}

def patch_bandage_geo():
    """medical_bandage_geo.json：lefthand 下加 orb／rollb（繞行的捲）與 wrap0..N（手臂上的繃帶層）"""
    import os
    p=os.path.join(os.path.dirname(os.path.abspath('mkmed3.py')),'../../src/main/resources/assets/provinggrounds/geo_models/item/medical_bandage_geo.json')
    g_=json.load(open(p,encoding='utf-8')); G_=g_['minecraft:geometry'][0]
    base=[b for b in G_['bones'] if b['name']=='base'][0]
    G_['bones']=[b for b in G_['bones'] if not (b['name'].startswith('wrap') or b['name'] in('orb','rollb'))]
    ctr=np.array([-5.5+CONTACT+2.5,RB_Y,-4.]); sh=ctr-np.array([0,6,0.])
    cubes=[]
    for c in base['cubes']:
        c2=json.loads(json.dumps(c)); c2['origin']=[round(float(c['origin'][i]+sh[i]),4) for i in range(3)]
        if 'pivot' in c2: c2['pivot']=[round(float(c['pivot'][i]+sh[i]),4) for i in range(3)]
        cubes.append(c2)
    G_['bones'].append({"name":"orb","parent":"lefthand","pivot":[-5.5,RB_Y,-4]})
    G_['bones'].append({"name":"rollb","parent":"orb","pivot":[round(-5.5+CONTACT,3),RB_Y,-4],"cubes":cubes})
    uv={f:{"uv":[0,0],"uv_size":[16,16]} for f in('north','east','south','west','up','down')}
    for j in range(WRAP_N):
        top=19.3-0.7*j; e=0.2+0.03*j
        G_['bones'].append({"name":"wrap%d"%j,"parent":"lefthand","pivot":[-5.5,top-WRAP_W/2,-4],
            "cubes":[{"origin":[-7-e,top-WRAP_W,-6-e],"size":[3+2*e,WRAP_W,4+2*e],"uv":uv}]})
    json.dump(g_,open(p,'w',encoding='utf-8'),indent=1)

if __name__=='__main__':
    which=sys.argv[1]
    use=syringe() if which=='syringe' else bandage(True)
    if which=='bandage' and len(sys.argv)<3: patch_bandage_geo()
    g['A']['use']=use
    ts=[0.0,0.08,0.16,0.24,0.32,0.4,0.5,0.6,0.7,0.8,0.9,0.97]
    W,H=g['W'],g['H']; cols=4; rows=(len(ts)+cols-1)//cols
    sheet=np.zeros((rows*H,cols*W,3),np.uint8)
    for i,t in enumerate(ts):
        sheet[(i//cols)*H:(i//cols+1)*H,(i%cols)*W:(i%cols+1)*W]=g['frame']('use',t)
    px=[[tuple(int(v) for v in sheet[y,x])+(255,) for x in range(sheet.shape[1])] for y in range(sheet.shape[0])]
    g['png'].write('C:/Users/assas/AppData/Local/Temp/claude/s/564838383078/scratchpad/m3_%s.png'%which,sheet.shape[1],sheet.shape[0],px)
    if len(sys.argv)<3:
        B='../../src/main/resources/assets/provinggrounds/'
        d=json.load(open(B+'animations/throwable/frag_grenade.animation.json'))
        d['animations']={k:g['A'][k] for k in ('static_idle','draw','put_away')}; d['animations']['use']=use
        if which=='syringe':   # 反握：待機／取出／收起也把物品往針尖方向移，握在推桿桿身
            for an in ('static_idle','draw','put_away'):
                gb=d['animations'][an].setdefault('bones',{}).setdefault('grenade',{})
                pos=gb.get('position')
                off=[0,-GRIP*BIG,0.]
                if isinstance(pos,dict): gb['position']={t_:[round(float(v[i]+off[i]),3) for i in range(3)] for t_,v in pos.items()}
                else: gb['position']={"0.0":[round(off[i]+(pos[i] if pos else 0),3) for i in range(3)]}
        if which=='bandage':   # 其他動畫（待機／取出／收起）要把繞行捲與手臂繃帶層藏起來（骨架預設可見）
            for an in ('static_idle','draw','put_away'):
                bb=d['animations'][an].setdefault('bones',{})
                for nm in ['orb']+['wrap%d'%j for j in range(WRAP_N)]:
                    bb[nm]={"scale":{"0.0":[0,0,0]}}
        json.dump(d,open(B+'animations/item/medical_%s.animation.json'%which,'w'),indent=1)
    print('ok')
