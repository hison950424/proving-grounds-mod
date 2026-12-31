# 手持投擲物的走路晃動動畫：把 move_idle／walk／run 三個混合動畫（只動 root 骨）補進
# animations/throwable/frag_grenade.animation.json（不動其他動畫）。重跑 arms.py 後要再跑一次本檔。
# 幅度很小（位移 <0.5 單位、轉角 ~1 度），肩點離畫面外 240 像素以上，不會露肩。
import json, math
P = 'C:/mcdatapack/proving-grounds-mod/src/main/resources/assets/provinggrounds/animations/throwable/frag_grenade.animation.json'
d = json.load(open(P, encoding='utf-8'))
def cyc(k, steps=16):
    rot, pos = {}, {}
    for i in range(steps + 1):
        t = i / steps; a = 2 * math.pi * t
        rot[str(round(t, 4))] = [round(0.5 * k * math.cos(2 * a), 4), 0, round(1.2 * k * math.sin(a), 4)]
        pos[str(round(t, 4))] = [round(0.35 * k * math.sin(a), 4), round(-0.2 * k * (1 - math.cos(2 * a)), 4), 0]
    return {"loop": True, "animation_length": 1.0, "bones": {"root": {"rotation": rot, "position": pos}}}
d['animations']['move_idle'] = {"loop": True, "animation_length": 1.0,
    "bones": {"root": {"rotation": {"0.0": [0, 0, 0], "1.0": [0, 0, 0]}, "position": {"0.0": [0, 0, 0], "1.0": [0, 0, 0]}}}}
d['animations']['walk'] = cyc(1.0)
d['animations']['run'] = cyc(1.9)
json.dump(d, open(P, 'w', encoding='utf-8'), indent=1)
print('ok', list(d['animations']))
