# ViewBox TV

**Nuvio TV con prioridad al castellano de España**: la versión para Android TV de
[ViewBox](https://github.com/iOSbalance97/BalooTV). Fork de [Nuvio TV](https://github.com/NuvioMedia/NuvioTV) con el
motor de fuentes de [BalooTV](https://github.com/balootvapp/balootv):

- Modo de reproducción **Castellano** (por defecto): elige sola la fuente en castellano y, dentro, la de máxima calidad;
  aparta el latino y lo que no es del título; el anime va en japonés con subtítulos.
- Lista de fuentes con el castellano primero e insignias de idioma.
- En el reproductor, pone la pista de audio de España aunque la latina también diga «spa».

No es oficial ni está afiliada a Nuvio. No trae contenido: reproduce lo que conecta cada usuario.

## Compilar (sin PC)

Cada cambio en `dev` compila el APK con GitHub Actions y lo publica en **Releases**. Secretos opcionales del
repositorio: `TMDB_API_KEY`, `TRAKT_CLIENT_ID`, `TRAKT_CLIENT_SECRET`. GPL-3.0, como Nuvio TV.

---

<div align="center">

  <img src="assets/brand/app_logo_wordmark.png" alt="Nuvio" width="300" />

  <p>
    A free, open-source media app for your phone, your desktop, and the TV you already own.
    <br />
    Bring your own sources. Nuvio turns them into a library with artwork, ratings, subtitles, and your place saved on every screen.
  </p>

  [Website](https://nuvio.tv) · [GitHub releases](https://github.com/NuvioMedia/NuvioTV/releases/latest) · [Support Nuvio](https://nuvio.tv/support)

</div>

## Get Nuvio TV

- [Android TV on Google Play](https://play.google.com/store/apps/details?id=com.nuvio.app)
- [Android TV APK](https://github.com/NuvioMedia/NuvioTV/releases/latest)

## Build from source

```bash
git clone https://github.com/NuvioMedia/NuvioTV.git
cd NuvioTV
./gradlew :app:assembleFullDebug
```

Nuvio TV is built with Kotlin, Jetpack Compose, TV Material 3, and Media3. Development requires Android Studio, a JDK, and the Android SDK.

## License

[GNU General Public License v3.0](./LICENSE)
