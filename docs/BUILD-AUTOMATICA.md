# Versioni e build automatica

Quando una nuova versione arriva su `master`, GitHub esegue i test, crea l'APK firmato e lo pubblica nelle [Release](https://github.com/swolley/android-clock/releases). Il file è `.github/workflows/release.yml`.

Il repository è pubblico, quindi chiunque può scaricare l'APK. La chiave di firma resta segreta.

## Preparazione, una volta sola

Servono `release.jks` e `keystore.properties`, gli stessi dell'app già installata. Con una chiave diversa il telefono rifiuta l'aggiornamento.

Su GitHub apri Settings > Secrets and variables > Actions > New repository secret e crea:

| Nome | Valore |
|---|---|
| `KEYSTORE_BASE64` | `release.jks` convertito in testo, vedi sotto |
| `KEYSTORE_PROPERTIES` | tutto il contenuto di `keystore.properties` |

Per convertire la chiave, dalla cartella che la contiene:

- Linux: `base64 -w0 release.jks`
- Mac: `base64 -i release.jks`
- Windows, in PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\release.jks"))`

Conserva comunque una copia dei due file: GitHub non permette di rileggere i segreti.

## Pubblicare una versione

1. In cima a `CHANGELOG.md` aggiungi la nuova versione con le sue note, per esempio `## 1.4.0`. È l'unico punto da cambiare: il numero dell'app, il codice interno e le note della release vengono da lì.
2. Unisci la modifica a `master`.
3. Dopo la build, apri le Release dal telefono, scarica l'APK e installalo sopra l'app attuale.

Come scegliere il numero:

- **1.3.1**: solo correzioni.
- **1.4.0**: funzioni nuove.
- **2.0.0**: cambiamenti grandi, per esempio dati da reinserire.

Il numero deve sempre crescere: Android rifiuta di passare a una versione precedente. La versione installata si legge in fondo alle impostazioni dell'app.

Se la versione è già pubblicata, la build si ferma senza fare nulla. Se fallisce perché mancano i segreti, aggiungili e rilanciala da Actions > Release > Run workflow.
