"""the demo, walked through on github's own machine: pictures and what each page says"""
import glob, os, re, subprocess, sys, time
OUT = "shots"; os.makedirs(OUT, exist_ok=True); part = sys.argv[1]
def adb(*a, raw=False):
    d = subprocess.run(["adb", *a], capture_output=True, timeout=120)
    return d.stdout if raw else d.stdout.decode("utf-8", "replace") + d.stderr.decode("utf-8", "replace")
def sh(line): return adb("shell", line)
def health(when):
    print("--", when, "|", adb("devices").strip().replace("\n", " "), "|", sh("echo here").strip()[:120], "|",
          subprocess.run("pgrep -fa qemu | cut -c1-60; free -m | sed -n 2p; dmesg 2>/dev/null | tail -2", shell=True, capture_output=True, text=True).stdout.strip().replace("\n", " / "), flush=True)
health("before")
print(adb("install", "-r", "-g", glob.glob("apk/**/*.apk", recursive=True)[0]))
PKG = next(l.split(":")[1].strip() for l in sh("pm list packages").splitlines() if "ssync" in l)
sh("settings put global hide_error_dialogs 1"); sh("settings put secure immersive_mode_confirmations confirmed")
sh("am force-stop com.google.android.apps.nexuslauncher"); sh("logcat -c")
def nodes():
    sh("uiautomator dump /sdcard/w.xml"); out = []
    for n in re.findall(r"<node [^>]*>", sh("cat /sdcard/w.xml")):
        say = " ".join(x for x in re.findall(r'(?:text|content-desc)="([^"]*)"', n) if x)
        a, b, c, d = map(int, re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', n).groups())
        if say: out.append((say, (a + c) // 2, (b + d) // 2))
    return out
def shot(name, words=True):
    with open(f"{OUT}/{part}-{name}.png", "wb") as f: f.write(adb("exec-out", "screencap", "-p", raw=True))
    print("==", name, "ok" if sh(f"pidof {PKG}").strip() else "NOT RUNNING", "|", " / ".join(n[0][:40] for n in nodes())[:900] if words else "", flush=True)
def tap(words, wait=4.0, last=False):
    for _ in range(4):
        all_ = nodes(); hit = [n for n in all_ if n[0].lower() == words.lower()] or [n for n in all_ if words.lower() in n[0].lower()]
        if hit:
            n = hit[-1 if last else 0]; print("tap", n, flush=True); sh(f"input tap {n[1]} {n[2]}"); time.sleep(wait); return True
        time.sleep(2)
    print("NOTHING SAYS", words, flush=True); return False
def key(*codes, gap=0.8):
    for c in codes: sh(f"input keyevent {c}"); time.sleep(gap)
def up(n=1):
    for _ in range(n): sh("input swipe 500 1700 500 700 300"); time.sleep(1.5)
def log(): 
    t = sh("logcat -d -v brief")
    print("\n".join(l[:260] for l in t.splitlines() if re.search(r"FATAL|AndroidRuntime|ExoPlaybackException|HttpDataSource|CLEARTEXT|demo", l))[-5000:], flush=True)
health("installed"); print(sh(f"am start -W -n {PKG}/net.ssync.app.MainActivity")); health("started"); time.sleep(5); health("5 s"); time.sleep(9); health("14 s")
UP, DOWN, LEFT, RIGHT, OK, BACK = 19, 20, 21, 22, 23, 4
W, H = map(int, re.search(r"(\d+)x(\d+)", sh("wm size")).groups())
def back_by_hand():
    sh(f"input swipe 2 {H // 2} {W // 2} {H // 2} 250"); time.sleep(4)
try:
    print("android", sh("getprop ro.build.version.release").strip(), "sdk", sh("getprop ro.build.version.sdk").strip(), W, H)
    def turn(n): sh("settings put system accelerometer_rotation 0"); sh(f"settings put system user_rotation {n}"); time.sleep(6)
    def front(): return sh("dumpsys window | grep mCurrentFocus | tail -1").strip()
    tap("Try the demo", 14); tap("Movies", 6); tap("Big Buck Bunny", 7); shot("01-film")
    def quiet(name):
        with open(f"{OUT}/{part}-{name}.png", "wb") as f: f.write(adb("exec-out", "screencap", "-p", raw=True))
    def size():
        m = re.search(r"init=\S+.*?cur=(\d+)x(\d+)", sh("dumpsys window displays")); return int(m.group(1)), int(m.group(2))
    tap("Play", 14); quiet("02-playing")
    for n, name in ((0, "natural"), (1, "turned")):
        turn(n); w, h = size(); print(name, w, h, flush=True); time.sleep(6); quiet(f"1{n}-{name}-a-before")
        for where, x, y in (("middle", w // 2, h // 2), ("left", w // 3, h // 3)):
            # the buttons go after 3.5 s of playing and a picture takes longer here. paused they stay
            sh(f"input tap {x} {y}; input keyevent 127"); time.sleep(2); quiet(f"1{n}-{name}-{where}"); print(name, where, flush=True)
            sh("input keyevent 126"); time.sleep(12)
    turn(0); key(BACK, gap=5); shot("20-after-back")
finally:
    health("end"); log()
