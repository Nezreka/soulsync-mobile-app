import glob, os, re, subprocess, sys, time
import xml.etree.ElementTree as ET
PKG = "net.ssync.app.staging"; PART = sys.argv[1]
os.makedirs("shots", exist_ok=True)
def adb(*a, out=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=120)
    return r.stdout if out else (r.stdout + r.stderr).decode(errors="replace").strip()
n = 0
def shot(name):
    global n; n += 1
    open(f"shots/{n:02d}-{name}.png", "wb").write(adb("exec-out", "screencap", "-p", out=True))
U, D, L, R, OK, BACK = 19, 20, 21, 22, 23, 4
def key(*ks, wait=0.5):
    for k in ks: adb("shell", "input", "keyevent", str(k)); time.sleep(wait)
def step(name, *ks, wait=1.5):
    key(*ks); time.sleep(wait); shot(name)
def tree():
    for _ in range(3):
        adb("shell", "rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml")
        t = adb("shell", "cat /sdcard/u.xml", out=True).decode(errors="replace")
        if "<hierarchy" in t:
            try: return ET.fromstring(t[t.index("<hierarchy"):])
            except ET.ParseError: pass
        time.sleep(1)
    print("no tree"); return None
def box(e): return list(map(int, re.findall(r"\d+", e.get("bounds", "0 0 0 0"))))
def words(e): return [w for x in e.iter("node") for w in (x.get("text"), x.get("content-desc")) if w]
def menu(name, wait=4):
    key(L, L, L, wait=0.6); time.sleep(1)
    for _ in range(16):
        t = tree()
        if t is None: break
        want = [e for e in t.iter("node") if e.get("text") == name and box(e)[0] < 500]
        on = [e for e in t.iter("node") if e.get("focused") == "true"]
        if not want or not on: print("menu", name, "want", len(want), "on", [words(o)[:3] for o in on]); key(D); continue
        a = box(want[0]); b = box(on[-1])
        if b[1] - 4 <= (a[1] + a[3]) / 2 <= b[3] + 4: key(OK); time.sleep(wait); return True
        key(D if a[1] > b[1] else U, wait=0.4)
    print("never got to", name); shot("lost-" + name); return False
print(adb("install", "-r", glob.glob("apk/*.apk")[0]))
adb("shell", "settings", "put", "system", "screen_off_timeout", "1800000")
adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
print(adb("shell", "wm", "size"), adb("shell", "wm", "density"))
print(adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LEANBACK_LAUNCHER", "1").splitlines()[-1:])
time.sleep(16)
def go(name, top=0, tries=14):
    """walk the remote inside the page to whatever says name"""
    for _ in range(tries):
        t = tree()
        if t is None: break
        want = [e for e in t.iter("node") if name in (e.get("text"), e.get("content-desc")) and box(e)[0] > 100 and box(e)[1] >= top]
        on = [e for e in t.iter("node") if e.get("focused") == "true"]
        if not want or not on: print("go", name, "want", len(want), "on", [words(o)[:3] for o in on]); break
        a = box(want[0]); b = box(on[-1]); x, y = (a[0] + a[2]) / 2, (a[1] + a[3]) / 2
        if b[0] - 4 <= x <= b[2] + 4 and b[1] - 4 <= y <= b[3] + 4: return True
        if y < b[1] - 4: key(U, wait=0.4)
        elif y > b[3] + 4: key(D, wait=0.4)
        else: key(R if x > b[2] else L, wait=0.4)
    print("never got to", name); shot("lost-" + name.replace(" ", "").replace("&", "")); return False
def on():
    t = tree()
    print("   on", [words(e)[:3] for e in t.iter("node") if e.get("focused") == "true"] if t is not None else None)
def demo():
    for _ in range(12):
        t = tree()
        if t is not None:
            want = [e for e in t.iter("node") if e.get("text") == "Try the demo"]
            if want:
                b = box(want[0]); adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); return True
        key(BACK); time.sleep(3)
    shot("no-demo"); return False
print("demo", demo()); time.sleep(14); shot("home")

def say(name):
    shot(name); t = tree()
    if t is None: return
    print("==", name + ":", " | ".join(w for e in t.iter("node") for w in [e.get("text")] if w)[:1400])
    print("   on", [words(e)[:4] for e in t.iter("node") if e.get("focused") == "true"])

menu("Movies", 7); key(OK); time.sleep(6)
go("Play"); key(OK); time.sleep(16)
key(OK, wait=0.8); key(OK); time.sleep(2); say("paused")
go("Audio"); key(OK); time.sleep(3); say("sheet")
go("On"); key(OK); time.sleep(2); say("sheet-on"); key(R, OK); time.sleep(2); say("sheet-night")
key(D); say("sheet-down"); key(OK); time.sleep(2); say("sheet-voices"); key(D, D); say("sheet-more")
key(BACK); time.sleep(2); say("closed"); go("Play"); key(85); time.sleep(8); shot("plays-on"); time.sleep(6); shot("plays-on-2")
print(adb("shell", "logcat -d | grep -i 'AudioSink\\|ExoPlayerImplInternal\\|Playback error' | tail -12"))
adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/net.ssync.app.player.SettingsSandboxActivity", "--ez", "tv", "true"); time.sleep(6); say("set")
key(R); time.sleep(1)
for i in range(14):
    key(D, wait=0.5); t = tree()
    if t is not None and any(e.get("text") == "Level video loudness" for e in t.iter("node")): break
say("set-level"); key(D); say("set-level-2")
open("shots/crash.txt", "w").write(adb("logcat", "-d", "-b", "crash"))
