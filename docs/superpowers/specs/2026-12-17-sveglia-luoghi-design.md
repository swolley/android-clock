# Sveglia per luoghi: design

Data: 2026-12-17
Piattaforma: Android, telefono dell'utente OnePlus (OxygenOS).

## Intento

L'utente dorme o lavora in posti diversi e vuole che il telefono gli proponga la sveglia giusta per il luogo in cui si trova, senza doverci pensare. L'app sostituisce del tutto l'app Orologio/Sveglie di sistema: deve fare almeno tutto quello che fa una sveglia nativa ed essere affidabile.

## Obiettivi

- App sveglia completa, usabile come unica sveglia del telefono.
- Sveglie collegabili a un luogo. Per queste l'app propone, al momento giusto e nel luogo giusto, di attivarle.
- Proposta tramite notifica con tre azioni: "Annulla per oggi", "Imposta <nome> <ora>", "Imposta un'altra".
- Possibilità di spegnere del tutto il tracciamento e usare l'app come sveglia normale.

## Non obiettivi

- Timer, cronometro, orologio mondiale.
- Backup online, account, server. Tutto resta sul telefono.
- iPhone.
- Pubblicazione sul Play Store. Distribuzione come APK installato a mano.

## Anti obiettivi

- Una sveglia che non suona quando deve. È il fallimento peggiore. Ogni scelta tecnica privilegia l'affidabilità del suono.
- Notifiche ripetute o insistenti per la stessa sveglia.
- Proposte inutili: sveglie già passate, già attive, o troppo lontane nel tempo.

## Vincoli

- OxygenOS chiude spesso le app in background. L'app deve guidare l'utente a escluderla dall'ottimizzazione batteria e mostrare un avviso fisso se non è esclusa.
- La posizione in background richiede il permesso "Consenti sempre". Va chiesto solo quando l'utente accende le proposte per luogo.
- Il suono delle sveglie deve funzionare anche se il tracciamento è spento o il permesso di posizione è negato.

## Approcci considerati

- **A. App sveglia completa che sostituisce l'Orologio. Scelto.** Gestisce le proprie sveglie, quindi può riattivare sveglie esistenti senza duplicati e implementare la logica delle proposte. Contro: più lavoro, affidabilità a carico nostro.
- **B. App piccola che comanda l'Orologio di sistema tramite intent.** Suono collaudato, ma crea una sveglia nuova a ogni conferma, non può attivare o disattivare sveglie esistenti. Scartato perché non copre le richieste.
- **C. App multipiattaforma, per esempio Flutter.** Sveglie dipendenti da plugin di terzi, un punto di rottura in più, e l'iPhone non serve. Scartato.

Scelta tecnica: Kotlin nativo.

## Comportamento

### Sveglie

Come un'app sveglia nativa:

- Ora, nome, interruttore attiva o spenta.
- Ripetizione: una volta sola, tutti i giorni, lunedì-venerdì, giorni scelti, solo su richiesta.
- Suoneria a scelta, vibrazione, volume crescente.
- Posticipa con durata configurabile.
- Lista con interruttore per ogni sveglia e prossima sveglia in evidenza.
- Quando suona: schermata intera sopra il blocco schermo con "Ferma" e "Posticipa". Deve suonare anche con telefono bloccato, in standby, in modalità silenziosa e Non disturbare.
- Le sveglie attive ripartono dopo il riavvio del telefono e dopo un cambio di ora o di fuso.
- Le sveglie si registrano nel sistema come sveglie vere. Così Android mostra l'icona della sveglia nella barra di stato quando ce n'è una attiva, e la prossima sveglia compare nelle impostazioni rapide e sulla schermata di blocco.
- Google Assistant e le altre app possono creare sveglie in questa app tramite la richiesta standard di Android per impostare una sveglia. Decisione dell'assistente.
- Le sveglie già presenti nell'Orologio di sistema non si possono importare: Android non lo permette. L'utente le ricrea a mano.

### Aspetto

- Senza proposte per luogo l'app deve sembrare e comportarsi come una normale app sveglia di Android. Niente di più, niente di meno.
- Grafica in stile Material 3, coerente con le app di sistema Android, con colori dinamici dal tema del telefono e tema scuro. Disegnata da zero, senza copiare icone o risorse dell'Orologio di Google.
- La parte luoghi resta discreta: una voce nel menu e un piccolo segno sulle sveglie collegate.

### Luoghi

- Per ogni luogo: nome, punto sulla mappa, raggio. Default 300 m.
- Una sveglia può essere collegata a un luogo.
- Un luogo può avere più sveglie collegate.

### Due tipi di sveglia

- **Sveglia normale** senza luogo: si comporta come una sveglia nativa. Se è attiva, suona secondo la ripetizione.
- **Sveglia collegata a un luogo, con proposte accese:** non suona da sola. I suoi giorni di ripetizione indicano quando proporla. Suona solo per il singolo suono che l'utente conferma dalla proposta, oppure se l'utente la attiva a mano dalla lista. L'attivazione a mano vale solo per il prossimo suono, come la conferma. Decisione dell'assistente.
- **Sveglia collegata a un luogo, con proposte spente:** diventa una sveglia normale e suona secondo i suoi giorni, se è attiva.
- Le sveglie "solo su richiesta" collegate a un luogo vengono proposte ogni volta che l'utente è in quel luogo, entro la finestra di anticipo calcolata su ogni giorno.

### Interruttore "Proposte per luogo"

- Nella schermata principale.
- Spento, oppure nessun luogo configurato: l'app è una normale app sveglia. Non usa la posizione, non chiede permessi di posizione, non manda proposte. Le sveglie collegate a un luogo si comportano come sveglie normali.
- Acceso: chiede il permesso di posizione "Consenti sempre" se manca.

### Quando l'app controlla

- All'ingresso in uno dei luoghi salvati, tramite geofence di sistema.
- Controllo periodico in background ogni ora come rete di sicurezza. Intervallo configurabile.
- Pulsante "Proponi ora" nell'app per un controllo immediato.
- Posizione: prima la più precisa disponibile, che usa GPS, Wi-Fi e celle. Se non arriva entro circa 30 secondi, l'ultima posizione nota. Se anche quella manca o è troppo vecchia, nessuna proposta.

### Cosa viene proposto

Una sveglia viene proposta se tutte queste condizioni sono vere:

1. È collegata al luogo in cui si trova l'utente.
2. Il suo prossimo suono previsto cade tra adesso e adesso più l'anticipo. Anticipo di default 12 ore, configurabile. Esempio: la sveglia delle 08:00 di domani viene proposta dalle 20:00 di oggi. Suoni già passati sono esclusi.
3. Non è già attiva per quel suono.
4. Non è già stata proposta per quel suono. Ogni suono viene proposto una sola volta.

### La notifica

Una notifica per ogni sveglia proposta, con:

1. **Annulla per oggi:** chiude la proposta. Quel suono non verrà più proposto.
2. **Imposta "<nome> <ora>":** programma la sveglia per quel singolo suono.
3. **Imposta un'altra:** apre l'app sulla lista delle sveglie.

La notifica sparisce da sola quando l'ora di quel suono è passata.

Orari notturni: le proposte arrivano a qualunque ora, ma tra le 23:00 e le 07:00 arrivano senza suono e senza vibrazione. Decisione dell'assistente.

### Conflitto con un'altra sveglia già attiva

- La proposta arriva anche se c'è già un'altra sveglia attiva per la stessa mattina.
- Si considera in conflitto ogni altra sveglia attiva il cui prossimo suono cade entro 3 ore dal suono proposto. Soglia scelta dall'assistente.
- In caso di conflitto la notifica lo dice, per esempio "C'è già Casa 07:00".
- Premendo "Imposta" si apre una piccola finestra: "Disattivare Casa 07:00?" con "Disattiva" e "Lascia attiva". La sveglia proposta viene impostata in entrambi i casi.
- Disattivare l'altra vale solo per quel suono, se l'altra si ripete.

### Conflitto con le sveglie dell'Orologio di sistema

- Android permette di leggere solo la prossima sveglia impostata nel telefono, da qualunque app, tramite AlarmManager.getNextAlarmClock(). Non permette di leggere la lista completa né di spegnere sveglie di altre app.
- Se la prossima sveglia del telefono appartiene a un'altra app ed è in conflitto con quella proposta, cioè entro 3 ore, la notifica lo dice: "C'è già una sveglia dell'Orologio alle 07:00".
- Premendo "Imposta" la finestra chiede: "Disattivarla?" con "Apri Orologio" e "Lascia attiva". "Apri Orologio" apre l'app che l'ha creata, o l'Orologio di sistema. La sveglia proposta viene impostata in entrambi i casi.
- Limite accettato: se l'Orologio ha più sveglie quella mattina, si vede solo la prima.
- Al primo avvio un messaggio consiglia di ricreare le sveglie in questa app e spegnere quelle dell'Orologio, per non usare due app sveglia insieme.

### Batteria e affidabilità su OnePlus

- Al primo avvio: guida per escludere l'app dall'ottimizzazione batteria e consentire l'attività in background.
- Se l'esclusione non è attiva: avviso rosso fisso nella schermata principale.
- Prima dell'uso reale: prova notturna con telefono bloccato, affiancata alla sveglia attuale.

## Lingua

- L'app segue la lingua del telefono.
- Inglese come lingua di base, usata quando la lingua del telefono non è supportata. Italiano come prima traduzione.
- Giorni, date e formato 12 o 24 ore seguono le impostazioni del telefono.
- Nessun testo scritto direttamente nel codice: aggiungere una lingua significa solo tradurre un file.

## Lasciato al costruttore

- Architettura interna, librerie, struttura del database.
- Versione minima di Android, purché copra i telefoni OnePlus recenti.
- Aspetto grafico, purché pulito e leggibile.
- Dettagli di posticipa, suonerie e volume crescente, purché in linea con una sveglia nativa.
- Come testare l'affidabilità del suono in modo automatico, in aggiunta alla prova notturna manuale.
