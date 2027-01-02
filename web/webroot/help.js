/* Traduction de l'aide NetBioDyn à partir du module JSON de la langue active. */
(function () {
  'use strict';
  function pick(langs, wanted) {
    var code = String(wanted || '').toLowerCase();
    for (var i = 0; i < langs.length; i++) {
      var lc = langs[i].code.toLowerCase();
      if (lc === code || lc.split('-')[0] === code.split('-')[0]) return langs[i];
    }
    return langs[0];
  }
  function load(url) { return fetch(url, { cache: 'no-store' }).then(function (r) { if (!r.ok) throw new Error(r.status); return r.json(); }); }
  load('langues/index.json').then(function (index) {
    var langs = index.languages || [];
    var saved = null;
    var core = true;
    try {
      saved = localStorage.getItem('netbiodynLanguage');
      core = localStorage.getItem('netbiodynLanguageCore') !== 'false';
    } catch (e) {}
    var entry = pick(langs, core ? (saved || navigator.language) : 'en-US');
    var sel = document.getElementById('help-language');
    if (sel) {
      sel.innerHTML = '';
      for (var i = 0; i < langs.length; i++) {
        var o = document.createElement('option');
        o.value = langs[i].code;
        o.textContent = langs[i].flag + ' ' + langs[i].label;
        sel.appendChild(o);
      }
      sel.value = entry.code;
      sel.onchange = function () {
        try { localStorage.setItem('netbiodynLanguage', sel.value); } catch (e) {}
        location.reload();
      };
    }
    return load('langues/' + entry.code + '.json');
  }).then(function (mod) {
    if (!mod || !mod.help) return;
    var help = mod.help;
    document.documentElement.setAttribute('lang', mod.code);
    document.documentElement.setAttribute('dir', 'ltr');
    if (help.title) document.title = help.title;
    var h1 = document.querySelector('header h1');
    var sub = document.querySelector('header p');
    if (h1 && help.heading) h1.textContent = help.heading;
    if (sub && help.subtitle) sub.textContent = help.subtitle;
    var nav = document.querySelector('nav');
    var main = document.querySelector('main');
    if (nav && help.nav) nav.innerHTML = help.nav;
    if (main && help.main) main.innerHTML = help.main;
  }).catch(function () {});
})();
