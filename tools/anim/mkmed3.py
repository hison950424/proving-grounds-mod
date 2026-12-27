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
LX=1.0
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

def syringe():
    Pc=np.array([12.0,9.0,9.0])     # 拔帽時（較高、在畫面中間偏下）
    Ps=np.array([12.5,5.5,9.0])     # 注射時（胸口前，低）
    rc,oc=place(Pc); rs,os_=place(Ps); rs2,os2=place(Ps+np.array([0,-1.2,1.5]))  # 針扎進去：往下往前壓一點
    # 針尖朝左（+x 世界）：繞 z 軸轉
    tipL=tilt_z(-75)
    R_=lambda r:{"rotation":r}
    rr=[(0.0,idr["rotation"]),(0.10,rc),(0.3,rc),(0.4,rs),(0.46,rs),(0.86,rs2),(0.92,rs),(1.0,idr["rotation"])]
    gp=[(0.0,[0,-10,0]),(0.10,oc),(0.3,oc),(0.4,os_),(0.46,os_),(0.86,os2),(0.92,os_),(1.0,[0,-10,0])]
    gr=[(0.0,[0,0,0]),(0.10,tipL),(0.3,tipL),(0.4,[0,0,0]),(1.0,[0,0,0])]
    Mc=M(tipL); ay=(M(rc)@Mc)[:,1]
    needle=lambda P,Rt,ext: P-Rt[:,1]*(5.6+ext)
    Rtc=M(rc)@Mc
    tip=Pc-Rtc[:,1]*6.5            # 針尖（針帽處）
    ll=[(0.0,zero["rotation"]),(0.08,left.rel(tip+np.array([4,3,2]))),(0.16,left.rel(tip)),(0.24,left.rel(tip)),
        (0.32,left.rel(tip+np.array([7,-3,0]))),(0.4,left.rel(Ps+np.array([0,8.5,0]))),
        (0.46,left.rel(Ps+np.array([0,8.3,0]))),(0.86,left.rel(Ps+np.array([0,8.3-5.0,0.0]))),(0.92,left.rel(Ps+np.array([0,9,0]))),(1.0,zero["rotation"])]
    gscale={"0.0":[1,1,1],"0.93":[1,1,1],"1.0":[0,0,0]}
    plunger={"position":{"0.0":[0,0,0],"0.46":[0,0,0],"0.86":[0,-5.0,0]}}
    fluid={"scale":{"0.0":[1,1,1],"0.46":[1,1,1],"0.86":[1,0.04,1]}}
    cap={"position":{"0.0":[0,0,0],"0.24":[0,0,0],"0.32":[0,-6,0]},"scale":{"0.0":[1,1,1],"0.32":[1,1,1],"0.33":[0,0,0]}}
    return {"loop":"hold_on_last_frame","animation_length":1.0,"bones":bones({"rotation":key(rr)},{"rotation":key(ll)},
        {"grenade":{"rotation":key(gr),"position":key(gp),"scale":gscale},"plunger":plunger,"fluid":fluid,"cap":cap})}

def bandage():
    Hl=np.array([12.0,10.0,5.0])
    handL=left.hand(Hl); a=unit(SL-handL)          # 左前臂軸：手→肩
    up=np.array([0,1.,0]); u=unit(up-a*(up@a)); v=np.cross(a,u)
    rr=[(0.0,idr["rotation"])]; gp=[(0.0,[0,-10,0])]; ll=[(0.0,[0,0,0])]; gb=[(0.0,[0,0,0])]
    r=4.6
    def at(th,s): return handL+a*s+r*(math.cos(th)*u+math.sin(th)*v)
    rr_pos=[]
    P0=at(0,3.0)
    rot,off=place(P0+np.array([0,3,0])); rr.append((0.09,rot)); gp.append((0.09,off))
    ll.append((0.05,left.rel(handL+np.array([0,-3,0])))); ll.append((0.12,left.rel(handL)))
    n=24; t0,t1=0.14,0.84
    for i in range(n+1):
        t=t0+(t1-t0)*i/n; th=2*math.pi*3*i/n; sdist=3.0+5.0*i/n
        rot,off=place(at(th,sdist)); rr.append((t,rot)); gp.append((t,off))
        if i>0: ll.append((t,left.rel(handL)))
    rot,off=place(at(0,8.5)+np.array([5,-5,0])); rr.append((0.92,rot)); gp.append((0.92,off))
    rr.append((1.0,idr["rotation"])); gp.append((1.0,[0,-10,0])); ll.append((0.92,left.rel(handL))); ll.append((1.0,[0,0,0]))
    ll.sort(key=lambda x:x[0])
    base={"rotation":{"0.14":[0,0,0],"0.84":[0,1080,0]}}
    gs={"scale":{"0.0":[1,1,1],"0.88":[1,1,1],"0.95":[0.1,0.1,0.1],"1.0":[0,0,0]},"position":key(gp)}
    return {"loop":"hold_on_last_frame","animation_length":1.0,"bones":bones({"rotation":key(rr)},{"rotation":key(ll)},{"grenade":gs,"base":base})}


def gpk(ts_vals):  # grenade 位移：基準 GE（手臂延伸後與手同步），加上額外位移
    return {str(round(t,3)):[round(GE[k]*e+extra[k],3) for k in range(3)] for t,(e,extra) in ts_vals}

def syringe():
    # 針尖朝向的旋轉：grenade 骨繞 z 轉＝針尖往左右、繞 x 轉＝針尖往前後
    def tip_dir(rz=0,rx=0): return -(M([rx,0,rz])[:,1])
    cands={a:tip_dir(0,a)[2] for a in (-28,28)}
    rx_chest=max(cands,key=lambda a:cands[a])      # 針尖朝向鏡頭（胸口）的那個符號
    rz_left=-75
    Wa=np.array([11.0,9.0,10.0]); Wb=np.array([10.0,6.5,13.0]); Wc=np.array([10.0,7.5,11.0])
    ra=rigid(Wa); rb=rigid(Wb); rb2=rigid(Wb+np.array([0,-0.8,1.0])); rc=rigid(Wc)
    idle=idr["rotation"]
    rr={0.0:idle,0.06:ra,0.2:ra,0.235:rb,0.25:rb,0.27:rb,1.0:rb2}
    gr={0.0:[0,0,0],0.06:[0,0,rz_left],0.2:[0,0,rz_left],0.235:[rx_chest,0,0],1.0:[rx_chest,0,0]}
    def axis_y(rot,grot): return (M(rot)@M(grot))[:,1]
    Ge=G0+DR
    def center(rot): return M(rot)@(Ge-SR)+SR
    ca=center(ra); cb=center(rb); cb2=center(rb2)
    tipA=ca-axis_y(ra,gr[0.06])*6.8
    push=4.5
    topB=lambda c,r,p:c+axis_y(r,gr[0.235])*(7.4-p)+axis_y(r,gr[0.235])*1.8
    ll={0.0:[0,0,0],0.05:left.rel(tipA+np.array([5,2,2])),0.085:left.rel(tipA),0.1:left.rel(tipA),   # 抓帽
        0.115:left.rel(tipA+np.array([8,-5,2])),                                                      # 猛拔（約 0.1 秒）
        0.14:left.rel(tipA+np.array([26,-16,4])),0.17:left.rel(tipA+np.array([40,-34,6])),             # 甩出
        0.2:left.rel(topB(cb,rb,0)+np.array([14,10,0])),0.235:left.rel(topB(cb,rb,0)),0.27:left.rel(topB(cb,rb,0)),
        1.0:left.rel(topB(cb2,rb2,push))}
    gp={0.0:(0.0,[0,0,0]),0.08:(1.0,[0,0,0]),1.0:(1.0,[0,0,0])}
    gscale={"0.0":[1,1,1],"0.995":[1,1,1],"1.0":[0,0,0]}
    plunger={"position":{"0.0":[0,0,0],"0.27":[0,0,0],"1.0":[0,-push,0]}}   # 推桿與藥液同時在讀條結束時到位
    fluid={"scale":{"0.0":[1,1,1],"0.27":[1,1,1],"1.0":[1,0.02,1]}}
    cap={"position":{"0.0":[0,0,0],"0.1":[0,0,0],"0.115":[0,-5,0],"0.14":[-9,-9,0],"0.17":[-20,-6,0],"0.19":[-30,-20,0]},
         "rotation":{"0.1":[0,0,0],"0.19":[540,0,360]},"scale":{"0.0":[1,1,1],"0.19":[1,1,1],"0.2":[0,0,0]}}
    k=lambda d:{str(t):v for t,v in sorted(d.items())}
    return {"loop":"hold_on_last_frame","animation_length":1.0,"bones":bones({"rotation":k(rr)},{"rotation":k(ll)},
        {"grenade":{"rotation":k(gr),"position":gpk(sorted(gp.items())),"scale":gscale},"plunger":plunger,"fluid":fluid,"cap":cap})}

def bandage():
    Hl=np.array([9.0,7.0,8.0])
    hand0=left.hand(Hl)
    # 手臂加長後左手真的到得了 Hl：手端＝S+L'*unit
    handL=SL+L*LX*unit(Hl-SL); a=unit(SL-handL)
    up=np.array([0,1.,0]); u=unit(up-a*(up@a)); v=np.cross(a,u)
    Ge=G0+DR
    def at(th,sd,r=5.0): return handL+np.array([0,4.0,5.0])+a*sd+r*(math.cos(th)*u+math.sin(th)*v)
    rr={0.0:idr["rotation"]}; ll={0.0:[0,0,0]}
    P0=at(0,3.0)+np.array([0,2,0])
    rr[0.1]=rigid(P0); ll[0.06]=left.rel(handL+np.array([3,-2,0])); ll[0.12]=left.rel(handL)
    n=24; t0,t1=0.14,0.84
    for i in range(n+1):
        t=t0+(t1-t0)*i/n; th=2*math.pi*3*i/n; sd=3.0+5.0*i/n
        rr[round(t,3)]=rigid(at(th,sd))
        ll[round(t,3)]=left.rel(handL+0.9*(math.cos(th)*u+math.sin(th)*v))   # 左手隨纏繞的方向小幅轉動
    rr[0.92]=rigid(at(0,8.5)+np.array([4,-3,0])); rr[1.0]=idr["rotation"]
    ll[0.92]=left.rel(handL); ll[1.0]=[0,0,0]
    gp={0.0:(0.0,[0,0,0]),0.08:(1.0,[0,0,0]),0.94:(1.0,[0,0,0]),1.0:(0.0,[0,0,0])}
    k=lambda d:{str(t):v for t,v in sorted(d.items())}
    gs={"scale":{"0.0":[1,1,1],"0.88":[1,1,1],"0.95":[0.1,0.1,0.1],"1.0":[0,0,0]},"position":gpk(sorted(gp.items()))}
    base={"rotation":{"0.14":[0,0,0],"0.84":[0,1080,0]}}
    return {"loop":"hold_on_last_frame","animation_length":1.0,"bones":bones({"rotation":k(rr)},{"rotation":k(ll)},{"grenade":gs,"base":base})}

if __name__=='__main__':
    which=sys.argv[1]
    use=syringe() if which=='syringe' else bandage()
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
        json.dump(d,open(B+'animations/item/medical_%s.animation.json'%which,'w'),indent=1)
    print('ok')
