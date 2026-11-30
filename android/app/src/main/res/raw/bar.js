(function(){
  var W = window;
  if (W.__tfpp) { try { W.__tfpp.ensure(); W.__tfpp.hello(); } catch (e) {} return; }
  var api = {}; W.__tfpp = api;
  var BAD = /logo|favicon|sprite|placeholder|default[-_]?(img|image|thumb|og|photo)|no[-_]?(image|photo)|blank\.(png|jpe?g|gif)|1x1|spacer|pixel\.|avatar|apple-touch|\/icons?\/|og[-_]?image\.(png|jpe?g)|\/ads?\/|\.(svg|gif)(\?|#|$)/i;
  function post(type, extra) { var d = extra || {}; d.type = type; try { W.TFBar.post(JSON.stringify(d)); } catch (e) {} }
  function meta(n) { var e = document.querySelector('meta[property="' + n + '"],meta[name="' + n + '"],meta[itemprop="' + n + '"]'); return e ? String(e.getAttribute('content') || '').trim() : ''; }
  function abs(u) { try { return u ? new URL(String(u).replace(/&amp;/g, '&'), location.href).href : ''; } catch (e) { return ''; } }
  function key(u) { try { var x = new URL(u, location.href); return (x.hostname.replace(/^www\d?\./, '') + x.pathname.replace(/\/+$/, '')).toLowerCase(); } catch (e) { return ''; } }
  function best(ss) { var b = '', bw = -1; String(ss || '').split(',').forEach(function (p) { var t = p.trim().split(/\s+/); if (!t[0]) return; var w = parseFloat(t[1]) || 1; if (w > bw) { bw = w; b = t[0]; } }); return b; }
  function isHome() { var p = location.pathname.replace(/\/+$/, ''); return !p || /^\/(bn|en|bengali|bangla|home|index\.html?|latest|online)$/i.test(p); }
  var homeTitle = '', homeImg = '';
  if (isHome()) { homeTitle = (meta('og:title') || document.title || '').toLowerCase(); homeImg = abs(meta('og:image')); }

  /* the story on screen: headline, photos (main one first) and text. Meta tags left over from another page are not trusted. */
  function page() {
    var here = key(location.href), ogu = meta('og:url'), can = document.querySelector('link[rel="canonical"]');
    var canU = can ? abs(can.getAttribute('href')) : '';
    var stale = (ogu && key(ogu) !== here) || (canU && key(canU) !== here && key(canU).split('/').length > 1 && here.split('/').length > 1) ||
      (!isHome() && homeTitle && meta('og:title').toLowerCase() === homeTitle);
    var h1 = null, hs = document.querySelectorAll('h1,[itemprop="headline"]');
    for (var a = 0; a < hs.length; a++) { var el = hs[a]; if (el.closest && el.closest('#tfpp-host,header nav,footer,aside')) continue; var tx = String(el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim(); if (tx.length >= 12 && tx.length <= 300) { h1 = el; break; } }
    var title = (stale ? '' : (meta('og:title') || meta('twitter:title'))) || (h1 ? String(h1.innerText || h1.textContent).replace(/\s+/g, ' ').trim() : '') || document.title || '';
    var imgs = []; function push(u) { u = abs(u); if (u && imgs.indexOf(u) < 0 && /^https?:/.test(u) && !BAD.test(u) && u !== homeImg) imgs.push(u); }
    if (!stale) { push(meta('og:image')); push(meta('og:image:url')); push(meta('og:image:secure_url')); push(meta('twitter:image')); }
    var lds = document.querySelectorAll('script[type="application/ld+json"]');
    for (var b = 0; b < lds.length; b++) { try { (function walk(x) { if (!x) return; if (Array.isArray(x)) { x.forEach(walk); return; } if (typeof x !== 'object') return; if (x['@graph']) walk(x['@graph']); if (/Article|Posting|Report/i.test(String(x['@type'] || '')) && x.image) { (Array.isArray(x.image) ? x.image : [x.image]).forEach(function (i0) { push(typeof i0 === 'string' ? i0 : (i0 && (i0.url || i0.contentUrl)) || ''); }); } })(JSON.parse(lds[b].textContent)); } catch (e) { } }
    var root = null;
    if (h1) { var p0 = h1.parentElement; for (var d = 0; p0 && p0 !== document.body && d < 9; d++, p0 = p0.parentElement) { var ps0 = p0.querySelectorAll('p'), n = 0; for (var q = 0; q < ps0.length && n < 3; q++) if (String(ps0[q].innerText || ps0[q].textContent || '').trim().length > 60) n++; if (n >= 2) { root = p0; break; } } }
    if (!root) root = document.querySelector('article') || document.querySelector('[itemprop="articleBody"]') || document.querySelector('main') || document.body;
    function scan(scope, minW) {
      var ims = scope.querySelectorAll('img,picture source'), list = [];
      for (var e = 0; e < ims.length && e < 160; e++) {
        var im = ims[e]; if (im.closest && im.closest('#tfpp-host,header,footer,nav,aside,[class*="related"],[class*="logo"]')) continue;
        var u = im.tagName === 'SOURCE' ? best(im.getAttribute('srcset') || im.getAttribute('data-srcset')) : (best(im.getAttribute('srcset') || im.getAttribute('data-srcset')) || im.getAttribute('data-src') || im.getAttribute('data-lazy-src') || im.getAttribute('data-original') || im.currentSrc || im.src || '');
        if (!u || /^data:/.test(u)) continue;
        var w = im.tagName === 'IMG' ? (im.naturalWidth || parseInt(im.getAttribute('width') || '0', 10) || im.getBoundingClientRect().width) : 400;
        if (w && w < minW) continue;
        list.push({ u: u, k: (h1 && (h1.compareDocumentPosition(im) & 4) ? 0 : 1) * 1e6 + e });
      }
      list.sort(function (x, y) { return x.k - y.k; }).forEach(function (x) { push(x.u); });
    }
    scan(root, 220); if (imgs.length < 6) scan(document, 260);
    imgs = imgs.slice(0, 24);
    var ps = root.querySelectorAll('p'), txt = [];
    for (var j = 0; j < ps.length; j++) { var s = String(ps[j].innerText || ps[j].textContent || '').replace(/\s+/g, ' ').trim(); if (s.length > 40 && txt.indexOf(s) < 0) txt.push(s); }
    var link = location.href;
    if (!stale && canU && key(canU).split('/').length > 1 && (function () { try { return new URL(canU).hostname.replace(/^www\d?\./, '') === location.hostname.replace(/^www\d?\./, ''); } catch (e) { return false; } })()) link = canU;
    return { url: location.href, link: link, title: String(title).replace(/\s+/g, ' ').trim(), img: imgs[0] || '', imgs: imgs, desc: stale ? '' : (meta('og:description') || meta('description')), text: txt.join('\n').slice(0, 8000), site: location.hostname };
  }
  /* the site may still be drawing the story: wait a little (up to ~3 s) until a headline, a photo and text are on screen */
  function grab(cb) { var n = 0; (function go() { var p = page(); if ((!p.img || p.text.length < 150 || p.title.length < 12) && n < 7) { n++; setTimeout(go, 420); return; } cb(p); })(); }

  var host = document.createElement('div'); host.id = 'tfpp-host';
  host.setAttribute('style', 'all:initial;position:fixed;left:0;right:0;bottom:0;z-index:2147483647;pointer-events:none');
  var root = host.attachShadow ? host.attachShadow({ mode: 'open' }) : host;
  root.innerHTML = '<style>' +
    '*{box-sizing:border-box;font-family:system-ui,-apple-system,"Noto Sans Bengali",sans-serif;-webkit-tap-highlight-color:transparent}' +
    '.w{pointer-events:none;display:flex;flex-direction:column;align-items:center;padding:0 10px calc(10px + env(safe-area-inset-bottom))}' +
    '.bar{pointer-events:auto;display:flex;align-items:center;gap:5px;width:100%;max-width:460px;background:rgba(17,20,28,.94);color:#fff;border-radius:24px;padding:5px;box-shadow:0 6px 22px rgba(0,0,0,.3)}' +
    '.b{flex:1 1 0;min-width:0;height:38px;border:0;border-radius:19px;padding:0 8px;font-size:13px;font-weight:700;line-height:38px;background:#2b303b;color:#fff;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}' +
    '.b.pri{background:#E5391B}.b.on{background:#1e8e3e}.b:disabled{opacity:.6}.b.go{background:#fff;color:#111}' +
    '.m{flex:none;width:30px;height:38px;border:0;border-radius:19px;background:transparent;color:#aab;font-size:18px;line-height:1;padding:0}' +
    '.h{flex:1;font-size:13px;line-height:1.35;padding:4px 6px;color:#e8eaf0}' +
    '.fab{pointer-events:auto;align-self:flex-end;width:50px;height:50px;border-radius:50%;border:0;background:#E5391B;color:#fff;font-size:22px;box-shadow:0 6px 20px rgba(0,0,0,.35);position:relative}' +
    '.fab i{position:absolute;top:-4px;right:-4px;min-width:22px;height:22px;border-radius:11px;background:#fff;color:#111;font-style:normal;font-size:12px;font-weight:800;line-height:22px;padding:0 5px}' +
    '.t{pointer-events:none;align-self:center;margin-bottom:8px;background:rgba(17,20,28,.94);color:#fff;font-size:14px;padding:9px 14px;border-radius:12px;max-width:92%;text-align:center;opacity:0;transform:translateY(6px);transition:all .2s}' +
    '.t.s{opacity:1;transform:none}.x{display:none!important}' +
    '.ov{pointer-events:auto;position:fixed;left:0;right:0;bottom:0;height:var(--vh,100vh);background:#fff;color:#111;display:flex;flex-direction:column;z-index:5}' +
    '.ov .hd{padding:14px 16px 6px;font-size:16px;font-weight:800}.ov .sb{padding:0 16px 8px;font-size:13px;color:#666}' +
    '.ov .gr{flex:1;overflow:auto;display:grid;grid-template-columns:repeat(2,1fr);gap:8px;padding:8px 12px;align-content:start}' +
    '.ov .it{position:relative;aspect-ratio:4/3;border:4px solid transparent;border-radius:12px;padding:0;overflow:hidden;background:#eee}' +
    '.ov .it img{width:100%;height:100%;object-fit:cover;display:block}.ov .it.on{border-color:#E5391B}' +
    '.ov .it i{display:none;position:absolute;top:6px;right:6px;min-width:26px;height:26px;border-radius:13px;background:#E5391B;color:#fff;font-style:normal;font-size:14px;font-weight:800;line-height:26px;text-align:center}.ov .it.on i{display:block}' +
    '.ov .ft{display:flex;gap:8px;padding:10px 12px calc(10px + env(safe-area-inset-bottom));border-top:1px solid #eee}.ov .ft .b{height:46px;line-height:46px;padding:0 6px;font-size:14px}' +
    '</style><div class="w"><div class="t" id="t"></div>' +
    '<div class="bar" id="bar"><button class="m" id="min" aria-label="hide">&#x2304;</button><div class="h x" id="hint"></div>' +
    '<button class="b pri" id="add"></button><button class="b" id="pic"></button><button class="b go x" id="make"></button></div>' +
    '<button class="fab x" id="fab" aria-label="open">&#x2726;<i class="x" id="fn"></i></button></div><div id="ovh"></div>';
  function $(id) { return root.getElementById ? root.getElementById(id) : root.querySelector('#' + id); }
  var st = { n: 0, has: false, busy: false, min: false, sel: [] }, tt = 0, cur = null;
  function render() {
    var home = isHome();
    $('bar').classList.toggle('x', st.min); $('fab').classList.toggle('x', !st.min);
    $('hint').textContent = 'যে খবরটা চান সেটা খুলুন'; $('hint').classList.toggle('x', !home);
    $('add').classList.toggle('x', home); $('pic').classList.toggle('x', home);
    $('add').textContent = st.busy ? 'অপেক্ষা…' : (st.has ? '✓ যোগ হয়েছে' : '＋ খবর'); $('add').classList.toggle('on', st.has); $('add').disabled = st.busy;
    $('pic').textContent = '🖼 ছবি' + (st.sel.length ? ' ' + st.sel.length : '');
    $('make').textContent = '▶ ভিডিও (' + st.n + ')'; $('make').classList.toggle('x', !st.n);
    $('fn').textContent = st.n; $('fn').classList.toggle('x', !st.n);
  }
  function toast(m) { var e = $('t'); e.textContent = m; e.classList.add('s'); clearTimeout(tt); tt = setTimeout(function () { e.classList.remove('s'); }, 2200); }
  $('min').addEventListener('click', function () { st.min = true; render(); });
  $('fab').addEventListener('click', function () { st.min = false; render(); });
  $('add').addEventListener('click', function () {
    if (st.busy) return;
    if (st.has) { post('remove', { page: { link: page().link } }); return; }
    st.busy = true; render(); grab(function (p) { st.busy = false; render(); post('add', { page: p }); });
  });
  $('make').addEventListener('click', function () { post('make'); });
  /* photos: tap a photo to use it / drop it (the first one is the main photo) */
  $('pic').addEventListener('click', function () {
    if (st.busy) return; st.busy = true; render();
    grab(function (p) {
      st.busy = false; render(); cur = p;
      var sel = st.sel.slice();
      var ov = document.createElement('div'); ov.className = 'ov';
      ov.innerHTML = '<div class="hd">এই খবরের ছবি বাছুন</div><div class="sb">ছবিতে চাপলে যোগ হবে, আবার চাপলে সরে যাবে। কিছু না বাছলে অ্যাপ নিজে সেরা ছবি নেবে।</div><div class="gr"></div><div class="ft"><button class="b" id="oclr">সব সরান</button><button class="b pri" id="ook">ঠিক আছে</button></div>';
      var gr = ov.querySelector('.gr');
      function paint() { gr.querySelectorAll('.it').forEach(function (b) { var i = sel.indexOf(b.dataset.u); b.classList.toggle('on', i >= 0); b.querySelector('i').textContent = i >= 0 ? (i + 1) : ''; }); }
      (p.imgs.length ? p.imgs : []).forEach(function (u) {
        var b = document.createElement('button'); b.className = 'it'; b.dataset.u = u;
        var im = document.createElement('img'); im.referrerPolicy = 'no-referrer'; im.src = u; im.onerror = function () { b.style.display = 'none'; };
        var c = document.createElement('i'); b.appendChild(im); b.appendChild(c);
        b.addEventListener('click', function () { var i = sel.indexOf(u); if (i >= 0) sel.splice(i, 1); else sel.push(u); paint(); });
        gr.appendChild(b);
      });
      if (!p.imgs.length) gr.innerHTML = '<div style="grid-column:1/-1;padding:24px;color:#666">এই পাতায় ছবি পাওয়া যায়নি। অ্যাপের ঝুড়িতে গিয়ে ফোন থেকে নিজের ছবি দিতে পারবেন।</div>';
      ov.querySelector('#oclr').addEventListener('click', function () { sel = []; paint(); });
      ov.querySelector('#ook').addEventListener('click', function () { ov.remove(); st.sel = sel; render(); post('setsel', { page: p, sel: sel }); });
      $('ovh').appendChild(ov); paint();
    });
  });
  /* desktop-width pages are laid out ~980px wide and zoomed out: pin the bar to what is really on screen, at phone size */
  function fit() {
    var v = W.visualViewport; if (!v) return;
    var s = v.scale || 1, w = v.width * s;
    host.style.left = '0'; host.style.right = 'auto'; host.style.bottom = 'auto'; host.style.top = '0';
    host.style.width = w + 'px'; host.style.transformOrigin = '0 0';
    host.style.transform = 'translate(' + v.offsetLeft + 'px,' + (v.offsetTop + v.height) + 'px) scale(' + (1 / s) + ') translateY(-100%)';
    host.style.setProperty('--vh', (v.height * s) + 'px');
  }
  if (W.visualViewport) { W.visualViewport.addEventListener('resize', fit); W.visualViewport.addEventListener('scroll', fit); }
  api.set = function (o) { o = o || {}; if (o.n != null) st.n = +o.n || 0; if (o.has != null) st.has = !!o.has; if (o.sel) st.sel = o.sel; if (o.busy != null) st.busy = !!o.busy; render(); if (o.msg) toast(o.msg); };
  api.ensure = function () { if (document.body && !document.body.contains(host)) document.body.appendChild(host); };
  var last = '';
  api.hello = function () { last = location.href; post('hello', { page: { link: page().link } }); render(); };
  api.ensure(); fit(); render(); api.hello();
  setInterval(function () { api.ensure(); fit(); if (location.href !== last) { st.has = false; st.busy = false; st.sel = []; api.hello(); } }, 900);
})();
