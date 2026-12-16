# Nambs Instru

App Android manasaraka **voix** sy **instru**, ao amin'ny téléphone ihany (tsy mila internet).
Fiteny : Malagasy, Français, English. Namboarin'i **Sitraka Nambinintsoa**.
Azo ampiasaina ny **audio** (MP3, WAV, M4A...) sy ny **video** (MP4...) : alaina ny feo ao anatiny.
Raha video no nafafy, afaka tehirizina ho **video vaovao** (sary tany am-boalohany + instru na feo, MP4 ao amin'ny `Movies/NambsInstru`) na ho audio (`Music/NambsInstru`). Ny sary dia tsy averina encodé (copie fotsiny); AAC 128 kbps no feo. Raha tsy mety ny codec an'ilay video (oh: WebM/VP9), tehirizo ho audio.

Fanamboarana roa :
- **Lalina** : UVR-MDX-NET Inst HQ 3 (Ultimate Vocal Remover). Vokatra tsara, ela (~30 min).
- **Tsotra** : Spleeter 2 stems (Deezer, modèle ONNX avy amin'ny sherpa-onnx). Haingana, kalitao ambany kokoa.
Android 8 farafahakeliny.

## Rohy fampidinana mivantana

Rehefa vita ny build ao amin'ny GitHub Actions, ho azo amin'ity rohy ity ny APK, ary tsy miova ny rohy :

    https://github.com/nambsdev62-lgtm/Sary/releases/latest/download/NambsInstru.apk

**Zava-dehibe :** tsy afaka midina amin'io rohy io ny olon-kafa raha **private** ny dépôt (hiseho 404).
Ataovy **Public** ny dépôt : GitHub > Settings > General > Danger Zone > Change visibility.

## Pejy fampidinana (tsy voatery)

Misy pejy tsara tarehy ao amin'ny `docs/` (3 fiteny + bokotra fampidinana). Hampiasa azy :
GitHub > Settings > **Pages** > Source : "Deploy from a branch" > Branch : `main` / dossier `/docs` > Save.
Rohy hozaraina : https://nambsdev62-lgtm.github.io/Sary/

## Fandefasana avy amin'ny Termux

    cd ~ && rm -rf NambsInstru && unzip -q ~/storage/downloads/NambsInstru.zip
    cd ~/Sary && cp -r ~/NambsInstru/. . && git add . && git commit -m "Nambs Instru" && git push

Rehefa vita ny push : GitHub > **Actions** > "Build APK". Ny APK ho any amin'ny **Releases** (rohy etsy ambony).

## Fanamarihana
- `app/debug.keystore` : mba ho azo atao "mise à jour" ny app. Raha **Public** ny dépôt, hitan'ny rehetra io fanalahidy io.
  Tsy atao ho an'ny Play Store.
- Ny modèle dia alain'ny workflow ho azy. Tsy voamariko ny licence-ny : hamarino aloha alohan'ny hizarana betsaka na hivarotana ny app.
