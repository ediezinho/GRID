import { renderSVG } from "uqr";
import { PIX } from "../config";

type Campo = [id: string, valor: string];

/** Lê os campos do Pix Copia e Cola: dois dígitos de nome, dois de tamanho e o conteúdo. */
function campos(s: string): Campo[] {
  const lista: Campo[] = [];
  for (let i = 0; i < s.length; ) {
    const n = Number(s.slice(i + 2, i + 4));
    lista.push([s.slice(i, i + 2), s.slice(i + 4, i + 4 + n)]);
    i += 4 + n;
  }
  return lista;
}

/** CRC-16/CCITT-FALSE, que fecha o código. */
function crc(s: string): string {
  let c = 0xffff;
  for (const letra of s) {
    c ^= letra.charCodeAt(0) << 8;
    for (let i = 0; i < 8; i++) c = (c & 0x8000 ? (c << 1) ^ 0x1021 : c << 1) & 0xffff;
  }
  return c.toString(16).toUpperCase().padStart(4, "0");
}

if (crc(PIX.slice(0, -4)) !== PIX.slice(-4)) throw new Error("O código Pix em src/config.ts está incompleto ou foi alterado.");
const base = campos(PIX);
export const RECEBEDOR = base.find(([id]) => id === "59")![1];

/** O mesmo código do banco com o valor preenchido. Sem valor, quem doa digita no app do banco. */
export function codigo(valor: number): string {
  if (!valor) return PIX;
  const lista = base.filter(([id]) => id !== "54" && id !== "63");
  lista.splice(lista.findIndex(([id]) => id === "53") + 1, 0, ["54", valor.toFixed(2)]);
  const s = lista.map(([id, v]) => id + String(v.length).padStart(2, "0") + v).join("") + "6304";
  return s + crc(s);
}

export const qr = (texto: string) => renderSVG(texto, { ecc: "M", border: 2, whiteColor: "#fff", blackColor: "#0b0c0d" });
