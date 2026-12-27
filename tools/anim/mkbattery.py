import json, runpy, copy, os
B='C:/mcdatapack/proving-grounds-mod/src/main/resources/assets/provinggrounds/'  # 在 tools/anim 執行（arms.py 同資料夾）
ns=runpy.run_path('arms.py',init_globals={'WRITE':False})
A=ns['A_']; rarm=ns['rarm']; right=ns['right']; np=ns['np']
# ── 動畫：沿用手榴彈的 static_idle／draw／put_away，另加 use（舉到胸前往內按壓，左手待機）
def rel(o): return right.rel(right.Hb+np.array(o,float))
C=np.array([12.0,6,0.])            # 左手握住的點：物品左側面（物品幾何沿 +x 平移使左面落在 x=12，右手在右側）
trackpt=ns['trackpt']; larm=ns['larm']
def lt(o): return larm(trackpt(C,o))
def bones_for(rows,extra=None):
    b=copy.deepcopy(A['static_idle']['bones'])
    b['rarm']={"rotation":{str(t):rel(o) for t,o in rows}}
    b['larm']={"rotation":{str(t):lt(o)['rotation'] for t,o in rows}}
    if extra: b.update(extra)
    return b
# 使用動畫（進度驅動）：長度 1 秒，Lua 每次更新把進度設成「使用進度」；雙手把物品一路壓進胸口，進度 100% 時完全壓入、物品消失（沒有爆炸）
# 讀條期間慢慢往胸口壓（0～0.86），最後一拍（0.86～0.95）快速瞬間壓進去，之後縮到消失
pk=[(0.0,(-3,-4,4)),(0.25,(-4,-6,5.5)),(0.5,(-4.5,-8,7)),(0.75,(-5,-11,9)),(0.86,(-5.2,-13,10)),(0.95,(-5.5,-23,14.5)),(1.0,(-5.5,-23.5,15))]
press={"loop":"hold_on_last_frame","animation_length":1.0,"bones":bones_for(pk,{"grenade":{"scale":{"0.0":[1,1,1],"0.93":[1,1,1],"0.97":[0.15,0.15,0.15],"1.0":[0,0,0]}}})}
burst=None
anim={"format_version":"1.8.0","animations":{
  "static_idle":A['static_idle'],"draw":A['draw'],"put_away":A['put_away'],"use":press}}
os.makedirs(B+'animations/item',exist_ok=True)
json.dump(anim,open(B+'animations/item/battery.animation.json','w'),indent=1)
# ── 幾何：從物品模型的 elements 轉成 bedrock cubes（TaCZ 手臂骨架沿用手榴彈）
K=2.4   # 手持放大：原 0.8 的 3 倍（0.89.6）
def make(model,name,yoff=0.0,xoff=0.0):
    m=json.load(open(B+'models/item/%s.json'%model)); tex=m['texture_size'][0]
    g=json.load(open(B+'geo_models/throwable/frag_grenade_geo.json'))
    G=g['minecraft:geometry'][0]; G['description'].update({'identifier':'geometry.pg_'+name,'texture_width':tex,'texture_height':tex})
    k=K
    cubes=[]
    for e in m['elements']:
        f,t=e['from'],e['to']
        a=[round((f[0]-8)*k+xoff,3),round(1+(f[1]-1.8)*k+yoff,3),round((f[2]-8)*k,3)]
        b=[round((t[0]-8)*k+xoff,3),round(1+(t[1]-1.8)*k+yoff,3),round((t[2]-8)*k,3)]
        uv={}
        for face,v in e['faces'].items():
            u0,v0,u1,v1=[x*tex/16 for x in v['uv']]
            uv[face]={'uv':[round(u0,2),round(v0,2)],'uv_size':[round(u1-u0,2),round(v1-v0,2)]}
        cube={'origin':a,'size':[round(b[i]-a[i],3) for i in range(3)],'uv':uv}
        if e.get('rotation'): cube['pivot']=[xoff,1+yoff,0]; cube['rotation']=[0,e['rotation']['angle'],0]
        cubes.append(cube)
    for bn in G['bones']:
        if bn['name']=='base': bn['cubes']=cubes
        if bn['name']=='ring': bn['cubes']=[]
    json.dump(g,open(B+'geo_models/item/%s_geo.json'%name,'w'),indent=1)
os.makedirs(B+'geo_models/item',exist_ok=True)
make('armor_battery','armor_battery',-2.9,4.8); make('armor_battery_large','armor_battery_large',-12.0,0.5)
print('ok')

def core():
    g=json.load(open(B+'geo_models/throwable/frag_grenade_geo.json'))
    G=g['minecraft:geometry'][0]; G['description'].update({'identifier':'geometry.pg_evolution_core','texture_width':16,'texture_height':16})
    f={'uv':[0,0],'uv_size':[16,16]}
    face={k:dict(f) for k in ('north','east','south','west','up','down')}
    cubes=[{'origin':[-7.8-1.0,-1.8,-7.8],'size':[15.6,15.6,15.6],'pivot':[-1.0,6,0],'rotation':[45,45,0],'uv':face},
           {'origin':[-5.1-1.0,0.9,-5.1],'size':[10.2,10.2,10.2],'pivot':[-1.0,6,0],'rotation':[0,45,45],'uv':face}]
    for bn in G['bones']:
        if bn['name']=='base': bn['cubes']=cubes
        if bn['name']=='ring': bn['cubes']=[]
    json.dump(g,open(B+'geo_models/item/evolution_core_geo.json','w'),indent=1)
core()
