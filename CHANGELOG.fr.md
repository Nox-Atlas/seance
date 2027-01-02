# Historique des versions

[English](CHANGELOG.md)

## 0.10.1 (02/01/2027)
- Corrigé : l'application se fermait quand « Tout voir » apparaissait au bout de « Reprendre ».

## 0.10.0 (02/01/2027)
- « Reprendre » est plus court : 8 cartes, puis « Tout voir ». Un titre vu à 90 % est considéré comme terminé.
- Lanceur TV : résumé et grande image des titres en cours, chaînes favorites, et accès direct à la fiche d'un titre ou au direct.

## 0.9.2 (31/12/2026)
- TV : la page ne tremble plus quand la carte sélectionnée s'agrandit.

## 0.9.1 (31/12/2026)
- Corrigé : l'application pouvait se fermer quand la carte sélectionnée quittait sa rangée, par exemple en naviguant à la télécommande.
- Les rayons « mieux notés » et « Pour ce soir » ne se réorganisent plus à l'arrivée de nouvelles notes.

## 0.9.0 (30/12/2026)
- Films et séries : parcourir par genre, trier par récents, mieux notés ou A–Z, avec en tête les rayons Reprendre, Ma liste, ajouts récents et mieux notés. Les catégories restent accessibles.
- Un écran des langues est proposé une fois, pour masquer les pays et les langues que vous ne regardez pas. Modifiable à tout moment.
- « Reprendre », à l'accueil, comprend désormais les chaînes regardées récemment. Un appui long sur une carte la retire.
- Accueil : Ma liste et les ajouts récents passent en premier. Avec une clé OMDb, un rayon « Pour ce soir » change chaque jour.

## 0.8.0 (30/12/2026)
- Un nouvel appareil peut se connecter avec Google au premier lancement : abonnement, clé OMDb et langue reviennent avec le reste, sans rien saisir.
- « Modifier mes identifiants IPTV » dans Réglages, sans se déconnecter. Sur le même serveur, favoris et reprises sont gardés.
- Les identifiants IPTV sont désormais enregistrés dans le fichier de synchronisation de votre Drive, uniquement si vous associez Google. Ce fichier n'est pas chiffré en plus.

## 0.7.0 (30/12/2026)
- Notes IMDb et Rotten Tomatoes sur les films et les séries, via OMDb avec votre propre clé gratuite (à saisir dans Réglages). Sans clé, rien n'est envoyé.
- Accueil : rayons « Films les mieux notés » et « Séries les mieux notées », remplis au fil de l'arrivée des notes.

## 0.6.1 (27/12/2026)
- Corrigé : un film ou un épisode pouvait rester en chargement à la reprise, jusqu'à ce qu'on avance ou recule. Quand le serveur envoie la vidéo trop lentement, Séance remplace maintenant la connexion toute seule et continue au même endroit.

## 0.6.0 (27/12/2026)
- Un lanceur Android TV signé avec la même clé que Séance peut afficher vos reprises et les ouvrir directement au bon endroit, ou ouvrir une chaîne récente.
- Ce partage est en lecture seule et ne contient jamais l'adresse, l'identifiant, le mot de passe ni les liens d'addons. Toute autre app est refusée.

## 0.5.0 (27/12/2026)
- Recherche séparée pour le direct, les films et les séries, accessible depuis chaque onglet.
- Direct : les catégories se choisissent par pays puis par thème. Les pays et catégories déjà regardés passent en tête.
- Accueil : les rayons Netflix, MBC Shahid et Disney+ viennent en premier, quand le fournisseur les propose.
- Corrigé : l'app pouvait se fermer toute seule sur TV quand un rayon de l'accueil disparaissait.

## 0.4.0 (26/12/2026)
- L'interface existe maintenant en français, en anglais et en arabe, avec un affichage de droite à gauche pour l'arabe.
- Séance suit la langue de l'appareil. À partir d'Android 13, une autre langue peut être choisie dans Réglages.

## 0.3.0 (26/12/2026)
- L'association passe par les services Google de l'appareil : on choisit son compte, sans code à recopier.
- Si ces services refusent, comme sur certaines TV, Séance affiche un QR code à scanner au téléphone, avec le code à côté.
- Les appareils déjà associés le restent.

## 0.2.2 (26/12/2026)
- Corrigé : sur TV, l'accueil pouvait s'ouvrir trop bas et cacher « Reprendre » et « Ma liste ».

## 0.2.1 (26/12/2026)
- Nouvelle clé de signature. Les versions 0.2.0 et antérieures doivent être désinstallées avant d'installer celle-ci.
- Un addon de torrents ou sans catalogue est maintenant signalé clairement.
- Corrigé : sélection invisible sur les boutons blancs, et sélection perdue quand une affiche disparaît.

## 0.2.0 (26/12/2026)
- Nouvelle section Streaming, alimentée par des addons au format Stremio.
- Synchronisation facultative entre appareils par Google Drive : addons, listes, reprises, catégories masquées et intros.

## 0.1.0 (26/12/2026)
- Première version : direct, guide des programmes, films et séries par Xtream Codes ou M3U.
- Reprise de lecture, liste personnelle, recherche, audio et sous-titres, épisode suivant.
- Bouton « Passer l'intro », retenu pour chaque saison.
