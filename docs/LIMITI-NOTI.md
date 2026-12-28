# Limiti noti

Punti minori emersi nelle revisioni e lasciati per dopo.

## Affidabilità
- Una sveglia "una volta" persa a telefono spento suona il giorno dopo alla stessa ora.
- Telefono bloccato per più di 8 giorni dopo un riavvio: le sveglie oltre l'ottavo giorno non sono in cache.
- Cambio di fuso orario a telefono bloccato: valgono gli orari vecchi fino allo sblocco.
- Notifica di emergenza a schermo intero scartata: la sveglia non suona. Solo Android 12 senza sveglie esatte.
- Riavvio e sblocco quasi simultanei: breve corsa tra le due riprogrammazioni. Vince quella completa.
- Notifica "Rinviata fino a" scorribile su Android 14+. Il rinvio suona comunque.
- Apertura dell'app e "Annulla rinvio" nello stesso istante: il rinvio può suonare una volta.
- Timer su Android 11 e precedenti: a telefono fermo da tempo il sistema può ritardare il secondo di due timer vicini, fino a 9 minuti.
- Timer: se il telefono si riavvia con l'ora sbagliata, il tempo rimasto è sbagliato.
- Timer scaduto proprio durante il riavvio su Android 15 o più recente: da provare sul telefono.
- La notifica prima dello squillo può arrivare fino a 10 minuti dopo l'ora scelta e non sveglia il telefono: compare quando lo usi. Dopo un riavvio serve lo sblocco.

## Interfaccia
- Il widget mostra solo la prima città dell'elenco.
- Nessun riscontro quando "Imposta" o "Proponi ora" non hanno nulla da fare.
- La modifica di una sveglia si perde ruotando lo schermo.
- Le sveglie di prova restano nella lista dopo aver suonato.
- Un salvataggio fallito chiude comunque la schermata. L'errore finisce solo nel log.
- Il primo rifiuto di un permesso nell'introduzione apre già le impostazioni.

## Codice
- Mancano alcuni test su ViewModel, ConflictActivity e PlacesViewModel.
- Database alla versione 1 senza strategia di migrazione.
