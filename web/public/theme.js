// Runs before the first paint, so the page never flashes in the wrong theme or language.
(function () {
  var root = document.documentElement;
  var theme, lang;
  try {
    theme = localStorage.getItem('theme');
    lang = localStorage.getItem('lang');
  } catch {
    // Storage is blocked: use the defaults below.
  }
  if (theme !== 'light' && theme !== 'dark') {
    theme = matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  }
  root.dataset.theme = theme;
  root.lang = lang === 'si' || lang === 'ta' ? lang : 'en';

  // The names of the built files, put here by early-files.mjs. The development server has none.
  var early = null;
  if (!early) return;
  function ask(rel, file, as) {
    var link = document.createElement('link');
    link.rel = rel;
    link.href = '/' + file;
    if (as) link.as = as;
    if (as === 'fetch') link.crossOrigin = 'anonymous';
    document.head.append(link);
  }
  var path = location.pathname;
  var page =
    path === '/'
      ? 'home'
      : path === '/warnings'
        ? 'warnings'
        : /^\/warnings\/\d+$/.test(path)
          ? 'warning'
          : '';
  early[root.lang].concat(early[page] || []).forEach(function (file) {
    ask('modulepreload', file);
  });
  if (page === 'home') {
    // The home page then shows this same photo first: see photos.ts.
    var photo = early[theme][Math.floor(Math.random() * early[theme].length)];
    root.dataset.photo = photo[matchMedia('(max-width: 63.99rem)').matches ? 1 : 0];
    ask('preload', root.dataset.photo, 'image');
  } else if (page) {
    ask('preload', 'api/v1/reports', 'fetch');
  }
})();
