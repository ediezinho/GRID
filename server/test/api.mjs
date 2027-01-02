// Sobe o servidor de verdade com um banco local e serviços de fora simulados. Uso: npm test (precisa de ../site/dist pronto).
import { spawn } from "node:child_process"; import { createServer } from "node:http"; import { generateKeyPairSync, createSign } from "node:crypto"; import { mkdtempSync, rmSync } from "node:fs"; import { tmpdir } from "node:os"; import { join } from "node:path"; import assert from "node:assert/strict";
const P = 8791, F = 8792, U = `http://127.0.0.1:${P}`, OUT = `http://127.0.0.1:${F}`, dir = mkdtempSync(join(tmpdir(), "pitdash-"));
const { privateKey, publicKey } = generateKeyPairSync("rsa", { modulusLength: 2048 }), falsa = generateKeyPairSync("rsa", { modulusLength: 2048 }).privateKey;
let mail = [], falhaMail = false;
const fora = createServer((q, r) => { let b = ""; q.on("data", (d) => (b += d)); q.on("end", () => {
  if (q.url === "/certs") return r.end(JSON.stringify({ keys: [{ ...publicKey.export({ format: "jwk" }), kid: "k1", alg: "RS256" }] }));
  if (q.url === "/emails") { if (falhaMail) { r.statusCode = 422; return r.end("{}"); } mail.push(JSON.parse(b)); return r.end('{"id":"1"}'); }
  if (q.url.endsWith("/Verifications")) return r.end("{}");
  if (q.url.endsWith("/VerificationCheck")) return r.end(JSON.stringify({ status: new URLSearchParams(b).get("Code") === "123456" ? "approved" : "pending" }));
  r.statusCode = 404; r.end(); }); }).listen(F);
const vars = { RESEND_API_KEY: "x", GOOGLE_CLIENT_ID: "app", TWILIO_SID: "a", TWILIO_TOKEN: "b", TWILIO_VERIFY: "c", MAIL_URL: OUT + "/emails", SMS_URL: OUT, GOOGLE_CERTS_URL: OUT + "/certs" };
const run = (a) => spawn("npx", ["wrangler", ...a], { stdio: ["ignore", "pipe", "pipe"], detached: true, env: { ...process.env, CI: "1" } });
await new Promise((ok, no) => run(["d1", "migrations", "apply", "DB", "--local", "--persist-to", dir]).on("exit", (c) => (c ? no(new Error("migração falhou")) : ok())));
const w = run(["dev", "--port", String(P), "--persist-to", dir, ...Object.entries(vars).flatMap(([k, v]) => ["--var", `${k}:${v}`])]); let log = ""; w.stdout.on("data", (d) => (log += d)); w.stderr.on("data", (d) => (log += d));
let ipn = 0;
const call = async (m, p, body, token, h = {}) => { const bin = body instanceof Uint8Array; const r = await fetch(U + p, { method: m, redirect: "manual", headers: { "cf-connecting-ip": `10.0.0.${++ipn}`, ...(token ? { authorization: "Bearer " + token } : {}), ...h }, body: body === undefined ? undefined : bin ? body : JSON.stringify(body) }); const t = r.headers.get("content-type") ?? ""; return { s: r.status, h: r.headers, b: t.includes("json") ? await r.json() : t.includes("jpeg") ? new Uint8Array(await r.arrayBuffer()) : await r.text() }; };
const jwt = (o = {}, key = privateKey, alg = "RS256") => { const e = (x) => Buffer.from(JSON.stringify(x)).toString("base64url"); const s = `${e({ alg, kid: "k1" })}.${e({ iss: "https://accounts.google.com", aud: "app", exp: Date.now() / 1000 + 600, sub: "g1", email: "ana@gmail.com", email_verified: true, name: "Ana Souza", ...o })}`; return `${s}.${createSign("RSA-SHA256").update(s).sign(key, "base64url")}`; };
const codigo = () => mail.at(-1).subject.slice(0, 6); const errado = () => (codigo() === "111111" ? "222222" : "111111");
const entra = async (to) => { const a = await call("POST", "/v1/auth/code", { kind: "email", to }); assert.equal(a.s, 200, JSON.stringify(a.b)); return (await call("POST", "/v1/auth/verify", { id: a.b.id, code: codigo() })).b; };
const jpeg = (n) => { const b = new Uint8Array(n).map((_, i) => (i * 31) & 255); b.set([255, 216, 255]); return b; };
let n = 0; const t = async (nome, f) => { await f(); n++; console.log("ok  " + nome); };
try {
  for (let i = 0; ; i++) { if (await fetch(U + "/v1/health").then((r) => r.ok, () => false)) break; if (i > 80) throw new Error("não subiu\n" + log); await new Promise((r) => setTimeout(r, 500)); }
  let ana, bia;
  await t("diz quais jeitos de entrar existem", async () => assert.deepEqual((await call("GET", "/v1/auth/options")).b, { google: "app", email: true, phone: true }));
  await t("código por e-mail abre a conta, e só uma vez", async () => {
    const a = await call("POST", "/v1/auth/code", { kind: "email", to: " Ana@Gmail.com " }); assert.equal(mail.at(-1).to[0], "ana@gmail.com"); assert.equal(a.b.code, undefined);
    assert.equal((await call("POST", "/v1/auth/verify", { id: a.b.id, code: errado() })).s, 400);
    const v = await call("POST", "/v1/auth/verify", { id: a.b.id, code: codigo() }); assert.equal(v.s, 200); assert.equal(v.b.isNew, true); assert.equal(v.b.user.username, null); ana = v.b.token;
    assert.equal((await call("POST", "/v1/auth/verify", { id: a.b.id, code: codigo() })).s, 400);
  });
  await t("5 chutes errados travam o código certo", async () => { const a = await call("POST", "/v1/auth/code", { kind: "email", to: "caio@x.com" }); for (let i = 0; i < 5; i++) await call("POST", "/v1/auth/verify", { id: a.b.id, code: errado() }); assert.equal((await call("POST", "/v1/auth/verify", { id: a.b.id, code: codigo() })).s, 400); });
  await t("o mesmo código ao mesmo tempo só entra uma vez", async () => { const a = await call("POST", "/v1/auth/code", { kind: "email", to: "duplo@x.com" }); const r = await Promise.all([1, 2, 3].map(() => call("POST", "/v1/auth/verify", { id: a.b.id, code: codigo() }))); assert.equal(r.filter((x) => x.s === 200).length, 1); });
  await t("limita pedidos por endereço e por internet", async () => { assert.equal((await call("POST", "/v1/auth/code", { kind: "email", to: "caio@x.com" })).s, 429); const h = { "cf-connecting-ip": "10.9.9.9" }; const r = []; for (let i = 0; i < 13; i++) r.push((await call("POST", "/v1/auth/code", { kind: "email", to: `n${i}@x.com` }, null, h)).s); assert.deepEqual([r.slice(0, 12).every((s) => s === 200), r[12]], [true, 429]); });
  await t("recusa contatos ruins e avisa quando o e-mail não sai", async () => { for (const [k, to] of [["email", "a@b"], ["email", "a b@c.com"], ["phone", "+1 212 555 1234"], ["phone", "1132345678"], ["x", "y"]]) assert.equal((await call("POST", "/v1/auth/code", { kind: k, to })).s, 400, to); falhaMail = true; assert.equal((await call("POST", "/v1/auth/code", { kind: "email", to: "z@z.com" })).s, 502); falhaMail = false; assert.equal((await call("POST", "/v1/auth/code", { kind: "email", to: "z@z.com" })).s, 200); });
  await t("telefone: código errado não entra, certo entra", async () => { const a = await call("POST", "/v1/auth/code", { kind: "phone", to: "(11) 91234-5678" }); assert.equal(a.s, 200); assert.equal((await call("POST", "/v1/auth/verify", { id: a.b.id, code: "999999" })).s, 400); assert.equal((await call("POST", "/v1/auth/verify", { id: a.b.id, code: "123456" })).s, 200); });
  await t("Google com o mesmo Gmail cai na mesma conta", async () => { const g = await call("POST", "/v1/auth/google", { idToken: jwt() }); assert.equal(g.s, 200, JSON.stringify(g.b)); assert.equal(g.b.isNew, false); assert.equal(g.b.user.id, (await call("GET", "/v1/me", undefined, ana)).b.id); });
  await t("Google de e-mail que não é do Google não toma conta alheia", async () => { const dono = await entra("dona@empresa.com"); const g = await call("POST", "/v1/auth/google", { idToken: jwt({ sub: "g2", email: "dona@empresa.com" }) }); assert.notEqual(g.b.user.id, dono.user.id); assert.equal(g.b.user.profile.name, "Ana Souza"); });
  await t("recusa documento do Google falso, vencido ou de outro app", async () => { for (const x of [jwt({}, falsa), jwt({ exp: 1 }), jwt({ aud: "outro" }), jwt({ iss: "https://mal.com" }), jwt({}, privateKey, "none"), "a.b.c", "", null]) assert.equal((await call("POST", "/v1/auth/google", { idToken: x })).s, 401); });
  const perfil = { name: "Ana <b>\"x\"", cars: [{ id: "p1", info: { brand: "Honda", model: "Civic", year: 2001, powerCv: 115 }, use: "OWN", note: "segredo", topSpeed: 172, best: { "0-100": { key: "0-100", seconds: 11.24, at: 1 }, "<x>": { seconds: 1 } }, km: 10 }, { id: "a1", info: { brand: "Fiat", model: "Mobi", year: 2024 }, use: "RENTAL", note: "locadora" }], totalKm: 1240, level: 7, hack: 1 };
  await t("nome de usuário: formato, reserva, repetido e livre", async () => {
    for (const u of ["ab", "a b c", "ação", ".abc", "a..b", "x".repeat(21), "abc_"]) assert.equal((await call("PUT", "/v1/me", { username: u }, ana)).s, 400, u); assert.equal((await call("PUT", "/v1/me", { username: "admin" }, ana)).s, 409);
    assert.equal((await call("PUT", "/v1/me", { username: "Ana.Souza", profile: perfil }, ana)).b.username, "ana.souza"); bia = (await entra("bia@x.com")).token;
    assert.equal((await call("PUT", "/v1/me", { username: "ANA.souza" }, bia)).s, 409); assert.equal((await call("GET", "/v1/names/ana.souza", undefined, bia)).b.free, false); assert.equal((await call("GET", "/v1/names/ana.souza", undefined, ana)).b.free, true); assert.equal((await call("GET", "/v1/names/bia", undefined, bia)).b.free, true);
  });
  await t("card fechado não abre para ninguém", async () => { assert.equal((await call("PUT", "/v1/me/photo", jpeg(60000), ana)).s, 200); for (const p of ["/v1/p/ana.souza", "/v1/p/ana.souza/photo.jpg", "/p/ana.souza", "/v1/p/nao.existe", "/p/%27or%201"]) assert.equal((await call("GET", p)).s, 404, p); assert.equal((await call("PUT", "/v1/me", { public: true }, bia)).s, 400); });
  await t("card aberto: prévia do WhatsApp, imagem e dados sem o que é particular", async () => {
    assert.equal((await call("PUT", "/v1/me/card", jpeg(280000), ana)).s, 200); assert.equal((await call("PUT", "/v1/me", { public: true }, ana)).b.public, true);
    const h = await call("GET", "/p/ana.souza"); assert.equal(h.s, 200); const og = (k) => h.b.match(new RegExp(`property="og:${k}" content="([^"]*)"`))[1];
    assert.equal(og("title"), "Ana &#60;b&#62;&#34;x&#34;"); assert.equal(og("description"), "Honda Civic 2001 · Nível 7 · Piloto · PITDASH"); assert.ok(!h.b.includes("<b>") && h.b.includes("noindex") && h.b.includes("11,2"));
    const img = await call("GET", new URL(og("image")).pathname); assert.equal(img.h.get("content-type"), "image/jpeg"); assert.deepEqual(img.b, jpeg(280000));
    const j = await call("GET", "/v1/p/Ana.Souza"); const s = JSON.stringify(j.b); assert.equal(j.b.profile.cars.length, 1); assert.equal(j.b.profile.car.model, "Civic"); assert.ok(!/segredo|locadora|Mobi|hack|<x>|gmail/.test(s), s);
    assert.equal((await call("GET", "/v1/me", undefined, ana)).b.profile.cars[1].note, "locadora");
  });
  await t("busca: só com conta, só quem escolheu aparecer, pelo começo do @", async () => {
    const acha = async (q, tk = bia) => { const r = await call("GET", "/v1/search?q=" + encodeURIComponent(q), undefined, tk); assert.equal(r.s, 200, JSON.stringify(r.b)); return r.b.people.map((p) => p.profile.username); };
    assert.equal((await call("GET", "/v1/search?q=ana")).s, 401); assert.deepEqual(await acha("ana"), [], "card aberto por link não entra na busca sozinho");
    assert.equal((await call("PUT", "/v1/me", { listed: true }, bia)).s, 400, "sem nome de usuário não dá"); const a = (await call("PUT", "/v1/me", { listed: true }, ana)).b; assert.ok(a.listed && a.public);
    assert.deepEqual(await acha("an"), ["ana.souza"]); assert.deepEqual(await acha("@ANA.Souza"), ["ana.souza"]); assert.deepEqual(await acha("souza"), []); assert.deepEqual(await acha("an_"), []);
    for (const q of ["", "a", "an%", "a'b", "x".repeat(21)]) assert.equal((await call("GET", "/v1/search?q=" + encodeURIComponent(q), undefined, bia)).s, 400, q);
    const s = JSON.stringify((await call("GET", "/v1/search?q=ana", undefined, bia)).b); assert.ok(!/segredo|locadora|Mobi|gmail/.test(s), s);
    assert.equal((await call("PUT", "/v1/me", { profile: { ...perfil, accent: 0xffe10600 } }, ana)).b.listed, true); assert.equal((await call("GET", "/v1/p/ana.souza")).b.profile.accent, 0xffe10600);
    assert.equal((await call("PUT", "/v1/me", { public: false }, ana)).b.listed, false); assert.deepEqual(await acha("ana"), []); assert.equal((await call("PUT", "/v1/me", { public: true }, ana)).b.listed, false, "abrir o link de novo não volta para a busca");
  });
  await t("busca tem limite por pessoa", async () => { const r = await Promise.all(Array.from({ length: 80 }, () => call("GET", "/v1/search?q=zz", undefined, bia))); assert.ok(r.some((x) => x.s === 429) && r.some((x) => x.s === 200)); });
  await t("fundo do card: guarda a escolha e a foto só aparece enquanto é o fundo", async () => {
    const poe = async (back) => (await call("PUT", "/v1/me", { profile: { ...perfil, back } }, ana)).b.profile.back, ve = async () => (await call("GET", "/v1/p/ana.souza")).b.profile;
    assert.equal(await poe("chains"), "chains"); assert.equal((await ve()).back, "chains"); assert.equal(await poe("<b>"), ""); await poe("hearts");
    assert.equal((await call("PUT", "/v1/me", { profile: perfil }, ana)).b.profile.back, "hearts", "app antigo não apaga a escolha");
    assert.equal((await call("PUT", "/v1/me/scene", jpeg(200000), ana)).s, 200); assert.equal((await ve()).scene, null); assert.equal((await call("GET", "/v1/p/ana.souza/scene.jpg")).s, 404);
    await poe("photo"); const u = (await ve()).scene; assert.ok(u.includes("/v1/p/ana.souza/scene.jpg?v="), u); assert.deepEqual((await call("GET", new URL(u).pathname)).b, jpeg(200000)); assert.deepEqual((await call("GET", "/v1/me/scene", undefined, ana)).b, jpeg(200000));
    assert.equal((await call("DELETE", "/v1/me/photo", undefined, ana)).s, 200); const eu = (await call("GET", "/v1/me", undefined, ana)).b; assert.ok(eu.scene && !eu.photo && !eu.card, "tirar a foto do perfil não tira o fundo");
    assert.equal((await call("PUT", "/v1/me", { public: false }, ana)).s, 200); assert.equal((await call("GET", "/v1/p/ana.souza/scene.jpg")).s, 404, "card fechado fecha o fundo"); await call("PUT", "/v1/me", { public: true }, ana);
    assert.equal((await call("DELETE", "/v1/me/scene", undefined, ana)).s, 200); assert.equal((await ve()).scene, null); assert.equal((await call("PUT", "/v1/me/scene", jpeg(2000), "x".repeat(43))).s, 401);
  });
  await t("marcar o dono no carro de um amigo", async () => {
    const meu = async (cars) => assert.equal((await call("PUT", "/v1/me", { profile: { ...perfil, cars } }, ana)).s, 200), amigo = { id: "am", info: { brand: "Chevrolet", model: "Corsa", year: 1996 }, use: "FRIEND", note: "segredo", topSpeed: 140, km: 32 };
    const marca = (u, car = "am", tk = ana) => call("PUT", "/v1/me/tags/" + car, { username: u }, tk), ve = async (tk) => (await call("GET", "/v1/me/tags", undefined, tk)).b;
    await meu([...perfil.cars, amigo]); assert.equal((await call("PUT", "/v1/me", { username: "bia.dona" }, bia)).s, 200); const b = (await call("GET", "/v1/me", undefined, bia)).b.id, a = (await call("GET", "/v1/me", undefined, ana)).b.id;
    assert.equal((await marca("bia.dona")).s, 404, "card fechado não é marcado"); await call("PUT", "/v1/me", { public: true }, bia);
    for (const [u, c, s] of [["ana.souza", "am", 400], ["bia.dona", "a1", 404], ["bia.dona", "nada", 404], ["nao.existe", "am", 404], ["x' OR 1", "am", 404], [7, "am", 404]]) assert.equal((await marca(u, c)).s, s, `${u} ${c}`);
    assert.equal((await call("GET", "/v1/me/tags")).s, 401); const r = await marca("@Bia.Dona"); assert.equal(r.s, 200, JSON.stringify(r.b)); assert.equal(r.b.owners[0].car, "am"); assert.equal(r.b.owners[0].person.username, "bia.dona"); assert.equal(r.b.owners[0].person.id, b);
    const d = await ve(bia); assert.equal(d.borrowed.length, 1); assert.equal(d.borrowed[0].by.username, "ana.souza"); assert.equal(d.borrowed[0].car.info.model, "Corsa"); assert.equal(d.borrowed[0].car.topSpeed, 140); assert.ok(!/segredo|locadora|Mobi|gmail/.test(JSON.stringify(d)), JSON.stringify(d));
    const at = d.borrowed[0].at; await marca("bia.dona"); assert.equal((await ve(bia)).borrowed[0].at, at, "marcar de novo não avisa outra vez"); assert.ok(!JSON.stringify((await call("GET", "/v1/p/ana.souza")).b).includes("Corsa"), "no card público não aparece");
    await call("DELETE", "/v1/me/tags/am", undefined, bia); await call("DELETE", `/v1/me/tags/${b}/am`, undefined, ana); assert.equal((await ve(bia)).borrowed.length, 1, "um não mexe na marca do outro");
    assert.equal((await call("DELETE", `/v1/me/tags/${a}/am`, undefined, bia)).b.borrowed.length, 0); assert.equal((await ve(ana)).owners.length, 0); assert.equal((await marca("bia.dona")).s, 403, "quem tirou a marca não é marcado de novo no mesmo carro");
    await call("DELETE", "/v1/me/tags/am", undefined, ana); assert.equal((await marca("bia.dona")).s, 403, "desmarcar e marcar não contorna");
    await meu([...perfil.cars, { ...amigo, id: "am2" }]); assert.equal((await marca("bia.dona", "am2")).s, 200); await meu(perfil.cars); assert.equal((await ve(bia)).borrowed.length, 0, "carro apagado leva a marca");
    await meu([...perfil.cars, { ...amigo, id: "am3" }]); await marca("bia.dona", "am3"); assert.equal((await ve(bia)).borrowed.length, 1); await call("PUT", "/v1/me", { public: false }, ana); assert.equal((await ve(bia)).borrowed[0].by.photo, null); await call("PUT", "/v1/me", { public: true }, ana); assert.equal((await call("GET", "/v1/me/tags/x/y/z", undefined, ana)).s, 404);
  });
  await t("imagem errada, grande demais ou sem conta não entra", async () => { assert.equal((await call("PUT", "/v1/me/photo", jpeg(300000), ana)).s, 413); assert.equal((await call("PUT", "/v1/me/photo", new Uint8Array(500), ana)).s, 415); for (const [m, p] of [["GET", "/v1/me"], ["PUT", "/v1/me"], ["DELETE", "/v1/me"], ["PUT", "/v1/me/photo"], ["GET", "/v1/names/x1x"]]) assert.equal((await call(m, p, m === "PUT" ? {} : undefined, "x".repeat(43))).s, 401); });
  await t("pedido torto não derruba o servidor", async () => { assert.equal((await call("PUT", "/v1/me", { profile: { cars: [1, null, { id: {} }], best: [], totalKm: "9", name: 3 } }, bia)).s, 200); assert.equal((await fetch(U + "/v1/auth/code", { method: "POST", body: "{" })).status, 400); assert.equal((await call("GET", "/v1/nada")).s, 404); assert.equal((await call("GET", "/")).s, 200); });
  await t("sair encerra a chave e apagar a conta leva tudo", async () => { const b2 = (await call("POST", "/v1/auth/google", { idToken: jwt() })).b.token; await call("POST", "/v1/auth/logout", undefined, b2); assert.equal((await call("GET", "/v1/me", undefined, b2)).s, 401); assert.equal((await call("GET", "/v1/me/tags", undefined, bia)).b.borrowed.length, 1); assert.equal((await call("DELETE", "/v1/me", undefined, ana)).s, 200); assert.equal((await call("GET", "/v1/me/tags", undefined, bia)).b.borrowed.length, 0); assert.equal((await call("GET", "/v1/me", undefined, ana)).s, 401); assert.equal((await call("GET", "/p/ana.souza")).s, 404); const g = await call("POST", "/v1/auth/google", { idToken: jwt() }); assert.equal(g.b.isNew, true); });
  console.log(`${n} testes, 0 falhas`);
} catch (e) { console.error(e, log.slice(-1500)); process.exitCode = 1; } finally { try { process.kill(-w.pid); } catch { /* já saiu */ } fora.close(); rmSync(dir, { recursive: true, force: true }); }
