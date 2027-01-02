#!/usr/bin/env python3
"""Наскрізна перевірка: застосунок в емуляторі синхронізується зі справжнім Syncthing на машині збірки.

Усе робиться через інтерфейс, як робив би користувач: додати пристрій, вибрати
папки месенджерів, дочекатися файлів на «сервері».

Дві незалежні частини виконуються паралельно на окремих емуляторах:
  sync    додавання пристрою, папки, сповіщення, VPN, умови роботи, збій ядра;
  update  оновлення із застосунку та автозапуск після перезавантаження.
"""
import base64, functools, hashlib, http.server, io, json, os, re, shutil, socket, subprocess, sys, tempfile, threading, time, unicodedata
import xml.etree.ElementTree as ET
from PIL import Image

PART, APK, UPDATE, SERVER, VPN = sys.argv[1:6]
PKG = "io.github.drakula21a42.syncthing"
VPN_PKG = "io.github.drakula21a42.testvpn"
HOME = tempfile.mkdtemp()
server = None
FILES = {
    "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/a.jpg": True,
    "Android/media/com.whatsapp/WhatsApp/Media/.Statuses/status.jpg": False,
    "Android/media/com.whatsapp/WhatsApp/Databases/msgstore.db": False,
    "Pictures/Telegram/b.jpg": True,
    "Pictures/Viber/c.jpg": True,
}

# Назва в розкладеній формі Unicode: так файли називають macOS та iPhone.
DOCS = "/sdcard/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents"
NAME = "Тест й ї.pdf"
DECOMPOSED = unicodedata.normalize("NFD", NAME)


def adb(*args, check=True):
    r = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=120)
    if check and r.returncode:
        raise RuntimeError(f"adb {args}: {r.stdout}{r.stderr}")
    return r.stdout


def wait(what, check, seconds=60):
    end = time.time() + seconds
    while time.time() < end:
        value = check()
        if value:
            print("ГАРАЗД:", what, flush=True)
            return value
        time.sleep(1)
    raise RuntimeError("не дочекався: " + what)


def networks():
    """Основна мережа Android і всі під'єднані: {номер: (вид, чи перевірено інтернет)}."""
    dump = adb("shell", "dumpsys", "connectivity", check=False)
    default = re.search(r"Active default network: (\w+)", dump)
    found = {}
    for number, info in re.findall(r"NetworkAgentInfo\s*\{\s*network\{(\d+)\}(.*)", dump):
        kind = re.search(r"Transports: ([\w|]+)", info)
        found.setdefault(number, (kind[1] if kind else "?", bool(re.search(r"\bVALIDATED\b", info))))
    return default[1] if default else None, found


def wifi():
    """Вмикає Wi-Fi і чекає, доки він стане основною мережею Android.

    Під'єднаного Wi-Fi замало: доки Android не перевірив на ньому інтернет,
    основною лишається мобільна мережа, і застосунок правильно чекає.
    """
    adb("shell", "svc", "wifi", "enable")
    retry, last = time.time() + 30, None

    def ready():
        nonlocal retry, last
        default, found = networks()
        if (default, found) != last:
            last = default, found
            print("Мережі: основна", default, found, flush=True)
        if "WIFI" in found.get(default, ("",))[0]:
            return True
        if time.time() > retry:
            print("Wi-Fi не став основною мережею, вмикаю його знову", flush=True)
            adb("shell", "svc", "wifi", "disable")
            time.sleep(2)
            adb("shell", "svc", "wifi", "enable")
            retry = time.time() + 30
        return False

    wait("Wi-Fi основна мережа емулятора", ready, 150)


def vpn(on):
    """Вмикає або вимикає порожній VPN, який забирає весь трафік телефона."""
    adb("shell", "am", "start", "-W", "-n", VPN_PKG + "/.SwitchActivity", "--ez", "on", str(on).lower())
    active = lambda: any("VPN" in kind for kind, _ in networks()[1].values())
    wait("VPN увімкнено" if on else "VPN вимкнено", lambda: active() == on, 20)


def log():
    return adb("logcat", "-d", "-s", "STClient")


def notification():
    """Заголовок, текст і прогрес постійного сповіщення служби."""
    dump = adb("shell", "dumpsys", "notification", "--noredact")
    text = ""
    for record in dump.split("NotificationRecord(")[1:]:
        if f"pkg={PKG} " in record and "id=1 " in record:
            text = " | ".join(re.findall(r"android\.(?:title|text|bigText|progress)=\w+ \((.*?)\)\n", record, re.S))
            break
    if text != notification.last:
        print("Сповіщення:", text.replace("\n", " / "), flush=True)
        notification.last = text
    return text


notification.last = None


def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False)
    text = adb("shell", "cat", "/sdcard/ui.xml", check=False)
    try:
        return [n.attrib for n in ET.fromstring(text[text.index("<"):]).iter("node")]
    except (ET.ParseError, ValueError):
        return []


def find(text, exact=True):
    for n in nodes():
        for value in (n.get("text", ""), n.get("content-desc", "")):
            if value and (value == text if exact else text in value):
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", n["bounds"]))
                return (x1 + x2) // 2, (y1 + y2) // 2
    return None


def see(text, seconds=30, exact=False):
    return wait(f"на екрані «{text}»", lambda: find(text, exact), seconds)


def scroll(up=False):
    width, height = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
    x = str(width // 2)
    low, high = str(height * 65 // 100), str(height * 25 // 100)
    adb("shell", "input", "swipe", x, high if up else low, x, low if up else high, "300")


def reveal(text, seconds=60):
    """Гортає вниз і вгору, доки не побачить текст: місце рядка залежить від вмісту екрана."""
    step = -1

    def look():
        nonlocal step
        if find(text, exact=False):
            return True
        step += 1
        if step:
            scroll(up=(step - 1) // 5 % 2 == 1)
        return False

    return wait(f"на екрані «{text}»", look, seconds)


def tap(text, exact=True):
    for attempt in range(6):
        spot = find(text, exact)
        if spot:
            adb("shell", "input", "tap", str(spot[0]), str(spot[1]))
            time.sleep(1.2)
            return
        if attempt >= 2:
            scroll()
        time.sleep(1)
    raise RuntimeError(f"немає кнопки «{text}»")


def write(field, value):
    tap(field)
    adb("shell", "input", "keyevent", "KEYCODE_MOVE_END")
    adb("shell", "input", "text", value)
    # Клавіатура може з'явитися із запізненням, тому закриваємо її, доки не зникне.
    for _ in range(5):
        time.sleep(1)
        if "mInputShown=true" not in adb("shell", "dumpsys", "input_method"):
            break
        adb("shell", "input", "keyevent", "111")


def shot(name):
    """Знімок екрана в журнал збірки, щоб вигляд можна було переглянути без телефона."""
    png = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout
    try:
        image = Image.open(io.BytesIO(png)).convert("RGB")
    except OSError as e:
        print(f"Знімка {name} немає: {e}", flush=True)
        return
    jpg = io.BytesIO()
    image.resize((400, image.height * 400 // image.width)).save(jpg, "JPEG", quality=72)
    data = base64.b64encode(jpg.getvalue()).decode()
    for i in range(0, len(data), 4000):
        print(f"SHOT {name} {data[i:i + 4000]}")
    sys.stdout.flush()


def api(method, path, body=None):
    with socket.socket(socket.AF_UNIX) as s:
        s.connect(HOME + "/api")
        data = json.dumps(body).encode() if body is not None else b""
        s.sendall(f"{method} {path} HTTP/1.0\r\nHost: localhost\r\nX-API-Key: test\r\nContent-Length: {len(data)}\r\n\r\n".encode() + data)
        raw = b""
        while chunk := s.recv(65536):
            raw += chunk
    head, _, text = raw.partition(b"\r\n\r\n")
    if int(head.split()[1]) > 299:
        raise RuntimeError(f"{path}: {raw}")
    return json.loads(text) if text.strip() else None


def serve_update():
    """Локальна копія відповіді GitHub Releases із новішою версією."""
    www = HOME + "/www"
    os.makedirs(www)
    shutil.copy(UPDATE, www + "/update.apk")
    data = open(UPDATE, "rb").read()
    json.dump({"tag_name": "v0.3.999999", "assets": [{
        "name": "update.apk", "size": len(data), "digest": "sha256:" + hashlib.sha256(data).hexdigest(),
        "browser_download_url": "http://10.0.2.2:8099/update.apk"}]}, open(www + "/latest.json", "w"))
    handler = functools.partial(http.server.SimpleHTTPRequestHandler, directory=www)
    httpd = http.server.ThreadingHTTPServer(("0.0.0.0", 8099), handler)
    threading.Thread(target=httpd.serve_forever, daemon=True).start()


def received():
    return {f for _, _, fs in os.walk(HOME + "/sync") for f in fs}


def start():
    """Сервер на машині збірки та застосунок з усіма дозволами. Повертає ID обох."""
    serve_update()
    env = dict(os.environ, HOME=HOME, STHOMEDIR=HOME + "/st", STNOBROWSER="1", STNOUPGRADE="1",
               STGUIADDRESS=f"unix://{HOME}/api", STGUIAPIKEY="test")
    server_log = open(HOME + "/log", "w")
    global server
    server = subprocess.Popen([SERVER, "serve"], env=env, stdout=server_log, stderr=server_log)
    wait("сервер запущено", lambda: os.path.exists(HOME + "/api"))
    time.sleep(2)
    server_id = api("GET", "/rest/system/status")["myID"]
    api("PATCH", f"/rest/config/devices/{server_id}", {"name": "Server"})

    adb("install", "-r", APK)
    for path in FILES:
        d = "/sdcard/" + os.path.dirname(path)
        adb("shell", f"mkdir -p '{d}' && echo '{path}' > '/sdcard/{path}'")
    adb("shell", f"mkdir -p '{DOCS}' && echo doc > '{DOCS}/{DECOMPOSED}'")
    # Розміри звичайного телефона, а не крихітного екрана емулятора за замовчуванням.
    adb("shell", "wm", "size", "1080x2340")
    adb("shell", "wm", "density", "420")
    adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
    see("Однакові файли")
    shot("0-welcome")
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "appops", "set", "--uid", PKG, "MANAGE_EXTERNAL_STORAGE", "allow")
    adb("shell", "appops", "set", PKG, "REQUEST_INSTALL_PACKAGES", "allow")
    adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
    wifi()
    adb("logcat", "-c")
    adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
    wait("ядро працює", lambda: "API готовий" in log())
    phone_id = re.search(r"device=([A-Z0-9-]{63})", log()).group(1)
    see("Під'єднайте перший пристрій")
    shot("1-start")
    return server_id, phone_id


def pair(server_id, phone_id):
    """Додає пристрій і папки месенджерів через інтерфейс і чекає на файли."""
    tap("Додати пристрій")
    write("ID пристрою", server_id)
    write("Назва", "Server")
    write("Адреси", ",tcp://10.0.2.2:22000")
    shot("3-new-device")
    tap("Додати пристрій")
    see("Server", 20, exact=True)

    offer = wait("сервер бачить телефон", lambda: api("GET", "/rest/cluster/pending/devices").get(phone_id), 90)
    assert offer["name"] != "localhost", "телефон не отримав зрозумілого імені"
    api("PUT", f"/rest/config/devices/{phone_id}", {"deviceID": phone_id, "name": "Phone"})
    see("У мережі", 120, exact=True)
    shot("4-devices")

    tap("Папки")
    tap("Додати папку")
    see("Що синхронізувати")
    shot("5a-sheet")
    tap("Месенджери")
    see("WhatsApp медіа")
    shot("5-messengers")
    tap("Додати: 3")
    see("Очікує підтвердження", 60)
    shot("6-waiting")

    pending = wait("сервер отримав 3 папки", lambda: (p := api("GET", "/rest/cluster/pending/folders")) and len(p) == 3 and p, 60)
    for fid, item in pending.items():
        label = item["offeredBy"][phone_id]["label"]
        api("PUT", f"/rest/config/folders/{fid}",
            {"id": fid, "label": label, "path": f"{HOME}/sync/{label}", "devices": [{"deviceID": phone_id}]})

    wanted = {os.path.basename(p) for p, ok in FILES.items() if ok}
    wait("файли месенджерів на сервері", lambda: wanted <= received(), 120)
    extra = {os.path.basename(p) for p, ok in FILES.items() if not ok} & received()
    assert not extra, f"потрапило зайве: {extra}"
    wait("документ із розкладеною назвою на сервері", lambda: NAME in received(), 30)
    see("Усе синхронізовано", 60)
    shot("7-synced")


def sync(server_id, phone_id):
    tap("Пристрої")
    tap("Показати QR-код")
    see(phone_id, exact=False)
    shot("2-code")
    tap("Назад")
    tap("Додати пристрій")
    write("ID пристрою", "WRONG")
    tap("Додати пристрій")
    see("Це не схоже на ID", 10)
    tap("Назад")
    pair(server_id, phone_id)

    adb("shell", "echo new > /sdcard/Pictures/Viber/new.jpg")
    wait("нове фото надіслано саме", lambda: "new.jpg" in received(), 90)

    # Прогрес у сповіщенні: сповільнюємо приймання, щоб передавання тривало достатньо довго.
    seen = lambda text: text in notification()
    wait("у сповіщенні стан спокою", lambda: seen("Усе синхронізовано") and re.search(r"\d+ файл", notification()), 60)
    api("PATCH", "/rest/config/options", {"maxRecvKbps": 1500, "limitBandwidthInLan": True})
    adb("shell", "dd if=/dev/urandom of=/sdcard/Pictures/Viber/big.bin bs=1048576 count=60")
    progress = r"Надсилання · [1-9]\d?%"
    wait("у сповіщенні відсоток, залишок і швидкість",
         lambda: re.search(progress, notification()) and re.search(r"Залишилося .+ МБ · .+Б/с", notification()), 120)
    adb("shell", "cmd", "statusbar", "expand-notifications")
    time.sleep(3)
    shot("7a-progress")
    adb("shell", "cmd", "statusbar", "collapse")
    api("PATCH", "/rest/config/options", {"maxRecvKbps": 0, "limitBandwidthInLan": False})
    wait("великий файл на сервері", lambda: "big.bin" in received(), 120)
    wait("після передавання знову спокій", lambda: seen("Усе синхронізовано"), 60)

    tap("WhatsApp медіа")
    tap("Перевірити")
    time.sleep(5)
    names = adb("shell", f"ls '{DOCS}'").split("\n")
    assert names[0] == DECOMPOSED, f"ядро перейменувало чужий файл: {names}"
    assert NAME in received(), "повторна перевірка видалила документ на сервері"
    tap("Назад")

    tap("Viber фото")
    see("Усі файли на місці", 30)
    shot("8-folder")
    tap("Назад")

    # Папка від сервера на телефон.
    os.makedirs(HOME + "/docs")
    open(HOME + "/docs/hello.txt", "w").write("hi")
    api("PUT", "/rest/config/folders/docs-1",
        {"id": "docs-1", "label": "Docs", "path": HOME + "/docs", "devices": [{"deviceID": phone_id}]})
    see("Нова папка «Docs»", 60)
    shot("9-offer")
    tap("Прийняти")
    tap("Створити папку")
    tap("Створити")
    tap("Вибрати «Docs»")
    tap("Додати папку")
    wait("файл із сервера на телефоні", lambda: "hi" in adb("shell", "cat /sdcard/Docs/hello.txt", check=False), 90)

    # Після вимкнення VPN сервер має знайтися одразу, а не за розкладом спроб ядра (до хвилини).
    adb("install", "-r", VPN)
    adb("shell", "appops", "set", VPN_PKG, "ACTIVATE_VPN", "allow")
    tap("Пристрої")
    see("У мережі", 30, exact=True)
    vpn(True)
    see("Не в мережі", 40)
    shot("9a-vpn")
    vpn(False)
    started = time.time()
    see("У мережі", 25, exact=True)
    print(f"Зв'язок після VPN повернувся за {time.time() - started:.0f} с", flush=True)

    tap("Налаштування")
    see("Лише через Wi-Fi")
    shot("10-settings")

    # Умови: без Wi-Fi ядро зупиняється, з Wi-Fi повертається.
    adb("logcat", "-c")
    adb("shell", "svc", "wifi", "disable")
    wait("без Wi-Fi синхронізація чекає", lambda: "чекаю: WIFI" in log(), 60)
    wait("у сповіщенні очікування Wi-Fi", lambda: seen("Очікування Wi-Fi"), 20)
    tap("Папки")
    see("Очікування Wi-Fi")
    shot("11-no-wifi")
    wifi()
    wait("з Wi-Fi повертається", lambda: "API готовий" in log(), 90)

    adb("root", check=False)
    time.sleep(3)
    adb("wait-for-device")
    adb("logcat", "-c")
    adb("shell", "pkill -9 -f libsyncthing.so")
    wait("перезапуск після збою", lambda: "API готовий" in log(), 60)
    adb("shell", "cmd", "uimode", "night", "yes")
    time.sleep(3)
    shot("12-dark")


def update(server_id, phone_id):
    tap("Пристрої")
    pair(server_id, phone_id)

    # Оновлення із застосунку: без діалогів, зі збереженням даних і автозапуском після.
    tap("Папки")
    adb("logcat", "-c")
    see("Оновити до 0.3.999999")
    shot("12a-update")
    updated = lambda: "versionCode=999999" in adb("shell", "dumpsys", "package", PKG)
    tap("Налаштування")
    tap("Автоматичне оновлення")
    reveal("Зараз лише Wi-Fi")
    shot("12b-update-settings")
    adb("shell", "svc", "wifi", "disable")
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    # Умови перевіряються кожні 10 секунд (updateTickMs), тож це щонайменше три спроби.
    time.sleep(40)
    assert not updated(), "оновилося через мобільний інтернет без дозволу"
    adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
    tap("Оновлення через усі мережі")
    see("Wi-Fi та мобільний інтернет")
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    wait("нову версію встановлено", updated, 150)
    wifi()
    wait("ядро піднялося після оновлення", lambda: "API готовий" in log(), 90)
    assert phone_id in log(), "після оновлення змінився ID пристрою"
    adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
    see("Усе синхронізовано", 60)
    tap("Налаштування")
    reveal("Встановлено останню версію")
    shot("13-updated")

    adb("reboot")
    time.sleep(10)
    adb("wait-for-device")
    wait("Android завантажився", lambda: adb("shell", "getprop", "sys.boot_completed", check=False).strip() == "1", 180)
    wifi()
    wait("автозапуск після перезавантаження", lambda: "API готовий" in log(), 120)


try:
    {"sync": sync, "update": update}[PART](*start())
    print("УСПІХ")
except Exception as e:
    print("ПОМИЛКА:", e)
    # Причину видно на сторінці запуску, без пошуку в журналі.
    print(f"::error title=Тест {PART}::" + str(e).replace("\n", " "), flush=True)
    print([n.get("text") for n in nodes() if n.get("text")])
    shot("error")
    print("Мережі:", networks())
    lines = adb("logcat", "-d", "-s", "STClient:*", "AndroidRuntime:*", check=False).splitlines()
    print("\n".join(lines[-120:]))
    sys.exit(1)
finally:
    if server:
        server.terminate()
        server.wait(30)
    shutil.rmtree(HOME, ignore_errors=True)
