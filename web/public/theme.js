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
})();
