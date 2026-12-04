# Installer Shiro sur ordinateur

Les installateurs ne sont pas signés : Shiro est un projet personnel gratuit et la signature coûte cher. Le code est public sur GitHub, c'est lui qui est empaqueté ici.

Télécharge le fichier qui correspond à ton ordinateur dans la [dernière version](https://github.com/DipitMoun/Shiro/releases/latest).

## Windows

1. Ouvre `shiro-<version>-windows-x64.msi`.
2. Si Windows affiche « Windows a protégé votre ordinateur », clique sur « Informations complémentaires », puis sur « Exécuter quand même ».
3. Shiro s'installe pour ton compte, sans droits administrateur, et apparaît dans le menu Démarrer.

## macOS

1. Prends `macos-arm64` pour un Mac à puce Apple (M1 et plus récents), `macos-x64` pour un Mac Intel plus ancien.
2. Ouvre le `.dmg` et fais glisser Shiro dans Applications.
3. La première fois, si macOS refuse de l'ouvrir, va dans Réglages Système > Confidentialité et sécurité et clique sur « Ouvrir quand même ».

## Linux

Sur Debian, Ubuntu et leurs dérivées :

```bash
sudo apt install ./shiro-<version>-linux-x64.deb
```
