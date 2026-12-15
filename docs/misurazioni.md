# Misurazioni

Modulo autonomo, sempre visibile nella Home di EcoS, che riprende la schermata e
il flusso di [Marzia 1.0.1](https://github.com/UniSgamb98/Marzia/commit/849773dc7e02c086efee27b0a2596b3216f8ec4e).

L'apertura è disabilitata per impostazione predefinita. Solo sulla postazione
che acquisisce dagli strumenti impostare `misurazioni.enabled=true` nel file
`application.properties` (in sviluppo `config/development.properties`). Sugli
altri PC lasciare `false`. Una proprietà assente o diversa da `true` mantiene
il modulo disabilitato: la voce nella Home rimane visibile, ma non è apribile e
non vengono avviate connessioni, nemmeno richiedendo direttamente il modulo.
Dopo una modifica del file, tornare alla Home o riavviare EcoS.

## Lavori e ripresa delle misure

All'apertura si vede **Lavori da completare**, con lavori raggruppati per prodotto,
navigazione ai prodotti sulla sinistra, ricerca per articolo/lotto/forno e
avanzamento delle letture. **Completati** permette di rivedere i lavori per cui
tutti i dischi hanno entrambe le letture salvate. I collegamenti agli strumenti
si controllano dai pulsanti di stato, senza una pagina Strumenti separata.
La colonna **Temperatura · °C** mostra la temperatura finale salvata nel carico,
usata per risolvere `Tfinale` negli step del programma. Un valore storico assente
è indicato con `—`. La fine prevista della cottura continua a determinare quando
il lavoro diventa disponibile.

Un lavoro distingue **carico + produzione + formato**: produzioni con specifiche
diverse rimangono separate anche quando condividono articolo e lotto. Sono proposti
i dischi dei carichi giunti alla fine prevista del ciclo, sommando rampe e
mantenimenti della versione del programma assegnata al carico e arrotondando le
frazioni di giorno come in Cotture. Un termine effettivo registrato ha precedenza.
La disponibilità è una previsione, distinta dalla conferma fisica della cottura.

Doppio clic o Invio aprono la schermata di acquisizione esistente, con prodotto,
articolo, formato, lotto, forno, produzione e regola di cubaggio versionata della
specifica originale. Ogni riga corrisponde a uno specifico disco e mantiene lo
stesso abbinamento durante tutta la lavorazione.

Nel singolo lavoro la barra laterale e il pulsante del menu sono nascosti; **← Lavori**
riporta all'elenco con la sua navigazione. All'apertura il focus è assegnato all'area
di acquisizione: Invio breve acquisisce una misura e Invio tenuto premuto cambia
strumento, senza attivare i pulsanti di navigazione.

Le letture vengono conservate **in memoria durante la lavorazione**: acquisizioni,
correzioni e Reset non scrivono nel database e non ricaricano l'intera lista.
Il contatore **N da completare** si aggiorna usando le letture correnti.
**Salva e stampa etichetta** salva tutte le modifiche in un'unica transazione
nel database EcoS e prepara l’invio delle marcature a Claricom. Le revisioni dei singoli dischi
restano conservate. È possibile salvare anche un lavoro parziale e riprenderlo.

Dopo il salvataggio si apre direttamente il dialogo di stampa del sistema con
il modello della **specifica storica associata ai dischi prodotti**, senza una
finestra di anteprima EcoS. Al termine o annullando il dialogo si torna all’elenco
lavori; le misure salvate rimangono nel database. Se la preparazione o la stampa
fallisce si resta nel lavoro con il messaggio di errore, senza ripetere il
salvataggio delle letture. Dalla freccia accanto a **Stampa etichetta**, il comando
**Ristampa ultima etichetta** riprende il contenuto originale già conservato. La scadenza è sempre
calcolata dalla data di produzione registrata più cinque anni, anche nei dati
GS1, senza chiedere una data all'operatore. Il 29 febbraio diventa il 28 febbraio
quando l'anno di scadenza non è bisestile.

**Stampa etichetta** apre la stampa dello stesso modello, conservando eventuali
letture non salvate nel lavoro e senza salvarle implicitamente. Un modello
assente nella specifica viene segnalato: non si selezionano altri modelli né
il primo dell'elenco. La ristampa storica rimane un comando esplicito.

La stampa usa la versione della specifica realmente associata al piano.
Se manca l'etichetta, il messaggio distingue questa versione dalla predefinita
attuale del prodotto: approvare o visualizzare una nuova specifica non la rende
predefinita e non aggiorna i piani già salvati.

Se si tenta di tornare ai lavori, alla Home o di chiudere la finestra con modifiche
non salvate, compare la conferma **Modifiche non salvate**, condivisa con il
catalogo: «Vuoi scartare le modifiche non salvate prima di continuare?». **No**
conserva le letture e mantiene aperto il lavoro; **Sì** prosegue scartandole.
Dopo un errore di salvataggio si resta nel lavoro con i valori locali e i comandi
**Riprova salvataggio** e **Ricarica lavoro**. Quest'ultimo richiede la stessa
conferma prima di scartare le modifiche. Le modifiche concorrenti non vengono
sovrascritte automaticamente.

La migrazione **V33** introduce `TON.DISCO_MISURE_REVISIONI`: acquisizioni parziali,
correzioni e cancellazioni di valori aggiungono revisioni, conservando le precedenti.
Sono conservati ID del disco, versione della regola, istante e operatore quando
selezionato in EcoS. Dal disco si risale al carico e alle versioni di specifica,
modello e composizione originali. I dati acquisiti prima di V33, che erano solo
in memoria, non possono essere ricostruiti automaticamente.

## Disposizione della schermata

Lo sfondo di acquisizione usa lo stesso azzurro del modulo. Nella fascia superiore,
**← Lavori** è a sinistra; **Reset**, micrometro e bilancia sono centrati;
**Stampa etichetta** è allineato a destra. Le righe delle
letture hanno due pixel di padding in meno sopra e sotto. Il contatore dei dischi
da completare è in basso nella colonna con **Cambia strumento**.

Le informazioni del lavoro si trovano sopra **Acquisisci** nella colonna sinistra:
prodotto, articolo, formato, lotto e nome del forno. Codice forno, numero produzione
e descrizione della regola non vengono mostrati. La colonna scorre quando lo spazio
verticale è insufficiente. Nella fascia inferiore **Copia su appunti** è a sinistra
e **Salva e stampa etichetta** a destra; entrambi i comandi sono attivi quando
l'operazione corrente lo consente.

## Acquisizione

- All'apertura tenta il collegamento a micrometro e bilancia in background.
  Stato verde: collegato; rosso: scollegato; giallo: operazione in corso.
  Clic sullo stato per scollegare o riprovare il collegamento.
- **Acquisisci** legge dallo strumento attivo; **Cambia strumento** passa all'altro.
  Il pedale che invia Invio mantiene il comportamento originale: pressione breve
  per acquisire, pressione di almeno 300 ms per cambiare strumento.
- La misura completa la prima riga senza un valore di quello strumento; in
  mancanza di righe libere segnala che tutti i dischi hanno già quella lettura.
  Le due **×** svuotano separatamente
  micrometro e bilancia, permettendo di riacquisire il dato.
- **Copia su appunti** esporta righe separate da ritorni a capo e colonne separate
  da tabulazioni: dati del micrometro, poi peso in grammi. I decimali usano la
  virgola, come in Marzia, per l'incolla nel foglio Excel esistente.
- **Reset**, dopo conferma, azzera le letture del lavoro conservando i dischi e
  le revisioni precedenti. Uscire dal modulo chiude i collegamenti.

Gli indirizzi sono configurabili nel file `application.properties` dell'installazione
(in sviluppo `config/development.properties`):

```properties
misurazioni.enabled=false
misurazioni.micrometro.host=192.168.1.150
misurazioni.micrometro.port=8600
misurazioni.bilancia.host=192.168.1.201
misurazioni.bilancia.port=1800
misurazioni.timeout.ms=2000
```

Il micrometro usa TCP e comando `T1\r`. La bilancia usa Modbus TCP con j2mod 3.1.1,
unità 255, registri 3–4 per il peso e 1102 per i decimali, conservando la conversione
di Marzia 1.0.1. Per il Keyence, **Acquisisci** usa l'ultima riga numerica ricevuta
non ancora acquisita, anche se arrivata prima del clic, mantenendo il comando
`T1\r` di Marzia. Se non c'è una riga disponibile attende una misura fino al
timeout configurato. Una riga già acquisita non viene riutilizzata: una nuova
riga con valori identici rimane acquisibile. Le risposte come `ER,T1,03`, gli
acknowledgement e le righe non numeriche non sostituiscono la misura disponibile
e non entrano nell'elenco. Se manca una misura numerica viene mostrata l'ultima
risposta non numerica, quando presente; timeout e disconnessioni rimangono errori
espliciti. La coda appartiene alla connessione e viene scartata alla chiusura.

Il salvataggio conserva letture originali, mappatura delle colonne, ingressi D,
Dmax, Hmedia e P, risultati della regola e testo finale della marcatura assegnata. D è
il diametro medio, Dmax il diametro massimo e Hmedia l'altezza media del micrometro
(colonne iniziali 1, 2 e 3), P è il peso della bilancia. L'ordine delle tre colonne
è configurabile tramite `misurazioni.micrometro.colonna.diametro`,
`misurazioni.micrometro.colonna.diametro_massimo` e
`misurazioni.micrometro.colonna.altezza`, numerate da 1. Ogni elaborazione conserva
la mappatura effettiva. Un errore che impedisce la marcatura assegnata annulla
l'intero salvataggio. Le letture parziali restano salvabili.

Il numero del disco è stabile per articolo e lotto; un numero storico sconosciuto
è mostrato come “—”. La consultazione è disponibile nella ricerca di TON.
**Completati** comprende sia i lavori misurati sia quelli confermati come marcati.
La conferma della marcatura fisica avviene solo durante la pulizia Claricom.
Vedi [Versioni e tracciabilità](ton-versioni-e-tracciabilita.md).

Le verifiche automatiche usano strumenti TCP simulati; la prova
con gli strumenti fisici va eseguita sulla postazione di misurazione.

## Organizzazione del codice

`MisurazioniModule` è il punto d'ingresso del modulo. Le responsabilità sono
distribuite tra `view` (schermata), `controller` (azioni e pedale), `model`
(misure, abbinamento e formato per Excel), `devices` (collegamenti e protocolli)
e `config` (impostazioni della postazione). I test seguono gli stessi package.

`DeviceConnections` gestisce connessioni, letture in background e chiusura degli
strumenti; consegna i risultati al controller tramite callback sul thread della UI.
Il controller gestisce la sessione e l'elenco delle misure. I driver Keyence e
bilancia restano interni al package `devices`; i package del modulo non sono
esportati alle altre applicazioni di EcoS.

## Integrazione Claricom

Il terminale legge `C:/CLARICOMDATA/Database/DB_1.xls`. EcoS scrive un vero file
Excel 97–2003 con un solo foglio **Foglio1** e le intestazioni **Colonna1**,
**Colonna2**, **Colonna3**. Ogni disco completo con elaborazione e marcatura storica
valide produce una riga: `articolo_lotto_numeroDisco`, `produzione.ciff`, testo
esatto conservato in `TON.DISCO_ELABORAZIONI`. Le righe di altri lavori restano
presenti. Misure parziali e dischi senza marcatura o numero storico noto non
producono righe inventate. Svuotare una lettura ritira la vecchia marcatura del
disco dal file, conservando lo storico in EcoS.

Il salvataggio delle misure registra anche gli invii pendenti nella stessa
transazione (migrazione **V39**, `TON.CLARICOM_RIGHE`). Dopo il commit EcoS
aggiorna il file e apre la stampa etichetta. Se l’invio fallisce, le misure sono
già salvate; la schermata offre **Riprova invio Claricom**, senza aggiungere
revisioni delle misure. Gli invii pendenti sopravvivono al riavvio e vengono
ripresi al successivo salvataggio, reinvio o controllo di pulizia. Gli esiti e
l’operatore sono conservati in `TON.CLARICOM_EVENTI`.

**Reinvia a Claricom**, nella riga di ciascun lavoro, reinserisce o aggiorna le
marcature salvate e fa ripartire il periodo di permanenza. Non ricalcola i testi
con le specifiche attuali e non altera le revisioni delle misure.

**Pulisci database Claricom** propone i lavori completi per i quali l’ultimo
invio di ogni disco risale a **più di 3 giorni (72 ore)** prima. L’operatore
seleziona i lavori e conferma che tutti i dischi sono stati fisicamente marcati.
Annullare o aprire l’elenco non elimina righe. I lavori in corso sono esclusi.
Soltanto dopo la rimozione riuscita del file lo stato passa a **Dischi marcati**;
le misure, i calcoli e le marcature rimangono nel database EcoS. Il reinvio
riporta il lavoro a **Completato**, mantenendo lo storico delle conferme.

Le righe già presenti prima dell’integrazione vengono adottate alla prima lettura,
con decorrenza dei tre giorni da quel momento. Compaiono nella pulizia come lavori
**Preesistenti**; non vengono attribuiti a dischi EcoS senza un abbinamento certo.

Il file viene letto usando i valori già salvati delle formule Excel, senza
eseguire macro o aggiornare collegamenti esterni. Al primo aggiornamento EcoS
scrive valori testuali autonomi e conserva gli altri lavori. Tiene una copia
precedente `DB_1.xls.ecos.bak`, usa un lock tra scrittori EcoS e sostituisce il
file tramite rinomina atomica. Un file non valido, un codice duplicato, il
limite XLS di 65.535 dischi o una modifica esterna incompatibile fermano l’invio
senza cancellare i dati esistenti. La cartella deve essere scrivibile e il file
non deve essere aperto in Excel durante la sostituzione.

Impostazioni della postazione in `application.properties`:

```properties
misurazioni.claricom.file=C:/CLARICOMDATA/Database/DB_1.xls
misurazioni.claricom.ciff=produzione.ciff
misurazioni.claricom.giorni=3
```

Su postazioni differenti si può indicare il percorso assoluto della cartella
condivisa che contiene lo stesso file letto da Claricom. EcoS non apre una
connessione al database remoto: l’importazione e l’incisione restano gestite
da Claricom. La verifica finale sul terminale fisico va effettuata in sede.

## Foglio marcature Claricom

**Stampa foglio marcature** è disponibile nell’elenco lavori per il lavoro
selezionato e nella schermata di acquisizione, accanto a **Stampa etichetta**.
Ricrea il foglio in memoria dalle ultime misure salvate e apre direttamente il
dialogo di stampa del sistema, con un lavoro separato dall’etichetta. Non mostra
una finestra di anteprima EcoS e non genera o archivia PDF.
Il foglio ha impaginazione fissa: **A4 orizzontale, margini di 10 mm e otto
righe per pagina**. Sedici dischi occupano due pagine, trentadue quattro;
l’ultima pagina contiene i dischi rimanenti senza aggiungere una pagina vuota.
Non usa modelli documento o blocchi dell’editor.

Ogni riga mostra un **Code 128 normale**, l’identificativo leggibile, il numero
stabile del disco e la marcatura esatta salvata. Identificativo e marcatura sono
letti dalle stesse funzioni usate per `DB_1.xls`: `articolo_lotto_numeroDisco` e
l’elaborazione dell’ultima revisione salvata delle misure. Non vengono ricalcolati
usando il modello di marcatura attuale. Le produzioni che condividono articolo e
lotto rimangono separate; non si stampa l’intero catalogo del file Claricom.

L’esito nella schermata di lavoro indica quanti dischi sono stati inviati alla
stampante e quanti non hanno una marcatura salvata. I dischi parziali o senza elaborazione valida sono esclusi;
un numero storico sconosciuto impedisce di generare un barcode inventato.
Le modifiche ancora locali in acquisizione rimangono intatte e non entrano
nella stampa. È possibile ristampare anche dopo la pulizia Claricom: per
richiamare di nuovo quei lavori dal terminale usare **Reinvia a Claricom**.
La stampa del foglio non reinvia i lavori e non cambia permanenza o stato.

I barcode sono generati come barre vettoriali, con checksum Code 128 e zone
bianche laterali di dieci moduli. Non richiedono il font Excel Code 128. Ogni
payload viene verificato tramite decodifica prima di produrre il foglio e i
codici duplicati sono rifiutati. Le prove automatiche decodificano anche le
immagini renderizzate delle singole righe. Identificativi non codificabili,
barcode troppo larghi o testi che non entrano nel formato fermano la stampa:
non vengono alterati i codici né tagliate le marcature. La stampante deve
supportare A4 orizzontale con margini compatibili; copie e intervalli di pagina
sono selezionabili nel dialogo nativo. La leggibilità con lo scanner fisico
va verificata sulla postazione Claricom.

Annullare il dialogo di sistema o un errore della stampante riporta al lavoro,
conservando tutte le modifiche locali. Il comando può essere premuto di nuovo
per riprovare. La chiusura di EcoS durante il caricamento annulla l’apertura del
dialogo. La ristampa usa le revisioni più recenti salvate in quel momento,
quindi comprende le eventuali correzioni delle misure intervenute nel frattempo.

Anche le etichette vengono preparate fuori schermo e inviate direttamente al
dialogo di stampa del sistema. I controlli di formato rimangono attivi: ad esempio,
un riquadro di testo troppo basso segnala l’errore nella schermata del lavoro,
senza aprire l’anteprima e senza dichiarare fallito il salvataggio delle misure.
Il contenuto HTML dell’etichetta e i suoi riferimenti storici rimangono conservati
come prima; non vengono generati PDF temporanei. **Stampa etichetta** genera dal
modello assegnato, mentre **Ristampa ultima etichetta** usa lo snapshot originale,
anche se il modello è stato modificato o non è più assegnato. Annullamento ed
errori della stampante non eliminano lo snapshot già preparato.

## Coordinamento delle finestre e della pulizia Claricom

`MeasurementJobPrinting` possiede le sessioni di stampa di etichette e fogli
marcature, chiudendole insieme al modulo. `ClaricomCleanup` gestisce anteprima,
selezione dei lavori e conferma della pulizia; `MeasurementJobsController`
coordina lo stato del lavoro e mostra l'esito. Le operazioni sui dati rimangono
nei servizi esistenti, con le stesse transazioni e possibilità di ripetere l'invio.
