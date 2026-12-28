# DubQ88 Siren

DubQ88 est une sirène dub tactile pour Android 4.2.2 et versions ultérieures. Développée pour la tablette DMX-Q88, elle associe une façade Roots Vintage à un moteur de synthèse en Java natif. L’interface est dessinée avec Canvas et le son est envoyé à AudioTrack en mono, à 44,1 kHz.

## Jouer une première phrase

1. Baissez le volume, puis maintenez **SIRÈNE**. Glissez verticalement sur **FRÉQUENCE** pour changer de note.
2. Sous l’oscilloscope, touchez **OSC** pour choisir le timbre, puis **LFO** pour choisir le mouvement de hauteur. Essayez **Rise & Fall** et relâchez la sirène pour entendre la descente.
3. Dans **EFFETS**, tapez quatre temps sur **TAP TEMPO**, activez **SYNC** et choisissez la croche pointée pour décaler les répétitions.
4. Activez le cadenas **LOCK** pour jouer à mains libres. Dans **LIVE**, maintenez **CHOP** pour découper le son et touchez **STOP** pour couper la sirène et les effets.

| SIRÈNE · Synthèse et mémoires | LIVE · Commandes de performance |
| :---: | :---: |
| ![Potentiomètres de la sirène et sélecteurs OSC et LFO](docs/sirene.png) | ![Dix touches LIVE, dont Rise, Dive, Throw et Freeze](docs/live.png) |

Les captures montrent le mode haute visibilité sur la DMX-Q88. La roue dentée permet de revenir au thème Roots Vintage.

**Mémoires** — Touchez une des huit mémoires pour la rappeler. Chaque réglage modifié est enregistré automatiquement dans la mémoire sélectionnée. Le volume général et les gestes de jeu temporaires restent indépendants des mémoires.

## Trajet du signal

L’**OSC** produit le son avec l’une des 16 formes disponibles. Le **LFO** pilote sa hauteur avec 32 modes, dont les enveloppes et le mode OFF. Les flèches en pointillés indiquent les commandes. Les traits pleins suivent le son direct et la boucle d’écho.

[![Schéma des connexions entre LFO, oscillateur principal, écho, réverbération et filtre](docs/DubQ88-schema.svg)](docs/DubQ88-schema.svg)

[Ouvrir le schéma vectoriel](docs/DubQ88-schema.svg)

## Compiler et installer

Le script utilise Bash, le JDK 17 et le SDK Android dans `$HOME/Android/Sdk`, avec la plateforme 36 et les Build Tools 36.0.0. L’application cible au minimum l’API 17 et ne nécessite aucune bibliothèque externe.

```bash
bash construire.sh
```

Le script exécute les tests DSP des 512 combinaisons OSC/LFO, puis génère et vérifie le fichier signé `DubQ88.apk`. Conservez la clé locale `~/.android/dubq88-local.jks` pour signer les mises à jour.

Pour installer sur un appareil connecté avec le débogage USB activé, utilisez ADB avec le numéro de série affiché par la première commande.

```bash
adb devices
adb -s NUMERO_DE_SERIE install -r DubQ88.apk
```

La mise à jour conserve les données si la signature correspond à celle de la version installée.

Si un seul appareil est connecté, `bash construire.sh --installer` compile, installe et lance DubQ88. Avec plusieurs appareils, indiquez la cible avec `ANDROID_SERIAL=NUMERO_DE_SERIE bash construire.sh --installer`.

## ⚖️ Licence

Copyright © 2026 Olivier SCHMITT (F4HTB)

Ce projet est distribué sous licence PolyForm Noncommercial 1.0.0,
avec une autorisation supplémentaire pour les usages musicaux
et artistiques.

- ✅ Utilisation personnelle et non commerciale.
- ✅ Modification et redistribution non commerciales avec attribution.
- ✅ Utilisation musicale professionnelle et commerciale.
- ✅ Concerts, DJ sets, productions musicales et vidéos monétisées.
- ❌ Revente et exploitation commerciale du logiciel sans autorisation,
  sauf exceptions prévues par la licence.

Consultez le fichier [LICENSE](LICENSE) pour les conditions complètes.

## ☕ Soutenir le projet

DubQ88 Siren est développé sur mon temps libre et distribué
gratuitement, sans publicité.

Si vous appréciez mon travail, vous pouvez m'offrir un café !

[![PayPal](https://img.shields.io/badge/Offrez--moi_un_café-FFDD00?style=for-the-badge&logo=paypal&logoColor=003087)](https://paypal.me/F4HTB)

Merci pour votre soutien ! ❤️
