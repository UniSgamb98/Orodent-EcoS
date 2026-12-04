# Cubaggio

Aprire **TON → Cubaggio → Regole di cubatura**, nel gruppo **Lavoro**.
La pagina usa l'elenco comune TON: ricerca, **Aggiorna**, filtro degli archiviati,
tabella che occupa lo spazio disponibile e **Nuova regola** in alto a destra.
Il doppio clic su una riga apre l'editor, composto da tre schede.

## Dati generali

Ogni regola ha un **codice univoco**, un **nome**, una **descrizione** e lo stato
attiva/archiviata. Il codice rimane bloccato quando la regola è utilizzata oppure
ha una versione approvata o importata. Modifiche concorrenti e codici duplicati
sono segnalati. Uscire da un editor modificato richiede conferma; durante il
salvataggio la navigazione è bloccata.

## Formule

Gli ingressi disponibili sono **D** (diametro medio in mm), **Dmax** (diametro massimo
in mm), **Hmedia** (altezza media in mm) e **P** (peso in g). Sono valori positivi.
**PI** o **pi** rappresentano π.
Ogni riga assegna un nome al risultato di un'espressione e le righe successive
possono riutilizzarlo. Sono accettate entrambe le forme:

```text
Hmedia + D = a1
risultato = a1 * P
```

Un esempio per volume in mm³ e densità in g/mm³:

```text
PI * (D / 2)^2 * Hmedia = volume
P / volume = densita
```

Sono disponibili `+`, `-`, `*`, `/`, `^`, parentesi e le funzioni `sqrt()`,
`cbrt()`, `abs()`. I decimali possono usare la virgola oppure il punto, senza
separatori delle migliaia. `#` introduce un commento fino alla fine della riga;
le righe vuote sono ignorate. I nomi distinguono maiuscole e minuscole, iniziano
con una lettera e possono contenere lettere ASCII, cifre e `_` (massimo 32
caratteri). Non si possono ridefinire ingressi, costanti o risultati precedenti,
né usare risultati prima della loro definizione. Non viene eseguito codice di
scripting. Limiti: 16000 caratteri e 200 righe per programma, 400 termini e 48
livelli di annidamento per espressione.

**Valori di prova** permette di inserire D, Dmax, Hmedia e P e premere **Prova formule**.
La tabella mostra tutti i risultati nell'ordine delle formule. Gli errori
indicano la riga interessata; divisioni per zero e risultati non reali o fuori
intervallo sono segnalati. Cambiare formule o ingressi azzera la precedente
anteprima. I valori di prova non sono misurazioni e non vengono salvati.

## Versioni

**Salva bozza** conserva anche formule incomplete e aggiorna la stessa bozza.
**Salva e approva** verifica la sintassi e attiva una nuova versione. La prova
con valori realistici verifica gli errori dipendenti dagli ingressi.

**Crea nuova versione** copia il contenuto in una bozza `vN+1`. Il nome condiviso
resta modificabile. La scheda **Storico** usa Versione, Revisione, Origine e Data;
per le regole, che hanno sole versioni, la revisione funzionale è assente.

## Specifiche di produzione e dati preesistenti

Nelle **Specifiche di produzione** del prodotto, **Riferimento metodo di calcolo**
è un selettore delle versioni approvate. Salva l'identificativo della versione
precisa. Una nuova approvazione propaga automaticamente revisioni ai prodotti,
alle marcature e agli articoli coinvolti. Le specifiche precedenti rimangono
immutabili per le produzioni già confermate. Le
regole archiviate restano visibili per i riferimenti esistenti e non possono
essere assegnate nei nuovi salvataggi.

La migrazione **V26** aveva creato `TON.REGOLE_CUBATURA` partendo dai riferimenti
testuali già presenti nelle specifiche. La migrazione **V27** aggiunge gli
snapshot in `TON.REGOLA_CUBATURA_VERSIONI` e il riferimento
`TON.CONFIGURAZIONI_PRODOTTO.calcolo_versione_id`. Collega ogni specifica
preesistente a uno snapshot della sua regola, conservando codice e dati originali.
Le regole già utilizzate sono importate nello stato **Importata senza formule**:
non vengono inventate formule. Per usarle in nuovi salvataggi occorre creare e
approvare una nuova versione con il programma. Le regole non utilizzate vengono
importate come bozze modificabili. Le produzioni già preparate conservano i
propri riferimenti originali.

Le misurazioni salvate conservano gli ingressi D, Dmax, Hmedia e P, i risultati e il
testo della marcatura assegnata. La consultazione è disponibile per articolo,
lotto e numero disco. Le marcature salvate possono essere inviate al file letto da Claricom;
vedi [Misurazioni](misurazioni.md#integrazione-claricom).
Vedi [Versioni e tracciabilità](ton-versioni-e-tracciabilita.md).
