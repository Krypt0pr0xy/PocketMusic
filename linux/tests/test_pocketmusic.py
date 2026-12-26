"""python3 -m unittest discover linux/tests   (Wiedergabetests brauchen mpv und ffmpeg)"""
import json
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import quote

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from pocketmusic import archive, resources  # noqa: E402
from pocketmusic.config import Config  # noqa: E402
from pocketmusic.desktop import Desktop  # noqa: E402
from pocketmusic.library import Library, clean, kind  # noqa: E402
from pocketmusic.player import Player  # noqa: E402
from pocketmusic.server import Server  # noqa: E402

SAMPLE = """{"files":[{"name":"d/B song.flac","source":"original","title":"B","track":"2/9","length":"01:05"},
{"name":"d/B song.mp3","source":"derivative","original":"d/B song.flac","size":"500"},
{"name":"d/B song_64kb.mp3","source":"derivative","original":"d/B song.flac","size":"50"},
{"name":"a.ogg","source":"original","track":"1","size":"7","length":"9.8"},
{"name":"x.mp3","source":"original","private":"true"},
{"name":"x.png","source":"original"},
{"name":"f.avi","source":"original"},
{"name":"f.mp4","source":"derivative","original":"f.avi"}]}"""


class Base(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.music, self.videos = (os.path.join(self.tmp, d) for d in ("Musik", "Videos"))
        os.mkdir(self.music)
        os.mkdir(self.videos)
        self.open()
        self.addCleanup(self.close)

    def open(self):
        self.player = Player(os.path.join(self.tmp, "cfg", "state.json"), ["--no-config", "--ao=null", "--vo=null"])
        self.css = {"--bg": "#123456"}
        self.server = Server(Library(self.music, self.videos), self.player, os.unlink, lambda: self.css)
        self.server.start()

    def close(self):
        self.server.shutdown()
        self.server.server_close()
        self.player.close()

    def call(self, method, path, body=None, **headers):
        r = urllib.request.Request(self.server.url + path, body, {"X-Pin": self.server.pin, **headers}, method=method)
        try:
            with urllib.request.urlopen(r) as a:
                code, data = a.status, a.read()
        except urllib.error.HTTPError as e:
            code, data = e.code, e.read()
        return code, json.loads(data) if data[:1] in (b"{", b"[") else data.decode()

    def control(self, cmd, value="", expect=204):
        code, body = self.call("POST", f"api/control?cmd={cmd}&value={value}")
        self.assertEqual(expect, code, body)

    def status(self):
        return self.call("GET", "api/status")[1]

    def wait(self, check, seconds=8):
        end = time.time() + seconds
        while time.time() < end:
            s = self.status()
            if check(s):
                return s
            time.sleep(0.1)
        self.fail(f"nicht eingetreten: {self.status()}")


class ApiTest(Base):
    def test_access(self):
        code, page = self.call("GET", "")
        self.assertEqual(200, code)
        self.assertIn("const PC = true;", page)
        self.assertIn('applyTheme({"--bg": "#123456"})', page)
        self.assertNotIn(self.server.pin, page)
        self.assertEqual(401, self.call("GET", "api/status", **{"X-Pin": "x"})[0])
        self.assertEqual(404, self.call("GET", "api/status", Host="evil.example")[0])

    def test_upload_and_delete(self):
        data = os.urandom(300000)
        for _ in range(2):
            self.assertEqual(201, self.call("PUT", "api/upload?name=" + quote("../../Löwe.mp3"), data)[0])
        self.assertEqual({"Löwe.mp3", "Löwe (2).mp3"}, set(os.listdir(self.music)))
        with open(os.path.join(self.music, "Löwe.mp3"), "rb") as f:
            self.assertEqual(data, f.read())
        self.assertEqual(415, self.call("PUT", "api/upload?name=a.exe", b"x")[0])
        self.assertEqual(400, self.call("PUT", "api/upload?name=..", b"x")[0])
        files = self.call("GET", "api/files")[1]
        self.assertNotIn("path", files[0])
        self.assertEqual(204, self.call("DELETE", "api/files?id=" + files[0]["id"])[0])
        self.assertEqual(404, self.call("DELETE", "api/files?id=" + files[0]["id"])[0])

    def test_aborted_upload(self):
        with socket.create_connection(("127.0.0.1", self.server.server_port)) as s:
            s.sendall(f"PUT /api/upload?name=a.mp3 HTTP/1.1\r\nHost: {self.server.host}\r\nX-Pin: {self.server.pin}\r\n"
                      "Content-Length: 999999\r\n\r\nabc".encode())
        time.sleep(0.5)
        self.assertEqual([], os.listdir(self.music))

    def test_nothing_to_play(self):
        if shutil.which("mpv"):
            self.control("toggle", expect=404)
        self.control("foo", expect=400)
        self.control("volume", "101", expect=400)

    def test_sync_plan(self):
        from pocketmusic import sync
        f = lambda n, s: {"name": n, "size": s}
        self.assertEqual("lied.mp3|5", sync.key("Lied (2).mp3", 5))
        phone, pc = [f("a.mp3", 1), f("b.mp3", 2), f("alt.mp3", 9)], [f("A.mp3", 1), f("b.mp3", 3)]
        down, up, both = sync.plan(phone, pc, {"alt.mp3|9"}, "both")  # „alt“ war schon auf beiden, am PC gelöscht
        self.assertEqual(([f("b.mp3", 2)], [f("b.mp3", 3)], {"a.mp3|1"}), (down, up, both))
        self.assertEqual([], sync.plan(phone, pc, set(), "down")[1])
        self.assertEqual([], sync.plan(phone, pc, set(), "up")[0])
        self.assertEqual(404, self.call("GET", "api/sync")[0])

    def test_srf(self):
        from pocketmusic import downloader as d
        self.assertTrue(d.SRF.match("https://www.srf.ch/audio/maloney/der-klabautermann?id=AUDI20261004_NR_0002#played"))
        self.assertFalse(d.SRF.match("https://www.srf.ch/feed/podcast/sd/x.xml"))
        c = {"urn": "u", "title": "Folge", "resourceList": [{"url": "https://x/a.m3u8"}, {"url": "https://x/a.mp3"}]}
        self.assertEqual(("https://x/a.mp3", "Folge"), d.srf_parse({"chapterUrn": "u", "chapterList": [c]}))
        with self.assertRaises(d.DownloadError):
            d.srf_parse({"chapterUrn": "u", "chapterList": [{**c, "blockReason": "STARTDATE"}]})

    def test_downloads(self):
        data = os.urandom(400000)

        class Web(BaseHTTPRequestHandler):
            def log_message(self, *a):
                pass

            def do_GET(self):
                p, body, code, ctype = self.path.split("?")[0], data, 200, "audio/mpeg"
                if p == "/moved":
                    self.send_response(302)
                    self.send_header("Location", "/Lied%20eins.mp3?x=1")
                    return self.end_headers()
                if p == "/feed":
                    body, ctype = b"<rss><enclosure url='/stream?a=1&amp;b=2'/></rss>", "application/rss+xml"
                elif p == "/page":
                    body, ctype = b"<p>nichts</p>", "text/html"
                elif p == "/missing":
                    code = 404
                self.send_response(code)
                self.send_header("Content-Type", ctype)
                if p == "/get":
                    self.send_header("Content-Disposition", "attachment; filename*=UTF-8''L%C3%B6we.mp3")
                if p != "/stream":
                    self.send_header("Content-Length", str(len(body) + (10 if p == "/short" else 0)))
                self.end_headers()
                self.wfile.write(body)

        web = ThreadingHTTPServer(("127.0.0.1", 0), Web)
        threading.Thread(target=web.serve_forever, daemon=True).start()
        self.addCleanup(web.server_close)
        self.addCleanup(web.shutdown)

        def load(path):
            url = quote(f"Schau: http://127.0.0.1:{web.server_port}{path}", safe="")
            self.assertEqual(201, self.call("POST", "api/download?url=" + url)[0])
            return self.wait(lambda s: s["downloads"][0]["state"] in ("done", "error"))["downloads"][0]

        self.assertEqual("Lied eins.mp3", load("/moved")["name"])
        self.assertEqual("Löwe.mp3", load("/get")["name"])
        self.assertEqual("stream.mp3", load("/feed")["name"])
        with open(os.path.join(self.music, "stream.mp3"), "rb") as f:
            self.assertEqual(data, f.read())
        self.assertIn("keine Musik", load("/page")["error"])
        self.assertIn("nichts", load("/missing")["error"])
        d = load("/short")
        self.assertEqual("error", d["state"])
        self.assertEqual(3, len(os.listdir(self.music)))
        self.assertEqual(400, self.call("POST", "api/download?url=" + quote("file:///etc/passwd", safe=""))[0])
        self.assertEqual(204, self.call("DELETE", f"api/download?id={d['id']}")[0])
        self.assertEqual(404, self.call("DELETE", f"api/download?id={d['id']}")[0])

    def test_archive(self):
        self.assertIsNone(archive.query(' -" ', False))
        self.assertIn('(title:"or"', archive.query('Jazz" OR x', True))
        self.assertEqual("CC BY-NC", archive.license_name("http://creativecommons.org/licenses/by-nc/3.0/"))
        files = archive.files("i d", json.loads(SAMPLE))
        self.assertEqual(["a.ogg", "d/B%20song.mp3", "f.mp4"], [f["url"].split("i%20d/")[1] for f in files])
        self.assertEqual(("B", 65, 500), (files[1]["title"], files[1]["dur"], files[1]["size"]))

    def test_names_and_themes(self):
        self.assertEqual("b.mp3", clean("C:\\x\\b?.mp3"))
        self.assertLessEqual(len(clean("ä" * 300 + ".flac").encode()), 200)
        self.assertIsNone(kind(".mp3"))
        t = resources.themes()
        self.assertEqual(["Standard", "Kontrast", "Feuilleton", "Magazin", "Terminal"], list(t))
        self.assertEqual(("#0e1116", "#ef6461"), (t["Standard"]["dark"]["--bg"], t["Standard"]["dark"]["--bad"]))


@unittest.skipUnless(shutil.which("mpv") and shutil.which("ffmpeg"), "mpv oder ffmpeg fehlt")
class PlaybackTest(Base):
    def make(self, path, sec, *args):
        subprocess.run(["ffmpeg", "-v", "error", "-f", "lavfi", "-i", f"sine=duration={sec}", *args, path], check=True)

    def setUp(self):
        super().setUp()
        for n in ("a", "b", "c"):
            self.make(os.path.join(self.music, n + ".mp3"), 30)
        self.make(os.path.join(self.videos, "film.mp4"), 40, "-f", "lavfi", "-i", "color=duration=40:size=64x64")
        self.ids = {f["name"]: f["id"] for f in self.call("GET", "api/files")[1]}

    def test_music(self):
        self.control("play", self.ids["b.mp3"])
        s = self.wait(lambda s: s["playing"] and s["dur"] == 30)
        self.assertEqual("b", s["title"])
        self.control("next")
        self.wait(lambda s: s["title"] == "c")
        self.control("next")
        self.wait(lambda s: s["title"] == "a")
        self.control("prev")
        self.wait(lambda s: s["title"] == "c")
        self.control("shuffle")
        self.assertTrue(self.status()["shuffle"])
        self.wait(lambda s: s["title"] == "c")
        self.control("shuffle")
        self.control("seek", "20")
        self.wait(lambda s: s["pos"] >= 20)
        self.control("volume", "35")
        self.control("toggle")
        self.assertFalse(self.status()["playing"])
        # Neustart: Titel und Position bleiben, spielt nicht von selbst
        self.close()
        self.open()
        s = self.status()
        self.assertEqual(("c", False, 35), (s["title"], s["playing"], s["vol"]))
        self.assertGreaterEqual(s["pos"], 20)
        self.control("toggle")
        s = self.wait(lambda s: s["playing"] and s["title"] == "c")
        self.assertGreaterEqual(s["pos"], 20)
        # Listenende ohne Wiederholen
        self.control("seek", "29")
        s = self.wait(lambda s: not s["playing"])
        self.assertEqual(("a", 0), (s["title"], s["pos"]))

    def test_delete_current_and_closed_window(self):
        self.control("play", self.ids["a.mp3"])
        self.wait(lambda s: s["playing"])
        self.assertEqual(204, self.call("DELETE", "api/files?id=" + self.ids["a.mp3"])[0])
        s = self.status()
        self.assertEqual(("b", False), (s["title"], s["playing"]))
        self.control("toggle")
        self.wait(lambda s: s["playing"] and s["title"] == "b" and s["pos"] >= 1)
        self.player.proc.kill()
        self.wait(lambda s: not s["playing"])
        self.control("toggle")
        self.wait(lambda s: s["playing"] and s["title"] == "b")

    def test_video_resumes_and_broken_file_is_skipped(self):
        self.control("play", self.ids["film.mp4"])
        self.wait(lambda s: s["playing"] and s["title"] == "film" and s["dur"] == 40)
        self.control("seek", "15")
        self.wait(lambda s: s["pos"] >= 15)
        with open(os.path.join(self.music, "b.mp3"), "wb") as f:
            f.write(b"kaputt" * 100)
        self.control("play", self.ids["b.mp3"])
        self.wait(lambda s: s["title"] == "c" and s["playing"])
        self.control("play", self.ids["film.mp4"])
        self.wait(lambda s: s["title"] == "film" and s["playing"] and s["pos"] >= 15)
        self.control("seek", "39")
        self.wait(lambda s: s["title"] != "film")
        self.assertEqual({}, self.player.state["videos"])


class DesktopTest(Base):
    """Kopfzeile der Windows-Version"""

    def setUp(self):
        super().setUp()
        self.windows, self.links = [], []
        self.cfg = os.path.join(self.tmp, "cfg", "config.json")
        self.desktop = Desktop(Config(self.cfg), self.windows.append, self.links.append, lambda: True, "x.exe")

    def test_only_with_desktop(self):
        self.assertEqual(404, self.call("GET", "api/desktop")[0])
        self.assertEqual(404, self.call("POST", "api/window")[0])
        self.assertIn("/*DESKTOP*/null", self.call("GET", "")[1])

    def test_ticket_works_once(self):
        self.server.desktop = self.desktop
        path = self.server.start_url()[len(self.server.url):]
        self.assertNotIn(self.server.pin, path)
        self.assertNotIn(self.server.pin, self.call("GET", "")[1])
        self.assertNotIn(self.server.pin, self.call("GET", "?start=falsch")[1])
        page = self.call("GET", path)[1]
        self.assertIn(self.server.pin, page)
        self.assertNotIn("/*ICON*/", page)
        self.assertEqual("_con.mp3", clean("con.mp3"))
        self.assertEqual("Conny.mp3", clean("Conny.mp3"))
        self.assertNotIn(self.server.pin, self.call("GET", path)[1])
        self.assertEqual(204, self.call("POST", "api/window")[0])
        self.assertIn("?start=", self.windows[0])

    def test_settings(self):
        self.server.desktop = self.desktop

        def do(cmd, value=""):
            return self.call("POST", f"api/desktop?cmd={cmd}&value={quote(value)}")

        self.assertEqual("Terminal", do("style", "Terminal")[1]["style"])
        self.assertEqual("light", do("mode", "light")[1]["mode"])
        self.assertEqual(resources.themes()["Terminal"]["light"], self.desktop.css())
        do("mode", "system")
        self.assertEqual(resources.themes()["Terminal"]["dark"], self.desktop.css())
        for bad in ("", "a b", "192.168.1.20:x", "x&y"):
            self.assertEqual(400, do("phone", bad)[0], bad)
        self.assertEqual(400, do("style", "Nix")[0])
        do("phone", "http://192.168.1.20/x")
        do("phone", "192.168.1.20:9000")
        self.assertEqual(["http://192.168.1.20:8080/", "http://192.168.1.20:9000/"], self.windows)
        do("update")
        self.assertTrue(self.links[0].endswith("/x.exe"))
        self.assertEqual(("Terminal", "system", "192.168.1.20:9000"), tuple(Config(self.cfg)[k] for k in ("style", "mode", "phone")))


if __name__ == "__main__":
    unittest.main()
