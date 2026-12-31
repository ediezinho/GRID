import type { APIRoute } from "astro";
import { emJson, mapa } from "../data/entidades";
export const GET: APIRoute = async ({ site }) => new Response(JSON.stringify(emJson(await mapa(), site!), null, 2) + "\n");
