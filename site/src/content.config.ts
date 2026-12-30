import { defineCollection } from "astro:content";
import { glob } from "astro/loaders";
import { z } from "astro/zod";

const artigos = defineCollection({
  loader: glob({ pattern: "*.md", base: "./src/content/artigos" }),
  schema: z.object({
    titulo: z.string(),
    resumo: z.string().max(170),
    data: z.coerce.date(),
    atualizado: z.coerce.date().optional(),
    capa: z.enum(["conector", "luz", "consumo", "leitor", "instalar"]),
    fontes: z.array(z.object({ nome: z.string(), url: z.url() })).default([]),
  }),
});
export const collections = { artigos };
