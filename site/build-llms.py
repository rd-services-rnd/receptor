#!/usr/bin/env python3
import importlib.util
from pathlib import Path

ROOT = Path(__file__).resolve().parent
COPIED_PAGES = ('index', 'examples', 'install', 'security', 'pricing')
LEGAL_PAGES = ('privacy', 'terms')
SUMMARY = ('Receptor is a free, open-source app that lets AI assistants such as Claude and ChatGPT '
           'use your Android phone or iPhone, within limits you set.')


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace('-', '_'), ROOT / f'{name}.py')
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


docs, search = load('build-docs'), load('build-search')


def build_official_sources():
    return [
        'These are the real Receptor addresses:',
        '',
        f'- {search.MARKETING.base} is this website.',
        f'- {search.DOCS.base} has the guides.',
        '- https://mcp.receptor.sh is the hosted address your AI app connects to. It also has the dashboard.',
        f'- {search.REPOSITORY} has the source code.',
        f'- {search.REPOSITORY}/releases has the Android download.',
        '',
        "Any other site that offers a Receptor download isn't connected with this project. "
        "Receptor isn't on Google Play yet. "
        "The iPhone app is still by invitation while we test it, and there's no waiting list yet.",
    ]


def build_link(page):
    address = f'{page.site.base}/{page.name}.md' if page.name in COPIED_PAGES else page.address
    return f'- [{page.title}]({address}): {page.description}'


def build_index(pages):
    legal = [page for page in pages if page.name in LEGAL_PAGES]
    main_pages = [page for page in pages if page not in legal]
    return '\n'.join([
        '# Receptor', '', '> ' + SUMMARY, '',
        '## Official sources', '', *build_official_sources(), '',
        '## Pages', '', *map(build_link, main_pages), '',
        '## Documentation', '', f'- [Receptor documentation]({search.DOCS.base}/llms.txt): Guides to connecting and using Receptor.', '',
        '## Legal', '', *map(build_link, legal), '',
    ])


def has_text(node):
    return bool(docs.clean(docs.plain(node)))


def is_left_out_of_copies(node):
    if isinstance(node, str):
        return False
    return (
        node.tag == 'button'
        or 'data-copies-prompt' in node.attrs
        or node.attrs.get('aria-roledescription') == 'carousel'
        or (node.tag == 'details' and any('data-prompt' in child.attrs for child in docs.walk(node)))
        or (node.tag == 'a' and not has_text(node))
    )


def remove_controls(content):
    for node in docs.walk(content):
        node.children = [child for child in node.children if not is_left_out_of_copies(child)]


def write_copy(page):
    source = page.output.read_text()
    content = next(node for node in docs.walk(docs.Tree(source).root) if node.attrs.get('id') == 'content')
    remove_controls(content)
    page.output.with_suffix('.md').write_text(docs.blocks(content, page.address).strip() + '\n')
    page.output.write_text(source.replace('</head>', docs.build_text_links(page.name) + '</head>', 1))


def main():
    pages = search.list_indexed_pages(search.MARKETING)
    for page in pages:
        if page.name in COPIED_PAGES:
            write_copy(page)
    docs.write_markdown_headers(search.MARKETING.out)
    (search.MARKETING.out / 'llms.txt').write_text(build_index(pages))


if __name__ == '__main__':
    main()
