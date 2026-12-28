(() => {
  const carousel = document.querySelector('.home-example');
  if (!carousel) return;
  const stage = carousel.querySelector('.conversation-stage');
  const controls = carousel.querySelector('.conversation-controls');
  if (!stage || !controls) return;
  const slides = [...stage.children].filter(element => element.classList.contains('conversation'));
  const dots = [...controls.querySelectorAll('.conversation-dots > span')];
  const rotation = controls.querySelector('[data-rotation]');
  const previous = controls.querySelector('[data-previous]');
  const next = controls.querySelector('[data-next]');
  if (slides.length < 2 || dots.length !== slides.length || !rotation || !previous || !next) return;

  const motion = matchMedia('(prefers-reduced-motion: reduce)');
  const announcement = document.createElement('span');
  announcement.setAttribute('aria-live', 'polite');
  announcement.setAttribute('aria-atomic', 'true');
  announcement.className = 'conversation-announcement';
  carousel.append(announcement);
  let current = 0;
  let playing = !motion.matches;
  let visible = false;
  let hovering = false;
  let playThroughHover = false;
  let timer;
  let animation;
  let touch;
  let pointerChoice;

  function schedule() {
    clearTimeout(timer);
    rotation.setAttribute('aria-pressed', String(playing));
    rotation.setAttribute('aria-label', playing ? 'Pause examples' : 'Play examples');
    if (playing && visible && !document.hidden && (!hovering || playThroughHover)) {
      timer = setTimeout(() => show(current + 1, false), 8000);
    }
  }

  function show(index, manual) {
    if (manual) playing = false;
    if (animation) animation.cancel();
    slides[current].hidden = true;
    dots[current].removeAttribute('aria-current');
    current = (index + slides.length) % slides.length;
    slides[current].hidden = false;
    dots[current].setAttribute('aria-current', 'true');
    if (!motion.matches && slides[current].animate) {
      const easing = getComputedStyle(carousel).getPropertyValue('--ease').trim() || 'ease';
      animation = slides[current].animate([{ opacity: 0.65 }, { opacity: 1 }], { duration: 150, easing });
    }
    if (manual) announcement.textContent = [slides[current].getAttribute('aria-label'), slides[current].querySelector('.chat-question').textContent, slides[current].querySelector('.chat-answer p').textContent].join('. ');
    schedule();
  }

  rotation.addEventListener('pointerdown', () => { pointerChoice = !playing; });
  rotation.addEventListener('pointercancel', () => { pointerChoice = undefined; });
  rotation.addEventListener('click', event => {
    playing = event.detail && pointerChoice !== undefined ? pointerChoice : !playing;
    pointerChoice = undefined;
    playThroughHover = playing;
    schedule();
  });
  previous.addEventListener('click', () => show(current - 1, true));
  next.addEventListener('click', () => show(current + 1, true));
  carousel.addEventListener('focusin', () => { playing = false; schedule(); });
  carousel.addEventListener('pointerenter', event => {
    if (event.pointerType === 'mouse') { hovering = true; playThroughHover = false; schedule(); }
  });
  carousel.addEventListener('pointerleave', event => {
    if (event.pointerType === 'mouse') { hovering = false; playThroughHover = false; schedule(); }
  });
  carousel.addEventListener('keydown', event => {
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
    event.preventDefault();
    show(current + (event.key === 'ArrowRight' ? 1 : -1), true);
  });
  stage.addEventListener('touchstart', event => {
    touch = event.touches.length === 1 ? { x: event.touches[0].clientX, y: event.touches[0].clientY } : null;
  }, { passive: true });
  stage.addEventListener('touchmove', event => { if (event.touches.length !== 1) touch = null; }, { passive: true });
  stage.addEventListener('touchend', event => {
    if (!touch || event.touches.length || event.changedTouches.length !== 1) { touch = null; return; }
    const dx = event.changedTouches[0].clientX - touch.x;
    const dy = event.changedTouches[0].clientY - touch.y;
    touch = null;
    if (Math.abs(dx) >= 50 && Math.abs(dx) > Math.abs(dy) * 1.5) show(current + (dx < 0 ? 1 : -1), true);
  }, { passive: true });
  stage.addEventListener('touchcancel', () => { touch = null; }, { passive: true });
  document.addEventListener('visibilitychange', schedule);
  motion.addEventListener('change', () => {
    if (motion.matches) { playing = false; if (animation) animation.cancel(); }
    schedule();
  });
  if ('IntersectionObserver' in window) {
    new IntersectionObserver(entries => { visible = entries[0].isIntersecting; schedule(); }).observe(carousel);
  } else {
    visible = true;
  }
  controls.hidden = false;
  schedule();
})();
