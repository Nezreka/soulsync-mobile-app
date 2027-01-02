import subprocess, sys
S = "core/player/src/main/kotlin/net/ssync/player/FilmShaper.kt"; F = "core/player/src/main/kotlin/net/ssync/player/FilmSound.kt"; V = "core/player/src/main/kotlin/net/ssync/player/VolumeSink.kt"
C = (":core:player:testDebugUnitTest", "*Film*"); P = (":core:player:testDebugUnitTest", "*Volume*")
BREAKS = [
    (C, F, "if (pickedNow.value) Even.read(prefs.getString(EVEN, null)) else Even.ON", "Even.read(prefs.getString(EVEN, null))"),
    (C, F, "        pickedNow.value = true\n", ""),
    (C, F, "(pickedNow.value && even != Even.OFF) || voicesNow.value", "even != Even.OFF || voicesNow.value"),
    (C, F, "!pickedNow.value && !behind.trueHd", "!pickedNow.value"),
    (C, F, " && !(atmos && behind.atmos)", ""),
    (C, F, "!(atmos && behind.atmos)", "!atmos"),
    (C, F, "(if (pickedNow.value) evenNow.value else Even.OFF).key", "evenNow.value.key"),
    (P, V, "if (volume.asItIs) return volume.evenedByItself && decodes(mime)", "if (volume.asItIs) return false"),
    (P, V, "return volume.evenedByItself && decodes(mime)", "return volume.evenedByItself"),
]
def run(t): return subprocess.run(["./gradlew", t[0], "--tests", t[1], "-q"], capture_output=True, text=True)
for t in (C, P):
    r = run(t); print("whole", t[1], r.returncode, flush=True)
    if r.returncode: print(r.stdout[-1500:], r.stderr[-1500:]); sys.exit(1)
missed = 0
for t, f, old, new in BREAKS:
    b = open(f, newline="", encoding="utf-8").read(); crlf = "\r\n" in b; s = b.replace("\r\n", "\n")
    assert s.count(old) == 1, (f, old, s.count(old))
    s = s.replace(old, new); open(f, "w", newline="", encoding="utf-8").write(s.replace("\n", "\r\n") if crlf else s)
    r = run(t); o = r.stdout + r.stderr
    how = "NOT NOTICED" if r.returncode == 0 else "DOES NOT BUILD" if "e: file" in o or "Compilation error" in o else "noticed"
    missed += how != "noticed"; print(how, "|", old.strip()[:70], flush=True)
    open(f, "w", newline="", encoding="utf-8").write(b)
sys.exit(1 if missed else 0)
