package app.grid.core.obd

object DtcText {
    fun describe(code: String): String = table[code] ?: when {
        code.startsWith("P03") && code.length == 5 && code[4].isDigit() && code[3] == '0' -> "Falha de ignição no cilindro ${code[4]}"
        code.startsWith("P0") || code.startsWith("P2") -> group(code)
        code.startsWith("P1") || code.startsWith("P3") -> "Código específico do fabricante"
        code.startsWith("C") -> "Falha de chassi (ABS, direção, suspensão)"
        code.startsWith("B") -> "Falha de carroceria (airbag, conforto)"
        else -> "Falha de comunicação entre módulos"
    }

    private fun group(c: String) = when (c.getOrNull(2)) {
        '0', '1', '2' -> "Falha na medição de ar ou combustível"
        '3' -> "Falha no sistema de ignição"
        '4' -> "Falha no controle de emissões"
        '5' -> "Falha no controle de velocidade ou marcha lenta"
        '6' -> "Falha interna do módulo ou saída auxiliar"
        else -> "Falha na transmissão"
    }

    private val table: Map<String, String> = """
P0010|Comando de válvulas: atuador de admissão (B1)
P0011|Comando de válvulas adiantado demais (B1)
P0012|Comando de válvulas atrasado demais (B1)
P0016|Virabrequim e comando fora de sincronismo (B1)
P0030|Aquecedor da sonda lambda B1S1: circuito
P0031|Aquecedor da sonda lambda B1S1: sinal baixo
P0032|Aquecedor da sonda lambda B1S1: sinal alto
P0036|Aquecedor da sonda lambda B1S2: circuito
P0037|Aquecedor da sonda lambda B1S2: sinal baixo
P0038|Aquecedor da sonda lambda B1S2: sinal alto
P0068|MAP/MAF não bate com a posição da borboleta
P0100|Sensor MAF: circuito
P0101|Sensor MAF: valor fora da faixa
P0102|Sensor MAF: sinal baixo
P0103|Sensor MAF: sinal alto
P0105|Sensor MAP: circuito
P0106|Sensor MAP: valor fora da faixa
P0107|Sensor MAP: sinal baixo
P0108|Sensor MAP: sinal alto
P0110|Temperatura do ar da admissão: circuito
P0111|Temperatura do ar da admissão: fora da faixa
P0112|Temperatura do ar da admissão: sinal baixo
P0113|Temperatura do ar da admissão: sinal alto
P0115|Temperatura da água: circuito
P0116|Temperatura da água: fora da faixa
P0117|Temperatura da água: sinal baixo
P0118|Temperatura da água: sinal alto
P0120|Sensor da borboleta (TPS): circuito
P0121|Sensor da borboleta (TPS): fora da faixa
P0122|Sensor da borboleta (TPS): sinal baixo
P0123|Sensor da borboleta (TPS): sinal alto
P0125|Motor não esquenta o suficiente para a malha fechada
P0128|Termostato: motor abaixo da temperatura normal
P0130|Sonda lambda B1S1: circuito
P0131|Sonda lambda B1S1: tensão baixa
P0132|Sonda lambda B1S1: tensão alta
P0133|Sonda lambda B1S1: resposta lenta
P0134|Sonda lambda B1S1: sem atividade
P0135|Aquecedor da sonda lambda B1S1
P0136|Sonda lambda B1S2: circuito
P0137|Sonda lambda B1S2: tensão baixa
P0138|Sonda lambda B1S2: tensão alta
P0139|Sonda lambda B1S2: resposta lenta
P0140|Sonda lambda B1S2: sem atividade
P0141|Aquecedor da sonda lambda B1S2
P0171|Mistura pobre (B1)
P0172|Mistura rica (B1)
P0174|Mistura pobre (B2)
P0175|Mistura rica (B2)
P0200|Circuito dos injetores
P0201|Injetor do cilindro 1: circuito
P0202|Injetor do cilindro 2: circuito
P0203|Injetor do cilindro 3: circuito
P0204|Injetor do cilindro 4: circuito
P0217|Motor superaquecido
P0219|Motor passou do giro máximo
P0230|Bomba de combustível: circuito primário
P0234|Turbo: pressão acima do limite
P0299|Turbo: pressão abaixo do esperado
P0300|Falha de ignição em vários cilindros
P0325|Sensor de detonação: circuito
P0326|Sensor de detonação: fora da faixa
P0327|Sensor de detonação: sinal baixo
P0328|Sensor de detonação: sinal alto
P0335|Sensor de rotação (CKP): circuito
P0336|Sensor de rotação (CKP): fora da faixa
P0340|Sensor de fase (CMP): circuito
P0341|Sensor de fase (CMP): fora da faixa
P0351|Bobina de ignição A
P0352|Bobina de ignição B
P0353|Bobina de ignição C
P0354|Bobina de ignição D
P0400|EGR: fluxo incorreto
P0401|EGR: fluxo insuficiente
P0402|EGR: fluxo excessivo
P0420|Catalisador com eficiência abaixo do limite (B1)
P0430|Catalisador com eficiência abaixo do limite (B2)
P0440|EVAP: falha no sistema de vapores
P0441|EVAP: fluxo de purga incorreto
P0442|EVAP: vazamento pequeno
P0443|EVAP: válvula de purga
P0446|EVAP: controle de ventilação
P0451|EVAP: sensor de pressão fora da faixa
P0452|EVAP: sensor de pressão com sinal baixo
P0453|EVAP: sensor de pressão com sinal alto
P0455|EVAP: vazamento grande (confira a tampa do tanque)
P0456|EVAP: vazamento muito pequeno
P0457|EVAP: vazamento, tampa do tanque solta
P0461|Boia do tanque: fora da faixa
P0462|Boia do tanque: sinal baixo
P0463|Boia do tanque: sinal alto
P0480|Ventoinha 1: circuito
P0500|Sensor de velocidade (VSS)
P0501|Sensor de velocidade: fora da faixa
P0505|Controle da marcha lenta
P0506|Marcha lenta abaixo do esperado
P0507|Marcha lenta acima do esperado
P0511|Atuador da marcha lenta (IAC): circuito
P0560|Tensão do sistema elétrico
P0562|Tensão do sistema baixa (alternador ou bateria)
P0563|Tensão do sistema alta (regulador)
P0600|Comunicação serial da ECU
P0601|ECU: erro na memória
P0603|ECU: erro na memória de adaptação
P0605|ECU: erro na memória ROM
P0606|ECU: falha no processador
P0700|Transmissão automática: há falha no módulo do câmbio
P0715|Câmbio: sensor de rotação de entrada
P0720|Câmbio: sensor de rotação de saída
P0725|Câmbio: sinal de rotação do motor
P0730|Câmbio: relação de marcha incorreta
P0740|Câmbio: embreagem do conversor de torque
P0741|Câmbio: conversor de torque travado em aberto
P0780|Câmbio: falha na troca de marchas
P1259|Honda: sistema VTEC
P1298|Honda: detector de carga elétrica (ELD), sinal alto
P1297|Honda: detector de carga elétrica (ELD), sinal baixo
P1361|Honda: sensor TDC, falha intermitente
P1362|Honda: sensor TDC, sem sinal
P1456|Honda: vazamento EVAP no lado do tanque
P1457|Honda: vazamento EVAP no lado do cânister
P1607|Honda: circuito interno da ECU
P2096|Catalisador B1: mistura pobre depois do catalisador
P2097|Catalisador B1: mistura rica depois do catalisador
P2135|Sensores da borboleta discordam entre si
P2195|Sonda B1S1 presa em pobre
P2196|Sonda B1S1 presa em rica
U0001|Rede CAN de alta velocidade
U0073|Rede CAN desligada
U0100|Sem comunicação com o módulo do motor
U0101|Sem comunicação com o módulo do câmbio
U0121|Sem comunicação com o ABS
U0140|Sem comunicação com o módulo de carroceria
""".trim().lines().associate { it.substringBefore('|') to it.substringAfter('|') }
}
