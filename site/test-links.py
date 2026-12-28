import importlib.util
import re
import sys
from pathlib import Path

SITE = Path(__file__).resolve().parent
LINK_STYLES = 'links.css'
SENTENCE_BLOCKS = {'p', 'li', 'td', 'th', 'dd', 'figcaption', 'blockquote'}
TABLE_CELLS = {'td', 'th'}
STANDALONE_CLASSES = {'link-onward', 'button'}
BUTTON_CLASSES = {'button', 'filled', 'outlined', 'tonal', 'compact'}
RULE = re.compile(r'([^{}]+)\{([^{}]*)\}')
LINK_SUBJECT = re.compile(r'(?:^|[\s>+~(])a(?![\w-])[^\s>+~]*$|\.link-[\w-]+[^\s>+~]*$')
LINK_ONLY_PROPERTIES = re.compile(r'(?:^|;)\s*(color|text-decoration[\w-]*|text-underline-[\w-]+)\s*:')

spec = importlib.util.spec_from_file_location('build_docs', SITE / 'build-docs.py')
builder = importlib.util.module_from_spec(spec)
spec.loader.exec_module(builder)


def list_ancestors(node):
    ancestors = []
    while node.parent:
        node = node.parent
        ancestors.append(node)
    return ancestors


def classes(node):
    return set(node.attrs.get('class', '').split())


def text_outside_links(node):
    if isinstance(node, str):
        return node
    if node.tag == 'a':
        return ''
    return ''.join(text_outside_links(child) for child in node.children)


def split_selectors(prelude):
    depth, start, selectors = 0, 0, []
    for position, character in enumerate(prelude):
        depth += {'(': 1, ')': -1}.get(character, 0)
        if character == ',' and depth == 0:
            selectors.append(prelude[start:position].strip())
            start = position + 1
    return selectors + [prelude[start:].strip()]


def is_link_selector(selector, link_classes):
    subject = re.split(r'[\s>+~]+', selector.strip())[-1]
    return bool(LINK_SUBJECT.search(selector) or link_classes & set(re.findall(r'\.([\w-]+)', subject)))


def list_style_errors(name, css, link_classes=frozenset()):
    if name == LINK_STYLES:
        return []
    errors = []
    for prelude, body in RULE.findall(css):
        for declared in LINK_ONLY_PROPERTIES.findall(body):
            if declared != 'color' or any(is_link_selector(selector, link_classes) for selector in split_selectors(prelude)):
                errors.append(f'{name}: "{prelude.strip()}" sets {declared}; link styles belong in {LINK_STYLES}')
    return errors


def find_link_error(link):
    ancestors = list_ancestors(link)
    tags = [node.tag for node in ancestors]
    if 'main' not in tags or 'nav' in tags:
        return None
    label = builder.clean(builder.plain(link)) or link.attrs.get('href')
    if any(node.tag in ('img', 'picture') for node in builder.walk(link)):
        return None
    block = next((node for node in ancestors if node.tag in SENTENCE_BLOCKS), None)
    words = text_outside_links(block) if block else ' '.join(child for child in link.parent.children if isinstance(child, str))
    is_alone = not re.search(r'\w', words)
    if classes(link) & STANDALONE_CLASSES:
        return None if is_alone else f'"{label}" is in a sentence, so it takes the underline and no class'
    if classes(link):
        return f'"{label}" has a class that is not a link treatment: {link.attrs["class"]}'
    if is_alone and (block is None or block.tag not in TABLE_CELLS):
        return f'"{label}" stands alone, so it needs link-onward or button'
    return None


def list_page_errors(name, source):
    tree = list(builder.walk(builder.Tree(source).root))
    errors = [find_link_error(node) for node in tree if node.tag == 'a']
    errors += [f'inline style on <{node.tag}>' for node in tree if 'text-decoration' in node.attrs.get('style', '')]
    errors += ['<style> or <u> on the page' for node in tree if node.tag in ('style', 'u')]
    return [f'{name}: {error}' for error in errors if error]


def list_link_classes(source):
    return {name for node in builder.walk(builder.Tree(source).root) if node.tag == 'a' for name in classes(node)} - BUTTON_CLASSES


def check_detectors():
    page = '<main><p>See <a href="/a">a guide</a>.</p>{}</main>'.format
    assert not list_page_errors('page', page(''))
    assert not list_page_errors('page', page('<table><tr><td><a href="/a">A guide</a></td></tr></table>'))
    assert not list_page_errors('page', page('<nav><ul><li><a href="/a">A guide</a></li></ul></nav>'))
    assert not list_page_errors('page', page('<p><a class="link-onward" href="/a">A guide</a></p>'))
    for broken in ('<p><a href="/a">A guide</a></p>', '<div><a href="/a">A guide</a></div>',
                   '<p>See <a class="link-onward" href="/a">a guide</a>.</p>', '<div>See <a class="link-onward" href="/a">a guide</a>.</div>', '<p>See <a class="plain" href="/a">a guide</a>.</p>',
                   '<p style="text-decoration: none">Text</p>', '<p><u>Text</u></p>'):
        assert list_page_errors('page', page(broken)), broken
    assert not list_style_errors('page.css', '.card a { padding: 4px } .card p { color: red }')
    for broken in ('.card a { text-decoration: none }', '.card a:hover { color: red }', '.x, .card a[href] { color: red }',
                   '@media (width > 1px) { .card { text-decoration-color: red } }', '.link-onward { color: red }'):
        assert list_style_errors('page.css', broken), broken
    assert list_style_errors('page.css', '.header .home:hover { color: red }', {'home'})
    assert not list_style_errors('page.css', '.home p { color: red }', {'home'})


check_detectors()
stylesheets = sorted((SITE / 'src/assets').glob('*.css'))
pages = sorted((SITE / 'dist').glob('*.html')) + sorted((SITE / 'dist-docs').glob('*.html'))
assert len(stylesheets) >= 6 and len(pages) >= 20, 'Too few stylesheets or pages: has a folder moved?'
link_classes = set().union(*(list_link_classes(path.read_text()) for path in pages))
errors = [error for path in stylesheets for error in list_style_errors(path.name, path.read_text(), link_classes)]
errors += [error for path in pages for error in list_page_errors(f'{path.parent.name}/{path.name}', path.read_text())]
errors += [f'{path.parent.name}/{path.name}: does not load {LINK_STYLES}' for path in pages if f'href="/{LINK_STYLES}"' not in path.read_text()]
if errors:
    sys.exit('\n'.join(errors))
print('Link style checks passed')
