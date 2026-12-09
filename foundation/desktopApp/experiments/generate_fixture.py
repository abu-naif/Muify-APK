"""Generate owned synthetic PCM for the blocked Phase 2.2 native experiment.

No native dependency, network access, floating point, or whole-file buffering.
The output is experimental test data, not bundled application media.
"""
import argparse
import hashlib
import struct
import wave
from pathlib import Path

RATE = 48_000
FRAMES = 96_000
PERIOD_FRAMES = 120  # 400 Hz triangle, exactly 800 periods / two seconds


def generate(destination: Path) -> None:
    # Exclusive creation preserves any existing fixture/evidence at this path.
    period = b"".join(
        struct.pack("<h", (i if i < 60 else 120 - i) * 256 - 7680)
        for i in range(PERIOD_FRAMES)
    )
    with destination.open("xb") as output:
        with wave.open(output, "wb") as pcm:
            pcm.setparams((1, 2, RATE, FRAMES, "NONE", "not compressed"))
            for _ in range(FRAMES // PERIOD_FRAMES):
                pcm.writeframesraw(period)


def digest(path: Path) -> str:
    checksum = hashlib.sha256()
    with path.open("rb") as source:
        while block := source.read(8192):
            checksum.update(block)
    return checksum.hexdigest()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    generate(args.output)
    print(f"{digest(args.output)}  {args.output} ({args.output.stat().st_size} bytes)")
