import { CLARITY, GTM } from "../config";

/**
 * Google Tag Manager e Microsoft Clarity com a escolha de cookies. Antes da resposta, nada é gravado no aparelho.
 * O Clarity grava a navegação, então só carrega para quem aceita. Quem recusa não carrega nenhum dos dois.
 */
type Escolha = "sim" | "nao";
/** Mude o número quando entrar outra ferramenta: quem tinha aceitado precisa responder de novo. Quem recusou continua recusado. */
const CHAVE = "medicao-2", ANTIGA = "medicao";
type Clarity = { (...a: unknown[]): void; q?: unknown[] };
const w = window as unknown as { dataLayer: unknown[]; clarity?: Clarity };
const le = (): Escolha | null => { try { return (localStorage.getItem(CHAVE) as Escolha | null) ?? (localStorage.getItem(ANTIGA) === "nao" ? "nao" : null); } catch { return null; } };
w.dataLayer ||= [];
// O Google espera o objeto arguments, não uma lista.
function gtag(..._: unknown[]) { w.dataLayer.push(arguments); }
const consentimento = (e: Escolha | null) => ({ analytics_storage: e === "sim" ? "granted" : "denied", ad_storage: "denied", ad_user_data: "denied", ad_personalization: "denied" });

const poe = (src: string) => { const s = document.createElement("script"); s.async = true; s.src = src; document.head.append(s); };
const oficial = location.hostname === "pitdash.app";
let carregou = false;
function carrega() {
  if (carregou || !oficial) return; carregou = true;
  w.dataLayer.push({ "gtm.start": Date.now(), event: "gtm.js" });
  poe(`https://www.googletagmanager.com/gtm.js?id=${GTM}`);
}
function grava() {
  if (w.clarity || !oficial) return;
  const fila: Clarity = function () { (fila.q ||= []).push(arguments); }; w.clarity = fila;
  w.clarity("consentv2", { ad_Storage: "denied", analytics_Storage: "granted" });
  poe(`https://www.clarity.ms/tag/${CLARITY}`);
}
gtag("consent", "default", consentimento(le())); gtag("js", new Date());
if (le() !== "nao") carrega();
if (le() === "sim") grava();

const aviso = document.getElementById("cookies")!;
aviso.hidden = le() !== null;
aviso.querySelectorAll<HTMLButtonElement>("[data-escolha]").forEach((b) => b.addEventListener("click", () => {
  const e = b.dataset.escolha as Escolha; try { localStorage.setItem(CHAVE, e); } catch { /* navegação privada: vale só nesta página */ }
  gtag("consent", "update", consentimento(e));
  if (e === "sim") { carrega(); grava(); }
  // Ao mudar de ideia, os cookies já criados saem também, e a página recarrega para a gravação parar.
  else {
    w.clarity?.("consent", false);
    document.cookie.split("; ").map((c) => c.split("=")[0]!).filter((n) => /^_(ga|cl)/.test(n)).forEach((n) => ["", "; domain=.pitdash.app"].forEach((d) => (document.cookie = `${n}=; path=/; max-age=0${d}`)));
    if (w.clarity) return location.reload();
  }
  aviso.hidden = true;
}));
document.querySelectorAll("[data-cookies]").forEach((b) => b.addEventListener("click", () => { aviso.hidden = false; aviso.querySelector("button")!.focus(); }));
