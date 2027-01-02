package app.grid.core.model

/**
 * Fundos do card de piloto. No perfil vai só a [key]: um fundo que esta versão ainda não conhece aparece como o padrão,
 * sem perder a escolha de quem usa uma versão mais nova.
 */
enum class CardBack(val key: String, val label: String, val group: Group, /** Acompanha a cor escolhida no app. */ val tinted: Boolean = false) {
    LANES("", "Padrão", Group.OWN, true), PHOTO("photo", "Sua foto", Group.OWN),
    CHAINS("chains", "Correntes", Group.LIVE, true), FLAG("flag", "Bandeirada", Group.LIVE), DRIFT("drift", "Drift na serra", Group.LIVE),
    HEARTS("hearts", "Corações", Group.STILL), CHROME("chrome", "Cromado", Group.STILL, true), CARBON("carbon", "Carbono", Group.STILL, true), NUTS("nuts", "Oficina", Group.STILL), TRAILS("trails", "Rastros de luz", Group.STILL),
    RAIN("rain", "Chuva", Group.STILL), RETRO("retro", "Retrô", Group.STILL), FLAMES("flames", "Chamas", Group.STILL), BALLS("balls", "Esferas", Group.STILL, true);

    enum class Group(val label: String) { OWN("Seu estilo"), LIVE("Animados"), STILL("Estáticos") }
    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } ?: LANES }
}
