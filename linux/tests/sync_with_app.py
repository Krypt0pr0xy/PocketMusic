"""Wird von AppTest.syncWithPc gestartet: gleicht einen Ordner mit dem Server der App ab. Aufruf: Ordner PIN"""
import os
import sys
import time

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from pocketmusic.library import Library  # noqa: E402
from pocketmusic.sync import Sync, SyncError  # noqa: E402


class Player:
    song = None

    def now(self):
        return self.song

    def pause(self):
        self.song["playing"] = False
        print("PC PAUSE", flush=True)

    def play_audio(self, paths, current, pos=0):
        self.started = current, pos


tmp, pin = sys.argv[1:]
music = os.path.join(tmp, "Musik")
os.makedirs(os.path.join(music, "Ordner"))
for name, size in (("Ordner/PC Lied.mp3", 3000), ("Beide.mp3", 2000), ("nur-am-pc.opus", 10)):
    with open(os.path.join(music, name), "wb") as f:
        f.write(bytes(size))
player = Player()
s = Sync(Library(music, os.path.join(tmp, "Videos")), player, os.path.join(tmp, "cfg", "sync.json"))
try:
    s.pair("127.0.0.1", "0000000")
    sys.exit("falsche PIN angenommen")
except SyncError as e:
    assert "PIN" in str(e), e
s.pair("http://127.0.0.1:8080/", pin)
assert s.online and s.cfg["token"]
s.run(False)
assert (s.counts["down"], s.counts["up"]) == (1, 1), s.counts
s.run()
assert s.text == "2 Lieder übertragen.", s.text
assert os.path.exists(os.path.join(music, "Handy.mp3"))
s.run()
assert s.text == "Alles ist abgeglichen.", s.text
os.unlink(os.path.join(music, "Handy.mp3"))  # Gelöschtes kommt nicht zurück
s.run()
assert not os.path.exists(os.path.join(music, "Handy.mp3")), s.text
print("ABGEGLICHEN", flush=True)

path = os.path.join(music, "Ordner", "PC Lied.mp3")
player.song = {"path": path, "title": "PC Lied", "pos": 61, "playing": True}
end = time.time() + 20
while player.song["playing"] and time.time() < end:
    s.contact()
    time.sleep(0.1)
assert not player.song["playing"], "nicht übernommen"
time.sleep(0.5)
s.contact()
assert s.song["title"] == "PC Lied" and s.song["playing"], s.song
s.resume()
assert player.started[0] == path and player.started[1] >= 61, player.started
s.contact()
assert not s.song["playing"]
print("FERTIG", flush=True)
