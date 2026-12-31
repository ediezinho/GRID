import type { Vars } from "./index";

export class Falha extends Error { constructor(readonly status: number, message: string) { super(message); } }

const enc = new TextEncoder();
export const hex = async (s: string) => [...new Uint8Array(await crypto.subtle.digest("SHA-256", enc.encode(s)))].map((b) => b.toString(16).padStart(2, "0")).join("");
export const chave = () => btoa(String.fromCharCode(...crypto.getRandomValues(new Uint8Array(32)))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const MIN = 60_000, HORA = 60 * MIN, DIA = 24 * HORA;

export const opcoes = (env: Vars) => ({ google: env.GOOGLE_CLIENT_ID || null, email: !!env.RESEND_API_KEY, phone: !!(env.TWILIO_SID && env.TWILIO_TOKEN && env.TWILIO_VERIFY) });

/** Telefone só do Brasil: SMS para outros países é o alvo comum de quem frauda envio de código. */
export function contato(kind: unknown, to: unknown): { kind: "email" | "phone"; sub: string } {
  const s = typeof to === "string" ? to.trim() : "";
  if (kind === "email") {
    const e = s.toLowerCase();
    if (e.length > 120 || !/^[^\s@<>"',;:\\()[\]]+@[a-z0-9-]+(\.[a-z0-9-]+)*\.[a-z]{2,}$/.test(e)) throw new Falha(400, "Confira o e-mail");
    return { kind, sub: e };
  }
  if (kind === "phone") {
    let d = s.replace(/\D/g, ""); if (d.length > 11 && d.startsWith("55")) d = d.slice(2);
    if (!/^[1-9][1-9]9\d{8}$/.test(d)) throw new Falha(400, "Use um celular do Brasil com DDD, como 11 91234-5678");
    return { kind, sub: "+55" + d };
  }
  throw new Falha(400, "Pedido inválido");
}

async function twilio(env: Vars, path: string, body: Record<string, string>) {
  return fetch(`${env.SMS_URL ?? "https://verify.twilio.com"}/v2/Services/${env.TWILIO_VERIFY}/${path}`, {
    method: "POST", headers: { authorization: "Basic " + btoa(`${env.TWILIO_SID}:${env.TWILIO_TOKEN}`) }, body: new URLSearchParams(body),
  });
}

export async function pede(env: Vars, req: Request, body: { kind?: unknown; to?: unknown }) {
  const { kind, sub } = contato(body.kind, body.to); const now = Date.now();
  if (!opcoes(env)[kind]) throw new Falha(503, "Este jeito de entrar ainda não está disponível");
  // O endereço de internet só serve para limitar abuso: fica resumido e some em um dia.
  const ip = await hex("ip:" + (req.headers.get("cf-connecting-ip") ?? "") + Math.floor(now / DIA));
  await env.DB.prepare("DELETE FROM codes WHERE at < ?").bind(now - DIA).run();
  const n = (await env.DB.prepare(`SELECT
      (SELECT count(*) FROM codes WHERE sub = ?1 AND at > ?2) AS minuto, (SELECT count(*) FROM codes WHERE sub = ?1 AND at > ?3) AS hora,
      (SELECT count(*) FROM codes WHERE ip = ?4 AND at > ?3) AS ip, (SELECT count(*) FROM codes WHERE kind = ?5) AS dia`)
    .bind(sub, now - 50_000, now - HORA, ip, kind).first<{ minuto: number; hora: number; ip: number; dia: number }>())!;
  if (n.minuto > 0) throw new Falha(429, "Espere um minuto para pedir outro código");
  if (n.hora >= 5 || n.ip >= 12) throw new Falha(429, "Muitos pedidos de código. Tente de novo em uma hora");
  // O envio grátis de e-mail tem teto diário. No telefone, o teto segura a conta de SMS.
  if (n.dia >= (kind === "email" ? 95 : 60)) throw new Falha(429, "O envio de códigos chegou ao limite de hoje. Tente amanhã ou entre com o Google");
  const id = crypto.randomUUID(); const code = String(crypto.getRandomValues(new Uint32Array(1))[0]! % 1_000_000).padStart(6, "0");
  await env.DB.prepare("INSERT INTO codes (id, kind, sub, hash, ip, at) VALUES (?, ?, ?, ?, ?, ?)").bind(id, kind, sub, kind === "email" ? await hex(id + code) : "", ip, now).run();
  const r = kind === "phone" ? await twilio(env, "Verifications", { To: sub, Channel: "sms", Locale: "pt-BR" }) : await fetch(env.MAIL_URL ?? "https://api.resend.com/emails", {
    method: "POST", headers: { authorization: `Bearer ${env.RESEND_API_KEY}`, "content-type": "application/json" },
    body: JSON.stringify({
      from: "PITDASH <entrar@pitdash.app>", to: [sub], reply_to: "contato@pitdash.app", subject: `${code} é o seu código do PITDASH`,
      text: `Seu código para entrar no PITDASH: ${code}\n\nEle vale por 10 minutos. Se você não pediu, ignore este e-mail: ninguém entra sem o código.`,
      html: `<div style="background:#08090a;color:#fff;font:16px/1.5 Arial,sans-serif;padding:36px 28px;border-radius:14px;max-width:440px"><b style="font-size:20px;font-style:italic">PITDASH</b><p style="margin:26px 0 6px">Seu código para entrar:</p><p style="font-size:38px;font-weight:700;letter-spacing:8px;margin:0">${code}</p><p style="color:#a9b1b8;margin:26px 0 0">Ele vale por 10 minutos. Se você não pediu, ignore este e-mail: ninguém entra sem o código.</p></div>`,
    }),
  });
  if (!r.ok) {
    console.error("envio de código", kind, r.status); await env.DB.prepare("DELETE FROM codes WHERE id = ?").bind(id).run();
    throw new Falha(502, kind === "email" ? "Não deu para enviar o e-mail. Confira o endereço e tente de novo" : "Não deu para enviar o SMS. Confira o número e tente de novo");
  }
  return { id };
}

export async function confere(env: Vars, body: { id?: unknown; code?: unknown }) {
  const code = String(body.code ?? "").replace(/\D/g, "");
  // Conta a tentativa antes de comparar: pedidos ao mesmo tempo não ganham chutes extras.
  const c = await env.DB.prepare("UPDATE codes SET tries = tries + 1 WHERE id = ? AND tries < 5 AND at > ? RETURNING kind, sub, hash").bind(String(body.id ?? ""), Date.now() - 10 * MIN).first<{ kind: string; sub: string; hash: string }>();
  if (!c) throw new Falha(400, "Este código venceu. Peça outro");
  const ok = c.kind === "email" ? c.hash === (await hex(String(body.id) + code)) : code.length === 6 && (await twilio(env, "VerificationCheck", { To: c.sub, Code: code }).then((r) => (r.ok ? r.json<{ status?: string }>() : { status: "" }))).status === "approved";
  if (!ok) throw new Falha(400, "Código errado. Confira e tente de novo");
  // Quem apagou a linha é quem entra: o mesmo código não serve duas vezes.
  const usado = await env.DB.prepare("UPDATE codes SET tries = 99 WHERE id = ? AND tries < 99").bind(String(body.id)).run();
  if (!usado.meta.changes) throw new Falha(400, "Este código já foi usado. Peça outro");
  return [{ kind: c.kind, sub: c.sub }];
}

const b64 = (s: string) => Uint8Array.from(atob(s.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
type Jwk = JsonWebKey & { kid: string };
let certs: { at: number; keys: Jwk[] } | null = null;

/** Confere a assinatura do Google e para qual app o documento foi emitido. */
export async function google(env: Vars, token: unknown) {
  const no = () => new Falha(401, "O Google não confirmou a sua conta. Tente de novo");
  if (!env.GOOGLE_CLIENT_ID) throw new Falha(503, "Entrar com o Google ainda não está disponível");
  const [h, p, s] = typeof token === "string" && token.length < 5000 ? token.split(".") : []; if (!h || !p || !s) throw no();
  try {
    const head = JSON.parse(new TextDecoder().decode(b64(h))) as { kid: string; alg: string }; if (head.alg !== "RS256") throw no();
    if (!certs || Date.now() - certs.at > 6 * HORA || !certs.keys.some((k) => k.kid === head.kid)) {
      const r = await fetch(env.GOOGLE_CERTS_URL ?? "https://www.googleapis.com/oauth2/v3/certs"); if (!r.ok) throw new Falha(502, "O Google não respondeu. Tente de novo");
      certs = { at: Date.now(), keys: (await r.json<{ keys: Jwk[] }>()).keys };
    }
    const jwk = certs.keys.find((k) => k.kid === head.kid); if (!jwk) throw no();
    const alg = { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" };
    const key = await crypto.subtle.importKey("jwk", jwk, alg, false, ["verify"]);
    if (!(await crypto.subtle.verify(alg, key, b64(s), enc.encode(`${h}.${p}`)))) throw no();
    const d = JSON.parse(new TextDecoder().decode(b64(p))) as { iss: string; aud: string; exp: number; sub: string; email?: string; email_verified?: boolean; hd?: string; name?: string };
    if (!["https://accounts.google.com", "accounts.google.com"].includes(d.iss) || d.aud !== env.GOOGLE_CLIENT_ID || d.exp * 1000 < Date.now() - MIN || !d.sub) throw no();
    // Só junta com uma conta de e-mail quando o próprio Google é o dono do endereço: nos outros, o e-mail pode ter mudado de mãos.
    const dono = d.email_verified && d.email && (/@gmail\.com$/i.test(d.email) || d.hd);
    return { logins: [{ kind: "google", sub: d.sub }, ...(dono ? [{ kind: "email", sub: d.email!.toLowerCase() }] : [])], name: (d.name ?? "").slice(0, 30) };
  } catch (e) { if (e instanceof Falha) throw e; throw no(); }
}

/** Acha a pessoa por qualquer um dos jeitos de entrar, ou cria a conta. */
export async function abre(env: Vars, logins: { kind: string; sub: string }[], device: unknown, name = "") {
  const acha = async () => { for (const l of logins) { const r = await env.DB.prepare("SELECT user_id FROM logins WHERE kind = ? AND sub = ?").bind(l.kind, l.sub).first<{ user_id: string }>(); if (r) return r.user_id; } return null; };
  const now = Date.now(); let user = await acha(); const novo = !user;
  const liga = (id: string) => logins.map((l) => env.DB.prepare("INSERT INTO logins (kind, sub, user_id) VALUES (?, ?, ?) ON CONFLICT DO NOTHING").bind(l.kind, l.sub, id));
  if (!user) {
    const id = crypto.randomUUID().replace(/-/g, "").slice(0, 16);
    await env.DB.batch([env.DB.prepare("INSERT INTO users (id, data, created_at, updated_at) VALUES (?, ?, ?, ?)").bind(id, JSON.stringify(name ? { name } : {}), now, now), ...liga(id)]);
    // Dois aparelhos entrando ao mesmo tempo: vale a conta que ficou com o login.
    user = (await acha())!; if (user !== id) await env.DB.prepare("DELETE FROM users WHERE id = ?").bind(id).run();
  } else await env.DB.batch(liga(user));
  const token = chave();
  await env.DB.batch([
    env.DB.prepare("INSERT INTO sessions (hash, user_id, device, seen_at) VALUES (?, ?, ?, ?)").bind(await hex(token), user, typeof device === "string" ? device.slice(0, 60) : "", now),
    env.DB.prepare("DELETE FROM sessions WHERE user_id = ?1 AND (seen_at < ?2 OR hash NOT IN (SELECT hash FROM sessions WHERE user_id = ?1 ORDER BY seen_at DESC LIMIT 10))").bind(user, now - 400 * DIA),
  ]);
  return { token, user, novo };
}

export async function quem(env: Vars, req: Request) {
  const t = req.headers.get("authorization")?.match(/^Bearer ([\w-]{40,50})$/)?.[1]; const now = Date.now();
  const r = t ? await env.DB.prepare("SELECT hash, user_id, seen_at FROM sessions WHERE hash = ?").bind(await hex(t)).first<{ hash: string; user_id: string; seen_at: number }>() : null;
  if (!r) throw new Falha(401, "Entre de novo na sua conta");
  if (now - r.seen_at > DIA) await env.DB.prepare("UPDATE sessions SET seen_at = ? WHERE hash = ?").bind(now, r.hash).run();
  return { id: r.user_id, hash: r.hash };
}
