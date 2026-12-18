# Prova sul telefono

Guida per installare l'app sul telefono (OnePlus) e verificare che le sveglie suonino davvero. Non servono competenze tecniche.

> Nota: i nomi dei menu di OxygenOS/Android possono variare leggermente a seconda della versione. Se non trovi una voce, usa la ricerca nelle Impostazioni.

## 1. Installare l'APK

1. Copia il file `app-release.apk` sul telefono (cavo USB, Drive, messaggio a te stesso...).
2. Aprilo dal gestore file. Il telefono chiederà di consentire l'installazione da questa fonte: tocca **Impostazioni** e attiva **Consenti da questa fonte** (su OxygenOS: Impostazioni > App > Gestione app speciali > Installa app sconosciute, poi scegli l'app da cui hai aperto il file).
3. Torna indietro e tocca **Installa**. Se compare un avviso di Play Protect, scegli **Installa comunque**: l'app non è sul Play Store.

## 2. Primo avvio e permessi

Al primo avvio l'app guida passo passo. Concedi:

- **Notifiche**: senza, non vedrai le sveglie né le proposte.
- **Sveglie esatte** (Sveglie e promemoria): serve perché suonino all'ora precisa.
- **Notifiche a schermo intero**: serve perché la sveglia appaia sopra il blocco schermo.
- **Batteria senza restrizioni**: Impostazioni > App > Sveglia > Utilizzo batteria > **Senza restrizioni**, e attiva **Consenti attività in background**. Su OnePlus è fondamentale, altrimenti il sistema può fermare l'app.
- **Posizione > Consenti sempre**: solo se vuoi usare le proposte di sveglia in base ai luoghi. Senza posizione le sveglie normali funzionano comunque.

Se manca qualcosa di importante, in alto nell'app compare un banner rosso: toccalo per sistemare.

## 3. Lista di controllo

Segna ogni prova quando il risultato corrisponde.

- [ ] **Sveglia di prova con schermo bloccato.** Impostazioni > "Prova sveglia tra 1 minuto", poi blocca lo schermo. *Atteso:* dopo circa 1 minuto parte la suoneria a schermo intero sopra il blocco, con vibrazione; puoi spegnerla o rimandarla.
- [ ] **Silenzioso e Non disturbare.** Metti il telefono in silenzioso e attiva Non disturbare, poi ripeti la prova da 1 minuto. *Atteso:* la sveglia suona comunque.
- [ ] **Dopo il riavvio.** Crea una sveglia tra 5 minuti, riavvia il telefono e **non sbloccarlo**. *Atteso:* la sveglia suona all'ora prevista anche prima dello sblocco.
- [ ] **Prova notturna.** Una notte, imposta la sveglia di questa app per pochi minuti prima di quella del telefono che usi di solito. *Atteso:* al mattino suona prima questa; la vecchia resta come riserva.
- [ ] **Icona nella barra di stato.** Con almeno una sveglia attiva guarda in alto. *Atteso:* l'icona della sveglia è visibile nella barra di stato.
- [ ] **Google Assistant.** Di' "Hey Google, metti una sveglia alle 7". *Atteso:* la sveglia delle 7 compare nell'elenco di questa app.
- [ ] **Proposta all'arrivo in un luogo.** Aggiungi un luogo (es. casa) con una sveglia associata, allontanati e poi arrivaci. *Atteso:* arriva una notifica con la proposta e tre pulsanti; scegliendone uno la sveglia viene creata/aggiornata come richiesto. Può servire qualche minuto.
- [ ] **Finestra di conflitto.** Con una sveglia già esistente, accetta una proposta troppo vicina o sovrapposta. *Atteso:* compare una finestra che segnala il conflitto e permette di scegliere cosa fare, senza perdere la sveglia esistente.
- [ ] **Cambio lingua.** Imposta il telefono in inglese (Impostazioni > Sistema > Lingue) e riapri l'app. *Atteso:* testi e pulsanti passano in inglese; rimettendo l'italiano tornano in italiano.

Se una prova fallisce, annota quale e che modello/versione di Android hai, poi riprova dopo aver ricontrollato i permessi del punto 2.

## 4. Aggiornamenti

Per aggiornare l'app serve un nuovo APK firmato con **la stessa chiave** (il file `release.jks` e le sue credenziali in `keystore.properties`, creati da `scripts/build-release.sh`). Conservane una copia di backup in un posto sicuro e privato. Se la perdi, il telefono rifiuterà l'aggiornamento: dovrai disinstallare l'app, reinstallarla e ricreare le sveglie.
