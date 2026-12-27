# 檔案: make_special_throw_assets.py
# 目的: 特殊道具丟出類的 TaCZ 第一人稱模型 geo_models/throwable/special_throw_geo.json：
#   沿用破片手榴彈的骨架（手臂、握持節點、肩點完全一致）與動畫，只把彈體換成一顆方塊，六面都貼整張道具圖示（uv 0..16 對應整張貼圖，不管圖示實際大小）。
#   不使用任何 TaCZ／lrtactical 素材。
import json, os
RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'resources', 'assets', 'provinggrounds')
g = json.load(open(os.path.join(RES, 'geo_models', 'throwable', 'frag_grenade_geo.json'), encoding='utf-8'))
G = g['minecraft:geometry'][0]
G['description']['identifier'] = 'geometry.pg_special_throw'
G['description']['texture_width'] = 16
G['description']['texture_height'] = 16
face = {'uv': [0, 0], 'uv_size': [16, 16]}
cube = {'origin': [-2.5, 3.5, -2.5], 'size': [5, 5, 5], 'uv': {k: dict(face) for k in ('north', 'east', 'south', 'west', 'up', 'down')}}
for b in G['bones']:
    if b['name'] == 'base': b['cubes'] = [cube]
    elif b['name'] == 'ring': b['cubes'] = []
json.dump(g, open(os.path.join(RES, 'geo_models', 'throwable', 'special_throw_geo.json'), 'w', encoding='utf-8'), indent=1)
print('ok')
