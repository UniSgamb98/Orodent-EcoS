# TON: implementazione di versioni, revisioni e rintracciabilità

Stato: in corso. L'utente ha autorizzato l'implementazione del riepilogo discusso
in conversazione. Nessuna GitHub Action deve essere avviata per questo lavoro.

## Regole approvate

- Versione: modifica tecnica diretta. Revisione: aggiornamento indiretto da una
  dipendenza. Una nuova versione riparte da r1. Salvataggi della stessa bozza non
  creano revisioni storiche. Articoli: solo revisioni, per modifiche proprie o
  ereditate, senza azzeramento.
- Propagazione solo all'approvazione, automatica e transitiva sugli utilizzi
  correnti. Nuove revisioni attivate senza adozione manuale. Un solo aggiornamento
  per elemento per evento, anche nei percorsi convergenti. Nessun aggiornamento
  parziale in caso di incompatibilità o conflitto; bozze manuali protette.
- Storico comune: Versione | Revisione | Origine | Data. Origine persistita è la
  radice della catena (tipo, identità, versione), non soltanto il genitore diretto.
  Le date sono quelle di creazione, non l'ultimo salvataggio. Consultazione in
  sola lettura. Versione assente per articoli; revisione assente per elementi con
  sole versioni. Origini storiche non ricostruibili non devono essere inventate.
- Polveri: scheda tecnica versionata; anagrafica liberamente modificabile.
- Composizioni: versionate, prodotto fisso.
- Modelli disco: parametri versionati; eliminare Note tecniche dall'editor,
  conservando i contenuti storici.
- Stampi: diametro versionato; codice, nome, note e stato nell'anagrafica libera.
- Presse e linee: nessun versionamento tecnico.
- Marcature e regole di cubatura: nome comune liberamente modificabile; altri
  dati versionati. Programmi di cottura: versioni e nome comune modificabile.
- Documenti ed etichette: versionati.
- Prodotto: linea fissa; modifiche dirette di anagrafica o specifiche creano una
  versione unica del prodotto; modifiche ereditate creano revisioni. Gli articoli
  ricevono una revisione anche quando cambia il prodotto.
- Articolo + lotto identifica univocamente tutti i dati comuni e le regole usate.
  Articolo + lotto + numero disco identifica misure, risultati e marcatura finale
  del singolo disco. Impedire configurazioni comuni differenti nello stesso lotto
  per lo stesso articolo. Numerazione disco stabile e univoca in tale ambito.
- Produzioni confermate, carichi registrati, documenti emessi e dischi prodotti
  mantengono i riferimenti originali. Marcatura finale e valori usati conservati,
  mai ricostruiti con configurazioni correnti.
- Migrazione conservativa: mantenere ID, vecchi riferimenti e storico disponibile.
  Non reinterpretare le vecchie revisioni di bozza come modifiche tecniche.

## Sequenza di lavoro

1. Schema e infrastruttura condivisa di storico/origini/propagazione, con test
   delle migrazioni e delle transazioni.
2. Snapshot tecnici immutabili e stampi versionati; approvazioni e dipendenze.
3. Aggregato prodotto, revisioni articoli e riferimenti produttivi congelati.
4. Rimozione revisioni da salvataggio bozza; nomi comuni modificabili.
5. Scheda Storico comune e riepilogo delle revisioni generate.
6. Rintracciabilità lotto/disco e marcatura persistita.
7. Test completi, documentazione finale, commit e pubblicazione del branch.

## Avanzamento verificato

- Base iniziale: commit `00a0d4f`, schema database 35.
- Letti i servizi di specifiche, modelli disco, attrezzature e marcature e i
  vincoli SQL dei riferimenti. Le versioni correnti sono distribuite tra tabelle
  diverse; le identità fisiche dei vecchi snapshot devono rimanere immutate.
- In lavorazione (non ancora pubblicato): migrazione V36, registro degli eventi
  con origine radice, snapshot aggregati, coordinatore transazionale delle
  approvazioni. Gestiti percorsi convergenti, conflitti con bozze, rollback,
  revisioni delle dipendenze e degli articoli. Nessun riferimento delle produzioni
  precedenti viene sostituito.
- Stampi: percorso completo anagrafica/diametro/Storico; selezione dei soli diametri
  approvati nei modelli, riferimenti tecnici espliciti nelle quattro tabelle dei
  gruppi. Modificare nome/note non invalida il diametro scelto. Rimosse Note
  tecniche dall'editor modello, conservando i dati precedenti.
- Collegati al coordinatore i servizi di polveri, composizioni, modelli disco,
  marcature, regole di cubatura, documenti/etichette, programmi di cottura e
  approvazione specifiche prodotto. Gli aggiornamenti transitivi copiano gli
  aggregati invece di riscrivere i vecchi record. I decimali della copia sono
  conservati esplicitamente (regressione scoperta dal test dello stampo 99,2 mm).
- Bozze marcatura/regola/programma aggiornate sullo stesso ID e con la stessa data
  di creazione; le vecchie revisioni presenti prima della migrazione restano.
  Nome condiviso su identità marcatura/programma e anagrafica regola; modificabile
  anche dopo l'approvazione. Modifiche tecniche richiedono una nuova versione.
- Storico comune collegato a polveri, composizioni, modelli, stampi, marcature,
  programmi e regole. In lavorazione anche cataloghi e finestra documenti.
  Rapporto delle revisioni mostrato solo dopo commit e se sono state generate
  revisioni; i casi senza revisioni mantengono la normale conferma della pagina.
- Verificato: DatabaseSchemaTest (23), TechnicalApprovalsTest (14, inclusa concorrenza),
  CompositionServiceTest (15), PowderServiceTest (17), DiskModelServiceTest (12),
  ModelMouldServiceTest (4), EquipmentServiceTest (4), test migrazioni cubatura (5),
  MarkingTemplateServiceTest (4), FiringProgramServiceTest (4), UI attrezzature e
  UI programmi di cottura. Log principali sotto /workspace/ton-versioning-*.log.
- Le regressioni della cancellazione dell'articolo inutilizzato e delle fixture
  di migrazione sono risolte. Corretta anche lettura unica dei CLOB Derby negli
  snapshot. Ultime integrazioni dei cataloghi/documenti e delle specifiche in
  verifica: /workspace/ton-versioning-checkpoint.log.
- Restano: versione prodotto unica comprendente anche l'anagrafica (ora l'origine
  della versione è ancora la specifica), gestione dei cambi anagrafici prodotto,
  rintracciabilità articolo/lotto/disco e marcatura finale persistita. Controllare
  tutte le query di selezione per evitare duplicati vN con più rN, e rieseguire
  migrazioni, test servizi, produzione/stampa e UI. Non è ancora una funzionalità
  completa né distribuita. HEAD di partenza invariato: `00a0d4f`.

Aggiornare questa sezione a ogni passaggio verificato con file, test eseguiti,
risultati, commit e lavoro restante. Non presentare una fase parziale come
implementazione completa all'utente.

## Prossima fase: aggregato prodotto

La versione del prodotto deve comprendere anagrafica e specifiche, con una sola
numerazione. Evitare un secondo contatore indipendente e conservare gli ID delle
configurazioni già utilizzate dai piani. Una soluzione da completare è estendere
l'aggregato configurazione esistente con l'anagrafica della versione e consentire
riferimenti tecnici incompleti esclusivamente durante la bozza. Le versioni
approvate devono mantenere tutti i vincoli sui riferimenti tecnici.

- Alla creazione prodotto, un'unica bozza v1 può esistere prima che siano pronte
  composizione e modello; compilare le specifiche completa la stessa bozza.
- Modifiche anagrafiche dopo l'approvazione preparano una nuova versione; i dati
  effettivi cambiano all'approvazione. Proteggere eventuali bozze già aperte e
  verificare anche il loro token, oltre al contatore dell'identità.
- Lo stesso aggregato e gli stessi pulsanti devono gestire approvazione da
  anagrafica e da specifiche. La linea del prodotto resta fissa.
- Aggiornamenti ereditati copiano l'aggregato approvato nella stessa v e r+1;
  anche gli articoli ricevono una revisione. Nessun piano precedente cambia.
- Le vecchie anagrafiche non ricostruibili non vanno sostituite con valori
  correnti presentati come storici. Restano disponibili i vecchi audit.
- Adeguare la cancellazione del solo prodotto nuovo, mai utilizzato: l'eventuale
  prima bozza tecnica non deve renderlo artificialmente "utilizzato"; non
  eliminare dipendenze reali o più versioni già conservate.

Dopo l'aggregato, completare riferimenti articolo-stato nei piani/dischi, identità
univoca articolo/lotto/numero disco, omogeneità tecnica del lotto e conservazione
atomica di misure, risultati e marcatura finale. La marcatura deve usare i valori
congelati del lavoro, non l'anagrafica corrente. Questa fase NON è implementata.

## Verifica al momento della ripresa

- Reactor locale completato con successo: CatalogServiceTest (28),
  CatalogDetailsUiTest (1), FiringServiceTest (9), MeasurementJobsServiceTest (7).
  Log: /workspace/ton-versioning-integration-v5.log.
- Verificati anche ProductionServiceTest (11), FiringProgramServiceTest (4),
  TonSchemaTest (17), FiringLoadProgramSchemaTest (1), TechnicalApprovalsTest (14).
- La propagazione include le versioni precedenti ancora usate dai prodotti: una
  revisione ereditata aggiorna soltanto quella versione, senza sostituire la testa
  più recente della famiglia. Il modello di produzione confermato resta immutato.
- Storico comune completato anche per cataloghi e finestra documenti. Risolti
  programma storico senza famiglia, fixture migrazioni e vecchi controlli UI.
