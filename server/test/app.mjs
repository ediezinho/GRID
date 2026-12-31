// Deixa o servidor de pé em 8793 para o teste do app (AccountTest.servidorDeVerdade). O último código enviado fica em 8794/codigo. Ctrl+C encerra.
import { spawn } from "node:child_process"; import { createServer } from "node:http"; import { mkdtempSync, rmSync } from "node:fs"; import { tmpdir } from "node:os"; import { join } from "node:path";
const dir = mkdtempSync(join(tmpdir(), "pitdash-")); let codigo = "";
const fora = createServer((q, r) => { let b = ""; q.on("data", (d) => (b += d)); q.on("end", () => { if (q.url === "/emails") { codigo = JSON.parse(b).subject.slice(0, 6); r.end('{"id":"1"}'); } else r.end(codigo); }); }).listen(8794, "127.0.0.1");
const run = (a) => spawn("npx", ["wrangler", ...a], { stdio: "inherit", detached: true, env: { ...process.env, CI: "1" } });
await new Promise((ok) => run(["d1", "migrations", "apply", "DB", "--local", "--persist-to", dir]).on("exit", ok));
const w = run(["dev", "--port", "8793", "--persist-to", dir, "--var", "RESEND_API_KEY:x", "--var", "MAIL_URL:http://127.0.0.1:8794/emails"]);
const fim = () => { try { process.kill(-w.pid); } catch { /* já saiu */ } fora.close(); rmSync(dir, { recursive: true, force: true }); process.exit(); };
process.on("SIGINT", fim); process.on("SIGTERM", fim); w.on("exit", fim);
