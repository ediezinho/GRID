# PITDASH

**[pitdash.app](https://pitdash.app)**

Painel OBD2 para Android, multimídia do carro e Android Auto. Lê o carro por um leitor OBD2 (Bluetooth ou Wi-Fi), o GPS e os sensores do aparelho.

## O que já faz

- **Painel**: páginas que passam com o dedo, cards que se encaixam sozinhos na tela, cada um com ícone e menu próprio (sensor, visual, tamanho). Cor, tema claro, escuro ou automático e presets salvos.
- **Cards**: relógio, barra, número, gráfico, força G, minimapa, câmera, arrancada, volta, consumo, troca de marcha (luzes do verde ao vermelho com aviso de avançar ou reduzir) e análise (até 8 sensores juntos em radar, linhas, colunas ou barras, com pico e média do período).
- **Garagem**: vários carros por piloto (P1, P2...), cada um com as suas marcas. Dá para dizer que está num carro alugado, de amigo ou em test drive, e o trajeto fica no carro certo.
- **Conta opcional**: entrar com Google, e-mail ou telefone, foto e nome de usuário no card, e o card de piloto enviado como link com prévia grande.
- **Alertas**: toda falha da ECU, motor quente, bateria sem carga, recordes e tempos batidos por amigos ficam registrados.
- **Minimapa**: a sua rota desde a partida, com velocidade em cada ponto. Usa OpenStreetMap e guarda no aparelho as regiões por onde você passa.
- **Instrumento em L**: conta-giros ou velocímetro que abraça os outros cards, como nos painéis de moto. O canto livre pode ser qualquer um dos quatro, e o que você arrasta para dentro se ajusta sozinho.
- **Trajetos**: grava sozinho e junta por dia, com a soma e os trajetos daquele dia. Dá para nomear, favoritar, filtrar e buscar por nome ou data.
- **Imagem para compartilhar**: mapa, traçado, gráfico, arrancadas e números sobre uma cor, foto ou vídeo seu, ou sem fundo. Tudo se move com o dedo, e os 300 m em volta da saída e da chegada ficam escondidos.
- **Percursos**: circuito ou ponto a ponto, criado dirigindo. Voltas e fantasma do melhor tempo. Compartilhe por arquivo `.pitdash`.
- **Carro**: consumo, custo, abastecimentos, códigos de falha (ler e apagar), todos os sensores e sensores próprios por fórmula.
- **Demonstração**: um carro simulado dá voltas em Interlagos, sem leitor.

## Instalar

Baixe o APK mais novo em [Releases](https://github.com/ediezinho/GRID/releases/latest).

**Celular ou multimídia:** copie o APK, abra e permita a instalação de fontes desconhecidas. Precisa de Android 7 ou mais novo. No PITDASH, toque em **Conectar** e escolha o leitor. Se pedir senha, tente `1234` ou `0000`.

O leitor atende um aparelho por vez: feche o Car Scanner antes e escolha entre celular e multimídia.

**Android Auto:** num carro de verdade, o Android Auto só mostra este tipo de app quando ele vem da Google Play. O APK instalado à mão não aparece lá, mesmo com "Fontes desconhecidas" ligado ([documentação](https://developer.android.com/training/cars/testing)). O caminho é o teste interno da Play:

1. Crie uma conta de desenvolvedor na Google Play Console.
2. Crie o app e envie `PITDASH-x.y.z-play.aab` em **Teste interno**.
3. Adicione o seu e-mail como testador e instale pelo link que a Play gera.

O PITDASH ocupa o espaço do mapa, no lugar do Waze, e a música continua no app dela.

Enquanto não tiver a conta, dá para ver no computador com o [Desktop Head Unit](https://developer.android.com/training/cars/testing/dhu).

## Atualizar

O APK procura versões novas nas Releases deste repositório (`grid.updateRepo` em `gradle.properties`), que precisa ser público.

1. Mude `versionText` em `app/build.gradle.kts`.
2. Crie e envie a tag: `git tag v0.2.0 && git push origin v0.2.0` (ou crie a Release com essa tag pelo site do GitHub).
3. O GitHub Actions testa, assina e publica. O app avisa em **Ajustes**.

Segredos do repositório (Settings → Secrets → Actions): `GRID_KEYSTORE_BASE64` (o `.jks` em base64), `GRID_STOREPASSWORD`, `GRID_KEYALIAS` e `GRID_KEYPASSWORD`.

**Guarde a chave de assinatura.** O Android só atualiza um app assinado com a mesma chave. Se ela se perder, será preciso desinstalar e instalar de novo, perdendo os dados. A chave nunca vai para o repositório.

## Site e servidor

O site fica em `site/` (Astro) e a API em `server/` (Cloudflare Workers). Os dois saem juntos, num endereço só, a cada envio para a `main` que mexe neles.

- Links das lojas e código Pix da doação: `site/src/config.ts`. Loja sem link fica com o botão desativado, com "em breve".
- Mapa de entidades: `site/src/data/entidades.ts` gera `/entidades` e `/entidades.json`. Artigo novo entra sozinho, ligado aos assuntos do campo `sobre`.
- Artigo novo: um arquivo `.md` em `site/src/content/artigos/`. O cabeçalho pede resumo, pontos principais, perguntas e fontes; deles saem o quadro da página, os dados estruturados e a versão em texto para IAs (`/artigos/nome.md` e `/llms.txt`). Ao mudar um texto, atualize `atualizado`.
- Endereço: https://pitdash.app, definido em `site/astro.config.mjs`. O endereço `workers.dev` leva para ele.
- Vídeos: gravados do app de verdade por `SiteMediaTest` e preparados por `site/scripts/media.sh`.

```bash
cd site && npm install && npm run dev
```

## Desenvolver

JDK 17 ou mais novo e Android SDK 36.

```bash
./gradlew :core:test :app:testSideloadDebugUnitTest
```

```bash
./gradlew :app:assembleSideloadRelease
```

Para assinar no computador, crie `keystore.properties` na raiz com `storeFile`, `storePassword`, `keyAlias` e `keyPassword`.

- `core`: Kotlin puro, sem Android. Protocolo OBD2, fórmulas, cálculos, mapa, percursos e grade. É a parte que serve para o iOS.
- `app`: telas em Compose, Bluetooth, GPS, câmera e Android Auto. A versão `sideload` se atualiza pelo GitHub, e a `play` vai para a loja.

## Uso responsável

Configure o app com o carro parado. Tempos de volta e arrancada são para pista fechada.

## Licenças de terceiros

- Fonte [Saira](https://github.com/Omnibus-Type/Saira): SIL Open Font License 1.1
- Ícones [Lucide](https://lucide.dev): ISC
- Mapa: © colaboradores do [OpenStreetMap](https://www.openstreetmap.org/copyright) (ODbL), esquema [OpenMapTiles](https://openmaptiles.org), servido por [OpenFreeMap](https://openfreemap.org)
