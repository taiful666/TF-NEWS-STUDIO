(function(){
  var BAD=/logo|favicon|sprite|placeholder|default[-_]?(img|image|thumb|og|photo)|no[-_]?(image|photo)|blank\.(png|jpe?g|gif)|1x1|spacer|pixel\.|avatar|apple-touch|\/icons?\/|og[-_]?image\.(png|jpe?g)|\/ads?\/|\.(svg|gif)(\?|#|$)/i;
  function m(n){var e=document.querySelector('meta[property="'+n+'"],meta[name="'+n+'"],meta[itemprop="'+n+'"]');return e?String(e.getAttribute('content')||'').trim():'';}
  function abs(u){try{return u?new URL(String(u).replace(/&amp;/g,'&'),location.href).href:'';}catch(e){return '';}}
  function key(u){try{var x=new URL(u,location.href);return (x.hostname.replace(/^www\d?\./,'')+x.pathname.replace(/\/+$/,'')).toLowerCase();}catch(e){return '';}}
  function best(ss){var b='',bw=-1;String(ss||'').split(',').forEach(function(p){var t=p.trim().split(/\s+/);if(!t[0])return;var w=parseFloat(t[1])||1;if(w>bw){bw=w;b=t[0];}});return b;}
  var here=key(location.href),ogu=m('og:url'),can=document.querySelector('link[rel="canonical"]');
  /* sites that change page without a reload keep the old page's meta tags: do not trust them then */
  var stale=(ogu&&key(ogu)!==here)||(can&&key(can.getAttribute('href'))!==here&&here.split('/').length>1&&key(can.getAttribute('href')).split('/').length>1);
  var h1=document.querySelector('h1');
  var t=(stale?'':(m('og:title')||m('twitter:title')))||(h1?h1.textContent:'')||document.title||'';
  var imgs=[];function push(u){u=abs(u);if(u&&imgs.indexOf(u)<0&&/^https?:/.test(u)&&!BAD.test(u))imgs.push(u);}
  if(!stale){push(m('og:image'));push(m('og:image:url'));push(m('og:image:secure_url'));push(m('twitter:image'));}
  var lds=document.querySelectorAll('script[type="application/ld+json"]');
  for(var a=0;a<lds.length;a++){try{(function walk(x){if(!x)return;if(Array.isArray(x)){x.forEach(walk);return;}if(typeof x!=='object')return;if(x['@graph'])walk(x['@graph']);if(/Article|Posting|Report/i.test(String(x['@type']||''))&&x.image){var i0=Array.isArray(x.image)?x.image[0]:x.image;push(typeof i0==='string'?i0:(i0&&(i0.url||i0.contentUrl))||'');}})(JSON.parse(lds[a].textContent));}catch(e){}}
  var root=null;
  if(h1){var p0=h1.parentElement;for(var d=0;p0&&p0!==document.body&&d<9;d++,p0=p0.parentElement){var ps0=p0.querySelectorAll('p'),n=0;for(var q=0;q<ps0.length&&n<3;q++)if(String(ps0[q].innerText||'').trim().length>60)n++;if(n>=2){root=p0;break;}}}
  if(!root)root=document.querySelector('article')||document.querySelector('[itemprop="articleBody"]')||document.querySelector('main')||document.body;
  var ims=(root||document).querySelectorAll('img,picture source'),list=[];
  for(var e=0;e<ims.length&&e<120;e++){var im=ims[e];if(im.closest&&im.closest('header,footer,nav,aside,[class*="related"],[class*="logo"]'))continue;
    var u=im.tagName==='SOURCE'?best(im.getAttribute('srcset')||im.getAttribute('data-srcset')):(best(im.getAttribute('srcset')||im.getAttribute('data-srcset'))||im.getAttribute('data-src')||im.getAttribute('data-lazy-src')||im.getAttribute('data-original')||im.currentSrc||im.src||'');
    if(!u||/^data:/.test(u))continue;var w=im.tagName==='IMG'?(im.naturalWidth||parseInt(im.getAttribute('width')||'0',10)||im.getBoundingClientRect().width):400;
    if(w&&w<220)continue;list.push({u:u,k:(h1&&(h1.compareDocumentPosition(im)&4)?0:1)*1e6+e});}
  list.sort(function(x,y){return x.k-y.k;}).forEach(function(x){push(x.u);});
  imgs=imgs.slice(0,10);
  var ps=root.querySelectorAll('p');var tx=[];
  for(var j=0;j<ps.length;j++){var s=String(ps[j].innerText||'').replace(/\s+/g,' ').trim();if(s.length>40&&tx.indexOf(s)<0)tx.push(s);}
  return JSON.stringify({url:location.href,title:String(t).replace(/\s+/g,' ').trim(),img:imgs[0]||'',imgs:imgs,desc:stale?'':(m('og:description')||m('description')),text:tx.join('\n').slice(0,8000),site:location.hostname});
})()
