import argparse
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont


def symbol(draw, origin, scale, color):
    paths = [[(13, 11), (19, 11), (19, 21), (29, 21), (29, 11), (35, 11), (35, 37), (29, 37), (29, 27), (19, 27), (19, 37), (13, 37)], [(7, 8), (16, 8), (10, 14)], [(32, 8), (41, 8), (38, 14)]]
    for path in paths:
        draw.polygon([(origin[0] + x * scale, origin[1] + y * scale) for x, y in path], fill=color)


def render(output, font_path):
    output.mkdir(parents=True, exist_ok=True)
    lime = "#C6EF92"
    icon = Image.new("RGBA", (1024, 1024), "#000000")
    symbol(ImageDraw.Draw(icon), (0, 0), 1024 / 48, lime)
    icon.resize((512, 512), Image.Resampling.LANCZOS).save(output / "icon-512.png")
    graphic = Image.new("RGB", (2048, 1000), "#000000")
    draw = ImageDraw.Draw(graphic)
    symbol(draw, (1300, 180), 12, lime)
    bold = ImageFont.truetype(str(font_path), 120)
    regular = ImageFont.truetype(str(font_path), 48)
    draw.text((120, 270), "HERMES", font=bold, fill=lime)
    draw.text((120, 420), "Ваш агент. На запястье.", font=regular, fill="#E9EDE5")
    draw.text((120, 570), "Чат • голос • ваш сервер", font=regular, fill="#AFB9B1")
    graphic.resize((1024, 500), Image.Resampling.LANCZOS).save(output / "feature-graphic-1024x500.png")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--font", required=True, type=Path)
    args = parser.parse_args()
    render(args.output, args.font)
