"""Fenster: links der Player dieses PCs, daneben die Oberfläche des Handys."""
import json
import os
import signal
import threading
import urllib.request

import gi

gi.require_version("Gtk", "3.0")
gi.require_version("WebKit2", "4.1")
from gi.repository import Gio, GLib, Gtk, WebKit2  # noqa: E402

from . import resources  # noqa: E402
from .library import Library  # noqa: E402
from .player import Player  # noqa: E402
from .server import Server  # noqa: E402
from .sync import Sync  # noqa: E402

APP_ID = "de.pocketmusic.PocketMusic"
RAW = "https://raw.githubusercontent.com/Krypt0pr0xy/PocketMusic/apk/"
DOWNLOAD = "https://github.com/Krypt0pr0xy/PocketMusic/raw/apk/"
MODES = {"system": "System", "light": "Hell", "dark": "Dunkel"}


def user_dir(which, name):
    d, home = GLib.get_user_special_dir(which), GLib.get_home_dir()
    return d if d and os.path.normpath(d) != os.path.normpath(home) else os.path.join(home, name)


class Config(dict):
    def __init__(self, path):
        super().__init__(style="Standard", mode="dark", phone="")
        self.path = path
        try:
            with open(path, encoding="utf-8") as f:
                self.update(json.load(f))
        except (OSError, ValueError):
            pass

    def put(self, **kw):
        self.update(kw)
        os.makedirs(os.path.dirname(self.path), exist_ok=True)
        with open(self.path, "w", encoding="utf-8") as f:
            json.dump(self, f, ensure_ascii=False)


class App(Gtk.Application):
    def __init__(self):
        super().__init__(application_id=APP_ID)
        self.win = None

    def do_startup(self):
        Gtk.Application.do_startup(self)
        GLib.set_prgname(APP_ID)
        self.cfg = Config(os.path.join(GLib.get_user_config_dir(), "pocketmusic", "config.json"))
        self.themes = resources.themes()
        self.system_dark = self.read_system_dark()
        self.player = Player(os.path.join(GLib.get_user_data_dir(), "pocketmusic", "state.json"))
        lib = Library(user_dir(GLib.UserDirectory.DIRECTORY_MUSIC, "Music"),
                      user_dir(GLib.UserDirectory.DIRECTORY_VIDEOS, "Videos"))
        self.sync = Sync(lib, self.player, os.path.join(GLib.get_user_config_dir(), "pocketmusic", "sync.json"))
        self.server = Server(lib, self.player, lambda p: Gio.File.new_for_path(p).trash(None), self.css, self.sync)
        self.sync.start()
        self.server.start()
        GLib.unix_signal_add(GLib.PRIORITY_DEFAULT, signal.SIGTERM, self.quit)
        GLib.unix_signal_add(GLib.PRIORITY_DEFAULT, signal.SIGINT, self.quit)

    def do_shutdown(self):
        self.sync.close()
        self.server.shutdown()
        self.player.close()
        Gtk.Application.do_shutdown(self)

    def do_activate(self):
        if not self.win:
            self.build()
        self.win.present()

    # ---- Themes

    @staticmethod
    def read_system_dark():
        src = Gio.SettingsSchemaSource.get_default()
        schema = src and src.lookup("org.gnome.desktop.interface", True)
        if schema and schema.has_key("color-scheme"):
            return Gio.Settings.new("org.gnome.desktop.interface").get_string("color-scheme") == "prefer-dark"
        return bool(Gtk.Settings.get_default().get_property("gtk-application-prefer-dark-theme"))

    def dark(self):
        return self.system_dark if self.cfg["mode"] == "system" else self.cfg["mode"] == "dark"

    def css(self):
        return self.themes.get(self.cfg["style"], self.themes["Standard"])["dark" if self.dark() else "light"]

    def set_theme(self, **kw):
        self.cfg.put(**kw)
        self.apply_theme()

    def apply_theme(self):
        Gtk.Settings.get_default().set_property("gtk-application-prefer-dark-theme", self.dark())
        c = self.css()
        self.provider.load_from_data(
            f"window {{ background: {c['--bg']}; color: {c['--text']}; }}"
            f"headerbar {{ background: {c['--header']}; border-color: {c['--line']}; box-shadow: none; }}"
            f"label {{ color: {c['--text']}; }} headerbar .title {{ color: {c['--onheader']}; }}"
            f"button {{ background: {c['--btn']}; color: {c['--onbtn']}; border: 1px solid {c['--line']};"
            f" border-radius: {c['--r']}; box-shadow: none; text-shadow: none; }}"
            f"button:hover {{ border-color: {c['--accent']}; }}"
            f"button:checked, button.accent {{ background: {c['--fill']}; }} button label {{ color: {c['--onbtn']}; }}"
            f"button:checked label, button.accent label {{ color: {c['--on']}; }}"
            f"entry {{ background: {c['--card']}; color: {c['--text']}; border-color: {c['--line']}; border-radius: {c['--r']}; }}".encode())

    # ---- Fenster

    def build(self):
        self.provider = Gtk.CssProvider()
        self.win = Gtk.ApplicationWindow(application=self, title="PocketMusic", default_width=900, default_height=780)
        Gtk.StyleContext.add_provider_for_screen(self.win.get_screen(), self.provider, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)
        self.apply_theme()
        self.stack = Gtk.Stack()

        manager = WebKit2.UserContentManager()  # Zugang nur für die eigene Oberfläche, nicht für andere Programme
        manager.add_script(WebKit2.UserScript.new(
            f"if (location.host === {json.dumps(self.server.host)}) sessionStorage.setItem('pin', {json.dumps(self.server.pin)})",
            WebKit2.UserContentInjectedFrames.TOP_FRAME,
            WebKit2.UserScriptInjectionTime.START, ["http://127.0.0.1/*"], None))
        self.stack.add_named(self.web(WebKit2.WebView(user_content_manager=manager)), "pc")
        self.stack.get_child_by_name("pc").load_uri(self.server.url)
        self.stack.add_named(self.build_phone(), "phone")

        bar = Gtk.HeaderBar(show_close_button=True, title="PocketMusic")
        pc = Gtk.RadioButton(label="Dieser PC", draw_indicator=False)
        phone = Gtk.RadioButton(label="Handy", draw_indicator=False, group=pc)
        for b, name in ((pc, "pc"), (phone, "phone")):
            b.connect("toggled", lambda b, n: b.get_active() and self.show_view(n), name)
            bar.pack_start(b)
        bar.pack_end(self.build_menu())
        self.update = Gtk.Button(no_show_all=True)
        self.update.get_style_context().add_class("accent")
        self.update.connect("clicked", lambda b: Gtk.show_uri_on_window(self.win, DOWNLOAD + self.package(), 0))
        bar.pack_end(self.update)
        self.win.set_titlebar(bar)
        self.win.add(self.stack)
        self.win.show_all()
        threading.Thread(target=self.check_update, daemon=True).start()

    def web(self, view):
        view.set_background_color(self.win.get_style_context().get_background_color(Gtk.StateFlags.NORMAL))
        view.connect("context-menu", lambda *a: True)
        return view

    def build_phone(self):
        self.phone = self.web(WebKit2.WebView())
        self.phone.connect("load-failed", self.phone_failed)
        self.address = Gtk.Entry(text=self.cfg["phone"], placeholder_text="Adresse vom Handy, z. B. 192.168.1.20", hexpand=True)
        self.address.connect("activate", self.connect_phone)
        go = Gtk.Button(label="Verbinden")
        go.get_style_context().add_class("accent")
        go.connect("clicked", self.connect_phone)
        row = Gtk.Box(spacing=8, margin=12)
        row.pack_start(self.address, True, True, 0)
        row.pack_start(go, False, False, 0)
        self.hint = Gtk.Label(label="Am Handy in PocketMusic den „WLAN-Zugriff“ einschalten und die Adresse hier eingeben.",
                              wrap=True, margin_bottom=12)
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL)
        box.pack_start(row, False, False, 0)
        box.pack_start(self.hint, False, False, 0)
        box.pack_start(self.phone, True, True, 0)
        return box

    def show_view(self, name):
        self.stack.set_visible_child_name(name)
        if name == "phone" and self.cfg["phone"] and not self.phone.get_uri():
            self.connect_phone()

    def connect_phone(self, *_):
        a = self.address.get_text().strip().rstrip("/")
        if not a:
            return
        a = a.split("://")[-1]
        self.cfg.put(phone=a)
        self.hint.set_text("Verbunden wird unverschlüsselt. Nur im eigenen Heim-WLAN verwenden.")
        self.phone.load_uri(f"http://{a}" + ("" if ":" in a else ":8080") + "/")

    def phone_failed(self, view, event, uri, error):
        self.hint.set_text("Handy nicht erreichbar. Ist der „WLAN-Zugriff“ an und das Handy im selben WLAN?")
        view.load_html(f"<body style='background:{self.css()['--bg']}'>", None)
        return True

    def build_menu(self):
        menu, group = Gtk.Menu(), None
        for style in self.themes:
            item = Gtk.RadioMenuItem(label=style, group=group, active=style == self.cfg["style"])
            group = group or item
            item.connect("toggled", lambda i, s: i.get_active() and self.set_theme(style=s), style)
            menu.append(item)
        menu.append(Gtk.SeparatorMenuItem())
        group = None
        for mode, label in MODES.items():
            item = Gtk.RadioMenuItem(label=label, group=group, active=mode == self.cfg["mode"])
            group = group or item
            item.connect("toggled", lambda i, m: i.get_active() and self.set_theme(mode=m), mode)
            menu.append(item)
        menu.append(Gtk.SeparatorMenuItem())
        menu.append(Gtk.MenuItem(label="Version " + resources.build()["version"], sensitive=False))
        menu.show_all()
        return Gtk.MenuButton(label="Design", popup=menu)

    # ---- Updates

    @staticmethod
    def package():
        return "PocketMusic.pkg.tar.zst" if os.path.exists("/usr/bin/pacman") else "PocketMusic.deb"

    def check_update(self):
        mine = resources.build()["buildId"]
        if not mine:
            return
        try:
            with urllib.request.urlopen(RAW + "version.json", timeout=15) as r:
                v = json.load(r)
        except (OSError, ValueError):
            return
        if v.get("buildId", 0) > mine:
            GLib.idle_add(self.offer_update, str(v.get("versionName", "")))

    def offer_update(self, version):
        self.update.set_label(f"Update {version} laden")
        self.update.show()


def main():
    return App().run(None)
