# Sveglia

"Sveglia": app Android nativa (package `it.sveglialuoghi`) con sveglie affidabili e proposte basate sui luoghi in cui ti trovi.

## Funzionalità

- Sveglie esatte, anche con schermo bloccato, silenzioso o Non disturbare, e dopo il riavvio.
- Creazione sveglie con Google Assistant ("metti una sveglia alle 7").
- Luoghi su mappa, con controlli della posizione in background.
- Sveglie collegate a un luogo: accese o spente come ogni sveglia, suonano nei loro giorni. Quando sei in un luogo e una sua sveglia è spenta, l'app propone di attivarla (notifica a tre pulsanti, gestione dei conflitti con le sveglie di altri luoghi).
- "Salta la prossima sveglia" dal menu di ogni sveglia che si ripete, come nella sveglia nativa.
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
