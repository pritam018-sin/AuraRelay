"""Generate transparent-background SVG, PNG, and Android launcher assets for AuraRelay."""
from __future__ import annotations

import math
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
BRANDING_DIR = ROOT / "branding"
RES_DIR = ROOT / "app" / "src" / "main" / "res"

BG_OBSIDIAN = (7, 9, 14, 255)
CYAN = (0, 229, 255)
SKY = (14, 165, 233)
EMERALD = (16, 185, 129)
VIOLET = (139, 92, 246)
SLATE_LIGHT = (148, 163, 184)


def lerp_color(c1: tuple[int, int, int], c2: tuple[int, int, int], t: float) -> tuple[int, int, int]:
    t = max(0.0, min(1.0, t))
    return (
        int(c1[0] + (c2[0] - c1[0]) * t),
        int(c1[1] + (c2[1] - c1[1]) * t),
        int(c1[2] + (c2[2] - c1[2]) * t),
    )


def cubic_bezier(p0, p1, p2, p3, steps=90):
    pts = []
    for i in range(steps + 1):
        t = i / steps
        mt = 1.0 - t
        x = (
            mt**3 * p0[0]
            + 3 * mt**2 * t * p1[0]
            + 3 * mt * t**2 * p2[0]
            + t**3 * p3[0]
        )
        y = (
            mt**3 * p0[1]
            + 3 * mt**2 * t * p1[1]
            + 3 * mt * t**2 * p2[1]
            + t**3 * p3[1]
        )
        pts.append((x, y))
    return pts


def draw_gradient_polyline(
    canvas: Image.Image,
    pts: list[tuple[float, float]],
    width: float,
    c_start: tuple[int, int, int],
    c_end: tuple[int, int, int],
    alpha: int = 255,
):
    draw = ImageDraw.Draw(canvas)
    r = width / 2.0
    n = len(pts) - 1
    for i in range(n):
        t = i / max(1, n)
        col = (*lerp_color(c_start, c_end, t), alpha)
        x0, y0 = pts[i]
        x1, y1 = pts[i + 1]
        draw.line([(x0, y0), (x1, y1)], fill=col, width=int(round(width)))
        draw.ellipse([x0 - r, y0 - r, x0 + r, y0 + r], fill=col)
    if pts:
        col_end = (*c_end, alpha)
        xe, ye = pts[-1]
        draw.ellipse([xe - r, ye - r, xe + r, ye + r], fill=col_end)


def build_shield_points(scale: float) -> list[tuple[float, float]]:
    # Smooth G1-continuous open shield bracket (open from ~1 o'clock to ~4 o'clock)
    def s(x, y):
        return (x * scale, y * scale)

    top_shoulder = cubic_bezier(s(575, 165), s(535, 148), s(495, 142), s(470, 142), 36)
    top_left = cubic_bezier(s(470, 142), s(385, 142), s(265, 195), s(225, 245), 48)
    left_curve = cubic_bezier(s(225, 245), s(195, 282), s(195, 360), s(195, 480), 42)
    bottom_left = cubic_bezier(s(195, 480), s(195, 675), s(325, 815), s(475, 885), 56)
    bottom_right = cubic_bezier(s(475, 885), s(610, 825), s(715, 725), s(745, 595), 52)
    return top_shoulder + top_left[1:] + left_curve[1:] + bottom_left[1:] + bottom_right[1:]


def arc_points(cx: float, cy: float, radius: float, start_deg: float, end_deg: float, steps: int = 56):
    pts = []
    for i in range(steps + 1):
        deg = start_deg + (end_deg - start_deg) * (i / steps)
        rad = math.radians(deg)
        pts.append((cx + radius * math.cos(rad), cy + radius * math.sin(rad)))
    return pts


def render_transparent_mark(size: int = 1024) -> Image.Image:
    ss = size * 4
    scale = ss / 1024.0
    img = Image.new("RGBA", (ss, ss), (0, 0, 0, 0))

    # Relay pulse arcs cleanly detached from shield ends
    cx_arc, cy_arc = 530 * scale, 435 * scale
    arc_inner = arc_points(cx_arc, cy_arc, 200 * scale, -66, 8)
    arc_outer = arc_points(cx_arc, cy_arc, 300 * scale, -72, 14)

    # 1. Soft Neon Glow Layer
    glow = Image.new("RGBA", (ss, ss), (0, 0, 0, 0))
    shield_pts = build_shield_points(scale)
    draw_gradient_polyline(glow, shield_pts, 64 * scale, CYAN, EMERALD, alpha=100)
    draw_gradient_polyline(glow, arc_inner, 44 * scale, CYAN, SKY, alpha=95)
    draw_gradient_polyline(glow, arc_outer, 44 * scale, SKY, VIOLET, alpha=90)
    glow = glow.filter(ImageFilter.GaussianBlur(radius=26 * scale))
    img.alpha_composite(glow)

    # 2. Crisp Shield & Relay Arcs
    stroke_layer = Image.new("RGBA", (ss, ss), (0, 0, 0, 0))
    draw_gradient_polyline(stroke_layer, shield_pts, 52 * scale, CYAN, EMERALD, alpha=255)
    draw_gradient_polyline(stroke_layer, arc_inner, 36 * scale, CYAN, SKY, alpha=255)
    draw_gradient_polyline(stroke_layer, arc_outer, 36 * scale, SKY, VIOLET, alpha=255)
    img.alpha_composite(stroke_layer)

    # 3. 6-Digit OTP Matrix Core (high contrast on both dark & light backgrounds)
    dot_r = 33 * scale
    cols_x = [362 * scale, 472 * scale, 582 * scale]
    rows_y = [450 * scale, 568 * scale]

    dot_palette = [
        [(*SLATE_LIGHT, 245), (*SKY, 255), (*CYAN, 255)],
        [(*SLATE_LIGHT, 245), (*EMERALD, 255), (*EMERALD, 255)],
    ]

    dot_glow = Image.new("RGBA", (ss, ss), (0, 0, 0, 0))
    dg = ImageDraw.Draw(dot_glow)
    for r_idx, y in enumerate(rows_y):
        for c_idx, x in enumerate(cols_x):
            col = dot_palette[r_idx][c_idx]
            if col[:3] != SLATE_LIGHT:
                gr = dot_r * 1.85
                dg.ellipse([x - gr, y - gr, x + gr, y + gr], fill=(col[0], col[1], col[2], 120))
    dot_glow = dot_glow.filter(ImageFilter.GaussianBlur(radius=18 * scale))
    img.alpha_composite(dot_glow)

    draw = ImageDraw.Draw(img)
    for r_idx, y in enumerate(rows_y):
        for c_idx, x in enumerate(cols_x):
            col = dot_palette[r_idx][c_idx]
            draw.ellipse([x - dot_r, y - dot_r, x + dot_r, y + dot_r], fill=col)

    return img.resize((size, size), Image.Resampling.LANCZOS)


def create_preview_sheet(mark: Image.Image) -> Image.Image:
    panel = 520
    gap = 28
    w = panel * 3 + gap * 4
    h = panel + 110
    sheet = Image.new("RGBA", (w, h), (13, 17, 26, 255))
    draw = ImageDraw.Draw(sheet)

    x1, y0 = gap, 28
    draw.rounded_rectangle([x1, y0, x1 + panel, y0 + panel], radius=36, fill=BG_OBSIDIAN, outline=(30, 38, 56, 255), width=2)

    x2 = x1 + panel + gap
    checker = Image.new("RGBA", (panel, panel), (0, 0, 0, 0))
    cd = ImageDraw.Draw(checker)
    sq = 26
    for cy in range(0, panel, sq):
        for cx in range(0, panel, sq):
            c = (210, 218, 228, 255) if ((cx // sq + cy // sq) % 2 == 0) else (240, 244, 249, 255)
            cd.rectangle([cx, cy, cx + sq, cy + sq], fill=c)
    mask = Image.new("L", (panel, panel), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, panel, panel], radius=36, fill=255)
    sheet.paste(checker, (x2, y0), mask)

    x3 = x2 + panel + gap
    draw.rounded_rectangle([x3, y0, x3 + panel, y0 + panel], radius=36, fill=(241, 245, 249, 255), outline=(203, 213, 225, 255), width=2)

    logo_resized = mark.resize((360, 360), Image.Resampling.LANCZOS)
    for px in (x1, x2, x3):
        sheet.alpha_composite(logo_resized, (px + (panel - 360) // 2, y0 + (panel - 360) // 2))

    labels = [
        (x1 + 24, "1. Aura Obsidian (#07090E)"),
        (x2 + 24, "2. Zero-BG Transparent Alpha"),
        (x3 + 24, "3. Light Surface Contrast"),
    ]
    for lx, txt in labels:
        draw.text((lx, y0 + panel + 24), txt, fill=(248, 250, 252, 255))

    return sheet


def write_master_svg(path: Path):
    svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="1024" height="1024" fill="none">
  <defs>
    <linearGradient id="shieldGrad" x1="195" y1="142" x2="745" y2="885" gradientUnits="userSpaceOnUse">
      <stop offset="0%" stop-color="#00E5FF"/>
      <stop offset="55%" stop-color="#0EA5E9"/>
      <stop offset="100%" stop-color="#10B981"/>
    </linearGradient>
    <linearGradient id="arcInnerGrad" x1="611" y1="252" x2="728" y2="463" gradientUnits="userSpaceOnUse">
      <stop offset="0%" stop-color="#00E5FF"/>
      <stop offset="100%" stop-color="#0EA5E9"/>
    </linearGradient>
    <linearGradient id="arcOuterGrad" x1="622" y1="150" x2="821" y2="508" gradientUnits="userSpaceOnUse">
      <stop offset="0%" stop-color="#0EA5E9"/>
      <stop offset="100%" stop-color="#8B5CF6"/>
    </linearGradient>
  </defs>

  <!-- Open Split-Shield Bracket (Transparent Canvas) -->
  <path d="M 575 165 C 535 148, 495 142, 470 142 C 385 142, 265 195, 225 245 C 195 282, 195 360, 195 480 C 195 675, 325 815, 475 885 C 610 825, 715 725, 745 595"
        stroke="url(#shieldGrad)" stroke-width="52" stroke-linecap="round" stroke-linejoin="round"/>

  <!-- Twin Relay Pulse Arcs -->
  <path d="M 611 252 A 200 200 0 0 1 728 463"
        stroke="url(#arcInnerGrad)" stroke-width="36" stroke-linecap="round"/>
  <path d="M 622 150 A 300 300 0 0 1 821 508"
        stroke="url(#arcOuterGrad)" stroke-width="36" stroke-linecap="round"/>

  <!-- 6-Digit OTP Matrix Core -->
  <circle cx="362" cy="450" r="33" fill="#94A3B8"/>
  <circle cx="472" cy="450" r="33" fill="#0EA5E9"/>
  <circle cx="582" cy="450" r="33" fill="#00E5FF"/>
  <circle cx="362" cy="568" r="33" fill="#94A3B8"/>
  <circle cx="472" cy="568" r="33" fill="#10B981"/>
  <circle cx="582" cy="568" r="33" fill="#10B981"/>
</svg>
"""
    path.write_text(svg, encoding="utf-8")


def write_android_vectors(mark: Image.Image):
    drawable_dir = RES_DIR / "drawable"
    drawable_dir.mkdir(parents=True, exist_ok=True)

    shield_path = "M 575,165 C 535,148 495,142 470,142 C 385,142 265,195 225,245 C 195,282 195,360 195,480 C 195,675 325,815 475,885 C 610,825 715,725 745,595"
    arc1_path = "M 611,252 A 200,200 0 0,1 728,463"
    arc2_path = "M 622,150 A 300,300 0 0,1 821,508"

    in_app_xml = f"""<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="1024"
    android:viewportHeight="1024">

    <path
        android:pathData="{shield_path}"
        android:strokeWidth="52"
        android:strokeLineCap="round"
        android:strokeLineJoin="round">
        <aapt:attr name="android:strokeColor">
            <gradient
                android:startX="195"
                android:startY="142"
                android:endX="745"
                android:endY="885"
                android:type="linear">
                <item android:offset="0.0" android:color="#FF00E5FF"/>
                <item android:offset="0.55" android:color="#FF0EA5E9"/>
                <item android:offset="1.0" android:color="#FF10B981"/>
            </gradient>
        </aapt:attr>
    </path>

    <path android:pathData="{arc1_path}" android:strokeWidth="36" android:strokeLineCap="round" android:strokeColor="#FF00E5FF"/>
    <path android:pathData="{arc2_path}" android:strokeWidth="36" android:strokeLineCap="round" android:strokeColor="#FF8B5CF6"/>

    <path android:fillColor="#FF94A3B8" android:pathData="M362,450m-33,0a33,33 0,1 1,66 0a33,33 0,1 1,-66 0"/>
    <path android:fillColor="#FF0EA5E9" android:pathData="M472,450m-33,0a33,33 0,1 1,66 0a33,33 0,1 1,-66 0"/>
    <path android:fillColor="#FF00E5FF" android:pathData="M582,450m-33,0a33,33 0,1 1,66 0a33,33 0,1 1,-66 0"/>
    <path android:fillColor="#FF94A3B8" android:pathData="M362,568m-33,0a33,33 0,1 1,66 0a33,33 0,1 1,-66 0"/>
    <path android:fillColor="#FF10B981" android:pathData="M472,568m-33,0a33,33 0,1 1,66 0a33,33 0,1 1,-66 0"/>
    <path android:fillColor="#FF10B981" android:pathData="M582,568m-33,0a33,33 0,1 1,66 0a33,33 0,1 1,-66 0"/>
</vector>
"""
    (drawable_dir / "ic_aurarelay_mark.xml").write_text(in_app_xml, encoding="utf-8")

    fg_xml = f"""<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="1024"
    android:viewportHeight="1024">
    <group
        android:pivotX="512"
        android:pivotY="512"
        android:scaleX="0.64"
        android:scaleY="0.64">
        <path
            android:pathData="{shield_path}"
            android:strokeWidth="54"
            android:strokeLineCap="round"
            android:strokeLineJoin="round">
            <aapt:attr name="android:strokeColor">
                <gradient
                    android:startX="195"
                    android:startY="142"
                    android:endX="745"
                    android:endY="885"
                    android:type="linear">
                    <item android:offset="0.0" android:color="#FF00E5FF"/>
                    <item android:offset="0.55" android:color="#FF0EA5E9"/>
                    <item android:offset="1.0" android:color="#FF10B981"/>
                </gradient>
            </aapt:attr>
        </path>
        <path android:pathData="{arc1_path}" android:strokeWidth="38" android:strokeLineCap="round" android:strokeColor="#FF00E5FF"/>
        <path android:pathData="{arc2_path}" android:strokeWidth="38" android:strokeLineCap="round" android:strokeColor="#FF8B5CF6"/>
        <path android:fillColor="#FF94A3B8" android:pathData="M362,450m-33,0a33,33 0,1 1,66 0a33,33 0,1 1,-66 0"/>
        <path android:fillColor="#FF0EA5E9" android:pathData="M472,450m-33,0a33,33 0,1 1,66 0a33,33 0,1 1,-66 0"/>
        <path android:fillColor="#FF00E5FF" android:pathData="M582,450m-33,0a33,33 0,1 1,66 0a33,33 0,1 1,-66 0"/>
        <path android:fillColor="#FF94A3B8" android:pathData="M362,568m-33,0a33,33 0,1 1,66 0a33,33 0,1 1,-66 0"/>
        <path android:fillColor="#FF10B981" android:pathData="M472,568m-33,0a33,33 0,1 1,66 0a33,33 0,1 1,-66 0"/>
        <path android:fillColor="#FF10B981" android:pathData="M582,568m-33,0a33,33 0,1 1,66 0a33,33 0,1 1,-66 0"/>
    </group>
</vector>
"""
    (drawable_dir / "ic_launcher_foreground.xml").write_text(fg_xml, encoding="utf-8")

    stat_xml = f"""<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="1024"
    android:viewportHeight="1024">
    <path android:pathData="{shield_path}" android:strokeWidth="76" android:strokeLineCap="round" android:strokeLineJoin="round" android:strokeColor="#FFFFFFFF"/>
    <path android:pathData="{arc1_path}" android:strokeWidth="56" android:strokeLineCap="round" android:strokeColor="#FFFFFFFF"/>
    <path android:pathData="{arc2_path}" android:strokeWidth="56" android:strokeLineCap="round" android:strokeColor="#FFFFFFFF"/>
    <path android:fillColor="#FFFFFFFF" android:pathData="M362,450m-40,0a40,40 0,1 1,80 0a40,40 0,1 1,-80 0"/>
    <path android:fillColor="#FFFFFFFF" android:pathData="M472,450m-40,0a40,40 0,1 1,80 0a40,40 0,1 1,-80 0"/>
    <path android:fillColor="#FFFFFFFF" android:pathData="M582,450m-40,0a40,40 0,1 1,80 0a40,40 0,1 1,-80 0"/>
    <path android:fillColor="#FFFFFFFF" android:pathData="M362,568m-40,0a40,40 0,1 1,80 0a40,40 0,1 1,-80 0"/>
    <path android:fillColor="#FFFFFFFF" android:pathData="M472,568m-40,0a40,40 0,1 1,80 0a40,40 0,1 1,-80 0"/>
    <path android:fillColor="#FFFFFFFF" android:pathData="M582,568m-40,0a40,40 0,1 1,80 0a40,40 0,1 1,-80 0"/>
</vector>
"""
    (drawable_dir / "ic_stat_aurarelay.xml").write_text(stat_xml, encoding="utf-8")

    anydpi = RES_DIR / "mipmap-anydpi-v26"
    anydpi.mkdir(parents=True, exist_ok=True)
    adaptive_xml = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_bg"/>
    <foreground android:drawable="@drawable/ic_launcher_foreground"/>
    <monochrome android:drawable="@drawable/ic_stat_aurarelay"/>
</adaptive-icon>
"""
    (anydpi / "ic_launcher.xml").write_text(adaptive_xml, encoding="utf-8")
    (anydpi / "ic_launcher_round.xml").write_text(adaptive_xml, encoding="utf-8")

    base = Image.new("RGBA", (512, 512), (0, 0, 0, 0))
    bd = ImageDraw.Draw(base)
    bd.rounded_rectangle([16, 16, 496, 496], radius=112, fill=BG_OBSIDIAN, outline=(30, 38, 56, 255), width=4)
    inner = mark.resize((350, 350), Image.Resampling.LANCZOS)
    base.alpha_composite(inner, (81, 81))

    round_base = Image.new("RGBA", (512, 512), (0, 0, 0, 0))
    ImageDraw.Draw(round_base).ellipse([16, 16, 496, 496], fill=BG_OBSIDIAN, outline=(30, 38, 56, 255), width=4)
    round_base.alpha_composite(inner, (81, 81))

    densities = {
        "mipmap-mdpi": 48,
        "mipmap-hdpi": 72,
        "mipmap-xhdpi": 96,
        "mipmap-xxhdpi": 144,
        "mipmap-xxxhdpi": 192,
    }
    for folder, px in densities.items():
        d = RES_DIR / folder
        d.mkdir(parents=True, exist_ok=True)
        base.resize((px, px), Image.Resampling.LANCZOS).save(d / "ic_launcher.png")
        round_base.resize((px, px), Image.Resampling.LANCZOS).save(d / "ic_launcher_round.png")


def main():
    BRANDING_DIR.mkdir(parents=True, exist_ok=True)
    mark = render_transparent_mark(1024)
    mark.save(BRANDING_DIR / "aurarelay_logo_transparent.png")
    create_preview_sheet(mark).save(BRANDING_DIR / "aurarelay_logo_preview.png")
    write_master_svg(BRANDING_DIR / "aurarelay_logo_transparent.svg")
    write_android_vectors(mark)
    print("Regenerated transparent logo and Android icon assets successfully.")


if __name__ == "__main__":
    main()
