"""Exercise the installed APK on the disposable CI emulator and capture its screen."""
from pathlib import Path
import re
import os
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "com.nexus.music"
V5 = os.environ.get("AUVYX_FUNCTIONAL_V5") == "1"
OUT = Path("glass-screens")
OUT.mkdir(exist_ok=True)


def adb(*args, binary=False, timeout=30):
    return subprocess.check_output(["adb", *args], text=not binary, timeout=timeout)


def tree():
    adb("shell", "rm", "-f", "/sdcard/window.xml", timeout=10)
    adb("shell", "uiautomator", "dump", "/sdcard/window.xml", timeout=18)
    return ET.fromstring(adb("exec-out", "cat", "/sdcard/window.xml", binary=True, timeout=10))


def find(label, timeout=75):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        try:
            nodes = list(tree().iter("node"))
            # Some freshly booted Pixel images show a launcher ANR over our activity.
            # Only dismiss a dialog naming the launcher. AUVYX errors must fail the test.
            if any("Pixel Launcher isn't responding" in (n.get("text") or "") for n in nodes):
                close = next(n for n in nodes if n.get("text") == "Close app")
                touch_node(close)
                continue
            for node in nodes:
                if label.strip() in ((node.get("text") or "").strip(), (node.get("content-desc") or "").strip()):
                    return node
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired, ET.ParseError) as exc:
            print(f"UI query retry for {label!r}: {exc}", flush=True)
        time.sleep(.4)
    raise RuntimeError(f"Could not find {label!r} on screen")


def touch_node(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def tap(label):
    print("Tap", label, flush=True)
    touch_node(find(label))


def long_tap(label):
    node = find(label)
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
    x, y = str((x1 + x2) // 2), str((y1 + y2) // 2)
    adb("shell", "input", "swipe", x, y, x, y, "750")


def screenshot(name):
    time.sleep(.5)
    data = adb("exec-out", "screencap", "-p", binary=True)
    assert data.startswith(b"\x89PNG\r\n\x1a\n")
    (OUT / f"{name}.png").write_bytes(data)


def main():
    # The fixture is imported with Android's document picker, exercising the same
    # permissions and Media3 path as a user picking a local song.
    for attempt in range(8):
        try:
            adb("shell", "mkdir", "-p", "/sdcard/Download")
            adb("push", ".github/fixtures/Glass-audio.mp3", "/sdcard/Download/Glass-audio.mp3")
            break
        except subprocess.CalledProcessError:
            if attempt == 7:
                raise
            time.sleep(2)
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
        "-d", "file:///sdcard/Download/Glass-audio.mp3")
    adb("shell", "pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS")
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
    tap("Пропустить")
    find("welcome back")
    screenshot("01-home")
    tap("Поиск")
    find("Последние запросы")
    screenshot("02-search")
    tap("Настройки")
    find("auvyx Classic")
    screenshot("03-appearance")
    if V5:
        tap("Music Identity")
        find("Твоя музыка в цифрах")
        screenshot("03a-music-identity")
        adb("shell", "input", "keyevent", "4")
    tap("Material 3 Expressive")
    tap("Главная")
    find("auvyx  /  MUSIC")
    screenshot("04-material")
    tap("Настройки")
    tap("auvyx Classic")
    tap("Медиатека")
    find("Понравившиеся песни")
    screenshot("05-library")
    tap("Добавить в медиатеку")
    find("Выбрать файлы")
    screenshot("05a-library-import")
    tap("Выбрать файлы")
    try:
        tap("Glass-audio.mp3")
    except RuntimeError:
        tap("Show roots")
        tap("Downloads")
        tap("Glass-audio.mp3")
    tap("Все треки")
    tap("Glass-audio")
    tap("Пауза")
    tap("Обложка")
    find("сейчас играет")
    screenshot("06-player")
    # Check audio tools before the long navigation sequence. Capture a real
    # EQ screenshot and verify closing and reopening do not break transport.
    tap("Эквалайзер и Speed Lab")
    find("Эквалайзер")
    screenshot("06-equalizer")
    adb("shell", "input", "keyevent", "4")
    find("сейчас играет")
    if V5:
        before = find("Играть").get("bounds")
        long_tap("Повтор")
        find("Smart Repeat")
        screenshot("06a-repeat-menu")
        tap("Smart Repeat")
        find("Всего воспроизведений")
        screenshot("06b-repeat-count")
        adb("shell", "input", "keyevent", "4")
        assert find("Играть").get("bounds") == before, "Transport controls moved after repeat popup"
        long_tap("Перемешать")
        find("Adaptive Shuffle")
        screenshot("06c-shuffle-menu")
        adb("shell", "input", "keyevent", "4")
    tap("Очередь")
    find("Убрать из очереди")
    screenshot("07-queue")
    if V5:
        tap("Начать временную очередь")
        find("Временная очередь активна")
        screenshot("07a-temporary-queue")
        tap("Вернуться к прежней очереди")
        find("Убрать из очереди")
        screenshot("07b-restored-queue")
    tap("Закрыть очередь")
    tap("Studio Test")
    find("Подписаться")
    tap("Подписаться")
    find("Отписаться")
    screenshot("08-artist")
    adb("shell", "input", "keyevent", "4")
    tap(" · Glass Sessions")
    find("Воспроизвести альбом")
    screenshot("09-album")
    adb("shell", "input", "keyevent", "4")
    tap("Эквалайзер и Speed Lab")
    find("Эквалайзер")
    screenshot("10-equalizer")
    (OUT / "gfxinfo.txt").write_text(adb("shell", "dumpsys", "gfxinfo", PACKAGE))
    (OUT / "meminfo.txt").write_text(adb("shell", "dumpsys", "meminfo", PACKAGE))


if __name__ == "__main__":
    try:
        main()
    except Exception:
        # A failed screenshot must not replace the original test exception.
        for capture in (
            lambda: screenshot("error"),
            lambda: (OUT / "error-ui.xml").write_bytes(ET.tostring(tree(), encoding="utf-8")),
            lambda: (OUT / "logcat.txt").write_text(adb("logcat", "-d", "-t", "800", timeout=15)),
        ):
            try:
                capture()
            except Exception as diagnostic_error:
                print(f"Diagnostic capture failed: {diagnostic_error}", flush=True)
        raise
