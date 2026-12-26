"""Generates Lanista Sync's artwork: the adaptive app icon and the illustrations.

Every picture is described once as a small scene (paths and named groups) and written both as
an Android vector drawable and as an SVG. The SVGs are previews and the source for the
homepage and the store graphics. Group and path names are the hooks for the animated vector
drawables (see gen_anim.py).

Run from the project folder:
    python3 tools/gen_art.py [res dir] [svg dir]
"""
import math
import os
import sys

RES = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/res"
SVG = sys.argv[2] if len(sys.argv) > 2 else "build/art"

# Brand colours, the same as Brand in ui/theme/Color.kt
TEAL = "#0E8C78"
TEAL_DEEP = "#00483F"
TEAL_LIGHT = "#5FD4BC"
AMBER = "#F5A524"
CORAL = "#FF7A59"
WHITE = "#FFFFFF"
INK = "#12332E"


def f(v):
    return f"{v:.2f}".rstrip("0").rstrip(".")


# ---------------------------------------------------------------- shapes (SVG path syntax)

def rrect(x, y, w, h, r):
    r = min(r, w / 2, h / 2)
    return (f"M{f(x + r)},{f(y)} H{f(x + w - r)} A{f(r)},{f(r)} 0 0,1 {f(x + w)},{f(y + r)} "
            f"V{f(y + h - r)} A{f(r)},{f(r)} 0 0,1 {f(x + w - r)},{f(y + h)} "
            f"H{f(x + r)} A{f(r)},{f(r)} 0 0,1 {f(x)},{f(y + h - r)} "
            f"V{f(y + r)} A{f(r)},{f(r)} 0 0,1 {f(x + r)},{f(y)} Z")


def circle(cx, cy, r):
    """Full circle, clockwise from the top, so trimPath starts at 12 o'clock."""
    return (f"M{f(cx)},{f(cy - r)} A{f(r)},{f(r)} 0 1,1 {f(cx)},{f(cy + r)} "
            f"A{f(r)},{f(r)} 0 1,1 {f(cx)},{f(cy - r)} Z")


def ring(cx, cy, r):
    """Open circle (no Z), clockwise from the top: for strokes that are trimmed."""
    return (f"M{f(cx)},{f(cy - r)} A{f(r)},{f(r)} 0 1,1 {f(cx)},{f(cy + r)} "
            f"A{f(r)},{f(r)} 0 1,1 {f(cx)},{f(cy - r)}")


def ring_len(r):
    return 2 * math.pi * r


def arrowhead(tip, frm, size):
    """Open arrowhead (two strokes) at tip, pointing away from frm."""
    dx, dy = tip[0] - frm[0], tip[1] - frm[1]
    n = math.hypot(dx, dy)
    dx, dy = dx / n, dy / n
    pts = []
    for a in (math.radians(32), -math.radians(32)):
        rx = dx * math.cos(a) - dy * math.sin(a)
        ry = dx * math.sin(a) + dy * math.cos(a)
        pts.append((tip[0] - rx * size, tip[1] - ry * size))
    return f"M{f(pts[0][0])},{f(pts[0][1])} L{f(tip[0])},{f(tip[1])} L{f(pts[1][0])},{f(pts[1][1])}"


def dumbbell(cx, cy, w):
    """Horizontal dumbbell, w wide, centred on (cx, cy)."""
    s = w / 39.0
    parts = [
        (-19.5, -7.0, 4.5, 14.0, 1.6),   # outer plate, left
        (-14.5, -11.5, 6.0, 23.0, 2.0),  # inner plate, left
        (-9.0, -2.0, 18.0, 4.0, 1.2),    # bar
        (8.5, -11.5, 6.0, 23.0, 2.0),    # inner plate, right
        (15.0, -7.0, 4.5, 14.0, 1.6),    # outer plate, right
    ]
    return " ".join(rrect(cx + x * s, cy + y * s, ww * s, h * s, r * s) for x, y, ww, h, r in parts)


def heart(cx, cy, s):
    """Heart, about s wide, centred on (cx, cy)."""
    top = cy - s * 0.22
    return (f"M{f(cx)},{f(cy + s * 0.42)} "
            f"C{f(cx - s * 0.62)},{f(cy + s * 0.02)} {f(cx - s * 0.56)},{f(top - s * 0.32)} {f(cx - s * 0.26)},{f(top - s * 0.3)} "
            f"C{f(cx - s * 0.12)},{f(top - s * 0.29)} {f(cx - s * 0.03)},{f(top - s * 0.2)} {f(cx)},{f(top - s * 0.1)} "
            f"C{f(cx + s * 0.03)},{f(top - s * 0.2)} {f(cx + s * 0.12)},{f(top - s * 0.29)} {f(cx + s * 0.26)},{f(top - s * 0.3)} "
            f"C{f(cx + s * 0.56)},{f(top - s * 0.32)} {f(cx + s * 0.62)},{f(cy + s * 0.02)} {f(cx)},{f(cy + s * 0.42)} Z")


def check(cx, cy, s):
    return f"M{f(cx - s * 0.5)},{f(cy + s * 0.02)} L{f(cx - s * 0.14)},{f(cy + s * 0.36)} L{f(cx + s * 0.52)},{f(cy - s * 0.32)}"


def pulse(x0, x1, y, h):
    """ECG line from x0 to x1 around baseline y."""
    w = x1 - x0
    pts = [(0, 0), (0.32, 0), (0.4, -0.45), (0.5, 0.9), (0.58, -1.0), (0.66, 0.2), (0.72, 0), (1, 0)]
    return "M" + " L".join(f"{f(x0 + px * w)},{f(y + py * h)}" for px, py in pts)


def star(cx, cy, r):
    """Four-pointed sparkle."""
    k = r * 0.28
    return (f"M{f(cx)},{f(cy - r)} Q{f(cx + k)},{f(cy - k)} {f(cx + r)},{f(cy)} "
            f"Q{f(cx + k)},{f(cy + k)} {f(cx)},{f(cy + r)} Q{f(cx - k)},{f(cy + k)} {f(cx - r)},{f(cy)} "
            f"Q{f(cx - k)},{f(cy - k)} {f(cx)},{f(cy - r)} Z")


def cloud(cx, cy, w):
    s = w / 100.0
    return " ".join([
        circle(cx - 22 * s, cy + 4 * s, 20 * s),
        circle(cx + 4 * s, cy - 10 * s, 28 * s),
        circle(cx + 28 * s, cy + 6 * s, 18 * s),
        rrect(cx - 42 * s, cy + 4 * s, 88 * s, 20 * s, 10 * s),
    ])


def triangle(cx, cy, s):
    h = s * 0.87
    return f"M{f(cx)},{f(cy - h / 2)} L{f(cx + s / 2)},{f(cy + h / 2)} L{f(cx - s / 2)},{f(cy + h / 2)} Z"


def shield(cx, cy, s):
    w, h = s * 0.8, s
    t = cy - h / 2
    return (f"M{f(cx)},{f(t)} L{f(cx + w / 2)},{f(t + h * 0.16)} V{f(t + h * 0.46)} "
            f"C{f(cx + w / 2)},{f(t + h * 0.74)} {f(cx + w * 0.22)},{f(t + h * 0.92)} {f(cx)},{f(t + h)} "
            f"C{f(cx - w * 0.22)},{f(t + h * 0.92)} {f(cx - w / 2)},{f(t + h * 0.74)} {f(cx - w / 2)},{f(t + h * 0.46)} "
            f"V{f(t + h * 0.16)} Z")


def blob(cx, cy, rx, ry):
    """Soft organic background shape."""
    k = 0.56
    return (f"M{f(cx)},{f(cy - ry)} "
            f"C{f(cx + rx * k * 1.2)},{f(cy - ry)} {f(cx + rx)},{f(cy - ry * k)} {f(cx + rx)},{f(cy + ry * 0.05)} "
            f"C{f(cx + rx)},{f(cy + ry * k * 1.1)} {f(cx + rx * k)},{f(cy + ry)} {f(cx - rx * 0.05)},{f(cy + ry * 0.96)} "
            f"C{f(cx - rx * k * 1.15)},{f(cy + ry * 0.92)} {f(cx - rx)},{f(cy + ry * k)} {f(cx - rx * 0.98)},{f(cy)} "
            f"C{f(cx - rx * 0.96)},{f(cy - ry * k)} {f(cx - rx * k)},{f(cy - ry)} {f(cx)},{f(cy - ry)} Z")


# ---------------------------------------------------------------- scene model

class P:
    """A path. fill/stroke are #RRGGBB, alpha 0..1. trim_end < 1 draws only part of a stroke."""

    def __init__(self, d, fill=None, stroke=None, width=0.0, alpha=1.0, name=None, trim_end=1.0,
                 cap="round", fill_alpha=None, stroke_alpha=None, length=None):
        # length: path length, needed for trimmed strokes in SVG (not every renderer knows pathLength)
        self.d, self.fill, self.stroke, self.width, self.name, self.length = d, fill, stroke, width, name, length
        self.fill_alpha = alpha if fill_alpha is None else fill_alpha
        self.stroke_alpha = alpha if stroke_alpha is None else stroke_alpha
        self.trim_end, self.cap = trim_end, cap


class G:
    """A group with a name and a pivot, so an animation can move, scale or rotate it."""

    def __init__(self, name, children, px=0.0, py=0.0, scale=1.0, tx=0.0, ty=0.0, rotation=0.0):
        self.name, self.children, self.px, self.py = name, children, px, py
        self.scale, self.tx, self.ty, self.rotation = scale, tx, ty, rotation


class Gradient:
    def __init__(self, x0, y0, x1, y1, stops):
        self.x0, self.y0, self.x1, self.y1, self.stops = x0, y0, x1, y1, stops


def vector_xml(w, h, children, dp_w=None, dp_h=None, comment=None):
    out = ['<?xml version="1.0" encoding="utf-8"?>']
    if comment:
        out.append(f"<!-- {comment} -->")
    out.append('<vector xmlns:android="http://schemas.android.com/apk/res/android"')
    out.append('    xmlns:aapt="http://schemas.android.com/aapt"')
    out.append(f'    android:width="{f(dp_w or w)}dp" android:height="{f(dp_h or h)}dp"')
    out.append(f'    android:viewportWidth="{f(w)}" android:viewportHeight="{f(h)}">')

    def emit(node, ind):
        pad = " " * ind
        if isinstance(node, G):
            attrs = [f'android:name="{node.name}"', f'android:pivotX="{f(node.px)}"', f'android:pivotY="{f(node.py)}"']
            if node.scale != 1.0:
                attrs += [f'android:scaleX="{f(node.scale)}"', f'android:scaleY="{f(node.scale)}"']
            if node.tx:
                attrs.append(f'android:translateX="{f(node.tx)}"')
            if node.ty:
                attrs.append(f'android:translateY="{f(node.ty)}"')
            if node.rotation:
                attrs.append(f'android:rotation="{f(node.rotation)}"')
            out.append(f"{pad}<group " + " ".join(attrs) + ">")
            for c in node.children:
                emit(c, ind + 4)
            out.append(f"{pad}</group>")
            return
        attrs = []
        if node.name:
            attrs.append(f'android:name="{node.name}"')
        attrs.append(f'android:pathData="{node.d}"')
        grad = node.fill if isinstance(node.fill, Gradient) else None
        if node.fill and not grad:
            attrs.append(f'android:fillColor="{node.fill}"')
            if node.fill_alpha != 1.0:
                attrs.append(f'android:fillAlpha="{f(node.fill_alpha)}"')
        if node.stroke:
            attrs += [f'android:strokeColor="{node.stroke}"', f'android:strokeWidth="{f(node.width)}"',
                      f'android:strokeLineCap="{node.cap}"', 'android:strokeLineJoin="round"']
            if node.stroke_alpha != 1.0:
                attrs.append(f'android:strokeAlpha="{f(node.stroke_alpha)}"')
        if node.trim_end != 1.0:
            attrs.append(f'android:trimPathEnd="{f(node.trim_end)}"')
        if not grad:
            out.append(f"{pad}<path " + f"\n{pad}    ".join(attrs) + " />")
            return
        out.append(f"{pad}<path " + f"\n{pad}    ".join(attrs) + ">")
        out.append(f'{pad}    <aapt:attr name="android:fillColor">')
        out.append(f'{pad}        <gradient android:type="linear" android:startX="{f(grad.x0)}" android:startY="{f(grad.y0)}"')
        out.append(f'{pad}            android:endX="{f(grad.x1)}" android:endY="{f(grad.y1)}">')
        for off, col in grad.stops:
            out.append(f'{pad}            <item android:offset="{f(off)}" android:color="{col}" />')
        out.append(f"{pad}        </gradient>")
        out.append(f"{pad}    </aapt:attr>")
        out.append(f"{pad}</path>")

    for c in children:
        emit(c, 4)
    out.append("</vector>")
    return "\n".join(out) + "\n"


def svg(w, h, children, px=None):
    defs, body, n = [], [], [0]

    def emit(node, ind):
        pad = " " * ind
        if isinstance(node, G):
            t = []
            if node.tx or node.ty:
                t.append(f"translate({f(node.tx)} {f(node.ty)})")
            if node.rotation:
                t.append(f"rotate({f(node.rotation)} {f(node.px)} {f(node.py)})")
            if node.scale != 1.0:
                t.append(f"translate({f(node.px)} {f(node.py)}) scale({f(node.scale)}) translate({f(-node.px)} {f(-node.py)})")
            tr = f' transform="{" ".join(t)}"' if t else ""
            body.append(f'{pad}<g id="{node.name}"{tr}>')
            for c in node.children:
                emit(c, ind + 2)
            body.append(f"{pad}</g>")
            return
        attrs = [f'd="{node.d}"']
        if isinstance(node.fill, Gradient):
            n[0] += 1
            gid = f"g{n[0]}"
            g = node.fill
            stops = "".join(f'<stop offset="{f(o)}" stop-color="{c}"/>' for o, c in g.stops)
            defs.append(f'<linearGradient id="{gid}" gradientUnits="userSpaceOnUse" x1="{f(g.x0)}" y1="{f(g.y0)}" '
                        f'x2="{f(g.x1)}" y2="{f(g.y1)}">{stops}</linearGradient>')
            attrs.append(f'fill="url(#{gid})"')
        elif node.fill:
            attrs.append(f'fill="{node.fill}"')
            if node.fill_alpha != 1.0:
                attrs.append(f'fill-opacity="{f(node.fill_alpha)}"')
        else:
            attrs.append('fill="none"')
        if node.stroke:
            attrs += [f'stroke="{node.stroke}"', f'stroke-width="{f(node.width)}"', f'stroke-linecap="{node.cap}"',
                      'stroke-linejoin="round"']
            if node.stroke_alpha != 1.0:
                attrs.append(f'stroke-opacity="{f(node.stroke_alpha)}"')
            if node.trim_end != 1.0:
                if node.length is None:
                    raise ValueError(f"trimmed path {node.name} needs a length for SVG")
                attrs.append(f'stroke-dasharray="{f(node.length * node.trim_end)} {f(node.length)}"')
        if node.name:
            attrs.append(f'id="{node.name}"')
        body.append(f"{pad}<path " + " ".join(attrs) + "/>")

    for c in children:
        emit(c, 2)
    size = f' width="{px[0]}" height="{px[1]}"' if px else ""
    head = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {f(w)} {f(h)}"{size}>'
    return "\n".join([head] + ([f"  <defs>{''.join(defs)}</defs>"] if defs else []) + body + ["</svg>"]) + "\n"


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as fh:
        fh.write(text)
    print("wrote", path)


GENERATED = "Generated by tools/gen_art.py, do not edit"

# ---------------------------------------------------------------- app icon (108 x 108, safe zone r = 33)

C = 54.0
RING_R = 21.0
RING_W = 5.0
# How far the progress ring is filled in the static icon: "the day's pensum, nearly done"
RING_FILL = 0.8


def icon_background():
    return [P("M0,0 H108 V108 H0 Z", fill=Gradient(0, 0, 108, 108, [(0, TEAL), (1, TEAL_DEEP)]))]


def icon_foreground(ring_fill=RING_FILL):
    return [
        P(ring(C, C, RING_R), stroke=WHITE, width=RING_W, stroke_alpha=0.18, name="track"),
        G("ring_group", [P(ring(C, C, RING_R), stroke=AMBER, width=RING_W, name="ring", trim_end=ring_fill,
                           length=ring_len(RING_R))], C, C),
        G("bell", [P(dumbbell(C, C, 26.0), fill=WHITE)], C, C),
    ]


def icon_monochrome():
    return [
        P(ring(C, C, RING_R), stroke="#000000", width=RING_W, trim_end=RING_FILL, length=ring_len(RING_R)),
        P(dumbbell(C, C, 26.0), fill="#000000"),
    ]


# ---------------------------------------------------------------- illustrations (240 x 160)

W, H = 240.0, 160.0


def backdrop(alpha=0.14):
    return [
        G("backdrop", [P(blob(W / 2, H / 2 + 4, 96, 62), fill=TEAL_LIGHT, alpha=alpha)], W / 2, H / 2),
        G("sparkles", [
            P(star(36, 34, 7), fill=AMBER),
            P(star(206, 122, 6), fill=TEAL_LIGHT),
            P(circle(214, 40, 3.2), fill=CORAL),
            P(circle(28, 118, 2.6), fill=TEAL),
        ], W / 2, H / 2),
    ]


def tile(cx, cy, size, fill, name, inner):
    return G(name, [
        P(rrect(cx - size / 2, cy - size / 2 + 4, size, size, size * 0.28), fill=INK, alpha=0.12),
        P(rrect(cx - size / 2, cy - size / 2, size, size, size * 0.28), fill=fill),
    ] + inner, cx, cy)


def ill_connect():
    """Lanista (dumbbell) flows to Health Connect (heart)."""
    arc = "M90,62 C104,34 136,34 148,58"
    return backdrop() + [
        tile(62, 84, 56, TEAL, "source", [P(dumbbell(62, 84, 34), fill=WHITE)]),
        tile(178, 84, 56, CORAL, "target", [G("heart", [P(heart(178, 86, 30), fill=WHITE)], 178, 86)]),
        P(arc, stroke=AMBER, width=4.0, stroke_alpha=0.3, name="track"),
        P(arc, stroke=AMBER, width=4.0, name="flow"),
        G("arrow", [P(arrowhead((148, 58), (136, 34), 10), stroke=AMBER, width=4.0)], 148, 58),
        # Data dots travelling along the arc (moved by the animation)
        G("dots", [P(circle(120, 41.5, 3.5), fill=AMBER)], 120, 41.5),
    ]


def ill_empty():
    """Clipboard waiting for the first training."""
    x, y, w, h = 84.0, 30.0, 72.0, 96.0
    return backdrop() + [
        G("board", [
            P(rrect(x, y + 5, w, h, 12), fill=INK, alpha=0.12),
            P(rrect(x, y, w, h, 12), fill=WHITE),
            P(rrect(x, y, w, h, 12), stroke=TEAL, width=3.0),
            P(rrect(x + 22, y - 8, 28, 16, 6), fill=TEAL),
            P(f"M{f(x + 16)},{f(y + 32)} H{f(x + 56)}", stroke=TEAL_LIGHT, width=5.0),
            P(f"M{f(x + 16)},{f(y + 48)} H{f(x + 48)}", stroke=TEAL_LIGHT, width=5.0, stroke_alpha=0.7),
            P(f"M{f(x + 16)},{f(y + 64)} H{f(x + 40)}", stroke=TEAL_LIGHT, width=5.0, stroke_alpha=0.45),
        ], W / 2, H / 2),
        G("bell", [
            P(circle(152, 112, 20), fill=AMBER),
            P(dumbbell(152, 112, 24), fill=WHITE),
        ], 152, 112),
    ]


def ill_health():
    """Shield with a heart: permissions for Health Connect."""
    return backdrop() + [
        G("shield", [
            P(shield(W / 2, 84, 96), fill=INK, alpha=0.12),
            P(shield(W / 2, 80, 96), fill=Gradient(80, 32, 160, 128, [(0, TEAL), (1, TEAL_DEEP)])),
        ], W / 2, 80),
        G("heart", [P(heart(W / 2, 80, 44), fill=CORAL)], W / 2, 80),
        P(pulse(96, 144, 80, 12), stroke=WHITE, width=3.0, name="pulse"),
    ]


def ill_success():
    """Ring closes around a check: sync done."""
    return backdrop() + [
        P(circle(W / 2, 84, 40), fill=INK, alpha=0.12),
        P(circle(W / 2, 80, 40), fill=TEAL),
        G("ring_group", [P(ring(W / 2, 80, 52), stroke=AMBER, width=6.0, name="ring", length=ring_len(52))], W / 2, 80),
        G("check_group", [P(check(W / 2, 80, 40), stroke=WHITE, width=7.0, name="check")], W / 2, 80),
    ]


def ill_error():
    """Cloud with a warning: no connection or the sync failed."""
    return backdrop() + [
        G("cloud", [
            P(cloud(112, 84, 120), fill=INK, alpha=0.12),
            P(cloud(112, 78, 120), fill=Gradient(60, 40, 170, 110, [(0, TEAL), (1, TEAL_DEEP)])),
        ], 112, 78),
        G("badge", [
            P(circle(162, 104, 22), fill=WHITE),
            P(triangle(162, 103, 30), fill=AMBER),
            P("M162,96 V104", stroke=INK, width=3.5),
            P(circle(162, 110.5, 2.0), fill=INK),
        ], 162, 104),
    ]


ILLUSTRATIONS = {
    "ill_connect": ill_connect,
    "ill_empty": ill_empty,
    "ill_health": ill_health,
    "ill_success": ill_success,
    "ill_error": ill_error,
}


# Night variants: the dark teal shapes would vanish on dark surfaces, so they move one step lighter
NIGHT = {"TEAL": TEAL_LIGHT, "TEAL_DEEP": TEAL, "INK": "#000000", "TEAL_LIGHT": "#8FE8D4"}


def with_palette(overrides, fn):
    """Runs a scene with some brand colours swapped (scenes read the module globals)."""
    g = globals()
    saved = {k: g[k] for k in overrides}
    g.update(overrides)
    try:
        return fn()
    finally:
        g.update(saved)


def kind_strength():
    return [P(dumbbell(12, 12, 22), fill="#000000")]


def kind_endurance():
    return [P(pulse(1.5, 22.5, 12.5, 8), stroke="#000000", width=2.2)]


# Small one-colour icons, tinted by the UI
ICONS = {"ic_kind_strength": kind_strength, "ic_kind_endurance": kind_endurance}


def main():
    d = os.path.join(RES, "drawable")
    write(os.path.join(d, "ic_launcher_background.xml"), vector_xml(108, 108, icon_background(), comment=GENERATED))
    write(os.path.join(d, "ic_launcher_foreground.xml"), vector_xml(108, 108, icon_foreground(), comment=GENERATED))
    write(os.path.join(d, "ic_launcher_monochrome.xml"), vector_xml(108, 108, icon_monochrome(), comment=GENERATED))
    write(os.path.join(SVG, "icon.svg"), svg(108, 108, icon_background() + icon_foreground(), px=(512, 512)))
    write(os.path.join(SVG, "icon-foreground.svg"), svg(108, 108, icon_foreground(), px=(512, 512)))
    # Rounded logo tile for the homepage
    write(os.path.join(SVG, "logo.svg"), svg(108, 108, [P(rrect(0, 0, 108, 108, 26), fill=Gradient(0, 0, 108, 108, [(0, TEAL), (1, TEAL_DEEP)]))] + icon_foreground()))
    for name, scene in ICONS.items():
        write(os.path.join(d, f"{name}.xml"), vector_xml(24, 24, scene(), comment=GENERATED))
        write(os.path.join(SVG, f"{name}.svg"), svg(24, 24, scene(), px=(480, 480)))
    for name, scene in ILLUSTRATIONS.items():
        # Intrinsic size 180 x 120 dp (lint VectorRaster caps it at 200); the UI scales it anyway
        write(os.path.join(d, f"{name}.xml"), vector_xml(W, H, scene(), dp_w=180, dp_h=120, comment=GENERATED))
        write(os.path.join(SVG, f"{name}.svg"), svg(W, H, scene(), px=(480, 320)))
        night = with_palette(NIGHT, scene)
        write(os.path.join(RES, "drawable-night", f"{name}.xml"), vector_xml(W, H, night, dp_w=180, dp_h=120, comment=GENERATED))
        write(os.path.join(SVG, f"{name}-night.svg"), svg(W, H, night, px=(480, 320)))


if __name__ == "__main__":
    main()
