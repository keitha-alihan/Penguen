# -*- coding: utf-8 -*-
"""
Nova VDS ajanı
--------------
VDS'te 7/24 çalışır:
  * Telegram kanalına "ekran" / "durum" / "programlar" yazınca cevap verir
  * Nova (telefon) "makinamda ne var?" deyince ekran görüntüsünü kanala atar, durumu sesli söyletir
  * İzlediğin program (ör. test.py) kapanırsa kanala haber verir
  * Açılınca "VDS ajanı çalışıyor" diye haber verir

İlk çalıştırmada bot anahtarını ve kanalı sorar, ayarları nova_vds.json'a kaydeder.
Gerekenler:  pip install mss psutil
"""
import json
import os
import platform
import secrets
import socket
import string
import sys
import threading
import time
import traceback
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
CONFIG_PATH = os.path.join(HERE, "nova_vds.json")
LOG_PATH = os.path.join(HERE, "nova_vds.log")

try:
    import psutil
except ImportError:
    psutil = None

try:
    import mss
    import mss.tools
except ImportError:
    mss = None

cfg = {}


# ----------------------------------------------------------------- yardımcılar

def log(msg):
    line = time.strftime("%d.%m %H:%M:%S ") + str(msg)
    print(line, flush=True)
    try:
        with open(LOG_PATH, "a", encoding="utf-8") as f:
            f.write(line + "\n")
    except Exception:
        pass


def save_cfg():
    with open(CONFIG_PATH, "w", encoding="utf-8") as f:
        json.dump(cfg, f, ensure_ascii=False, indent=2)


def tg(method, params=None, files=None, timeout=60):
    """Telegram Bot API çağrısı (sadece standart kütüphane)."""
    url = "https://api.telegram.org/bot%s/%s" % (cfg["token"], method)
    params = params or {}
    if files:
        boundary = "----nova" + secrets.token_hex(8)
        body = b""
        for k, v in params.items():
            body += ("--%s\r\nContent-Disposition: form-data; name=\"%s\"\r\n\r\n%s\r\n"
                     % (boundary, k, v)).encode("utf-8")
        for k, (fname, data, ctype) in files.items():
            body += ("--%s\r\nContent-Disposition: form-data; name=\"%s\"; filename=\"%s\"\r\n"
                     "Content-Type: %s\r\n\r\n" % (boundary, k, fname, ctype)).encode("utf-8")
            body += data + b"\r\n"
        body += ("--%s--\r\n" % boundary).encode("utf-8")
        req = urllib.request.Request(url, data=body)
        req.add_header("Content-Type", "multipart/form-data; boundary=" + boundary)
    else:
        req = urllib.request.Request(url, data=urllib.parse.urlencode(params).encode("utf-8"))
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        try:
            return json.loads(e.read().decode("utf-8"))
        except Exception:
            return {"ok": False, "description": str(e)}


def send(text):
    try:
        r = tg("sendMessage", {"chat_id": cfg["chat_id"], "text": text[:4000],
                               "disable_web_page_preview": "true"})
        if not r.get("ok"):
            log("Telegram mesajı gitmedi: %s" % r.get("description"))
    except Exception as e:
        log("Telegram hatası: %s" % e)


# ----------------------------------------------------------------- bilgi toplama

def window_titles():
    """Windows'ta açık pencerelerin başlıkları."""
    if platform.system() != "Windows":
        return []
    try:
        import ctypes
        from ctypes import wintypes
        user32 = ctypes.windll.user32
        titles = []

        @ctypes.WINFUNCTYPE(ctypes.c_bool, wintypes.HWND, wintypes.LPARAM)
        def cb(hwnd, _):
            if user32.IsWindowVisible(hwnd):
                n = user32.GetWindowTextLengthW(hwnd)
                if n > 0:
                    buf = ctypes.create_unicode_buffer(n + 1)
                    user32.GetWindowTextW(hwnd, buf, n + 1)
                    t = buf.value.strip()
                    if t and t not in ("Program Manager", "Settings", "Ayarlar") and t not in titles:
                        titles.append(t)
            return True

        user32.EnumWindows(cb, 0)
        return titles
    except Exception:
        return []


def processes_text():
    """Kullanıcının çalıştırdığı önemli programlar (python betikleri dahil)."""
    if not psutil:
        return []
    out = []
    skip = {"svchost.exe", "System", "Registry", "smss.exe", "csrss.exe", "wininit.exe",
            "services.exe", "lsass.exe", "winlogon.exe", "fontdrvhost.exe", "dwm.exe",
            "conhost.exe", "RuntimeBroker.exe", "sihost.exe", "taskhostw.exe", "ctfmon.exe",
            "SearchHost.exe", "StartMenuExperienceHost.exe", "TextInputHost.exe", "dllhost.exe",
            "System Idle Process", "explorer.exe", "spoolsv.exe", "WmiPrvSE.exe", "MsMpEng.exe",
            "SecurityHealthService.exe", "rdpclip.exe", "ShellExperienceHost.exe", "audiodg.exe"}
    me = os.getpid()
    for p in psutil.process_iter(["pid", "name", "cmdline", "memory_info"]):
        try:
            if p.info["pid"] == me or p.info["name"] in skip:
                continue
            name = p.info["name"] or ""
            cmd = p.info["cmdline"] or []
            if name.lower().startswith("python") and len(cmd) > 1:
                script = next((os.path.basename(c) for c in cmd[1:] if c.endswith(".py")), None)
                if script and script != os.path.basename(__file__):
                    out.append("🐍 " + script)
                continue
            mem = (p.info["memory_info"].rss if p.info["memory_info"] else 0) / 1e6
            if mem > 80:
                out.append("%s (%d MB)" % (name.replace(".exe", ""), mem))
        except Exception:
            continue
    return sorted(set(out))


def status_text(short=False):
    parts = []
    if psutil:
        cpu = psutil.cpu_percent(interval=0.5)
        ram = psutil.virtual_memory().percent
        disk = psutil.disk_usage(os.path.abspath(os.sep)).percent
        up_h = (time.time() - psutil.boot_time()) / 3600
        parts.append("İşlemci %%%d, bellek %%%d, disk %%%d. %d saattir açık." % (cpu, ram, disk, up_h))
    watched = watch_state()
    if watched:
        parts.append(watched)
    progs = processes_text()
    wins = window_titles()
    if short:
        names = [p.split(" (")[0].replace("🐍 ", "") for p in progs][:5]
        if names:
            parts.append("Çalışanlar: " + ", ".join(names) + ".")
        return " ".join(parts)
    text = "🖥️ VDS durumu (%s)\n" % time.strftime("%d.%m %H:%M")
    text += "\n".join(parts)
    if wins:
        text += "\n\n🪟 Açık pencereler:\n• " + "\n• ".join(wins[:12])
    if progs:
        text += "\n\n⚙️ Çalışan programlar:\n• " + "\n• ".join(progs[:15])
    return text


def screenshot_png():
    if mss:
        with mss.mss() as s:
            mon = s.monitors[0] if len(s.monitors) == 1 else s.monitors[1]
            img = s.grab(mon)
            return mss.tools.to_png(img.rgb, img.size)
    try:
        from PIL import ImageGrab
        import io
        buf = io.BytesIO()
        ImageGrab.grab().save(buf, "PNG")
        return buf.getvalue()
    except Exception:
        return None


def send_screenshot():
    try:
        png = screenshot_png()
    except Exception as e:
        log("Ekran görüntüsü hatası: %s" % e)
        png = None
    if not png:
        send("⚠️ Ekran görüntüsü alınamadı. (RDP penceresi kapalıysa masaüstü çizilmiyor olabilir; "
             "'pip install mss' yapıldı mı?)")
        return False
    cap = status_text(short=True)[:1000]
    r = tg("sendPhoto", {"chat_id": cfg["chat_id"], "caption": "🖥️ " + cap},
           files={"photo": ("ekran.png", png, "image/png")}, timeout=120)
    if not r.get("ok"):
        log("Fotoğraf gitmedi: %s" % r.get("description"))
        # fotoğraf çok büyükse belge olarak dene
        r = tg("sendDocument", {"chat_id": cfg["chat_id"], "caption": "🖥️ " + cap},
               files={"document": ("ekran.png", png, "image/png")}, timeout=120)
    return bool(r.get("ok"))


# ----------------------------------------------------------------- program izleme

_watch = {}  # anahtar kelime -> son görülme durumu (True/False)


def running_keywords():
    words = [w.lower() for w in cfg.get("watch", []) if w.strip()]
    if not words:
        return {}
    found = {w: False for w in words}
    haystack = []
    if psutil:
        me = os.getpid()
        for p in psutil.process_iter(["pid", "name", "cmdline"]):
            try:
                if p.info["pid"] == me:
                    continue
                haystack.append(((p.info["name"] or "") + " " + " ".join(p.info["cmdline"] or [])).lower())
            except Exception:
                pass
    haystack += [t.lower() for t in window_titles()]
    for w in words:
        found[w] = any(w in h for h in haystack)
    return found


def watch_state():
    if not cfg.get("watch"):
        return ""
    st = running_keywords()
    on = [w for w, v in st.items() if v]
    off = [w for w, v in st.items() if not v]
    s = []
    if on:
        s.append("Çalışıyor: " + ", ".join(on) + ".")
    if off:
        s.append("DURMUŞ: " + ", ".join(off) + "!")
    return " ".join(s)


def watch_loop():
    while True:
        try:
            st = running_keywords()
            for w, v in st.items():
                prev = _watch.get(w)
                if prev is True and v is False:
                    send("⚠️ %s durdu! (%s)" % (w, time.strftime("%H:%M")))
                    log("%s durdu" % w)
                elif prev is False and v is True:
                    send("✅ %s tekrar çalışıyor." % w)
                _watch[w] = v
        except Exception:
            log(traceback.format_exc())
        time.sleep(30)


def report_loop():
    minutes = int(cfg.get("report_minutes", 0) or 0)
    if minutes <= 0:
        return
    while True:
        time.sleep(minutes * 60)
        try:
            send(status_text())
        except Exception:
            log(traceback.format_exc())


# ----------------------------------------------------------------- Telegram komutları

HELP = ("🦊 Nova VDS komutları (kanala yaz):\n"
        "ekran – ekran görüntüsü\n"
        "durum – işlemci, bellek, çalışan programlar\n"
        "izle test.py – bu program durursa haber ver\n"
        "izleme – izlemeyi kapat\n"
        "yardım – bu liste")


def handle_command(text):
    t = text.strip().lower().lstrip("/")
    t = t.split("@")[0] if t.startswith(("ekran", "durum", "yard", "izle", "help", "start")) else t
    if t.startswith("ekran") or t.startswith("ss"):
        send_screenshot()
    elif t.startswith("durum") or t.startswith("programlar") or t.startswith("ne var"):
        send(status_text())
    elif t.startswith("izleme"):
        cfg["watch"] = []
        save_cfg()
        send("İzleme kapatıldı.")
    elif t.startswith("izle"):
        words = [w for w in text.strip().split()[1:] if w]
        if words:
            cfg["watch"] = words
            _watch.clear()
            save_cfg()
            send("👀 İzliyorum: " + ", ".join(words))
        else:
            send("Kullanım: izle test.py")
    elif t.startswith("yard") or t.startswith("help") or t.startswith("start"):
        send(HELP)


def telegram_loop():
    offset = None
    # eski mesajları atla
    try:
        r = tg("getUpdates", {"timeout": 0, "offset": -1})
        if r.get("ok") and r["result"]:
            offset = r["result"][-1]["update_id"] + 1
    except Exception:
        pass
    while True:
        try:
            params = {"timeout": 50, "allowed_updates": json.dumps(["message", "channel_post"])}
            if offset:
                params["offset"] = offset
            r = tg("getUpdates", params, timeout=70)
            if not r.get("ok"):
                log("getUpdates: %s" % r.get("description"))
                time.sleep(10)
                continue
            for u in r["result"]:
                offset = u["update_id"] + 1
                m = u.get("channel_post") or u.get("message")
                if not m or "text" not in m:
                    continue
                if str(m["chat"]["id"]) != str(cfg["chat_id"]):
                    continue  # sadece kendi kanalından komut al
                threading.Thread(target=handle_command, args=(m["text"],), daemon=True).start()
        except Exception as e:
            log("Telegram döngüsü: %s" % e)
            time.sleep(10)


# ----------------------------------------------------------------- Nova için HTTP

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def reply(self, code, obj):
        data = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        u = urllib.parse.urlparse(self.path)
        q = urllib.parse.parse_qs(u.query)
        key = (q.get("key") or [""])[0]
        if not secrets.compare_digest(key, cfg["key"]):
            time.sleep(1)
            return self.reply(403, {"ok": False, "say": "Anahtar yanlış."})
        try:
            if u.path == "/ping":
                return self.reply(200, {"ok": True, "say": "VDS'e bağlandım, her şey yolunda."})
            if u.path == "/durum":
                st = status_text(short=True)
                threading.Thread(target=lambda: send(status_text()), daemon=True).start()
                return self.reply(200, {"ok": True, "say": st})
            if u.path == "/ekran":
                ok = send_screenshot()
                st = status_text(short=True)
                say = ("Ekran görüntüsünü Telegram'a attım. " if ok else "Ekran görüntüsü alamadım. ") + st
                return self.reply(200, {"ok": ok, "say": say})
            return self.reply(404, {"ok": False, "say": "Böyle bir komut yok."})
        except Exception as e:
            log(traceback.format_exc())
            return self.reply(500, {"ok": False, "say": "VDS'te hata oldu: %s" % e})


def http_loop():
    port = int(cfg.get("port", 8765))
    srv = ThreadingHTTPServer(("0.0.0.0", port), Handler)
    log("Nova için kapı açık: port %d" % port)
    srv.serve_forever()


# ----------------------------------------------------------------- kurulum

def public_ip():
    try:
        with urllib.request.urlopen("https://api.ipify.org", timeout=10) as r:
            return r.read().decode().strip()
    except Exception:
        try:
            return socket.gethostbyname(socket.gethostname())
        except Exception:
            return "?"


def first_setup():
    print("\n=== Nova VDS ajanı – ilk kurulum ===\n")
    cfg["token"] = input("Telegram bot anahtarı (BotFather'ın verdiği): ").strip()
    print("\nŞimdi Telegram kanalına herhangi bir mesaj yaz (bot kanalda yönetici olmalı)...")
    chat = None
    for _ in range(60):
        r = tg("getUpdates", {"timeout": 5})
        if r.get("ok"):
            for u in reversed(r["result"]):
                m = u.get("channel_post") or u.get("message")
                if m:
                    chat = m["chat"]
                    break
        elif r.get("description"):
            print("Hata:", r.get("description"))
            sys.exit(1)
        if chat:
            break
        time.sleep(2)
    if not chat:
        cfg["chat_id"] = input("Kanal bulunamadı. Kanal kimliğini elle yaz (ör. -100123...): ").strip()
    else:
        cfg["chat_id"] = str(chat["id"])
        print("Kanal bulundu:", chat.get("title") or chat.get("first_name"))
    w = input("\nİzlenecek program (durursa haber veririm), boş geçebilirsin. Örn: test.py : ").strip()
    cfg["watch"] = [x for x in w.split() if x]
    rep = input("Kaç dakikada bir durum raporu atayım? (0 = atma) [0]: ").strip() or "0"
    cfg["report_minutes"] = int(rep) if rep.isdigit() else 0
    cfg["port"] = 8765
    alphabet = string.ascii_uppercase + string.digits
    cfg["key"] = "".join(secrets.choice(alphabet) for _ in range(10))
    save_cfg()
    print("\nAyarlar kaydedildi:", CONFIG_PATH)


def main():
    global cfg
    if os.path.exists(CONFIG_PATH):
        with open(CONFIG_PATH, encoding="utf-8") as f:
            cfg = json.load(f)
    if not cfg.get("token") or not cfg.get("chat_id"):
        first_setup()
    if not psutil or not mss:
        log("UYARI: 'pip install mss psutil' yapılmamış, bazı özellikler çalışmaz.")

    ip = public_ip()
    addr = "%s:%s" % (ip, cfg.get("port", 8765))
    send("🖥️ VDS ajanı çalışıyor (%s).\n\nNova ayarlarına yaz:\nVDS adresi: %s\nVDS anahtarı: %s\n\n%s"
         % (platform.node(), addr, cfg["key"], HELP))
    log("Hazır. Nova adresi: %s  anahtar: %s" % (addr, cfg["key"]))

    for target in (telegram_loop, watch_loop, report_loop):
        threading.Thread(target=target, daemon=True).start()
    http_loop()


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        pass
    except Exception:
        log(traceback.format_exc())
        input("Hata oluştu, kapatmak için Enter...")
