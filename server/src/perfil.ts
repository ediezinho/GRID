/** O perfil vem do aparelho da pessoa: aqui só passa o que é conhecido, no tipo e no tamanho certos. */
type Obj = Record<string, unknown>;
const obj = (v: unknown): Obj => (v && typeof v === "object" && !Array.isArray(v) ? (v as Obj) : {});
const txt = (v: unknown, max: number) => (typeof v === "string" ? v.replace(/[\u0000-\u001f\u007f\u200e\u200f\u202a-\u202e\u2066-\u2069]/g, " ").trim().slice(0, max) : "");
const num = (v: unknown, lo: number, hi: number, or = lo) => (typeof v === "number" && Number.isFinite(v) ? Math.min(hi, Math.max(lo, v)) : or);
const int = (v: unknown, lo: number, hi: number, or = lo) => Math.round(num(v, lo, hi, or));
const key = (v: unknown) => { const s = txt(v, 24); return /^[\w-]+$/.test(s) ? s : ""; };

function best(v: unknown) {
  const out: Record<string, { key: string; seconds: number; at: number }> = {};
  for (const [k, r] of Object.entries(obj(v)).slice(0, 12)) if (key(k)) out[k] = { key: k, seconds: num(obj(r).seconds, 0.5, 600), at: int(obj(r).at, 0, 1e14) };
  return out;
}
const FUEL = ["GASOLINE_BR", "ETHANOL", "GASOLINE_E10", "GNV"], USE = ["OWN", "RENTAL", "FRIEND", "TEST", "OTHER"];
const one = (v: unknown, l: string[]) => (l.includes(v as string) ? (v as string) : l[0]!);

function info(v: unknown) {
  const c = obj(v);
  return {
    brand: txt(c.brand, 20), model: txt(c.model, 24), year: int(c.year, 1900, 2100, 2001), powerCv: int(c.powerCv, 1, 3000, 100), displacementL: num(c.displacementL, 0.3, 10, 1.6),
    massKg: int(c.massKg, 100, 8000, 1100), tankL: num(c.tankL, 1, 300, 50), fuel: one(c.fuel, FUEL), volumetricEfficiency: num(c.volumetricEfficiency, 0.3, 1.5, 0.82), fuelCorrection: num(c.fuelCorrection, 0.3, 3, 1), redline: int(c.redline, 1000, 20000, 6500),
  };
}
function car(v: unknown) {
  const c = obj(v);
  return { id: key(c.id), info: info(c.info), use: one(c.use, USE), note: txt(c.note, 40), topSpeed: num(c.topSpeed, 0, 600), best: best(c.best), km: num(c.km, 0, 5e6), litersSinceFill: num(c.litersSinceFill, 0, 1000) };
}
/** O app de antes dos fundos não manda este campo: a escolha feita em outro aparelho continua. */
export const semFundo = (v: unknown) => obj(v).back === undefined;
export type Perfil = ReturnType<typeof limpa>;
export function limpa(v: unknown) {
  const p = obj(v);
  return {
    name: txt(p.name, 30), cars: (Array.isArray(p.cars) ? p.cars : []).slice(0, 40).map(car).filter((c) => c.id), removed: (Array.isArray(p.removed) ? p.removed : []).slice(0, 200).map(key).filter(Boolean),
    topSpeed: num(p.topSpeed, 0, 600), best: best(p.best), totalKm: num(p.totalKm, 0, 5e6), level: int(p.level, 1, 9999), accent: int(p.accent, 0, 0xffffffff),
    // O app conhece os nomes dos fundos; aqui basta ser uma palavra curta.
    back: key(p.back),
  };
}
/** O que qualquer pessoa com o link vê: só os carros próprios, sem anotações nem dados de abastecimento. */
export function publico(id: string, username: string, p: Perfil) {
  const cars = p.cars.filter((c) => c.use === "OWN").map(({ note: _, litersSinceFill: __, ...c }) => c);
  return { id, username, name: p.name || username, car: cars[0]?.info ?? info({}), cars, topSpeed: p.topSpeed, best: p.best, totalKm: p.totalKm, level: p.level, accent: p.accent, back: p.back };
}
