# Struttura e manutenzione del codice

EcoS è un'applicazione modulare nello stesso processo JavaFX. Maven compila i
componenti insieme; JPMS limita i package accessibili a runtime. Il launcher
avvia l'app in un processo distinto. La mappa dei moduli è nel [README](../README.md#moduli).

## Dipendenze e API pubbliche

- `orodent-app` compone i servizi e scopre i provider con `ServiceLoader`.
- TON, Statistiche, Costi, CRM, Registro e Misurazioni implementano `EcosModule`.
  Usano `module-api`, `core`, i servizi dati e, dove necessario, `documenti`.
- `module-api` espone JavaFX e i tipi pubblici di `ModuleContext`. La dipendenza
  transitiva da `database` è necessaria ai servizi CSV presenti in quel contratto.
- `database` usa `core` e gestisce anche le operazioni produttive condivise tra
  TON e Misurazioni. Connessione e transazione sono passate dal chiamante.
- `documenti` contiene l'editor e l'impaginazione condivisi. `core` contiene gli
  strumenti comuni indipendenti da JavaFX e Derby.
- Il codice dei moduli non importa classi dell'applicazione principale. Il
  launcher include l'app come dipendenza Maven di runtime per il packaging;
  `orodent-performance` può usarla nei test, fuori dalla distribuzione.

Il database esporta contratti e servizi necessari ai chiamanti. I package
`repository.impl`, `csv` e `discovery` sono interni: non vengono esportati né
aperti agli altri moduli. Nuove implementazioni rimangono private al loro modulo
finché non esiste un utilizzo esterno concreto.

## Organizzazione delle funzioni

Una funzione mantiene vicini vista, controller, servizio, repository e modelli.
I livelli si introducono quando hanno una responsabilità reale:

| Parte | Responsabilità |
| --- | --- |
| Vista e controller | Controlli, selezione, stato visivo, avvio dei comandi e gestione degli esiti |
| Servizio | Operazione applicativa, transazione e coordinamento del lavoro in background |
| Repository | Query, scritture e conversione dei risultati del database |
| Modelli e DTO | Valori e risultati espliciti, senza controlli JavaFX |

Il codice JDBC rimane fuori dalle schermate. I tipi data e le eccezioni di
`java.sql` possono comparire nella formattazione e nella gestione degli errori:
non consentono di aprire connessioni o eseguire query. Usare import espliciti
per questi tipi. L'uso di `javafx` rimane
fuori dai package `service`, `repository`, `model` e `dto`.

Per le aree riorganizzate:

- `TechnicalRules` raccoglie i controlli comuni su ricette e strati.
  `LotConfiguration` coordina la sostituzione di un lotto; policy storica,
  persistenza, ricalcolo e coda Claricom restano separati sulla stessa transazione.
- `LotSheetMapper` interpreta gli snapshot conservati e prepara `LotSheet` sul
  worker. La vista visualizza dati già pronti e crea i controlli delle sezioni
  quando vengono aperte, senza leggere il catalogo corrente.
- `ScenarioEditors` coordina quattro editor focalizzati; lo stato condiviso delle
  modifiche non applicate è in `ScenarioEditing`.
- `MeasurementJobPrinting` possiede le sessioni di stampa; `ClaricomCleanup`
  gestisce anteprima e selezione dei lavori da pulire.

Le trasformazioni degli snapshot mantengono compatibili i dati precedenti.
Gli script di migrazione pubblicati non si riscrivono: ogni modifica dello
schema richiede una nuova migrazione. La versione corrente è dichiarata in
[`database/version.properties`](../orodent-database/src/main/resources/database/version.properties).
Le proposte storiche descrivono il disegno dell'epoca; le guide correnti e gli
script versionati descrivono il comportamento e lo schema attuali.

## Controlli locali

`ArchitectureTest`, nei test di `orodent-app`, analizza i sorgenti di tutti i
moduli usando il parser del JDK. Verifica riferimenti Java e descrittori JPMS,
ignorando commenti e stringhe, e controlla le dipendenze Maven verso l'app.
Le prove del controllo includono import statici, riferimenti qualificati e
chiamate JDBC, oltre ai casi consentiti. Non richiede librerie aggiuntive.

Dalla radice della repository, con JDK 21:

```sh
bash mvnw -pl orodent-app -am -Dtest=ArchitectureTest -Dsurefire.failIfNoSpecifiedTests=false test
```

Il controllo è incluso anche nei normali `test` e `verify` dell'intero reactor.
Una build limitata a un altro modulo non esegue i test dell'app: prima di chiudere
una modifica trasversale eseguire almeno il comando sopra e i test pertinenti.
Su Windows usare `mvnw.cmd`. I test sono locali; i workflow GitHub restano manuali
e una release si esegue soltanto su richiesta esplicita.

## Convenzioni di modifica

Usare quattro spazi nei file Java, nomi coerenti con il package e import separati
per gruppo. Formattare i file modificati e mantenere piccole le differenze da
revisionare. Separare le classi quando cambiano le loro responsabilità; evitare
interfacce, classi base o nuovi moduli privi di un utilizzo concreto.

Le verifiche devono coprire i confini coinvolti: compatibilità dei dati storici,
rollback, modifiche concorrenti e, quando cambiano controlli o callback, apertura
e chiusura dell'interfaccia. Le verifiche grafiche usano il profilo `ui-smoke` e
richiedono un display reale o virtuale.

## Operazioni asincrone e componenti UI

`FxCompletion` consegna gli esiti al thread JavaFX senza cancellare il lavoro
sottostante. `FxRequests` gestisce letture indipendenti per nome: un risultato
superato, anche già accodato al thread UI, non aggiorna la pagina. Invalidazione
e chiusura scartano gli esiti, senza interrompere transazioni JDBC in corso.
Le scritture usano direttamente `FxCompletion` e mantengono le proprie azioni di
completamento e chiusura. Il CRM conserva inoltre la serializzazione delle
transazioni e la gestione dell'esito di commit incerto nel suo `AsyncLoader`.

`ProductionView` compone `ProductionQuantities` (righe, celle e quantità) e
`ProductionWeighing` (dosi e miscele); i calcoli rimangono nel servizio/calcolatore.
Nella scheda cliente `ClienteTimelineSection` coordina filtri e stato della
sezione; `ClienteActivityCard`, `ClienteInlineActivity` e `ClienteTimelineEditor`
gestiscono presentazione e raccolta dei singoli tipi di modifica.
`ClienteActivitySupport` contiene i controlli comuni e la lettura del prefisso
CRM2. Queste classi restano interne ai rispettivi package, senza nuove API pubbliche.

Le [misure locali del 14 dicembre 2026](performance-2026-12-14.md) documentano
carichi, risultati e limiti del confronto, senza modificare il database operativo.

## Diagnostica degli errori

`DiagnosticLog` aggiunge data/ora UTC, thread, operazione, riferimento ed eccezione
completa a stderr. Il launcher Windows distribuito raccoglie già questo flusso
in `%LOCALAPPDATA%\Orodent-EcoS\logs\application.log` (oppure nella cartella
utente scelta dal launcher se LOCALAPPDATA non è disponibile). In sviluppo
l'output resta nella console: non viene creato un secondo sistema di log.

Gli esiti gestiti da `FxCompletion` sono registrati prima di accodare il callback
JavaFX, anche se la pagina si chiude nel frattempo; le cancellazioni non generano
errori nel log. Produzione, tracciabilità e scheda cliente specificano nome
operazione e identificativi quando disponibili. Anche salvataggio misure e
operazioni Claricom registrano il fallimento indipendentemente dalla pagina UI.
I riferimenti aggiunti sono identificativi tecnici, senza copiare la scheda
cliente, le misure o il contenuto del documento nel messaggio diagnostico.

La diagnostica non apre finestre e non aggiunge passaggi per l'operatore.
I messaggi operativi esistenti restano invariati. Un problema del flusso di log
non deve bloccare un salvataggio o sostituire l'errore originale.

## Letture statistiche

La dashboard legge insieme i riepiloghi annuali e li riutilizza per gli indicatori
annuali. Le selezioni di date personalizzate rimangono letture distinte. I domini
di documenti e clienti distinti sono aggregati separatamente per il vincolo Derby
su più aggregati DISTINCT nella stessa SELECT. Non viene conservata una cache
fra richieste: una nuova ricarica legge nuovamente il database.

L'analisi prodotti carica per l'elenco soltanto i due anni necessari al confronto,
senza risolvere i nomi dei clienti. Mantiene i riferimenti a cliente e documento
necessari a contare correttamente gli ordini condivisi da più formati. Il repository
aggrega le righe del confronto in Java con le stesse chiavi e somme della query
storica, evitando l'ordinamento esterno Derby sullo storico globale. Cambiare
raggruppamento riutilizza questi dati. Quando si apre un gruppo, il servizio
recupera tutti i suoi codici, anche quelli non più venduti, e legge il relativo
storico completo per clienti, varianti, ritmi e proiezioni. I risultati tardivi
restano soggetti ai controlli già presenti nel controller.

## Storico di consumo incollato da Excel

`ExcelHistory` gestisce lettura e abbinamento dei dati, con modelli immutabili.
`ExcelHistoryView` e il controller dedicato compongono la terza scheda senza
inserire SQL nell'interfaccia. `ConsumptionRepository.references()` legge soltanto
i riferimenti comuni; `ConsumptionService.excel()` produce la fotografia del
calcolo sui worker. La fonte EXCEL usa il catalogo attuale delle specifiche
prodotto, distinto dai riferimenti storici articolo delle produzioni fisiche.
`ConsumptionEngine`, `PowderChart`, `SupplyProjection` e il CSV rimangono condivisi.
`FxRequests` scarta gli esiti tardivi. Non viene introdotta una tabella di
produzioni importate o un movimento di magazzino.
