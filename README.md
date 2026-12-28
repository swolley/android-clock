# Sveglia

"Sveglia": app Android nativa (package `it.sveglialuoghi`) con sveglie affidabili e proposte basate sui luoghi in cui ti trovi.

## Funzionalità

- Sveglie esatte, anche con schermo bloccato, silenzioso o Non disturbare, e dopo il riavvio.
- Creazione sveglie con Google Assistant ("metti una sveglia alle 7").
- Luoghi su mappa, con controlli della posizione in background.
- Sveglie collegate a un luogo: accese o spente come ogni sveglia, suonano nei loro giorni. Quando sei in un luogo e una sua sveglia è spenta, l'app propone di attivarla (notifica a tre pulsanti, gestione dei conflitti con le sveglie di altri luoghi).
- "Salta la prossima sveglia" dal menu di ogni sveglia che si ripete, come nella sveglia nativa.
- Orologio mondiale con ricerca delle città offline, orologio di casa e widget con doppio orologio.
- Orologio digitale o analogico, e salvaschermo per quando il telefono è in carica.
- Timer: più di uno insieme, con nome, notifica e +1 minuto. Suonano anche dopo un riavvio. "Metti un timer di 10 minuti" con Google Assistant.
- Cronometro con giri e comandi nella notifica.
- Notifica prima dello squillo, per saltare solo quello.
- Opzioni: durata dello squillo, gesto o pulsanti per fermare, tasti volume, volume, primo giorno della settimana, suoneria dei timer.
- Onboarding, banner rosso se manca un permesso importante, sveglia di prova tra 1 minuto.
- Lingua: segue quella del telefono (inglese di base, italiano incluso).

## Compilare

```bash
scripts/setup-android-sdk.sh      # installa l'SDK Android
./gradlew assembleDebug           # APK di debug
scripts/build-release.sh          # APK firmato (crea release.jks e keystore.properties, non versionati)
```

L'APK firmato si trova in `app/build/outputs/apk/release/app-release.apk`.

Le versioni firmate vengono pubblicate da GitHub: vedi [docs/BUILD-AUTOMATICA.md](docs/BUILD-AUTOMATICA.md). Le modifiche di ogni versione sono in [CHANGELOG.md](CHANGELOG.md).

## Prova sul telefono

Vedi [docs/PROVA-SUL-TELEFONO.md](docs/PROVA-SUL-TELEFONO.md).

## Licenza

MIT
