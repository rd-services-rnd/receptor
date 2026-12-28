import json
import importlib.util
import re
from pathlib import Path
from urllib.parse import urljoin, urlsplit
from html.parser import HTMLParser

site = Path(__file__).resolve().parent
out = site / 'dist-docs'
spec = importlib.util.spec_from_file_location('build_docs', site / 'build-docs.py')
builder = importlib.util.module_from_spec(spec)
spec.loader.exec_module(builder)


def nodes(source, tag):
    return [node for node in builder.walk(builder.Tree(source).root) if node.tag == tag]



class Page(HTMLParser):
    def __init__(self, source):
        super().__init__()
        self.ids = set()
        self.headings = []
        self.feed(source)

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if attrs.get('id'):
            self.ids.add(attrs['id'])
        if tag in ('h2', 'h3'):
            self.headings.append(attrs.get('id'))


pages = {p.stem: p for p in out.glob('*.html') if p.stem != '404'}
index = (out / 'llms.txt').read_text()
full = (out / 'llms-full.txt').read_text()
script = (out / 'search-index.js').read_text()
entries = json.loads(script.removeprefix('window.receptorDocs = ').removesuffix(';\n'))
assert (out / 'search.js').read_bytes() == (site / 'src/docs-search.js').read_bytes()
assert '/*.md\n  Content-Type: text/markdown; charset=utf-8' in (out / '_headers').read_text()
assert '/*.md\n  Content-Type: text/markdown; charset=utf-8' in (site / 'dist/_headers').read_text()
assert index.startswith('# ') and '\n> ' in index and '/llms-full.txt' in index
assert '404.md' not in index and not (out / '404.md').exists()
assert '| --- |' in full and '```' in full and re.search(r'^\d+\. ', full, re.M)
for name, path in pages.items():
    route = '/' if name == 'index' else '/' + name
    source = path.read_text()
    assert f'<link rel="alternate" type="text/markdown" href="/{name}.md">' in source
    assert '<link rel="describedby" href="/llms.txt">' in source
    page = Page(source)
    main = next(n for n in nodes(source, 'main') if n.attrs.get('id') == 'content')
    toc = [n for n in builder.walk(main) if n.tag == 'details' and 'docs-contents' in n.attrs.get('class', '').split()]
    original = (site / 'src/docs' / (name + '.html')).read_text()
    original_nav = nodes(original, 'nav')
    h2 = [n for n in builder.walk(main) if n.tag == 'h2']
    needs_toc = name != 'index' and len(h2) >= 4 and not original_nav
    assert len(toc) == int(needs_toc), name
    if toc:
        assert [n.attrs['href'] for n in builder.walk(toc[0]) if n.tag == 'a'] == ['#' + n.attrs['id'] for n in h2]
        assert all(builder.clean(builder.plain(n)) for n in builder.walk(toc[0]) if n.tag == 'a')
    assert 'On this page' not in (out / (name + '.md')).read_text()
    guide_navs = [n for n in nodes(source, 'nav') if n.attrs.get('aria-label') in ('Documentation', 'Documentation on mobile')]
    assert {n.attrs.get('aria-label') for n in guide_navs} == {'Documentation', 'Documentation on mobile'}, name
    for nav in guide_navs:
        links = [n for n in builder.walk(nav) if n.tag == 'a']
        assert all(any(n.attrs.get('href') == ('/' if guide == 'index' else '/' + guide) for n in links) for guide in pages)
        assert [n.attrs.get('href') for n in links if n.attrs.get('aria-current') == 'page'] == [route]
    markdown = (out / (name + '.md')).read_text()
    assert f'https://docs.receptor.sh/{name}.md' in index
    assert markdown.startswith('# ') and markdown.strip() in full
    assert 'Skip to content' not in markdown and 'Dashboard sign-in' not in markdown
    assert all(page.headings) and len(page.headings) == len(set(page.headings))
    own = [e for e in entries if urlsplit(e['url']).path == route]
    assert len(own) == len(page.headings) + 1 and own[0]['heading'] == ''
    assert {urlsplit(e['url']).fragment for e in own[1:]} == set(page.headings)
    assert all(e['title'] and e['group'] for e in own) and own[0]['text']
    assert all(not any(label in e['text'] for label in ('Skip to content', 'Dashboard sign-in', 'Browse docs', 'Back to receptor.sh', 'llms.txt', 'llms-full.txt')) for e in own)
assert len([e for e in entries if not e['heading']]) == len(pages)
assert not any(urlsplit(e['url']).path == '/404' for e in entries)

def check_site_chrome():
    errors = []
    footer_links = {
        'Security': 'https://receptor.sh/security',
        'Privacy': 'https://receptor.sh/privacy',
        'Terms': 'https://receptor.sh/terms',
        'Refunds': 'https://receptor.sh/terms#refunds',
        'Contact': 'mailto:privacy@receptor.sh',
        'Developers': 'https://docs.receptor.sh/developers',
        'GitHub': 'https://github.com/rd-services-rnd/receptor',
        'Help': 'https://docs.receptor.sh/troubleshooting',
    }
    for host, root, is_docs in (
        ('https://receptor.sh/', site / 'dist', False),
        ('https://docs.receptor.sh/', out, True),
    ):
        for path in sorted(root.glob('*.html')):
            source = path.read_text()
            headers = nodes(source, 'header')
            footers = nodes(source, 'footer')
            def check(condition, detail):
                if not condition:
                    errors.append(f'{path}: {detail}')
            check(len(headers) == 1, f'expected one header, found {len(headers)}')
            check(len(footers) == 1, f'expected one footer, found {len(footers)}')
            if len(headers) == 1:
                header = headers[0]
                links = [n for n in builder.walk(header) if n.tag == 'a' and n.attrs.get('href')]
                resolved = [urljoin(host, n.attrs['href']) for n in links]
                check(resolved.count('https://receptor.sh/') == 1, 'header needs one brand link to marketing home')
                expected = {'Docs': 'https://docs.receptor.sh/'}
                if not is_docs:
                    expected.update({'Examples': 'https://receptor.sh/examples',
                                     'Pricing': 'https://receptor.sh/pricing',
                                     'GitHub': 'https://github.com/rd-services-rnd/receptor',
                                     'Sign in': 'https://mcp.receptor.sh/',
                                     'Install': 'https://receptor.sh/install'})
                labelled = {builder.clean(builder.plain(n)): urljoin(host, n.attrs['href']) for n in links
                            if urljoin(host, n.attrs['href']) != 'https://receptor.sh/'}
                check(labelled == expected and len(links) == len(expected) + 1,
                      f'header links differ: {labelled}')
                if is_docs:
                    buttons = [n for n in builder.walk(header) if n.tag == 'button' and n.attrs.get('id') == 'search']
                    check(len(buttons) == 1, 'docs header needs a search button')
            if len(footers) == 1:
                links = [n for n in builder.walk(footers[0]) if n.tag == 'a' and n.attrs.get('href')]
                labelled = {builder.clean(builder.plain(n)): urljoin(host, n.attrs['href']) for n in links}
                check(labelled == footer_links and len(links) == len(footer_links), f'footer links differ: {labelled}')
            for body in nodes(source, 'body'):
                for link in (n for n in builder.walk(body) if n.tag == 'a' and n.attrs.get('href')):
                    target = urlsplit(urljoin(host, link.attrs['href']))
                    check(target.fragment != 'search' and not re.fullmatch(r'llms[^/]*\.txt', target.path.rsplit('/', 1)[-1]),
                          f'body contains prohibited link: {link.attrs["href"]}')
    assert not errors, '\n' + '\n'.join(errors)


check_site_chrome()

install_source = (site / 'dist/install.html').read_text()
for platform in ('iphone', 'android'):
    details = [n for n in nodes(install_source, 'details') if n.attrs.get('id') == platform]
    assert len(details) == 1, platform
    summaries = [n for n in details[0].children if getattr(n, 'tag', None) == 'summary']
    assert len(summaries) == 1 and platform in builder.clean(builder.plain(summaries[0])).lower(), platform

nav_source = (site / 'src/partials/docs-nav.html').read_text()
nav_links = nodes(nav_source, 'a')
by_href = {n.attrs.get('href'): n for n in nav_links}
modules, code, automations = (by_href[x] for x in ('/modules', '/modules#code', '/automations'))
def ancestors(node):
    result = []
    while node.parent:
        node = node.parent
        result.append(node)
    return result
module_item = next(n for n in ancestors(modules) if n.tag == 'li')
code_item = next(n for n in ancestors(code) if n.tag == 'li')
assert module_item in ancestors(code) and code_item in ancestors(automations)

for section in ('android', 'iphone'):
    matching = [e for e in entries if urlsplit(e['url']).path == '/permissions' and urlsplit(e['url']).fragment == section]
    assert len(matching) == 1 and 'Careful' in matching[0]['text']

automation_breadcrumb = [n for n in nodes((out / 'automations.html').read_text(), 'nav') if n.attrs.get('aria-label') == 'Breadcrumb']
assert len(automation_breadcrumb) == 1
assert [(n.attrs['href'], builder.clean(builder.plain(n))) for n in builder.walk(automation_breadcrumb[0]) if n.tag == 'a'] == [('/modules', 'Modules'), ('/modules#code', 'Code')]
assert builder.clean(builder.plain(automation_breadcrumb[0])) == 'Modules / Code / Automations'
assert not [n for n in nodes((out / 'modules.html').read_text(), 'nav') if n.attrs.get('aria-label') == 'Breadcrumb']
assert 'Modules / Code / Automations' not in (out / 'automations.md').read_text()
assert 'rel="describedby"' not in (out / '404.html').read_text()
commands = json.loads((site.parent / 'protocol/commands.json').read_text())['commands']
catalogue = (out / 'commands.html').read_text().split('id="catalogue"', 1)[1].split('</main>', 1)[0]
groups = {'Both platforms': ('android', 'ios'), 'Android': ('android',), 'iPhone': ('ios',), 'Relay': ('relay',)}
for label, platforms in groups.items():
    section = re.search(r'<h3 id="[^"]+">' + re.escape(label) + r'</h3>(.*?)</ul>', catalogue, re.S).group(1)
    found = re.findall(r'<code>(.*?)</code>', section)
    expected = [c['name'] for c in commands if tuple(sorted(c['platforms'])) == platforms]
    assert sorted(found) == sorted(expected), label
    for name in expected:
        assert name in (out / 'commands.md').read_text()
        assert any(name in e['text'] for e in entries if urlsplit(e['url']).path == '/commands')

print('Documentation asset checks passed')
