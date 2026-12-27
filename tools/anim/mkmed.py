import json, math, runpy, sys
import numpy as np
sys.path.insert(0,'.')
src=open('render.py',encoding='utf-8').read().split("shots=[")[0]
src=src.replace('np.array([8,7,0.])','np.array([0,6,0.])')
g={}; exec(compile(src,'render_head','exec'),g)
ns=runpy.run_path('arms.py',init_globals={'WRITE':False})
right=ns['right'];left=ns['left'];SR=ns['SR'];SL=ns['SL'];A0=ns['A_'];Rr=ns['Rr'];trackpt=ns['trackpt'];rarm=ns['rarm'];larm=ns['larm'];SCALE=ns['SCALE'];L=ns['L']
frame=g['frame']; png=g['png']
G0=np.array([0,6,0.])
def unit(v): return v/np.linalg.norm(v)
def solve_right(W):
    """要讓物品中心落在世界座標 W，右手的偏移量（迭代求解）。"""
    off=np.array(W,float)-G0+np.array([0,-6,0.])*0
    for _ in range(40):
        cur=trackpt(G0,off)
        off=off+(np.array(W)-cur)*0.9
    return tuple(off)
def bones(rk,lk,extra=None):
    b={"rarm":rk,"larm":lk,"righthand":{"rotation":right.rot,"position":right.pos,"scale":SCALE},
       "lefthand":{"rotation":left.rot,"position":left.pos,"scale":SCALE}}
    if extra: b.update(extra)
    return b
def kfr(rows):  # rows: list of (t, spec)
    return {"rotation":{str(round(t,4)):v["rotation"] for t,v in rows}}
zero={"rotation":[0,0,0]}
IDL=(0,-6,0)

def bandage():
    Hl=np.array([12.0,7.0,2.0])          # 左手（前臂末端）世界位置：畫面中下方
    tgtL=Hl                                # larm 以方向為準
    handL=left.hand(tgtL)
    a=unit(SL-handL)                      # 手→肩方向
    up=np.array([0,1.,0]); u=unit(up-a*(up@a)); v=np.cross(a,u)
    rows_r=[(0.0,rarm(IDL))]; rows_l=[(0.0,zero)]; rows_b=[(0.0,[0,0,0])]
    r=5.6
    def W(th,s): return handL+a*s+r*(math.cos(th)*u+math.sin(th)*v)
    t0,t1=0.14,0.86; n=24
    rows_r.append((0.07,rarm(solve_right(W(0,2.0)+np.array([0,4,0])))))
    rows_l.append((0.07,larm(handL+np.array([0,-3,0]))))
    rows_l.append((0.14,larm(handL)))
    for i in range(n+1):
        t=t0+(t1-t0)*i/n; th=2*math.pi*3*i/n; s=2.0+7.0*i/n
        rows_r.append((t,rarm(solve_right(W(th,s)))))
        if i>0: rows_l.append((t,larm(handL+np.array([0,0.25*math.sin(th*2),0]))))
    rows_r.append((0.93,rarm(solve_right(W(0,9)+np.array([6,-6,0])))))
    rows_r.append((1.0,rarm(IDL))); rows_l.append((0.93,larm(handL))); rows_l.append((1.0,zero))
    base={"rotation":{"0.14":[0,0,0],"0.86":[0,1080,0]}}
    gr={"scale":{"0.0":[1,1,1],"0.88":[1,1,1],"0.94":[0.1,0.1,0.1],"1.0":[0,0,0]}}
    return {"loop":"hold_on_last_frame","animation_length":1.0,"bones":bones(kfr(rows_r),kfr(rows_l),{"grenade":gr,"base":base})}

def syringe():
    Hl=np.array([12.0,6.0,2.0])
    handL=left.hand(Hl)
    a=unit(SL-handL)
    mid=handL+a*7          # 前臂中段
    up=np.array([0,1.,0])
    top=mid+up*(3.4+6.0)    # 針尖貼前臂表面時物品中心的位置
    hover=top+up*7
    rows_r=[(0.0,rarm(IDL))]; rows_l=[(0.0,zero)]
    rows_r.append((0.08,rarm(solve_right(hover+np.array([5,3,0])))))
    rows_l.append((0.08,larm(handL+np.array([0,-3,0]))))
    rows_l.append((0.16,larm(handL)))
    rows_r.append((0.16,rarm(solve_right(hover+np.array([2,0,0])))))
    rows_r.append((0.26,rarm(solve_right(hover))))
    tip=hover+np.array([0,-6.0,0])
    rows_l.append((0.2,larm(tip))); rows_l.append((0.27,larm(tip)))      # 左手握住針帽
    rows_l.append((0.33,larm(tip+np.array([7,-5,0]))))                   # 拔開
    rows_l.append((0.4,larm(handL)))                                      # 針帽丟走，回到前臂
    rows_r.append((0.46,rarm(solve_right(top-up*0.8))))        # 扎入
    rows_r.append((0.86,rarm(solve_right(top-up*0.8+np.array([0,0.15,0])))))
    rows_r.append((0.9,rarm(solve_right(hover+np.array([2,2,0])))))  # 拔出
    rows_r.append((0.95,rarm(solve_right(hover+np.array([8,-2,0])))))  # 甩開
    rows_r.append((1.0,rarm(IDL)))
    rows_l.append((0.9,larm(handL))); rows_l.append((1.0,zero))
    rows_l.sort(key=lambda r:r[0])
    gr={"scale":{"0.0":[1,1,1],"0.93":[1,1,1],"0.97":[0.1,0.1,0.1],"1.0":[0,0,0]}}
    plunger={"position":{"0.0":[0,0,0],"0.46":[0,0,0],"0.86":[0,-3.9,0]}}
    fluid={"scale":{"0.0":[1,1,1],"0.46":[1,1,1],"0.86":[1,0.04,1]}}
    cap={"position":{"0.0":[0,0,0],"0.27":[0,0,0],"0.33":[-4,-5,0]},"scale":{"0.0":[1,1,1],"0.33":[1,1,1],"0.34":[0,0,0]}}
    return {"loop":"hold_on_last_frame","animation_length":1.0,"bones":bones(kfr(rows_r),kfr(rows_l),{"grenade":gr,"plunger":plunger,"fluid":fluid,"cap":cap})}

if __name__=='__main__':
    which=sys.argv[1]
    use=bandage() if which=='bandage' else syringe()
    g['A']['use']=use
    ts=[0.0,0.07,0.14,0.22,0.3,0.4,0.5,0.6,0.7,0.8,0.9,0.96]
    W,H=g['W'],g['H']
    cols=4; rows=(len(ts)+cols-1)//cols
    sheet=np.zeros((rows*H,cols*W,3),np.uint8)
    for i,t in enumerate(ts):
        sheet[(i//cols)*H:(i//cols+1)*H,(i%cols)*W:(i%cols+1)*W]=g['frame']('use',t)
    px=[[tuple(int(v) for v in sheet[y,x])+(255,) for x in range(sheet.shape[1])] for y in range(sheet.shape[0])]
    png.write('med_%s.png'%which,sheet.shape[1],sheet.shape[0],px)
    json.dump(use,open('med_%s_use.json'%which,'w'))
    B='C:/mcdatapack/proving-grounds-mod/src/main/resources/assets/provinggrounds/'
    d=json.load(open(B+'animations/throwable/frag_grenade.animation.json'))
    d['animations']={k:g['A'][k] for k in ('static_idle','draw','put_away')}
    d['animations']['use']=use
    json.dump(d,open(B+'animations/item/medical_%s.animation.json'%which,'w'),indent=1)
    print('ok')
