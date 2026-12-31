/** Mapa de entidades: escolhe um nome, acende o que se liga a ele e mostra a ficha. */
const mapa = document.getElementById("mapa-e")!, quadro = mapa.querySelector<HTMLElement>(".quadro")!, fios = mapa.querySelector<SVGSVGElement>(".fios")!, ficha = mapa.querySelector<HTMLElement>(".ficha")!;
const relacoes: [string, string][] = JSON.parse(mapa.dataset.relacoes!);
const nos = new Map([...mapa.querySelectorAll<HTMLAnchorElement>("[data-no]")].map((a) => [a.dataset.no!, a]));
const linhas = relacoes.map(([de, para]) => { const p = document.createElementNS("http://www.w3.org/2000/svg", "path"); fios.append(p); return { de, para, p }; });

function desenha() {
  const q = quadro.getBoundingClientRect(); fios.setAttribute("viewBox", `0 0 ${q.width} ${q.height}`);
  for (const { de, para, p } of linhas) {
    let a = nos.get(de)!.getBoundingClientRect(), b = nos.get(para)!.getBoundingClientRect(); if (a.left > b.left) [a, b] = [b, a];
    const y1 = a.top + a.height / 2 - q.top, y2 = b.top + b.height / 2 - q.top, x1 = a.right - q.left;
    if (Math.abs(a.left - b.left) < 4) { const f = 16 + Math.min(34, Math.abs(y2 - y1) / 8); p.setAttribute("d", `M${x1} ${y1}C${x1 + f} ${y1} ${x1 + f} ${y2} ${x1} ${y2}`); }
    else { const x2 = b.left - q.left, m = (x2 - x1) / 2; p.setAttribute("d", `M${x1} ${y1}C${x1 + m} ${y1} ${x2 - m} ${y2} ${x2} ${y2}`); }
  }
}
function escolhe(id: string) {
  const perto = new Set(relacoes.filter((r) => r.includes(id)).flat());
  nos.forEach((a, k) => { a.classList.toggle("perto", perto.has(k) && k !== id); if (k === id) a.setAttribute("aria-current", "true"); else a.removeAttribute("aria-current"); });
  for (const { de, para, p } of linhas) { const on = de === id || para === id; p.classList.toggle("on", on); if (on) fios.append(p); }
  ficha.replaceChildren(...[...document.getElementById(id)!.children].map((x) => x.cloneNode(true))); ficha.scrollTop = 0; ficha.hidden = false;
}
mapa.classList.add("vivo");
mapa.addEventListener("click", (e) => {
  const id = (e.target as Element).closest<HTMLAnchorElement>('a[href^="#"]')?.hash.slice(1); if (!id || !nos.has(id)) return;
  e.preventDefault(); escolhe(id); nos.get(id)!.focus({ preventScroll: true });
});
escolhe("app"); desenha(); new ResizeObserver(desenha).observe(quadro); document.fonts.ready.then(desenha);
export {};
