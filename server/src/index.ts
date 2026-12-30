/** Servidor do PITDASH: a API fica em /v1 e o resto é o site. Por enquanto a API só diz que está no ar. O app funciona inteiro sem ela. */
export default {
  async fetch(request, env): Promise<Response> {
    const { pathname } = new URL(request.url);
    if (!pathname.startsWith("/v1/")) return env.SITE.fetch(request);
    if (request.method === "GET" && pathname === "/v1/health") return Response.json({ ok: true, service: "pitdash" });
    return Response.json({ error: "not_found" }, { status: 404 });
  },
} satisfies ExportedHandler<Env>;
