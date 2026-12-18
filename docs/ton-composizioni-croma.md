# Croma per strato

In **Dati tecnici → Composizioni → Ricetta per strato**, il calcolo del croma
è sempre disponibile. Il croma è sulla stessa riga del titolo dello strato e
della targhetta di stato, a destra, con l’etichetta a sinistra della casella. Il campo del nome facoltativo non è mostrato;
gli eventuali nomi già salvati restano conservati.
Le percentuali non hanno etichette sopra le caselle; tooltip e descrizioni
accessibili mantengono il significato di tinta e totale. Selettori delle polveri,
percentuali e pulsanti di rimozione sono alti 34 px. La barra con aggiunta, copia
e comandi dello strato rimane in fondo al riquadro: lo spazio libero si dispone
fra elenco e pulsanti. Quando sono affiancati, il riquadro dello strato e quello
del riepilogo si estendono fino al fondo dell’area disponibile. In finestra
ridotta i pannelli mantengono lo scorrimento necessario ai contenuti.
Non ci sono interruttori di modalità, ricerca o paginazione delle polveri:
il selettore contiene tutte le revisioni approvate disponibili e conserva
l’eventuale revisione storica già usata dalla ricetta.

Le righe e i selettori seguono l’ordine **fornitore → colore (bianca, gialla,
rosa, grigia) → classe Y → codice alfabetico**. Le righe senza selezione
rimangono in fondo. Gli sfondi mantengono la palette comune delle polveri.

## Due percentuali, un croma scelto dall’utente

- Per le rosa e gialle, **Tinta %** indica il rapporto fra tutte le sole rosa e
  gialle; **Totale %** indica la quota di quella polvere nell’intero
  strato. Entrambe le caselle sono modificabili.
- Cambiare la tinta aggiorna le percentuali finali con il croma impostato.
  Durante il riequilibrio è possibile avere temporaneamente una tinta diversa
  dal 100%.
- Cambiare una percentuale finale aggiorna la tinta corrispondente. Le quantità
  delle altre polveri rimangono ferme: riequilibrarle spetta all’utente.
- Per bianche e grigie compare solo la percentuale finale modificabile; il
  selettore occupa anche lo spazio libero della casella tinta.
- Il croma resta **fisso durante l’editing** e viene cambiato solo dall’utente.
  Le bianche non vengono completate o ripartite automaticamente.

La targhetta accanto al titolo dello strato mostra insieme totale della miscela
e totale della tinta. Diventa verde quando i totali sono corretti, rossa quando
uno dei due è incompleto o ci sono valori da correggere. Il totale della tinta
non si applica agli strati senza polveri rosa/gialle.

## Formula e esempio

La regola empirica del laboratorio, espressa con frazioni, è:

`quota rosa/gialla = (ppm / 2000 − quota grigia totale) × rapporto rosa/gialla`.

Con i campi espressi in percentuale:

`percentuale finale = (ppm / 20 − percentuale grigia totale) × tinta / 100`.

Con **1000 ppm**, **1% grigia**, **60% gialla e 40% rosa** fra le colorate:

| Polvere | Percentuale di tutto lo strato |
| --- | ---: |
| Gialla | 29,4% |
| Rosa | 19,6% |
| Grigia | 1% |
| Bianche da inserire manualmente | 50% |

Le grigie vengono sommate prima della sottrazione. I ppm restano distinti dal
bilancio chimico degli ossidi e dalla classe Y.

## Inclusione delle grigie nei ppm

Nella ricetta per strato, accanto ai ppm, la spunta **Includi le polveri grigie
nei ppm** determina il calcolo per tutte le grigie dello strato. Attiva:
`quota rosa/gialle = ppm / 20 - quota grigia`; disattiva:
`quota rosa/gialle = ppm / 20`, con le grigie aggiunte separatamente.
La scelta viene salvata per strato con ppm e tinte, copiata nelle nuove versioni
e protetta nelle versioni approvate. La V41 conserva il comportamento precedente
per tutte le ricette esistenti, impostando la spunta attiva come valore iniziale.

## Arrotondamento e salvataggio

I campi percentuali conservano e mostrano fino a **quattro cifre decimali**. I nuovi calcoli
ripartiscono le quote rosa/gialle a passi di 0,1% per le ricette semplici.
Le ricette già contenenti percentuali con più di un decimale (incluse quelle
importate) mantengono quattro decimali anche quando si modificano ppm o tinte;
lo stesso vale quando si inseriscono quantità più precise. Gli eventuali residui
sono assegnati ai maggiori resti affinché la somma arrotondata rimanga coerente.
Il calcolo inverso usa la stessa quota colorata arrotondata. Con un croma che
richiede più precisione delle quote in decimi, la miscela rappresenta la sua
approssimazione; il campo croma non viene corretto automaticamente.

Aprire una ricetta precedente non modifica né arrotonda le percentuali già
salvate a quattro decimali. Il tooltip della percentuale riporta il valore
esatto conservato; solo un intervento esplicito cambia quella quantità.

Il database conserva le percentuali fisiche positive e, per gli strati modificati
con il calcolo del croma, anche **i ppm scelti e le tinte inserite**. Questi input
sono indipendenti dall’arrotondamento delle quantità finali: 89% / 11% rimangono
89% / 11% dopo salvataggio, riapertura, copia e approvazione; 415 ppm rimangono
415 ppm anche se le percentuali in decimi corrispondono per calcolo inverso a
416 ppm. Le copie e lo storico delle versioni includono questi valori.

La V40 aggiunge due colonne facoltative (`PPM_OBIETTIVO` negli strati, `TINTA`
negli ingredienti), senza riscrivere ricette approvate o percentuali esistenti.
Le composizioni precedenti non contengono gli input originari: finché non si
modifica il croma o la tinta, la schermata continua a ricavarli dalle percentuali
salvate. Non è possibile recuperare con certezza i valori inseriti prima della
correzione. Aprire o salvare una ricetta storica senza interventi sui calcoli
non ricalcola le quantità e non inventa input originari. I candidati allo 0%
restano limitati alla sessione di modifica, come prima.

Il croma accetta 0–2000 ppm e deve coprire il grigio inserito. Le bozze possono
avere le bianche da completare. Per approvare servono miscela e tinta complete,
oltre ai controlli di validità già previsti. Le versioni approvate restano
in sola lettura.

## Importazione da file

Lo [strumento di importazione](../scripts/composition-import/LEGGIMI.md) effettua
prima un controllo in sola lettura dei cataloghi e calcola le quote fisiche a
quattro decimali, conservando i rapporti originali e il totale al 100%. La scrittura
crea bozze con i servizi applicativi in una sola transazione. Le versioni approvate,
le bozze diverse già esistenti e i lotti prodotti non vengono sovrascritti.
Le ricette identiche già importate vengono riconosciute e non duplicate.
