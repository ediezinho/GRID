import type { APIRoute } from "astro";
import { getCollection } from "astro:content";
import { APK, EMAIL, GITHUB, INSTAGRAM, RESUMO } from "../config";
/** Índice do site para assistentes de IA, no formato de llmstxt.org. */
export const GET: APIRoute = async ({ site }) => {
  const u = (p: string) => new URL(p, site).href; const l = (await getCollection("artigos")).sort((a, b) => a.id.localeCompare(b.id));
  return new Response(`# PITDASH

> ${RESUMO}

- Funciona em Android 7 ou mais novo, no celular, no tablet e em multimídia com Android.
- Precisa de um leitor OBD2 Bluetooth, Bluetooth LE ou Wi-Fi para os dados do motor. Sem leitor, mostra velocidade por GPS, força G, mapa e trajetos.
- Hoje é instalado por APK. Google Play, Android Auto, iPhone e CarPlay ainda não estão disponíveis.
- Funciona sem conta, sem anúncio e sem rastreador. Trajetos e localização ficam no aparelho. A conta é opcional e guarda perfil, foto e carros, para usar em outro aparelho e mandar o card de piloto por link.

## Artigos

${l.map((a) => `- [${a.data.titulo}](${u(`/artigos/${a.id}.md`)}): ${a.data.resumo}`).join("\n")}

## Site

- [Página inicial](${u("/")}): recursos, como funciona, download e dúvidas comuns
- [Sobre](${u("/sobre")}): quem faz o app e como os artigos são escritos
- [Mapa de entidades](${u("/entidades.json")}): pessoas, funções, assuntos e artigos e como se ligam, em JSON-LD. Versão para ler: ${u("/entidades")}
- [Privacidade](${u("/privacidade")}): o que o app guarda e com quem conversa
- [Termos de uso](${u("/termos")}): regras de uso, conta e card de piloto
- [Download](${APK}): versão mais nova do APK
- [Instagram](${INSTAGRAM})
- [Código e problemas](${GITHUB})
- Contato: ${EMAIL}

## Opcional

- [Todos os artigos num arquivo só](${u("/llms-full.txt")})
`);
};
