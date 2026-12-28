"""Uses the demo in headless Chrome with simulated fingers. Needs `./dev web` running. Pictures go to the folder given."""
import base64, json, os, pathlib, socket, struct, subprocess, sys, tempfile, time, unicodedata, urllib.request

OUT = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else None
PORT = 9333


class Page:
    """Just enough of the DevTools protocol, over a hand-made websocket."""

    def __init__(self, url):
        host, path = url[5:].split("/", 1)
        self.s = socket.create_connection(host.split(":"))
        self.s.settimeout(30)
        key = base64.b64encode(os.urandom(16)).decode()
        self.s.sendall(f"GET /{path} HTTP/1.1\r\nHost: {host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n".encode())
        head = b""
        while b"\r\n\r\n" not in head:
            head += self.s.recv(1)
        self.n, self.errors = 0, []

    def take(self, n):
        out = b""
        while len(out) < n:
            out += self.s.recv(n - len(out))
        return out

    def message(self):
        out = b""
        while True:
            a, n = self.take(2)
            n &= 127
            n = struct.unpack(">H", self.take(2))[0] if n == 126 else struct.unpack(">Q", self.take(8))[0] if n == 127 else n
            out += self.take(n)
            if a & 128:
                return json.loads(out)

    def call(self, method, **params):
        self.n += 1
        d, mask = json.dumps(dict(id=self.n, method=method, params=params)).encode(), os.urandom(4)
        size = bytes([128 | len(d)]) if len(d) < 126 else bytes([254]) + struct.pack(">H", len(d))
        self.s.sendall(b"\x81" + size + mask + bytes(c ^ mask[i % 4] for i, c in enumerate(d)))
        while True:
            r = self.message()
            if r.get("id") == self.n:
                return r.get("result", r)
            if r.get("method") in ("Runtime.exceptionThrown", "Log.entryAdded"):
                self.errors.append(json.dumps(r["params"])[:500])

    def js(self, code):
        return self.call("Runtime.evaluate", expression=code, returnByValue=True).get("result", {}).get("value")


failed = 0


def check(name, got, want):
    global failed
    ok = want(got) if callable(want) else got == want
    failed += not ok
    print("ok  " if ok else "FAIL", name, "" if ok else f"-> {got!r}")


def run(p):
    centre = lambda sel: json.loads(p.js(f"(()=>{{const r=document.querySelector({json.dumps(sel)}).getBoundingClientRect();return JSON.stringify([r.x+r.width/2,r.y+r.height/2])}})()"))
    keys = lambda: json.loads(p.js("JSON.stringify(Object.fromEntries([...document.querySelectorAll('#letters .key:not(.side)')].map(k=>{const r=k.getBoundingClientRect();return [k.textContent.toLowerCase(),[r.x+r.width/2,r.y+r.height/2]]})))"))
    text = lambda: p.js("document.getElementById('text').textContent+'|'+document.getElementById('current').textContent")
    bar = lambda: p.js("[...document.querySelectorAll('#bar button')].map(b=>b.textContent).join(' ')")
    K = keys()
    ERASE, SPACE, DOT, MODE, SHIFT = "[aria-label=Borrar]", ".space", "#bottom button:nth-child(4)", "#bottom button:nth-child(1)", "[aria-label='Mayúsculas']"

    def touch(kind, at=None):
        p.call("Input.dispatchTouchEvent", type=kind, touchPoints=[dict(x=at[0], y=at[1])] if at else [])

    def press(at, hold=0.0, to=None):
        at = centre(at) if isinstance(at, str) else at
        touch("touchStart", at)
        time.sleep(hold)
        if to:
            touch("touchMove", (at[0] + to, at[1]))
        touch("touchEnd")

    def word(w):
        for c in w:
            press(K[c])

    def swipe(w):
        pts = [K[c] for c in w]
        touch("touchStart", pts[0])
        for a, b in zip(pts, pts[1:]):
            for i in range(1, 9):
                touch("touchMove", (a[0] + (b[0] - a[0]) * i / 8, a[1] + (b[1] - a[1]) * i / 8))
        touch("touchEnd")

    def clear():
        p.js("document.getElementById('mode-free').click()")

    picture = lambda n: OUT and (OUT / f"{n}.png").write_bytes(base64.b64decode(p.call("Page.captureScreenshot")["data"]))
    plain = lambda w: "".join(c if c == "ñ" else unicodedata.normalize("NFD", c)[0] for c in w)

    p.js("document.getElementById('ask-yes').click()")
    word("hols"); press(SPACE)
    check("corrects", text(), "Hola |")
    press(ERASE)
    check("erasing after a correction gives back what was typed", text(), "Hols |")
    clear(); swipe("hola"); swipe("como")
    check("swipes", text(), "Hola cómo |")
    press(ERASE)
    check("erasing after a swipe takes the word", text(), "Hola |")

    clear(); word("hola"); press(SPACE); press(ERASE)
    check("erasing the space opens the word again", text(), "|Hola")
    press(SPACE)
    check("and leaving it doesn't change it", text(), "Hola |")
    clear(); word("medellin"); press(SPACE)
    check("puts accents", text(), "Medellín |")
    word("x"); press(ERASE); press(ERASE)
    check("an accented word opens as it was", text(), "|Medellín")
    clear(); word("casa"); press(SPACE); press(ERASE); word("s"); press(SPACE)
    check("a word can go on after erasing the space", text(), "Casas |")

    clear(); press(K["e"], 0.55); press(SPACE)
    check("holding a vowel gives its accent", text(), "É |")
    clear(); word("esta"); press(ERASE); press(K["a"], 0.55); press(SPACE)
    check("an accent put by hand stays", text(), "Está |")
    clear(); press(K["q"], 0.55); word("w")
    check("holding the top row gives digits", text(), lambda t: t.startswith("1"))
    clear(); word("hola"); press(DOT, 0.55); check("holding the dot gives ?", text(), "Hola? |")
    word("hola"); press(DOT, 0.55, -40); check("sliding to the next gives another", text(), "Hola? Hola! |")

    clear(); word("vamos"); press(SPACE); press(MODE); K = keys(); word("¿"); press(MODE); K = keys(); word("ya"); press(MODE); K = keys(); word("?")
    check("symbols, with the spaces where they go", text(), "Vamos ¿ya? |")
    picture("symbols"); press(SHIFT); check("second page of symbols", p.js("document.querySelector('#letters .key').textContent"), "~")
    press(MODE); K = keys()

    clear(); press(SHIFT); press(SHIFT); time.sleep(.4); press(SHIFT); press(SHIFT)
    def symbols(*steps):
        press(MODE); k = keys()
        for c, hold in steps:
            press(k[c], hold)
        press(MODE)

    clear(); word("dijo"); press(SPACE); symbols(('"', .55)); word("hola"); check("curly quotes open without a space", text(), "Dijo “|hola")
    clear(); symbols(("1", 0)); press(K["o"], .1); clear()
    clear(); symbols(("1", 0)); at = K["a"]; touch("touchStart", at); time.sleep(.55); touch("touchMove", (at[0] + 400, at[1])); touch("touchEnd")
    check("ordinals follow the number", text(), "1ª|")
    clear(); word("o"); symbols(("'", 0)); word("brien"); check("an apostrophe joins", text().lower(), lambda t: t.startswith("o'|br"))
    clear(); word("bien"); symbols(("-", 0)); word("casa"); press(SPACE); check("a hyphen joins", text(), "Bien-casa |")

    clear(); word("ok"); press(SPACE); check("ok is a word", text().lower(), "ok |")
    clear(); press(SHIFT); press(SHIFT); time.sleep(.4); press(SHIFT); press(SHIFT); word("casa"); press(SPACE)
    check("shift twice locks capitals", text(), "CASA |")

    clear()
    for w in ["voy", "hacer", "el", "deploy", "de", "la", "app", "para", "que", "todos", "puedan", "probar", "el", "teclado", "nuevo", "en", "sus", "casas"] * 2:
        swipe(w)
    full = text(); at = centre(ERASE); lengths = []; touch("touchStart", at); began = time.time()
    while time.time() - began < 3.6:
        lengths.append((round(time.time() - began, 2), len(text()) - 1)); time.sleep(.05)
    touch("touchEnd"); after = text(); time.sleep(.4)
    size = lambda t: next((n for s, n in lengths if s >= t), lengths[-1][1])
    print("     letters left by second:", [size(t) for t in (0, .5, 1, 1.5, 2, 2.5, 3, 3.5)], "of", len(full) - 1)
    check("holding erases faster and faster", (size(.5) - size(1), size(1) - size(1.5), size(2) - size(2.5)), lambda g: g[0] < g[1] < g[2])
    check("and stops when let go", text(), after)

    clear(); press(K["o"], 0)  # leaves the finger free before the picture
    touch("touchStart", K["o"]); time.sleep(.55); picture("held"); touch("touchEnd")
    clear(); p.js("document.getElementById('forget-all').click()")
    word("casa"); press(SPACE); check("learns", p.js("localStorage.getItem('sigilo.learned')"), "^\tcasa\t1")
    for _ in range(5): press(ERASE)
    check("what is erased is unlearned", p.js("localStorage.getItem('sigilo.learned')"), "")

    p.js("document.getElementById('mode-practice').click()"); K = keys()
    target = p.js("document.getElementById('target').textContent")
    for w in target.split():
        swipe(plain(w)) if len(w) > 1 else (word(plain(w)), press(SPACE))
    traces = json.loads(p.js("localStorage.getItem('sigilo.traces')"))
    check("practice keeps the traces", len(traces), lambda n: n >= len(target.split()) - 1)
    check("and says they came from a finger", {t["by"] for t in traces}, {"touch"})
    p.js("document.getElementById('mode-free').click()")
    p.js("for (const k of ['h','o','l','a','?']) dispatchEvent(new KeyboardEvent('keydown', {key: k}))")
    check("a computer's keyboard writes too", text(), "Hola? |")
    check("no errors", p.errors, [])


with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as profile:
    chrome = subprocess.Popen(["google-chrome", "--headless=new", f"--remote-debugging-port={PORT}", f"--user-data-dir={profile}", "--no-first-run", "--disable-gpu", "about:blank"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        for _ in range(80):
            try:
                tab = next(t for t in json.load(urllib.request.urlopen(f"http://127.0.0.1:{PORT}/json")) if t["type"] == "page")
                break
            except (OSError, StopIteration):
                time.sleep(.2)
        page = Page(tab["webSocketDebuggerUrl"])
        page.call("Runtime.enable"), page.call("Log.enable")
        page.call("Emulation.setDeviceMetricsOverride", width=390, height=780, deviceScaleFactor=2, mobile=True)
        page.call("Emulation.setTouchEmulationEnabled", enabled=True)
        page.call("Page.navigate", url="http://127.0.0.1:5180/")
        began = time.time()
        while page.js("document.body?.dataset.ready") != "yes" and time.time() - began < 20:
            time.sleep(.1)
        run(page)
    finally:
        chrome.terminate(), chrome.wait()
sys.exit(failed > 0)
