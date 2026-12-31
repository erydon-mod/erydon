import tempfile
import unittest
from pathlib import Path

from PIL import Image
from tools import native_bronze as layer


class NativeBronzeTest(unittest.TestCase):
    def setUp(self):
        self.grout = Image.new("RGBA", (16, 16), (34, 34, 34, 255))
        self.paint = self.grout.copy()
        self.spec = Image.new("RGBA", (16, 16), layer.PLACEHOLDER)
        self.paint.putpixel((15, 15), (229, 160, 29, 255))

    def test_only_covered_green_changes(self):
        both = (229, 162, 34, 255)
        self.grout.putpixel((0, 0), both)
        self.paint.putpixel((0, 0), both)
        self.paint.putpixel((0, 1), both)
        out, count = layer.mask(self.paint, self.grout, self.spec)
        self.assertEqual(count, 2)
        for i, (a, b) in enumerate(zip(self.spec.tobytes(), out.tobytes())):
            self.assertEqual(b, 255 if i in (65, 1021) else a)

    def test_unknown_or_authored_inputs_reject(self):
        for image in (self.grout, self.paint.resize((32, 32)), Image.new("RGBA", (16, 16), "red")):
            self.assertRaises(ValueError, layer.mask, image, self.grout, self.spec)
        self.spec.putpixel((7, 3), (255, 10, 0, 255))
        self.assertRaises(ValueError, layer.mask, self.paint, self.grout, self.spec)

    def test_all_originals_and_no_overwrite(self):
        with tempfile.TemporaryDirectory() as temp:
            target = Path(temp) / "out"
            self.assertRaises(ValueError, layer.build, Path(temp), target)
            self.assertFalse(target.exists())
            assets = layer.ROOT / "src/main/resources/assets"
            self.assertEqual(layer.build(assets, target), (1443, 71631))
            self.assertEqual(len(list(target.rglob("*_s.png"))), 1443)
            self.assertEqual(len(list(target.rglob("*.png"))), 1443)
            self.assertRaises(FileExistsError, layer.build, assets, target)
