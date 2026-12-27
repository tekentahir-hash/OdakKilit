"""Siteden indirilen APK, Play Protect'in engellediği yetkileri istememeli; Play sürümü korumayı içermeli, bağış bağlantısı içermemeli."""
import sys, zipfile
def has(apk, text):
    m = zipfile.ZipFile(apk).read("AndroidManifest.xml")
    return text.encode() in m or text.encode("utf-16le") in m
web, play = sys.argv[1:]
for t in ("BIND_ACCESSIBILITY_SERVICE", "BIND_NOTIFICATION_LISTENER_SERVICE", "READ_SMS", "RECEIVE_SMS"):
    assert not has(web, t), t
assert has(web, "SYSTEM_ALERT_WINDOW") and has(play, "BIND_ACCESSIBILITY_SERVICE")
def code(apk):
    z = zipfile.ZipFile(apk); return b"".join(z.read(n) for n in z.namelist() if n.endswith(".dex"))
assert b"ihh.org.tr" in code(web) and b"ihh.org.tr" not in code(play), "bagis baglantisi"
print("Yetkiler uygun")
