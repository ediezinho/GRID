import { getCollection } from "astro:content";
import { APK, AUTOR, GITHUB, INSTAGRAM, RESUMO } from "../config";

/**
 * As pessoas, funções e assuntos do PITDASH e como eles se ligam.
 * Daqui saem /entidades, /entidades.json e os assuntos dos artigos nos dados estruturados.
 */
export type Grupo = "projeto" | "funcoes" | "assuntos" | "artigos";
export interface Entidade {
  id: string; nome: string; grupo: Grupo; tipo: string; schema: string; texto: string;
  /** Endereço único da entidade. Sem ele, vale /entidades#id. */
  ref?: string;
  /** Página que fala dela no site. */
  pagina?: string;
  /** A mesma coisa em bases públicas. */
  iguais?: string[];
  outros?: string[];
}
export const GRUPOS: Record<Grupo, string> = { projeto: "Quem faz", funcoes: "O que o app faz", assuntos: "Assuntos do carro", artigos: "Artigos" };

const wiki = (p: string, q?: string) => [`https://en.wikipedia.org/wiki/${p}`, ...(q ? [`https://www.wikidata.org/wiki/${q}`] : [])];
const funcao = (id: string, nome: string, texto: string): Entidade => ({ id, nome, texto, grupo: "funcoes", tipo: "Função do app", schema: "DefinedTerm", pagina: "/#recursos" });
const assunto = (id: string, nome: string, tipo: string, texto: string, iguais: string[] = [], outros: string[] = []): Entidade => ({ id, nome, tipo, texto, iguais, outros, grupo: "assuntos", schema: "DefinedTerm" });

const FIXAS: Entidade[] = [
  { id: "eduardo", nome: AUTOR.nome, grupo: "projeto", tipo: "Pessoa", schema: "Person", texto: `${AUTOR.cargo}. ${AUTOR.sobre}`, ref: AUTOR.url, pagina: AUTOR.url, iguais: [AUTOR.linkedin] },
  { id: "projeto", nome: "Projeto PITDASH", grupo: "projeto", tipo: "Organização", schema: "Organization", texto: "Projeto independente brasileiro que faz o aplicativo e este site.", ref: "/#org", pagina: "/sobre", iguais: [INSTAGRAM, GITHUB] },
  { id: "app", nome: "PITDASH", grupo: "projeto", tipo: "Aplicativo", schema: "MobileApplication", texto: RESUMO, ref: "/#app", pagina: "/" },

  funcao("painel", "Painel personalizável", "Cards de giro, velocidade e sensores que cada pessoa arrasta, aumenta e pinta com a cor que quiser."),
  funcao("falhas", "Leitura de falhas", "Lê os códigos guardados pela central, explica cada um e avisa quando surge um novo."),
  funcao("consumo", "Cálculo de consumo", "Estima km/L e custo a partir dos sensores e se corrige com os abastecimentos anotados."),
  funcao("minimapa", "Minimapa", "Mapa que gira com o carro e pinta o caminho feito."),
  funcao("trajetos", "Registro de trajetos", "Guarda rota, velocidade e consumo de cada saída. Dá para compartilhar em imagem ou vídeo."),
  { ...funcao("percursos", "Percursos com fantasma", "Repete um percurso e compara, ao vivo, com o seu melhor tempo."), pagina: "/#percursos" },

  assunto("obd2", "OBD2", "Sistema de diagnóstico", "Diagnóstico de bordo do carro, acessado por um conector de 16 pinos perto do volante.", wiki("On-board_diagnostics", "Q57573"), ["OBD-II", "Diagnóstico de bordo"]),
  assunto("leitor", "Leitor OBD2", "Aparelho", "Peça que encaixa no conector OBD2 e leva os dados do carro para o celular por Bluetooth ou Wi-Fi.", [], ["Adaptador OBD2", "Scanner OBD2"]),
  assunto("central", "Central do motor", "Peça do carro", "Computador que controla o motor, testa os sensores e responde às perguntas do leitor.", wiki("Engine_control_unit"), ["ECU", "Módulo de injeção"]),
  assunto("codigo", "Código de falha", "Informação do carro", "Código de cinco caracteres, como P0420, que a central guarda quando um teste dá errado.", [], ["DTC"]),
  assunto("luz", "Luz da injeção", "Aviso do painel", "Luz que a central acende quando encontra uma falha que afeta o motor ou as emissões.", wiki("Check_engine_light", "Q1949852"), ["MIL"]),
  assunto("mistura", "Relação ar-combustível", "Medida", "Quanto ar o motor usa para queimar uma quantidade de combustível. Muda da gasolina para o etanol.", wiki("Air%E2%80%93fuel_ratio", "Q178895"), ["AFR"]),
  assunto("maf", "Sensor MAF", "Sensor", "Mede a massa de ar que entra no motor.", wiki("Mass_flow_sensor", "Q1854812"), ["Sensor de fluxo de ar"]),
  assunto("map", "Sensor MAP", "Sensor", "Mede a pressão no coletor de admissão. Com o giro e a temperatura, dá para estimar o ar.", wiki("MAP_sensor"), ["Sensor de pressão do coletor"]),
  assunto("km-l", "Consumo de combustível", "Medida", "Distância rodada com cada litro, em km/L.", wiki("Fuel_economy_in_automobiles"), ["km/L"]),
  assunto("ble", "Bluetooth de baixa energia", "Conexão sem fio", "Tipo de Bluetooth que gasta pouca bateria, usado por parte dos leitores OBD2.", wiki("Bluetooth_Low_Energy"), ["Bluetooth LE", "BLE"]),
  assunto("gps", "GPS", "Localização", "Dá a posição e a velocidade mesmo sem leitor OBD2.", wiki("Global_Positioning_System")),
  assunto("osm", "OpenStreetMap", "Mapa aberto", "Base de mapas feita por colaboradores, de onde vêm as ruas do minimapa.", wiki("OpenStreetMap", "Q936"), ["OSM"]),
  assunto("android", "Android", "Sistema operacional", "Sistema do celular, do tablet e de muitas multimídias. O app pede a versão 7 ou mais nova.", wiki("Android_(operating_system)", "Q94")),
  assunto("apk", "APK", "Formato de arquivo", "Arquivo de instalação de apps do Android. Hoje é por ele que o PITDASH é instalado.", wiki("Apk_(file_format)")),
];

/** Os verbos do mapa. A chave é o nome da propriedade no JSON. */
export const VERBOS = {
  fundou: "fundou", escreve: "assina", desenvolve: "desenvolve", oferece: "oferece", funcionaEm: "funciona em", recebeDadosDe: "recebe dados de", instaladoPor: "é instalado por",
  usa: "usa", mostra: "mostra", mostraDadosDe: "mostra dados de", explica: "explica", encaixaEm: "encaixa no conector", conectaPor: "pode conectar por", respondePor: "responde por", guarda: "guarda", acende: "acende", indica: "indica", informa: "informa",
} as const;
export type Verbo = keyof typeof VERBOS;
export type Relacao = [de: string, verbo: Verbo, para: string];

const RELACOES: Relacao[] = [
  ["eduardo", "fundou", "projeto"], ["projeto", "desenvolve", "app"],
  ["app", "oferece", "painel"], ["app", "oferece", "falhas"], ["app", "oferece", "consumo"], ["app", "oferece", "minimapa"], ["app", "oferece", "trajetos"], ["app", "oferece", "percursos"],
  ["app", "recebeDadosDe", "leitor"], ["app", "funcionaEm", "android"], ["app", "instaladoPor", "apk"],
  ["painel", "mostraDadosDe", "obd2"], ["painel", "mostraDadosDe", "gps"], ["falhas", "mostra", "codigo"], ["consumo", "mostra", "km-l"], ["consumo", "usa", "mistura"], ["consumo", "usa", "maf"], ["consumo", "usa", "map"],
  ["minimapa", "usa", "osm"], ["minimapa", "usa", "gps"], ["trajetos", "usa", "gps"], ["percursos", "usa", "gps"],
  ["leitor", "encaixaEm", "obd2"], ["leitor", "conectaPor", "ble"], ["central", "respondePor", "obd2"], ["central", "guarda", "codigo"], ["central", "acende", "luz"], ["luz", "indica", "codigo"], ["maf", "informa", "central"], ["map", "informa", "central"],
];
/** O que cada artigo explica além dos assuntos do próprio cabeçalho. */
const EXTRAS: Record<string, string[]> = {
  "codigos-de-falha": ["codigo", "falhas", "central"], "como-calculamos-o-consumo": ["consumo", "maf", "map"], "como-escolher-leitor-obd2": ["leitor"],
  "instalar-no-celular-e-na-multimidia": ["app", "leitor"], "o-que-e-obd2": ["leitor"],
};

const igual = (url: string) => FIXAS.find((e) => e.grupo === "assuntos" && e.iguais?.some((u) => decodeURI(u) === decodeURI(url)));
/** O endereço único de um assunto, para os artigos apontarem para a mesma entidade. */
export const refDoAssunto = (url: string) => { const e = igual(url); return e && `/entidades#${e.id}`; };

export async function mapa(): Promise<{ entidades: Entidade[]; relacoes: Relacao[] }> {
  const artigos = (await getCollection("artigos")).sort((a, b) => a.id.localeCompare(b.id));
  const entidades = [...FIXAS, ...artigos.map((a): Entidade => ({ id: a.id, nome: a.data.titulo, grupo: "artigos", tipo: "Artigo", schema: "BlogPosting", texto: a.data.resumo, ref: `/artigos/${a.id}#artigo`, pagina: `/artigos/${a.id}` }))];
  const relacoes: Relacao[] = [...RELACOES, ...artigos.flatMap((a): Relacao[] => [
    ["eduardo", "escreve", a.id],
    ...[...new Set([...a.data.sobre.flatMap((s) => igual(s.url)?.id ?? []), ...(EXTRAS[a.id] ?? [])])].map((x): Relacao => [a.id, "explica", x]),
  ])];
  const ids = new Set(entidades.map((e) => e.id));
  for (const [de, , para] of relacoes) if (!ids.has(de) || !ids.has(para)) throw new Error(`Relação com entidade que não existe: ${de} → ${para}`);
  return { entidades, relacoes };
}

type Mapa = Awaited<ReturnType<typeof mapa>>;

/** Cada entidade só com tipos e campos de schema.org, para os dados estruturados das páginas. */
export function nos({ entidades, relacoes }: Mapa, site: URL): Record<string, unknown>[] {
  const abs = (p: string) => new URL(p, site).href; const ref = (id: string) => { const e = entidades.find((x) => x.id === id)!; return abs(e.ref ?? `/entidades#${id}`); };
  const proprios: Record<string, object> = {
    projeto: { founder: { "@id": ref("eduardo") } },
    app: { author: { "@id": ref("projeto") }, operatingSystem: "Android 7.0 ou mais novo", applicationCategory: "UtilitiesApplication", downloadUrl: APK, offers: { "@type": "Offer", price: "0", priceCurrency: "BRL" } },
  };
  return entidades.map((e) => ({
    "@id": ref(e.id), "@type": e.schema, name: e.nome, description: e.texto, disambiguatingDescription: e.tipo,
    ...(e.outros?.length ? { alternateName: e.outros } : {}), ...(e.pagina ? { url: abs(e.pagina) } : {}), ...(e.iguais?.length ? { sameAs: e.iguais } : {}),
    ...(e.schema === "DefinedTerm" ? { inDefinedTermSet: { "@id": abs("/entidades#termos") } } : {}), ...proprios[e.id],
    ...(e.grupo === "artigos" ? { headline: e.nome, author: { "@id": ref("eduardo") }, about: relacoes.filter(([de, v]) => de === e.id && v === "explica").map(([, , p]) => ({ "@id": ref(p) })) } : {}),
  }));
}
export const termos = (site: URL) => ({ "@type": "DefinedTermSet", "@id": new URL("/entidades#termos", site).href, name: "Mapa de entidades do PITDASH", description: "Pessoas, funções, assuntos e artigos do PITDASH e como eles se ligam.", url: new URL("/entidades", site).href, inLanguage: "pt-BR" });

/** O mapa em JSON-LD: o padrão de schema.org mais as ligações, com os verbos do próprio mapa. */
export function emJson(m: Mapa, site: URL): object {
  const lista = nos(m, site); const ref = new Map(m.entidades.map((e, i) => [e.id, lista[i]!["@id"] as string]));
  m.relacoes.forEach(([de, v, para]) => { const no = lista[m.entidades.findIndex((e) => e.id === de)]!; no[v] = [...((no[v] as string[]) ?? []), ref.get(para)!]; });
  const verbos = Object.fromEntries(Object.keys(VERBOS).map((v) => [v, { "@id": new URL(`/entidades#${v}`, site).href, "@type": "@id" }]));
  return { "@context": ["https://schema.org", verbos], "@graph": [termos(site), ...lista] };
}
