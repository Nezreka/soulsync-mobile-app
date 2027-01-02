import glob, os, re, subprocess, sys, time
PKG = "net.ssync.app.staging"
PART = sys.argv[1]
TV = PART == "tv"
os.makedirs("shots", exist_ok=True)
def adb(*a, out=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=120)
    return r.stdout if out else (r.stdout + r.stderr).decode(errors="replace").strip()
def shot(name): open(f"shots/{name}.png", "wb").write(adb("exec-out", "screencap", "-p", out=True))
print(adb("install", "-r", glob.glob("apk/*.apk")[0]))
adb("shell", "settings", "put", "system", "screen_off_timeout", "1800000")
adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
if TV:
    adb("shell", "settings", "put", "system", "accelerometer_rotation", "0"); adb("shell", "settings", "put", "system", "user_rotation", "0")
    adb("shell", "wm", "size", "1920x1080"); adb("shell", "wm", "density", "320"); time.sleep(6)
if PART == "small":
    adb("shell", "wm", "size", "720x1280"); adb("shell", "wm", "density", "320"); adb("shell", "settings", "put", "system", "font_scale", "1.3"); time.sleep(6)
def show(activity="SettingsSandboxActivity", wait=4.0, **more):
    adb("shell", "am", "force-stop", PKG)
    extra = [x for k, v in more.items() for x in ("--es", k, str(v))] + (["--ez", "tv", "true"] if TV else [])
    print(activity, more, adb("shell", "am", "start", "-W", "-n", f"{PKG}/net.ssync.app.player.{activity}", *extra).splitlines()[-2:])
    time.sleep(wait)
w, h = [int(x) for x in adb("shell", "wm", "size").split()[-1].split("x")]
def key(*ks):
    for k in ks: adb("shell", "input", "keyevent", str(k)); time.sleep(0.6)
def spot(what):
    ui = adb("shell", "uiautomator dump /sdcard/u.xml >/dev/null; cat /sdcard/u.xml")
    for a in ("content-desc", "text"):
        m = re.search(a + '="' + re.escape(what) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', ui)
        if m: x1, y1, x2, y2 = map(int, m.groups()); return (x1 + x2) // 2, (y1 + y2) // 2
    print("no", what, len(ui)); return None
def tap(what, wait=1.5):
    at = spot(what)
    if at: adb("shell", "input", "tap", str(at[0]), str(at[1])); time.sleep(wait)
    return at
def up(): adb("shell", "input", "swipe", str(w // 2), str(int(h * .78)), str(w // 2), str(int(h * .30)), "400"); time.sleep(1.2)
def say(t): adb("shell", "input", "text", t); time.sleep(1.2)

import threading
def words():
    ui = adb("shell", "uiautomator dump /sdcard/u.xml >/dev/null; cat /sdcard/u.xml")
    return [t for t in re.findall(r'text="([^"]+)"', ui)], ui
def again(what, wait=2, tries=4):
    for _ in range(tries):
        at = tap(what, wait)
        if at: return at
        time.sleep(3)
def tell(name):
    shot(name); t, ui = words(); print(f"== {name}:", " | ".join(t)[:1500])
    return t, ui
adb("shell", "settings", "put", "global", "hide_error_dialogs", "1"); adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
if PART == "small": h = 1280; w = 720
def start():
    print(adb("shell", "am", "start", "-W", "-n", f"{PKG}/net.ssync.app.MainActivity")); time.sleep(14)
def last(what):
    _, ui = words()
    m = re.findall('(?:text|content-desc)="' + re.escape(what) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', ui)
    if not m: print("no", what); return None
    x1, y1, x2, y2 = map(int, m[-1]); adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)); time.sleep(3); return True


# the controls hide after a few seconds and a dump takes longer: look where
# the button is once, then show them again and press it without looking
adb("shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
def press(x, y, wait): adb("shell", "input", "tap", str(x), str(y)); time.sleep(wait)
def audio():
    for _ in range(4):
        at = tap("Audio", 3); print("audio at", at)
        if at: return True
        press(w // 2, h // 5, 2)
    return False
start(); tap("Close app", 4); tap("Wait", 3); up(); print("demo", again("Try the demo", 16)); again("Movies", 7)
t, ui = tell("movies")
last("Big Buck Bunny"); time.sleep(5); again("Play", 12, 2); tap("Got it", 2)
key(127); time.sleep(6); shot("paused"); print("sheet", audio()); tell("sheet")
tap("On", 2); tell("sheet-on"); tap("Night", 2); tell("sheet-night"); tap("Clear voices", 2); tell("sheet-voices")
adb("shell", "settings", "put", "system", "accelerometer_rotation", "0"); adb("shell", "settings", "put", "system", "user_rotation", "1"); time.sleep(5)
w, h = h, w; tell("sheet-wide"); key(4); time.sleep(2); shot("wide-closed")
adb("shell", "settings", "put", "system", "user_rotation", "0"); w, h = h, w; time.sleep(4)
adb("shell", "input", "tap", str(w // 2), str(h // 2)); time.sleep(6); shot("plays-on"); time.sleep(6); shot("plays-on-2")
show(page="VIDEO"); tell("set-video"); up(); tell("set-video-2"); up(); shot("set-video-3")
tap("Even sound", 2); tell("set-even-open")
log = adb("logcat", "-d", "-s", "AndroidRuntime:E"); print(log[-3000:])
print(adb("shell", "logcat -d | grep -i 'AudioSink\\|ExoPlayerImplInternal\\|Playback error' | tail -12"))
