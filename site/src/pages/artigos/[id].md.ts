import type { APIRoute, GetStaticPaths } from "astro";
import { getCollection } from "astro:content";
import { emTexto } from "../../data/artigo";
export const getStaticPaths: GetStaticPaths = async () => (await getCollection("artigos")).map((artigo) => ({ params: { id: artigo.id }, props: { artigo } }));
export const GET: APIRoute = ({ props, site }) => new Response(emTexto(props.artigo, site!));
