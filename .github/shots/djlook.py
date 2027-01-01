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
start(); up(); print("demo", again("Try the demo", 16)); again("Music", 6); again("Albums", 5)
t, ui = tell("albums")
album = next((a for a in ("Chopin: Nocturnes", "Nocturnes") if a in t), None)
pick = [x for x in t if x not in ("Music", "Albums", "Artists", "Songs", "Genres", "Folders", "For you", "Home")]
print("album", album, pick[:30])
at = spot("Chopin: Complete Nocturnes") if not album else spot(album)
adb("shell", "input", "tap", *( [str(at[0]), str(at[1])] if at else [str(w // 4), str(int(h * .45))])); time.sleep(6)
t, ui = tell("album")
if PART == "small": up()
again("Play", 9, 2); t, ui = tell("playing")
if "Lyrics" not in t:
    last("Frédéric Chopin"); time.sleep(2); t, ui = tell("player")
cur = "DJ"
def mode(name, shots=""):
    """opens the sheet by the button that says what's on, picks one, closes it"""
    global cur
    last(cur); tell("sheet-" + shots + "-open")
    for _ in range(3):
        if spot(name): break
        adb("shell", "input", "swipe", str(w // 2), str(int(h * .70)), str(w // 2), str(int(h * .50)), "500"); time.sleep(1.2)
    got = tap(name, 6); tell("sheet-" + shots)
    if got and name != "Pick other songs": cur = "DJ" if name == "Off" else name
    key(4); time.sleep(1.5)
def skip(n):
    for _ in range(n): adb("shell", "input", "keyevent", "87"); time.sleep(6)
mode("Bridge", "bridge"); tell("row-lit"); tap("Queue", 3); tell("queue-bridge")
skip(1); tell("queue-bridge-1"); skip(2); tell("queue-bridge-3")
mode("Same artist", "artist"); tell("queue-artist"); skip(4); tell("queue-artist-4")
mode("Pick other songs", "others"); tell("queue-others"); mode("Off", "off"); tell("queue-off")
mode("Surprise me", "surprise"); tell("queue-surprise")
# closed and back: it goes on where it was
key(3); time.sleep(2); adb("shell", "am", "force-stop", PKG); time.sleep(3); start(); tell("back-home")
last("Frédéric Chopin"); time.sleep(3); tell("back-player"); tap("Queue", 3); tell("back-queue"); tap("More", 3); tell("more")
log = adb("logcat", "-d", "-s", "AndroidRuntime:E"); print(log[-3000:])
