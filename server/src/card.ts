import { publico, type Perfil } from "./perfil";

const esc = (s: string) => s.replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);
const br = (n: number, d = 0) => n.toLocaleString("pt-BR", { minimumFractionDigits: d, maximumFractionDigits: d });
export const PACOTE = "app.grid.drive";

/** A página do link compartilhado. O WhatsApp monta a prévia grande com og:image, og:title e og:description. */
export function pagina(origem: string, id: string, username: string, dados: Perfil, card: number | null) {
  const p = publico(id, username, dados); const c = p.cars[0]; const carro = c ? `${c.info.brand} ${c.info.model} ${c.info.year}`.trim() : "";
  const url = `${origem}/p/${username}`; const img = card ? `${origem}/v1/p/${username}/card.jpg?v=${card}` : `${origem}/og/pitdash.png`;
  const linha = [carro, `Nível ${p.level}`, "Piloto", "PITDASH"].filter(Boolean).join(" · ");
  const s = (c?.best ?? {})["0-100"]; const stat = (t: string, v: string, u: string) => `<div><dt>${t}</dt><dd>${v} <small>${u}</small></dd></div>`;
  const abrir = `intent://p/${username}#Intent;scheme=pitdash;package=${PACOTE};S.browser_fallback_url=${encodeURIComponent(origem + "/#baixar")};end`;
  const html = `<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><meta name="theme-color" content="#08090a">
<title>${esc(p.name)} (@${username}) no PITDASH</title><meta name="description" content="${esc(linha)}"><link rel="canonical" href="${url}"><link rel="icon" href="/favicon.svg">
<meta property="og:type" content="profile"><meta property="og:site_name" content="PITDASH"><meta property="og:locale" content="pt_BR"><meta property="og:url" content="${url}"><meta property="og:title" content="${esc(p.name)}"><meta property="og:description" content="${esc(linha)}">
<meta property="og:image" content="${img}"><meta property="og:image:type" content="image/${card ? "jpeg" : "png"}"><meta property="og:image:width" content="${card ? 1000 : 1200}"><meta property="og:image:height" content="${card ? 1000 : 630}"><meta property="og:image:alt" content="Card de piloto de ${esc(p.name)}"><meta name="twitter:card" content="summary_large_image">
<style>*{box-sizing:border-box}body{margin:0;min-height:100vh;display:grid;place-items:center;padding:28px 18px;background:radial-gradient(90% 60% at 50% 0,#0c3b38,#08090a 70%);color:#fff;font:16px/1.5 system-ui,Roboto,Arial,sans-serif}main{width:min(420px,100%);text-align:center}img{display:block;width:100%;border-radius:18px;box-shadow:0 20px 60px #000a}h1{font-size:1.7rem;line-height:1.2;margin:22px 0 2px;overflow-wrap:anywhere}p{margin:0;color:#b4bcc2}dl{display:flex;justify-content:space-between;margin:20px 0;text-align:left}dt{color:#b4bcc2;font-size:.85rem}dd{margin:0;font-size:1.35rem;font-weight:700}small{font-size:.8rem;font-weight:400;color:#b4bcc2}a.b{display:block;padding:15px;border-radius:10px;margin-top:12px;font-weight:700;text-decoration:none;background:#fff;color:#08090a}a.s{background:none;border:1.5px solid #fff6;color:#fff}</style></head>
<body><main>${card ? `<img src="${img}" width="1000" height="1000" alt="Card de piloto de ${esc(p.name)}">` : ""}<h1>${esc(p.name)}</h1><p>@${username}${carro ? ` · ${esc(carro)}` : ""}</p>
<dl>${stat("0 a 100", s ? br(s.seconds, 1) : "--", "s")}${stat("Máxima", c && c.topSpeed > 0 ? br(c.topSpeed) : "--", "km/h")}${stat("Rodados", br(p.totalKm), "km")}</dl>
<a class="b" href="${esc(abrir)}">Abrir no PITDASH</a><a class="b s" href="/">Conhecer o app</a></main></body></html>`;
  return new Response(html, { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "public, max-age=60", "x-robots-tag": "noindex", "x-content-type-options": "nosniff", "referrer-policy": "strict-origin-when-cross-origin", "content-security-policy": "default-src 'none'; img-src 'self'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'" } });
}
