/** Servidor do PITDASH. Por enquanto só diz que está no ar. O app funciona inteiro sem ele. */
export default {
  async fetch(request): Promise<Response> {
    const { pathname } = new URL(request.url);
    if (request.method === "GET" && pathname === "/v1/health") return Response.json({ ok: true, service: "pitdash" });
    return Response.json({ error: "not_found" }, { status: 404 });
  },
} satisfies ExportedHandler<Env>;
