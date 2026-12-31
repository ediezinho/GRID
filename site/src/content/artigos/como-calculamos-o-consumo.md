---
titulo: "De onde sai o km/L que aparece no painel"
seo: "Consumo em km/L pelo OBD2: como o cálculo é feito"
resumo: "Como calcular o consumo do carro pelo OBD2 com giro, pressão e temperatura, com um exemplo de conta e o jeito de deixar o km/L preciso."
destaque: "A maioria dos carros não informa o consumo pelo conector OBD2. O PITDASH calcula: estima o ar que entrou no motor, divide pela proporção ideal entre ar e combustível e compara com a velocidade. Sem ajuste, o km/L é uma estimativa. Registrando tanques cheios, o app corrige o fator do seu carro e o número se aproxima do que a bomba mostra."
pontos:
  - "Sem sensor de fluxo de ar, a conta usa giro, pressão no coletor, temperatura do ar e cilindrada."
  - "O combustível escolhido no perfil muda o resultado. Etanol e gasolina pedem quantidades de ar bem diferentes."
  - "Descer engatado, com o pé fora do acelerador, corta a injeção. O consumo vai a zero nessa hora."
  - "O jeito de deixar preciso é abastecer até encher duas vezes e registrar os litros."
para: "Quem quer entender ou melhorar a precisão do consumo mostrado no app"
secao: "Consumo"
data: 2026-12-30
atualizado: 2026-12-30
capa: consumo
palavras: ["consumo de combustível", "km/L", "calcular consumo OBD2", "sensor MAP", "sensor MAF", "gasolina E32"]
sobre:
  - { nome: "Relação ar-combustível", url: "https://en.wikipedia.org/wiki/Air%E2%80%93fuel_ratio" }
  - { nome: "Consumo de combustível em automóveis", url: "https://en.wikipedia.org/wiki/Fuel_economy_in_automobiles" }
perguntas:
  - { p: "Por que o km/L do app é diferente do computador de bordo?", r: "Os dois são estimativas feitas de jeitos diferentes. O computador de bordo sabe quanto tempo cada bico ficou aberto, e o app calcula pelo ar. A referência para os dois é a bomba: encha o tanque, rode, encha de novo e divida os quilômetros pelos litros." }
  - { p: "Por que aparece 99,9 km/L em descidas?", r: "Porque a injeção foi cortada. Com o carro engatado e o pé fora do acelerador, o motor é empurrado pelas rodas e não gasta combustível. O km/L daria infinito, então o app para em 99,9." }
  - { p: "Descer em ponto morto economiza?", r: "Em carros com injeção, em geral não. Em ponto morto o motor precisa de combustível para se manter ligado, enquanto engatado a injeção corta. Além disso, descer desengrenado é infração média no Código de Trânsito e tira o freio motor." }
  - { p: "Etanol sempre gasta mais?", r: "Em litros, sim. O etanol tem perto de 30% menos energia por litro que a gasolina pura. O que decide no posto é o preço por quilômetro, não o km/L." }
  - { p: "Preciso de um carro com sensor de fluxo de ar?", r: "Não. Com giro, pressão no coletor e temperatura do ar o app chega ao mesmo resultado por outro caminho, desde que a cilindrada esteja certa no perfil." }
fontes:
  - { nome: "Wikipédia: PIDs do OBD-II, com as fórmulas de cada sensor (em inglês)", url: "https://en.wikipedia.org/wiki/OBD-II_PIDs" }
  - { nome: "Patente US8340925: cálculo de consumo pelo OBD (em inglês)", url: "https://patents.google.com/patent/US8340925" }
  - { nome: "Departamento de Energia dos EUA: manual de misturas com etanol (PDF, em inglês)", url: "https://afdc.energy.gov/files/u/publication/ethanol_handbook.pdf" }
  - { nome: "Resolução CNPE nº 9/2026: 32% de etanol na gasolina comum (PDF)", url: "https://www.gov.br/mme/pt-br/assuntos/conselhos-e-comites/cnpe/resolucoes-do-cnpe/2026/resolucao-9-dou.pdf" }
  - { nome: "Agência Brasil: teor de etanol na gasolina sobe para 32% por 180 dias", url: "https://agenciabrasil.ebc.com.br/economia/noticia/2026-07/conselho-eleva-de-30-para-32-teor-de-etanol-na-gasolina-por-180-dias" }
  - { nome: "Código de Trânsito Brasileiro, artigo 231", url: "https://www.legjur.com/legislacao/art/lei_00095031997-231" }
  - { nome: "Wikipédia: direção econômica e corte de injeção (em inglês)", url: "https://en.wikipedia.org/wiki/Energy-efficient_driving" }
---

A maioria dos carros não informa o consumo pelo conector OBD2. O que eles informam é o suficiente para calcular.

## A ideia em uma frase

O motor precisa de uma proporção quase fixa entre ar e combustível, e a central trabalha o tempo todo para manter essa proporção. Se sabemos quanto ar entrou, sabemos quanto combustível foi junto.

## Quanto ar entrou no motor

O PITDASH usa a melhor informação que o seu carro oferecer, nesta ordem:

1. **A própria vazão de combustível**, em alguns carros mais novos. Aqui não há o que calcular.
2. **O sensor de fluxo de ar (MAF)**, que mede a massa de ar na entrada.
3. **Giro, pressão no coletor (MAP) e temperatura do ar.** Com a cilindrada do motor, dá para estimar a massa de ar de cada volta.

Por isso o app pede a cilindrada no perfil do carro. No terceiro caso, ela entra direto na conta.

## A conta, com um exemplo

Esta é a fórmula do terceiro caso, conhecida como velocidade-densidade:

> ar (g/s) = giro ÷ 120 × cilindrada (L) × enchimento × pressão (kPa) × 28,97 ÷ (8,314 × temperatura em kelvin)

O enchimento diz quanto do cilindro o motor consegue encher de ar. O app começa em 0,82, um valor comum para motor aspirado.

Um motor 1.6 a gasolina, a 80 km/h, com 2.500 rpm, 45 kPa no coletor e ar a 35 °C:

| Passo | Conta | Resultado |
| --- | --- | --- |
| Ar que entra | fórmula acima | 13,9 g/s |
| Gasolina | 13,9 ÷ 12,9 | 1,08 g/s |
| Em litros por hora | 1,08 × 3.600 ÷ 758 | 5,1 L/h |
| Consumo | 80 km/h ÷ 5,1 L/h | 15,6 km/L |

O app refaz essa conta a cada leitura e soma tudo para chegar à média do trajeto.

## O combustível muda tudo

Cada combustível pede uma quantidade de ar. Estes são os valores que o app usa:

| Combustível no perfil | Ar por grama | Densidade |
| --- | --- | --- |
| **Gasolina (BR)** | 12,9 | 758 g/L |
| **Etanol** | 8,4 | 809 g/L |
| **Gasolina E10** | 14,1 | 748 g/L |

A gasolina pura pediria 14,7. A brasileira pede menos porque leva etanol, que já tem oxigênio na composição.

**Sobre a gasolina atual:** o valor do app considera 30% de etanol. Desde 1º de agosto de 2026, a gasolina comum leva 32%, por uma [medida temporária do CNPE](https://www.gov.br/mme/pt-br/assuntos/conselhos-e-comites/cnpe/resolucoes-do-cnpe/2026/resolucao-9-dou.pdf). Pelas nossas contas, a diferença no resultado fica abaixo de 1%, menor que a de outros fatores, e a correção pelo tanque cheio a absorve.

## Quando o consumo vai a zero

Ao tirar o pé com o carro engatado, a injeção corta: as rodas empurram o motor e ele não precisa de combustível. O app reconhece esse momento pela pressão baixa no coletor, com giro alto e carro andando.

É por isso que descer engatado gasta menos do que em ponto morto. Descer desengrenado também é [infração média](https://www.legjur.com/legislacao/art/lei_00095031997-231), pelo artigo 231 do Código de Trânsito.

## O que atrapalha a precisão

- **Cilindrada ou combustível errados** no perfil do carro.
- **Enchimento diferente do padrão**, comum em motor com turbo ou modificado.
- **Mistura enriquecida** em aceleração forte e com o motor frio.
- **Velocidade do carro com erro**, por pneu de outra medida.

A conta já usa a correção de mistura que a central está aplicando, o que elimina parte desses erros.

## Como deixar o km/L preciso

Sem ajuste, trate o número como estimativa. Para corrigir pela bomba:

1. Encha o tanque e registre em **Combustível**, marcando tanque cheio.
2. Rode normalmente, sempre com o leitor conectado.
3. Encha de novo e registre os litros que a bomba marcou.

O app compara os litros reais com os que calculou e ajusta o fator do seu carro. A cada tanque cheio ele fica mais perto. Se puder, use a mesma bomba e pare no primeiro clique.

## Potência e torque também são estimativas

Eles saem da mesma massa de ar e servem para comparar: antes e depois de uma mudança, um dia quente e um dia frio. Para o número absoluto, só um dinamômetro.
