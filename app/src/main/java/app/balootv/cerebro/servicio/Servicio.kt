package app.balootv.cerebro.servicio

/** Los servicios que preparan los enlaces (los mismos que BalooTV). */
enum class Servicio(val id: String, val nombre: String) {
    TORBOX("torbox", "TorBox"),
    REAL_DEBRID("realdebrid", "Real-Debrid"),
    PREMIUMIZE("premiumize", "Premiumize"),
    ALLDEBRID("alldebrid", "AllDebrid"),
}
