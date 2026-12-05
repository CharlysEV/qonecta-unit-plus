# Source notes / Notas sobre el código

This repository holds the complete source of **Qonecta Unit+ Extended** and **Qonecta Companion** as published on
qonecta.app, under the GNU AGPL-3.0 (see `LICENSE`). Each published version gets its own commit.

Not included:
- `app/src/main/assets/offline-mfi/` (CarPlay accessory authentication identity). It is a third-party credential, not
  source code. Without it the app builds and Android Auto works; CarPlay authentication needs your own identity in
  that folder (`identity.pk8` and `certificate.p7b`).
- Signing keys and local developer tools.

---

Este repositorio contiene el código completo de **Qonecta Unit+ Extended** y **Qonecta Companion** tal como se publican
en qonecta.app, con licencia GNU AGPL-3.0 (ver `LICENSE`). Cada versión publicada tiene su propio commit.

No se incluye:
- `app/src/main/assets/offline-mfi/` (identidad de autenticación de accesorio para CarPlay). Es una credencial de
  terceros, no código. Sin ella la app compila y Android Auto funciona; para CarPlay hace falta poner tu propia
  identidad en esa carpeta (`identity.pk8` y `certificate.p7b`).
- Las claves de firma y las herramientas locales del desarrollador.
