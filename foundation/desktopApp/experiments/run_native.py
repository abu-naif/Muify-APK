"""Bounded local-only Linux/x86-64 native experiment. No package installation."""
import os
import subprocess
from pathlib import Path
from generate_fixture import generate, digest

ROOT = Path(__file__).resolve().parents[3]
SOURCE = Path(__file__).resolve().parent
BUILD = ROOT / 'foundation/desktopApp/build/native-experiment'
BUILD.mkdir(parents=True, exist_ok=True)
ENV = dict(os.environ, LC_ALL='C')

def run(args, timeout=30):
    result = subprocess.run(list(map(str, args)), env=ENV, capture_output=True,
                            text=True, timeout=timeout, check=True)
    return result.stdout

probe = BUILD / 'abi'
run(['cc', '-Wall', '-Wextra', '-Werror', SOURCE/'abi.c', '-lmpv', '-o', probe])
abi = run([probe])
expected = ['header_api=131077 runtime_api=131077 pointer=8 int=4 int64=8 stream=48 align=8 event=24',
            *[f'mpv_stream_cb_info.{name}={i*8}' for i, name in enumerate(
                ['cookie','read_fn','seek_fn','size_fn','close_fn','cancel_fn'])],
            'mpv_event.event_id=0','mpv_event.error=4','mpv_event.data=16']
assert abi.splitlines() == expected, abi
run(['javac', '-d', BUILD, SOURCE/'NativePlayback.java'])
wav, aac = BUILD/'fixture.wav', BUILD/'fixture.m4a'
if not wav.exists():
    generate(wav)
assert digest(wav) == 'fd8b3057e3180489b69ee445b46d4c00f3e1615e5dc41893f013fdef8b0292aa'
run(['ffmpeg','-hide_banner','-loglevel','error','-y','-i',wav,'-c:a','aac','-b:a','128k',aac])
with (BUILD/'results.txt').open('w') as report:
    report.write(abi)
    for fixture, mode in [(wav,'local'),(aac,'local'),(wav,'custom'),(aac,'custom'),(aac,'cancel')]:
        report.write(f'fixture={fixture.name} sha256={digest(fixture)}\n')
        report.write(run(['java','--enable-native-access=ALL-UNNAMED','-cp',BUILD,
                          'NativePlayback',fixture,mode]))
print((BUILD/'results.txt').read_text())
