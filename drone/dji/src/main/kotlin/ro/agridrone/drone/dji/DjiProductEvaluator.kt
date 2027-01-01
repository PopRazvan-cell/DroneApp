package ro.agridrone.drone.dji

/** Decide starea produsului din valori simple, ca regula să poată fi testată fără clasele DJI. */
internal object DjiProductEvaluator {
    /**
     * Modelul sosește uneori după conectare. Cât timp e necunoscut, produsul nu este nici
     * acceptat, nici refuzat, ca următoarea verificare să îl poată accepta.
     */
    fun evaluate(
        modelName: String?,
        modelKnown: Boolean,
        isMini2: Boolean,
        firmwareVersion: String?,
    ): DjiProductStatus =
        DjiProductStatus(
            connected = true,
            accepted = isMini2,
            modelName = modelName ?: "necunoscut",
            firmwareVersion = firmwareVersion,
            rejectionMessage =
                if (isMini2 || !modelKnown) {
                    null
                } else {
                    "Model DJI neacceptat: $modelName. Aplicația suportă doar DJI Mini 2."
                },
        )
}
