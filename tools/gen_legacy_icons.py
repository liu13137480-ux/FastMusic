#!/usr/bin/env python3
"""生成 Android 4.4~4.4W(API 19/20) 用的 PNG 图标（高版本走 drawable-anydpi-v21 矢量）。
纯 Python 实现（无 PIL）：超采样 + zlib 写 PNG。
用法： python gen_legacy_icons.py <res_dir>
"""
import math, os, struct, sys, zlib


def write_png(path, w, h, rows):
    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
    raw = b"".join(b"\x00" + bytes(r) for r in rows)
    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(raw, 9))
    png += chunk(b"IEND", b"")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)


def lerp(a, b, t):
    return a + (b - a) * t


def in_round_rect(x, y, w, h, r):
    if x < 0 or y < 0 or x > w or y > h:
        return False
    cx = min(max(x, r), w - r)
    cy = min(max(y, r), h - r)
    return (x - cx) ** 2 + (y - cy) ** 2 <= r * r


# 108 视图坐标下的白色双八分音符（与 res/drawable-anydpi-v21/ic_launcher.xml 保持一致）
def _seg_dist(px, py, ax, ay, bx, by):
    vx, vy = bx - ax, by - ay
    wx, wy = px - ax, py - ay
    vv = vx * vx + vy * vy
    if vv == 0:
        return math.hypot(wx, wy)
    t = max(0.0, min(1.0, (wx * vx + wy * vy) / vv))
    return math.hypot(px - (ax + vx * t), py - (ay + vy * t))


def _in_rot_ellipse(px, py, cx, cy, rx, ry, deg):
    # 把点按相反方向旋转后代入椭圆方程
    a = math.radians(-deg)
    dx, dy = px - cx, py - cy
    x = dx * math.cos(a) - dy * math.sin(a)
    y = dx * math.sin(a) + dy * math.cos(a)
    return (x / rx) ** 2 + (y / ry) ** 2 <= 1.0


def launcher_note(x, y):
    # 符杆 + 斜连梁：圆头描边（半径 3.2）的折线
    r = 3.2
    if _seg_dist(x, y, 43.1, 70.4, 43.1, 37.2) <= r:
        return True
    if _seg_dist(x, y, 43.1, 37.2, 74.1, 31.6) <= r:
        return True
    if _seg_dist(x, y, 74.1, 31.6, 74.1, 70.4) <= r:
        return True
    # 两个 -22° 倾斜的椭圆音符头
    if _in_rot_ellipse(x, y, 33.8, 71.4, 11.6, 8.7, -22):
        return True
    if _in_rot_ellipse(x, y, 64.8, 71.4, 11.6, 8.7, -22):
        return True
    return False


# 24 视图坐标下的通知小图标（白色单音符）
def stat_note(x, y):
    if (x - 7.8) ** 2 + (y - 17.0) ** 2 <= 4.3 ** 2:
        return True
    if 7.4 <= x <= 9.8 and 3.0 <= y <= 17.0:
        return True
    if 9.6 <= x <= 15.6 and 3.0 <= y <= 5.6:
        return True
    return False


def render_launcher(size):
    ss = 3
    rows = []
    for py in range(size):
        row = bytearray()
        for px in range(size):
            r = g = b = a = 0.0
            for sy in range(ss):
                for sx in range(ss):
                    fx = (px + (sx + 0.5) / ss) / size * 108.0
                    fy = (py + (sy + 0.5) / ss) / size * 108.0
                    if not in_round_rect(fx, fy, 108.0, 108.0, 24.0):
                        continue
                    t = (fx + fy) / 216.0
                    if t < 0.52:
                        k = t / 0.52
                        cr = lerp(0x25, 0x63, k); cg = lerp(0x63, 0x5B, k); cb = lerp(0xEB, 0xFF, k)
                    else:
                        k = (t - 0.52) / 0.48
                        cr = lerp(0x63, 0xA8, k); cg = lerp(0x5B, 0x55, k); cb = lerp(0xFF, 0xF7, k)
                    if launcher_note(fx, fy):
                        cr = cg = cb = 255.0
                    r += cr; g += cg; b += cb; a += 255.0
            n = ss * ss
            row += bytes((int(round(r / n)), int(round(g / n)), int(round(b / n)), int(round(a / n))))
        rows.append(row)
    return rows


def render_stat(size):
    ss = 3
    rows = []
    for py in range(size):
        row = bytearray()
        for px in range(size):
            cov = 0
            for sy in range(ss):
                for sx in range(ss):
                    fx = (px + (sx + 0.5) / ss) / size * 24.0
                    fy = (py + (sy + 0.5) / ss) / size * 24.0
                    if stat_note(fx, fy):
                        cov += 1
            al = int(round(255.0 * cov / (ss * ss)))
            row += bytes((255, 255, 255, al))
        rows.append(row)
    return rows


def main():
    res = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "..", "res")
    launcher = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for q, sz in launcher.items():
        write_png(os.path.join(res, "drawable-%s" % q, "ic_launcher.png"), sz, sz, render_launcher(sz))
        write_png(os.path.join(res, "drawable-%s" % q, "ic_stat_music.png"), sz, sz, render_stat(sz))
        print("wrote", q, sz)


if __name__ == "__main__":
    main()
