# SDK Matrix pour la version ordinateur

L'app Android utilise `org.matrix.rustcomponents:sdk-android`, publié par Element pour Android
uniquement. La version ordinateur a besoin du même SDK compilé pour Windows, macOS (puce Apple
et Intel) et Linux : c'est ce que fait le workflow `.github/workflows/matrix-sdk-jvm.yml`.

Il compile `matrix-sdk-ffi` depuis matrix-rust-sdk, au commit exact de la version sdk-android
utilisée par l'app Android, avec les mêmes options. Il génère ensuite les bindings Kotlin en mode
JVM (`uniffi-jvm.toml` coupe seulement les réglages propres à Android) et dépose trois fichiers sur
la pré-release `matrix-sdk-jvm-v<version>` de ce dépôt :

- `matrix-sdk-jvm-bindings-<version>.zip` : les sources Kotlin générées ;
- `matrix-sdk-jvm-natives-<version>.jar` : les quatre bibliothèques natives, rangées là où JNA les cherche ;
- `SHA256SUMS` : les sommes de contrôle, vérifiées par le module `:matrix-sdk-jvm` au téléchargement.

Cette pré-release n'est jamais marquée « latest » : les mises à jour Android ne la voient pas.

## Quand l'app Android change de version de sdk-android

1. Trouve le commit matrix-rust-sdk de la nouvelle version : c'est écrit dans le message du tag
   `sdk-v<version>` de matrix-org/matrix-rust-components-kotlin
   (`gh api repos/matrix-org/matrix-rust-components-kotlin/commits/sdk-v<version> --jq .commit.message`).
2. Mets la version et le commit par défaut à jour dans le workflow, et `shiro.matrixSdkVersion`,
   `shiro.matrixSdkCommit` dans `gradle.properties`.
3. Lance le workflow à la main. La compilation prend du temps (Rust, quatre systèmes).
