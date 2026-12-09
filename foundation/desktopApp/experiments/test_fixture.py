"""Fixture oracles only; these tests do not decode media with a native engine."""
import struct
import tempfile
import unittest
import wave
from pathlib import Path

from generate_fixture import digest, generate


class FixtureTest(unittest.TestCase):
    def test_container_and_every_sample(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "fixture.wav"
            generate(path)
            self.assertEqual(192044, path.stat().st_size)
            with wave.open(str(path), "rb") as pcm:
                self.assertEqual((1, 2, 48000, 96000, "NONE"), pcm.getparams()[:5])
                for frame in range(96000):
                    phase = frame % 120
                    expected = 7680 - abs(phase - 60) * 256
                    self.assertEqual(expected, struct.unpack("<h", pcm.readframes(1))[0])
                self.assertEqual(b"", pcm.readframes(1))

    def test_reproducible_bytes(self):
        with tempfile.TemporaryDirectory() as directory:
            first, second = (Path(directory) / name for name in ("a.wav", "b.wav"))
            generate(first)
            generate(second)
            self.assertEqual(digest(first), digest(second))
            self.assertEqual(
                "fd8b3057e3180489b69ee445b46d4c00f3e1615e5dc41893f013fdef8b0292aa",
                digest(first),
            )

    def test_preserves_existing_file(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "existing.wav"
            path.write_bytes(b"preserve")
            with self.assertRaises(FileExistsError):
                generate(path)
            self.assertEqual(b"preserve", path.read_bytes())


if __name__ == "__main__":
    unittest.main()
