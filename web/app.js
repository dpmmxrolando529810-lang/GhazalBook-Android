// 0.1s WebP Image Mode: auto-detects WebP support + web/pages/manifest.json
let webpManifest = null;
let supportsWebP = false;
(function checkWebP(){
  try {
    var c = document.createElement('canvas');
    if (c.toDataURL && c.toDataURL('image/webp').indexOf('data:image/webp') === 0) {
      supportsWebP = true;
    }
  } catch (e) {}
})();

// 2026 scheduler.yield() with cross-browser fallback for zero main-thread long tasks (60Hz-240Hz+)
function yieldToMain(){
  if (typeof globalThis !== 'undefined' && globalThis.scheduler && typeof globalThis.scheduler.yield === 'function') {
    return globalThis.scheduler.yield();
  }
  return new Promise(function(resolve){ setTimeout(resolve, 0); });
}

if ('serviceWorker' in navigator) { navigator.serviceWorker.register('./sw.js').catch(()=>{}); }
// Auto Dual-Engine PDF.js Loader: Modern v3 (iOS 13+/Android/Desktop) + Legacy v2.6.347 ES5 Fallback (iOS 11.3-12.x)
const isLegacyEngine = (typeof Promise === 'undefined' || typeof Promise.allSettled !== 'function' || typeof ResizeObserver === 'undefined');
const PDFJS_VER = isLegacyEngine ? '2.6.347' : '3.11.174';
const PDFJS_BASE = 'https://cdnjs.cloudflare.com/ajax/libs/pdf.js/' + PDFJS_VER;
const MAX_CACHE_PAGES = isLegacyEngine ? 6 : 24;
let pdfReadyPromise = null;
function ensurePdfJs(){
  if (window.pdfjsLib) return Promise.resolve(window.pdfjsLib);
  if (pdfReadyPromise) return pdfReadyPromise;
  pdfReadyPromise = new Promise(function(resolve, reject){
    var s = document.createElement('script');
    s.src = PDFJS_BASE + '/pdf.min.js';
    s.async = true;
    s.crossOrigin = 'anonymous';
    s.referrerPolicy = 'no-referrer';
    if (!isLegacyEngine) {
      s.integrity = 'sha512-q+4liFwdPC/bNdhUpZx6aXDx/h77yEQtn4I1slHydcbZK34nLaR3cAeYSJshoxIOq3mjEf7xJE8YWIUHMn+oCQ==';
    }
    s.onload = function(){
      window.pdfjsLib.GlobalWorkerOptions.workerSrc = PDFJS_BASE + '/pdf.worker.min.js';
      resolve(window.pdfjsLib);
    };
    s.onerror = function(){
      if (!isLegacyEngine) {
        var fb = document.createElement('script');
        fb.src = 'https://cdnjs.cloudflare.com/ajax/libs/pdf.js/2.6.347/pdf.min.js';
        fb.async = true;
        fb.onload = function(){
          window.pdfjsLib.GlobalWorkerOptions.workerSrc = 'https://cdnjs.cloudflare.com/ajax/libs/pdf.js/2.6.347/pdf.worker.min.js';
          resolve(window.pdfjsLib);
        };
        fb.onerror = reject;
        document.head.appendChild(fb);
      } else {
        reject(new Error('PDF.js load failed'));
      }
    };
    document.head.appendChild(s);
  });
  return pdfReadyPromise;
}
if (!supportsWebP) { ensurePdfJs().catch(function(){}); }

const MY_DIGITS = {'၀':'0','၁':'1','၂':'2','၃':'3','၄':'4','၅':'5','၆':'6','၇':'7','၈':'8','၉':'9'};
const ALPHA_ORDER = ["က","ခ","ဂ","စ","ဆ","ဇ","တ","ဒ","န","ပ","ဖ","ဗ/ဘ","မ","ယ","ရ/ရှ","လ","ဝ","ဟ","အ","အခြား"];
const SPECIAL = new Set(["ဒိုအာ","နောက်ဆက်တွဲ","လက်ရေးမူ"]);
const CHIP_DEFS = [
  {id:'__NUM__', label:'၁→၂၄၀'},
  {id:'__ALP__', label:'က→အ'},
  ...["က","ခ","ဂ","စ","ဆ","ဇ","တ","ဒ","န","ပ","ဖ","ဗ/ဘ","မ","ယ","ရ/ရှ","လ","ဝ","ဟ","အ","ဒိုအာ","နောက်ဆက်တွဲ","လက်ရေးမူ"]
    .map(function(c){ return {id:c, label:c}; })
];
let books=[], allItems=[], itemById=new Map(), currentTab='all', isAlpha=false, activeChip=null, paperMode=0, wakeLock=null, searchRaf=0, listRenderToken=0;
let pdfDocs={}, currentBook=null, currentPage=1, totalPages=1;
let chipsInitialized = false;

function isPureNum(s){ return /^[0-9၀-၉\s()\-.,]+$/.test(s) && /[0-9၀-၉]/.test(s); }
function isLikelyZawgyi(s){
  for (var i = 0; i < s.length; i++){
    var c = s.charCodeAt(i);
    if (c === 0x1033 || c === 0x1034 || (c >= 0x1060 && c <= 0x1097)) return true;
    var prev = i > 0 ? s.charCodeAt(i - 1) : 0;
    var prevCM = (prev >= 0x1000 && prev <= 0x102A) || (prev >= 0x103B && prev <= 0x103E);
    if (c === 0x1031 && !prevCM && i + 1 < s.length && s.charCodeAt(i + 1) >= 0x1000 && s.charCodeAt(i + 1) <= 0x102A) return true;
    if (c === 0x103B && !(prev >= 0x1000 && prev <= 0x1021) && i + 1 < s.length && s.charCodeAt(i + 1) >= 0x1000 && s.charCodeAt(i + 1) <= 0x1021) return true;
  }
  return false;
}
function zawgyiToUnicode(s){
  if (!isLikelyZawgyi(s)) return s;
  var out = '';
  for (var i = 0; i < s.length; i++){
    var c = s.charCodeAt(i);
    if (c === 0x1033) out += '\u102F';
    else if (c === 0x1034) out += '\u1030';
    else if (c === 0x1039) out += '\u103A';
    else if (c === 0x103A) out += '\u103B';
    else if (c === 0x103B || (c >= 0x107E && c <= 0x1084)) out += '\u103C';
    else if (c === 0x103C) out += '\u103D';
    else if (c === 0x103D || c === 0x1087) out += '\u103E';
    else if (c === 0x106A) out += '\u1009';
    else if (c === 0x106B) out += '\u100A';
    else if (c === 0x1088) out += '\u103E\u102F';
    else if (c === 0x1089) out += '\u103E\u1030';
    else if (c === 0x108A) out += '\u103D\u103E';
    else if (c === 0x108E) out += '\u102D\u1036';
    else if (c === 0x108F) out += '\u1014';
    else if (c === 0x1090) out += '\u101B';
    else if (c === 0x1094 || c === 0x1095) out += '\u1037';
    else out += s[i];
  }
  out = out.replace(/(\u103C)([\u1000-\u1021])/g, '$2$1');
  out = out.replace(/(\u1031)([\u1000-\u1021])([\u103B-\u103E]*)/g, '$2$3$1');
  return out;
}
function normalize(s){
  s = zawgyiToUnicode(String(s || ''));
  const pure = isPureNum(s);
  let out='';
  for (const ch of s.toLowerCase()){
    if (/[\s()\-_.,။၊/"'့း]/.test(ch)) continue;
    if (pure && MY_DIGITS[ch]) out += MY_DIGITS[ch];
    else if (!pure && ch==='၀') out += 'ဝ';
    else if (!pure && MY_DIGITS[ch]) out += MY_DIGITS[ch];
    else if (ch==='ဗ') out += 'ဘ';
    else if (ch==='ဋ'||ch==='ဌ') out += 'တ';
    else if (ch==='ဍ'||ch==='ဎ') out += 'ဒ';
    else if (ch==='ဏ') out += 'န';
    else if (ch==='ဠ') out += 'လ';
    else if (ch==='ဿ') out += 'သ';
    else out += ch;
  }
  return out;
}
function skeleton(s){ return [...normalize(s)].filter(c => (c>='က'&&c<='အ')||/[a-z0-9]/.test(c)).join(''); }
function letterGroup(t){
  const f = (t||'').trim()[0];
  if (!f) return "အခြား";
  if (f==='က') return "က"; if (f==='ခ') return "ခ"; if ('ဂဃင'.includes(f)) return "ဂ";
  if (f==='စ') return "စ"; if (f==='ဆ') return "ဆ"; if ('ဇဈ'.includes(f)) return "ဇ";
  if ('တထဋဌ'.includes(f)) return "တ"; if ('ဒဓဍဎ'.includes(f)) return "ဒ"; if ('နဏ'.includes(f)) return "န";
  if (f==='ပ') return "ပ"; if (f==='ဖ') return "ဖ"; if ('ဗဘ'.includes(f)) return "ဗ/ဘ";
  if (f==='မ') return "မ"; if (f==='ယ') return "ယ"; if (f==='ရ') return "ရ/ရှ";
  if ('လဠ'.includes(f)) return "လ"; if ('ဝ၀'.includes(f)) return "ဝ"; if ('ဟသ'.includes(f)) return "ဟ";
  if ('အဧဩဥဦဣဤ'.includes(f)) return "အ"; return "အခြား";
}

function prepareQuery(raw){
  const trimmed = String(raw || '').trim();
  const q = normalize(trimmed);
  const toks = trimmed.indexOf(' ') >= 0 ? trimmed.split(/\s+/).map(normalize).filter(Boolean) : [];
  const qs = [...q].filter(function(c){ return (c>='က'&&c<='အ')||/[a-z0-9]/.test(c); }).join('');
  return { q: q, toks: toks, qs: qs };
}
function scoreMatch(item, pq){
  const q = pq.q;
  if (!q) return 1;
  if (item.numStr===q) return 100;
  if (item.nTitle.startsWith(q)) return 90;
  if (item.nTitle.includes(q)) return 75;
  if (item.nSec.includes(q)) return 55;
  if (item.numStr.startsWith(q)||item.pageStr===q) return 45;
  const toks = pq.toks;
  if (toks.length>1 && toks.every(function(t){ return item.nTitle.includes(t) || item.nSec.includes(t); })) return 65;
  if (item.nBody) {
    if (item.nBody.includes(q)) return 38;
    if (toks.length>1 && toks.every(function(t){ return item.nBody.includes(t); })) return 34;
  }
  const qs = pq.qs;
  if (qs.length>=2 && item.skel.includes(qs)) return 30;
  if (qs.length>=3 && item.bodySkel && item.bodySkel.includes(qs)) return 26;
  return 0;
}

// Build chip buttons ONCE with delegated click listener; toggle .active in O(1) with zero DOM rebuilds
function renderChips(){
  const row = document.getElementById('chipsRow');
  const q = document.getElementById('searchInput').value.trim();
  if (!chipsInitialized) {
    chipsInitialized = true;
    row.innerHTML = CHIP_DEFS.map(function(c){
      return '<button class="chip" data-c="' + c.id + '">' + c.label + '</button>';
    }).join('');
    row.addEventListener('click', function(e){
      const btn = e.target.closest('.chip');
      if (!btn) return;
      const c = btn.dataset.c;
      document.getElementById('searchInput').value = '';
      if (c === '__NUM__') { isAlpha = false; activeChip = null; renderList(); }
      else if (c === '__ALP__') { isAlpha = true; activeChip = null; renderList(); }
      else if (isAlpha && !SPECIAL.has(c)) {
        activeChip = null; renderList();
        const el = document.getElementById('hdr_' + c);
        if (el) el.scrollIntoView({behavior:'smooth', block:'start'});
      } else {
        activeChip = (activeChip === c) ? null : c; renderList();
      }
      renderChips();
    });
  }
  const btns = row.children;
  for (var i = 0; i < btns.length; i++){
    const c = btns[i].dataset.c;
    let isAct = false;
    if (c === '__NUM__') isAct = (!isAlpha && !activeChip && !q);
    else if (c === '__ALP__') isAct = (isAlpha && !activeChip && !q);
    else isAct = (activeChip === c);
    btns[i].classList.toggle('active', isAct);
  }
}

function renderList(){
  const q = document.getElementById('searchInput').value.trim();
  let items = allItems.filter(it => currentTab==='all' || it.bookId===currentTab);
  const cont = document.getElementById('listContainer');
  if (q){
    var pq = prepareQuery(q); var scored = items.map(function(it){ return {it:it, s:scoreMatch(it,pq)}; }).filter(function(x){ return x.s>0; })
      .sort(function(a,b){ return b.s-a.s || a.it.bookOrd-b.it.bookOrd || a.it.number-b.it.number; });
    document.getElementById('countLabel').textContent = `စုစုပေါင်း ${scored.length} ပုဒ်`;
    if (!scored.length) cont.innerHTML = '<p class="empty-msg">ရှာဖွေမှုနှင့် ကိုက်ညီသော ဂဇလ်မတွေ့ပါ</p>';
    else paintChunks(cont, scored.map(function(x){ return cardHtml(x.it, x.s <= 40 ? extractBodySnippet(x.it.body, q) : ''); }));
  } else if (isAlpha && (!activeChip || !SPECIAL.has(activeChip))){
    const groups = {};
    items.forEach(it=>{ const g=letterGroup(it.title); (groups[g]=groups[g]||[]).push(it); });
    const chunks=[]; let total=0;
    for (const g of ALPHA_ORDER){
      if (!groups[g]) continue;
      groups[g].sort((a,b)=>a.bookOrd-b.bookOrd || a.number-b.number);
      total += groups[g].length;
      chunks.push(`<div class="hdr" id="hdr_${g}"><span>(${g})</span><span>${groups[g].length} ပုဒ်</span></div>`);
      for (const gi of groups[g]) chunks.push(cardHtml(gi));
    }
    document.getElementById('countLabel').textContent = `စုစုပေါင်း ${total} ပုဒ်`;
    paintChunks(cont, chunks);
  } else {
    items = items.filter(it=>{
      if (!activeChip) return true;
      if (SPECIAL.has(activeChip)) return it.section.includes(activeChip)||it.title.includes(activeChip);
      return letterGroup(it.title)===activeChip;
    }).sort((a,b)=>a.bookOrd-b.bookOrd || a.number-b.number);
    document.getElementById('countLabel').textContent = `စုစုပေါင်း ${items.length} ပုဒ်`;
    paintChunks(cont, items.map(cardHtml));
  }
}

function escapeHtml(s){
  return String(s == null ? '' : s)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}
function extractBodySnippet(body, raw){
  if (!body || !raw) return '';
  var cleaned = zawgyiToUnicode(String(raw).trim());
  var firstTok = cleaned.split(/\s+/)[0] || '';
  if (firstTok.length < 2) return '';
  var probe = firstTok.replace(/၀/g, 'ဝ');
  var idx = body.indexOf(probe);
  if (idx < 0 && probe.length >= 3) idx = body.indexOf(probe.slice(0, 3));
  if (idx < 0) return '';
  var st = Math.max(0, idx - 18);
  var en = Math.min(body.length, idx + probe.length + 34);
  return (st > 0 ? '…' : '') + body.slice(st, en).trim() + (en < body.length ? '…' : '');
}
function cardHtml(it, snip){
  if (!snip && it.html) return it.html;
  const meta = escapeHtml(it.bookTitle) + ' • စာမျက်နှာ ' + escapeHtml(it.bookPage) + (it.section ? ' • ' + escapeHtml(it.section) : '');
  const snHtml = snip ? '<div class="card-snippet">' + escapeHtml(snip) + '</div>' : '';
  return '<div class="card" data-id="' + escapeHtml(it.id) + '"><div class="badge">' + escapeHtml(it.number) + '</div><div class="card-body"><div class="card-title">' + escapeHtml(it.title) + '</div><div class="card-meta">' + meta + '</div>' + snHtml + '</div></div>';
}

// Progressive VSync-paced chunk painter (36 cards/frame) so EVERY frame stays <4ms (60Hz-240Hz+)
function paintChunks(cont, chunks){
  const token = ++listRenderToken;
  const CHUNK_SIZE = 36;
  if (chunks.length <= CHUNK_SIZE) { cont.innerHTML = chunks.join(''); return; }
  cont.innerHTML = chunks.slice(0, CHUNK_SIZE).join('');
  let idx = CHUNK_SIZE;
  function step(){
    if (token !== listRenderToken || idx >= chunks.length) return;
    const end = Math.min(idx + CHUNK_SIZE, chunks.length);
    cont.insertAdjacentHTML('beforeend', chunks.slice(idx, end).join(''));
    idx = end;
    if (idx < chunks.length) requestAnimationFrame(step);
  }
  requestAnimationFrame(step);
}

// WebP check initialized at top of app.js
const webpPreloadCache = new Map();
function webpPageUrl(bookId, num){
  const safeId = String(bookId).replace(/[^a-zA-Z0-9_-]/g, '');
  const n = Math.max(1, parseInt(num, 10) || 1);
  const s = String(n);
  const pad = s.length === 1 ? '00' + s : (s.length === 2 ? '0' + s : s);
  return './pages/' + safeId + '/' + pad + '.webp';
}
function preloadWebpPage(bookId, num){
  if (!webpManifest || !webpManifest[bookId] || num < 1 || num > webpManifest[bookId]) return;
  const key = bookId + '_' + num;
  if (webpPreloadCache.has(key)) return;
  const url = webpPageUrl(bookId, num);
  const im = new Image();
  im.decoding = 'async';
  im.src = url;
  if (im.decode) { im.decode().catch(function(){}); }
  if (webpPreloadCache.size >= 30) {
    webpPreloadCache.delete(webpPreloadCache.keys().next().value);
  }
  webpPreloadCache.set(key, im);
}

const pdfDocPromises = {};
function loadPdfDoc(book){
  if (pdfDocs[book.id]) return Promise.resolve(pdfDocs[book.id]);
  if (pdfDocPromises[book.id]) return pdfDocPromises[book.id];
  pdfDocPromises[book.id] = ensurePdfJs().then(function(lib){
    return lib.getDocument({
      url: './' + book.assetFile,
      disableRange: false,
      disableStream: true,
      disableAutoFetch: true,
      rangeChunkSize: 262144
    }).promise;
  }).then(function(doc){
    pdfDocs[book.id] = doc;
    return doc;
  }).catch(function(err){
    delete pdfDocPromises[book.id];
    throw err;
  });
  return pdfDocPromises[book.id];
}

async function openReader(bookId, pageNum, title){
  const book = books.find(function(b){ return b.id===bookId; });
  if (!book) return;
  currentBook = book; currentPage = pageNum;
  document.getElementById('readerTitle').textContent = title;
  document.getElementById('readerPane').classList.add('active');
  if (window.innerWidth < 768) document.getElementById('tocPane').style.display='none';
  if (supportsWebP && webpManifest && webpManifest[bookId]) {
    totalPages = webpManifest[bookId];
    renderPdfPage(currentPage);
    return;
  }
  if (!pdfDocs[bookId]){
    document.getElementById('readerSub').textContent = 'PDF ဖွင့်နေသည်...';
    await loadPdfDoc(book);
  }
  totalPages = pdfDocs[bookId].numPages;
  renderPdfPage(currentPage);
}

const renderedCache = new Map();
const inFlightRenders = new Map();
function rasterizePage(bookId, num){
  const key = bookId + '_' + num;
  if (renderedCache.has(key)) return Promise.resolve(renderedCache.get(key));
  if (inFlightRenders.has(key)) return inFlightRenders.get(key);
  const job = _doRasterizePage(bookId, num, key).finally(function(){ inFlightRenders.delete(key); });
  inFlightRenders.set(key, job);
  return job;
}
async function _doRasterizePage(bookId, num, key){
  const page = await pdfDocs[bookId].getPage(num);
  const dpr = isLegacyEngine ? Math.min(window.devicePixelRatio || 1.5, 2.0) : Math.min(window.devicePixelRatio || 2, 3.0);
  const vp = page.getViewport({ scale: (isLegacyEngine ? 1.5 : 2.0) * dpr });
  let url;
  if (!isLegacyEngine && typeof OffscreenCanvas !== 'undefined') {
    const oc = new OffscreenCanvas(Math.ceil(vp.width), Math.ceil(vp.height));
    await page.render({ canvasContext: oc.getContext('2d', { alpha: false }), viewport: vp }).promise;
    const blob = await oc.convertToBlob({ type: 'image/jpeg', quality: 0.96 });
    url = URL.createObjectURL(blob);
  } else {
    const c = document.createElement('canvas');
    c.width = vp.width; c.height = vp.height;
    await page.render({ canvasContext: c.getContext('2d', { alpha: false }), viewport: vp }).promise;
    url = await new Promise(function(res){ c.toBlob(function(b){ res(URL.createObjectURL(b)); }, 'image/jpeg', 0.90); });
  }
  if (renderedCache.size >= MAX_CACHE_PAGES) {
    const firstKey = renderedCache.keys().next().value;
    URL.revokeObjectURL(renderedCache.get(firstKey));
    renderedCache.delete(firstKey);
  }
  renderedCache.set(key, url);
  return url;
}

async function renderPdfPage(num){
  if (!currentBook) return;
  const bId = currentBook.id;
  const useWebP = !!(supportsWebP && webpManifest && webpManifest[bId]);
  if (!useWebP && !pdfDocs[bId]) return;
  currentPage = Math.max(1, Math.min(num, totalPages));
  document.getElementById('pageLabel').textContent = `${currentPage} / ${totalPages}`;
  document.getElementById('readerSub').textContent = `${currentBook.title} • စာမျက်နှာ ${currentPage} / ${totalPages}`;
  const img = document.getElementById('pdfImg');
  const wrap = document.getElementById('canvasWrap');
  if (wrap) wrap.scrollTop = 0;

  if (useWebP) {
    const url = webpPageUrl(bId, currentPage);
    img.decoding = 'async';
    try { img.fetchPriority = 'high'; } catch (_e) {}
    img.src = url;
    if (img.decode) { await img.decode().catch(function(){}); }
    if (currentBook && currentBook.id === bId) {
      img.style.display = 'block';
    }
    const runIdle = window.requestIdleCallback || function(cb){ return setTimeout(cb, 30); };
    runIdle(function(){
      preloadWebpPage(bId, currentPage + 1);
      preloadWebpPage(bId, currentPage - 1);
      preloadWebpPage(bId, currentPage + 2);
      preloadWebpPage(bId, currentPage - 2);
    });
    return;
  }

  const url = await rasterizePage(bId, currentPage);
  if (currentBook && currentBook.id === bId) {
    img.src = url;
    if (img.decode) { await img.decode().catch(function(){}); }
    img.style.display = 'block';
  }
  const runIdle = window.requestIdleCallback || function(cb){ return setTimeout(cb, 70); };
  runIdle(function(){
    if (currentPage < totalPages) rasterizePage(bId, currentPage + 1).catch(function(){});
    if (currentPage > 1) rasterizePage(bId, currentPage - 1).catch(function(){});
    if (!isLegacyEngine && currentPage + 1 < totalPages) rasterizePage(bId, currentPage + 2).catch(function(){});
  });
}

// VSync-coalesced GPU-composited touch swipe (locked to native 60Hz/90Hz/120Hz/144Hz/165Hz/240Hz+)
let touchStartX = 0, touchStartY = 0, swipeTracking = false, swipeRaf = 0, pendingDx = 0;
const wrapEl = document.getElementById('canvasWrap');
const pdfImgEl = document.getElementById('pdfImg');
pdfImgEl.addEventListener('transitionend', function(){
  if (!swipeTracking) pdfImgEl.classList.remove('swiping');
});
wrapEl.addEventListener('touchstart', function(e){
  if (e.touches.length === 1) {
    touchStartX = e.touches[0].clientX;
    touchStartY = e.touches[0].clientY;
    swipeTracking = true;
    pendingDx = 0;
    pdfImgEl.classList.add('swiping');
    pdfImgEl.style.transition = 'none';
  }
}, { passive: true });
wrapEl.addEventListener('touchmove', function(e){
  if (!swipeTracking || e.touches.length !== 1) return;
  const dx = e.touches[0].clientX - touchStartX;
  const dy = Math.abs(e.touches[0].clientY - touchStartY);
  if (Math.abs(dx) > 12 && Math.abs(dx) > dy * 1.2) {
    pendingDx = dx;
    if (!swipeRaf) {
      swipeRaf = requestAnimationFrame(function(){
        swipeRaf = 0;
        if (swipeTracking) {
          pdfImgEl.style.transform = 'translate3d(' + (pendingDx * 0.35).toFixed(1) + 'px,0,0)';
        }
      });
    }
  }
}, { passive: true });
wrapEl.addEventListener('touchend', function(e){
  if (!swipeTracking) return;
  swipeTracking = false;
  if (swipeRaf) { cancelAnimationFrame(swipeRaf); swipeRaf = 0; }
  pdfImgEl.style.transition = 'transform 160ms cubic-bezier(0.2,0.8,0.2,1)';
  pdfImgEl.style.transform = 'translate3d(0,0,0)';
  if (e.changedTouches.length !== 1) return;
  const dx = e.changedTouches[0].clientX - touchStartX;
  const dy = Math.abs(e.changedTouches[0].clientY - touchStartY);
  if (Math.abs(dx) > 55 && dy < 70) {
    if (dx < 0 && currentPage < totalPages) renderPdfPage(currentPage + 1);
    else if (dx > 0 && currentPage > 1) renderPdfPage(currentPage - 1);
  }
}, { passive: true });

document.getElementById('listContainer').addEventListener('click', e => {
  const card = e.target.closest('.card');
  if (!card) return;
  const it = itemById.get(card.dataset.id);
  if (it) openReader(it.bookId, it.pdfPage, `(${it.number}) ${it.title}`);
});
let searchTimer = null;
document.getElementById('searchInput').oninput = ()=>{
  activeChip=null;
  if (searchTimer) clearTimeout(searchTimer);
  searchTimer = setTimeout(()=>{
    if (searchRaf) cancelAnimationFrame(searchRaf);
    searchRaf = requestAnimationFrame(()=>{ renderChips(); renderList(); });
  }, 75);
};
document.querySelectorAll('.tab').forEach(t=>t.onclick=()=>{
  document.querySelectorAll('.tab').forEach(x=>x.classList.remove('active'));
  t.classList.add('active'); currentTab=t.dataset.tab; renderList();
});
document.getElementById('backBtn').onclick = ()=>{
  document.getElementById('readerPane').classList.remove('active');
  document.getElementById('tocPane').style.display='flex';
};
document.getElementById('prevBtn').onclick = ()=>renderPdfPage(currentPage-1);
document.getElementById('nextBtn').onclick = ()=>renderPdfPage(currentPage+1);
document.getElementById('themeBtn').onclick = ()=>{
  const dark = document.documentElement.getAttribute('data-theme')==='dark';
  document.documentElement.setAttribute('data-theme', dark?'light':'dark');
};
document.getElementById('paperBtn').onclick = ()=>{
  paperMode = (paperMode+1)%2;
  const w = document.getElementById('canvasWrap');
  w.className = 'canvas-wrap ' + (paperMode===1?'night':'');
};
document.getElementById('wakeBtn').onclick = async ()=>{
  if (!('wakeLock' in navigator)) return alert('ဤ Browser တွင် Screen Keep-Awake မပံ့ပိုးပါ');
  if (wakeLock){ await wakeLock.release(); wakeLock=null; document.getElementById('wakeBtn').style.opacity='0.5'; }
  else { wakeLock = await navigator.wakeLock.request('screen'); document.getElementById('wakeBtn').style.opacity='1'; }
};

fetch('./toc.json').then(function(r){ if(!r.ok) throw new Error('HTTP '+r.status); return r.json(); }).then(function(data){
  books = data.books;
  allItems = [];
  books.forEach(function(b, idx){
    b.items.forEach(function(it){
      var rec = Object.assign({}, it, {
        bookId:b.id, bookTitle:b.title, bookOrd:idx, numStr:String(it.number), pageStr:String(it.bookPage),
        nTitle:normalize(it.title), nSec:normalize(it.section||''), nBody:it.body?normalize(it.body):'', skel:skeleton(it.title), bodySkel:it.body?skeleton(it.body):''
      });
      allItems.push(rec);
    });
  });
  allItems.forEach(function(x){ x.html = cardHtml(x); itemById.set(x.id, x); });
  renderChips(); renderList();
  // Silently load & chunk-index ./body.json with scheduler.yield() so ZERO frames drop at 144Hz-240Hz+!
  fetch('./body.json').then(function(r){ return r.ok ? r.json() : null; }).then(async function(bmap){
    if (!bmap) return;
    for (var i = 0; i < allItems.length; i++){
      var x = allItems[i];
      var bt = bmap[x.id];
      if (bt) { x.body = bt; x.nBody = normalize(bt); x.bodySkel = skeleton(bt); }
      if ((i & 15) === 15) await yieldToMain();
    }
    if (document.getElementById('searchInput').value.trim()) renderList();
  }).catch(function(){});
  // Check 0.1s WebP Image Mode manifest first; fallback to PDF.js pre-warm only if WebP unavailable
  fetch('./pages/manifest.json').then(function(r){ return r.ok ? r.json() : null; }).then(function(m){
    if (m && supportsWebP) {
      webpManifest = m;
    } else {
      const warmIdle = window.requestIdleCallback || function(cb){ return setTimeout(cb, 400); };
      warmIdle(function(){
        books.forEach(function(b){ loadPdfDoc(b).catch(function(){}); });
      });
    }
  }).catch(function(){
    const warmIdle = window.requestIdleCallback || function(cb){ return setTimeout(cb, 400); };
    warmIdle(function(){
      books.forEach(function(b){ loadPdfDoc(b).catch(function(){}); });
    });
  });
});
