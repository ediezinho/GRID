import { defineConfig } from "astro/config";
import sitemap from "@astrojs/sitemap";
import { readdirSync, readFileSync } from "node:fs";

// A data de cada artigo vai para o mapa do site, para os buscadores saberem o que mudou.
const pasta = new URL("./src/content/artigos/", import.meta.url);
const datas = Object.fromEntries(readdirSync(pasta).map((f) => [`/artigos/${f.replace(/\.md$/, "")}`, readFileSync(new URL(f, pasta), "utf8").match(/^atualizado: (\S+)/m)?.[1]]));

// O endereço vem da publicação (SITE_URL). Quando houver um domínio próprio, é só trocar lá.
export default defineConfig({
  site: process.env.SITE_URL || "http://localhost:4321",
  trailingSlash: "never",
  build: { format: "file", inlineStylesheets: "never" },
  integrations: [sitemap({ filter: (p) => !p.endsWith("/404"), serialize: (i) => { const d = datas[new URL(i.url).pathname]; return d ? { ...i, lastmod: d } : i; } })],
  devToolbar: { enabled: false },
});
