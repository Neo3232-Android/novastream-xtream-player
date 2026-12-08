#!/usr/bin/env python3
"""NovaStream UI preview mockups (NOT screenshots) drawn from the app's design
tokens: deep navy #070B1A, card #16203F, indigo #3D5AFE -> violet #7C4DFF ->
cyan #00B8D4 gradient, rounded 16dp cards."""
import math, random
from PIL import Image, ImageDraw, ImageFont

W, H = 540, 1170
NAVY = (7, 11, 26); SURFACE = (14, 21, 46); CARD = (22, 32, 63); SOFT = (27, 39, 73)
INDIGO = (61, 90, 254); VIOLET = (124, 77, 255); CYAN = (0, 184, 212)
WHITE = (232, 236, 250); MUTED = (167, 176, 208); GOLD = (255, 193, 7); PINK = (255, 64, 129)

def font(size, bold=False):
    path = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf" if bold else \
           "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
    return ImageFont.truetype(path, size)

def lerp(a, b, t): return tuple(int(a[i] + (b[i]-a[i])*t) for i in range(3))

def grad(draw, box, c1, c2, horizontal=True):
    x0,y0,x1,y1 = box
    steps = int(x1-x0) if horizontal else int(y1-y0)
    for i in range(max(steps,1)):
        c = lerp(c1, c2, i/max(steps-1,1))
        if horizontal: draw.line([(x0+i,y0),(x0+i,y1)], fill=c)
        else: draw.line([(x0,y0+i),(x1,y0+i)], fill=c)

def base():
    img = Image.new("RGB", (W,H), NAVY)
    d = ImageDraw.Draw(img, "RGBA")
    grad(d, (0,0,W,420), (16,26,62), NAVY, horizontal=False)
    return img, d

def label(d, text="PREVIEW MOCKUP — not a screenshot"):
    d.rounded_rectangle([W//2-170, H-168, W//2+170, H-130], 19, fill=(0,0,0,190))
    tw = d.textlength(text, font=font(17, True))
    d.text(((W-tw)/2, H-160), text, font=font(17, True), fill=GOLD)

def nav(d, active):
    d.rectangle([0, H-118, W, H], fill=SURFACE)
    items = ["Home","Live","Movies","Series","Search","DL","Settings"]
    cw = W/len(items)
    for i, name in enumerate(items):
        cx = cw*i + cw/2
        if i == active:
            d.rounded_rectangle([cx-34, H-108, cx+34, H-66], 21, fill=INDIGO)
        d.ellipse([cx-9, H-97, cx+9, H-79], outline=WHITE if i==active else MUTED, width=3)
        tw = d.textlength(name, font=font(15))
        d.text((cx-tw/2, H-60), name, font=font(15), fill=WHITE if i==active else MUTED)

def poster(d, box, seed, title):
    rng = random.Random(seed)
    c1 = lerp(INDIGO, VIOLET, rng.random()); c2 = lerp(VIOLET, CYAN, rng.random())
    x0,y0,x1,y1 = box
    grad(d, box, c1, c2, horizontal=False)
    for _ in range(14):
        cx, cy = rng.uniform(x0,x1), rng.uniform(y0,y1); r = rng.uniform(2,7)
        d.ellipse([cx-r,cy-r,cx+r,cy+r], fill=(255,255,255,70))
    d.polygon([(x0+18,y1-58),(x0+58,y1-34),(x0+18,y1-10)], fill=(255,255,255,220))
    d.rounded_rectangle(box, 16, outline=(255,255,255,40), width=2)

def card(d, x, y, w, h, title, rating=None, live=False, seed=1):
    d.rounded_rectangle([x,y,x+w,y+h], 16, fill=CARD)
    ph = h-64
    poster(d, (x,y,x+w,y+ph), seed, title)
    # heart
    hx, hy = x+w-26, y+14
    d.ellipse([hx-13,hy-13,hx+13,hy+13], fill=(0,0,0,90))
    d.text((hx-8,hy-11), "♥", font=font(19), fill=PINK if seed%3==0 else WHITE)
    if live:
        d.rounded_rectangle([x+10,y+10,x+62,y+34], 6, fill=(211,47,47))
        d.text((x+17,y+13), "LIVE", font=font(15,True), fill=(255,255,255))
    d.text((x+12,y+ph+8), title[:18], font=font(18,True), fill=WHITE)
    if rating:
        d.text((x+12,y+ph+34), f"★ {rating}", font=font(16), fill=GOLD)

def chip(d, x, y, text, selected=False):
    tw = int(d.textlength(text, font=font(17))) + 34
    if selected:
        grad(d, (x,y,x+tw,y+40), INDIGO, VIOLET)
        d.rounded_rectangle([x,y,x+tw,y+40], 20, outline=(255,255,255,60), width=1)
    else:
        d.rounded_rectangle([x,y,x+tw,y+40], 20, fill=SOFT)
    d.text((x+17,y+9), text, font=font(17), fill=WHITE)
    return x+tw+10

# ---------------- Home ----------------
img, d = base()
d.text((28,36), "NovaStream", font=font(40,True), fill=WHITE)
grad(d, (28,88,210,94), INDIGO, CYAN)
d.text((28,106), "My Xtream account", font=font(19), fill=MUTED)
d.rounded_rectangle([28,146,W-28,262], 18, fill=CARD)
d.text((48,164), "Account", font=font(21,True), fill=WHITE)
d.text((48,198), "Status: Active", font=font(18), fill=MUTED)
d.text((48,226), "Expires: 08 Dec 2027   ·   Connections: 1 / 2", font=font(18), fill=MUTED)
for i,(n,l) in enumerate([("1,248","Live"),("8,930","Movies"),("2,415","Series")]):
    x = 28+i*168
    d.rounded_rectangle([x,282,x+152,378], 18, fill=CARD)
    tw=d.textlength(n,font=font(30,True)); d.text((x+(152-tw)/2,300),n,font=font(30,True),fill=WHITE)
    tw=d.textlength(l,font=font(17)); d.text((x+(152-tw)/2,340),l,font=font(17),fill=MUTED)
d.text((28,402), "Continue watching", font=font(25,True), fill=WHITE)
for i,t in enumerate(["Dune: Part Two","The Bear S3","Interstellar"]):
    x=28+i*262
    if x+240>W: break
    d.rounded_rectangle([x,442,x+240,592],16,fill=CARD)
    poster(d,(x,442,x+240,536),10+i,t)
    d.text((x+12,544),t,font=font(17,True),fill=WHITE)
    d.rounded_rectangle([x+12,574,x+228,580],3,fill=SOFT)
    d.rounded_rectangle([x+12,574,x+12+int(216*(0.65-0.2*i)),580],3,fill=CYAN)
d.text((28,622), "Favorites", font=font(25,True), fill=WHITE)
for i,t in enumerate(["News HD","Cinema One","Sports Live"]):
    card(d, 28+i*168, 662, 152, 262, t, rating="8.4" if i else None, live=(i!=1), seed=20+i)
nav(d,0); label(d)
img.save("Preview/home-preview.png")

# ---------------- Live grid ----------------
img, d = base()
d.text((28,36), "Live TV", font=font(36,True), fill=WHITE)
d.rounded_rectangle([28,96,W-28,152], 16, fill=SOFT)
d.text((48,112), "⌕  Search…", font=font(19), fill=MUTED)
x=28
for i,t in enumerate(["All","News","Sports","Movies","Kids","Music"]):
    x=chip(d,x,172,t,selected=(i==0))
    if x>W-90: break
d.text((28,230), "1,248 items", font=font(16), fill=MUTED)
titles=["News HD","Sports Live","Cinema One","Kids World","Music Box","Docu Earth",
        "Action Max","Series Hub","Weather Now"]
for i,t in enumerate(titles):
    col,row=i%3,i//3
    card(d, 28+col*168, 262+row*272, 152, 252, t, live=True, seed=40+i)
nav(d,1); label(d)
img.save("Preview/live-grid-preview.png")

# ---------------- Player (landscape in portrait frame) ----------------
img, d = base()
grad(d,(0,300,W,760),(20,30,80),(5,8,20),horizontal=False)
rng=random.Random(7)
for _ in range(60):
    cx,cy=rng.uniform(0,W),rng.uniform(300,760);r=rng.uniform(1,4)
    d.ellipse([cx-r,cy-r,cx+r,cy+r],fill=(255,255,255,120))
d.ellipse([W//2-90,440,W//2+90,620],outline=(255,255,255,50),width=3)
d.rectangle([0,300,W,356],fill=(0,0,0,115))
d.text((24,314),"←",font=font(28,True),fill=WHITE)
d.text((66,316),"Cinema One — Dune: Part Two",font=font(20,True),fill=WHITE)
d.rounded_rectangle([W-86,312,W-24,342],6,fill=(211,47,47))
d.text((W-76,316),"LIVE",font=font(17,True),fill=(255,255,255))
# center controls
for cx,sym in [(W//2-120,"↺10"),(W//2,"❚❚"),(W//2+120,"10↻")]:
    r=44 if sym=="❚❚" else 34
    d.ellipse([cx-r,530-r,cx+r,530+r],fill=(0,0,0,130))
    tw=d.textlength(sym,font=font(24,True)); d.text((cx-tw/2,516),sym,font=font(24,True),fill=WHITE)
d.rectangle([0,668,W,760],fill=(0,0,0,115))
d.text((24,690),"1:12:40",font=font(17),fill=WHITE)
d.rounded_rectangle([120,698,W-110,706],4,fill=(255,255,255,70))
d.rounded_rectangle([120,698,120+int((W-230)*0.55),706],4,fill=INDIGO)
d.ellipse([120+int((W-230)*0.55)-9,693,120+int((W-230)*0.55)+9,711],fill=WHITE)
d.text((W-96,690),"2:46:00",font=font(17),fill=WHITE)
d.text((W-300,724),"1.0x   ⛶   ♪   CC",font=font(19),fill=WHITE)
d.text((28,800),"Custom controls · PiP · zap · tracks · speed",font=font(19),fill=MUTED)
d.text((28,834),"Swipe left = brightness · right = volume",font=font(19),fill=MUTED)
d.text((28,868),"Double-tap = ±10s · lock · aspect fit/fill/zoom",font=font(19),fill=MUTED)
label(d)
img.save("Preview/player-preview.png")
print("previews written")
