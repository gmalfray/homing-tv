"""Images de l'installateur Windows, tirées de homing.svg. À relancer si le logo change. Demande rsvg-convert et Pillow.

Windows étire ces images selon le réglage d'échelle de l'écran : elles sont dessinées pour 150 %, le plus courant sur un portable.
"""
import io
import pathlib
import subprocess

from PIL import Image, ImageDraw, ImageFont

ICI = pathlib.Path(__file__).parent
POLICE = ICI.parent.parent.parent / "app/src/main/res/font"
ECHELLE = 1.5
NUIT, AMBRE = "#0B0C10", "#FFB23E"


def logo(cote):
    png = subprocess.run(["rsvg-convert", "-w", str(cote), str(ICI.parent / "homing.svg")], check=True, capture_output=True).stdout
    return Image.open(io.BytesIO(png)).convert("RGBA")


def px(n):
    return round(n * ECHELLE)


# Bandeau du haut : Windows écrit le titre en noir à gauche, le fond reste donc blanc.
bandeau = Image.new("RGB", (px(493), px(58)), "white")
petit = logo(px(46))
bandeau.paste(petit, (px(493 - 46 - 8), px(6)), petit)
bandeau.save(ICI / "bandeau.bmp")

# Premier et dernier écrans : colonne de 164 points à gauche, texte de Windows en noir à droite.
fond = Image.new("RGB", (px(493), px(312)), "white")
dessin = ImageDraw.Draw(fond)
dessin.rectangle((0, 0, px(164) - 1, px(312)), fill=NUIT)
grand = logo(px(128))
fond.paste(grand, (px(18), px(66)), grand)
titre = ImageFont.truetype(str(next(POLICE.glob("*ricolage*"))), px(26))
titre.set_variation_by_axes([96 if a["name"] in (b"Optical Size", b"Optical size") else 800 if a["name"] == b"Weight" else a["default"] for a in titre.get_variation_axes()])
dessin.text((px(82), px(214)), "Homing", font=titre, fill=AMBRE, anchor="mm")
fond.save(ICI / "fond.bmp")
