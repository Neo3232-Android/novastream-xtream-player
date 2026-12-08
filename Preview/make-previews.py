#!/usr/bin/env python3
"""NovaStream premium preview mockups (NOT screenshots).

Cinematic near-black #05050A, ambient violet/magenta/cyan glow,
glassmorphism cards, accent gradient violet #8B5CF6 -> magenta #EC4899
-> cyan #22D3EE. Rendered at 3x and downscaled for anti-aliasing.
Output: 540x1170 PNGs next to this script.
"""
import math, os, random
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

SS = 3                      # supersample factor
W, H = 540, 1170            # logical canvas
OUT = os.path.dirname(os.path.abspath(__file__))

BG      = (5, 5, 10)
VIOLET  = (139, 92, 246)
MAGENTA = (236, 72, 153)
CYAN    = (34, 211, 238)
WHITE   = (255, 255, 255)
MUTED   = (201, 201, 220)
FAINT   = (167, 167, 190)
GOLD    = (251, 191, 36)
RED     = (239, 44, 62)
GREEN   = (52, 211, 153)

FONT_DIR = "/usr/share/fonts/truetype/noto"
def font(size, weight="Regular"):
    name = {"Regular": "NotoSans-Regular", "Medium": "NotoSans-Medium",
            "SemiBold": "NotoSansDisplay-SemiBold",
            "Bold": "NotoSansDisplay-Bold",
            "ExtraBold": "NotoSansDisplay-ExtraBold",
            "Black": "NotoSansDisplay-Black"}[weight]
    return ImageFont.truetype(f"{FONT_DIR}/{name}.ttf", int(size * SS))

def s(v):  return v * SS
def box(b): return tuple(s(v) for v in b)

# ---------------------------------------------------------------- primitives
def gradient(w, h, colors, diagonal=True):
    """Multi-stop gradient image (logical w,h -> supersampled pixels)."""
    pw, ph = max(2, int(s(w))), max(2, int(s(h)))
    x = np.linspace(0, 1, pw)[None, :]
    y = np.linspace(0, 1, ph)[:, None]
    t = (x * 0.72 + y * 0.28) if diagonal else np.broadcast_to(x, (ph, pw))
    stops = np.linspace(0, 1, len(colors))
    img = np.zeros((ph, pw, 3), dtype=np.float32)
    for ch in range(3):
        img[:, :, ch] = np.interp(t, stops, [c[ch] for c in colors])
    return Image.fromarray(img.astype(np.uint8), "RGB").convert("RGBA")

def rounded_mask(w, h, r):
    m = Image.new("L", (int(s(w)), int(s(h))), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, s(w) - 1, s(h) - 1], s(r), fill=255)
    return m

def paste_rounded(base, img, xy, r):
    x, y = xy
    w, h = img.width / SS, img.height / SS
    base.paste(img, (int(s(x)), int(s(y))), rounded_mask(w, h, r))

def overlay(base, draw_fn, region):
    """Draw with real alpha blending, confined to `region` (logical box)."""
    x0, y0, x1, y1 = [int(s(v)) for v in region]
    pad = int(s(4))
    layer = Image.new("RGBA", (x1 - x0 + 2 * pad, y1 - y0 + 2 * pad), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    draw_fn(d, pad - x0, pad - y0)          # offset so logical coords work
    base.alpha_composite(layer, (x0 - pad, y0 - pad))

def glass(base, b, r=24, fill_a=20, border_a=34, dark=False):
    fill = (10, 10, 20, 150) if dark else (255, 255, 255, fill_a)
    def fn(d, ox, oy):
        d.rounded_rectangle([s(b[0]) + ox, s(b[1]) + oy, s(b[2]) + ox, s(b[3]) + oy],
                            s(r), fill=fill, outline=(255, 255, 255, border_a),
                            width=max(1, int(s(1))))
    overlay(base, fn, b)

def shadow(base, b, r=28, blur=18, alpha=150, dy=10):
    layer = Image.new("RGBA", base.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).rounded_rectangle(
        [s(b[0]), s(b[1] + dy), s(b[2]), s(b[3] + dy)], s(r), fill=(0, 0, 0, alpha))
    base.alpha_composite(layer.filter(ImageFilter.GaussianBlur(s(blur))))

def text(base, xy, txt, fnt, fill=WHITE, anchor="la", spacing=0):
    d = ImageDraw.Draw(base)
    if not spacing:
        d.text((s(xy[0]), s(xy[1])), txt, font=fnt, fill=fill, anchor=anchor)
        return text_w(txt, fnt)
    widths = [text_w(c, fnt) for c in txt]
    total = sum(widths) + spacing * (len(txt) - 1)
    x = xy[0] - (total if anchor[0] == "r" else total / 2 if anchor[0] == "m" else 0)
    for c, cw in zip(txt, widths):
        d.text((s(x), s(xy[1])), c, font=fnt, fill=fill, anchor="l" + anchor[1])
        x += cw + spacing
    return total

def text_w(txt, fnt):
    b = ImageDraw.Draw(Image.new("RGBA", (4, 4))).textbbox((0, 0), txt, font=fnt)
    return (b[2] - b[0]) / SS

def fit_font(txt, size, weight, max_w):
    while size > 8 and text_w(txt, font(size, weight)) > max_w:
        size -= 0.5
    return font(size, weight)

def line(base, pts, fill, width=2.2):
    ImageDraw.Draw(base).line([(s(x), s(y)) for x, y in pts], fill=fill,
                              width=max(1, int(s(width))), joint="curve")

def poly(base, pts, fill):
    ImageDraw.Draw(base).polygon([(s(x), s(y)) for x, y in pts], fill=fill)

def ellipse(base, b, fill=None, outline=None, width=2):
    ImageDraw.Draw(base).ellipse(box(b), fill=fill, outline=outline,
                                 width=max(1, int(s(width))))

def star(base, cx, cy, r, fill=GOLD):
    pts = []
    for i in range(10):
        ang = -math.pi / 2 + i * math.pi / 5
        rad = r if i % 2 == 0 else r * 0.45
        pts.append((cx + rad * math.cos(ang), cy + rad * math.sin(ang)))
    poly(base, pts, fill)

def heart(base, cx, cy, r, fill):
    pts = []
    for i in range(40):
        t = 2 * math.pi * i / 40
        x = 16 * math.sin(t) ** 3
        y = 13 * math.cos(t) - 5 * math.cos(2 * t) - 2 * math.cos(3 * t) - math.cos(4 * t)
        pts.append((cx + x * r / 17, cy - y * r / 17))
    poly(base, pts, fill)

def play_tri(base, cx, cy, r, fill=WHITE):
    poly(base, [(cx - r * 0.55, cy - r), (cx - r * 0.55, cy + r),
                (cx + r * 0.95, cy)], fill)

# ---------------------------------------------------------------- icons
def icon(base, kind, cx, cy, r, color):
    """Clean vector icons; r = half-size in logical px."""
    d = ImageDraw.Draw(base)
    lw = max(1, int(s(2.1)))
    if kind == "home":                       # play triangle in soft ring
        d.ellipse(box((cx - r, cy - r, cx + r, cy + r)), outline=color, width=lw)
        play_tri(base, cx + 1, cy, r * 0.45, color)
    elif kind == "live":                     # TV + antenna
        line(base, [(cx - r * 0.55, cy - r * 1.05), (cx, cy - r * 0.45),
                    (cx + r * 0.55, cy - r * 1.05)], color, 2.1)
        d.rounded_rectangle(box((cx - r, cy - r * 0.45, cx + r, cy + r * 0.85)),
                            s(4), outline=color, width=lw)
        play_tri(base, cx + 0.5, cy + r * 0.2, r * 0.32, color)
    elif kind == "movies":                   # film frame
        d.rounded_rectangle(box((cx - r * 0.85, cy - r, cx + r * 0.85, cy + r)),
                            s(4), outline=color, width=lw)
        for fx in (-0.45, 0.45):
            line(base, [(cx + r * fx, cy - r), (cx + r * fx, cy + r)], color, 1.6)
        for fy in (-0.5, 0, 0.5):
            line(base, [(cx - r * 0.85, cy + r * fy), (cx - r * 0.45, cy + r * fy)], color, 1.6)
            line(base, [(cx + r * 0.45, cy + r * fy), (cx + r * 0.85, cy + r * fy)], color, 1.6)
    elif kind == "series":                   # stacked rects
        d.rounded_rectangle(box((cx - r * 0.55, cy - r, cx + r, cy + r * 0.55)),
                            s(4), outline=color, width=lw)
        d.rounded_rectangle(box((cx - r, cy - r * 0.55, cx + r * 0.55, cy + r)),
                            s(4), outline=color, width=lw)
    elif kind == "search":
        d.ellipse(box((cx - r * 0.85, cy - r * 0.85, cx + r * 0.35, cy + r * 0.35)),
                  outline=color, width=lw)
        line(base, [(cx + r * 0.28, cy + r * 0.28), (cx + r * 0.9, cy + r * 0.9)], color, 2.4)
    elif kind == "chevron_l":
        line(base, [(cx + r * 0.45, cy - r), (cx - r * 0.45, cy), (cx + r * 0.45, cy + r)], color, 2.4)
    elif kind == "chevron_r":
        line(base, [(cx - r * 0.45, cy - r), (cx + r * 0.45, cy), (cx - r * 0.45, cy + r)], color, 2.2)
    elif kind == "pause":
        for dx in (-r * 0.42, r * 0.42):
            d.rounded_rectangle(box((cx + dx - r * 0.2, cy - r, cx + dx + r * 0.2, cy + r)),
                                s(3), fill=color)
    elif kind == "lock":
        d.rounded_rectangle(box((cx - r * 0.75, cy - r * 0.1, cx + r * 0.75, cy + r)),
                            s(4), outline=color, width=lw)
        d.arc(box((cx - r * 0.45, cy - r, cx + r * 0.45, cy + r * 0.35)),
              180, 360, fill=color, width=lw)
        ellipse(base, (cx - 2, cy + r * 0.32, cx + 2, cy + r * 0.32 + 4), fill=color)
    elif kind == "pip":
        d.rounded_rectangle(box((cx - r, cy - r * 0.75, cx + r, cy + r * 0.75)),
                            s(4), outline=color, width=lw)
        d.rounded_rectangle(box((cx + r * 0.05, cy + r * 0.05, cx + r * 0.72, cy + r * 0.55)),
                            s(2), fill=color)
    elif kind == "aspect":                   # fullscreen corners
        for sx, sy in ((-1, -1), (1, -1), (-1, 1), (1, 1)):
            line(base, [(cx + sx * r, cy + sy * r * 0.35), (cx + sx * r, cy + sy * r),
                        (cx + sx * r * 0.35, cy + sy * r)], color, 2.2)
    elif kind == "speaker":
        poly(base, [(cx - r, cy - r * 0.3), (cx - r * 0.35, cy - r * 0.3),
                    (cx + r * 0.25, cy - r * 0.85), (cx + r * 0.25, cy + r * 0.85),
                    (cx - r * 0.35, cy + r * 0.3), (cx - r, cy + r * 0.3)], color)
        for rr in (0.55, 0.9):
            d.arc(box((cx + r * 0.1, cy - r * rr, cx + r * 0.1 + 2 * r * rr, cy + r * rr)),
                  -55, 55, fill=color, width=lw)

# ---------------------------------------------------------------- artwork
def scene(w, h, colors, seed=7, sun=(0.72, 0.30), dark_bottom=0.55):
    """Cinematic abstract landscape: gradient sky, glow sun, layered ridges."""
    img = gradient(w, h, colors)
    rnd = random.Random(seed)
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    for _ in range(90):                                   # stars
        x, y = rnd.uniform(0, w), rnd.uniform(0, h * 0.55)
        r = rnd.uniform(0.6, 1.8)
        d.ellipse(box((x - r, y - r, x + r, y + r)),
                  fill=(255, 255, 255, rnd.randint(60, 200)))
    sx, sy = w * sun[0], h * sun[1]                       # sun glow + disc
    for rr, a in ((h * 0.30, 26), (h * 0.19, 40), (h * 0.11, 62)):
        d.ellipse(box((sx - rr, sy - rr, sx + rr, sy + rr)), fill=(255, 210, 160, a))
    d.ellipse(box((sx - h * 0.052, sy - h * 0.052, sx + h * 0.052, sy + h * 0.052)),
              fill=(255, 236, 205, 255))
    img.alpha_composite(layer.filter(ImageFilter.GaussianBlur(s(6))))
    # light beams
    beams = Image.new("RGBA", img.size, (0, 0, 0, 0))
    bd = ImageDraw.Draw(beams)
    bd.polygon([(s(w * 0.05), s(h)), (s(w * 0.55), 0), (s(w * 0.72), 0),
                (s(w * 0.38), s(h))], fill=(255, 255, 255, 26))
    img.alpha_composite(beams.filter(ImageFilter.GaussianBlur(s(14))))
    # mountain ridges, back -> front
    for i, (base_y, amp, alpha) in enumerate(
            [(0.62, 0.16, 90), (0.74, 0.15, 140), (0.88, 0.13, 215)]):
        pts = [(0, h)]
        steps = 11
        heights = [rnd.uniform(0.15, 1.0) for _ in range(steps + 1)]
        heights = [(heights[max(0, k - 1)] + 2 * heights[k]
                    + heights[min(steps, k + 1)]) / 4 for k in range(steps + 1)]
        for k in range(steps + 1):
            pts.append((w * k / steps, h * base_y - h * amp * heights[k]))
        pts.append((w, h))
        ridge = Image.new("RGBA", img.size, (0, 0, 0, 0))
        ImageDraw.Draw(ridge).polygon([(s(x), s(y)) for x, y in pts],
                                      fill=(8, 6, 24, alpha))
        img.alpha_composite(ridge)
    if dark_bottom:                                       # vignette to black
        ramp = np.zeros((img.height, img.width, 4), dtype=np.uint8)
        a = np.linspace(0, 255 * dark_bottom, img.height) ** 1.6
        a = (a / a.max() * 255 * dark_bottom).astype(np.uint8)
        ramp[:, :, 3] = a[:, None]
        img.alpha_composite(Image.fromarray(ramp, "RGBA"))
    return img

def poster(w, h, colors, initial, seed):
    img = scene(w, h, colors, seed=seed, sun=(0.5, 0.34), dark_bottom=0.72)
    # oversized translucent initial
    fnt = font(h * 0.52, "Black")
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).text((s(w / 2), s(h * 0.40)), initial, font=fnt,
                               fill=(255, 255, 255, 52), anchor="mm")
    img.alpha_composite(layer)
    return img

def backdrop():
    img = Image.new("RGBA", (s(W), s(H)), BG + (255,))
    glow = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(glow)
    for (cx, cy, r, col, a) in [(-60, 90, 340, VIOLET, 105),
                                (600, 430, 320, MAGENTA, 78),
                                (-40, 1080, 330, CYAN, 62),
                                (560, 1120, 260, VIOLET, 70)]:
        d.ellipse(box((cx - r, cy - r, cx + r, cy + r)), fill=col + (a,))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(s(90))))
    return img

# ---------------------------------------------------------------- chrome
def status_bar(img):
    text(img, (34, 30), "9:41", font(15, "SemiBold"), WHITE, "lm")
    d = ImageDraw.Draw(img)
    x = W - 34
    d.rounded_rectangle(box((x - 27, 23, x, 37)), s(4),
                        outline=(255, 255, 255, 160), width=max(1, int(s(1.2))))
    d.rounded_rectangle(box((x - 24.5, 25.5, x - 8, 34.5)), s(2), fill=WHITE)
    for i in range(4):                                    # signal bars
        bx = x - 78 + i * 6
        d.rounded_rectangle(box((bx, 36 - 4 - i * 3, bx + 3.5, 36)), s(1.5), fill=WHITE)
    for rr in (5, 9, 13):                                 # wifi arcs
        d.arc(box((x - 46 - rr, 38 - rr, x - 46 + rr, 38 + rr)), 215, 325,
              fill=WHITE, width=max(1, int(s(1.8))))

def bottom_nav(img, selected):
    b = (24, H - 108, W - 24, H - 36)
    shadow(img, b, r=36, blur=16, alpha=170, dy=8)
    glass(img, b, r=36, dark=True, border_a=40)
    items = [("home", "Home"), ("live", "Live"), ("movies", "Movies"),
             ("series", "Series"), ("search", "Search")]
    slot = (b[2] - b[0]) / 5
    for i, (kind, label) in enumerate(items):
        cx = b[0] + slot * (i + 0.5)
        cy = (b[1] + b[3]) / 2
        if i == selected:
            pill = gradient(slot - 14, 56, [VIOLET, MAGENTA])
            paste_rounded(img, pill, (cx - (slot - 14) / 2, cy - 28), 28)
            icon(img, kind, cx, cy - 10, 11, WHITE)
            text(img, (cx, cy + 17), label, font(11, "Bold"), WHITE, "mm")
        else:
            icon(img, kind, cx, cy - 10, 11, FAINT)
            text(img, (cx, cy + 17), label, font(11, "Medium"), FAINT, "mm")

def mockup_label(img):
    text(img, (W - 16, H - 14), "Preview mockup — not a screenshot",
         font(9.5, "Medium"), (104, 104, 126), "rm")

def live_badge(img, x, y, anchor_left=True):
    fnt = font(10.5, "ExtraBold")
    w = 16 + text_w("LIVE", fnt) + 10
    bx = x if anchor_left else x - w
    d = ImageDraw.Draw(img)
    d.rounded_rectangle(box((bx, y, bx + w, y + 22)), s(11), fill=RED + (255,))
    ellipse(img, (bx + 8, y + 8, bx + 14, y + 14), fill=WHITE)
    text(img, (bx + 18, y + 11.5), "LIVE", fnt, WHITE, "lm", spacing=1.2)
    return w

def rating_badge(img, x, y, rating):
    fnt = font(11.5, "Bold")
    w = 24 + text_w(rating, fnt) + 9
    glass(img, (x, y, x + w, y + 24), r=12, dark=True, border_a=30)
    star(img, x + 14, y + 12, 6)
    text(img, (x + 24, y + 12.5), rating, fnt, WHITE, "lm")

def section_header(img, y, title, action="See all"):
    text(img, (28, y), title, font(20, "ExtraBold"), WHITE, "lm")
    if action:
        text(img, (W - 28, y), action, font(13.5, "SemiBold"), CYAN, "rm")

def progress(img, b, frac):
    d = ImageDraw.Draw(img)
    d.rounded_rectangle(box(b), s((b[3] - b[1]) / 2), fill=(72, 72, 94, 255))
    if frac > 0:
        bar = gradient((b[2] - b[0]) * frac, b[3] - b[1], [VIOLET, MAGENTA, CYAN],
                       diagonal=False)
        paste_rounded(img, bar, (b[0], b[1]), (b[3] - b[1]) / 2)

def finish(img, name):
    out = img.convert("RGB").resize((W, H), Image.LANCZOS)
    path = os.path.join(OUT, name)
    out.save(path, optimize=True)
    print(f"{name}: {out.width}x{out.height}  {os.path.getsize(path)/1024:.0f} KB")

# ---------------------------------------------------------------- HOME
def home():
    img = backdrop()
    status_bar(img)
    # top bar
    logo = gradient(48, 48, [VIOLET, MAGENTA, CYAN])
    shadow(img, (28, 58, 76, 106), r=15, blur=12, alpha=140, dy=6)
    paste_rounded(img, logo, (28, 58), 15)
    play_tri(img, 53, 82, 11, WHITE)
    text(img, (88, 74), "Nova", font(25, "ExtraBold"), WHITE, "lm")
    nw = text_w("Nova", font(25, "ExtraBold"))
    text(img, (88 + nw, 74), "Stream", font(25, "ExtraBold"), MAGENTA, "lm")
    text(img, (89, 97), "PREMIUM IPTV", font(9.5, "Bold"), FAINT, "lm", spacing=2.6)
    glass(img, (W - 116, 60, W - 72, 104), r=22)
    icon(img, "search", W - 94, 82, 10, WHITE)
    avatar = gradient(44, 44, [CYAN, VIOLET])
    paste_rounded(img, avatar, (W - 60, 60), 22)
    text(img, (W - 38, 83), "M", font(19, "ExtraBold"), WHITE, "mm")

    # hero carousel
    hb = (28, 124, W - 28, 464)
    shadow(img, hb, r=28, blur=22, alpha=180, dy=12)
    paste_rounded(img, scene(hb[2] - hb[0], hb[3] - hb[1],
                             [(43, 16, 101), (157, 23, 77), (12, 74, 110)],
                             seed=11, sun=(0.74, 0.30), dark_bottom=0.78),
                  (hb[0], hb[1]), 28)
    glass(img, hb, r=28, fill_a=0, border_a=42)
    glass(img, (hb[0] + 18, hb[1] + 18, hb[0] + 122, hb[1] + 44), r=13, dark=True)
    text(img, (hb[0] + 70, hb[1] + 31.5), "FEATURED", font(10.5, "ExtraBold"),
         WHITE, "mm", spacing=2.2)
    rating_badge(img, hb[2] - 18 - 62, hb[1] + 18, "8.7")
    text(img, (hb[0] + 22, hb[3] - 118), "Featured Premiere",
         font(31, "ExtraBold"), WHITE, "lm")
    star(img, hb[0] + 30, hb[3] - 84, 7.5)
    text(img, (hb[0] + 43, hb[3] - 83), "8.7  ·  2026  ·  Action  ·  2h 14m",
         font(14.5, "Medium"), (228, 228, 240), "lm")
    play_b = (hb[0] + 22, hb[3] - 62, hb[0] + 158, hb[3] - 16)
    paste_rounded(img, gradient(136, 46, [VIOLET, MAGENTA]), (play_b[0], play_b[1]), 23)
    play_tri(img, play_b[0] + 34, (play_b[1] + play_b[3]) / 2, 8, WHITE)
    text(img, (play_b[0] + 50, (play_b[1] + play_b[3]) / 2 + 1), "Play",
         font(16, "Bold"), WHITE, "lm")
    list_b = (hb[0] + 170, hb[3] - 62, hb[0] + 306, hb[3] - 16)
    glass(img, list_b, r=23, fill_a=34, border_a=52)
    text(img, ((list_b[0] + list_b[2]) / 2, (list_b[1] + list_b[3]) / 2 + 1),
         "+  My List", font(15.5, "SemiBold"), WHITE, "mm")
    # carousel dots
    cx = W / 2
    for i, (dw, col) in enumerate([(26, None), (8, FAINT), (8, FAINT), (8, FAINT)]):
        x = cx - 39 + sum([26, 8, 8, 8][:i]) + i * 8
        if col is None:
            paste_rounded(img, gradient(dw, 8, [VIOLET, MAGENTA], diagonal=False),
                          (x, 480), 4)
        else:
            ImageDraw.Draw(img).rounded_rectangle(box((x, 480, x + dw, 488)), s(4),
                                                  fill=(92, 92, 114, 255))

    # continue watching
    section_header(img, 522, "Continue Watching")
    cw = [("Midnight City", "S2 · E4 · 32 min left", 0.62,
           [(30, 27, 75), (109, 40, 217)], "M", 21),
          ("Ocean Deep", "1h 05m left", 0.34,
           [(8, 47, 73), (14, 116, 144)], "O", 22),
          ("Solaris", "48 min left", 0.8,
           [(80, 7, 36), (190, 24, 93)], "S", 23)]
    for i, (title, sub, frac, cols, initial, seed) in enumerate(cw):
        x = 28 + i * 226
        card = (x, 546, x + 210, 700)
        glass(img, card, r=22)
        paste_rounded(img, poster(210 - 16, 88, cols, initial, seed), (x + 8, 554), 16)
        ellipse(img, (x + 89, 578, x + 121, 610), fill=(5, 5, 12, 150),
                outline=(255, 255, 255, 90), width=1.2)
        play_tri(img, x + 106, 594, 7, WHITE)
        text(img, (x + 16, 662), title, fit_font(title, 15.5, "Bold", 178), WHITE, "lm")
        text(img, (x + 16, 683), sub, font(12, "Medium"), MUTED, "lm")
        # progress sits on poster bottom edge
        progress(img, (x + 16, 632, x + 194, 637), frac)

    # trending movies
    section_header(img, 734, "Trending Movies")
    movies = [("Neon Harbor", "8.9", [(76, 29, 149), (219, 39, 119)], "N", 31),
              ("The Last Signal", "8.4", [(12, 74, 110), (8, 145, 178)], "L", 32),
              ("Emberfall", "9.1", [(124, 45, 18), (220, 38, 38)], "E", 33),
              ("Aurora", "8.2", [(6, 78, 59), (13, 148, 136)], "A", 34)]
    for i, (title, rating, cols, initial, seed) in enumerate(movies):
        x = 28 + i * 143
        paste_rounded(img, poster(127, 190, cols, initial, seed), (x, 758), 20)
        glass(img, (x, 758, x + 127, 948), r=20, fill_a=0, border_a=36)
        rating_badge(img, x + 10, 768, rating)
        text(img, (x + 4, 966), title, fit_font(title, 14, "Bold", 122), WHITE, "lm")
        text(img, (x + 4, 986), "2026 · Movie", font(11.5, "Medium"), FAINT, "lm")

    # account strip
    ab = (28, 1006, W - 28, 1052)
    glass(img, ab, r=23)
    ellipse(img, (ab[0] + 18, 1023, ab[0] + 28, 1033), fill=GREEN)
    text(img, (ab[0] + 38, 1030), "Premium account active",
         font(14, "SemiBold"), WHITE, "lm")
    text(img, (ab[2] - 18, 1030), "Renews 12 Dec 2027", font(12.5, "Medium"),
         MUTED, "rm")

    bottom_nav(img, 0)
    mockup_label(img)
    finish(img, "home-preview.png")

# ---------------------------------------------------------------- LIVE GRID
def live():
    img = backdrop()
    status_bar(img)
    text(img, (28, 86), "Live TV", font(36, "ExtraBold"), WHITE, "lm")
    text(img, (29, 118), "12,480 CHANNELS · UPDATED NOW", font(10, "Bold"),
         FAINT, "lm", spacing=2.2)
    glass(img, (W - 72, 64, W - 28, 108), r=22)
    heart(img, W - 50, 87, 11, MAGENTA)

    sb = (28, 140, W - 28, 192)
    glass(img, sb, r=26)
    icon(img, "search", 56, 166, 10, MUTED)
    text(img, (78, 167), "Search channels, sports, news…",
         font(15, "Medium"), FAINT, "lm")

    chips = [("All", True), ("Sports", False), ("News", False),
             ("Movies", False), ("Kids", False)]
    x = 28
    for label, active in chips:
        w = text_w(label, font(14.5, "SemiBold")) + 40
        if active:
            paste_rounded(img, gradient(w, 42, [VIOLET, MAGENTA]), (x, 210), 21)
            text(img, (x + w / 2, 232), label, font(14.5, "Bold"), WHITE, "mm")
        else:
            glass(img, (x, 210, x + w, 252), r=21)
            text(img, (x + w / 2, 232), label, font(14.5, "SemiBold"), MUTED, "mm")
        x += w + 10

    channels = [
        ("NS", "Nova Sports", "Sports", [VIOLET, MAGENTA], True),
        ("C1", "Cinema One", "Movies", [(219, 39, 119), (249, 115, 22)], False),
        ("N24", "News 24", "News", [(2, 132, 199), CYAN], True),
        ("KZ", "Kids Zone", "Kids", [(217, 119, 6), (234, 179, 8)], False),
        ("ML", "Music Live", "Music", [(147, 51, 234), (219, 39, 119)], False),
        ("DW", "Docu World", "Documentary", [(5, 150, 105), (52, 211, 153)], True),
        ("FH", "Football HD", "Sports", [(22, 163, 74), (132, 204, 22)], False),
        ("DP", "Drama Plus", "Series", [(190, 24, 93), (124, 58, 237)], False),
        ("AM", "Action Max", "Movies", [(220, 38, 38), (249, 115, 22)], True),
        ("N4", "Nature 4K", "Documentary", [(13, 148, 136), CYAN], False),
        ("CC", "Comedy Co", "Comedy", [(234, 88, 12), (234, 179, 8)], False),
        ("SH", "Series Hub", "Series", [(79, 70, 229), (147, 51, 234)], True),
    ]
    tile_w, tile_h, gap, top = 152, 172, 14, 274
    for i, (initials, name, cat, cols, fav) in enumerate(channels):
        x = 28 + (i % 3) * (tile_w + gap)
        y = top + (i // 3) * (tile_h + gap)
        glass(img, (x, y, x + tile_w, y + tile_h), r=24)
        cx = x + tile_w / 2
        ring = gradient(68, 68, cols)
        paste_rounded(img, ring, (cx - 34, y + 20), 34)
        ellipse(img, (cx - 30, y + 24, cx + 30, y + 84), fill=(12, 12, 24, 255))
        text(img, (cx, y + 55), initials,
             fit_font(initials, 21, "ExtraBold", 52), WHITE, "mm")
        if fav:
            heart(img, x + tile_w - 22, y + 24, 9, MAGENTA)
        text(img, (cx, y + 108), name, fit_font(name, 15, "Bold", tile_w - 16),
             WHITE, "mm")
        text(img, (cx, y + 130), cat, font(11.5, "Medium"), FAINT, "mm")
        live_badge(img, cx - 31, y + tile_h - 34)

    bottom_nav(img, 1)
    mockup_label(img)
    finish(img, "live-grid-preview.png")

# ---------------------------------------------------------------- PLAYER
def player():
    img = backdrop()
    # video area, full-bleed top with rounded bottom corners
    vh = 624
    video = scene(W, vh, [(30, 10, 80), (134, 25, 143), (8, 47, 73)],
                  seed=41, sun=(0.80, 0.27), dark_bottom=0.62)
    mask = Image.new("L", video.size, 0)
    md = ImageDraw.Draw(mask)
    md.rectangle([0, 0, s(W), s(vh - 32)], fill=255)
    md.rounded_rectangle([0, s(vh - 64), s(W), s(vh)], s(32), fill=255)
    img.paste(video, (0, 0), mask)
    status_bar(img)

    # glass top bar
    glass(img, (20, 56, 64, 100), r=22, dark=True, border_a=44)
    icon(img, "chevron_l", 43, 78, 9, WHITE)
    text(img, (78, 71), "Nova Sports HD", font(19, "ExtraBold"), WHITE, "lm")
    text(img, (78, 93), "Matchday Live · Premier League", font(12.5, "Medium"),
         (220, 220, 235), "lm")
    live_badge(img, W - 20, 66, anchor_left=False)

    # center transport
    for cx, label in ((150, "-10"), (W - 150, "+10")):
        glass(img, (cx - 27, 276, cx + 27, 330), r=27, dark=True, border_a=44)
        d = ImageDraw.Draw(img)
        if label.startswith("-"):
            d.arc(box((cx - 13, 290, cx + 13, 316)), 60, 400, fill=WHITE,
                  width=max(1, int(s(2.2))))
            poly(img, [(cx - 16, 288), (cx - 5, 290), (cx - 12, 299)], WHITE)
        else:
            d.arc(box((cx - 13, 290, cx + 13, 316)), -220, 120, fill=WHITE,
                  width=max(1, int(s(2.2))))
            poly(img, [(cx + 16, 288), (cx + 5, 290), (cx + 12, 299)], WHITE)
        text(img, (cx, 304), "10", font(11.5, "Bold"), WHITE, "mm")
    ring = gradient(88, 88, [VIOLET, MAGENTA, CYAN])
    paste_rounded(img, ring, (W / 2 - 44, 259), 44)
    ellipse(img, (W / 2 - 40, 263, W / 2 + 40, 343), fill=(10, 10, 20, 215))
    icon(img, "pause", W / 2, 303, 17, WHITE)

    # bottom glass control bar
    cb = (20, 492, W - 20, 600)
    glass(img, cb, r=26, dark=True, border_a=46)
    # hero seek bar: buffered + thick gradient fill + preview bubble
    d = ImageDraw.Draw(img)
    d.rounded_rectangle(box((42, 514, W - 42, 526)), s(6), fill=(72, 72, 94, 255))
    buf_x = 42 + (W - 84) * 0.68
    d.rounded_rectangle(box((42, 514, buf_x, 526)), s(6), fill=(190, 190, 215, 160))
    progress(img, (42, 514, W - 42, 526), 0.46)
    knob_x = 42 + (W - 84) * 0.46
    glass(img, (knob_x - 62, 472, knob_x + 62, 502), r=15, dark=True, border_a=60)
    text(img, (knob_x, 487), "42:10 / -1:03:20", font(12.5, "Bold"), WHITE, "mm")
    paste_rounded(img, gradient(30, 30, [VIOLET, MAGENTA, CYAN]), (knob_x - 15, 505), 15)
    ellipse(img, (knob_x - 6, 514, knob_x + 6, 526), fill=WHITE)
    text(img, (42, 543), "1:12:40", font(12.5, "SemiBold"), WHITE, "lm")
    text(img, (W - 42, 543), "-1:24:10", font(12.5, "Medium"), MUTED, "rm")
    controls = ["1x", "aspect", "CC", "speaker", "pip", "lock"]
    slot = (W - 84) / len(controls)
    for i, kind in enumerate(controls):
        cx = 42 + slot * (i + 0.5)
        cy = 574
        if kind == "1x":
            text(img, (cx, cy), "1×", font(15, "Bold"), WHITE, "mm")
        elif kind == "CC":
            d = ImageDraw.Draw(img)
            d.rounded_rectangle(box((cx - 16, cy - 11, cx + 16, cy + 11)), s(5),
                                outline=WHITE, width=max(1, int(s(1.8))))
            text(img, (cx, cy + 1), "CC", font(11, "ExtraBold"), WHITE, "mm")
        else:
            icon(img, kind, cx, cy, 12, WHITE)

    # title block
    text(img, (28, 662), "Matchday Live", font(26, "ExtraBold"), WHITE, "lm")
    x = 28
    for chip in ("4K", "HDR", "Dolby Audio"):
        w = text_w(chip, font(11, "Bold")) + 24
        glass(img, (x, 686, x + w, 712), r=13)
        text(img, (x + w / 2, 700), chip, font(11, "Bold"), CYAN, "mm")
        x += w + 9
    text(img, (28, 738), "Full match coverage with studio analysis,",
         font(14.5, "Medium"), MUTED, "lm")
    text(img, (28, 760), "replays and multi-language commentary.",
         font(14.5, "Medium"), MUTED, "lm")

    # up next
    section_header(img, 806, "Up Next", action=None)
    rows = [("FH", "Football HD", "Post-match show · 21:00", [GREEN, CYAN], False),
            ("NS", "Nova Sports 2", "Tennis final · Live now", [VIOLET, MAGENTA], True),
            ("C1", "Cinema One", "Neon Harbor · 22:30", [MAGENTA, (249, 115, 22)], False)]
    for i, (initials, name, sub, cols, is_live) in enumerate(rows):
        y = 832 + i * 88
        glass(img, (28, y, W - 28, y + 76), r=22)
        paste_rounded(img, gradient(52, 52, cols), (44, y + 12), 26)
        ellipse(img, (47, y + 15, 93, y + 61), fill=(12, 12, 24, 255))
        text(img, (70, y + 39), initials, font(16, "ExtraBold"), WHITE, "mm")
        text(img, (112, y + 28), name, font(16.5, "Bold"), WHITE, "lm")
        text(img, (112, y + 52), sub, font(13, "Medium"), MUTED, "lm")
        if is_live:
            live_badge(img, W - 46, y + 27, anchor_left=False)
        else:
            icon(img, "chevron_r", W - 56, y + 38, 8, FAINT)

    mockup_label(img)
    finish(img, "player-preview.png")

if __name__ == "__main__":
    home()
    live()
    player()
