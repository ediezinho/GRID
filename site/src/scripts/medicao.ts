import { GTM } from "../config";

/**
 * Google Tag Manager com a escolha de cookies. Antes da resposta, nada é gravado no aparelho.
 * Quem recusa não carrega o Google nas próximas páginas.
 */
type Escolha = "sim" | "nao";
const CHAVE = "medicao";
const w = window as unknown as { dataLayer: unknown[] };
const le = (): Escolha | null => { try { return localStorage.getItem(CHAVE) as Escolha | null; } catch { return null; } };
w.dataLayer ||= [];
// O Google espera o objeto arguments, não uma lista.
function gtag(..._: unknown[]) { w.dataLayer.push(arguments); }
const consentimento = (e: Escolha | null) => ({ analytics_storage: e === "sim" ? "granted" : "denied", ad_storage: "denied", ad_user_data: "denied", ad_personalization: "denied" });

let carregou = false;
function carrega() {
  if (carregou || location.hostname !== "pitdash.app") return; carregou = true;
  w.dataLayer.push({ "gtm.start": Date.now(), event: "gtm.js" });
  const s = document.createElement("script"); s.async = true; s.src = `https://www.googletagmanager.com/gtm.js?id=${GTM}`; document.head.append(s);
}
gtag("consent", "default", consentimento(le())); gtag("js", new Date());
if (le() !== "nao") carrega();

const aviso = document.getElementById("cookies")!;
aviso.hidden = le() !== null;
aviso.querySelectorAll<HTMLButtonElement>("[data-escolha]").forEach((b) => b.addEventListener("click", () => {
  const e = b.dataset.escolha as Escolha; try { localStorage.setItem(CHAVE, e); } catch { /* navegação privada: vale só nesta página */ }
  gtag("consent", "update", consentimento(e));
  // Ao mudar de ideia, os cookies que o Analytics já tinha criado saem também.
  if (e === "nao") document.cookie.split("; ").map((c) => c.split("=")[0]!).filter((n) => /^_ga/.test(n)).forEach((n) => ["", "; domain=.pitdash.app"].forEach((d) => (document.cookie = `${n}=; path=/; max-age=0${d}`)));
  else carrega();
  aviso.hidden = true;
}));
document.querySelectorAll("[data-cookies]").forEach((b) => b.addEventListener("click", () => { aviso.hidden = false; aviso.querySelector("button")!.focus(); }));
