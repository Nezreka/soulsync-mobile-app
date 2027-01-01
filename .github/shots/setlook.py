import glob, os, re, subprocess, sys, time
PKG = "net.ssync.app.staging"
PART = sys.argv[1]
TV = PART in ("tv", "tvcode", "tvsignin", "tvguide")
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
if PART == "demo":
    def again(what, wait=2, tries=6):
        for _ in range(tries):
            at = tap(what, wait)
            if at: return at
            time.sleep(3)
    adb("shell", "settings", "put", "global", "hide_error_dialogs", "1"); adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
    print(adb("shell", "am", "start", "-W", "-n", f"{PKG}/net.ssync.app.MainActivity")); time.sleep(14)
    again("Try the demo", 14); shot("demo-home")
    again("Open menu"); shot("demo-menu"); up(); shot("demo-menu-2"); again("Player Settings", 3) if spot("Player Settings") else again("Settings", 3)
    shot("demo-settings"); up(); up(); shot("demo-settings-2"); again("Server and sign-in", 2); shot("demo-server"); tap("Back", 2); shot("demo-back"); key(4); time.sleep(2); shot("demo-back-2")
    log = adb("logcat", "-d", "-s", "AndroidRuntime:E"); print(log[-3000:]); sys.exit(0)
if PART == "tvcode":
    show("PairingSandboxActivity", 14, short="WXM-8Q4"); shot("code"); key(20); shot("code-down"); key(20); shot("code-demo"); key(19, 19); key(23); time.sleep(1.5); shot("typed")
    for i in range(4): key(20); shot(f"typed-{i}")
    show("PairingSandboxActivity", 5); shot("no-codes")
    log = adb("logcat", "-d", "-s", "AndroidRuntime:E"); print(log[-3000:]); sys.exit(0)
if PART in ("guide", "tvguide"):
    def flick(): adb("shell", "input", "swipe", str(W // 2), str(int(H * .70)), str(W // 2), str(int(H * .38)), "500"); time.sleep(1.5)
    W, H = w, h
    def go(name, **flags):
        adb("shell", "am", "force-stop", PKG)
        extra = [x for k in flags for x in ("--ez", k, "true")] + (["--ez", "tv", "true"] if TV else [])
        adb("shell", "am", "start", "-W", "-n", f"{PKG}/net.ssync.app.player.GuideSandboxActivity", *extra); time.sleep(12); shot(name)
    if TV:
        go("tv"); key(20, 20); shot("tv-down"); key(22); key(23); time.sleep(1.5); shot("tv-picked")
    else:
        go("phone"); flick(); shot("phone-scrolled"); tap("Morning Harbor"); shot("phone-picked")
        go("phone-mini", mini=True)
        go("phone-now"); tap("On now", 2); shot("phone-now")
        adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
        adb("shell", "wm", "size", "1920x1080"); adb("shell", "wm", "density", "400"); time.sleep(6); W, H = 1920, 1080
        go("handheld"); flick(); shot("handheld-scrolled"); tap("Later", 5); shot("handheld-later"); tap("Now", 2); tap("Morning Harbor"); shot("handheld-picked")
        go("handheld-mini", mini=True); flick(); shot("handheld-mini-scrolled")
        for _ in range(6): flick()
        shot("handheld-mini-end")
        go("handheld-ask"); tap("Filter", 3); say("bar"); shot("handheld-ask"); tap("Done", 2); shot("handheld-none-or-some")
    log = adb("logcat", "-d", "-s", "AndroidRuntime:E"); print(log[-3000:]); sys.exit(0)
if PART == "demowalk":
    # every page of the demo on a handheld held sideways: what stands still, what's cut
    def again(what, wait=2, tries=4):
        for _ in range(tries):
            at = tap(what, wait)
            if at: return at
            time.sleep(3)
    adb("shell", "settings", "put", "global", "hide_error_dialogs", "1"); adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
    adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
    adb("shell", "wm", "size", "1920x1080"); adb("shell", "wm", "density", "400"); time.sleep(8); w, h = 1920, 1080
    for _ in range(3):
        if not tap("Close app", 4): break
    print(adb("shell", "am", "start", "-W", "-n", f"{PKG}/net.ssync.app.MainActivity")); time.sleep(14)
    for _ in range(3):
        if not tap("Close app", 4): break
    up(); again("Try the demo", 14); tap("Close app", 4)
    def flick(): adb("shell", "input", "swipe", "1000", "760", "1000", "330", "500"); time.sleep(1.5)
    for page in ("Home", "Movies", "TV Shows", "Music", "Watchlist", "Playlists", "Search", "Settings", "Player Settings", "Calendar", "Collections"):
        if not again(page, 6, 1): continue
        n = page.replace(" ", "-").lower(); shot(f"walk-{n}-1"); flick(); shot(f"walk-{n}-2"); key(4) if page == "Search" else None; time.sleep(1)
    again("Movies", 6, 2); tap("Sintel", 7); shot("walk-film-1"); flick(); shot("walk-film-2")
    again("Music", 6, 2); again("Albums", 5, 2); shot("walk-albums"); adb("shell", "input", "tap", "380", "800"); time.sleep(6); shot("walk-album-1"); flick(); shot("walk-album-2")
    again("Music", 6, 2); again("For you", 4, 1); again("Library Shuffle", 9, 2); shot("walk-playing-1"); flick(); shot("walk-playing-2"); key(4); time.sleep(3); shot("walk-after-playing")
    ui = adb("shell", "uiautomator dump /sdcard/u.xml >/dev/null; cat /sdcard/u.xml"); open("shots/ui.txt", "w").write(ui)
    log = adb("logcat", "-d", "-s", "AndroidRuntime:E"); print(log[-3000:]); sys.exit(0)
if PART == "demoguide":
    def again(what, wait=2, tries=6):
        for _ in range(tries):
            at = tap(what, wait)
            if at: return at
            time.sleep(3)
    adb("shell", "settings", "put", "global", "hide_error_dialogs", "1"); adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
    adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
    adb("shell", "wm", "size", "1920x1080"); adb("shell", "wm", "density", "400"); time.sleep(6); w, h = 1920, 1080
    for _ in range(3):
        if not tap("Close app", 4): break
    print(adb("shell", "am", "start", "-W", "-n", f"{PKG}/net.ssync.app.MainActivity")); time.sleep(14)
    for _ in range(3):
        if not tap("Close app", 4): break
    up(); again("Try the demo", 14); tap("Close app", 4); shot("demo-home")
    again("Guide", 8, 3) or again("Live Guide", 8, 3); shot("demo-guide"); up(); shot("demo-guide-2")
    ui = adb("shell", "uiautomator dump /sdcard/u.xml >/dev/null; cat /sdcard/u.xml"); open("shots/ui.txt", "w").write(ui)
    adb("shell", "input", "tap", "300", "700"); time.sleep(6); tap("Got it", 6); shot("demo-tuned"); key(4); time.sleep(3); shot("demo-mini"); up(); shot("demo-mini-2")
    log = adb("logcat", "-d", "-s", "AndroidRuntime:E"); print(log[-3000:]); sys.exit(0)
if PART in ("signin", "tvsignin"):
    show("PairingSandboxActivity", 14, signin="password"); shot("password"); show("PairingSandboxActivity", 6, signin="password", name="Den"); shot("password-name")
    for i in range(4 if TV else 0): key(20); shot(f"down-{i}")
    show("PairingSandboxActivity", 6, signin="sso"); shot("sso")
    if not TV:
        adb("shell", "wm", "size", "1920x1080"); adb("shell", "wm", "density", "400"); time.sleep(6); show("PairingSandboxActivity", 6, signin="password"); shot("handheld")
    log = adb("logcat", "-d", "-s", "AndroidRuntime:E"); print(log[-3000:]); sys.exit(0)
if PART == "pairphone":
    show("PairingSandboxActivity", 14); shot("pair"); show("PairingSandboxActivity", 5, short="WXM-8Q4"); shot("code")
    adb("shell", "wm", "size", "720x1280"); adb("shell", "wm", "density", "320"); adb("shell", "settings", "put", "system", "font_scale", "1.3"); time.sleep(6)
    show("PairingSandboxActivity", 6); shot("small-pair"); sys.exit(0)
show(wait=14)
if TV:
    shot("tv-0")
    names = ["display", "subtitles", "livetv", "bell", "server"]
    key(20); shot("tv-1")
    show(); key(22, 22); shot("tv-in")
    for i in range(5): key(20, 20, 20); shot(f"tv-play-{i}")
    for i, n in enumerate(names):
        show(); key(*[19] * 8); key(*[20] * (i + 1)); key(23); time.sleep(1.5); shot(f"tv-{n}"); key(22)
        for j in range(3): key(20, 20, 20); shot(f"tv-{n}-{j}")
    show("PairingSandboxActivity", 5, short="WXM-8Q4"); shot("tv-code")
elif PART == "small":
    show(); shot("small-list"); up(); shot("small-list-2")
    for p in ("MUSIC", "VIDEO", "LOOK", "LINK"): show(page=p); shot(f"small-{p}")
    say("abc123"); shot("small-LINK-typed"); tap("Continue", 2.5); shot("small-LINK-who"); tap("Mara's PIN", 2); say("4711"); shot("small-LINK-pin")
    show("PairingSandboxActivity", 5, short="WXM-8Q4"); shot("small-code"); up(); shot("small-code-2")
else:
    shot("list"); up(); up(); shot("list-2")
    back = tap("Server and sign-in", 2); shot("server"); up(); shot("server-2"); key(4); time.sleep(1.2); shot("back-in-list")
    for p, n in (("MUSIC", 3), ("VIDEO", 3), ("LANGUAGES", 2), ("LIVETV", 1), ("LOOK", 3), ("NOTIFICATIONS", 3), ("HEAR", 1), ("SCREENSAVER", 1), ("SHARING", 2), ("ISSUES", 1)):
        show(page=p); shot(p)
        for i in range(1, n): up(); shot(f"{p}-{i + 1}")
    show(page="MUSIC"); tap("Crossfade"); shot("crossfade-open"); tap("6 seconds"); shot("crossfade-picked")
    show(page="VIDEO"); up(); tap("Video quality"); shot("quality-open")
    show(page="LINK"); shot("LINK"); say("zzz999"); shot("LINK-typed"); tap("Continue", 2.5); shot("LINK-wrong")
    show(page="LINK"); say("abc123"); tap("Continue", 2.5); shot("LINK-who"); tap("Mara's PIN"); say("1"); tap("Let it in", 2.5); shot("LINK-wrong-pin")
    tap("Mara's PIN"); key(67, 67); say("4711"); shot("LINK-pin"); tap("Let it in", 2.5); shot("LINK-done")
    show(page="LINK", state="joins"); say("abc123"); key(66); time.sleep(2.5); tap("Mara's PIN"); say("4711"); key(66); time.sleep(2.5); shot("LINK-done-enter")
    for s in ("old", "off", "member", "nopin", "joins", "password"):
        show(page="LINK", state=s); shot(f"LINK-{s}")
        if s in ("nopin", "joins", "password"): say("abc123"); tap("Continue", 2.5); shot(f"LINK-{s}-who")
    show(state="plain"); show(page="MUSIC", state="plain"); up(); shot("MUSIC-plain")
    show("PairingSandboxActivity", 5); shot("pair"); show("PairingSandboxActivity", 5, short="WXM-8Q4"); shot("code")
log = adb("logcat", "-d", "-s", "AndroidRuntime:E")
print(log[-3000:]); open("shots/crash.txt", "w").write(log)
