import { defineCollection } from "astro:content";
import { glob } from "astro/loaders";
import { z } from "astro/zod";

const link = z.object({ nome: z.string(), url: z.url() });
const artigos = defineCollection({
  loader: glob({ pattern: "*.md", base: "./src/content/artigos" }),
  schema: z.object({
    titulo: z.string(),
    /** Título na aba e na busca. */
    seo: z.string().max(60),
    /** Descrição na busca. */
    resumo: z.string().min(90).max(160),
    /** O quadro logo abaixo da capa: responde sozinho à pergunta do artigo. */
    destaque: z.string().min(150).max(480),
    pontos: z.array(z.string()).min(3).max(5),
    para: z.string(),
    secao: z.string(),
    data: z.coerce.date(),
    atualizado: z.coerce.date(),
    capa: z.enum(["conector", "luz", "consumo", "leitor", "instalar"]),
    palavras: z.array(z.string()),
    /** Os assuntos do texto, ligados a uma página que os define. */
    sobre: z.array(link),
    passos: z.object({ nome: z.string(), itens: z.array(z.object({ nome: z.string(), texto: z.string() })) }).optional(),
    perguntas: z.array(z.object({ p: z.string(), r: z.string() })).min(3),
    fontes: z.array(link).min(2),
  }),
});
export const collections = { artigos };
