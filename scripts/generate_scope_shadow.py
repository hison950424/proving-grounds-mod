"""產生高倍鏡動態視差殘影（Scope Shadow）貼圖：textures/gui/scope_shadow.png。

16 格橫排（每格 256×256），第 i 格＝清晰圓相對鏡框位移 s＝(i+1)/16（以鏡框內緣半徑為 1）：
鏡框內（半徑 0.985，2026-12 嚴格內圓裁切：連羽化邊都在鏡框內緣以內，不蓋到薄框與外景）、清晰圓外的部分是黑色月牙，月牙一律在 +x（右）側，
客戶端 ClientGunHudAndAds 依 ScopeShadow.angleRad() 轉到正確方向，相鄰兩格交叉淡入淡出。
羽化寬度隨位移變寬（位移小＝細邊淡影、位移大＝厚月牙），邊緣做 smoothstep，沒有硬邊。

用法：py scripts/generate_scope_shadow.py（只用標準函式庫）。
"""
import math
import struct
import zlib
from pathlib import Path

FRAMES = 16
SIZE = 256
RIM = 0.985         # 圓遮罩半徑（鏡框內緣為 1；2026-12 由 1.03 內縮，月牙不出框）
MAX_ALPHA = 0.94
OUT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/provinggrounds/textures/gui/scope_shadow.png"


def smoothstep(a: float, b: float, x: float) -> float:
    if x <= a:
        return 0.0
    if x >= b:
        return 1.0
    t = (x - a) / (b - a)
    return t * t * (3.0 - 2.0 * t)


def frame_alpha(s: float, u: float, v: float) -> float:
    r = math.hypot(u, v)
    aa = 2.0 / SIZE
    inside = 1.0 - smoothstep(RIM - aa, RIM + aa, r)
    if inside <= 0.0:
        return 0.0
    d = math.hypot(u + s, v)          # 清晰圓中心往左移 s → 月牙在右
    f = 0.10 + 0.32 * s
    shadow = smoothstep(1.0 - f * 0.65, 1.0 + f * 0.35, d)
    return inside * shadow * MAX_ALPHA


def main() -> None:
    w, h = SIZE * FRAMES, SIZE
    rows = []
    for y in range(h):
        row = bytearray([0])
        v = (y + 0.5) / SIZE * 2.0 - 1.0
        for i in range(FRAMES):
            s = (i + 1) / FRAMES
            for x in range(SIZE):
                u = (x + 0.5) / SIZE * 2.0 - 1.0
                a = int(round(frame_alpha(s, u * 1.04, v * 1.04) * 255.0))
                row += bytes((0, 0, 0, a))
        rows.append(bytes(row))

    def chunk(t: bytes, d: bytes) -> bytes:
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

    png = (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
           + chunk(b"IDAT", zlib.compress(b"".join(rows), 9)) + chunk(b"IEND", b""))
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_bytes(png)
    (OUT.parent / (OUT.name + ".mcmeta")).write_text('{\n  "texture": {\n    "blur": true,\n    "clamp": true\n  }\n}\n', encoding="utf-8")
    print(f"wrote {OUT} ({w}x{h}, {len(png)} bytes)")


if __name__ == "__main__":
    main()
