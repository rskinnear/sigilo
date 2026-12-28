"""Makes what the device test adds: moving GIFs in a ZIP with folders, and files that only say they are GIFs."""
import pathlib, struct, sys, zipfile


def gif(side, colours, says=None):
    """One picture per colour. Every pixel is written as it is, which is allowed and needs no compressor."""
    out = b"GIF89a" + struct.pack("<HH", says or side, says or side) + bytes([0xF6, 0, 0])
    out += b"".join(bytes(c) for c in colours) + bytes(3 * (128 - len(colours))) + b"\x21\xff\x0bNETSCAPE2.0\x03\x01\x00\x00\x00"
    for i in range(len(colours)):
        data = b"".join(bytes([128]) + bytes([i if (n // side // 12 + n % side // 12) % 2 else (i + 1) % len(colours)
                        for n in range(at, min(at + 120, side * side))]) for at in range(0, side * side, 120)) + bytes([129])
        blocks = b"".join(bytes([len(b)]) + b for b in (data[k:k + 255] for k in range(0, len(data), 255)))
        out += b"\x21\xf9\x04\x04\x1e\x00\x00\x00\x2c" + struct.pack("<HHHH", 0, 0, side, side) + b"\x00\x07" + blocks + b"\x00"
    return out + b";"


folder = pathlib.Path(sys.argv[1])
one = gif(60, [(230, 60, 60), (250, 220, 90)])
with zipfile.ZipFile(folder / "gifs.zip", "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("gatos/feliz-cumpleaños.gif", one)
    z.writestr("gatos/dormido.gif", gif(72, [(40, 90, 200), (120, 200, 250), (20, 30, 60)]))
    z.writestr("perro_corriendo.gif", gif(48, [(30, 150, 90), (240, 240, 240)]))
    z.writestr("again.gif", one)
    z.writestr("__MACOSX/gatos/._dormido.gif", b"\x00\x05\x16\x07")
    z.writestr("text.gif", b"This is not a picture")
    z.writestr("enormous.gif", gif(4, [(0, 0, 0), (9, 9, 9)], says=60000))
    z.writestr("readme.txt", b"hello")
