import type { CollectionEntry } from "astro:content";
import { AUTOR } from "../config";
type Artigo = CollectionEntry<"artigos">;

export const iso = (x: Date) => x.toISOString().slice(0, 10);
export const quando = (x: Date) => x.toLocaleDateString("pt-BR", { day: "numeric", month: "long", year: "numeric", timeZone: "UTC" });
/** Só o texto que a pessoa lê, sem as marcas do Markdown. */
const limpo = (a: Artigo) => [a.body ?? "", ...a.data.perguntas.flatMap((q) => [q.p, q.r])].join(" ").replace(/\]\([^)]*\)/g, " ").replace(/[|#>*[\]_-]+/g, " ");
export const palavras = (a: Artigo) => limpo(a).split(/\s+/).filter(Boolean).length;
/** Leitura a 200 palavras por minuto. */
export const minutos = (a: Artigo) => Math.max(1, Math.round(palavras(a) / 200));

/** O artigo inteiro em texto, para assistentes e leitores que não precisam da página. */
export function emTexto(a: Artigo, site: URL): string {
  const d = a.data; const abs = (s: string) => s.replace(/\]\(\//g, `](${site.origin}/`);
  return [
    `# ${d.titulo}`, `> ${d.destaque}`,
    [`- Página: ${new URL(`/artigos/${a.id}`, site)}`, `- Autor: ${AUTOR.nome}, do PITDASH (${new URL(AUTOR.url, site)})`, `- Publicado: ${iso(d.data)}`, `- Última atualização: ${iso(d.atualizado)}`, `- Tempo de leitura: ${minutos(a)} min`, `- Para quem: ${d.para}`].join("\n"),
    `## Pontos principais\n\n${d.pontos.map((p) => `- ${p}`).join("\n")}`,
    abs((a.body ?? "").trim()),
    `## Perguntas frequentes\n\n${d.perguntas.map((q) => `### ${q.p}\n\n${q.r}`).join("\n\n")}`,
    `## Fontes\n\n${d.fontes.map((f) => `- [${f.nome}](${f.url})`).join("\n")}`,
  ].join("\n\n") + "\n";
}
