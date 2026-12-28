"""İmzalı APK'yı gerçek emülatörde uçtan uca dener. Kullanım: device_test.py <apk> <kilit|dayaniklilik|zaman>

Parçalar birbirinden bağımsızdır; CI'da ayrı emülatörlerde aynı anda çalışır."""
import re, subprocess, sys, time, os
PKG = "com.odakkilit.app"
OUT = "shots"; os.makedirs(OUT, exist_ok=True)
fails = []

def sh(cmd, check=False):
    r = subprocess.run(["adb", "shell", cmd], capture_output=True, text=True, timeout=120)
    return r.stdout + r.stderr
def adb(*a): return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=300)
def shot(name):
    with open(f"{OUT}/{name}.png", "wb") as f: f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
def overlay():
    w = sh("dumpsys window windows")
    m = re.search(r"Window #\d+ Window\{[^\n]*OdakKilitEkrani\}:(.*?)(?=\n  Window #|\Z)", w, re.S)
    return bool(m) and "isOnScreen=true" in m.group(1) and "isVisible=true" in m.group(1)
def top():
    m = re.search(r"(?:topResumedActivity|ResumedActivity)[=:]\s*ActivityRecord\{\S+ \S+ ([^/ ]+)/", sh("dumpsys activity activities"))
    return m.group(1) if m else ""
def wait(f, t=12):
    end = time.time() + t
    while time.time() < end:
        if f(): return True
        time.sleep(0.4)
    return False
def ok(name, cond):
    print(("GECTI  " if cond else "KALDI  ") + name, flush=True)
    if not cond: fails.append(name); shot("KALDI_" + re.sub(r"\W+", "_", name)); print("   top=", top(), "overlay=", overlay(), flush=True)
    if not cond: print("   baslayan ekranlar:", *[l[:260] for l in sh("logcat -d -b system,main -s ActivityTaskManager").splitlines() if "START u0" in l][-14:], sep="\n     ", flush=True)
def tap(text):
    for _ in range(12):
        sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml"); x = sh("cat /sdcard/u.xml")
        m = re.search(r'text="' + re.escape(text) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
        if m:
            a, b, c, d = map(int, m.groups()); sh(f"input tap {(a+c)//2} {(b+d)//2}"); time.sleep(1.2); return True
        time.sleep(0.8)
    print("   metin yok:", text, re.findall(r'text="([^"]+)"', x)[:40]); return False
def launcher(p): return sh(f"cmd package resolve-activity --brief -c android.intent.category.LAUNCHER {p}").split()[-1]
def start(p): sh(f"am start -n '{launcher(p)}'")
def installed(*c):
    have = sh("pm list packages"); return next((p for p in c if re.search(rf"package:{re.escape(p)}\s", have)), None)
def pid(): return sh(f"pidof {PKG}").strip()

print(adb("install", "-r", sys.argv[1]).stdout)
adb("root"); time.sleep(4); adb("wait-for-device")
sh("settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; input keyevent 82; wm dismiss-keyguard")
CLOCK = installed("com.google.android.deskclock", "com.android.deskclock")
DIALER = installed("com.google.android.dialer", "com.android.dialer")
OTHER = installed("com.google.android.calendar", "com.android.calendar", "com.android.chrome", "com.android.contacts")
print("clock", CLOCK, "dialer", DIALER, "other", OTHER)

GUARD = f"{PKG}/{PKG}.GuardService"
def guard(on):
    sh(f"settings put secure enabled_accessibility_services {GUARD if on else chr(34) * 2}; settings put secure accessibility_enabled {int(on)}"); time.sleep(3)
def guard_on(): return "ÖzgürKal" in "".join(re.findall(r"Bound services:.*", sh("dumpsys accessibility")))
def grant(with_guard=False):
    sh(f"appops set {PKG} android:get_usage_stats allow; appops set {PKG} SYSTEM_ALERT_WINDOW allow; dumpsys deviceidle whitelist +{PKG}; pm grant {PKG} android.permission.POST_NOTIFICATIONS")
    if with_guard: guard(True)
def seed(body):
    sh(f"am force-stop {PKG}")
    open("s.xml", "w").write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>" + body + "</map>")
    uid = sh(f"stat -c %u /data/data/{PKG}").strip()
    d = f"/data/data/{PKG}/shared_prefs"; sh(f"mkdir -p {d}; chown {uid}:{uid} {d}; chmod 771 {d}; restorecon {d}")
    adb("push", "s.xml", f"/data/data/{PKG}/shared_prefs/store.xml")
    sh(f"chown {uid}:{uid} /data/data/{PKG}/shared_prefs/store.xml; chmod 660 /data/data/{PKG}/shared_prefs/store.xml; restorecon /data/data/{PKG}/shared_prefs/store.xml")
def quick(ms):
    now = int(sh("date +%s").strip()) * 1000
    seed(f'<string name="quick">[{{&quot;start&quot;:{now-1000},&quot;end&quot;:{now+ms}}}]</string>')
    start(PKG); time.sleep(2); sh("input keyevent HOME")
PART = sys.argv[2]

if PART == "kilit":
    # 1) İzinler yokken izin ekranı
    start(PKG); time.sleep(4); shot("1_izinler")
    sh("uiautomator dump /sdcard/u.xml"); ok("Izin ekrani acilista gelir", "Required permissions" in sh("cat /sdcard/u.xml"))
    ok("Dil Turkce yapilir", tap("English") and tap("Türkçe")); time.sleep(2)
    sh("uiautomator dump /sdcard/u.xml"); ok("Izin ekrani Turkce", "Gerekli izinler" in sh("cat /sdcard/u.xml")); shot("1b_izinler_tr")
    grant()
    sh("input keyevent HOME"); time.sleep(1); start(PKG); time.sleep(2)
    ok("Devam et", tap("Devam et")); shot("2_ana_ekran")

    # 2) Uygulama seçimi arayüzden
    ok("Uygulama listesi", tap("Uygulamaları seç")); time.sleep(2); shot("3_uygulamalar")
    label = {"com.google.android.deskclock": "Clock", "com.android.deskclock": "Clock"}[CLOCK]
    def names():
        sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml"); o = re.findall(r'text="([^"]+)"', sh("cat /sdcard/u.xml")); print("   liste:", o[2:9]); return o
    def group(n, *apps):
        o = names(); head = f"İzinli uygulamalar ({n})"; return head in o and o[o.index(head) + 1:][:n + 1] == [*apps, "Diğer uygulamalar"]
    ok("Saat bastan izinli", group(1, label)); shot("3b_secili_ustte")
    ok("Takvim secilir", tap("Calendar")); ok("Secilen uygulama uste cikar", group(2, "Calendar", label))
    ok("Takvim kaldirilir", tap("Calendar")); ok("Kaldirilan uygulama alta iner", group(1, label))
    ok("Kaydedilir", tap("Kaydet"))
    ok("Plan ekrani", tap("Plan ekle")); shot("4_plan"); tap("Ayın günleri"); shot("5_plan_ay"); sh("input keyevent BACK"); time.sleep(1)

    # 3) Hızlı kilit
    
    def slide(part):
        sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml"); x = sh("cat /sdcard/u.xml")
        m = re.search(r'class="android.widget.SeekBar"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
        if not m: return ""
        l, t, r, b = map(int, m.groups()); y = (t + b) // 2
        sh(f"input swipe {(l + r) // 2} {y} {int(l + (r - l) * part) + {0.0: -35, 1.0: 35}.get(part, 0)} {y} 600"); time.sleep(1)
        sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml"); x = sh("cat /sdcard/u.xml")
        print("   sure:", re.findall(r'text="([^"]*(?:saat|dakika))"', x)); return x
    ok("Kaydirma en kisa", 'text="15 dakika"' in slide(0.0)); ok("Kaydirma en uzun", 'text="23 saat"' in slide(1.0)); shot("5b_sure")
    ok("Acilis saati secenegi", 'text="Açılış saati seç"' in slide(0.5)); ok("Kilitle dugmesi", tap("Kilitle")); time.sleep(1); shot("6_onay"); ok("Kilitle", tap("Kilitle")); time.sleep(2); shot("7_kilitli_uygulama_ici")
    ok("Servis calisiyor", "LockService" in sh(f"dumpsys activity services {PKG}"))
    sh("input keyevent HOME"); ok("Ana ekranda kilit", wait(overlay)); time.sleep(1); shot("8_kilit_ekrani")
    sh("input keyevent BACK"); time.sleep(1); ok("Geri tusu kapatmaz", overlay())
    start(CLOCK); ok("Izinli uygulama acilir", wait(lambda: not overlay() and top() == CLOCK)); time.sleep(2); ok("Izinli uygulama acik kalir", top() == CLOCK and not overlay())
    if OTHER:
        start(OTHER); ok("Izinsiz uygulama kapanir", wait(lambda: overlay() and top() != OTHER))
    for name, cmd in {
        "Ayarlar": "am start -a android.settings.SETTINGS",
        "Uygulama bilgisi": f"am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:{PKG}",
        "Ustte gosterme ayari": f"am start -a android.settings.action.MANAGE_OVERLAY_PERMISSION -d package:{PKG}",
        "Kullanim erisimi ayari": "am start -a android.settings.USAGE_ACCESS_SETTINGS",
        "Kaldirma penceresi": f"am start -a android.intent.action.DELETE -d package:{PKG}",
    }.items():
        sh(cmd); time.sleep(0.5); t0 = time.time()
        ok(f"{name} engellenir", wait(lambda: overlay() and not re.search("settings|packageinstaller", top()), 6)); print("   sure ~%.1f sn" % (time.time() - t0 + 0.5))
    # Yardımcı pencereler kendiliğinden öne geçemez, izinli uygulamanın içinden açılınca kalır
    PICK = "am start -a android.intent.action.OPEN_DOCUMENT -c android.intent.category.OPENABLE -t '*/*'"
    helper = lambda: re.search("documentsui|com.google.android.gms", top())
    sh("input keyevent HOME"); wait(overlay); time.sleep(1); print("   ", sh(PICK).strip()); time.sleep(0.5)
    ok("Dosya secici one gecemez", wait(lambda: overlay() and not helper(), 6)); time.sleep(3); ok("Kilit onde kalir", overlay() and not helper())
    out = sh("am start -n com.google.android.gms/.app.settings.GoogleSettingsLink"); print("   ", out.strip()); time.sleep(0.5)
    ok("Google Play Hizmetleri one gecemez", wait(lambda: overlay() and not helper(), 6)); time.sleep(3); ok("Kilit yine onde", overlay() and not helper())
    start(CLOCK); ok("Saat yeniden acilir", wait(lambda: not overlay() and top() == CLOCK)); time.sleep(1); sh(PICK); time.sleep(3)
    ok("Izinli uygulamadan dosya secici acilir", "documentsui" in top() and not overlay())
    sh("input keyevent HOME"); ok("Ana ekranda kilit doner", wait(overlay))
    start(DIALER); ok("Telefon uygulamasi acilir", wait(lambda: not overlay() and top() == DIALER))
    sh("input keyevent HOME"); wait(overlay); ok("Kilit ekranindaki Telefon dugmesi", tap("Telefon") and wait(lambda: not overlay() and top() == DIALER))

    # 4) Gelen ve giden çağrı
    sh("input keyevent HOME"); wait(overlay)
    adb("emu", "gsm", "call", "5551234"); time.sleep(4); shot("9_gelen_cagri")
    ok("Calarken kilit cekilir", wait(lambda: not overlay(), 6))
    sh("input keyevent KEYCODE_CALL"); time.sleep(3); shot("10_gorusme")
    ok("Cagri cevaplanir", "mCallState=2" in sh("dumpsys telephony.registry"))
    sh("input keyevent HOME"); ok("Gorusmede ana ekran kilitli", wait(overlay, 10)); print("   ses modu:", re.findall(r"(?i)mode[^\n]*(?:RINGTONE|IN_CALL|NORMAL)[^\n]*", sh("dumpsys audio"))[:4]); shot("10b_gorusme_ana_ekran")
    start(CLOCK); time.sleep(1); sh("am start -a android.settings.SETTINGS"); ok("Gorusmede de ayarlar engelli", wait(lambda: overlay() and "settings" not in top()))
    adb("emu", "gsm", "cancel", "5551234"); time.sleep(2)
    # Telefon sessizdeyken de arama gelir, cevaplanır ve kilit görüşmenin önüne geçmez
    sh("cmd notification set_dnd none; cmd audio set-ringer-mode SILENT; input keyevent HOME"); wait(overlay)
    adb("emu", "gsm", "call", "5559876"); time.sleep(5); print("   sessiz arama:", top(), "kilit", overlay()); shot("10c_sessiz_cagri")
    ok("Sessizde arama gelir", "mCallState=1" in sh("dumpsys telephony.registry"))
    sh("input keyevent KEYCODE_CALL"); time.sleep(4); ok("Sessizde arama cevaplanir", "mCallState=2" in sh("dumpsys telephony.registry"))
    adb("emu", "gsm", "cancel", "5559876"); time.sleep(2); sh("cmd notification set_dnd off; cmd audio set-ringer-mode NORMAL")

    # 5) Ayar değişikliği yolu kapalı
    start(PKG); time.sleep(2); before = sh(f"cat /data/data/{PKG}/shared_prefs/store.xml")
    tap("Uygulamaları seç"); time.sleep(1); sh("uiautomator dump /sdcard/u.xml"); x = sh("cat /sdcard/u.xml")
    ok("Kilitte uygulama listesi acilmaz", "Uygulama ara" not in x and "Kilit etkin" in x)
    ok("Kilitte hizli kilit yok", "Açılış saati seç" not in x); ok("Ayarlar degismedi", before == sh(f"cat /data/data/{PKG}/shared_prefs/store.xml"))

elif PART == "dayaniklilik":
    start(PKG); time.sleep(3); grant(False); quick(1800000); ok("Kilit baslar", wait(overlay))
    # 5b) İzin iptali: önce korumasız, sonra "Ayarları koruma" açıkken
    MANAGE = f"am start -a android.settings.action.MANAGE_OVERLAY_PERMISSION -d package:{PKG}"
    def seen(cmd, sec=5):
        """Ayarlar penceresinin dokunulabilir (odakta) kaldığı en uzun kesintisiz süre (sn)."""
        sh(cmd); t0 = time.time(); start_at = None; longest = 0
        while time.time() - t0 < sec:
            w = sh("dumpsys window")  # kalkan varken sayfaya dokunulamaz
            if "settings" in "".join(re.findall(r"mCurrentFocus=.*", w)) and "OzgurKalKalkan" not in w: start_at = start_at or time.time(); longest = max(longest, time.time() - start_at)
            else: start_at = None
        return longest
    print("   korumasiz acik kalma: %.2f sn" % seen(MANAGE)); ok("Korumasiz da ayarlar sonunda kapanir", wait(overlay))
    guard(True); print("   erisilebilirlik:", re.findall(r"(?:Bound|Enabled|Crashed) services:.*", sh("dumpsys accessibility")))
    ok("Koruma servisi bagli", wait(guard_on))
    for n in range(4):
        d = seen(MANAGE, 3); print("   izin sayfasi onde kaldi: %.2f sn" % d); ok(f"Izin sayfasi hemen kapanir {n + 1}", d < 1 and wait(overlay, 4)); ok(f"Kalkan kalkar {n + 1}", wait(lambda: "OzgurKalKalkan" not in sh("dumpsys window"), 4))
    ok("Erisilebilirlik ayari kapanir", seen("am start -a android.settings.ACCESSIBILITY_SETTINGS", 3) < 1 and wait(overlay, 4))
    ok("Bildirim ayarlari kapanir", seen("am start -a android.settings.NOTIFICATION_SETTINGS", 3) < 1 and wait(overlay, 4))
    ok("Uygulama bildirim ayari kapanir", seen(f"am start -a android.settings.APP_NOTIFICATION_SETTINGS --es android.provider.extra.APP_PACKAGE {PKG}", 3) < 1 and wait(overlay, 4))
    # Android'in "diğer uygulamaların üzerinde gösteriliyor" bildirimine gerçekten dokunulur
    sh("input keyevent HOME"); wait(overlay); time.sleep(3); sh("cmd statusbar expand-notifications"); time.sleep(3); sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml"); x = sh("cat /sdcard/u.xml"); time.sleep(3)
    b = re.search(r'text="[^"]*displaying over othe[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
    if b:
        l, t, r, d = map(int, b.groups()); s = seen(f"input tap {(l + r) // 2} {(t + d) // 2}", 4); print("   bildirimden acilan ayar onde kaldi: %.2f sn" % s); sh("cmd statusbar collapse"); ok("Bildirimden acilan ayar kapanir", s < 1 and wait(overlay, 4))
    else: print("   ustte gosterme bildirimi gorunmedi:", re.findall(r'text="([^"]+)"', x)[:40]); sh("cmd statusbar collapse")
    ok("Uygulama bilgisi kapanir", seen(f"am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:{PKG}", 3) < 1 and wait(overlay, 4))
    sh(f"appops set {PKG} SYSTEM_ALERT_WINDOW ignore"); time.sleep(2); shot("5c_izinsiz"); ok("Izin iptal olsa da kilit ekrani kalir", wait(overlay))
    ok("Izin iptalken ayarlar kapanir", seen("am start -a android.settings.SETTINGS", 3) < 1 and wait(overlay, 4))
    if OTHER: start(OTHER); ok("Izin iptalken izinsiz uygulama kapanir", wait(lambda: overlay() and top() != OTHER))
    start(DIALER); ok("Izin iptalken telefon acilir", wait(lambda: not overlay() and top() == DIALER))
    sh(f"appops set {PKG} SYSTEM_ALERT_WINDOW allow"); sh("input keyevent HOME"); ok("Izin donunce kilit surer", wait(overlay))
    print("   durdur:", sh(f"am stop-app {PKG}").strip()[:120]); ok("Bildirim panelinden durdurulunca geri gelir", wait(lambda: pid() and overlay(), 100))
    # 6) Süreç öldürülür, telefon yeniden başlatılır
    sh("input keyevent HOME"); old = pid(); sh(f"kill -9 {old}")
    ok("Surec olunce kilit geri gelir", wait(lambda: pid() not in ("", old) and overlay(), 90))
    sh("svc power reboot"); time.sleep(20); adb("wait-for-device")
    wait(lambda: sh("getprop sys.boot_completed").strip() == "1", 240); sh("input keyevent 82; wm dismiss-keyguard")
    ok("Yeniden baslatinca kilit gelir", wait(overlay, 120)); shot("11_yeniden_baslatma")
    if fails:
        print(sh(f"appops get {PKG}"), re.findall(r"android.title=[^\n]*", sh("dumpsys notification --noredact")), sh(f"dumpsys activity services {PKG}")[:1500], sh("logcat -d -s OdakKilit"), sep="\n")

elif PART == "zaman":
    start(PKG); time.sleep(3); grant()
    # 7) Saat ilerleyince kilit biter; planlı kilit kendiliğinden başlar
    now = int(sh("date +%s").strip()) * 1000
    seed(f'<string name="quick">[{{&quot;start&quot;:{now-1000},&quot;end&quot;:{now+45000}}}]</string>')
    start(PKG); time.sleep(2); sh("input keyevent HOME"); ok("Kisa kilit baslar", wait(overlay)); ok("Suresi dolunca acilir", wait(lambda: not overlay(), 60))
    ok("Servis durur", wait(lambda: "ServiceRecord" not in sh(f"dumpsys activity services {PKG}")))
    h, m, s = map(int, sh("date +%H:%M:%S").strip().split(":")); st = (h * 60 + m + (2 if s > 25 else 1)) % 1440
    seed(f'<string name="schedules">[{{&quot;id&quot;:1,&quot;repeat&quot;:&quot;WEEKLY&quot;,&quot;days&quot;:[1,2,3,4,5,6,7],&quot;start&quot;:{st},&quot;end&quot;:{(st+60)%1440},&quot;enabled&quot;:true}}]</string>')
    start(PKG); time.sleep(3); shot("12_plan_bekliyor"); sh("am start -a android.settings.SETTINGS"); ok("Plan oncesi telefon acik", not overlay() and "settings" in top())
    ok("Planli kilit kendiliginden baslar", wait(lambda: overlay() and "settings" not in top(), 130)); shot("13_planli_kilit")

    # 7b) Baştan izinli olan saat uygulamasının alarmı kilitte çalar ve kapatılabilir
    sh(f"pm grant {CLOCK} android.permission.POST_NOTIFICATIONS")
    def firing():
        return (any("USAGE_ALARM" in l and "state:started" in l for l in sh("dumpsys audio").splitlines())
                or any("deskclock" in l and re.search(r"channel=\w*firing", l, re.I) for l in sh("dumpsys notification --noredact").splitlines()))
    def ui():
        sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml"); return sh("cat /sdcard/u.xml")
    seed(""); start(CLOCK); time.sleep(4)
    h, m, s = map(int, sh("date +%H:%M:%S").strip().split(":")); base = h * 60 + m + (3 if s > 40 else 2)
    for t in (base, base + 3):
        X = "android.intent.extra.alarm"; sh(f"am start -a android.intent.action.SET_ALARM -p {CLOCK} --ei {X}.HOUR {t // 60 % 24} --ei {X}.MINUTES {t % 60} --ez {X}.SKIP_UI true"); time.sleep(2)
    quick(1800000); ok("Alarm oncesi kilit", wait(overlay))
    ok("Kilit ekraninda saat var", tap("Clock")); ok("Saat acilir", wait(lambda: top() == CLOCK and not overlay())); sh("input keyevent HOME"); ok("Kilit doner", wait(overlay))
    rang = wait(firing, 200); print("   saat", sh("date +%T").strip(), "kanallar", re.findall(r"deskclock[^\n]*?(channel=\w+)", sh("dumpsys notification --noredact"))[:6])
    ok("Alarm calar", rang); time.sleep(2); shot("14_alarm")
    sh("cmd statusbar expand-notifications"); time.sleep(2); x = ui(); shot("14b_bildirim")
    print("   bildirimler:", re.findall(r'(?:text|content-desc)="([^"]+)"', x)[:30])
    b = re.search(r'(?:text|content-desc)="(?:Dismiss|Stop|Turn off)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x, re.I)
    ok("Bildirimde kapatma dugmesi", b)
    if b: l, t, r, d = map(int, b.groups()); sh(f"input tap {(l + r) // 2} {(t + d) // 2}")
    ok("Alarm susar", wait(lambda: not firing(), 10)); sh("cmd statusbar collapse"); ok("Kilit yerinde", wait(overlay))
    sh("input keyevent SLEEP"); ok("Ekran kapaliyken alarm calar", wait(firing, 260)); time.sleep(3); sh("input keyevent WAKEUP; wm dismiss-keyguard"); time.sleep(2); shot("15_alarm_ekran_kapali")
    print("   ekran acilinca:", top(), "kilit", overlay(), re.findall(r'(?:text|content-desc)="([^"]+)"', ui())[:12])
    if top() == CLOCK: time.sleep(5); ok("Alarm ekrani onde kalir", top() == CLOCK and not overlay())
    sh(f"am start -a android.intent.action.DISMISS_ALARM -p {CLOCK} --es android.intent.extra.alarm.SEARCH_MODE android.next"); ok("Ikinci alarm susar", wait(lambda: not firing(), 10))
    sh("input keyevent HOME"); ok("Sonra kilit geri gelir", wait(overlay, 15))

    # 8) Bütün dillerde ana ekran, izin ekranı ve kilit ekranı
    seed("")
    NAMES = {"tr": ("Türkçe", "Telefon açık", "Filistin'e dua et"), "ar": ("العربية", "الهاتف مفتوح", "ادعُ لفلسطين"), "fa": ("فارسی", "گوشی باز است", "برای فلسطین دعا کن"),
             "zh": ("中文", "手机未锁定", "为巴勒斯坦祈祷"), "hi": ("हिन्दी", "फ़ोन खुला है", "फ़िलिस्तीन के लिए दुआ करें"), "es": ("Español", "Teléfono libre", "Reza por Palestina"),
             "fr": ("Français", "Téléphone libre", "Priez pour la Palestine"), "en": ("English", "Phone is unlocked", "Pray for Palestine")}
    def dump(): sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml"); return sh("cat /sdcard/u.xml")
    def box(text, x):
        m = re.search(r'text="' + re.escape(text) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x); return tuple(map(int, m.groups())) if m else None
    WIDTH = int(re.findall(r"(\d+)x\d+", sh("wm size"))[-1])
    start(PKG); time.sleep(3); last = "English"
    for code, (name, title, flag) in NAMES.items():
        ok(f"Dil {code}", tap(last) and tap(name)); time.sleep(2); last = name
        ok(f"Ana ekran {code}", wait(lambda: title in dump())); b = box(name, dump()); print("   dil dugmesi", b)
        ok(f"Yon {code}", bool(b) and ((b[0] + b[2]) / 2 < WIDTH / 2) == (code in ("ar", "fa"))); shot(f"dil_{code}_1")
        sh("input swipe 500 1900 500 300 200"); time.sleep(1); x = dump(); b = box(flag, x); print("   serit", b)
        ok(f"Filistin mesaji {code}", bool(b) and b[0] > WIDTH * 0.28 and b[2] <= WIDTH and b[3] > b[1]); shot(f"dil_{code}_2"); sh("input swipe 500 500 500 2100 200"); time.sleep(1)
    # Destek düğmesi İHH'nin sayfasını açar
    ok("Destek dugmesi icin Turkce", tap(last) and tap("Türkçe")); time.sleep(2); last = "Türkçe"
    sh("input swipe 500 1900 500 300 200"); time.sleep(1); ok("Destek dugmesi", tap("Filistin'e destek ol")); time.sleep(3); shot("16_destek")
    ok("IHH sayfasi acilir", any("START u0" in l and "ihh.org.tr" in l for l in sh("logcat -d -b system,main -s ActivityTaskManager").splitlines()) and top() != PKG)
    start(PKG); time.sleep(2); sh("input swipe 500 500 500 2100 200"); time.sleep(1)
    for code in ("ar", "hi"):
        tap(last); tap(NAMES[code][0]); time.sleep(2); last = NAMES[code][0]
        quick(1800000); ok(f"Kilit ekrani {code}", wait(overlay)); time.sleep(1); shot(f"kilit_{code}"); seed(""); start(PKG); time.sleep(3)
ok("Cokme yok", PKG not in sh("logcat -b crash -d"))
print(sh("logcat -b crash -d")[-3000:])
print("SONUC:", "TUMU GECTI" if not fails else "KALANLAR: " + "; ".join(fails)); sys.exit(bool(fails))
