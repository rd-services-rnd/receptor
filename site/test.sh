#!/usr/bin/env bash
set -euo pipefail
site="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
if [[ ! -d "$site/node_modules/playwright-core" ]]; then
  echo "The browser checks need their browser. In site/, run: npm ci && npx playwright-core install --only-shell chromium" >&2
  exit 1
fi
"$site/build.sh"
python3 - "$site" <<'PY'
import os
import re
import sys
import struct
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote, urlsplit

site = Path(sys.argv[1])
roots = {"receptor.sh": site / "dist", "www.receptor.sh": site / "dist", "docs.receptor.sh": site / "dist-docs"}
errors = []

class Links(HTMLParser):
    def __init__(self):
        super().__init__()
        self.links = []
        self.ids = set()
        self.elements = []
        self.divs = []
        self.div_ends = {}
        self.text = {}

    def handle_data(self, data):
        self.text[len(self.elements)] = self.text.get(len(self.elements), "") + data

    def handle_endtag(self, tag):
        if tag == "div" and self.divs:
            self.div_ends[self.divs.pop()] = len(self.elements)

    def handle_starttag(self, tag, attrs):
        if tag == "div":
            self.divs.append(len(self.elements))
        self.elements.append((tag, dict(attrs)))
        for key, value in attrs:
            if key == "srcset" and value and tag in ("img", "source"):
                self.links.extend(candidate.strip().split()[0] for candidate in value.split(",") if candidate.strip())
            if key in ("href", "src", "poster") and value:
                self.links.append(value)
            if (key == "id" or (tag == "a" and key == "name")) and value:
                self.ids.add(value)

def parse(path):
    parser = Links()
    parser.feed(path.read_text())
    return parser

for host, root in (("receptor.sh", roots["receptor.sh"]), ("docs.receptor.sh", roots["docs.receptor.sh"])):
    for required in ("index.html", "404.html"):
        if not (root / required).is_file():
            errors.append(f"{root / required}: missing page")
    for name in ("privacy.html", "terms.html"):
        legal = root / name
        if legal.is_file() != (host == "receptor.sh"):
            errors.append(f"{legal}: legal pages must appear only on receptor.sh")
    if host == "receptor.sh":
        deletion = root / "account/delete.html"
        if not deletion.is_file() or "https://mcp.receptor.sh/?delete-account=1" not in parse(deletion).links:
            errors.append("Account deletion must lead to the signed-in dashboard")
    for page in root.rglob("*.html"):
        content = page.read_text()
        if re.search(r"\{\{[^{}]+\}\}", content):
            errors.append(f"{page}: unexpanded token")
        parser = parse(page)
        head, _, body = content.partition("</head>")
        if not body or re.search(r'<link\s+rel="stylesheet"', body):
            errors.append(f"{page}: stylesheet outside head")
        for link in parser.links:
            url = urlsplit(link)
            if url.scheme and url.scheme not in ("http", "https"):
                continue
            if url.netloc and url.netloc not in roots:
                continue
            if not url.path and not url.netloc and not url.fragment:
                continue
            target_root = roots[url.netloc or host]
            path = unquote(url.path)
            if not path:
                target = target_root / "index.html" if url.netloc else page
            else:
                target = target_root / path.lstrip("/") if path.startswith("/") else page.parent / path
            if path.startswith("/download/") and not os.environ.get("RECEPTOR_APK_DIR"):
                continue
            candidates = (target, target.with_suffix(".html"), target / "index.html")
            target = next((candidate for candidate in candidates if candidate.is_file()), None)
            if target is None:
                errors.append(f"{page}: missing {link}")
            elif url.fragment and (target.suffix == ".html") and unquote(url.fragment) not in parse(target).ids:
                errors.append(f"{page}: missing anchor {link}")

marketing = roots["receptor.sh"]

home = parse(marketing / "index.html")
elements = home.elements
def with_class(name, scope=elements):
    return [(tag, attrs) for tag, attrs in scope if name in attrs.get("class", "").split()]

def span(container):
    start = next(i for i, (_, attrs) in enumerate(elements) if attrs is container)
    return start + 1, home.div_ends[start]

def contents(container):
    start, end = span(container)
    return elements[start:end]

def text(container):
    start, end = span(container)
    return "".join(home.text.get(i, "") for i in range(start, end + 1))

stages = with_class("conversation-stage")
if len(stages) != 1:
    errors.append("Homepage: expected one conversation stage")
else:
    stage = contents(stages[0][1])
    for name in ("handset", "device", "status", "composer", "chat-header"):
        if with_class(name, stage):
            errors.append(f"Homepage: unexpected conversation chrome {name}")

slides = with_class("conversation")
controls = with_class("conversation-controls")
scripts = [attrs for tag, attrs in elements if tag == "script" and attrs.get("src") == "/conversations.js"]
if not scripts or "defer" not in scripts[0] or not (marketing / "conversations.js").is_file():
    errors.append("Homepage: missing deferred carousel script")
if len(slides) != 6:
    errors.append("Homepage: missing example slides")

for name in ("chat-question", "tool-heading", "tool-activity", "chat-answer"):
    matches = with_class(name)
    if len(matches) != 6 or (name == "chat-question" and any(tag != "blockquote" for tag, _ in matches)):
        errors.append(f"Homepage: invalid example {name}")
for index, (_, attrs) in enumerate(slides):
    checks = (attrs.get("role") == "group", attrs.get("aria-roledescription") == "slide",
              attrs.get("aria-label", "").startswith(f"{index + 1} of 6,"),
              ("hidden" in attrs) == (index > 0))
    if not all(checks):
        errors.append("Homepage: invalid slide accessibility or fallback")
    activities = with_class("tool-activity", contents(attrs))
    if len(activities) != 1:
        errors.append(f"Homepage: expected one tool card on slide {index + 1}")
        continue
    card = contents(activities[0][1])
    devices = with_class("tool-device", card)
    if len(devices) != 1 or devices[0][0] != "svg" or devices[0][1].get("aria-hidden") != "true":
        errors.append(f"Homepage: invalid tool icon on slide {index + 1}")
    platform = attrs.get("aria-label", "").split(", ")[-1]
    headings = with_class("tool-heading", card)
    if (platform not in ("iPhone", "Android") or len(headings) != 1 or not with_class("mark", card)
            or f"· {platform}" not in text(headings[0][1])):
        errors.append(f"Homepage: tool card on slide {index + 1} must name Receptor on {platform}")
    if not with_class("tool-row", card):
        errors.append(f"Homepage: tool card on slide {index + 1} has no actions")
if len(controls) != 1 or "hidden" not in controls[0][1]:
    errors.append("Homepage: controls must start hidden")
for name in ("data-rotation", "data-previous", "data-next"):
    if not any(tag == "button" and name in attrs and attrs.get("aria-label") for tag, attrs in elements):
        errors.append(f"Homepage: missing labelled {name} button")
install = marketing / "install.html"
if install.is_file():
    install_content = install.read_text()
    install_page = parse(install)
    for anchor in ("iphone", "android", "modules", "connection-service"):
        if anchor not in install_page.ids:
            errors.append(f"{install}: missing platform or setup anchor {anchor}")
    for link in ("https://docs.receptor.sh/iphone", "/download/receptor.apk", "https://docs.receptor.sh/modules"):
        if link not in install_page.links:
            errors.append(f"{install}: missing setup link {link}")
    apk_names = {"receptor.apk", "receptor-connection.apk", "receptor-screen.apk", "receptor-pin-unlock.apk", "receptor-texts.apk"}
    apk_names.update(f"sandbox-{network}{number}.apk" for network in ("offline", "online") for number in range(1, 5))
    for name in apk_names:
        if f"/download/{name}" not in install_page.links:
            errors.append(f"{install}: missing download link {name}")
    iphone = install_content.partition('id="iphone"')[2].partition('id="android"')[0]
    if "/download/" in iphone or "iOS 26" not in iphone:
        errors.append(f"{install}: iPhone setup must name its requirement and avoid APK downloads")
    if "Android 14" not in install_content or 'aria-label="QR code for receptor.sh/install"' not in install_content:
        errors.append(f"{install}: Android requirement or QR output missing")

pricing = marketing / "pricing.html"
if pricing.is_file():
    content = pricing.read_text().lower()
    tables = re.findall(r"<table\b[^>]*>.*?</table>", content, re.S)
    if "iphone" not in content or "android" not in content:
        errors.append(f"{pricing}: missing platforms")
    if not any(all(value in re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", table)) for value in ("free", "plus", "pro", "500", "1 gb", "3,000", "5 gb", "20,000", "25 gb", "us$3.99", "us$12.99", "dashboard")) and re.search(r'<th\b[^>]*scope=["\']row["\']', table) for table in tables):
        errors.append(f"{pricing}: missing plan comparison, row headings or allowances")

for selector, declarations in re.findall(r"([^{}]+)\{([^{}]*)\}", (marketing / "site.css").read_text()):
    if "pricing-comparison" in selector and re.search(r"overflow-wrap|word-wrap|word-break|line-break|hyphens|table-layout", declarations):
        errors.append(f"site.css: {selector.strip()} can split a price or row label inside a word")

hosted = marketing / "hosted.html"
if not hosted.is_file():
    errors.append(f"{hosted}: missing hosted address page")
else:
    page = parse(hosted)
    if "tradeoffs" not in page.ids:
        errors.append(f"{hosted}: missing tradeoffs anchor")
    for name in ("phones", "agents", "activity", "usage"):
        if not any(tag == "div" and f"demo-{name}" in attrs.get("class", "").split() for tag, attrs in page.elements):
            errors.append(f"{hosted}: missing {name} demo panel")
        for suffix in ("", "-mobile"):
            image = f"/media/dashboard/{name}{suffix}.png"
            if image not in page.links:
                errors.append(f"{hosted}: missing demo image {image}")

    for tag, attrs in page.elements:
        if tag not in ("source", "img"):
            continue
        image = attrs.get("srcset", attrs.get("src", ""))
        if not image.startswith("/media/dashboard/"):
            continue
        dimensions = struct.unpack(">II", (marketing / image.lstrip("/")).read_bytes()[16:24])
        if (attrs.get("width"), attrs.get("height")) != tuple(map(str, dimensions)):
            errors.append(f"{hosted}: incorrect dimensions for {image}")
        if tag == "img" and not image.endswith("/agents.png") and attrs.get("loading") != "lazy":
            errors.append(f"{hosted}: inactive image is not lazy: {image}")
    media_links = {link for output in marketing.glob("*.html") for link in parse(output).links}
    for demo in (marketing / "media/demos").iterdir():
        if f"/media/demos/{demo.name}" not in media_links:
            errors.append(f"{demo}: unused demo copied to output")

for name in ("iphone.html", "platforms.html"):
    if not (roots["docs.receptor.sh"] / name).is_file():
        errors.append(f"{roots['docs.receptor.sh'] / name}: missing platform guide")

docs = roots["docs.receptor.sh"]
platforms = docs / "platforms.html"
if platforms.is_file():
    tables = re.findall(r"<table\b[^>]*>.*?</table>", platforms.read_text().lower(), re.S)
    if not any("iphone" in table and "android" in table and "<th" in table and "<td" in table for table in tables):
        errors.append(f"{platforms}: missing platform comparison table")
for name in ("download", "media"):
    if (docs / name).exists():
        errors.append(f"{docs / name}: unexpected output")
for source in ("src/partials/global-header.html", "src/docs-layout.html"):
    for summary in re.findall(r"<summary\b[^>]*>", (site / source).read_text()):
        classes = re.search(r'class="([^"]*)"', summary)
        if not classes or "disclosure" not in classes.group(1).split():
            errors.append(f"{source}: menu summary must use the disclosure component")
if not re.search(r"\.disclosure::-webkit-details-marker\s*\{\s*display:\s*none;", (site / "src/assets/site.css").read_text()):
    errors.append("src/assets/site.css: the disclosure component must hide WebKit's own marker")
for stylesheet in (site / "src/assets").glob("*.css"):
    if re.search(r"content:\s*\"[⌄⌃▾▴▼▲˅˄∨]", stylesheet.read_text()):
        errors.append(f"{stylesheet}: draw chevrons with the disclosure component, not a text glyph")
if os.environ.get("RECEPTOR_APK_DIR"):
    downloads = roots["receptor.sh"] / "download"
    names = {"receptor.apk", "receptor-connection.apk", "receptor-screen.apk", "receptor-pin-unlock.apk", "receptor-texts.apk"}
    names.update(f"sandbox-{network}{number}.apk" for network in ("offline", "online") for number in range(1, 5))
    for name in names:
        if not (downloads / name).is_file():
            errors.append(f"{downloads / name}: missing APK")
if errors:
    print("\n".join(errors), file=sys.stderr)
    sys.exit(1)
print("Site build checks passed")
PY
python3 -B "$site/test-docs.py"
python3 -B "$site/test-links.py"
python3 -B "$site/test-prompts.py"
node "$site/chrome-check.mjs" "$site"
node "$site/link-check.mjs" "$site"
