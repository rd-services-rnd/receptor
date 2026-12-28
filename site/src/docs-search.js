(() => {
  const entries = window.receptorDocs;
  const dialog = document.querySelector('.docs-search');
  const open = document.querySelector('.docs-search-open');
  const input = document.querySelector('#docs-search-input');
  const results = document.querySelector('#docs-search-results');
  const status = document.querySelector('.docs-search-status');
  function updateNavigation() {
    const path = location.pathname.replace(/\/$/, '') || '/';
    const fragment = location.hash === '#search' ? '' : location.hash;
    for (const nav of document.querySelectorAll('.docs-sidebar nav, .docs-mobile nav')) {
      const links = [...nav.querySelectorAll('a')];
      const current = links.find(link => link.getAttribute('href') === path + fragment) || links.find(link => link.getAttribute('href') === path);
      links.forEach(link => link.removeAttribute('aria-current'));
      if (!current) continue;
      current.setAttribute('aria-current', fragment && current.hash ? 'location' : 'page');
      if (nav.closest('.docs-sidebar')) nav.scrollTop = current.offsetTop - nav.offsetTop - nav.clientHeight / 2;

    }
  }
  updateNavigation();
  window.addEventListener('hashchange', updateNavigation);
  document.querySelectorAll('.docs-mobile nav a').forEach(link => link.addEventListener('click', () => { link.closest('details').open = false; }));
  if (!Array.isArray(entries) || !dialog || typeof dialog.showModal !== 'function') return;

  const focusFragment = () => {
    if (!location.hash || location.hash === '#search') return;
    let id;
    try { id = decodeURIComponent(location.hash.slice(1)); } catch { return; }
    const target = document.getElementById(id);
    if (!target) return;
    if (!target.hasAttribute('tabindex')) target.setAttribute('tabindex', '-1');
    target.focus({ preventScroll: true });
  };
  window.addEventListener('hashchange', focusFragment);
  const shortcut = open.querySelector('kbd');
  shortcut.textContent = /Mac|iPhone|iPad/.test(navigator.platform) ? '⌘ K' : 'Ctrl K';
  open.hidden = false;
  let selected = -1;
  let previousFocus;
  const synonyms = { sms: 'texts', messages: 'texts', message: 'texts', automation: 'automations', ios: 'iphone', permission: 'permissions', terminal: 'commands', multiple: 'more than one', setup: 'set up', install: 'set up', phones: 'phone', two: 'more than one', download: 'install' };
  const synonym = term => Object.hasOwn(synonyms, term) ? synonyms[term] : '';
  const stopWords = new Set(['how', 'do', 'i', 'the', 'a', 'an', 'to', 'and', 'of', 'for', 'is', 'can', 'my', 'use', 'says']);
  const normalise = value => String(value || '').toLowerCase();
  const termsFor = query => {
    const terms = normalise(query).match(/[\p{L}\p{N}_-]+/gu) || [];
    return terms.filter(term => !stopWords.has(term) && !(term === 'app' && terms.includes('download')));
  };

  const fieldCache = new WeakMap();
  function words(value) {
    return normalise(value).match(/[\p{L}\p{N}_-]+/gu) || [];
  }
  function fieldWords(entry) {
    if (!fieldCache.has(entry)) fieldCache.set(entry, [entry.title, entry.heading, entry.group, entry.text].map(words));
    return fieldCache.get(entry);
  }
  function matchesWords(field, variant) {
    const parts = words(variant);
    return parts.length > 0 && field.some((word, index) => parts.every((part, offset) => field[index + offset]?.startsWith(part)));
  }
  function score(entry, terms) {
    const fields = fieldWords(entry);
    const variants = terms.map(term => [term, synonym(term)].filter(Boolean));
    let total = 0;
    for (const choices of variants) {
      let best = 0;
      for (const [index, weight] of [entry.heading ? 9 : 12, 15, 5, 2].entries()) {
        if (choices.some(choice => matchesWords(fields[index], choice))) best = Math.max(best, weight + 8);
      }
      if (!best) return 0;
      total += best;
    }
    const phrase = terms.join(' ');
    if (phrase && normalise(entry.heading) === phrase) total += 25;
    if (terms.length > 1 && matchesWords(fields[3], phrase)) total += 24;
    if (!entry.heading && variants.every(choices => choices.some(choice => matchesWords(fields[0], choice)))) total += 80;
    return total;
  }

  function select(index) {
    const options = results.querySelectorAll('[role="option"]');
    if (!options.length) return;
    selected = (index + options.length) % options.length;
    options.forEach((option, i) => option.setAttribute('aria-selected', String(i === selected)));
    input.setAttribute('aria-activedescendant', options[selected].id);
    options[selected].scrollIntoView({ block: 'nearest' });
  }

  function render() {
    const terms = termsFor(input.value);
    let matches = terms.length ? entries.map((entry, index) => ({ entry, index, score: score(entry, terms) })).filter(item => item.score).sort((a, b) => b.score - a.score || a.index - b.index) : entries.filter(entry => !entry.heading).slice(0, 6).map(entry => ({ entry }));
    if (terms.length) {
      const counts = new Map();
      matches = matches.filter(({ entry }) => { const page = entry.url.split('#')[0]; const count = counts.get(page) || 0; counts.set(page, count + 1); return count < 3; }).slice(0, 12);
    }
    results.replaceChildren();
    selected = -1;
    input.removeAttribute('aria-activedescendant');
    status.textContent = terms.length ? (matches.length ? `${matches.length} ${matches.length === 1 ? 'result' : 'results'}` : 'No results. Try different words.') : '';
    matches.forEach(({ entry }, index) => {
      if (typeof entry.url !== 'string' || !/^\/(?!\/)/.test(entry.url)) return;
      const item = document.createElement('li');
      item.id = `docs-result-${index}`;
      item.setAttribute('role', 'option');
      item.setAttribute('aria-selected', 'false');
      const link = document.createElement('a');
      link.href = entry.url;
      link.tabIndex = -1;
      const label = document.createElement('strong');
      label.textContent = entry.heading ? `${entry.title} › ${entry.heading}` : entry.title;
      const group = document.createElement('span');
      group.className = 'docs-result-group';
      group.textContent = entry.group || '';
      link.append(group, label);
      link.addEventListener('click', () => { document.querySelectorAll('.docs-mobile[open]').forEach(menu => { menu.open = false; }); previousFocus = null; dialog.close(); });
      item.append(link);
      results.append(item);
    });
    results.scrollTop = 0;
  }
  function show() {
    previousFocus = document.activeElement;
    dialog.showModal();
    input.value = '';
    render();
    input.focus();
  }
  open.addEventListener('click', show);
  function openFromHash() { if (location.hash === '#search' && !dialog.open) show(); }
  window.addEventListener('hashchange', openFromHash);
  document.addEventListener('click', event => { const link = event.target.closest('a[href]'); if (link && new URL(link.href).pathname === location.pathname && new URL(link.href).hash === '#search' && location.hash === '#search') { event.preventDefault(); if (!dialog.open) show(); } });
  openFromHash();
  document.querySelector('.docs-search-close').addEventListener('click', () => dialog.close());
  dialog.addEventListener('keydown', event => { if (event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); dialog.close(); } });
  dialog.addEventListener('cancel', event => { event.preventDefault(); dialog.close(); });
  dialog.addEventListener('close', () => { if (location.hash === '#search') history.replaceState(null, '', location.pathname + location.search); if (previousFocus && previousFocus.isConnected) previousFocus.focus(); });
  input.addEventListener('input', render);
  input.addEventListener('keydown', event => {
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault();
      select(selected < 0 ? (event.key === 'ArrowDown' ? 0 : -1) : selected + (event.key === 'ArrowDown' ? 1 : -1));
    } else if (event.key === 'Enter') {
      const links = results.querySelectorAll('a');
      if (links.length) { event.preventDefault(); links[selected < 0 ? 0 : selected].click(); }
    }
  });
  document.addEventListener('keydown', event => {
    if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k') {
      event.preventDefault();
      if (dialog.open) input.focus(); else show();
    }
  });
})();
