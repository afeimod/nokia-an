#!/usr/bin/env python3
"""Verify direct attachment use: no artificial white frame, crop, or safe-circle shrinking."""
import importlib.util
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("launcher_icons", ROOT / "tools/generate-launcher-icon.py")
icons = importlib.util.module_from_spec(spec)
spec.loader.exec_module(icons)


class LauncherGeometryTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.legacy = icons.read_rgba(icons.RES / "ic_ultra_legacy_image.png", (576, 576))
        cls.adaptive = icons.read_rgba(icons.RES / "ic_ultra_foreground_image.png", (432, 432))

    def test_attachment_identity_and_complete_square_are_preserved(self):
        self.assertEqual(icons.sha256(icons.SOURCE.read_bytes()).hexdigest(), icons.SOURCE_SHA256)
        self.assertEqual(icons.CROP_BOX, (0, 0, 1407, 1407))
        self.assertEqual(icons.read_rgba(icons.SOURCE, (1407, 1407))[3::4], bytes([255]) * (1407 * 1407))

    def test_legacy_is_exact_edge_to_edge_attachment_resize(self):
        expected, height = icons.resized_source(576)
        self.assertEqual(height, 576)
        self.assertEqual(self.legacy, expected)
        self.assertEqual(icons.compose(576, 576, (0, 0, 0, 0))[1], (0, 0, 576, 576))

    def test_adaptive_visible_viewport_contains_complete_attachment(self):
        # Android's 108dp layer includes an 18dp animation area around the visible 72dp square.
        expected, height = icons.resized_source(288)
        self.assertEqual(height, 288)
        actual = b"".join(self.adaptive[((72 + y) * 432 + 72) * 4:((72 + y) * 432 + 360) * 4] for y in range(288))
        self.assertEqual(actual, expected)
        self.assertEqual(icons.compose(432, 288, (0, 0, 0, 0))[1], (72, 72, 360, 360))

    def test_adaptive_overscan_is_transparent_not_added_white_border(self):
        for y in range(432):
            for x in range(432):
                alpha = self.adaptive[(y * 432 + x) * 4 + 3]
                self.assertEqual(alpha, 255 if 72 <= x < 360 and 72 <= y < 360 else 0)

    def test_resource_wrappers_add_no_inset(self):
        namespace = "{http://schemas.android.com/apk/res/android}"
        for wrapper, resource in (("ic_ultra.xml", "ic_ultra_legacy_image"), ("ic_ultra_foreground.xml", "ic_ultra_foreground_image")):
            element = ET.parse(ROOT / "app/src/main/res/drawable" / wrapper).getroot()
            self.assertEqual(element.attrib[namespace + "src"], "@drawable/" + resource)
            self.assertEqual(element.attrib[namespace + "gravity"], "fill")
            self.assertNotIn(namespace + "inset", element.attrib)
        element = ET.parse(ROOT / "app/src/main/res/drawable-anydpi-v26/ic_ultra.xml").getroot()
        self.assertEqual(element.find("foreground").attrib[namespace + "drawable"], "@drawable/ic_ultra_foreground")


if __name__ == "__main__":
    unittest.main()
