"""Erzeugt das adaptive App-Icon (108x108 dp) als Android-Vektorgrafik plus SVG-Vorschau.

Aufruf aus dem Projektordner: python3 tools/gen_icon.py [res-Ordner] [Vorschau-Ordner]
"""
import math
import os
import sys

RES = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/res"
PREVIEW = sys.argv[2] if len(sys.argv) > 2 else "build/icon-preview"

C = 54.0                   # Mittelpunkt
R = 27.0                   # Radius der Sync-Pfeile
STROKE = 5.5
BG_A, BG_B = "#00A08A", "#00483F"   # Verlauf hell -> dunkel (Petrol)
ARROW = "#FFC46B"                    # warmes Bernstein
BELL = "#FFFFFF"


def pt(deg, r=R):
    a = math.radians(deg)
    return C + r * math.cos(a), C + r * math.sin(a)


def f(v):
    return f"{v:.2f}".rstrip("0").rstrip(".")


def arc(a0, a1):
    x0, y0 = pt(a0)
    x1, y1 = pt(a1)
    return f"M{f(x0)},{f(y0)} A{f(R)},{f(R)} 0 0,1 {f(x1)},{f(y1)}"


def head(deg):
    """Pfeilspitze am Bogenende, in Laufrichtung (Winkel steigend = im Uhrzeigersinn)."""
    a = math.radians(deg)
    px, py = pt(deg)
    tx, ty = -math.sin(a), math.cos(a)     # Tangente
    nx, ny = math.cos(a), math.sin(a)      # Normale nach aussen
    tip = (px + tx * 7.0, py + ty * 7.0)
    b1 = (px + nx * 6.0 - tx * 1.0, py + ny * 6.0 - ty * 1.0)
    b2 = (px - nx * 6.0 - tx * 1.0, py - ny * 6.0 - ty * 1.0)
    return f"M{f(tip[0])},{f(tip[1])} L{f(b1[0])},{f(b1[1])} L{f(b2[0])},{f(b2[1])} Z"


def rrect(x, y, w, h, r):
    return (f"M{f(x + r)},{f(y)} H{f(x + w - r)} A{f(r)},{f(r)} 0 0,1 {f(x + w)},{f(y + r)} "
            f"V{f(y + h - r)} A{f(r)},{f(r)} 0 0,1 {f(x + w - r)},{f(y + h)} "
            f"H{f(x + r)} A{f(r)},{f(r)} 0 0,1 {f(x)},{f(y + h - r)} "
            f"V{f(y + r)} A{f(r)},{f(r)} 0 0,1 {f(x + r)},{f(y)} Z")


# Hantel, symmetrisch um die Mitte, passt in den Kreis innerhalb der Pfeile
bell = " ".join([
    rrect(34.5, 47.0, 4.5, 14.0, 1.6),   # aeussere Scheibe links
    rrect(39.5, 42.5, 6.0, 23.0, 2.0),   # innere Scheibe links
    rrect(45.0, 52.0, 18.0, 4.0, 1.2),   # Stange
    rrect(62.5, 42.5, 6.0, 23.0, 2.0),   # innere Scheibe rechts
    rrect(69.0, 47.0, 4.5, 14.0, 1.6),   # aeussere Scheibe rechts
])
TOP = (205, 325)      # Bogen oben, Pfeil rechts
BOTTOM = (25, 145)    # Bogen unten, Pfeil links
arcs = [arc(*TOP), arc(*BOTTOM)]
heads = [head(TOP[1]), head(BOTTOM[1])]


def vector(body, extra_ns=""):
    return (f'<?xml version="1.0" encoding="utf-8"?>\n'
            f'<vector xmlns:android="http://schemas.android.com/apk/res/android"{extra_ns}\n'
            f'    android:width="108dp" android:height="108dp"\n'
            f'    android:viewportWidth="108" android:viewportHeight="108">\n{body}</vector>\n')


def fg_body(arrow, bell_color):
    out = ""
    for d in arcs:
        out += (f'    <path android:pathData="{d}" android:strokeColor="{arrow}"\n'
                f'        android:strokeWidth="{STROKE}" android:strokeLineCap="round" android:fillColor="#00000000" />\n')
    for d in heads:
        out += f'    <path android:pathData="{d}" android:fillColor="{arrow}" />\n'
    out += f'    <path android:pathData="{bell}" android:fillColor="{bell_color}" />\n'
    return out


bg = vector(
    '    <path android:pathData="M0,0 H108 V108 H0 Z">\n'
    '        <aapt:attr name="android:fillColor">\n'
    '            <gradient android:type="linear" android:startX="0" android:startY="0"\n'
    '                android:endX="108" android:endY="108">\n'
    f'                <item android:offset="0" android:color="{BG_A}" />\n'
    f'                <item android:offset="1" android:color="{BG_B}" />\n'
    '            </gradient>\n'
    '        </aapt:attr>\n'
    '    </path>\n',
    extra_ns='\n    xmlns:aapt="http://schemas.android.com/aapt"',
)

adaptive = ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
            '    <background android:drawable="@drawable/ic_launcher_background" />\n'
            '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n'
            '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
            '</adaptive-icon>\n')

os.makedirs(f"{RES}/drawable", exist_ok=True)
os.makedirs(f"{RES}/mipmap-anydpi", exist_ok=True)
files = {
    f"{RES}/drawable/ic_launcher_background.xml": bg,
    f"{RES}/drawable/ic_launcher_foreground.xml": vector(fg_body(ARROW, BELL)),
    f"{RES}/drawable/ic_launcher_monochrome.xml": vector(fg_body("#FF000000", "#FF000000")),
    f"{RES}/mipmap-anydpi/ic_launcher.xml": adaptive,
    f"{RES}/mipmap-anydpi/ic_launcher_round.xml": adaptive,
}
for path, text in files.items():
    with open(path, "w") as fh:
        fh.write(text)

# ---- Vorschau: Kreis, Squircle und einfarbig (Themen-Icon) ----
def svg(mask, fg_arrow, fg_bell, bg_fill, defs=""):
    paths = "".join(f'<path d="{d}" stroke="{fg_arrow}" stroke-width="{STROKE}" stroke-linecap="round" fill="none"/>' for d in arcs)
    paths += "".join(f'<path d="{d}" fill="{fg_arrow}"/>' for d in heads)
    paths += f'<path d="{bell}" fill="{fg_bell}"/>'
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="432" height="432" viewBox="18 18 72 72">'
            f'<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="{BG_A}"/>'
            f'<stop offset="1" stop-color="{BG_B}"/></linearGradient><clipPath id="m">{mask}</clipPath>{defs}</defs>'
            f'<g clip-path="url(#m)"><rect x="0" y="0" width="108" height="108" fill="{bg_fill}"/>{paths}</g></svg>')

circle = '<circle cx="54" cy="54" r="36"/>'
squircle = '<rect x="18" y="18" width="72" height="72" rx="20"/>'
os.makedirs(PREVIEW, exist_ok=True)
for name, text in {
    "circle": svg(circle, ARROW, BELL, "url(#g)"),
    "squircle": svg(squircle, ARROW, BELL, "url(#g)"),
    "themed": svg(circle, "#1D3B36", "#1D3B36", "#CDE8E1"),
}.items():
    with open(f"{PREVIEW}/{name}.svg", "w") as fh:
        fh.write(text)
print("ok")
