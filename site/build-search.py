#!/usr/bin/env python3
import html
import importlib.util
import json
import re
import shutil
import subprocess
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import urljoin

ROOT = Path(__file__).resolve().parent
PLACEHOLDER = '{{search-head}}'
NOT_FOUND = '404'
UNLISTED = {NOT_FOUND, 'account/delete'}
MARKETING_ORDER = ('index', 'examples', 'pricing', 'install', 'hosted', 'security', 'privacy', 'terms')
OPEN_TO_EVERYONE = {'Android phone': 'Android 14 or later'}
CARD_WIDTH, CARD_HEIGHT = 1200, 630


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace('-', '_'), ROOT / f'{name}.py')
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


docs = load('build-docs')
REPOSITORY = load('build-prompts').get_repository()


@dataclass(frozen=True)
class Site:
    base: str
    name: str
    source: Path
    out: Path


@dataclass(frozen=True)
class Page:
    site: Site
    name: str
    title: str
    description: str

    @property
    def route(self):
        return '/' if self.name == 'index' else '/' + self.name

    @property
    def address(self):
        return self.site.base + self.route

    @property
    def source(self):
        return self.site.source / (self.name + '.html')

    @property
    def output(self):
        return self.site.out / (self.name + '.html')

    @property
    def card(self):
        return '/social/receptor.png' if self.site is MARKETING else f'/social/{self.name}.png'

    @property
    def card_title(self):
        return MARKETING_CARD_TITLE if self.site is MARKETING else self.title


MARKETING = Site('https://receptor.sh', 'Receptor', ROOT / 'src/pages', ROOT / 'dist')
DOCS = Site('https://docs.receptor.sh', 'Receptor docs', ROOT / 'src/docs', ROOT / 'dist-docs')
MARKETING_CARD_TITLE = re.search(r'<h1>(.*?)</h1>', (MARKETING.source / 'index.html').read_text())[1]


def list_pages(site):
    pages = []
    for source in sorted(site.source.rglob('*.html')):
        title, description = source.read_text().splitlines()[:2]
        name = source.relative_to(site.source).with_suffix('').as_posix()
        pages.append(Page(site, name, title.removeprefix('title: '), description.removeprefix('description: ')))
    return pages


def list_indexed_pages(site):
    pages = [page for page in list_pages(site) if page.name not in UNLISTED]
    return sorted(pages, key=lambda page: MARKETING_ORDER.index(page.name)) if site is MARKETING else pages


def run_git(folder, *arguments):
    return subprocess.run(['git', '-C', str(folder), *arguments], capture_output=True, text=True)


def has_full_history(folder):
    if not shutil.which('git'):
        return False
    shallow = run_git(folder, 'rev-parse', '--is-shallow-repository')
    return shallow.returncode == 0 and shallow.stdout.strip() == 'false'


def find_commit_date(source):
    return run_git(source.parent, 'log', '-1', '--format=%cs', '--', source.name).stdout.strip() or None


def find_page_dates(pages):
    if not has_full_history(ROOT):
        print('No full git history here, so the pages carry no dates')
        return {}
    return {page: find_commit_date(page.source) for page in pages}


def build_breadcrumbs(page, tree, heading):
    trail = [(page.site.name, page.site.base + '/')]
    for nav in docs.walk(tree.root):
        if nav.tag == 'nav' and nav.attrs.get('aria-label') == 'Breadcrumb':
            trail += [(docs.clean(docs.plain(link)), urljoin(page.address, link.attrs['href'])) for link in docs.walk(nav) if link.tag == 'a']
    trail.append((heading, page.address))
    return {
        '@type': 'BreadcrumbList',
        'itemListElement': [
            {'@type': 'ListItem', 'position': position, 'name': name, 'item': address}
            for position, (name, address) in enumerate(trail, 1)
        ],
    }


def build_organization():
    return {
        '@type': 'Organization',
        '@id': MARKETING.base + '/#organization',
        'name': 'Receptor',
        'url': MARKETING.base + '/',
        'logo': MARKETING.base + '/apple-touch-icon.png',
        'sameAs': [REPOSITORY],
    }


def build_app_description():
    return (f"Receptor connects your {' or '.join(OPEN_TO_EVERYONE)} to the AI you already use, "
            'so you can get answers and take action in Claude or ChatGPT on the web.')


def build_marketing_data():
    organization = build_organization()
    publisher = {'@id': organization['@id']}
    return [
        organization,
        {
            '@type': 'WebSite',
            '@id': MARKETING.base + '/#website',
            'name': 'Receptor',
            'url': MARKETING.base + '/',
            'inLanguage': 'en-GB',
            'publisher': publisher,
        },
        {
            '@type': 'SoftwareApplication',
            '@id': MARKETING.base + '/#app',
            'name': 'Receptor',
            'description': build_app_description(),
            'url': MARKETING.base + '/',
            'downloadUrl': MARKETING.base + '/install',
            'applicationCategory': 'UtilitiesApplication',
            'operatingSystem': ', '.join(OPEN_TO_EVERYONE.values()),
            'isAccessibleForFree': True,
            'offers': {'@type': 'Offer', 'price': '0', 'priceCurrency': 'USD'},
            'license': REPOSITORY + '/blob/main/LICENSE',
            'sameAs': [REPOSITORY],
            'publisher': publisher,
        },
    ]


def build_article(page, heading, date):
    article = {
        '@type': 'WebPage' if page.name == 'index' else 'TechArticle',
        'headline': heading,
        'description': page.description,
        'url': page.address,
        'image': page.site.base + page.card,
        'inLanguage': 'en-GB',
        'publisher': build_organization(),
    }
    return article | ({'dateModified': date} if date else {})


def build_structured_data(page, date):
    tree = docs.Tree(page.output.read_text())
    heading = docs.clean(docs.plain(next(node for node in docs.walk(tree.root) if node.tag == 'h1')))
    graph = [build_article(page, heading, date)] if page.site is DOCS else build_marketing_data()
    if page.name != 'index':
        graph.append(build_breadcrumbs(page, tree, heading))
    data = json.dumps({'@context': 'https://schema.org', '@graph': graph}, ensure_ascii=False, separators=(',', ':'))
    return '<script type="application/ld+json">' + data.replace('<', '\\u003c') + '</script>'


def build_preview(page):
    image, alt = page.site.base + page.card, f'{page.site.name}: {page.card_title}'
    properties = {
        'og:type': 'website' if page.site is MARKETING or page.name == 'index' else 'article',
        'og:site_name': page.site.name,
        'og:url': page.address,
        'og:title': page.title,
        'og:description': page.description,
        'og:image': image,
        'og:image:width': CARD_WIDTH,
        'og:image:height': CARD_HEIGHT,
        'og:image:alt': alt,
    }
    names = {
        'twitter:card': 'summary_large_image',
        'twitter:title': page.title,
        'twitter:description': page.description,
        'twitter:image': image,
        'twitter:image:alt': alt,
    }
    return [
        f'<meta {key}="{name}" content="{html.escape(str(value), quote=True)}">'
        for key, tags in (('property', properties), ('name', names))
        for name, value in tags.items()
    ]


def build_head(page, date):
    lines = ['<meta name="robots" content="noindex">'] if page.name in UNLISTED else []
    if page.name != NOT_FOUND:
        lines.append(f'<link rel="canonical" href="{page.address}">')
    if page.name not in UNLISTED:
        lines += [*build_preview(page), build_structured_data(page, date)]
    return '\n'.join(lines)


def write_heads(site, dates):
    for page in list_pages(site):
        text = page.output.read_text()
        if text.count(PLACEHOLDER) != 1:
            raise ValueError(f'{page.output} needs one {PLACEHOLDER} line')
        page.output.write_text(text.replace(PLACEHOLDER, build_head(page, dates.get(page))))


def build_sitemap(pages, dates):
    entries = []
    for page in pages:
        date = dates.get(page)
        entries.append(f'<url><loc>{page.address}</loc>' + (f'<lastmod>{date}</lastmod>' if date else '') + '</url>')
    return '\n'.join(['<?xml version="1.0" encoding="UTF-8"?>', '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">', *entries, '</urlset>', ''])


def build_robots(sitemaps):
    return '\n'.join([
        'User-agent: *',
        'Content-Signal: search=yes, ai-input=yes, ai-train=yes',
        'Allow: /',
        '',
        *(f'Sitemap: {site.base}/sitemap.xml' for site in sitemaps),
        '',
    ])


def main():
    for site, sitemaps in ((MARKETING, (MARKETING, DOCS)), (DOCS, (DOCS,))):
        pages = list_indexed_pages(site)
        dates = find_page_dates(pages)
        write_heads(site, dates)
        (site.out / 'sitemap.xml').write_text(build_sitemap(pages, dates))
        (site.out / 'robots.txt').write_text(build_robots(sitemaps))


if __name__ == '__main__':
    main()
