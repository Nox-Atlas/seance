# Séance

[English](README.md)

Lecteur vidéo pour tablette Android et Android TV : IPTV d'un côté, streaming par addons de l'autre, dans une interface à affiches utilisable au doigt comme à la télécommande.

**Séance ne fournit aucun contenu, aucune liste et aucun addon.** Chacun y utilise ses propres sources et doit avoir le droit de les regarder.

L'interface existe en français, en anglais et en arabe, avec un affichage de droite à gauche pour l'arabe.

![Section Streaming](docs/captures/accueil-streaming.jpg)

| Fiche | Grille |
|---|---|
| ![Fiche](docs/captures/fiche.jpg) | ![Grille](docs/captures/grille.jpg) |

*Titres et affiches fictifs, issus du serveur d'essai du projet.*

## Fonctions

- **IPTV** : connexion Xtream Codes ou lien M3U ; chaînes en direct, guide des programmes, films et séries.
- **Streaming** : section séparée, alimentée par des addons au format Stremio. Séance lit les liens directs (HTTP, HLS). Elle ne lit pas les torrents.
- **Confort** : reprise de lecture, liste personnelle, recherche, choix de l'audio et des sous-titres, épisode suivant, bouton « Passer l'intro », pays et catégories à masquer.
- **Synchronisation facultative** entre appareils par Google Drive.

## Installer

Android 8 ou plus récent.

- **Avec F-Droid** (mises à jour proposées automatiquement) : ajoute ce dépôt dans F-Droid, « Paramètres », « Dépôts » :
  `https://nox-atlas.github.io/seance/fdroid/repo?fingerprint=9A15E0437E1156695D478CC96E68B553828CAB6632FB873A2C129A531F002107`
- **À la main** : télécharge l'APK de la [dernière version](https://github.com/nox-atlas/seance/releases/latest).

Ne télécharge Séance que depuis cette page. Empreinte SHA-256 du certificat de l'app :

```
365b0f9e8a1b9f9d94faa276362a523d1deb2a0836c587e73ff863d6f4b052a4
```

## Confidentialité

- Pas de publicité ni de mesure d'audience.
- Les identifiants IPTV sont chiffrés, sont envoyés à ton fournisseur et, seulement si tu relies Google, enregistrés dans le fichier de synchronisation de ton Drive.
- La synchronisation est désactivée tant que tu n'associes pas un compte Google. Elle utilise un seul fichier, `seance-synchro.json`, dans ton Drive. Séance n'a accès à aucun autre fichier.
- Les liens d'addons sont dans ce fichier. S'ils contiennent une clé personnelle, elle y est aussi.
- L'association passe par les services Google de l'appareil. S'ils refusent, comme sur certaines TV, Séance affiche un QR code qui mène à la page Google. Ne valide un code que s'il s'affiche dans Séance, sur ton propre appareil.

Détails : [règles de confidentialité](https://nox-atlas.github.io/seance/confidentialite.html).

## Compiler

Il faut un JDK 17 et le SDK Android 35.

```
./gradlew testDebugUnitTest assembleDebug
```

La synchronisation demande ta propre déclaration chez Google : voir [docs/synchro-google.md](docs/synchro-google.md). Sans elle, le reste de l'app fonctionne.

`node fake-server/server.js` lance un serveur d'essai avec un catalogue fictif.

## Licence

[GPL-3.0-or-later](LICENSE). Tu peux utiliser, modifier et redistribuer Séance ; si tu diffuses une version modifiée, tu dois publier son code sous la même licence.

Séance n'est affiliée ni à Stremio, ni à Google, ni à un fournisseur IPTV.
