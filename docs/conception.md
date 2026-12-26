# Séance : conception

**But :** lecteur IPTV à rayons d'affiches, fluide sur du matériel modeste. Un seul APK, tablette et TV.

**Appareils cibles :** tablettes Android et Android TV, à partir d'Android 8, y compris les TV 32 bits avec 2 Go de mémoire.

**Version 1 :** connexion Xtream Codes ou M3U ; direct avec programme TV ; films ; séries ; reprise ; favoris ; recherche.
**Hors périmètre :** contenu fourni, enregistrement, Stalker, Tizen/webOS.

## Approches
- **Retenue : Kotlin, Compose, Media3, SQLite direct.** Import en flux, mémoire constante.
- Flutter / React Native : une couche de plus entre l'app et le décodeur, pénalisant sur 1,8 Go de RAM.
- App web : lecture IPTV et télécommande trop limitées.

## Règles
- Identifiants chiffrés (Android Keystore), jamais dans les journaux, les messages d'erreur ni les sauvegardes.
- Un import raté ou vide ne remplace jamais le catalogue existant.
- Listes paginées : 60 éléments à la fois.
- Une seule connexion vidéo à la fois ; coupée dès que l'app passe en arrière-plan.
- Tout est utilisable aux flèches/OK/Retour ; le retour d'une fiche rend le focus à l'affiche quittée.

## Étapes
1. Projet, faux serveur (20 000 films, 6 000 séries, 8 000 chaînes)
2. Analyse Xtream/M3U/XMLTV + tests ; base ; synchronisation
3. Accueil, grilles, fiches, recherche, ma liste, réglages
4. Direct et lecteur
5. Essais tablette puis TV (APK optimisé)

## Points à surveiller (tests)
- Nombres envoyés comme textes, champs nuls, objets à la place de listes
- Virgules et guillemets dans les noms M3U
- Page HTML d'erreur à la place du JSON
- Titres accentués dans la recherche
- Épisodes livrés en objet ou en tableau

## Version 0.2 : streaming par addons et synchronisation
- **Onglet Streaming séparé de l'IPTV** : catalogues, recherche, liste et reprises propres aux addons Stremio.
- Flux directs (HTTP, HLS) lus dans Séance ; YouTube et liens externes ouverts ailleurs ; torrents non lus. Aucun addon fourni.
- **Synchronisation** : un fichier `seance-synchro.json` dans le Drive de l'utilisateur (accès `drive.file`), connexion par les services Google de l'appareil, ou par code s'ils refusent. Pour chaque donnée, le changement le plus récent gagne, suppressions comprises. Échange au lancement, chaque minute, et quelques secondes après un changement.
- Jamais synchronisés : identifiants IPTV et adresses de lecture. Les données IPTV sont séparées par abonnement.
