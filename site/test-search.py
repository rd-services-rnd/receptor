import importlib.util
import json
import os
import re
import struct
import subprocess
import tempfile
from datetime import datetime, timedelta, timezone
from pathlib import Path
from urllib.parse import urlsplit
from xml.etree import ElementTree

SITE = Path(__file__).resolve().parent
REPOSITORY = 'https://github.com/rd-services-rnd/receptor'
INDEXED = {
    'https://receptor.sh': {'/', '/examples', '/hosted', '/install', '/pricing', '/privacy', '/security', '/terms'},
    'https://docs.receptor.sh': {'/', '/activity', '/android-mcp', '/automations', '/chatgpt', '/claude', '/claude-code', '/commands', '/connect', '/connections', '/developers', '/iphone', '/modules', '/permissions', '/platforms', '/troubleshooting'},
}
AI_GUIDES = {'claude': 'Claude', 'chatgpt': 'ChatGPT', 'claude-code': 'Claude Code'}
ROBOTS_RULES = 'User-agent: *\nContent-Signal: search=yes, ai-input=yes, ai-train=yes\nAllow: /\n\n'
SITEMAP_NAMESPACE = '{http://www.sitemaps.org/schemas/sitemap/0.9}'
SHORTEST_DESCRIPTION, LONGEST_DESCRIPTION = 110, 155
LONGEST_MARKETING_TITLE = 65
MOST_CARD_BYTES = 300_000
RENEW_SECURITY_CONTACT_DAYS = 60
PNG_SIGNATURE = b'\x89PNG\r\n\x1a\n'


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace('-', '_'), SITE / f'{name}.py')
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


search, docs = load('build-search'), load('build-docs')


def read_png(data):
    assert data.startswith(PNG_SIGNATURE)
    title = re.search(rb'tEXtTitle\0', data)
    length = struct.unpack('>I', data[title.start() - 4:title.start()])[0] if title else 0
    return struct.unpack('>II', data[16:24]), data[title.end():title.start() + 4 + length].decode('latin-1') if title else None


def read_page(page):
    nodes = list(docs.walk(docs.Tree(page.output.read_text()).root))
    metas = [(n.attrs.get('property') or n.attrs.get('name'), n.attrs.get('content')) for n in nodes if n.tag == 'meta']
    links = [(n.attrs.get('rel'), n.attrs.get('href')) for n in nodes if n.tag == 'link']
    assert len(dict(metas)) == len([name for name, _ in metas if name]) + 1, f'{page.output}: repeated meta tags'
    text = {tag: docs.clean(docs.plain(next(n for n in nodes if n.tag == tag))) for tag in ('title', 'h1')}
    data = [n for n in nodes if n.tag == 'script' and n.attrs.get('type') == 'application/ld+json']
    return dict(metas), links, text, [json.loads(''.join(n.children)) for n in data]


def check_titles(page, metas, text):
    assert SHORTEST_DESCRIPTION <= len(metas['description']) <= LONGEST_DESCRIPTION, f"{page.source}: description has {len(metas['description'])} characters"
    if page.site is search.DOCS:
        assert text['title'] == text['h1'] + ' - Receptor docs', f'{page.source}: the title and the heading differ'
    else:
        assert 'Receptor' in text['title'] and len(text['title']) <= LONGEST_MARKETING_TITLE, page.source


def check_preview(page, metas):
    title = metas['og:title']
    assert title == page.title and metas['og:description'] == metas['description'] == page.description
    assert metas['og:url'] == page.address and metas['og:site_name'] == page.site.name and metas['og:type'] in ('website', 'article')
    assert metas['twitter:card'] == 'summary_large_image'
    for name in ('title', 'description', 'image', 'image:alt'):
        assert metas['twitter:' + name] == metas['og:' + name], page.source
    image = metas['og:image']
    assert image.startswith(page.site.base + '/social/') and metas['og:image:alt']
    path = page.site.out / urlsplit(image).path.lstrip('/')
    assert path.is_file(), f'{page.source}: no preview image. Run draw-images.mjs'
    size, drawn_title = read_png(path.read_bytes())
    assert size == (1200, 630) == (int(metas['og:image:width']), int(metas['og:image:height'])), path
    assert path.stat().st_size < MOST_CARD_BYTES, path
    expected = title if page.site is search.DOCS else 'Let your AI use your phone.'
    assert drawn_title == expected, f'{path}: the image says "{drawn_title}" but the page says "{expected}". Run draw-images.mjs'


def check_crumbs(page, crumbs, heading):
    items = [(item['name'], item['item']) for item in crumbs['itemListElement']]
    assert [item['position'] for item in crumbs['itemListElement']] == list(range(1, len(items) + 1))
    assert items[0] == (page.site.name, page.site.base + '/') and items[-1] == (heading, page.address), page.source
    if page.name == 'automations':
        assert items[1:-1] == [('Modules', 'https://docs.receptor.sh/modules'), ('Code', 'https://docs.receptor.sh/modules#code')]
    elif page.name in AI_GUIDES:
        assert items[1:-1] == [('Connect your AI', 'https://docs.receptor.sh/connections')]
    else:
        assert len(items) == 2, page.source


def check_structured_data(page, data, metas, heading):
    assert len(data) == 1 and data[0]['@context'] == 'https://schema.org', page.source
    by_type = {node['@type']: node for node in data[0]['@graph']}
    assert not re.search(r'aggregateRating|reviewRating|reviewCount|"review"|apple\.com|play\.google', json.dumps(data), re.I), page.source
    crumbs = by_type.pop('BreadcrumbList', None)
    assert (crumbs is None) == (page.name == 'index'), page.source
    if crumbs:
        check_crumbs(page, crumbs, heading)
    if page.site is search.DOCS:
        kind, = by_type
        article = by_type[kind]
        assert kind == ('WebPage' if page.name == 'index' else 'TechArticle')
        assert (article['headline'], article['description'], article['url'], article['image']) == (heading, metas['description'], page.address, metas['og:image'])
        assert article.get('dateModified') == find_expected_date(page)
        return
    assert set(by_type) == {'Organization', 'WebSite', 'SoftwareApplication'}, page.source
    app, organization = by_type['SoftwareApplication'], by_type['Organization']
    assert organization['name'] == 'Receptor' and organization['sameAs'] == app['sameAs'] == [REPOSITORY]
    assert (search.MARKETING.out / urlsplit(organization['logo']).path.lstrip('/')).is_file()
    assert app['downloadUrl'] == 'https://receptor.sh/install' and app['isAccessibleForFree'] is True and app['offers']['price'] == '0'
    assert app['operatingSystem'] == 'Android 14 or later'
    assert app['description'].startswith('Receptor connects your Android phone to the AI you already use')
    assert not re.search(r'iphone|ios|apple', json.dumps(app | {'publisher': ''}), re.I), 'The iPhone app is by invitation, so the app data leaves it out'
    assert app['license'] == REPOSITORY + '/blob/main/LICENSE' and (SITE.parent / 'LICENSE').is_file()


def find_expected_date(page):
    return search.find_commit_date(page.source) if search.has_full_history(SITE) else None


def check_unlisted_page(page, metas, links, data):
    assert metas['robots'] == 'noindex' and not data and 'og:title' not in metas, page.source
    canonical = [href for rel, href in links if rel == 'canonical']
    assert canonical == ([] if page.name == '404' else ['https://receptor.sh/account/delete']), page.source


def check_pages(site):
    unlisted = {'404', 'account/delete'} if site is search.MARKETING else {'404'}
    pages = search.list_pages(site)
    assert {page.name for page in pages} == {path.relative_to(site.out).with_suffix('').as_posix() for path in site.out.rglob('*.html')}
    for page in pages:
        metas, links, text, data = read_page(page)
        check_titles(page, metas, text)
        for rel, href in (('icon', '/favicon.ico'), ('icon', '/favicon-48.png'), ('icon', '/favicon.svg'), ('apple-touch-icon', '/apple-touch-icon.png')):
            assert (rel, href) in links, f'{page.source}: missing {href}'
        if page.name in unlisted:
            check_unlisted_page(page, metas, links, data)
            continue
        assert 'robots' not in metas and [href for rel, href in links if rel == 'canonical'] == [page.address], page.source
        check_preview(page, metas)
        check_structured_data(page, data, metas, text['h1'])


def check_sitemap(site):
    entries = ElementTree.parse(site.out / 'sitemap.xml').getroot()
    addresses = {entry.findtext(SITEMAP_NAMESPACE + 'loc'): entry.findtext(SITEMAP_NAMESPACE + 'lastmod') for entry in entries}
    assert len(addresses) == len(entries) and set(addresses) == {site.base + route for route in INDEXED[site.base]}
    if site is search.MARKETING:
        assert [urlsplit(address).path for address in addresses] == ['/', '/examples', '/pricing', '/install', '/hosted', '/security', '/privacy', '/terms']
    for page in search.list_indexed_pages(site):
        assert addresses[page.address] == find_expected_date(page), page.source


def check_robots():
    marketing, guides = ((site.out / 'robots.txt').read_text() for site in (search.MARKETING, search.DOCS))
    assert marketing == ROBOTS_RULES + 'Sitemap: https://receptor.sh/sitemap.xml\nSitemap: https://docs.receptor.sh/sitemap.xml\n'
    assert guides == ROBOTS_RULES + 'Sitemap: https://docs.receptor.sh/sitemap.xml\n'


def check_dates_need_full_history():
    with tempfile.TemporaryDirectory() as folder:
        plain, full, shallow = (Path(folder) / name for name in ('plain', 'full', 'shallow'))
        plain.mkdir()
        assert not search.has_full_history(plain)
        def git(*arguments):
            subprocess.run(['git', '-c', 'user.name=Test', '-c', 'user.email=test@example.com', *arguments], check=True, capture_output=True,
                           env={'PATH': os.environ['PATH'], 'GIT_COMMITTER_DATE': '2026-03-04T12:00:00Z', 'GIT_AUTHOR_DATE': '2026-01-02T12:00:00Z'})
        git('init', str(full))
        (full / 'page.html').write_text('page')
        assert search.find_commit_date(full / 'page.html') is None
        git('-C', str(full), 'add', '.')
        git('-C', str(full), 'commit', '-m', 'Add a page')
        git('clone', '--depth', '1', full.as_uri(), str(shallow))
        assert search.has_full_history(full) and search.find_commit_date(full / 'page.html') == '2026-03-04'
        assert not search.has_full_history(shallow)


def check_icons(site):
    for name, size in (('favicon-48.png', 48), ('apple-touch-icon.png', 180)):
        assert read_png((site.out / name).read_bytes())[0] == (size, size), name
    icon = (site.out / 'favicon.ico').read_bytes()
    assert struct.unpack('<HH', icon[2:6]) == (1, 3)
    entries = [struct.unpack('<BBBBHHII', icon[6 + index * 16:22 + index * 16]) for index in range(3)]
    assert [entry[:2] for entry in entries] == [(16, 16), (32, 32), (48, 48)]
    for width, _, _, _, _, _, length, offset in entries:
        assert read_png(icon[offset:offset + length])[0] == (width, width)


def check_security_contact(site):
    lines = (site.out / '.well-known/security.txt').read_text().splitlines()
    fields = [tuple(line.split(': ', 1)) for line in lines]
    values = dict(fields)
    assert values['Contact'] == 'mailto:privacy@receptor.sh' and values['Preferred-Languages'] == 'en'
    assert values['Policy'] == 'https://receptor.sh/security#report' and 'id="report"' in (search.MARKETING.out / 'security.html').read_text()
    assert ('Canonical', site.base + '/.well-known/security.txt') in fields
    left = datetime.fromisoformat(values['Expires']) - datetime.now(timezone.utc)
    assert left >= timedelta(days=RENEW_SECURITY_CONTACT_DAYS), 'security.txt expires soon. Check the contact still works, then set Expires to a date within a year'
    assert left <= timedelta(days=366), 'security.txt must expire within a year'


def check_marketing_text():
    out = search.MARKETING.out
    index = (out / 'llms.txt').read_text()
    assert index.startswith('# Receptor\n\n> Receptor is a free, open-source app')
    for address in ('https://receptor.sh ', 'https://docs.receptor.sh ', 'https://mcp.receptor.sh ', REPOSITORY + ' ', REPOSITORY + '/releases ', 'https://docs.receptor.sh/llms.txt'):
        assert address in index, address
    invitation = "The iPhone app is still by invitation while we test it, and there's no waiting list yet."
    assert "isn't connected with this project" in index and 'Google Play' not in index
    assert invitation in index and invitation in (out / 'install.html').read_text()
    listed = re.findall(r'^- \[.*?\]\((\S+?)\)', index.partition('## Pages')[2].partition('## Documentation')[0], re.M)
    assert [Path(address).stem for address in listed] == ['index', 'examples', 'pricing', 'install', 'hosted', 'security']
    copied = {'index', 'examples', 'install', 'security', 'pricing'}
    assert {path.stem for path in out.glob('*.md')} == copied
    for page in search.list_indexed_pages(search.MARKETING):
        address = f'https://receptor.sh/{page.name}.md' if page.name in copied else page.address
        assert f'({address}): {page.description}' in index, page.source
        assert ('<link rel="alternate" type="text/markdown" href="/' + page.name + '.md">' in page.output.read_text()) == (page.name in copied), page.source
    for name in copied:
        text = (out / f'{name}.md').read_text()
        assert text.startswith('# ') and '[](' not in text and 'claude.ai/new' not in text and 'Copy prompt' not in text, name


def read_words(name):
    tree = docs.Tree((search.MARKETING.out / f'{name}.html').read_text())
    return re.sub(r' ([,.])', r'\1', docs.clean(docs.plain(next(node for node in docs.walk(tree.root) if node.tag == 'body'))))


def check_iphone_needs_invitation():
    pages = [page for site in (search.MARKETING, search.DOCS) for page in search.list_pages(site)]
    for page in pages:
        if re.search(r'iPhone', page.description) and re.search(r'\b(install|download|free|set up receptor|setting up receptor)\b', page.description, re.I):
            assert 'invitation' in page.description, f'{page.source}: say that the iPhone app needs an invitation'
    for copy in search.MARKETING.out.glob('*.md'):
        text = copy.read_text()
        if re.search(r'(install|download).{0,20}iPhone', text, re.I):
            assert 'invitation' in text, copy


def check_client_sentence():
    source, words = (search.MARKETING.out / 'index.html').read_text(), read_words('index')
    assert '<h1>Let your AI use your phone.</h1>' in source and words.count('MCP') == 1
    clients = docs.Tree((SITE / 'src/partials/clients.html').read_text()).root
    listed = [docs.clean(docs.plain(node)) for node in docs.walk(clients) if node.tag == 'th' and node.attrs.get('scope') == 'row']
    assert listed[:-1] == ['Claude', 'ChatGPT', 'Claude Code'] and listed[-1] == 'Another AI app'
    sentence = 'Claude, ChatGPT, Claude Code and any other AI app that supports MCP connectors'
    assert sentence in words and sentence in read_words('install')


def read_links(path):
    return {node.attrs['href'] for node in docs.walk(docs.Tree(path.read_text()).root) if node.tag == 'a' and node.attrs.get('href')}


def check_ai_guides():
    app_steps = (SITE.parent / 'apps/android/core/src/test/kotlin/receptor/core/connect/ConnectClientTest.kt').read_text()
    command = 'claude mcp add --transport http phone --scope user https://mcp.receptor.sh/mcp'
    assert command in app_steps and command in (search.DOCS.out / 'claude-code.html').read_text(), 'The guide and the phone show different Claude Code commands'
    assert 'id="clients"' in (search.DOCS.out / 'connections.html').read_text()
    for name, app in AI_GUIDES.items():
        source = search.DOCS.out / f'{name}.html'
        assert f'<h1>Connect {app} to your phone</h1>' in source.read_text()
        assert 'https://mcp.receptor.sh/mcp' in source.read_text() and f'{app} should list what it can access.' in source.read_text()
        assert {'/connect', '/iphone', '/permissions', '/troubleshooting', '/connections#reconnect'} <= read_links(source), source
        assert f'/{name}' in read_links(search.DOCS.source.parent / 'partials/clients.html')
        assert f'https://docs.receptor.sh/{name}' in read_links(search.MARKETING.out / 'install.html')
        assert 'choose one or more phones to connect' in source.read_text()
    connectors = 'https://claude.ai/customize/connectors'
    claude, chatgpt = ((search.DOCS.out / f'{name}.html').read_text() for name in ('claude', 'chatgpt'))
    assert connectors in read_links(search.DOCS.out / 'claude.html') and connectors in read_links(search.DOCS.out / 'connections.html')
    assert 'A free Claude account can have one custom connector' in claude and 'Team or Enterprise plan' in claude
    assert 'Type @ in the message box and select Receptor' in chatgpt and 'only admins and owners can create it' in chatgpt


def check_https_is_remembered():
    for site in (search.MARKETING, search.DOCS):
        every_page = re.split(r'\n(?=\S)', (site.out / '_headers').read_text())[0].splitlines()
        assert every_page[0] == '/*'
        assert [line.strip() for line in every_page if 'strict-transport' in line.lower()] == ['Strict-Transport-Security: max-age=63072000'], site.out


def check_scripts_stay_blocked():
    headers = (SITE / 'src/assets/_headers').read_text()
    assert "default-src 'none'" in headers and "script-src 'self';" in headers


for site in (search.MARKETING, search.DOCS):
    check_pages(site)
    check_sitemap(site)
    check_icons(site)
    check_security_contact(site)
check_robots()
check_dates_need_full_history()
check_marketing_text()
check_iphone_needs_invitation()
check_client_sentence()
check_ai_guides()
check_https_is_remembered()
check_scripts_stay_blocked()
print('Search and link preview checks passed')
