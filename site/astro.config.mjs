import { defineConfig } from "astro/config";
import sitemap from "@astrojs/sitemap";
import { readdirSync, readFileSync } from "node:fs";

// A data de cada artigo vai para o mapa do site, para os buscadores saberem o que mudou.
const pasta = new URL("./src/content/artigos/", import.meta.url);
const datas = Object.fromEntries(readdirSync(pasta).map((f) => [`/artigos/${f.replace(/\.md$/, "")}`, readFileSync(new URL(f, pasta), "utf8").match(/^atualizado: (\S+)/m)?.[1]]));

// O endereço oficial do site. SITE_URL só serve para testar com outro.
export default defineConfig({
  site: process.env.SITE_URL || "https://pitdash.app",
  trailingSlash: "never",
  build: { format: "file", inlineStylesheets: "never" },
  integrations: [sitemap({ filter: (p) => !p.endsWith("/404"), serialize: (i) => { const d = datas[new URL(i.url).pathname]; return d ? { ...i, lastmod: d } : i; } })],
  devToolbar: { enabled: false },
  // A proteção do site só aceita scripts em arquivo, nunca embutidos na página.
  vite: { build: { assetsInlineLimit: 0 } },
});
