# Source notes / Notas sobre el código

This repository holds the complete source of **Qonecta Unit+ Extended** and **Qonecta Companion** as published on
qonecta.app, under the GNU AGPL-3.0 (see `LICENSE`). Each published version gets its own commit.

Not included:
- `app/src/main/assets/offline-mfi/` (CarPlay accessory authentication identity). It is a third-party credential, not
  source code. Without it the app builds and Android Auto works; CarPlay authentication needs your own identity in
  that folder (`identity.pk8` and `certificate.p7b`).
- Signing keys and local developer tools.

Builds (since 0.6.100): `./gradlew :app:assembleGithubCoche` gives the normal APK and
`./gradlew :app:assembleGithubCoche -Pgecko` the beta with Firefox's engine (GeckoView, MPL 2.0,
`app/src/gecko/java`), `QonectaUnit_<version>-firefox.apk`. The charger list in `app/src/main/assets/chargers/`
is OpenStreetMap data (© OpenStreetMap contributors, ODbL). Firefox is a trademark of the Mozilla Foundation;
this project is not affiliated with Mozilla.

---

Este repositorio contiene el código completo de **Qonecta Unit+ Extended** y **Qonecta Companion** tal como se publican
en qonecta.app, con licencia GNU AGPL-3.0 (ver `LICENSE`). Cada versión publicada tiene su propio commit.

No se incluye:
- `app/src/main/assets/offline-mfi/` (identidad de autenticación de accesorio para CarPlay). Es una credencial de
  terceros, no código. Sin ella la app compila y Android Auto funciona; para CarPlay hace falta poner tu propia
  identidad en esa carpeta (`identity.pk8` y `certificate.p7b`).
- Las claves de firma y las herramientas locales del desarrollador.

Compilación (desde la 0.6.100): `./gradlew :app:assembleGithubCoche` da la APK normal y
`./gradlew :app:assembleGithubCoche -Pgecko` la beta con el motor de Firefox (GeckoView, MPL 2.0,
`app/src/gecko/java`), `QonectaUnit_<versión>-firefox.apk`. La lista de cargadores de `app/src/main/assets/chargers/`
son datos de OpenStreetMap (© colaboradores de OpenStreetMap, ODbL). Firefox es una marca de la Fundación Mozilla;
este proyecto no está afiliado a Mozilla.
