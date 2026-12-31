import type { APIRoute } from "astro";
import { getCollection } from "astro:content";
import { iso } from "../data/artigo";
/** Um arquivo só, com todas as páginas. Página ou artigo novo entra sozinho. */
const paginas = Object.keys(import.meta.glob(["./**/*.astro", "!./404.astro", "!./**/\\[*"])).map((p) => p.slice(1).replace(/\.astro$/, "").replace(/\/index$/, "") || "/");
export const GET: APIRoute = async ({ site }) => {
  const artigos = await getCollection("artigos"); const datas = artigos.map((a) => iso(a.data.atualizado)).sort();
  const lista: [string, string?][] = [...paginas.map((p): [string, string?] => [p, p === "/artigos" ? datas.at(-1) : undefined]), ...artigos.map((a): [string, string] => [`/artigos/${a.id}`, iso(a.data.atualizado)])];
  const urls = lista.sort(([a], [b]) => (a < b ? -1 : 1)).map(([p, d]) => `  <url><loc>${new URL(p, site)}</loc>${d ? `<lastmod>${d}</lastmod>` : ""}</url>`);
  return new Response(`<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n${urls.join("\n")}\n</urlset>\n`);
};
