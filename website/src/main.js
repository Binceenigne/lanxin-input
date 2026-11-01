/* Static promotional experience. No input capture, analytics, model calls or Android bridge. */
const $ = (selector, parent = document) => parent.querySelector(selector);
const $$ = (selector, parent = document) => [...parent.querySelectorAll(selector)];
const reduced = window.matchMedia('(prefers-reduced-motion: reduce)');
const systemDark = window.matchMedia('(prefers-color-scheme: dark)');
let themeChoice = null, pagePalette = 'porcelain';
const sitePalettes = {
  rose: { light:['#f5eeee','#fffafa','#eedfe2','#483b43','#725f69','#85516a','#b28b9b','#e5d5da','#fffafa','245,238,238'], dark:['#30262c','#3d3037','#47363f','#f0e6eb','#c8adb9','#dba9c1','#bc92a6','#604a55','#30262c','48,38,44'] },
  sage: { light:['#eef2ed','#fbfdf9','#e1e9df','#35483e','#58685e','#426651','#8ba08f','#d5dfd2','#fbfdf9','238,242,237'], dark:['#26342d','#2d3f34','#364b3e','#e3ede4','#b3c7b7','#a9d0b6','#91ad9b','#486251','#26342d','38,52,45'] }
};
function applyPagePalette() {
  const mode = document.documentElement.dataset.theme;
  const values = sitePalettes[pagePalette]?.[mode];
  const keys = ['bg','surface','soft','ink','muted','accent','accent-soft','border','inverse','nav'];
  keys.forEach((key,index) => {
    if (!values) document.documentElement.style.removeProperty('--'+key);
    else document.documentElement.style.setProperty('--'+key,key==='nav'?`rgba(${values[index]},.9)`:values[index]);
  });
  document.documentElement.style.setProperty('--stage',values?.[2] || (mode==='dark'?'#263647':'#e5eaf2'));
  $$('.palette-options button').forEach(button => { const selected = button.dataset.palette === pagePalette; button.classList.toggle('selected',selected); button.setAttribute('aria-pressed',String(selected)); });
}
try { themeChoice = localStorage.getItem('lanxin-site-theme'); } catch {}
function applyTheme(value) {
  const mode = value === 'dark' ? 'dark' : 'light';
  if(mode==='light'&&pagePalette==='ink')pagePalette='porcelain';
  document.documentElement.dataset.theme = mode;
  $('.theme-toggle').setAttribute('aria-label', mode === 'dark' ? '切换到浅色外观' : '切换到深色外观');
  $('.theme-toggle use').setAttribute('href', `assets/icons.svg#${mode === 'dark' ? 'sun' : 'moon'}`);
  $('meta[name="theme-color"]').content = mode === 'dark' ? '#202935' : '#eff1f5';
  applyPagePalette();
}
applyTheme(themeChoice || (systemDark.matches ? 'dark' : 'light'));
$('.theme-toggle').addEventListener('click', () => {
  themeChoice = document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark';
  applyTheme(themeChoice);
  try { localStorage.setItem('lanxin-site-theme', themeChoice); } catch {}
});
systemDark.addEventListener('change', event => { if (!themeChoice) applyTheme(event.matches ? 'dark' : 'light'); });

const mobileMenu = $('#mobile-menu');
const menuButton = $('.menu-toggle');
function closeMenu() { mobileMenu.hidden = true; menuButton.setAttribute('aria-expanded', 'false'); }
menuButton.addEventListener('click', () => {
  const open = menuButton.getAttribute('aria-expanded') !== 'true';
  menuButton.setAttribute('aria-expanded', String(open)); mobileMenu.hidden = !open;
});
$$('a', mobileMenu).forEach(link => link.addEventListener('click', closeMenu));
document.addEventListener('keydown', event => { if (event.key === 'Escape') closeMenu(); });
window.matchMedia('(min-width: 901px)').addEventListener('change', event => { if (event.matches) closeMenu(); });

const getDialog = $('#get-dialog');
$$('[data-get]').forEach(button => button.addEventListener('click', () => { closeMenu(); getDialog.showModal(); }));
$('.close-dialog').addEventListener('click', () => getDialog.close());
const imageDialog = $('#image-dialog');
$('.close-image').addEventListener('click', () => imageDialog.close());
[getDialog, imageDialog].forEach(dialog => {
  dialog.addEventListener('click', event => {
    if (event.target !== dialog) return;
    const rect = dialog.getBoundingClientRect();
    if (event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom) dialog.close();
  });
});

function activateTab(buttons, active) {
  buttons.forEach(button => {
    const selected = button === active;
    button.classList.toggle('active', selected);
    button.setAttribute('aria-selected', String(selected));
    button.tabIndex = selected ? 0 : -1;
  });
}
function wireTabKeys(buttons) {
  buttons.forEach((button, index) => button.addEventListener('keydown', event => {
    let next;
    if (event.key === 'ArrowRight' || event.key === 'ArrowDown') next = (index + 1) % buttons.length;
    if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') next = (index - 1 + buttons.length) % buttons.length;
    if (event.key === 'Home') next = 0;
    if (event.key === 'End') next = buttons.length - 1;
    if (next === undefined) return;
    event.preventDefault(); buttons[next].focus(); buttons[next].click();
  }));
}

const expressionExamples = {
  completion: { label: '留住正在发生的灵感', prefix: '想和你分享', suggestion: '今天的小确幸。', action: '接上这句' },
  spelling: { label: '结合当前音节、上下文与领域词', prefix: 'qian hou duan lian tiao', suggestion: '前后端联调', action: '用这个词' },
  prediction: { label: '选词之后，再往前想一点', prefix: '周五下午有空吗？', suggestion: '想约你喝杯咖啡。', action: '接上这句' }
};
const expressionTabs = $$('[data-expression]');
let expressionMode = 'completion', accepted = false;
function renderExpression(animate = false) {
  const example = expressionExamples[expressionMode];
  $('.effect-label').textContent = example.label;
  $('#sentence-prefix').textContent = example.prefix;
  $('#sentence-suggestion').textContent = example.suggestion;
  $('#sentence-suggestion').classList.toggle('accepted', accepted);
  $('.accept-suggestion').firstChild.textContent = accepted ? '再试一次' : example.action;
  $('#expression-panel').setAttribute('aria-labelledby', `mode-${expressionMode}`);
  $('.expression-sentence').classList.toggle('spelling-example', expressionMode === 'spelling');
  if (animate && window.gsap && !reduced.matches) gsap.fromTo('.expression-sentence', { y: 12, opacity: 0 }, { y: 0, opacity: 1, duration: .4, overwrite: true });
}
expressionTabs.forEach(button => button.addEventListener('click', () => {
  expressionMode = button.dataset.expression; accepted = false; activateTab(expressionTabs, button); renderExpression(true);
}));
$('.accept-suggestion').addEventListener('click', () => { accepted = !accepted; renderExpression(); });
wireTabKeys(expressionTabs);

const aiFeatures = [
  { title: '回复得体，心意不缺席。', text: '截取一段对话，让合适的回复先来到你面前。选中一句，再继续聊天。', image: 'ai-reply.png', alt: '蓝心原生回复面板', word: ['言之', '有物'] },
  { title: '把想法，写成想说的话。', text: '在独立指令栏里写下要求。选择先预览，或将生成内容直接流式写入当前输入框。', image: 'ai-write.png', alt: '蓝心原生写作指令栏', word: ['落笔', '生花'] },
  { title: '保留本意，表达更顺畅。', text: '选中一段文字，挑一个自己的润色情景。让表达更简洁、更得体，也更贴近你的语气。', image: 'ai-polish.png', alt: '蓝心原生润色情景面板', word: ['恰如', '其分'] },
  { title: '换一种语言，也表达准确。', text: '选择目标语言，在快捷翻译栏输入内容。将结果送回保存的光标位置，继续原来的对话。', image: 'ai-translate.png', alt: '蓝心原生快捷翻译面板', word: ['心意', '相通'] }
];
const aiTabs = $$('[data-ai]');
let activeAI = 0, aiTrigger = null;
function setAI(index, animate = true) {
  if (index === activeAI) return;
  activeAI = index;
  const feature = aiFeatures[index];
  activateTab(aiTabs, aiTabs[index]);
  $('#ai-panel').setAttribute('aria-labelledby', aiTabs[index].id);
  $('#ai-title').textContent = feature.title;
  $('#ai-description').textContent = feature.text;
  $('.assistant-word').replaceChildren(document.createTextNode(feature.word[0]), document.createElement('br'), Object.assign(document.createElement('span'), { textContent: feature.word[1] }));
  if (animate && window.gsap && !reduced.matches) {
    gsap.fromTo('.assistant-detail', { y: 13, opacity: 0 }, { y: 0, opacity: 1, duration: .45, overwrite: true });
    gsap.fromTo('.assistant-photo', { y: 28, opacity: .35 }, { y: 0, opacity: 1, duration: .65, ease: 'power3.out', overwrite: true });
  }
}
aiTabs.forEach((button, index) => button.addEventListener('click', () => {
  setAI(index);
  if (aiTrigger && window.scrollY >= aiTrigger.start - 30 && window.scrollY <= aiTrigger.end + 30) {
    const target = aiTrigger.start + (aiTrigger.end - aiTrigger.start) * (index + .15) / 4;
    window.scrollTo({ top: target, behavior: 'instant' });
  }
}));
wireTabKeys(aiTabs);

let texture = 'material', lookRevision = 0;
const paletteNames = { porcelain: '月白', rose: '初樱', sage: '竹青', ink: '墨夜' };
const textureNames = { jelly: 'Jelly', material: 'Material', glass: 'Glass', lan: 'Lan' };
async function updateLook() {
  const revision = ++lookRevision;
  const src = `assets/porcelain-${texture}.png`;
  const caption = `${textureNames[texture]} / 原生月白`;
  const alt = `月白配色与${textureNames[texture]}质感的真实原生键盘`;
  $$('.texture-options button').forEach(button => { const selected = button.dataset.texture === texture; button.classList.toggle('selected', selected); button.setAttribute('aria-pressed', String(selected)); });
  $('.studio-preview').setAttribute('aria-busy', 'true');
  $('#image-status').textContent = '正在切换外观…';
  try {
    const image = new Image(); image.src = src; await image.decode();
    if (revision !== lookRevision) return;
    const target = $('#studio-image'); target.src = src; target.alt = alt;
    $('#look-caption').textContent = caption;
    $('#image-status').textContent = '';
    if (window.gsap && !reduced.matches) gsap.fromTo(target, { opacity: .35 }, { opacity: 1, duration: .35, overwrite: true });
  } catch {
    if (revision !== lookRevision) return;
    $('#image-status').replaceChildren(document.createTextNode('暂时无法载入这个外观。'), Object.assign(document.createElement('button'), { type: 'button', className: 'text-link retry-look', textContent: '重试' }));
    $('.retry-look').addEventListener('click', updateLook);
  } finally { if (revision === lookRevision) $('.studio-preview').setAttribute('aria-busy', 'false'); }
}
$$('[data-texture]').forEach(button => button.addEventListener('click', () => { texture = button.dataset.texture; updateLook(); }));
$$('[data-palette]').forEach(button => button.addEventListener('click', () => { pagePalette = button.dataset.palette; if(pagePalette==='ink')applyTheme('dark');else applyPagePalette(); }));
$('.view-original').addEventListener('click', () => {
  $('#original-image').src = $('#studio-image').src;
  $('#original-image').alt = $('#studio-image').alt;
  $('#original-title').textContent = $('#look-caption').textContent + ' · 完整原图';
  imageDialog.showModal();
});

const deviceTabs = $$('[data-device]');
deviceTabs.forEach(button => button.addEventListener('click', () => {
  const hardware = button.dataset.device === 'hardware';
  activateTab(deviceTabs, button);
  $('#device-panel').classList.toggle('hardware', hardware);
  $('#device-panel').setAttribute('aria-labelledby', button.id);
  $('#device-image').src = `assets/${hardware ? 'peripheral-card' : 'tablet-split'}.png`;
  $('#device-image').alt = hardware ? '蓝心真实外设卡片候选预览' : '蓝心在大屏设备上的真实分离键盘';
  $('#device-caption').textContent = hardware ? '条形与卡片候选各自独立设置，支持数字选词、方向键翻页与 Shift 中英切换。' : '标准、单手、悬浮与分离布局，适应不同的持握方式。';
  if (window.gsap && !reduced.matches) gsap.fromTo('.device-screen', { opacity: .4, y: 15 }, { opacity: 1, y: 0, duration: .5, overwrite: true });
}));
wireTabKeys(deviceTabs);

const headerObserver = new IntersectionObserver(entries => { $('.site-header').classList.toggle('scrolled', !entries[0].isIntersecting); if(entries[0].isIntersecting)$$('.nav-links a').forEach(a=>a.removeAttribute('aria-current')); }, { rootMargin: '-80px 0px 0px 0px' });
headerObserver.observe($('.hero'));
const sectionObserver = new IntersectionObserver(entries => {
  entries.forEach(entry => { if (!entry.isIntersecting) return; $$('.nav-links a').forEach(a => { if (a.hash === '#' + entry.target.id) a.setAttribute('aria-current', 'location'); else a.removeAttribute('aria-current'); }); });
}, { rootMargin: '-15% 0px -60% 0px', threshold: 0 });
$$('section[id]').forEach(section => sectionObserver.observe(section));

document.documentElement.classList.add('is-ready');
if (window.gsap && window.ScrollTrigger) {
  gsap.registerPlugin(ScrollTrigger);
  const media = gsap.matchMedia();
  media.add('(prefers-reduced-motion: no-preference)', () => {
    gsap.from('.line-mask>span', { yPercent: 65, opacity:.3, duration: 1, ease: 'power4.out', stagger: .1 });
    gsap.from('.hero-kicker,.hero-description,.hero-actions', { y: 22, opacity: 0, duration: .8, ease: 'power3.out', stagger: .09, delay: .45 });
    gsap.from('.hero-visual', { y: 45, opacity: .35, duration: 1.25, ease: 'power3.out' });
    gsap.to('.keyboard-float', { y: 60, rotation: 4, ease: 'none', scrollTrigger: { trigger: '.hero', start: 'top top', end: 'bottom top', scrub: 1 } });
    gsap.to('.hero-orchid', { y: -50, rotation: 5, ease: 'none', scrollTrigger: { trigger: '.hero', start: 'top top', end: 'bottom top', scrub: 1.3 } });
    $$('.reveal').forEach(element => gsap.from(element, { y: 35, opacity: 0, duration: .9, ease: 'power3.out', scrollTrigger: { trigger: element, start: 'top 93%', once: true } }));
    gsap.from('.footer-wordmark', { y: 65, opacity: .2, ease: 'none', scrollTrigger: { trigger: '.site-footer', start: 'top bottom', end: 'bottom bottom', scrub: 1 } });
  });
  media.add('(min-width: 1024px) and (min-height: 700px) and (prefers-reduced-motion: no-preference)', () => {
    aiTrigger = ScrollTrigger.create({ trigger: '.assistant-section', start: 'top top', end: '+=190%', pin: '.assistant-pin', pinSpacing: true, invalidateOnRefresh: true, onUpdate: self => setAI(Math.min(3, Math.floor(self.progress * 4))) });
    return () => { aiTrigger = null; };
  });
  document.fonts.ready.then(() => ScrollTrigger.refresh());
  window.addEventListener('load', () => ScrollTrigger.refresh(), { once: true });
}
