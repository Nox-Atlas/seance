# Relier Séance à Google

L'APK officiel est déjà relié. Ces étapes ne servent que si tu compiles Séance toi-même.

1. Sur https://console.cloud.google.com, crée un projet et active **Google Drive API**.
2. Dans « Google Auth Platform », renseigne le nom de l'app et ton e-mail, type d'audience **Externe**. Dans « Accès aux données », ajoute `https://www.googleapis.com/auth/drive.file`. Dans « Audience », clique sur **Publier l'application**.
3. Dans « Clients », crée un client de type **Android** avec ton nom de package (`applicationId` dans `app/build.gradle.kts`, à changer) et l'empreinte SHA-1 de ta clé de signature. Google reconnaît l'app à ces deux éléments : rien à mettre dans le code.
4. Pour l'association par code, utilisée quand les services Google manquent ou refusent (certaines TV), crée aussi un client de type **TV et appareils à saisie limitée**. Mets son identifiant et son code secret dans `google.properties`, à la racine du projet :

```
client_id=...
client_secret=...
```

Ce fichier n'est jamais publié, mais son contenu se retrouve dans l'APK. Sans lui, l'association par code est simplement désactivée.

Ensuite, sur chaque appareil : Réglages, « Synchronisation entre appareils », « Associer avec Google ».

L'accès accordé ne concerne que les fichiers créés par Séance (`seance-synchro.json`), pas tes autres fichiers Drive.
Les liens d'addons sont synchronisés tels quels : s'ils contiennent une clé personnelle, elle est dans ce fichier.
