#!/usr/bin/env python3
"""Tests for screenshot_drift.py: run with python3 scripts/screenshot_drift_test.py."""

import os
import struct
import subprocess
import sys
import tempfile
import unittest
import zlib

SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "screenshot_drift.py")


def chunk(kind, body):
    return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))


def png(pixels, color=2, filter_type=0, level=6, text=None):
    """Encode rows of (r, g, b, a) as an 8-bit PNG of the given color type."""
    height, width = len(pixels), len(pixels[0])
    channels = 4 if color == 6 else 3
    raw = bytearray()
    for row in pixels:
        line = bytes(v for px in row for v in px[:channels])
        if filter_type == 1:  # Sub
            line = bytes((line[i] - (line[i - channels] if i >= channels else 0)) & 0xFF for i in range(len(line)))
        raw += bytes([filter_type]) + line
    out = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, color, 0, 0, 0))
    if text:
        out += chunk(b"tEXt", text)
    return out + chunk(b"IDAT", zlib.compress(bytes(raw), level)) + chunk(b"IEND", b"")


IMAGE = [[(10, 20, 30, 255), (200, 100, 50, 255)], [(0, 0, 0, 255), (255, 255, 255, 255)]]


class ScreenshotDriftTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)
        self.repo = self.dir.name
        self.git("init", "-q")
        self.git("config", "user.email", "test@example.com")
        self.git("config", "user.name", "Test")
        os.makedirs(os.path.join(self.repo, "images"))
        self.write("images/a.png", png(IMAGE))
        self.git("add", ".")
        self.git("commit", "-qm", "init")

    def git(self, *args):
        subprocess.run(["git", *args], cwd=self.repo, check=True, capture_output=True)

    def write(self, path, data):
        with open(os.path.join(self.repo, path), "wb") as f:
            f.write(data)

    def read(self, path):
        with open(os.path.join(self.repo, path), "rb") as f:
            return f.read()

    def run_check(self, *flags):
        return subprocess.run(
            [sys.executable, SCRIPT, *flags, "images"], cwd=self.repo, capture_output=True, text=True
        )

    def assert_passes_and_restores(self, data):
        self.write("images/a.png", data)
        result = self.run_check()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("changed only in encoding", result.stdout)
        self.assertEqual(self.read("images/a.png"), png(IMAGE))

    def test_unchanged_screenshots_pass(self):
        result = self.run_check()
        self.assertEqual(result.returncode, 0)
        self.assertIn("match the committed ones", result.stdout)

    def test_a_new_compression_level_passes(self):
        self.assert_passes_and_restores(png(IMAGE, level=1))

    def test_new_metadata_passes(self):
        self.assert_passes_and_restores(png(IMAGE, text=b"Software\0new encoder"))

    def test_a_different_scanline_filter_passes(self):
        self.assert_passes_and_restores(png(IMAGE, filter_type=1))

    def test_an_opaque_alpha_channel_passes(self):
        self.assert_passes_and_restores(png(IMAGE, color=6))

    def test_a_changed_pixel_fails(self):
        changed = [row[:] for row in IMAGE]
        changed[1][1] = (254, 255, 255, 255)
        self.write("images/a.png", png(changed))
        result = self.run_check()
        self.assertEqual(result.returncode, 1)
        self.assertIn("images/a.png", result.stdout)
        self.assertIn("::error::", result.stdout)

    def test_a_new_screenshot_fails(self):
        self.write("images/b.png", png(IMAGE))
        result = self.run_check()
        self.assertEqual(result.returncode, 1)
        self.assertIn("?? images/b.png", result.stdout)

    def test_a_deleted_screenshot_fails(self):
        os.remove(os.path.join(self.repo, "images/a.png"))
        result = self.run_check()
        self.assertEqual(result.returncode, 1)
        self.assertIn("D images/a.png", result.stdout)

    def test_an_unreadable_png_counts_as_changed(self):
        self.write("images/a.png", b"not a png")
        result = self.run_check()
        self.assertEqual(result.returncode, 1)

    def test_a_truncated_committed_png_counts_as_changed(self):
        header = struct.pack(">IIBBBBB", 2, 2, 8, 2, 0, 0, 0)
        truncated = (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header)
                     + chunk(b"IDAT", zlib.compress(b"\0")) + chunk(b"IEND", b""))
        self.write("images/a.png", truncated)
        self.git("commit", "-qam", "truncated")
        self.write("images/a.png", png(IMAGE, color=6))
        result = self.run_check("--restore-only")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("counting the file as changed", result.stderr)
        self.assertEqual(self.read("images/a.png"), png(IMAGE, color=6))

    def test_restore_only_keeps_changed_pixels_and_passes(self):
        changed = [row[:] for row in IMAGE]
        changed[1][1] = (254, 255, 255, 255)
        self.write("images/a.png", png(changed))
        self.write("images/b.png", png(IMAGE))
        result = self.run_check("--restore-only")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertNotIn("::error::", result.stdout)
        self.assertEqual(self.read("images/a.png"), png(changed))
        self.assertIn("?? images/b.png", result.stdout)

    def test_restore_only_puts_encoding_only_changes_back(self):
        self.write("images/a.png", png(IMAGE, level=1))
        result = self.run_check("--restore-only")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(self.read("images/a.png"), png(IMAGE))


if __name__ == "__main__":
    unittest.main()
