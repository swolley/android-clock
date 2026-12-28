# Prova sul telefono

Guida per installare l'app sul telefono (OnePlus) e verificare che le sveglie suonino davvero. Non servono competenze tecniche.

> Nota: i nomi dei menu di OxygenOS/Android possono variare leggermente a seconda della versione. Se non trovi una voce, usa la ricerca nelle Impostazioni.

## 1. Installare l'APK

1. Dal telefono scarica l'APK dalle [Release](https://github.com/swolley/android-clock/releases), oppure copia `app-release.apk` sul telefono (cavo USB, Drive, messaggio a te stesso...).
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
- [ ] **Proposta all'arrivo in un luogo.** Aggiungi un luogo (es. casa) con una sveglia associata e **spenta**, allontanati e poi arrivaci. *Atteso:* arriva la notifica "Attivare <nome> <ora>?" con tre pulsanti. "Attiva" accende la sveglia, che resta accesa e suona nei suoi giorni; "Annulla per oggi" salta solo quel suono. Una sveglia già accesa non viene proposta. Può servire qualche minuto.
- [ ] **Finestra di conflitto.** Con una sveglia già accesa, accetta una proposta troppo vicina, oppure una proposta mentre è accesa la sveglia di un altro luogo. *Atteso:* compare una finestra che chiede se disattivare l'altra; la sveglia proposta viene accesa in ogni caso.
- [ ] **Due sveglie settimanali di luoghi diversi.** Due sveglie con gli stessi giorni, una per casa e una per un altro luogo; accendi quella di casa. La sera, nell'altro luogo, conferma la proposta e disattiva quella di casa nella finestra di conflitto. *Atteso:* al mattino suona la sveglia confermata; dopo il suono è **ancora accesa** nella lista, e il giorno dopo suona di nuovo senza nuova conferma. Tornato a casa, la sera arriva la proposta per quella di casa.
- [ ] **Salta la prossima sveglia.** Su una sveglia giornaliera accesa apri il menu (tre puntini) e scegli "Salta la prossima sveglia". *Atteso:* la scheda mostra "Saltata: <giorno> <ora>" e la prossima sveglia in alto passa al giorno dopo; quel giorno non suona, il giorno successivo suona normalmente. "Annulla salto" la rimette.
- [ ] **Timer con schermo bloccato.** Avvia un timer di 1 minuto, chiudi l'app e blocca lo schermo. *Atteso:* suona a schermo intero. "Ferma" lo azzera, "+1 min" lo fa ripartire.
- [ ] **Timer dopo il riavvio.** Avvia un timer di 5 minuti e riavvia senza sbloccare. *Atteso:* suona alla fine.
- [ ] **Timer e sveglia insieme.** Fai finire un timer mentre suona la sveglia di prova. *Atteso:* si sente e si vede solo la sveglia. Fermata quella, suona il timer.
- [ ] **Google Assistant e timer.** Di' "metti un timer di 10 minuti". *Atteso:* il timer compare in questa app.
- [ ] **Cronometro.** Avvialo, chiudi l'app e usa Giro e Pausa dalla notifica. *Atteso:* i giri compaiono nell'app.
- [ ] **Notifica prima dello squillo.** Crea una sveglia giornaliera tra un'ora. *Atteso:* arriva una notifica silenziosa. "Salta questo squillo" salta solo quello: la sveglia resta accesa per il giorno dopo.
- [ ] **Pulsanti e tasti volume.** Nelle impostazioni scegli "Pulsanti" e "Posticipano", poi usa la sveglia di prova. *Atteso:* due pulsanti grandi. Un tasto volume posticipa.
- [ ] **Widget.** Aggiungi una città, poi il widget "Doppio orologio" alla schermata Home. *Atteso:* mostra l'ora di qui e della città.
- [ ] **Salvaschermo.** In Impostazioni > Salvaschermo tocca "Attiva nelle impostazioni del telefono" e scegli questa app. Metti il telefono in carica e aspetta che lo schermo si spenga. *Atteso:* ora su fondo nero, che si sposta ogni minuto. Con una sveglia di prova in arrivo, il salvaschermo si chiude e compare la sveglia.
- [ ] **Cambio lingua.** Imposta il telefono in inglese (Impostazioni > Sistema > Lingue) e riapri l'app. *Atteso:* testi e pulsanti passano in inglese; rimettendo l'italiano tornano in italiano.

Se una prova fallisce, annota quale e che modello/versione di Android hai, poi riprova dopo aver ricontrollato i permessi del punto 2.

## 4. Aggiornamenti

Per aggiornare l'app serve un nuovo APK firmato con **la stessa chiave** (il file `release.jks` e le sue credenziali in `keystore.properties`, creati da `scripts/build-release.sh`). Conservane una copia di backup in un posto sicuro e privato. Se la perdi, il telefono rifiuterà l'aggiornamento: dovrai disinstallare l'app, reinstallarla e ricreare le sveglie.
