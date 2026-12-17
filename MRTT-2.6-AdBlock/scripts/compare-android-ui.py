"""Exercise the released v1.0 APK and the candidate on the same Android display."""

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

from PIL import Image, ImageChops


def adb(*args):
    return subprocess.check_output(("adb", *args), timeout=70)


baseline, candidate, directory = sys.argv[1:]
output = Path(directory)
output.mkdir(parents=True, exist_ok=True)


def nodes():
    for _ in range(4):
        adb("shell", "rm", "-f", "/sdcard/mrtt-ui.xml")
        result = adb("shell", "uiautomator", "dump", "/sdcard/mrtt-ui.xml")
        if b"dumped to" in result:
            try:
                return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/mrtt-ui.xml")).iter("node"))
            except ET.ParseError:
                pass
        time.sleep(0.5)
    return []


def find(*labels):
    for _ in range(6):
        for node in nodes():
            if any(" ".join(node.get(attribute, "").split()) in labels for attribute in ("text", "content-desc")):
                return node
        time.sleep(0.35)
    raise AssertionError(f"missing UI element: {labels}")


def tap_node(node):
    x1, y1, x2, y2 = bounds(node)
    assert x2 > x1 and y2 > y1, node.attrib
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def bounds(node):
    return tuple(map(int, re.findall(r"\d+", node.get("bounds", ""))))


def tap(*labels):
    tap_node(find(*labels))


def workers_node():
    adb("shell", "input", "swipe", "80", "1400", "80", "800", "300")
    for _ in range(3):
        slider = next((node for node in nodes() if node.get("class") == "android.widget.SeekBar"), None)
        if slider is not None:
            return slider
        adb("shell", "input", "swipe", "80", "1400", "80", "800", "300")
    raise AssertionError("Workers slider is missing")


def set_worker_endpoint(maximum):
    left, top, right, bottom = bounds(workers_node())
    inset = (right - left) // 25
    x = right - inset if maximum else left + inset
    adb("shell", "input", "tap", str(x), str((top + bottom) // 2))


def select_transport(label):
    adb("shell", "input", "swipe", "80", "450", "80", "1500", "300")
    tap(label)


def capture_max_login(version):
    tap("Привязать MAX")
    find("Войдите в MAX по QR-коду", "Войти по номеру телефона", "Войти по QR-коду", "С каким номером телефона хотите войти?",
         "Sign in with QR Code", "Which phone number do you want to sign in with?", "Sign in with phone number")
    capture(version, "max-login")
    tap("Закрыть")


def capture(version, name):
    nodes()
    (output / f"{version}-{name}.xml").write_bytes(adb("exec-out", "cat", "/sdcard/mrtt-ui.xml"))
    (output / f"{version}-{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))


def launch(apk, package):
    adb("install", "-g", apk)
    adb("shell", "cmd", "deviceidle", "whitelist", f"+{package}")
    adb("shell", "monkey", "-p", package, "-c", "android.intent.category.LAUNCHER", "1")
    for _ in range(4):
        page = nodes()
        if any(node.get("text") == "Профили" for node in page):
            return
        close = next((node for node in page if node.get("text") in ("Нет", "Не сейчас", "Отмена", "Понятно", "Закрыть", "Deny", "Close app", "Not now")), None)
        if close is not None:
            tap_node(close)
        else:
            time.sleep(1)


def exercise(version, apk, package):
    launch(apk, package)
    capture(version, "home")
    tap("Настройки", "Быстрые настройки")
    capture(version, "settings")
    adb("shell", "input", "keyevent", "4")
    for tab, screen in (("Логи", "logs"), ("Маршрут", "routing")):
        tap(tab)
        capture(version, screen)
    tap("Профили")
    find("Добавить конфиг или подписку")
    capture(version, "profiles")
    tap("Добавить конфиг или подписку")
    find("Добавить профиль")
    capture(version, "profile-import")
    adb("shell", "input", "keyevent", "4")
    tap("Серверы")
    find("Серверов пока нет")
    capture(version, "servers")
    tap("Добавить сервер")
    find("Новый сервер")
    capture(version, "server-form")
    if version == "dev":
        find("DNS 1")
        find("DNS 2")
        find("Отмена")
        find("Сохранить")
    adb("shell", "input", "keyevent", "4")
    tap("Транспорт")
    capture(version, "transport")
    if version == "dev":
        tap("MAX")
        find("Привязать MAX")
        tap("VK")
        find("Привязать VK")
        tap("Серверная привязка")
        assert not any("Сначала выберите профиль" in node.get("text", "") for node in nodes())
        find("Привязать VK")
        capture(version, "binding-no-profile")
        select_transport("MAX")
        set_worker_endpoint(maximum=True)
        find("100")
        select_transport("VK")
        set_worker_endpoint(maximum=True)
        find("90")
        set_worker_endpoint(maximum=False)
        find("1")
        select_transport("MAX")
        workers_node()
        find("100")
        select_transport("VK")
        workers_node()
        find("1")
        select_transport("MAX")

    tabs = [find(tab) for tab in ("Профили", "Серверы", "Транспорт", "Логи")]
    adb("shell", "dumpsys", "gfxinfo", package, "reset")
    for _ in range(5):
        for tab in tabs:
            tap_node(tab)
    frames = adb("shell", "dumpsys", "gfxinfo", package)
    (output / f"{version}-frames.txt").write_bytes(frames)
    assert re.search(rb"Total frames rendered:\s*[1-9]", frames), f"{version}: no frame data"
    tap("Транспорт")
    slider = next((node for node in nodes() if node.get("class") == "android.widget.SeekBar"), None)
    if slider is not None:
        left, top, right, bottom = bounds(slider)
        y = str((top + bottom) // 2)
        start, end = str(left + (right-left)//5), str(right - (right-left)//5)
        adb("shell", "dumpsys", "gfxinfo", package, "reset")
        for _ in range(3):
            adb("shell", "input", "swipe", start, y, end, y, "400")
            adb("shell", "input", "swipe", end, y, start, y, "400")
        (output / f"{version}-slider-frames.txt").write_bytes(adb("shell", "dumpsys", "gfxinfo", package))
    select_transport("MAX")
    if version == "v1.0":
        tap("Всё равно продолжить")
    capture_max_login(version)
    adb("shell", "am", "force-stop", package)


adb("shell", "wm", "size", "1080x2160")
adb("shell", "wm", "density", "420")
adb("shell", "cmd", "uimode", "night", "yes")
adb("shell", "settings", "put", "system", "font_scale", "1.0")
adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
adb("shell", "am", "force-stop", "com.google.android.apps.messaging")

errors = []
for version, apk, package in (("v1.0", baseline, "app.mrtt"), ("dev", candidate, "app.mrtt.preview")):
    try:
        exercise(version, apk, package)
    except Exception as error:
        errors.append(f"{version}: {error}")
        try:
            capture(version, "failure")
        except Exception:
            pass

report = []
for version in ("v1.0", "dev"):
    for metric in ("frames", "slider-frames"):
        frame_file = output / f"{version}-{metric}.txt"
        if frame_file.exists():
            metrics = re.findall(r"^(?:Total frames rendered|Janky frames|95th percentile):.*$", frame_file.read_text(), re.M)
            report.append(f"{version} {metric}: {'; '.join(metrics)}")
for screen in ("home", "settings", "logs", "routing", "profiles", "profile-import", "servers", "server-form", "transport", "max-login"):
    before = output / f"v1.0-{screen}.png"
    after = output / f"dev-{screen}.png"
    if before.exists() and after.exists():
        diff = ImageChops.difference(Image.open(before).convert("RGB"), Image.open(after).convert("RGB"))
        diff.save(output / f"diff-{screen}.png")
        changed = sum(pixel != (0, 0, 0) for pixel in diff.getdata())
        report.append(f"{screen}: {changed / (diff.width * diff.height):.2%} different pixels (including new controls and version labels)")

(output / "summary.txt").write_text("\n".join(report + errors) + "\n", encoding="utf-8")
print("\n".join(report + errors))
sys.exit(bool(errors))
