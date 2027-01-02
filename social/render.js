// Gera as imagens das redes: node social/render.js 2027-01 PASTA
const { chromium } = require('playwright'), path = require('path');
(async () => {
  const [mes, out] = process.argv.slice(2), b = await chromium.launch({ args: ['--allow-file-access-from-files'] }), p = await b.newPage({ viewport: { width: 1080, height: 1350 } });
  p.on('requestfailed', (r) => console.log('faltou', r.url())); await p.goto('file://' + path.join(__dirname, mes + '.html')); await p.evaluate(() => document.fonts.ready);
  for (const s of await p.$$('.s, .v')) await s.screenshot({ path: path.join(out, await s.getAttribute('id') + '.png'), omitBackground: true });
  await b.close();
})();
