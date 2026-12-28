import importlib.util
import json
import re
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

SITE = Path(__file__).resolve().parent


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace('-', '_'), SITE / f'{name}.py')
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


prompts, docs = load('build-prompts'), load('build-docs')
settings = json.loads(prompts.SETTINGS.read_text())
repository = prompts.get_repository()
MOST_PROMPT_CHARACTERS = 1_500


def check_block(source, page, is_public):
    tree = list(docs.walk(docs.Tree(source).root))
    blocks = [node for node in tree if node.attrs.get('class') == 'check-prompt' and node.attrs.get('aria-labelledby') == 'check']
    assert len(blocks) == 1, f'{page}: expected one check prompt'
    block = list(docs.walk(blocks[0]))
    shown = next(docs.plain(node) for node in block if 'data-prompt' in node.attrs)
    links = [node.attrs['href'] for node in block if 'data-copies-prompt' in node.attrs]
    assert [urlsplit(link).hostname for link in links] == ['claude.ai', 'chatgpt.com'], page
    for link in links:
        assert parse_qs(urlsplit(link).query)['q'] == [shown], f'{page}: a link sends a different prompt from the one shown'
    assert f'https://receptor.sh/{page}' in shown, page
    assert len(shown) <= MOST_PROMPT_CHARACTERS, page
    assert (repository in shown) == is_public and any(node.attrs.get('href') == repository for node in block) == is_public, f'{page}: the prompt and sourceIsPublic disagree'


for page in settings['pages']:
    check_block((SITE / 'dist' / f'{page}.html').read_text(), page, settings['sourceIsPublic'])
    for is_public in (False, True):
        check_block(prompts.build_block(settings, page, is_public, repository), page, is_public)
is_public = settings['sourceIsPublic']
setup_page = (SITE / 'dist' / f"{settings['setup']['page']}.html").read_text()
assert ('id="run-it-yourself"' in setup_page) == is_public, 'the setup prompt and sourceIsPublic disagree'
if is_public:
    assert prompts.build_setup_block(settings, repository) in setup_page, 'the setup page shows a different setup prompt'
setup_block = list(docs.walk(docs.Tree(prompts.build_setup_block(settings, repository)).root))
setup_prompt = next(docs.plain(node) for node in setup_block if 'data-prompt' in node.attrs)
assert ' '.join(setup_prompt.split()) == ' '.join(prompts.get_setup_prompt(settings).split()), 'the page and the guide show different setup prompts'
guides = re.findall(re.escape(repository) + r'/blob/main/(\S+)', setup_prompt)
assert guides and all((SITE.parent / guide).is_file() for guide in guides), 'the setup prompt names a missing guide'
assert not (SITE / 'dist-docs/check-prompt.js').exists()
print('Check prompt checks passed')
