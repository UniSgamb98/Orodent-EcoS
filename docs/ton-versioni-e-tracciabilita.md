# Versioni, revisioni e tracciabilità TON

## Numerazione e approvazione

Una modifica diretta ai dati versionati prepara una nuova **versione**. Un
aggiornamento proveniente da una dipendenza approvata crea una **revisione**:
`v1 r1 → v1 r2 → v2 r1`. I salvataggi successivi della stessa bozza mantengono
identificativo, numero e data di creazione. Non sono nuove revisioni tecniche.

La scheda **Storico** usa le colonne **Versione | Revisione | Origine | Data**.
L'origine indica “Nuova versione” per la modifica diretta e conserva l'elemento
che ha avviato la catena per gli aggiornamenti ereditati. La data comprende
anche l'orario. Le origini precedenti non ricostruibili sono indicate come tali.
Gli audit nativi precedenti restano nel database senza essere reinterpretati
come nuove versioni funzionali.

| Elemento | Dati versionati | Dati anagrafici modificabili separatamente |
| --- | --- | --- |
| Polveri | Scheda tecnica, classe Y e ossidi | Anagrafica descrittiva |
| Composizioni | Ricetta e dati della composizione | Prodotto di appartenenza fisso |
| Modelli disco | Parametri, strati, sovramateriali, diametri e stampi | Note tecniche rimosse dall'editor, contenuti storici conservati |
| Stampi | Diametro | Codice, nome, note e disponibilità |
| Marcature | Testo, dati, calcolo e formati | Nome condiviso della famiglia |
| Regole di cubatura | Formule, descrizione e disponibilità | Nome condiviso della famiglia |
| Programmi di cottura | Programma e passi, con sole versioni | Nome condiviso della famiglia |
| Modelli documento ed etichette | Contenuto del modello | Modifiche in una nuova versione |
| Prodotti | Anagrafica e specifiche nello stesso aggregato | Linea fissa dopo l'associazione |
| Articoli | Sole revisioni, dirette o ereditate | Nessun contatore di versione |
| Linee e presse | Nessuna versione tecnica | Rimangono anagrafiche |

## Propagazione automatica

Solo l'approvazione attiva il nuovo stato. Gli utilizzi correnti vengono
aggiornati nella stessa transazione, senza dover scegliere manualmente la nuova
versione in ogni prodotto. Per esempio:

`polvere → composizione → prodotto → articoli`

`diametro stampo → modello disco → prodotto → articoli`

`regola di calcolo → marcatura e prodotto → articoli`

Un elemento raggiunto da più percorsi viene aggiornato una sola volta. Il
riepilogo successivo al salvataggio elenca le revisioni generate. Se una bozza
manuale o un'incompatibilità impedisce l'aggiornamento, l'intera approvazione
viene annullata: le bozze e gli stati precedenti rimangono disponibili.

La propagazione considera anche una versione precedente ancora effettivamente
usata da un prodotto. Una revisione ereditata di quella versione non sostituisce
la versione più recente di un'altra diramazione della famiglia.

## Versione unica del prodotto

Anagrafica e specifiche condividono bozza, numero e approvazione. La prima
bozza può esistere prima della scelta di composizione e modello. Le specifiche
completano quella stessa bozza. Le versioni approvate devono avere i riferimenti
tecnici completi e coerenti.

Dopo un'approvazione, **Salva bozza** prepara le modifiche della nuova versione;
**Salva e approva** le rende effettive insieme ai riferimenti produttivi.
L'approvazione è disponibile sia dall'anagrafica sia dalle specifiche. Gli
aggiornamenti ereditati mantengono la versione e incrementano la revisione.
Gli articoli ricevono a loro volta una revisione.

**Usa come nuova versione** recupera i contenuti di una specifica precedente
creando una nuova versione del prodotto. Non riscrive il significato della
versione già utilizzata. Un operatore non può sovrascrivere una bozza modificata
nel frattempo da un'altra postazione, nemmeno alternando anagrafica e specifiche.

Le produzioni confermate mantengono piano e riferimenti originali. Le bozze di
produzione ricaricano le specifiche correnti. Una schermata rimasta aperta sulla
configurazione precedente deve aggiornare i dati prima del salvataggio o della
conferma, conservando le quantità inserite.

## Lotto, numero disco e marcatura

**Articolo + lotto** restituisce i dati comuni congelati, le configurazioni e
regole utilizzate, i piani di produzione e i dati delle etichette emesse.
**Articolo + lotto + numero disco** aggiunge letture, ingressi numerici, risultati
e testo di marcatura di quel disco, con le eventuali correzioni precedenti.

La numerazione è stabile nell'ambito articolo/lotto, anche quando il carico
comprende più piani. Un nuovo carico non può mescolare per lo stesso articolo e
lotto configurazioni, revisioni anagrafiche o date di produzione differenti.
Le assegnazioni vengono annullate insieme al carico se la verifica fallisce.

Ogni salvataggio che modifica una lettura conserva atomicamente:

- letture originali del micrometro e della bilancia;
- mappatura delle colonne e valori numerici utilizzati;
- versione esatta del calcolo e della marcatura;
- risultati del calcolo e testo finale, con i decimali scelti nel modello;
- operatore e data delle misure.

Il testo conservato non viene ricalcolato durante la consultazione. Una
correzione delle letture crea un nuovo stato delle misure, lasciando intatto
quello precedente. Se una marcatura assegnata non può essere calcolata, il
salvataggio dell'intero gruppo di misure viene annullato. Le letture parziali
restano salvabili. Se manca un modello di marcatura, vengono conservati le
letture e l'esito dell'elaborazione disponibile.

La ricerca è disponibile in **Tracciabilità → Ricerca lotti e articoli**.
Il testo mostrato è quello calcolato e conservato dall'applicazione; questa
funzione non invia comandi a un dispositivo di incisione.

### Colonne degli strumenti

Gli ingressi concordati sono diametro medio `D`, diametro massimo `Dmax`, altezza
media `Hmedia` e peso `P`. La configurazione iniziale usa, in questo ordine, le
prime tre colonne del micrometro, con il peso dalla bilancia. Le colonne sono
numerate a partire da 1:

```properties
misurazioni.micrometro.colonna.diametro=1
misurazioni.micrometro.colonna.diametro_massimo=2
misurazioni.micrometro.colonna.altezza=3
```

Le letture del micrometro sono separate da tabulazioni; sono accettati punto o
virgola decimale. Le colonne possono essere riordinate nelle impostazioni senza
modificare le elaborazioni precedenti, che conservano la propria mappatura.
La data di scadenza rimane la data di produzione più cinque anni.

### Dati precedenti

La migrazione conserva gli ID e i riferimenti disponibili. Un vecchio numero
disco mai registrato non viene dedotto dal numero di riga o dall'ID interno.
La schermata lo mostra con “—”. Un disco precedente mai misurato può ricevere
un numero al primo nuovo salvataggio, se il lotto è omogeneo. I numeri di dischi
con misure storiche non vengono inventati.

Eventuali lotti storici con dati differenti mantengono tutte le varianti e sono
segnalati nella ricerca. Non vengono trasformati artificialmente in un unico
stato tecnico. Le vecchie misure senza elaborazione conservata rimangono tali.
Le marcature salvate possono essere inviate al file letto da Claricom;
vedi [Misurazioni](misurazioni.md#integrazione-claricom).
