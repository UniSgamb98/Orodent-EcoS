# Etichette dei dischi

In **TON → Documenti → Modelli documenti**, **Nuovo modello** apre un foglio bianco. Nel pannello **Pagina** scegli **Etichetta dischi** come utilizzo e imposta il formato, ad esempio 100 × 65 mm. Nel pannello **Pagina** puoi scegliere A4 oppure larghezza, altezza e margini in millimetri.

Il formato, il contenuto e le immagini appartengono alla versione del modello. Una versione approvata è in sola lettura: per cambiare etichetta o supporto crea una nuova versione. I modelli precedenti restano disponibili.

La sezione **Dati automatici** del pannello di inserimento offre i campi del lavoro come oggetti autonomi, senza testo aggiuntivo nel riquadro. Il pannello offre inoltre i simboli REF, MD, LOT, fabbricazione, non riutilizzare, istruzioni, UDI, fabbricante, CE, numero modello (# nel rettangolo), tenere all’asciutto e data di scadenza. **Immagine dal PC** importa PNG, JPEG o WebP fino a 2 MB per immagine; la copia viene incorporata nel modello. Posizione e dimensioni dell’immagine si modificano nel pannello delle proprietà oppure trascinando il riquadro.

Le anteprime dei simboli hanno la stessa altezza visibile, con larghezza proporzionale:
Anche i nuovi simboli sul foglio partono da un’altezza comune di 8 mm. MD usa
lo stesso rapporto larghezza/altezza dei riquadri REF e LOT; le vecchie immagini
MD vengono uniformate quando il modello viene aperto in modifica. La consultazione
delle versioni approvate e le etichette già emesse mantengono la geometria storica.

Selezionando il simbolo CE della libreria compare **Numero organismo notificato · CE**.
Inserisci quattro cifre, ad esempio `0051`: il numero viene disposto in basso a destra
nello stesso oggetto. Altezza del marchio e numero restano proporzionati durante
il ridimensionamento. Il riquadro si allarga automaticamente, includendo il numero
nella selezione e nello snap. Lascia il campo vuoto per il solo marchio CE.

**Inserisci** e **Pagina** rimangono sopra il contenuto scorrevole del pannello
sinistro. **Snap** e **Deseleziona** rimangono nella barra sopra l'area scorrevole
del foglio. I blocchi del laboratorio mostrano il proprio nome o titolo personalizzato
sulla maniglia e nelle proprietà. La selezione degli oggetti è indicata dai contorni,
senza la tinta blu della selezione nativa del browser.

## Collegamento al prodotto e GTIN

Nelle **Specifiche di produzione** del prodotto scegli una versione approvata nel campo **Modello etichetta**. La produzione conserva quel riferimento tramite la specifica esatta usata per i dischi. Approvare una nuova etichetta non cambia automaticamente le produzioni precedenti.

La specifica con l'etichetta deve essere **predefinita** prima di creare il nuovo
piano: approvarla o selezionarla nel catalogo non basta. Il riepilogo della
produzione mostra la versione di specifica e l'etichetta effettivamente usate.
Le bozze già salvate, i piani confermati e i dischi mantengono la specifica
originale durante carico, cottura e misurazioni.

Il **GTIN · GS1** si imposta nell’anagrafica del singolo **articolo**: i diversi formati commerciali di uno stesso prodotto hanno identificatori distinti. Sono accettati GTIN di 8, 12, 13 o 14 cifre, controllando la cifra finale e conservando la rappresentazione GS1 di 14 cifre. Anche le modifiche al GTIN entrano nello storico dell’articolo. Il campo può restare vuoto per articoli non ancora codificati; una stampa che richiede il GTIN segnala il dato mancante.

## GS1 DataMatrix

Inserisci **GS1 DataMatrix** e selezionalo per modificarne i campi:

| Campo | Valore dal lavoro | Formato di un valore fisso |
| --- | --- | --- |
| GTIN · AI 01 | `{{gtin}}` | 14 cifre con controllo valido |
| Lotto · AI 10 | `{{lot}}` | Da 1 a 20 caratteri |
| Produzione · AI 11 | `{{productionDateGs1}}` | AAMMGG |
| Scadenza · AI 17 | `{{expiryDateGs1}}` | AAMMGG |

Le date nel codice sono facoltative: lascia il campo vuoto per omettere l’AI. FNC1 iniziale e separatori tra gli AI sono inseriti dall’encoder GS1. Una stringa numerica concatenata non viene suddivisa automaticamente: il lotto ha lunghezza variabile e renderebbe ambigua la lettura.

### Usare il formato di uno specifico campo automatico

Nelle proprietà di un campo **GTIN**, **Lotto di cottura**, **Data produzione** o
**Data scadenza** è disponibile **Usa nel GS1 DataMatrix**. La spunta appartiene
alla singola occorrenza del campo: puoi quindi mostrare le date a sinistra in
`mm/yy`, senza spunta, e contrassegnare le copie a destra in `yymm00`.
Per il 05/12/2026, il campo contrassegnato e l'AI 11 contengono entrambi `261200`;
la data completa del lavoro rimane 05/12/2026. Eventuali prefissi fissi come
`(11)` aggiunti accanto al campo non entrano nel suo valore.

La prima spunta attiva **Usa i campi contrassegnati** sui DataMatrix presenti;
un DataMatrix inserito dopo eredita questa modalità. Selezionando il codice,
le proprietà indicano il collegamento. Il GTIN contrassegnato è obbligatorio;
lotto e date non contrassegnati vengono omessi. L'encoder continua a inserire
AI 01/10/11/17, FNC1 e il separatore dopo il lotto.

Ogni tipo di dato ha una sola sorgente: contrassegnare un'altra occorrenza dello
stesso campo toglie la spunta alla precedente. **Duplica** mantiene il formato
ma lascia la nuova copia senza spunta. Le date collegate richiedono sei cifre,
ad esempio `yymmdd` o `yymm00`; formati come `mm/yy` vengono segnalati e non
sostituiscono il formato valido di un campo già collegato. Anche i valori
risultanti vengono controllati prima della stampa.

I modelli preesistenti mantengono le impostazioni del DataMatrix finché non
attivi il collegamento. La modalità originale è disponibile togliendo
**Usa i campi contrassegnati** dalle proprietà del codice. Il collegamento e
le spunte appartengono alla versione del modello, come gli altri formati.

## Stampa da Misurazioni

Apri un lavoro e premi **Stampa etichetta**. Le misure possono essere ancora vuote. La stampa viene preparata fuori schermo e apre direttamente il dialogo del sistema, usando i codici, formato, lotto, forno, temperatura e data di produzione del lavoro. La scadenza viene calcolata automaticamente: **data di produzione + 5 anni**. Si usa la data registrata nella produzione, non il giorno di stampa o di fine cottura. Per il 29 febbraio, in un anno di scadenza non bisestile si usa il 28 febbraio. I campi di testo e l'AI 17 ricevono la stessa scadenza.

Per le produzioni storiche senza modello nella specifica, il messaggio indica la versione del piano e la predefinita attuale del prodotto. Non viene sostituita automaticamente la specifica storica con quella attuale. Per quelle configurate si usa la versione dell'etichetta della specifica originale, anche se successivamente ritirata.

Prima di aprire il dialogo di stampa EcoS conserva l’HTML generato, il modello esatto, i dati, le dimensioni, l’operatore quando disponibile e i collegamenti ai singoli dischi. Annullare il dialogo non elimina questa etichetta preparata. Nella freccia accanto a **Stampa etichetta**, **Ristampa ultima etichetta** usa il contenuto originale; l’azione principale **Stampa etichetta** permette una nuova generazione. Errori di formato e di stampa vengono segnalati nel lavoro senza una finestra di anteprima EcoS. La conferma di invio indica l’accettazione da parte del sistema di stampa, non una verifica dell’uscita fisica.

Il formato deve essere disponibile nel driver della stampante selezionata. Se manca, EcoS indica di configurarlo, senza sostituirlo automaticamente con A4. Anche il foglio operativo utilizza le dimensioni e i margini della propria versione di modello.
