"""Start unter Windows: Die Oberfläche läuft in einem eigenen Fenster von Edge (oder Chrome), sonst im Browser."""
import ctypes
import json
import os
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
import uuid
import webbrowser

from .config import Config
from .desktop import Desktop
from .library import Library
from .player import Player
from .server import Server
from .sync import Sync

MUSIC, VIDEOS = "4bd8d571-6d19-48d3-be97-422220080e43", "18989b1d-99b5-455b-841c-ab7c74e4ddfc"
IDLE = 150  # Sekunden ohne Anfrage: Fenster ist zu. Verdeckte Fenster fragen nur einmal je Minute.
ERROR_ALREADY_EXISTS = 183


def known_folder(ident, name):
    """Ordner des Benutzers, auch wenn er verschoben wurde (z. B. nach OneDrive)"""
    guid = (ctypes.c_ubyte * 16).from_buffer_copy(uuid.UUID(ident).bytes_le)
    path = ctypes.c_wchar_p()
    try:
        if ctypes.windll.shell32.SHGetKnownFolderPath(ctypes.byref(guid), 0, None, ctypes.byref(path)) == 0 and path.value:
            return path.value
    finally:
        ctypes.windll.ole32.CoTaskMemFree(path)
    return os.path.join(os.path.expanduser("~"), name)


class FileOp(ctypes.Structure):
    _fields_ = [("hwnd", ctypes.c_void_p), ("func", ctypes.c_uint), ("source", ctypes.c_wchar_p), ("target", ctypes.c_wchar_p),
                ("flags", ctypes.c_ushort), ("aborted", ctypes.c_int), ("names", ctypes.c_void_p), ("title", ctypes.c_wchar_p)]


def trash(path):
    """In den Papierkorb. Rückfragen und Fehlerfenster von Windows sind aus, nur die vor endgültigem Löschen nicht."""
    delete, undo, no_confirm, silent, no_error, warn = 3, 0x40, 0x10, 0x4, 0x400, 0x4000
    names = ctypes.create_unicode_buffer(os.path.abspath(path) + "\0")  # Liste endet mit zwei Nullen
    op = FileOp(None, delete, ctypes.cast(names, ctypes.c_wchar_p), None, undo | no_confirm | silent | no_error | warn, 0, None, None)
    for _ in range(10):  # mpv gibt die Datei nach dem Stopp erst kurz darauf frei
        code = ctypes.windll.shell32.SHFileOperationW(ctypes.byref(op))
        if op.aborted or not os.path.exists(path):
            break
        time.sleep(0.2)
    if os.path.exists(path):
        raise OSError(f"Windows meldet Fehler {code}. Ist die Datei noch geöffnet?")


def system_dark():
    import winreg
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, r"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize") as k:
            return winreg.QueryValueEx(k, "AppsUseLightTheme")[0] == 0
    except OSError:
        return False


def browser():
    """Edge ist bei Windows dabei; sonst Chrome. None, wenn beide fehlen."""
    import winreg
    for exe in ("msedge.exe", "chrome.exe"):
        for root in (winreg.HKEY_CURRENT_USER, winreg.HKEY_LOCAL_MACHINE):
            try:
                path = winreg.QueryValue(root, r"Software\Microsoft\Windows\CurrentVersion\App Paths" + "\\" + exe).strip('"')
            except OSError:
                continue
            if os.path.isfile(path):
                return path
    for base in ("ProgramFiles(x86)", "ProgramFiles"):
        path = os.path.join(os.environ.get(base, ""), "Microsoft", "Edge", "Application", "msedge.exe")
        if os.path.isfile(path):
            return path
    return None


class Window:
    """Fenster in einem eigenen Profil: unabhängig vom normalen Browser und beendet, sobald das letzte zu ist."""

    def __init__(self, profile, exe):
        self.profile, self.exe, self.proc = profile, exe, None
        self.opened, self.real = 0, False

    def args(self, url):
        return [self.exe, f"--app={url}", f"--user-data-dir={self.profile}", "--window-size=900,820", "--no-first-run",
                "--no-default-browser-check", "--disable-background-mode", "--disable-extensions", "--disable-sync"]

    def open(self, url):
        if self.exe:
            try:
                p = subprocess.Popen(self.args(url), stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                if self.proc is None or self.proc.poll() is not None:
                    self.proc, self.opened, self.real = p, time.monotonic(), False
                return
            except OSError:
                self.exe = None
        webbrowser.open(url)

    def wait(self, idle):
        """Bis alle Fenster zu sind. idle() = Sekunden seit der letzten Anfrage der Oberfläche"""
        while True:
            time.sleep(0.5)
            if self.proc is not None and self.proc.poll() is None:
                self.real = time.monotonic() - self.opened > 5
                continue
            # Endet der Prozess sofort, hat er an ein offenes Fenster übergeben: dann zählen die Anfragen
            if idle() > (3 if self.real else IDLE):
                return


def message(text):
    ctypes.windll.user32.MessageBoxW(None, text, "PocketMusic", 0x40)


def running(path):
    """Läuft die App schon, öffnet sie selbst ein weiteres Fenster."""
    for _ in range(20):
        try:
            with open(path, encoding="utf-8") as f:
                o = json.load(f)
            r = urllib.request.Request(o["url"] + "api/window", b"", {"X-Pin": o["pin"]}, method="POST")
            with urllib.request.urlopen(r, timeout=3):
                return True
        except (OSError, ValueError, KeyError):
            time.sleep(0.25)
    return False


def main():
    roaming = os.path.join(os.environ["APPDATA"], "PocketMusic")
    local = os.path.join(os.environ["LOCALAPPDATA"], "PocketMusic")
    os.makedirs(roaming, exist_ok=True)
    os.makedirs(local, exist_ok=True)
    instance = os.path.join(local, "instance.json")
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel.CreateMutexW.restype = ctypes.c_void_p
    mutex = kernel.CreateMutexW(None, False, "Local\\de.pocketmusic.PocketMusic")
    if mutex and ctypes.get_last_error() == ERROR_ALREADY_EXISTS:
        if not running(instance):
            message("PocketMusic läuft schon, antwortet aber nicht. Bitte kurz warten und noch einmal starten.")
        return 0
    if sys.stderr is None:  # ohne Konsole: Fehler in eine Datei, bei jedem Start neu
        sys.stdout = sys.stderr = open(os.path.join(local, "log.txt"), "w", encoding="utf-8", buffering=1)

    cfg = Config(os.path.join(roaming, "config.json"))
    player = Player(os.path.join(roaming, "state.json"))
    lib = Library(known_folder(MUSIC, "Music"), known_folder(VIDEOS, "Videos"))
    sync = Sync(lib, player, os.path.join(roaming, "sync.json"))
    window = Window(os.path.join(local, "window"), browser())
    desktop = Desktop(cfg, window.open, webbrowser.open, system_dark, "PocketMusic-Setup.exe")
    server = Server(lib, player, trash, desktop.css, sync, desktop)
    try:
        sync.start()
        server.start()
        with open(instance, "w", encoding="utf-8") as f:
            json.dump({"url": server.url, "pin": server.pin}, f)
        threading.Thread(target=desktop.check_update, daemon=True).start()
        window.open(server.start_url())
        window.wait(lambda: time.monotonic() - server.used)
    finally:
        sync.close()
        server.shutdown()
        player.close()
        try:
            os.unlink(instance)
        except OSError:
            pass
    return 0


if __name__ == "__main__":
    sys.exit(main())
