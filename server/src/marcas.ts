import { Falha } from "./entrar";
import { limpa, type Perfil } from "./perfil";

/**
 * Marcação do dono no carro de um amigo, como nas fotos do Instagram. Só os dois veem: quem dirigiu e o dono.
 * Só dá para marcar quem tem o card aberto, e o dono tira a marca quando quiser.
 */
type Linha = { car_id: string; at: number; id: string; username: string | null; data: string; public: number; photo: number | null };
const LADO = (de: "user_id" | "owner_id", outro: "user_id" | "owner_id") =>
  `SELECT t.car_id, t.at, u.id, u.username, u.data, u.public, (SELECT at FROM media WHERE user_id = u.id AND kind = 'photo') AS photo FROM tags t JOIN users u ON u.id = t.${outro} WHERE t.${de} = ? AND t.removed = 0 ORDER BY t.at DESC LIMIT 100`;
const pessoa = (l: Linha, p: Perfil, origem: string) => ({ id: l.id, username: l.username ?? "", name: p.name || l.username || "Piloto", open: !!l.public, photo: l.public && l.photo ? `${origem}/v1/p/${l.username}/photo.jpg?v=${l.photo}` : null });
const ler = (d: string) => limpa(JSON.parse(d));

export async function marcas(db: D1Database, eu: string, origem: string) {
  const [meus, deMim] = await db.batch<Linha>([db.prepare(LADO("user_id", "owner_id")).bind(eu), db.prepare(LADO("owner_id", "user_id")).bind(eu)]);
  return {
    owners: meus!.results.map((l) => ({ car: l.car_id, person: pessoa(l, ler(l.data), origem) })),
    // O dono vê o carro e o que foi feito nele, sem a anotação de quem dirigiu.
    borrowed: deMim!.results.flatMap((l) => { const p = ler(l.data); const c = p.cars.find((x) => x.id === l.car_id && x.use === "FRIEND"); if (!c) return []; const { note: _, litersSinceFill: __, ...car } = c; return [{ car, by: pessoa(l, p, origem), at: l.at }]; }),
  };
}

export async function marca(db: D1Database, eu: { id: string; username: string | null; data: string }, carro: string, username: unknown, agora: number) {
  if (!eu.username) throw new Falha(400, "Escolha um nome de usuário antes de marcar alguém");
  if (!ler(eu.data).cars.some((c) => c.id === carro && c.use === "FRIEND")) throw new Falha(404, "Este carro não está na sua garagem como carro de amigo");
  const n = typeof username === "string" ? username.trim().toLowerCase().replace(/^@/, "") : "";
  const dono = /^[\w.]{3,20}$/.test(n) ? await db.prepare("SELECT id FROM users WHERE username = ? AND public = 1").bind(n).first<{ id: string }>() : null;
  if (!dono) throw new Falha(404, "Esta pessoa não existe ou está com o card fechado");
  if (dono.id === eu.id) throw new Falha(400, "Este é você. Cadastre como seu carro");
  const antes = await db.prepare("SELECT removed FROM tags WHERE user_id = ? AND car_id = ? AND owner_id = ?").bind(eu.id, carro, dono.id).first<{ removed: number }>();
  if (antes?.removed) throw new Falha(403, "Esta pessoa tirou a marcação deste carro");
  // Marcar de novo a mesma pessoa não avisa outra vez.
  if (!antes) await db.prepare("INSERT INTO tags (user_id, car_id, owner_id, at) VALUES (?, ?, ?, ?) ON CONFLICT (user_id, car_id) DO UPDATE SET owner_id = excluded.owner_id, at = excluded.at, removed = 0").bind(eu.id, carro, dono.id, agora).run();
}
/** Quem dirigiu desfaz a marca. A que o dono tirou continua valendo como tirada. */
export const desmarca = (db: D1Database, eu: string, carro: string) => db.prepare("DELETE FROM tags WHERE user_id = ? AND car_id = ? AND removed = 0").bind(eu, carro).run();
/** O dono tira a marca. */
export const tira = (db: D1Database, dono: string, de: string, carro: string) => db.prepare("UPDATE tags SET removed = 1 WHERE owner_id = ? AND user_id = ? AND car_id = ?").bind(dono, de, carro).run();
/** Carro apagado, ou que deixou de ser de amigo, leva a marca junto. */
export const arruma = (db: D1Database, eu: string, p: Perfil) =>
  db.prepare("DELETE FROM tags WHERE user_id = ? AND car_id NOT IN (SELECT value FROM json_each(?))").bind(eu, JSON.stringify(p.cars.filter((c) => c.use === "FRIEND").map((c) => c.id))).run();
