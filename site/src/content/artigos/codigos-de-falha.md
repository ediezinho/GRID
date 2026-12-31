---
titulo: "Luz da injeção acesa: como ler o código de falha"
seo: "Luz da injeção acesa: o que fazer e como ler o código"
resumo: "Luz da injeção fixa ou piscando? Veja quando parar o carro, como ler códigos como P0420 e P0171 e por que apagar não resolve."
destaque: "Luz da injeção piscando indica falha grave em andamento, como um cilindro sem queimar: alivie o acelerador e pare em lugar seguro. Luz fixa indica um defeito registrado: em geral dá para seguir com calma até a oficina. O código, como P0420, aponta onde procurar, não qual peça trocar. Apagar sem consertar só adia o problema."
pontos:
  - "Piscando: pare assim que for seguro. O combustível que não queimou pode destruir o catalisador."
  - "Fixa: leia o código e agende o conserto. Se acender junto a luz de temperatura ou de óleo, pare e desligue o motor."
  - "Códigos que começam com P0 valem para todas as marcas. Os P1 são próprios da montadora."
  - "Anote o código antes de apagar. Sem ele, a oficina perde a melhor pista."
para: "Quem viu a luz da injeção acender e quer entender o código antes de ir à oficina"
secao: "Diagnóstico"
data: 2026-12-30
atualizado: 2026-12-30
capa: luz
palavras: ["luz da injeção", "código de falha", "P0420", "P0171", "P0300", "OBD2", "scanner automotivo"]
sobre:
  - { nome: "Diagnóstico de bordo (OBD)", url: "https://en.wikipedia.org/wiki/On-board_diagnostics" }
  - { nome: "Luz de mau funcionamento (MIL)", url: "https://en.wikipedia.org/wiki/Check_engine_light" }
perguntas:
  - { p: "Posso viajar com a luz da injeção acesa?", r: "Com a luz piscando, não. Com a luz fixa e o carro andando normalmente, dá para chegar a uma oficina com calma, mas não é boa ideia começar uma viagem longa sem saber o código. Se houver perda de força, trepidação, fumaça ou outra luz vermelha, pare." }
  - { p: "A luz apagou sozinha. O defeito sumiu?", r: "Talvez. A central apaga a luz quando repete o teste algumas vezes e não encontra mais a falha. O código costuma continuar guardado por um tempo, então vale ler mesmo com a luz apagada." }
  - { p: "Desligar a bateria apaga o código?", r: "Em muitos carros apaga os códigos comuns, mas o defeito continua e a luz volta. Os códigos permanentes, presentes em carros mais novos, não saem com a bateria nem com o leitor. E você ainda perde ajustes que a central aprendeu." }
  - { p: "O código diz qual peça trocar?", r: "Não. Ele diz qual teste falhou. P0171 significa mistura pobre, e isso pode ser uma mangueira rachada, um filtro entupido ou uma bomba fraca. Trocar peça só pelo código é o jeito mais caro de consertar." }
  - { p: "Preciso ligar o motor para ler o código?", r: "Não. Basta ligar a chave até as luzes do painel acenderem. Para apagar códigos, o motor precisa estar desligado e a chave ligada." }
fontes:
  - { nome: "EPA: o que significa a luz do motor fixa e piscando (PDF, em inglês)", url: "https://www.epa.gov/sites/default/files/2013-08/documents/420f02016.pdf" }
  - { nome: "Bureau of Automotive Repair, Califórnia: códigos permanentes (em inglês)", url: "https://www.bar.ca.gov/arsc/newsletters/newsletter/spring-2019/permanent-diagnostic-trouble-codes" }
  - { nome: "CSS Electronics: OBD2 explicado (em inglês)", url: "https://www.csselectronics.com/pages/obd2-explained-simple-intro" }
  - { nome: "Wikipédia: PIDs e serviços do OBD-II (em inglês)", url: "https://en.wikipedia.org/wiki/OBD-II_PIDs" }
---

Quando a luz da injeção acende, a central do motor fez um teste, não gostou do resultado e guardou um código. Ele não diz qual peça trocar, mas diz onde procurar.

## A luz está fixa ou piscando?

Essa é a primeira pergunta, porque muda o que você faz agora.

| Como está a luz | O que costuma ser | O que fazer |
| --- | --- | --- |
| **Piscando** | Falha de ignição forte: a mistura não queima em um cilindro | Alivie o acelerador, pare em lugar seguro e chame ajuda |
| **Fixa, carro normal** | Defeito registrado, sem urgência imediata | Leia o código e marque a oficina |
| **Fixa, com luz de temperatura ou óleo** | Risco para o motor | Pare e desligue o motor |
| **Fixa, com perda de força ou trepidação** | Defeito que já afeta o funcionamento | Dirija o mínimo possível |

Na luz piscando, o combustível que não queimou vai para o escapamento e superaquece o catalisador. A [agência ambiental dos Estados Unidos](https://www.epa.gov/sites/default/files/2013-08/documents/420f02016.pdf) descreve esse caso como problema grave, para resolver o quanto antes.

## Como ler o código, passo a passo

1. Estacione, desligue o carro e encaixe o leitor no [conector OBD2](/artigos/o-que-e-obd2).
2. Ligue a chave até as luzes do painel acenderem. O motor pode ficar desligado.
3. Conecte o app e abra **Diagnóstico**.
4. Anote o código e o tipo: confirmado, pendente ou permanente.
5. Veja também o quadro congelado, se houver. Ele guarda giro, temperatura e velocidade do momento em que a falha apareceu.

## O que cada parte do código significa

Pegue o P0420:

| Parte | O que diz |
| --- | --- |
| **P** | O sistema. P é motor e câmbio, B é carroceria, C é chassi e U é a rede entre módulos |
| **0** | Quem definiu o código. 0 é padrão, igual em todas as marcas; 1 é da montadora |
| **4** | O assunto. Aqui, controle de emissões |
| **20** | O defeito dentro daquele assunto |

O terceiro caractere dos códigos P0 ajuda a se localizar: 1 e 2 são ar e combustível, 3 é ignição, 4 é emissões, 5 é marcha lenta e velocidade, 6 é a própria central, 7 e 8 são câmbio.

## Os códigos mais comuns e por onde começar

| Código | O que significa | Comece por |
| --- | --- | --- |
| **P0171** | Mistura pobre: ar demais ou combustível de menos | Mangueiras de vácuo, filtro e bomba de combustível |
| **P0300** | Falha de ignição em vários cilindros | Velas, cabos, bobinas e combustível ruim |
| **P0301 a P0304** | Falha de ignição; o final é o número do cilindro | Vela e bobina daquele cilindro |
| **P0420** | Catalisador com baixa eficiência | Vazamento no escapamento e sonda lambda, antes do catalisador |
| **P0128** | Motor abaixo da temperatura normal | Válvula termostática presa aberta |
| **P0135 e P0141** | Aquecedor da sonda lambda | Fusível, conector e a própria sonda |
| **P0455** | Vazamento grande de vapor de combustível | Tampa do tanque mal fechada |

A ordem importa. Comece pelo que é barato e fácil de conferir. No P0420, por exemplo, um vazamento no escapamento engana a sonda e pode condenar um catalisador bom.

## Confirmado, pendente e permanente

- **Pendente:** a falha apareceu, mas a central ainda está observando. A luz pode nem ter acendido.
- **Confirmado:** a falha se repetiu e acendeu a luz.
- **Permanente:** existe em carros mais novos. Segundo o [órgão que cuida da inspeção na Califórnia](https://www.bar.ca.gov/arsc/newsletters/newsletter/spring-2019/permanent-diagnostic-trouble-codes), não sai com o leitor nem desligando a bateria. Só some depois do conserto, quando a central repete o teste e aprova.

## Apagar o código resolve?

Não. Apagar limpa a memória e zera os testes de emissões, mas o defeito continua lá e a luz volta. Você também perde o quadro congelado, que ajudaria no diagnóstico.

A ordem certa é anotar, consertar, apagar e rodar alguns dias. Se o código não voltar, o conserto funcionou.

## Como o PITDASH mostra as falhas

Em **Diagnóstico**, o app lê os códigos guardados e os pendentes, com a explicação em português. Em carros com rede CAN, ele também lê os permanentes. Os que aparecem com você dirigindo vão para **Alertas** e ficam registrados mesmo que a luz apague sozinha. O app só apaga códigos quando você toca em Apagar e confirma.

*Este texto ajuda a entender o código e a conversar com a oficina. Ele não substitui o diagnóstico de um profissional.*
