# Connecting Séance to Google

[Français](synchro-google.md)

The official APK is already connected. These steps are only needed if you build Séance yourself.

1. At https://console.cloud.google.com, create a project and enable **Google Drive API**.
2. In "Google Auth Platform", enter the app name and your email, with audience type **External**. Under "Data Access", add `https://www.googleapis.com/auth/drive.file`. Under "Audience", click **Publish app**.
3. Under "Clients", create an **Android** client with your package name (`applicationId` in `app/build.gradle.kts`, to be changed) and the SHA-1 fingerprint of your signing key. Google recognises the app from these two items: nothing goes into the code.
4. For linking by code, used when Google services are missing or refuse (some TVs), also create a **TVs and Limited Input devices** client. Put its ID and secret in `google.properties`, at the project root:

```
client_id=...
client_secret=...
```

This file is never published, but its content ends up in the APK. Without it, linking by code is simply disabled.

Then, on each device, open the settings (Réglages), "Synchronisation entre appareils", "Associer avec Google".

The access granted only covers files created by Séance (`seance-synchro.json`), not your other Drive files.
Add-on links are synced as they are: if they contain a personal key, it is in this file.
