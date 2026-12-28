#!/usr/bin/env python3
import html
import json
import re
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import urljoin, urlsplit

BASE = 'https://docs.receptor.sh'
ROOT = Path(__file__).resolve().parent
OUT = ROOT / 'dist-docs'
VOID = {'area', 'base', 'br', 'col', 'embed', 'hr', 'img', 'input', 'link', 'meta', 'source', 'wbr'}


class Node:
    def __init__(self, tag='', attrs=(), parent=None):
        self.tag, self.attrs, self.parent = tag, dict(attrs), parent
        self.children = []


class Tree(HTMLParser):
    def __init__(self, source):
        super().__init__(convert_charrefs=True)
        self.root = Node()
        self.current = self.root
        self.source = source
        self.offsets = [0]
        for line in source.splitlines(keepends=True):
            self.offsets.append(self.offsets[-1] + len(line))
        self.positions = {}
        self.feed(source)

    def handle_starttag(self, tag, attrs):
        node = Node(tag, attrs, self.current)
        self.current.children.append(node)
        self.positions[id(node)] = self.offsets[self.getpos()[0] - 1] + self.getpos()[1]
        if tag not in VOID:
            self.current = node

    def handle_startendtag(self, tag, attrs):
        self.handle_starttag(tag, attrs)
        if tag not in VOID:
            self.current = self.current.parent

    def handle_endtag(self, tag):
        node = self.current
        while node.parent and node.tag != tag:
            node = node.parent
        if node.tag == tag:
            self.current = node.parent

    def handle_data(self, data):
        self.current.children.append(data)


def walk(node):
    if isinstance(node, str):
        return
    yield node
    for child in node.children:
        yield from walk(child)


def plain(node):
    if isinstance(node, str):
        return node
    return ' '.join(plain(c) for c in node.children)


def clean(text):
    return re.sub(r'\s+', ' ', text).strip()


def escape(text):
    return re.sub(r'([\\`*\[\]<>])', r'\\\1', text)


def inline(node, address):
    if isinstance(node, str):
        return escape(node)
    value = ''.join(inline(c, address) for c in node.children)
    if node.tag == 'code':
        raw = ''.join(plain(c) for c in node.children)
        fence = '`' * (max((len(x) for x in re.findall(r'`+', raw)), default=0) + 1)
        return fence + (' ' if raw.startswith('`') or raw.endswith('`') else '') + raw + (' ' if raw.startswith('`') or raw.endswith('`') else '') + fence
    if node.tag == 'a' and node.attrs.get('href'):
        url = urljoin(address, node.attrs['href'])
        return '[' + value.strip() + '](' + url.replace(' ', '%20').replace(')', '%29') + ')'
    if node.tag in ('strong', 'b'):
        return '**' + value + '**'
    if node.tag in ('em', 'i'):
        return '*' + value + '*'
    if node.tag == 'br':
        return '  \n'
    return value


def blocks(node, address, depth=0):
    result = []
    for child in node.children:
        if isinstance(child, str):
            if child.strip():
                result.append(escape(child.strip()))
            continue
        tag = child.tag
        if tag in ('script', 'style', 'nav', 'footer'):
            continue
        if tag in ('h1', 'h2', 'h3', 'h4', 'h5', 'h6'):
            result.append('#' * int(tag[1]) + ' ' + clean(inline(child, address)))
        elif tag == 'pre':
            raw = ''.join(plain(c) for c in child.children).strip('\n')
            fence = '`' * max(3, max((len(x) for x in re.findall(r'`+', raw)), default=0) + 1)
            result.append(fence + '\n' + raw + '\n' + fence)
        elif tag == 'blockquote':
            value = blocks(child, address)
            if value:
                result.append('\n'.join('> ' + line if line else '>' for line in value.splitlines()))
        elif tag in ('p', 'a'):
            value = clean(inline(child, address))
            if value:
                result.append(value)
        elif tag in ('ul', 'ol'):
            lines = []
            for number, item in enumerate((x for x in child.children if isinstance(x, Node) and x.tag == 'li'), 1):
                content = ''.join(inline(x, address) for x in item.children if isinstance(x, str) or x.tag not in ('ul', 'ol'))
                lines.append('  ' * depth + (f'{number}. ' if tag == 'ol' else '- ') + clean(content))
                for sub in item.children:
                    if isinstance(sub, Node) and sub.tag in ('ul', 'ol'):
                        wrapper = Node()
                        wrapper.children = [sub]
                        lines.append(blocks(wrapper, address, depth + 1))
            result.append('\n'.join(lines))
        elif tag == 'table':
            rows = [n for n in walk(child) if n.tag == 'tr']
            cells = [[clean(inline(c, address)).replace('|', '\\|') for c in row.children if isinstance(c, Node) and c.tag in ('th', 'td')] for row in rows]
            caption = next((clean(inline(n, address)) for n in child.children if isinstance(n, Node) and n.tag == 'caption'), '')
            if caption:
                result.append(caption)
            if cells:
                width = max(map(len, cells))
                cells = [row + [''] * (width - len(row)) for row in cells]
                result.append('\n'.join(['| ' + ' | '.join(cells[0]) + ' |', '| ' + ' | '.join(['---'] * width) + ' |'] + ['| ' + ' | '.join(row) + ' |' for row in cells[1:]]))
        else:
            value = blocks(child, address, depth)
            if value:
                result.append(value)
    return '\n\n'.join(result)


def build_text_links(name):
    return (f'<link rel="alternate" type="text/markdown" href="/{name}.md">\n'
            '<link rel="describedby" href="/llms.txt">\n')


def write_markdown_headers(out):
    with (out / '_headers').open('a') as headers:
        headers.write('\n/*.md\n  Content-Type: text/markdown; charset=utf-8\n')


def catalogue():
    commands = json.loads((ROOT.parent / 'protocol/commands.json').read_text())['commands']
    groups = {('android', 'ios'): 'Both platforms', ('android',): 'Android', ('ios',): 'iPhone', ('relay',): 'Relay'}
    collected = {key: {} for key in groups}
    for command in commands:
        key = tuple(sorted(command['platforms']))
        if key not in groups:
            raise ValueError('Unknown command platforms: ' + repr(key))
        name = command['name']
        collected[key].setdefault(name.split()[0], []).append(name)
    output = []
    for key, label in groups.items():
        output.append('<h3>' + label + '</h3><ul>')
        for names in collected[key].values():
            output.append('<li>' + ', '.join('<code>' + html.escape(name) + '</code>' for name in names) + '</li>')
        output.append('</ul>')
    return '\n'.join(output)


def main():
    nav = Tree((ROOT / 'src/partials/docs-nav.html').read_text())
    guides, breadcrumbs, group = [], {}, ''
    for node in walk(nav.root):
        if node.tag == 'span' and 'docs-nav-label' in node.attrs.get('class', '').split():
            group = clean(plain(node))
        if node.tag == 'a':
            href = node.attrs.get('href', '')
            url = urlsplit(href)
            if url.fragment:
                continue
            if not group or url.scheme or url.netloc or not href.startswith('/'):
                raise ValueError('Invalid documentation navigation: ' + href)
            if href in [item[0] for item in guides]:
                raise ValueError('Duplicate documentation route: ' + href)
            guides.append((href, group))
            parents = []
            item = node.parent.parent
            while item:
                if item.tag == 'li':
                    parent_link = next((child for child in item.children if isinstance(child, Node) and child.tag == 'a'), None)
                    if parent_link:
                        parents.insert(0, parent_link)
                item = item.parent
            if parents:
                breadcrumbs[href] = (parents, node)
    expected = {'/' if p.stem == 'index' else '/' + p.stem for p in OUT.glob('*.html') if p.stem != '404'}
    if {route for route, _ in guides} != expected:
        raise ValueError('Navigation and documentation pages differ: ' + repr(expected ^ {r for r, _ in guides}))
    index = ['# Receptor documentation', '', '> Guides to connecting and using Receptor.', '', '[Full documentation](https://docs.receptor.sh/llms-full.txt)']
    full, search, previous = [], [], None
    for route, group in guides:
        name = 'index' if route == '/' else route.lstrip('/')
        path = OUT / (name + '.html')
        source = path.read_text()
        if name == 'commands':
            if source.count('{{command-catalogue}}') != 1:
                raise ValueError('Expected command catalogue placeholder')
            source = source.replace('{{command-catalogue}}', catalogue())
        source = source.replace('</head>', build_text_links(name) + '</head>', 1)
        tree = Tree(source)
        mains = [n for n in walk(tree.root) if n.tag == 'main' and n.attrs.get('id') == 'content']
        if len(mains) != 1:
            raise ValueError('Expected one main content in ' + str(path))
        main_node = mains[0]
        headings = [n for n in walk(main_node) if n.tag in ('h1', 'h2', 'h3')]
        if not headings or headings[0].tag != 'h1':
            raise ValueError('Missing title in ' + str(path))
        ids = {n.attrs['id'] for n in walk(tree.root) if n.attrs.get('id')}
        edits = []
        for heading in headings:
            if heading.tag == 'h1' or heading.attrs.get('id'):
                continue
            slug = re.sub(r'[^a-z0-9]+', '-', clean(plain(heading)).lower()).strip('-') or 'section'
            candidate, number = slug, 2
            while candidate in ids:
                candidate, number = f'{slug}-{number}', number + 1
            ids.add(candidate)
            heading.attrs['id'] = candidate
            pos = tree.positions[id(heading)] + len(heading.tag) + 1
            edits.append((pos, f' id="{candidate}"'))
        for pos, value in reversed(edits):
            source = source[:pos] + value + source[pos:]
        title = clean(plain(headings[0]))
        description = next((n.attrs.get('content', '') for n in walk(tree.root) if n.tag == 'meta' and n.attrs.get('name') == 'description'), '')
        if not description:
            raise ValueError('Missing description in ' + str(path))
        markdown = blocks(main_node, BASE + route).strip() + '\n'
        (OUT / (name + '.md')).write_text(markdown)
        full.append(markdown.rstrip())
        if group != previous:
            index.extend(['', '## ' + group, ''])
            previous = group
        index.append(f'- [{title}]({BASE}/{name}.md): {description}')
        current = {'title': title, 'heading': '', 'url': route, 'text': '', 'group': group}
        search.append(current)
        page_start = len(search) - 1
        for node in walk(main_node):
            if node.tag in ('h2', 'h3'):
                current = {'title': title, 'heading': clean(plain(node)), 'url': route + '#' + node.attrs['id'], 'text': '', 'group': group}
                search.append(current)
            elif node.tag in ('p', 'li', 'tr', 'pre'):
                current['text'] += ' ' + clean(plain(node))
        for entry in search[page_start:]:
            entry['text'] = clean(entry['text'])
        sections = [heading for heading in headings if heading.tag == 'h2']
        if name != 'index' and len(sections) >= 4 and not any(n.tag == 'nav' for n in walk(main_node)):
            items = ''.join('<li><a href="#' + html.escape(h.attrs['id'], quote=True) + '">' + html.escape(clean(plain(h))) + '</a></li>' for h in sections)
            toc = '<details class="docs-contents"><summary>On this page</summary><nav aria-label="On this page"><ul>' + items + '</ul></nav></details>\n'
            rendered = Tree(source)
            first = next(n for n in walk(rendered.root) if n.tag == 'h2' and n.attrs.get('id') == sections[0].attrs['id'])
            position = rendered.positions[id(first)]
            source = source[:position] + toc + source[position:]
        if route in breadcrumbs:
            parents, current_link = breadcrumbs[route]
            crumbs = ''.join('<a href="' + html.escape(link.attrs['href'], quote=True) + '">' + html.escape(clean(plain(link))) + '</a> / ' for link in parents)
            breadcrumb = '<nav class="docs-breadcrumb" aria-label="Breadcrumb">' + crumbs + html.escape(clean(plain(current_link))) + '</nav>\n'
            rendered = Tree(source)
            content = next(n for n in walk(rendered.root) if n.tag == 'main' and n.attrs.get('id') == 'content')
            position = source.index('>', rendered.positions[id(content)]) + 1
            source = source[:position] + '\n' + breadcrumb + source[position:]
        path.write_text(source)
    write_markdown_headers(OUT)
    (OUT / 'llms.txt').write_text('\n'.join(index) + '\n')
    (OUT / 'llms-full.txt').write_text('\n\n---\n\n'.join(full) + '\n')
    (OUT / 'search-index.js').write_text('window.receptorDocs = ' + json.dumps(search, ensure_ascii=False, separators=(',', ':')).replace('<', '\\u003c') + ';\n')


if __name__ == '__main__':
    main()
