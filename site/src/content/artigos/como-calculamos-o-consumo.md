---
titulo: "De onde sai o km/L que aparece no painel"
resumo: "Muito carro não informa o consumo pelo conector. Veja a conta que o PITDASH faz com giro, pressão e temperatura, e como deixá-la precisa."
data: 2026-12-30
capa: consumo
---

A maioria dos carros não informa o consumo pelo conector OBD2. O que eles informam é o suficiente para calcular.

## A ideia

O motor precisa de uma proporção quase fixa entre ar e combustível, e a central trabalha o tempo todo para manter essa proporção. Se sabemos quanto ar entrou, sabemos quanto combustível foi junto.

## Quanto ar entrou

O PITDASH usa a melhor informação que o seu carro oferecer, nesta ordem:

1. **A própria vazão de combustível**, em alguns carros mais novos. Aqui não há o que calcular.
2. **O sensor de fluxo de ar**, que pesa o ar na entrada.
3. **Giro, pressão no coletor e temperatura do ar.** Com a cilindrada do motor, dá para estimar a massa de ar de cada volta.

Por isso o app pede a cilindrada no perfil do carro. No terceiro caso, ela entra direto na conta.

## De ar para litros

O tipo de combustível muda tudo. A gasolina brasileira, com etanol na mistura, pede menos ar por grama do que a gasolina pura, e o etanol pede bem menos. Escolha o certo no perfil.

A conta também usa a correção que a central está aplicando na mistura e percebe quando você tira o pé com o carro engatado. Nessa hora a injeção corta e o consumo é zero. É por isso que descer engatado gasta menos do que em ponto morto.

## Como deixar preciso

Sem ajuste, trate o número como estimativa. Para corrigir pela bomba:

1. Encha o tanque e registre em **Combustível**, marcando tanque cheio.
2. Rode normalmente, sempre com o leitor conectado.
3. Encha de novo e registre os litros que a bomba marcou.

O app compara os litros reais com os que calculou e ajusta o fator do seu carro. A cada tanque cheio ele fica mais perto.

## Potência e torque também são estimativas

Eles saem da mesma massa de ar e servem para comparar: antes e depois de uma mudança, um dia quente e um dia frio. Para o número absoluto, só um dinamômetro.
