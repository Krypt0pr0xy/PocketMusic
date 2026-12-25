"""Wiedergabe über mpv (JSON-IPC). mpv verwaltet die Warteschlange, damit auch Medientasten sie steuern."""
import json
import os
import shutil
import socket
import subprocess
import tempfile
import threading
import time


class PlayerError(Exception):
    pass


class Player:
    def __init__(self, state_file, extra=()):
        self.state_file, self.extra = state_file, list(extra)
        self.lock = threading.RLock()
        self.proc = self.sock = self.buf = None
        self.request = 0
        self.dir = tempfile.mkdtemp(prefix="pocketmusic-")
        self.mode = None  # "audio" oder "video", solange mpv etwas geladen hat
        self.state = {"queue": [], "current": "", "pos": 0, "dur": 0, "shuffle": False, "repeat": False,
                      "volume": 80, "videos": {}}
        try:
            with open(state_file, encoding="utf-8") as f:
                self.state.update(json.load(f))
        except (OSError, ValueError):
            pass
        self.closed = threading.Event()
        threading.Thread(target=self._watch, daemon=True).start()

    # ---- mpv

    def _alive(self):
        return self.proc is not None and self.proc.poll() is None and self.sock is not None

    def _drop(self):
        if self.sock:
            self.sock.close()
        if self.proc and self.proc.poll() is None:
            self.proc.terminate()
            try:
                self.proc.wait(3)
            except subprocess.TimeoutExpired:
                self.proc.kill()
                self.proc.wait()
        self.sock = self.proc = self.mode = None

    def _start(self):
        if self._alive():
            return
        self._drop()
        if not shutil.which("mpv"):
            raise PlayerError("mpv ist nicht installiert.")
        path = os.path.join(self.dir, "mpv.sock")
        if os.path.exists(path):
            os.unlink(path)
        self.proc = subprocess.Popen(
            ["mpv", "--idle=yes", "--no-terminal", "--audio-display=no", "--force-window=no", "--title=PocketMusic – ${media-title}",
             "--resume-playback=no", f"--volume={self.state['volume']}", "--volume-max=100",
             f"--input-ipc-server={path}", *self.extra],
            stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        for _ in range(100):
            s = socket.socket(socket.AF_UNIX)
            try:
                s.connect(path)
            except OSError:
                s.close()
                if self.proc.poll() is not None:
                    break
                time.sleep(0.05)
                continue
            s.settimeout(5)
            self.sock, self.buf = s, s.makefile("rb")
            self._cmd("set_property", "loop-playlist", "inf" if self.state["repeat"] else "no")
            return
        self._drop()
        raise PlayerError("mpv lässt sich nicht starten.")

    def _cmd(self, *args, default=PlayerError):
        self.request += 1
        try:
            self.sock.sendall(json.dumps({"command": args, "request_id": self.request}).encode() + b"\n")
            while True:
                line = self.buf.readline()
                if not line:
                    raise OSError("mpv beendet")
                r = json.loads(line)
                if r.get("request_id") == self.request and "error" in r:
                    break
        except (OSError, AttributeError):  # Videofenster geschlossen oder abgestürzt
            self._drop()
            if default is PlayerError:
                raise PlayerError("Die Wiedergabe wurde beendet.") from None
            return default
        if r["error"] != "success":
            if default is PlayerError:
                raise PlayerError("mpv: " + r["error"])
            return default
        return r.get("data")

    def _get(self, name, default=None):
        v = self._cmd("get_property", name, default=default)
        return default if v is None else v

    def _loaded(self):
        """Wartet, bis die Datei offen ist und sich spulen lässt."""
        for _ in range(60):
            if self._get("time-pos") is not None:
                return True
            if not self._alive():
                return False
            time.sleep(0.05)
        return False

    def _open(self, paths, current, pos, play, mode):
        self._start()
        self._cmd("set_property", "pause", True)
        self._cmd("stop")
        listing = os.path.join(self.dir, "queue.m3u8")
        with open(listing, "w", encoding="utf-8") as f:
            f.write("#EXTM3U\n" + "\n".join(paths) + "\n")
        self._cmd("loadlist", listing, "append")
        self.mode = mode
        if mode == "audio" and self.state["shuffle"]:
            self._cmd("playlist-shuffle")
        i = self._index(current)
        if mode == "audio" and self.state["shuffle"] and i > 0:
            self._cmd("playlist-move", i, 0)
            i = 0
        self._cmd("playlist-play-index", max(0, i))
        if pos > 0 and self._loaded():
            self._cmd("seek", pos, "absolute", default=None)
        if play:
            self._cmd("set_property", "pause", False)

    def _index(self, path):
        for i, e in enumerate(self._get("playlist", [])):
            if e.get("filename") == path:
                return i
        return -1

    # ---- Zustand sichern

    def _watch(self):
        while not self.closed.wait(2):
            with self.lock:
                self._snapshot()
                self._save()

    def _snapshot(self):
        if self.mode is None:
            return
        if not self._alive():
            self._drop()
            return
        if self._get("idle-active", False):
            if self.mode == "audio" and self.state["queue"]:  # Liste zu Ende: wieder von vorn
                self.state.update(current=self.state["queue"][0], pos=0, dur=0)
            self.mode = None
            return
        path, pos, dur = self._get("path"), self._get("time-pos", 0), self._get("duration", 0)
        if not path or not dur:
            return
        if self.mode == "audio":
            self.state.update(current=path, pos=pos, dur=dur, volume=self._get("volume", self.state["volume"]))
        elif pos >= dur * 0.95:  # gesehen
            self.state["videos"].pop(path, None)
        else:
            self.state["videos"][path] = pos

    def _save(self):
        text = json.dumps(self.state, ensure_ascii=False)
        if text == getattr(self, "_saved", None):
            return
        tmp = self.state_file + ".tmp"
        try:
            os.makedirs(os.path.dirname(tmp), exist_ok=True)
            with open(tmp, "w", encoding="utf-8") as f:
                f.write(text)
            os.replace(tmp, self.state_file)
            self._saved = text
        except OSError:
            pass

    def close(self):
        self.closed.set()
        with self.lock:
            self._snapshot()
            self._save()
            self._drop()
        shutil.rmtree(self.dir, ignore_errors=True)

    # ---- Steuerung

    def status(self):
        with self.lock:
            self._snapshot()
            s = self.state
            path, pos, dur, playing, title = s["current"], s["pos"], s["dur"], False, None
            if self.mode:
                path = self._get("path", path)
                pos, dur = self._get("time-pos", 0), self._get("duration", 0)
                playing = not self._get("pause", True)
                title = self._get("media-title")
            name = os.path.splitext(os.path.basename(path or ""))[0]
            if self.mode == "video" or not title or title == os.path.basename(path or ""):
                title = name
            return {"title": title, "playing": playing, "pos": int(pos), "dur": int(dur), "vol": round(s["volume"]),
                    "volMax": 100, "shuffle": s["shuffle"], "repeat": s["repeat"]}

    def now(self):
        """Das laufende oder angehaltene Lied: {path, title, pos, playing}, sonst None"""
        s = self.status()
        with self.lock:
            path = self.state["current"]
            if self.mode == "video" or not path:
                return None
            return {"path": path, "title": s["title"], "pos": self.state["pos"], "playing": s["playing"]}

    def pause(self):
        with self.lock:
            if self.mode and self._alive():
                self._cmd("set_property", "pause", True)

    def play_audio(self, paths, current, pos=0):
        with self.lock:
            self._snapshot()
            self.state.update(queue=paths, current=current, pos=pos, dur=0)
            self._open(paths, current, pos, True, "audio")

    def play_video(self, path):
        with self.lock:
            self._snapshot()
            self._open([path], path, self.state["videos"].get(path, 0), True, "video")

    def _resume(self, play):
        """Lädt die gemerkte Warteschlange. False, wenn es keine gibt."""
        s = self.state
        queue = [p for p in s["queue"] if os.path.exists(p)]
        if not queue:
            return False
        ok = s["current"] in queue
        s.update(queue=queue, current=s["current"] if ok else queue[0], pos=s["pos"] if ok else 0)
        self._open(queue, s["current"], s["pos"], play, "audio")
        return True

    def toggle(self):
        """False, wenn nichts zum Abspielen da ist."""
        with self.lock:
            self._snapshot()
            if self.mode:
                self._cmd("cycle", "pause")
                return True
            return self._resume(True)

    def skip(self, step):
        with self.lock:
            self._snapshot()
            if self.mode == "video" or (not self.mode and not self._resume(False)):
                return
            if step < 0 and self._get("time-pos", 0) > 3:
                self._cmd("seek", 0, "absolute", default=None)
                return
            n = self._get("playlist-count", 0)
            if n:
                self._cmd("playlist-play-index", (self._get("playlist-pos", 0) + step) % n)

    def seek(self, sec):
        with self.lock:
            self._snapshot()
            if self.mode:
                self._cmd("seek", sec, "absolute", default=None)
            else:
                self.state["pos"] = min(sec, self.state["dur"])

    def volume(self, v):
        with self.lock:
            self.state["volume"] = v
            if self._alive():
                self._cmd("set_property", "volume", v)

    def shuffle(self):
        with self.lock:
            self._snapshot()
            self.state["shuffle"] = on = not self.state["shuffle"]
            if self.mode == "audio":
                self._cmd("playlist-shuffle" if on else "playlist-unshuffle")
                i = self._get("playlist-pos", 0)
                if on and i > 0:
                    self._cmd("playlist-move", i, 0)

    def repeat(self):
        with self.lock:
            self.state["repeat"] = on = not self.state["repeat"]
            if self._alive():
                self._cmd("set_property", "loop-playlist", "inf" if on else "no")

    def removed(self, path):
        """Vor dem Löschen einer Datei: Wiedergabe stoppen und aus der Warteschlange nehmen."""
        with self.lock:
            self._snapshot()
            s, q = self.state, self.state["queue"]
            if self.mode and self._get("path") == path:
                self._cmd("stop")
                self.mode = None
            elif self.mode == "audio" and (i := self._index(path)) >= 0:
                self._cmd("playlist-remove", i)
            if s["current"] == path:
                i = q.index(path) if path in q else 0
                rest = q[i + 1:] + q[:i]
                s.update(current=rest[0] if rest else "", pos=0, dur=0)
            s["queue"] = [p for p in q if p != path]
            s["videos"].pop(path, None)
