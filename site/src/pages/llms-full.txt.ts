import type { APIRoute } from "astro";
import { getCollection } from "astro:content";
import { emTexto } from "../data/artigo";
export const GET: APIRoute = async ({ site }) => new Response((await getCollection("artigos")).sort((a, b) => a.id.localeCompare(b.id)).map((a) => emTexto(a, site!)).join("\n---\n\n"));
