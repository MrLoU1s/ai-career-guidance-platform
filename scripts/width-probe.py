"""Does a screen fit a narrow window? Opens a plain 375 px window in headless Chrome and measures the page.

    PROBE_TOKEN=<student token> python -I scripts/width-probe.py --base http://localhost:<HTTP_PORT> \\
        --path cv-review --expect "CV review" [--width 375] [--wait 30] \\
        [--upload FILE [--career "Software Engineer"] --then-expect "Review of" --then-wait 400] \\
        [--script JS] [--screenshot OUT.png]
    python -I scripts/width-probe.py --base http://localhost:<HTTP_PORT> --path sign-in --expect "Sign in" --signed-out

Why it is written this way (gotchas T34 and T35, found 2026-10-10):
- The window is a plain narrow one (device metrics with mobile=False), never mobile emulation applied to a blank tab,
  which Chrome lays out at 980 px and so reads "no overflow" for a screen that was never narrow. The probe prints the
  width it actually obtained and exits non-zero (3) if it is not the width asked for.
- It refuses a reading (exit 2) when the text it was told to expect never appears, because a probe that keeps measuring
  after the screen failed to load will measure an error page (Vite's, once) and call it fixed.
- `--path` is given WITHOUT a leading slash: Git Bash rewrites an argument that starts with / into a Windows path.
  The path actually received is printed.
- A probe is only proved by a positive control: run it with `--script` that widens the page (for example
  `--script "document.querySelector('main').style.minWidth='700px'"`) and it must read wide again (exit 1).

The token is read from the PROBE_TOKEN environment variable, never from the command line or a file, and is put in
sessionStorage as the app itself stores it. Standard library only: a small WebSocket client speaks the DevTools protocol.

Exit codes: 0 fits; 1 overflows; 2 the expected text never appeared (no reading); 3 the window was not the width asked
for (no reading); 4 Chrome could not be driven.
"""
import argparse, base64, hashlib, json, os, pathlib, shutil, socket, struct, subprocess, sys, tempfile, time, urllib.request

CHROME_CANDIDATES = [
    os.environ.get("CHROME", ""),
    r"C:\Program Files\Google\Chrome\Application\chrome.exe",
    r"C:\Program Files (x86)\Google\Chrome\Application\chrome.exe",
    shutil.which("google-chrome") or "",
    shutil.which("chromium") or "",
    shutil.which("chrome") or "",
]
SESSION_KEY = "careerguidance.session"


class WebSocket:
    """Just enough of RFC 6455 for the DevTools protocol: text frames out (masked), text frames in."""

    def __init__(self, url):
        host_port, path = url[len("ws://"):].split("/", 1)
        host, port = host_port.split(":")
        self.sock = socket.create_connection((host, int(port)), timeout=30)
        key = base64.b64encode(os.urandom(16)).decode()
        self.sock.sendall(
            (f"GET /{path} HTTP/1.1\r\nHost: {host_port}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
             f"Sec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n").encode())
        reply = b""
        while b"\r\n\r\n" not in reply:
            chunk = self.sock.recv(4096)
            if not chunk:
                raise ConnectionError("closed during the handshake")
            reply += chunk
        head, self.buffer = reply.split(b"\r\n\r\n", 1)
        accept = base64.b64encode(hashlib.sha1((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest()).decode()
        if b" 101 " not in head.split(b"\r\n")[0] or accept.encode() not in head:
            raise ConnectionError("the WebSocket handshake was refused")

    def _read(self, count):
        while len(self.buffer) < count:
            chunk = self.sock.recv(1 << 20)
            if not chunk:
                raise ConnectionError("closed")
            self.buffer += chunk
        data, self.buffer = self.buffer[:count], self.buffer[count:]
        return data

    def send(self, text):
        payload = text.encode()
        header = bytearray([0x81])
        if len(payload) < 126:
            header.append(0x80 | len(payload))
        elif len(payload) < 1 << 16:
            header += bytes([0x80 | 126]) + struct.pack(">H", len(payload))
        else:
            header += bytes([0x80 | 127]) + struct.pack(">Q", len(payload))
        mask = os.urandom(4)
        self.sock.sendall(bytes(header) + mask + bytes(b ^ mask[i % 4] for i, b in enumerate(payload)))

    def receive(self):
        message = b""
        while True:
            first, second = self._read(2)
            length = second & 0x7F
            if length == 126:
                length = struct.unpack(">H", self._read(2))[0]
            elif length == 127:
                length = struct.unpack(">Q", self._read(8))[0]
            data = self._read(length)
            opcode = first & 0x0F
            if opcode == 0x8:
                raise ConnectionError("closed by Chrome")
            if opcode in (0x9, 0xA):
                continue
            message += data
            if first & 0x80:
                return message.decode()


class Page:
    def __init__(self, ws):
        self.ws, self.n = ws, 0

    def call(self, method, **params):
        self.n += 1
        self.ws.send(json.dumps({"id": self.n, "method": method, "params": params}))
        while True:
            message = json.loads(self.ws.receive())
            if message.get("id") == self.n:
                if "error" in message:
                    raise RuntimeError(f"{method}: {message['error']}")
                return message.get("result", {})

    def evaluate(self, expression):
        result = self.call("Runtime.evaluate", expression=expression, awaitPromise=True, returnByValue=True)
        if "exceptionDetails" in result:
            raise RuntimeError(result["exceptionDetails"])
        return result["result"].get("value")

    def wait_for_text(self, text, seconds):
        deadline = time.time() + seconds
        while time.time() < deadline:
            try:
                if self.evaluate(f"document.body && document.body.innerText.includes({json.dumps(text)})"):
                    return True
            except RuntimeError:
                pass
            time.sleep(0.5)
        return False


MEASURE = r"""
(() => {
  const root = document.documentElement;
  const clientWidth = root.clientWidth;
  const wide = [];
  for (const element of document.querySelectorAll('body *')) {
    const box = element.getBoundingClientRect();
    if (box.width > 0 && box.right > clientWidth + 0.5) {
      wide.push({tag: element.tagName.toLowerCase(), cls: String(element.className).slice(0, 60),
                 right: Math.round(box.right), text: (element.innerText || '').trim().slice(0, 40)});
    }
  }
  return {innerWidth: window.innerWidth, clientWidth, rootScrollWidth: root.scrollWidth,
          bodyScrollWidth: document.body.scrollWidth, overflowPx: Math.max(root.scrollWidth, document.body.scrollWidth) - clientWidth,
          wide: wide.slice(0, 8), title: document.title, head: document.body.innerText.slice(0, 160)};
})()
"""


def find_chrome():
    for candidate in CHROME_CANDIDATES:
        if candidate and pathlib.Path(candidate).exists():
            return candidate
    sys.exit("Chrome was not found; set CHROME to its path")


def free_port():
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        return probe.getsockname()[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--base", required=True, help="the site, for example http://localhost:80")
    parser.add_argument("--path", required=True, help="the screen's path WITHOUT a leading slash, for example cv-review")
    parser.add_argument("--expect", required=True, help="text the screen shows when it has loaded")
    parser.add_argument("--width", type=int, default=375)
    parser.add_argument("--height", type=int, default=900)
    parser.add_argument("--wait", type=float, default=30, help="seconds to wait for --expect")
    parser.add_argument("--upload", help="a file to choose in the page's file input, then press its submit button")
    parser.add_argument("--career", help="the title of the option to choose in the page's select before submitting")
    parser.add_argument("--submit-label", default="Review this CV")
    parser.add_argument("--then-expect", help="text that appears after the upload")
    parser.add_argument("--then-wait", type=float, default=400)
    parser.add_argument("--script", help="JavaScript to run before measuring (the positive control)")
    parser.add_argument("--screenshot", help="write a PNG of the page here")
    parser.add_argument("--signed-out", action="store_true", help="a signed-out screen (sign-in, create account): no token, no session")
    args = parser.parse_args()

    path = args.path
    print(f"path received: {path!r}")
    if path.startswith(("/", "C:", "c:")) or "Program Files" in path:
        print("REFUSED: the path starts with / or looks like a Windows path: Git Bash rewrote it (gotcha T35). "
              "Give it without the leading slash.")
        return 2
    token = os.environ.get("PROBE_TOKEN", "")
    if not token and not args.signed_out:
        print("REFUSED: set PROBE_TOKEN to a signed-in student's token (never on the command line)")
        return 2

    port = free_port()
    profile = tempfile.mkdtemp(prefix="width-probe-")
    chrome = subprocess.Popen(
        [find_chrome(), "--headless=new", "--disable-gpu", "--hide-scrollbars", f"--remote-debugging-port={port}",
         "--remote-allow-origins=*", f"--user-data-dir={profile}", "--no-first-run", "--no-default-browser-check",
         "about:blank"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        ws_url = None
        for _ in range(60):
            try:
                targets = json.load(urllib.request.urlopen(f"http://127.0.0.1:{port}/json/list", timeout=2))
                pages = [t for t in targets if t.get("type") == "page"]
                if pages:
                    ws_url = pages[0]["webSocketDebuggerUrl"]
                    break
            except Exception:
                pass
            time.sleep(0.3)
        if ws_url is None:
            print("Chrome did not expose a page target")
            return 4
        page = Page(WebSocket(ws_url))
        page.call("Page.enable")
        page.call("Runtime.enable")
        page.call("DOM.enable")
        # A plain window of the width asked for: not mobile emulation (T34).
        page.call("Emulation.setDeviceMetricsOverride", width=args.width, height=args.height, deviceScaleFactor=1, mobile=False)

        base = args.base.rstrip("/")
        page.call("Page.navigate", url=f"{base}/sign-in")
        time.sleep(1.5)
        if args.signed_out:
            page.call("Page.navigate", url=f"{base}/{path}")
        expires = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(time.time() + 3600))
        session = json.dumps({"accessToken": token, "expiresAt": expires, "role": os.environ.get("PROBE_ROLE", "STUDENT")})
        if not args.signed_out:
            page.evaluate(f"sessionStorage.setItem({json.dumps(SESSION_KEY)}, {json.dumps(session)})")
            page.call("Page.navigate", url=f"{base}/{path}")

        if not page.wait_for_text(args.expect, args.wait):
            seen = page.evaluate("document.body ? document.body.innerText.slice(0, 200) : ''")
            print(f"REFUSED: the text {args.expect!r} never appeared within {args.wait:.0f} s. The page said: {seen!r}")
            return 2

        if args.upload:
            upload = str(pathlib.Path(args.upload).resolve())
            root = page.call("DOM.getDocument")["root"]["nodeId"]
            node = page.call("DOM.querySelector", nodeId=root, selector="input[type=file]")["nodeId"]
            if not node:
                print("REFUSED: no file input on the page")
                return 2
            page.call("DOM.setFileInputFiles", files=[upload], nodeId=node)
            if args.career:
                # A React-controlled select only notices a change made through the native setter plus a bubbling event.
                chosen = page.evaluate(
                    "(() => { const s = document.querySelector('select'); "
                    "const o = [...s.options].find((x) => x.textContent.trim() === " + json.dumps(args.career) + "); "
                    "if (!o) return false; "
                    "Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value').set.call(s, o.value); "
                    "s.dispatchEvent(new Event('change', {bubbles: true})); return true; })()")
                if not chosen:
                    print(f"REFUSED: no career option {args.career!r}")
                    return 2
            page.evaluate(
                "(() => { const label = " + json.dumps(args.submit_label) + "; "
                "const b = [...document.querySelectorAll('button')].find((x) => x.textContent.trim() === label); "
                "if (!b || b.disabled) throw new Error('the submit button is not ready'); b.click(); })()")
            if args.then_expect and not page.wait_for_text(args.then_expect, args.then_wait):
                seen = page.evaluate("document.body.innerText.slice(0, 300)")
                print(f"REFUSED: the text {args.then_expect!r} never appeared within {args.then_wait:.0f} s. The page said: {seen!r}")
                return 2

        if args.script:
            page.evaluate(args.script)
            time.sleep(0.3)

        reading = page.evaluate(MEASURE)
        print(f"window asked for {args.width} px; clientWidth obtained: {reading['clientWidth']} px (innerWidth {reading['innerWidth']})")
        if reading["clientWidth"] != args.width:
            print("REFUSED: the window is not the width asked for; this reading proves nothing")
            return 3
        print(f"scrollWidth: root {reading['rootScrollWidth']}, body {reading['bodyScrollWidth']}; overflow {reading['overflowPx']} px")
        for item in reading["wide"]:
            print(f"  wider than the window: <{item['tag']}> right edge {item['right']} px  {item['cls']!r}  {item['text']!r}")
        if args.screenshot:
            png = page.call("Page.captureScreenshot", format="png", captureBeyondViewport=True)["data"]
            pathlib.Path(args.screenshot).write_bytes(base64.b64decode(png))
            print(f"screenshot written: {args.screenshot}")
        if reading["overflowPx"] > 0 or reading["wide"]:
            print("RESULT: OVERFLOWS")
            return 1
        print("RESULT: FITS")
        return 0
    except (ConnectionError, RuntimeError, OSError) as error:
        print(f"Chrome could not be driven: {error}")
        return 4
    finally:
        chrome.terminate()
        try:
            chrome.wait(timeout=10)
        except subprocess.TimeoutExpired:
            chrome.kill()
        shutil.rmtree(profile, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
