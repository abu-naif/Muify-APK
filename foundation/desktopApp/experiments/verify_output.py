"""Verify decoded seek output and FFM execution in a copied Linux app image."""
import os
import random
import shutil
import struct
import subprocess
import tempfile
import wave
from pathlib import Path

DESKTOP = Path(__file__).resolve().parents[1]
IMAGE = DESKTOP / "build/compose/binaries/main/app/muify-foundation"
CLASSES = DESKTOP / "build/native-experiment"
TARGET_FRAME = 48_018


def run(*args):
    subprocess.run(args, env=dict(os.environ, LC_ALL="C"), timeout=20, check=True)


def read_frames(path, start=0):
    with wave.open(str(path), "rb") as audio:
        assert (audio.getnchannels(), audio.getsampwidth(), audio.getframerate()) == (1, 2, 48_000)
        audio.setpos(start)
        return audio.readframes(audio.getnframes() - start)


def main():
    with tempfile.TemporaryDirectory(dir=CLASSES) as scratch:
        work = Path(scratch)
        image = work / IMAGE.name
        shutil.copytree(IMAGE, image, symlinks=True)
        app = image / "lib/app"
        run("jar", "--create", "--file", app / "native-experiment.jar",
            "-C", CLASSES, "NativePlayback.class")
        config = app / "muify-foundation.cfg"
        original = config.read_text()
        entry = "app.mainclass=org.muify.foundation.desktop.MainKt\n"
        assert original.count(entry) == 1
        config.write_text(original.replace(
            entry, "app.mainclass=NativePlayback\napp.classpath=$APPDIR/native-experiment.jar\n"))
        launcher = image / "bin/muify-foundation"

        wav = work / "marked.wav"
        rng = random.Random(268)
        with wave.open(str(wav), "wb") as source:
            source.setparams((1, 2, 48_000, 96_000, "NONE", "not compressed"))
            source.writeframes(struct.pack("<96000h", *(rng.randrange(-12000, 12001) for _ in range(96_000))))
        pcm_capture = work / "pcm-seek.wav"
        run(launcher, wav, "capture", pcm_capture, "1.000375")
        assert read_frames(pcm_capture) == read_frames(wav, TARGET_FRAME)
        print("Packaged Linux FFM PCM seek: 47,982 frames match at offset 48,018", flush=True)

        aac = work / "marked.m4a"
        run("ffmpeg", "-loglevel", "error", "-i", wav, "-c:a", "aac", "-b:a", "128k", aac)
        reference, captured = work / "aac-full.wav", work / "aac-seek.wav"
        run(launcher, aac, "capture", reference, "0")
        run(launcher, aac, "capture", captured, "1.000375")
        expected = read_frames(reference, TARGET_FRAME)
        output = read_frames(captured)
        assert len(expected) == len(output)
        differing_frames = [i // 2 for i in range(0, len(expected), 2)
                            if expected[i:i + 2] != output[i:i + 2]]
        # This fixture and decoder pair were independently observed to converge
        # by frame 110. Assert exact alignment and samples after that prefix.
        assert len(output) == 48_238 * 2
        assert not differing_frames or differing_frames[-1] < 110, differing_frames[:120]
        print(f"Packaged Linux FFM AAC seek: {len(output) // 2} frames, "
              f"{len(differing_frames)} differences within first 110 frames", flush=True)
        run(launcher, aac, "cancel", "1")


if __name__ == "__main__":
    main()
