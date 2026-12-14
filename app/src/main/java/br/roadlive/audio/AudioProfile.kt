package br.roadlive.audio

enum class AudioProfile(val label: String) {
    ORIGINAL("Áudio original"),
    MUTE("Mudo"),
    ROAD_SOUND("Som da estrada (sem voz/música)");

    /**
     * Fragmento de filtro FFmpeg (-af) ou null quando o áudio é removido/mantido intacto.
     *
     * ROAD_SOUND — como funciona e LIMITES (seja transparente com o usuário):
     *  1. pan: cancela o canal central (voz/música mixadas ao centro em estéreo). Só funciona
     *     bem se o áudio for estéreo REAL; dashcams são quase sempre MONO, e nesse caso o
     *     cancelamento por fase zera TUDO. Por isso o pipeline checa canais antes (ver
     *     [OfflineCompiler.probeAudioChannels]) e cai no ramo "mono".
     *  2. bandreject 300–3400 Hz atenua a faixa da voz — mas também corta parte do ruído do
     *     motor/pneus. É um compromisso: remove fala inteligível, não "separa" fontes.
     *  3. afftdn/anlmdn reduzem ruído de banda larga/vento.
     * Isso NÃO é separação de fontes com IA: música forte e voz alta podem vazar. Para
     * qualidade superior, o plano é um modelo ONNX (ex.: Spleeter/Demucs mobile) — ver README.
     * Garantia de direitos autorais: o app não pode prometer remoção total de música protegida.
     */
    fun filter(inputChannels: Int): String? = when (this) {
        ORIGINAL -> null
        MUTE -> null
        ROAD_SOUND -> if (inputChannels >= 2)
            "pan=stereo|c0=c0-c1|c1=c1-c0," +
            "bandreject=f=1100:width_type=h:w=3100," +   // ~300–3400 Hz (centro 1100 Hz, largura 3100 Hz)
            "afftdn=nf=-25,anlmdn=s=0.0001,volume=2.0"
        else
            "bandreject=f=1100:width_type=h:w=3100,afftdn=nf=-25,anlmdn=s=0.0001,volume=1.5"
    }
}
