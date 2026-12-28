# Orologio mondiale, timer, cronometro e opzioni: design

Data: 2026-12-28. Approvato dall'utente in conversazione. La parte "Opzioni" nasce da una sua osservazione successiva: "le opzioni non comprendono diverse cose che ha l'app nativa".

## Intento

L'app sostituisce l'Orologio di Android. Oggi ha solo le sveglie: mancano orologio mondiale, timer, cronometro e varie opzioni. Questo documento supera il non obiettivo "Timer, cronometro, orologio mondiale" del design del 2026-12-17.

## Comportamento

Barra in basso: Sveglia, Orologio, Timer, Cronometro. L'app si apre su Sveglia, che resta com'è. Il menu Luoghi e Impostazioni si raggiunge da ogni scheda.

### Orologio
- Ora e data locali in grande, con i secondi se l'opzione è attiva.
- Città aggiunte con ricerca offline, senza badare agli accenti. Per ognuna: ora, differenza da qui, giorno se diverso.
- Una città si rimuove o si sposta su e giù dal suo menu.
- Orologio di casa: se scelto, appare in cima quando il fuso del telefono è diverso.

### Timer
- Tastierino ore, minuti, secondi. Massimo 99h 99m 99s.
- Più timer insieme, nome facoltativo, pausa, ripresa, azzera, elimina, +1 minuto.
- Una notifica per timer con conto alla rovescia.
- Alla fine suona a schermo bloccato, con Ferma e +1 minuto. Smette da solo dopo 10 minuti e resta visibile come scaduto.
- Continua ad app chiusa, dopo un riavvio, anche prima dello sblocco, e se cambia l'ora del telefono.
- Un timer scaduto da oltre un minuto a telefono spento non suona: resta una notifica silenziosa.
- La sveglia ha la precedenza: mentre suona il timer tace, poi riprende.
- Assistant e altre app: SET_TIMER e SHOW_TIMERS.

### Cronometro
- Avvia, pausa, azzera, giri. Massimo 99 giri.
- Da due giri registrati in poi, il più veloce e il più lento sono evidenziati.
- Notifica con i comandi. Continua ad app chiusa e dopo un riavvio.

### Opzioni nuove
- Sveglie: volume, silenzia dopo 1, 5, 10, 15, 20, 25 minuti o mai (10), tasti volume: regolano il volume, posticipano o fermano (volume), primo giorno della settimana: automatico, sabato, domenica, lunedì (automatico).
- Fermare la sveglia: gesto di scorrimento o due pulsanti grandi (gesto).
- Notifica prima dello squillo: 2 ore, 1 ora, 30 minuti o mai (2 ore). Il pulsante salta solo il prossimo squillo. Una sveglia "una volta" si spegne.
- Orologio: mostra i secondi (no), orologio di casa (nessuno), data e ora del telefono.
- Timer: suoneria (suono sveglia predefinito), vibrazione (sì), volume crescente (no).

### Widget
- Doppio orologio per la schermata Home: ora locale e prima città dell'elenco, o l'orologio di casa se non ci sono città.

### Orologio analogico e salvaschermo
Aggiunti su richiesta dell'utente dopo la prima consegna.
- Stile digitale o analogico per l'ora locale. Le città restano in cifre: le lancette non dicono se è mattina o sera.
- Salvaschermo di sistema: ora, data e prossima sveglia su fondo nero. Stile proprio, modalità notturna molto tenue, attiva di base. L'orologio si sposta ogni minuto per non segnare lo schermo.
- Si chiude da solo se suona una sveglia o un timer. "Mostra adesso" lo apre subito, un tocco lo chiude.

## Vincoli
- Nessuna libreria nuova. Testi in inglese e italiano, solo in risorse. Tutto resta sul telefono.
- Anti obiettivo: rendere meno affidabili le sveglie.

## Fuori
Riposo, altri widget, meteo.

## Approcci
- **A. Stato in memoria protetta del dispositivo, allarme di sistema per ogni timer. Scelto.** Leggibile prima dello sblocco, nessuna migrazione del database.
- B. Tabelle Room. Illeggibili prima dello sblocco e servirebbe una migrazione.
- C. Servizio sempre attivo mentre un timer corre. Consuma batteria e OxygenOS lo può chiudere.
