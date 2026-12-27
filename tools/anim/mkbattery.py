import json, runpy, copy, os
B='C:/mcdatapack/proving-grounds-mod/src/main/resources/assets/provinggrounds/'  # 在 tools/anim 執行（arms.py 同資料夾）
ns=runpy.run_path('arms.py',init_globals={'WRITE':False})
A=ns['A_']; rarm=ns['rarm']; right=ns['right']; np=ns['np']
# ── 動畫：沿用手榴彈的 static_idle／draw／put_away，另加 use（舉到胸前往內按壓，左手待機）
def rel(o): return right.rel(right.Hb+np.array(o,float))
C=np.array([0,6,0.])               # 物品中心（grenade 骨架的樞紐）
trackpt=ns['trackpt']; larm=ns['larm']
def lt(o): return larm(trackpt(C,o))
def bones_for(rows,extra=None):
    b=copy.deepcopy(A['static_idle']['bones'])
    b['rarm']={"rotation":{str(t):rel(o) for t,o in rows}}
    b['larm']={"rotation":{str(t):lt(o)['rotation'] for t,o in rows}}
    if extra: b.update(extra)
    return b
# 使用動畫（進度驅動）：長度 1 秒，Lua 每次更新把進度設成「使用進度」；雙手把物品一路壓進胸口，進度 100% 時完全壓入、物品消失（沒有爆炸）
pk=[(0.0,(-3,-4,4)),(0.2,(-4,-6,5.5)),(0.4,(-4.5,-8,7)),(0.6,(-5,-11,9)),(0.8,(-5.5,-15,11)),(0.94,(-5.5,-20,13)),(1.0,(-5.5,-22,13.5))]
press={"loop":"hold_on_last_frame","animation_length":1.0,"bones":bones_for(pk,{"grenade":{"scale":{"0.0":[1,1,1],"0.9":[1,1,1],"0.97":[0.15,0.15,0.15],"1.0":[0,0,0]}}})}
burst=None
anim={"format_version":"1.8.0","animations":{
  "static_idle":A['static_idle'],"draw":A['draw'],"put_away":A['put_away'],"use":press}}
os.makedirs(B+'animations/item',exist_ok=True)
json.dump(anim,open(B+'animations/item/battery.animation.json','w'),indent=1)
# ── 幾何：從物品模型的 elements 轉成 bedrock cubes（TaCZ 手臂骨架沿用手榴彈）
def make(model,name,yoff=0.0):
    m=json.load(open(B+'models/item/%s.json'%model)); tex=m['texture_size'][0]
    g=json.load(open(B+'geo_models/throwable/frag_grenade_geo.json'))
    G=g['minecraft:geometry'][0]; G['description'].update({'identifier':'geometry.pg_'+name,'texture_width':tex,'texture_height':tex})
    k=0.8
    cubes=[]
    for e in m['elements']:
        f,t=e['from'],e['to']
        a=[round((f[0]-8)*k,3),round(1+(f[1]-1.8)*k+yoff,3),round((f[2]-8)*k,3)]
        b=[round((t[0]-8)*k,3),round(1+(t[1]-1.8)*k+yoff,3),round((t[2]-8)*k,3)]
        uv={}
        for face,v in e['faces'].items():
            u0,v0,u1,v1=[x*tex/16 for x in v['uv']]
            uv[face]={'uv':[round(u0,2),round(v0,2)],'uv_size':[round(u1-u0,2),round(v1-v0,2)]}
        cube={'origin':a,'size':[round(b[i]-a[i],3) for i in range(3)],'uv':uv}
        if e.get('rotation'): cube['pivot']=[0,1+yoff,0]; cube['rotation']=[0,e['rotation']['angle'],0]
        cubes.append(cube)
    for bn in G['bones']:
        if bn['name']=='base': bn['cubes']=cubes
        if bn['name']=='ring': bn['cubes']=[]
    json.dump(g,open(B+'geo_models/item/%s_geo.json'%name,'w'),indent=1)
os.makedirs(B+'geo_models/item',exist_ok=True)
make('armor_battery','armor_battery',2.6); make('armor_battery_large','armor_battery_large',0.0)
print('ok')

def core():
    g=json.load(open(B+'geo_models/throwable/frag_grenade_geo.json'))
    G=g['minecraft:geometry'][0]; G['description'].update({'identifier':'geometry.pg_evolution_core','texture_width':16,'texture_height':16})
    f={'uv':[0,0],'uv_size':[16,16]}
    face={k:dict(f) for k in ('north','east','south','west','up','down')}
    cubes=[{'origin':[-2.6,3.4,-2.6],'size':[5.2,5.2,5.2],'pivot':[0,6,0],'rotation':[45,45,0],'uv':face},
           {'origin':[-1.7,4.3,-1.7],'size':[3.4,3.4,3.4],'pivot':[0,6,0],'rotation':[0,45,45],'uv':face}]
    for bn in G['bones']:
        if bn['name']=='base': bn['cubes']=cubes
        if bn['name']=='ring': bn['cubes']=[]
    json.dump(g,open(B+'geo_models/item/evolution_core_geo.json','w'),indent=1)
core()
