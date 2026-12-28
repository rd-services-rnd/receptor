#!/usr/bin/env python3
import html
import json
import re
from pathlib import Path
from urllib.parse import quote

ROOT = Path(__file__).resolve().parent
OUT = ROOT / 'dist'
SETTINGS = ROOT / 'src/check-prompts.json'
GRADLE_PROPERTIES = ROOT.parent / 'apps/android/gradle.properties'
CHATS = {'Ask Claude': 'https://claude.ai/new?q=', 'Ask ChatGPT': 'https://chatgpt.com/?q='}
PLACEHOLDER = '{{check-prompt}}'
SETUP_PLACEHOLDER = '{{setup-prompt}}'


def get_repository():
    name = re.search(r'^receptor\.repository=(\S+)$', GRADLE_PROPERTIES.read_text(), re.M)
    if not name:
        raise ValueError('gradle.properties has no receptor.repository')
    return 'https://github.com/' + name[1]


def build_prompt(settings, page, source_is_public, repository):
    parts = settings['pages'][page]
    source = [parts['source'].format(repository=repository)] if source_is_public else []
    return ' '.join([parts['task'], *source, settings['ending'], parts['finish']])


def build_block(settings, page, source_is_public, repository):
    parts = settings['pages'][page]
    prompt = build_prompt(settings, page, source_is_public, repository)
    links = '\n'.join(
        f'<a class="button outlined compact" href="{html.escape(address + quote(prompt, safe=""))}" target="_blank" rel="noopener noreferrer" data-copies-prompt>{label}</a>'
        for label, address in CHATS.items()
    )
    answer = parts['answerWithSource'].format(repository=repository) if source_is_public else parts['answer']
    return f'''<aside class="check-prompt" aria-labelledby="check">
<h2 id="check">{parts['heading']}</h2>
<p>{answer}</p>
<div class="check-actions">
{links}
<button class="button outlined compact" type="button" data-copy-prompt data-copied="Copied. Paste it into any AI." hidden>Copy prompt</button>
</div>
<p class="small" role="status" data-prompt-status></p>
<details><summary>See what it asks</summary><p data-prompt>{html.escape(prompt, quote=False)}</p></details>
<script src="/check-prompt.js" defer></script>
</aside>'''


def get_setup_prompt(settings):
    blocks = re.findall(r'^```text\n(.*?)^```$', (ROOT.parent / settings['setup']['guide']).read_text(), re.M | re.S)
    if len(blocks) != 1:
        raise ValueError('The self-hosting guide needs one setup prompt')
    return blocks[0].strip()


def build_setup_block(settings, repository):
    parts = settings['setup']
    prompt = get_setup_prompt(settings)
    return f'''<aside class="check-prompt" aria-labelledby="run-it-yourself">
<h2 id="run-it-yourself">{parts['heading']}</h2>
<p>{parts['answer'].format(repository=repository)}</p>
<p>{parts['help'].format(repository=repository, guide=parts['guide'])}</p>
<div class="check-actions">
<button class="button outlined compact" type="button" data-copy-prompt data-copied="Copied. Paste it into Claude Code, Codex or a similar app." hidden>Copy setup prompt</button>
</div>
<p class="small" role="status" data-prompt-status></p>
<details><summary>See the setup prompt</summary><p class="setup-prompt" data-prompt>{html.escape(prompt, quote=False)}</p></details>
</aside>'''


def main():
    settings = json.loads(SETTINGS.read_text())
    is_public = settings['sourceIsPublic']
    repository = get_repository()
    setup_page = OUT / (settings['setup']['page'] + '.html')
    setup_block = build_setup_block(settings, repository) if is_public else ''
    setup_page.write_text(setup_page.read_text().replace(SETUP_PLACEHOLDER, setup_block))
    for page in settings['pages']:
        path = OUT / (page + '.html')
        text = path.read_text()
        if text.count(PLACEHOLDER) != 1:
            raise ValueError(f'{path} needs one {PLACEHOLDER} line')
        path.write_text(text.replace(PLACEHOLDER, build_block(settings, page, is_public, repository)))


if __name__ == '__main__':
    main()
