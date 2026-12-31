// Gera public/og/*.png e os ícones a partir do site já compilado. Uso: npm run build && node scripts/og.mjs (precisa do Playwright)
import { createRequire } from "node:module";
import { readFileSync, mkdirSync } from "node:fs";
const { chromium } = createRequire(import.meta.url)("playwright");
const raiz = new URL("../", import.meta.url).pathname; mkdirSync(raiz + "public/og", { recursive: true });
const b64 = (f) => readFileSync(raiz + f).toString("base64");
const fonte = `@font-face{font-family:Saira;src:url(data:font/woff2;base64,${b64("node_modules/@fontsource-variable/saira/files/saira-latin-standard-normal.woff2")});font-weight:100 900;font-stretch:50% 125%}*{margin:0;box-sizing:border-box}body{font-family:Saira;background:#08090a;color:#fff;overflow:hidden}`;
const logo = (h) => readFileSync(raiz + "dist/index.html", "utf8").match(/<svg[^>]*aria-label="PITDASH"[^>]*>.*?<\/svg>/s)[0].replace(/height="[\d.]+"/, `height="${h}"`).replace(/width="[\d.]+"/, `width="${h * 7.007}"`);
const nav = await chromium.launch(); const p = await nav.newPage({ viewport: { width: 1200, height: 630 } });
const tira = async (html, arq, w = 1200, h = 630) => { await p.setViewportSize({ width: w, height: h }); await p.setContent(`<style>${fonte}</style>${html}`); await p.evaluate(() => document.fonts.ready); await p.waitForTimeout(150); await p.screenshot({ path: raiz + "public/" + arq, omitBackground: true }); };
await tira(`<div style="position:absolute;left:64px;top:70px;width:470px">${logo(46)}<h1 style="font-size:68px;line-height:1.02;font-weight:800;font-stretch:112%;letter-spacing:-.015em;margin-top:74px">O painel do seu carro, do seu jeito</h1><p style="font-size:29px;color:#a3abb3;margin-top:28px;line-height:1.35">OBD2 no celular e na multimídia. Grátis.</p></div><img style="position:absolute;left:580px;top:128px;width:860px;border-radius:22px;border:10px solid #22262a;box-shadow:0 0 120px #00d5c080" src="data:image/webp;base64,${b64("public/media/abertura.webp")}">`, "og/pitdash.png");
const pagina = { conector: "o-que-e-obd2", luz: "codigos-de-falha", consumo: "como-calculamos-o-consumo", leitor: "como-escolher-leitor-obd2", instalar: "instalar-no-celular-e-na-multimidia" };
for (const [capa, id] of Object.entries(pagina)) { const h = readFileSync(`${raiz}dist/artigos/${id}.html`, "utf8"); const svg = h.match(/<svg class="capa"[^>]*>.*?<\/svg>/s)[0]; const t = h.match(/<h1[^>]*>(.*?)<\/h1>/s)[1];
  await tira(`<style>.capa{width:1200px;height:680px;position:absolute;top:${capa === "luz" ? -96 : -133}px}</style>${svg}<div style="position:absolute;left:0;right:0;bottom:0;height:216px;background:#08090a;padding:34px 60px;display:flex;gap:48px;align-items:center;justify-content:space-between"><h1 style="font-size:46px;line-height:1.1;font-weight:750;font-stretch:108%;max-width:760px">${t}</h1><div style="flex:none">${logo(34)}</div></div>`, `og/${capa}.png`); }
const ic = readFileSync(raiz + "public/favicon.svg", "utf8");
for (const t of [180, 512]) await tira(`<style>body{background:none}svg{width:${t}px;height:${t}px;display:block}</style>${t === 180 ? ic.replace('rx="24"', 'rx="0"') : ic}`, `icon-${t}.png`, t, t);
await nav.close();
