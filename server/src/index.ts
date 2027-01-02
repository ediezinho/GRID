import { pagina } from "./card";
import { abre, confere, Falha, google, opcoes, pede, quem } from "./entrar";
import { arruma, desmarca, marca, marcas, tira } from "./marcas";
import { limpa, publico, semFundo, type Perfil } from "./perfil";

/**
 * Servidor do PITDASH: a API fica em /v1, o card compartilhado em /p/usuario e o resto é o site.
 * O app funciona inteiro sem ele: a conta só guarda o perfil e abre o link do card.
 */
// Nativos do servidor, ainda fora dos tipos.
declare global { interface Uint8Array { toBase64(): string } interface Uint8ArrayConstructor { fromBase64(s: string): Uint8Array<ArrayBuffer> } }

export interface Vars extends Env {
  /** Segredos opcionais: cada um liga um jeito de entrar. Sem ele, o app nem mostra a opção. */
  GOOGLE_CLIENT_ID?: string; RESEND_API_KEY?: string; TWILIO_SID?: string; TWILIO_TOKEN?: string; TWILIO_VERIFY?: string;
  /** Só nos testes: apontam os serviços de fora para um servidor local. */
  MAIL_URL?: string; SMS_URL?: string; GOOGLE_CERTS_URL?: string;
}
type User = { id: string; username: string | null; data: string; public: number; listed: number; updated_at: number; photo: number | null; card: number | null; scene: number | null };
const COLS = "SELECT u.*, (SELECT at FROM media WHERE user_id = u.id AND kind = 'photo') AS photo, (SELECT at FROM media WHERE user_id = u.id AND kind = 'card') AS card, (SELECT at FROM media WHERE user_id = u.id AND kind = 'scene') AS scene FROM users u";
const RESERVADOS = new Set("admin administrador api app ajuda pitdash suporte oficial equipe contato sobre login entrar conta root null undefined eu piloto moderador google".split(" "));

const nome = (v: unknown) => {
  const s = typeof v === "string" ? v.trim().toLowerCase().replace(/^@/, "") : "";
  if (!/^[a-z0-9](?:[a-z0-9]|[._](?=[a-z0-9])){2,19}$/.test(s)) throw new Falha(400, "Use de 3 a 20 letras sem acento, números, ponto ou _");
  if (RESERVADOS.has(s)) throw new Falha(409, "Este nome de usuário não está disponível");
  return s;
};
async function corpo(req: Request): Promise<Record<string, unknown>> {
  const t = await bytes(req, 64_000);
  try { const v = JSON.parse(new TextDecoder().decode(t)); if (v && typeof v === "object") return v as Record<string, unknown>; } catch { /* cai no erro abaixo */ }
  throw new Falha(400, "Pedido inválido");
}
async function bytes(req: Request, max: number) {
  if (Number(req.headers.get("content-length") ?? 0) > max) throw new Falha(413, "Arquivo grande demais");
  const b = new Uint8Array(await req.arrayBuffer()); if (b.length > max) throw new Falha(413, "Arquivo grande demais"); return b;
}
const conta = async (env: Vars, id: string) => { const u = await env.DB.prepare(`${COLS} WHERE u.id = ?`).bind(id).first<User>(); if (!u) throw new Falha(401, "Entre de novo na sua conta"); return u; };
const visao = (u: User) => ({ id: u.id, username: u.username, public: !!u.public, listed: !!u.listed, photo: u.photo, card: u.card, scene: u.scene, updatedAt: u.updated_at, profile: limpa(JSON.parse(u.data)) });
const aberto = async (env: Vars, username: string) => {
  const u = /^[\w.]{3,20}$/.test(username) ? await env.DB.prepare(`${COLS} WHERE u.username = ? AND u.public = 1`).bind(username).first<User>() : null;
  if (!u?.username) throw new Falha(404, "Este card não existe ou foi fechado"); return { u, username: u.username, p: limpa(JSON.parse(u.data)) as Perfil };
};

/** A foto de fundo só aparece enquanto é o fundo escolhido. */
const fundo = (u: User, p: Perfil) => !!u.scene && p.back === "photo";
/** O que os outros veem de um card. */
const cartao = (u: User, username: string, p: Perfil, origem: string) => ({ profile: { ...publico(u.id, username, p), scene: fundo(u, p) ? `${origem}/v1/p/${username}/scene.jpg?v=${u.scene}` : null }, photo: u.photo ? `${origem}/v1/p/${username}/photo.jpg?v=${u.photo}` : null, updatedAt: u.updated_at });

async function api(req: Request, env: Vars, path: string[], origem: string): Promise<unknown> {
  const rota = `${req.method} ${path.join("/")}`; const now = Date.now();
  switch (rota) {
    case "GET health": return { ok: true, service: "pitdash" };
    case "GET auth/options": return opcoes(env);
    case "POST auth/code": return pede(env, req, await corpo(req));
    case "POST auth/verify": { const b = await corpo(req); const s = await abre(env, await confere(env, b), b.device); return { token: s.token, isNew: s.novo, user: visao(await conta(env, s.user)) }; }
    case "POST auth/google": { const b = await corpo(req); const g = await google(env, b.idToken); const s = await abre(env, g.logins, b.device, g.name); return { token: s.token, isNew: s.novo, user: visao(await conta(env, s.user)) }; }
  }
  if (path[0] === "p" && path[1] && req.method === "GET") {
    const { u, username, p } = await aberto(env, path[1]);
    if (path.length === 2) return cartao(u, username, p, origem);
    const kind = path[2] === "card.jpg" ? "card" : path[2] === "photo.jpg" ? "photo" : path[2] === "scene.jpg" && fundo(u, p) ? "scene" : null;
    const m = kind && path.length === 3 ? await env.DB.prepare("SELECT data FROM media WHERE user_id = ? AND kind = ?").bind(u.id, kind).first<{ data: string }>() : null;
    if (!m) throw new Falha(404, "Não encontrado");
    // Vale pouco tempo: quem fecha o card espera que a foto suma logo.
    return new Response(Uint8Array.fromBase64(m.data), { headers: { "content-type": "image/jpeg", "cache-control": "public, max-age=300", "x-content-type-options": "nosniff", "x-robots-tag": "noindex" } });
  }
  const eu = path[0] === "me" || path[0] === "auth" || path[0] === "names" || path[0] === "search" ? await quem(env, req) : null;
  if (!eu) throw new Falha(404, "Não encontrado");
  if (rota === "POST auth/logout") { await env.DB.prepare("DELETE FROM sessions WHERE hash = ?").bind(eu.hash).run(); return { ok: true }; }
  if (req.method === "GET" && path[0] === "names" && path.length === 2) {
    const n = nome(decodeURIComponent(path[1]!)); const o = await env.DB.prepare("SELECT id FROM users WHERE username = ?").bind(n).first<{ id: string }>(); return { username: n, free: !o || o.id === eu.id };
  }
  // Só quem tem conta procura, e só acha quem escolheu aparecer.
  if (rota === "GET search") {
    const q = (new URL(req.url).searchParams.get("q") ?? "").trim().toLowerCase().replace(/^@/, "");
    if (!/^[a-z0-9._]{2,20}$/.test(q)) throw new Falha(400, "Digite pelo menos 2 letras do nome de usuário");
    if (!(await env.BUSCA.limit({ key: eu.id })).success) throw new Falha(429, "Muitas buscas seguidas. Espere um minuto");
    const r = await env.DB.prepare(`${COLS} WHERE u.listed = 1 AND u.public = 1 AND u.username >= ?1 AND u.username < ?1 || '~' ORDER BY u.username LIMIT 20`).bind(q).all<User>();
    return { people: r.results.map((u) => cartao(u, u.username!, limpa(JSON.parse(u.data)), origem)) };
  }
  // Dono marcado no carro de um amigo.
  if (path[0] === "me" && path[1] === "tags") {
    const car = path[2] ?? "";
    if (req.method === "PUT" && path.length === 3) {
      if (!(await env.BUSCA.limit({ key: `marca:${eu.id}` })).success) throw new Falha(429, "Muitas marcações seguidas. Espere um minuto");
      const b = await corpo(req); await marca(env.DB, await conta(env, eu.id), car, b.username, now);
    } else if (req.method === "DELETE" && path.length === 3) await desmarca(env.DB, eu.id, car);
    else if (req.method === "DELETE" && path.length === 4) await tira(env.DB, eu.id, car, path[3]!);
    else if (req.method !== "GET" || path.length !== 2) throw new Falha(404, "Não encontrado");
    return marcas(env.DB, eu.id, origem);
  }
  switch (rota) {
    case "GET me": return visao(await conta(env, eu.id));
    case "PUT me": {
      const b = await corpo(req); const u = await conta(env, eu.id);
      const n = b.username === undefined ? u.username : nome(b.username); const novo = limpa(b.profile); if (semFundo(b.profile)) novo.back = limpa(JSON.parse(u.data)).back;
      const data = b.profile === undefined ? u.data : JSON.stringify(novo); // Aparecer na busca abre o card; fechar o card tira da busca.
      const pub = b.listed ? 1 : b.public === undefined ? u.public : b.public ? 1 : 0; const lista = pub && (b.listed === undefined ? u.listed : b.listed) ? 1 : 0;
      if (pub && !n) throw new Falha(400, "Escolha um nome de usuário antes de abrir o card");
      try { await env.DB.prepare("UPDATE users SET username = ?, data = ?, public = ?, listed = ?, updated_at = ? WHERE id = ?").bind(n, data, pub, lista, now, eu.id).run(); }
      catch (e) { if (String(e).includes("UNIQUE")) throw new Falha(409, "Este nome de usuário já é de outra pessoa"); throw e; }
      if (b.profile !== undefined) await arruma(env.DB, eu.id, novo);
      return visao(await conta(env, eu.id));
    }
    case "DELETE me":
      await env.DB.batch(["media", "sessions", "logins"].map((t) => env.DB.prepare(`DELETE FROM ${t} WHERE user_id = ?`).bind(eu.id)).concat(env.DB.prepare("DELETE FROM tags WHERE user_id = ?1 OR owner_id = ?1").bind(eu.id), env.DB.prepare("DELETE FROM users WHERE id = ?").bind(eu.id))); return { ok: true };
    case "GET me/photo": case "GET me/scene": {
      const m = await env.DB.prepare("SELECT data FROM media WHERE user_id = ? AND kind = ?").bind(eu.id, path[1]).first<{ data: string }>(); if (!m) throw new Falha(404, "Sem foto");
      return new Response(Uint8Array.fromBase64(m.data), { headers: { "content-type": "image/jpeg", "cache-control": "no-store" } });
    }
    // O card foi desenhado com a foto e com o fundo: sai junto, e o app manda outro no próximo envio.
    case "DELETE me/photo": case "DELETE me/scene": await env.DB.prepare("DELETE FROM media WHERE user_id = ? AND kind IN (?, 'card')").bind(eu.id, path[1]).run(); return { ok: true };
    case "PUT me/photo": case "PUT me/scene": case "PUT me/card": {
      const b = await bytes(req, 290_000);
      if (b.length < 200 || b[0] !== 0xff || b[1] !== 0xd8 || b[2] !== 0xff) throw new Falha(415, "A imagem precisa ser JPEG");
      await env.DB.prepare("INSERT INTO media (user_id, kind, data, at) VALUES (?, ?, ?, ?) ON CONFLICT (user_id, kind) DO UPDATE SET data = excluded.data, at = excluded.at").bind(eu.id, path[1], b.toBase64(), now).run(); return { at: now };
    }
  }
  throw new Falha(404, "Não encontrado");
}

export default {
  async fetch(request, env: Vars): Promise<Response> {
    const url = new URL(request.url); const [raiz, ...path] = url.pathname.split("/").filter(Boolean);
    if (raiz === "p" && path.length === 1 && (request.method === "GET" || request.method === "HEAD")) {
      try { const { u, username, p } = await aberto(env, path[0]!); return pagina(url.origin, u.id, username, p, u.card); }
      catch (e) { if (!(e instanceof Falha)) console.error(e); return new Response((await env.SITE.fetch(new URL("/404", url))).body, { status: 404, headers: { "content-type": "text/html; charset=utf-8", "x-robots-tag": "noindex" } }); }
    }
    if (raiz !== "v1") return env.SITE.fetch(request);
    try { const r = await api(request, env, path, url.origin); return r instanceof Response ? r : Response.json(r, { headers: { "cache-control": "no-store" } }); }
    catch (e) {
      if (e instanceof Falha) return Response.json({ error: e.message }, { status: e.status, headers: { "cache-control": "no-store" } });
      console.error(e); return Response.json({ error: "Algo deu errado no servidor. Tente de novo" }, { status: 500 });
    }
  },
} satisfies ExportedHandler<Vars>;
