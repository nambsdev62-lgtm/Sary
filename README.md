# Nambs Instru

App Android manasaraka **voix** sy **instru**, ao amin'ny téléphone ihany (tsy mila internet).
Modèle : UVR-MDX-NET Inst HQ 3, avy amin'ny Ultimate Vocal Remover (Anjok07 sy aufr33).
Android 8 farafahakeliny. APK eo amin'ny 90-100 Mo (tombana).

## Fandefasana avy amin'ny Termux

1. Mamoròna dépôt vaovao **private** ao amin'ny GitHub : `NambsInstru` (tsy misy README).
2. Ao amin'ny Termux :

```
termux-setup-storage
pkg install git unzip
cd ~
unzip ~/storage/downloads/NambsInstru.zip
cd NambsInstru
git init -b main
git add .
git commit -m "Nambs Instru"
git remote add origin https://github.com/ANARANAO/NambsInstru.git
git push -u origin main
```

Soloy ny anaranao ny `ANARANAO`. Rehefa mangataka password dia **token** GitHub no apetaka
(mila permission `repo` sy `workflow`).

## Fakana ny APK

GitHub > dépôt > **Actions** > "Build APK" > run farany > **Artifacts** > `NambsInstru`.
Zip izy io : sokafy dia apetraho ny `NambsInstru.apk`.

Raha mena ny workflow, alefaso ahy ny log an'ilay étape tsy nety.

## Fanamarihana
- `app/debug.keystore` : mba ho azo atao "mise à jour" ny app. Tsy natao ho an'ny Play Store.
- Ny modèle dia alain'ny workflow ho azy. Tsy voamariko ny licence-ny : hamarino aloha raha hozaraina amin'ny olona maro na hamidy ny app.
