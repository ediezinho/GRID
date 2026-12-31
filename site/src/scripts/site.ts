import { CORES_ABERTURA, SEGUNDOS_POR_COR, ADIANTE } from "../data/hero";
import { REPO } from "../config";

// Quem abre o endereço antigo da Cloudflare ou o www vai para o oficial, na mesma página.
const casa = new URL(import.meta.env.SITE);
if (location.host !== casa.host && (location.hostname.endsWith(".workers.dev") || location.host === `www.${casa.host}`)) location.replace(casa.origin + location.pathname + location.search + location.hash);

const $ = <T extends Element = HTMLElement>(s: string) => document.querySelector<T>(s);
const $$ = <T extends Element = HTMLElement>(s: string) => [...document.querySelectorAll<T>(s)];
const calmo = matchMedia("(prefers-reduced-motion: reduce)");
let parado = calmo.matches;

// ---- luzes do topo: a página passando é o giro subindo ----
const mistura = (a: number[], b: number[], t: number) => a.map((x, i) => Math.round(x + (b[i]! - x) * Math.min(1, Math.max(0, t))));
const luz = (p: number) => (p < 0.45 ? mistura([25, 214, 90], [255, 213, 0], p / 0.45) : mistura([255, 213, 0], [255, 32, 32], (p - 0.45) / 0.4));
const luzes = $$(".luzes i");
luzes.forEach((l, i) => l.style.setProperty("--c", `rgb(${luz(i / (luzes.length - 1))})`));
let pedido = false;
function giro() {
  pedido = false;
  const alto = document.documentElement.scrollHeight - innerHeight; const p = alto > 0 ? scrollY / alto : 0;
  luzes.forEach((l, i) => l.classList.toggle("on", p > 0.004 && p >= (i / luzes.length) * 0.99));
}
addEventListener("scroll", () => { if (!pedido) { pedido = true; requestAnimationFrame(giro); } }, { passive: true }); giro();

// ---- menu do celular ----
const topo = $(".topo"); const abre = $(".abre");
const menu = (v: boolean) => { topo?.classList.toggle("aberto", v); abre?.setAttribute("aria-expanded", String(v)); };
abre?.addEventListener("click", () => menu(!topo!.classList.contains("aberto")));
topo?.querySelectorAll("nav a").forEach((a) => a.addEventListener("click", () => menu(false)));
addEventListener("keydown", (e) => { if (e.key === "Escape" && topo?.classList.contains("aberto")) { menu(false); abre?.focus(); } });

// ---- vídeos: carregam perto da tela e só tocam quando aparecem ----
const visiveis = new Set<Element>();
const clipes = $$<HTMLVideoElement>("video.clipe");
const toca = (v: HTMLVideoElement) => { if (!v.src) v.src = v.dataset.src!; if (parado || !visiveis.has(v)) v.pause(); else v.play().catch(() => {}); };
const verClipe = new IntersectionObserver((l) => l.forEach((e) => { if (e.isIntersecting) visiveis.add(e.target); else visiveis.delete(e.target); const v = e.target as HTMLVideoElement; if (e.isIntersecting || v.src) toca(v); }), { rootMargin: "120px" });
clipes.forEach((v) => verClipe.observe(v));

// ---- abertura: luzes de carros em longa exposição, na cor que o painel mostra no vídeo ----
const rgb = (h: string) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));
const cores = CORES_ABERTURA.map(rgb);
function corEm(t: number) {
  const r = t + ADIANTE; const k = Math.floor(r / SEGUNDOS_POR_COR); const f = r / SEGUNDOS_POR_COR - k; const n = cores.length;
  return mistura(cores[k % n]!, cores[(k + 1) % n]!, (f - (1 - 0.4 / SEGUNDOS_POR_COR)) / (0.4 / SEGUNDOS_POR_COR));
}
const tela = $<HTMLCanvasElement>("#estrada"); const hero = $(".hero"); const video = $<HTMLVideoElement>(".hero video");
let ligaEstrada = () => {};
if (tela && hero) {
  const c = tela.getContext("2d")!; let W = 0, H = 0, vivo = true, laco = 0, antes = 0, t = 0;
  // Cada risco é um farol: a pista da esquerda vem, branca; a da direita vai, na cor do painel.
  const riscos = Array.from({ length: innerWidth < 700 ? 70 : 130 }, (_, i) => { const vai = i % 5 > 1; return { vai, x: (vai ? 1 : -1) * (0.3 + Math.random() * (innerWidth < 700 ? 3.4 : 2.6)), y: 0.35 + Math.random() * 0.5, z: Math.random(), v: 0.16 + Math.random() * 0.2, l: 0.1 + Math.random() * 0.3, g: 0.6 + Math.random() * 1.5 }; });
  const mede = () => { const r = Math.min(devicePixelRatio, 1.5); W = tela.clientWidth; H = tela.clientHeight; tela.width = W * r; tela.height = H * r; c.setTransform(r, 0, 0, r, 0, 0); };
  const ponto = (x: number, y: number, z: number, curva: number): [number, number, number] => { const e = 0.16 / (0.03 + z); const largo = W >= 700; return [W / 2 + x * W * (largo ? 0.2 : 0.16) * e + curva * z * z * W * (largo ? 0.5 : 1), H * (largo ? 0.3 : 0.4) + y * H * (largo ? 0.13 : 0.22) * e, e]; };
  const pinta = (dt: number) => {
    t += dt; const cor = corEm(video?.currentTime ?? 0); const curva = 0.34 * Math.sin(t * 0.13);
    hero.style.setProperty("--hot", `rgb(${cor})`);
    c.globalCompositeOperation = "source-over"; c.fillStyle = "#08090a"; c.fillRect(0, 0, W, H);
    const [hx, hy] = ponto(0, 0, 1, curva); const brilho = c.createRadialGradient(hx, hy, 0, hx, hy, Math.max(W, H) * 0.5);
    brilho.addColorStop(0, `rgba(${cor},.32)`); brilho.addColorStop(1, `rgba(${cor},0)`); c.fillStyle = brilho; c.fillRect(0, 0, W, H);
    c.globalCompositeOperation = "lighter"; c.lineCap = "round";
    for (const s of riscos) {
      s.z += (s.vai ? 1 : -1) * s.v * dt; if (s.z > 1) s.z -= 1; if (s.z < 0) s.z += 1;
      const fim = Math.min(1, s.z + s.l); const n = 9; let [ax, ay] = ponto(s.x, s.y, s.z, curva);
      const forca = Math.min(1, s.z * 9) * Math.min(1, (1 - s.z) * 4);
      for (let i = 1; i <= n; i++) {
        const z = s.z + ((fim - s.z) * i) / n; const [bx, by, e] = ponto(s.x, s.y, z, curva);
        c.strokeStyle = `rgba(${s.vai ? cor : [226, 236, 255]},${(forca * 0.95 * (1 - i / (n + 1))).toFixed(3)})`; c.lineWidth = Math.max(0.6, s.g * e * (W < 700 ? 1.5 : 2.6));
        c.beginPath(); c.moveTo(ax, ay); c.lineTo(bx, by); c.stroke(); ax = bx; ay = by;
      }
    }
    // Escurece atrás do título para ele ficar sempre legível.
    c.globalCompositeOperation = "source-over"; const s = c.createRadialGradient(W / 2, H * 0.2, 0, W / 2, H * 0.2, Math.min(W * 0.5, 500)); s.addColorStop(0, "rgba(8,9,10,.8)"); s.addColorStop(0.55, "rgba(8,9,10,.55)"); s.addColorStop(1, "rgba(8,9,10,0)"); c.fillStyle = s; c.fillRect(0, 0, W, H);
    const p = c.createLinearGradient(0, H * 0.8, 0, H); p.addColorStop(0, "rgba(8,9,10,0)"); p.addColorStop(1, "#08090a"); c.fillStyle = p; c.fillRect(0, H * 0.8, W, H * 0.2);
  };
  const quadro = (a: number) => { if (parado || !vivo) { laco = 0; return; } pinta(Math.min(0.05, (a - antes) / 1000)); antes = a; laco = requestAnimationFrame(quadro); };
  ligaEstrada = () => { if (!laco && !parado && vivo) { antes = performance.now(); laco = requestAnimationFrame(quadro); } };
  new ResizeObserver(() => { mede(); pinta(0); }).observe(tela);
  new IntersectionObserver(([e]) => { vivo = e!.isIntersecting; ligaEstrada(); }).observe(hero);
}

// ---- cor e tema do painel ----
const amostra = $<HTMLImageElement>("#amostra"); const campo = $("section.cores");
if (amostra && campo) {
  const botoes = $$<HTMLButtonElement>("[data-cor]"); const temas = $$<HTMLButtonElement>("[data-tema]"); let cor = botoes[0]!, tema = "escuro", vez = 0;
  const troca = async () => {
    const minha = ++vez; const src = `/media/cor_${cor.dataset.cor}_${tema}.webp`; const i = new Image(); i.src = src; await i.decode().catch(() => {});
    if (minha !== vez) return; amostra.src = src; campo.style.setProperty("--campo", cor.dataset.hex!); campo.style.setProperty("--sobre", cor.dataset.sobre!);
  };
  botoes.forEach((b) => b.addEventListener("click", () => { cor = b; botoes.forEach((x) => x.setAttribute("aria-pressed", String(x === b))); troca(); }));
  temas.forEach((b) => b.addEventListener("click", () => { tema = b.dataset.tema!; temas.forEach((x) => x.setAttribute("aria-pressed", String(x === b))); troca(); }));
}

// ---- volta com fantasma: os dois carros freiam nas curvas do traçado real ----
const pista = $<SVGPathElement>("#tracado"); let ligaPista = () => {};
if (pista) {
  const N = 480, L = pista.getTotalLength(); const pts = Array.from({ length: N }, (_, i) => pista.getPointAtLength((L * i) / N));
  const ang = (i: number) => { const a = pts[(i + N) % N]!, b = pts[(i + N + 3) % N]!; return Math.atan2(b.y - a.y, b.x - a.x); };
  const vel = pts.map((_, i) => { let k = 0; for (let j = -4; j < 10; j++) { const d = ang(i + j + 3) - ang(i + j); k = Math.max(k, Math.abs(Math.atan2(Math.sin(d), Math.cos(d)))); } return 1 / (1 + k * 2.6); });
  const suave = vel.map((_, i) => { let s = 0; for (let j = -8; j <= 8; j++) s += vel[(i + j + N) % N]!; return s / 17; });
  // Tempo acumulado em cada ponto, para uma volta de 141 s contada em 16.
  const tempo = [0]; for (let i = 0; i < N; i++) tempo.push(tempo[i]! + 1 / suave[i]!); const total = tempo[N]!;
  const onde = (f: number) => { const q = (((f % 1) + 1) % 1) * total; let a = 0, b = N; while (b - a > 1) { const m = (a + b) >> 1; if (tempo[m]! <= q) a = m; else b = m; } return (a + (q - tempo[a]!) / (tempo[b]! - tempo[a]!)) / N; };
  const voce = $("#voce")!, fantasma = $("#fantasma")!, dif = $("#dif")!; let vivo = false, laco = 0, ini = 0, ja = 0;
  const poe = (e: Element, p: number) => { const q = pista.getPointAtLength(p * L); e.setAttribute("transform", `translate(${q.x.toFixed(1)} ${q.y.toFixed(1)})`); };
  const desenha = (s: number) => {
    const f = (s / 16) % 1; const d = 0.013 * Math.sin(f * 7.5 + 0.5) - 0.02 * f; const eu = Math.min(0.9999, Math.max(0, f - d)); poe(fantasma, onde(f)); const p = onde(eu); poe(voce, p); pista.style.strokeDasharray = `${p} 1`;
    const seg = (f - eu) * 141; dif.textContent = `${seg > 0 ? "+" : "−"}${Math.abs(seg).toFixed(2).replace(".", ",")} s`; dif.classList.toggle("perde", seg > 0);
  };
  const quadro = (a: number) => { if (!vivo || parado) { laco = 0; ja += (a - ini) / 1000; return; } desenha(ja + (a - ini) / 1000); laco = requestAnimationFrame(quadro); };
  ligaPista = () => { if (!laco && vivo && !parado) { ini = performance.now(); laco = requestAnimationFrame(quadro); } };
  desenha(6); ja = 6; new IntersectionObserver(([e]) => { vivo = e!.isIntersecting; ligaPista(); }).observe(pista);
}

// ---- marcador de combustível ----
const tanque = $(".tanque"); if (tanque) new IntersectionObserver(([e], o) => { if (e!.isIntersecting) { tanque.classList.add("cheio"); o.disconnect(); } }, { threshold: 0.6 }).observe(tanque);

// ---- parar tudo ----
const pausa = $("#pausa");
function aplica() { pausa?.setAttribute("aria-pressed", String(parado)); if (pausa) pausa.textContent = parado ? "Ligar animações" : "Pausar animações"; clipes.forEach((v) => { if (v.src || visiveis.has(v)) toca(v); }); $$<SVGSVGElement>("svg.dg").forEach((s) => (parado ? s.pauseAnimations() : s.unpauseAnimations())); ligaEstrada(); ligaPista(); }
pausa?.addEventListener("click", () => { parado = !parado; aplica(); });
calmo.addEventListener("change", () => { parado = calmo.matches; aplica(); }); aplica();

// ---- APK direto da última versão. Se o GitHub não responder, o botão leva para a página de versões. ----
const apk = $<HTMLAnchorElement>("#apk");
if (apk) new IntersectionObserver(async ([e], o) => {
  if (!e!.isIntersecting) return; o.disconnect();
  try {
    const r = await fetch(`https://api.github.com/repos/${REPO}/releases/latest`, { headers: { Accept: "application/vnd.github+json" } }); if (!r.ok) return;
    const j: { tag_name: string; assets: { name: string; browser_download_url: string }[] } = await r.json(); const a = j.assets.find((x) => x.name.endsWith(".apk"));
    if (a?.browser_download_url.startsWith(`https://github.com/${REPO}/releases/`)) { apk.href = a.browser_download_url; $("#versao")!.textContent = `versão ${j.tag_name.replace(/^v/, "")}`; }
  } catch { /* fica o link da página de versões */ }
}, { rootMargin: "600px" }).observe(apk);

// ---- doação: o valor troca o QR Code e move o ponteiro do tanque ----
const doacao = $("#doacao");
if (doacao) {
  const aviso = $(".aviso")!;
  const mostra = (i: HTMLInputElement) => {
    $$("[data-pix]").forEach((p) => (p.hidden = p.dataset.pix !== i.value));
    tanque?.style.setProperty("--nivel", `${i.dataset.tanque}deg`);
  };
  const valores = $$<HTMLInputElement>("#doacao input[type=radio]");
  valores.forEach((i) => i.addEventListener("change", () => mostra(i)));
  mostra(valores.find((i) => i.checked) ?? valores[0]!);
  $$<HTMLButtonElement>(".copia").forEach((b) => {
    const texto = b.querySelector("span")!, antes = texto.textContent;
    let volta = 0;
    b.addEventListener("click", async () => {
      let ok = true;
      try { await navigator.clipboard.writeText(b.dataset.codigo!); }
      catch { const campo = b.parentElement!.querySelector<HTMLInputElement>(".codigo")!; campo.focus(); campo.select(); ok = document.execCommand("copy"); }
      texto.textContent = ok ? "Copiado. Cole no banco" : "Selecione e copie abaixo";
      aviso.textContent = ok ? "Código Pix copiado. Cole no app do seu banco." : "";
      clearTimeout(volta);
      volta = window.setTimeout(() => (texto.textContent = antes), 6000);
    });
  });
}
