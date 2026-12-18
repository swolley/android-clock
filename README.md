# Sveglia

"Sveglia": app Android nativa (package `it.sveglialuoghi`) con sveglie affidabili e proposte basate sui luoghi in cui ti trovi.

## Funzionalità

- Sveglie esatte, anche con schermo bloccato, silenzioso o Non disturbare, e dopo il riavvio.
- Creazione sveglie con Google Assistant ("metti una sveglia alle 7").
- Luoghi su mappa, con controlli della posizione in background.
- Proposta di sveglia all'arrivo in un luogo, con notifica a tre pulsanti e gestione dei conflitti.
- Onboarding, banner rosso se manca un permesso importante, sveglia di prova tra 1 minuto.
- Lingua: segue quella del telefono (inglese di base, italiano incluso).

## Compilare

```bash
scripts/setup-android-sdk.sh      # installa l'SDK Android
./gradlew assembleDebug           # APK di debug
scripts/build-release.sh          # APK firmato (crea release.jks e keystore.properties, non versionati)
```

L'APK firmato si trova in `app/build/outputs/apk/release/app-release.apk`.

## Prova sul telefono

Vedi [docs/PROVA-SUL-TELEFONO.md](docs/PROVA-SUL-TELEFONO.md).

## Licenza

MIT
