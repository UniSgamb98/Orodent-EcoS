# TON: implementazione di versioni, revisioni e rintracciabilità

Stato: implementato e verificato localmente. L'utente ha autorizzato il riepilogo discusso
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

- Base iniziale: `00a0d4f`, schema 35. Checkpoint locale della base tecnica:
  `a0a4412`. Nessuna release o GitHub Action avviata.
- V36: storico condiviso, origini radice, propagazione atomica e stampi con
  diametro versionato. V37: versione unica anagrafica/specifiche prodotto. V38:
  stato articolo congelato nei dischi, registro articolo/lotto, numerazione
  stabile e conservazione delle elaborazioni e marcature.
- Servizi collegati: polveri, composizioni, modelli disco, marcature, cubatura,
  documenti/etichette, programmi, stampi e prodotti. Le bozze marcatura/regola/
  programma mantengono ID e data. I nomi delle tre famiglie sono modificabili
  senza riscrivere gli snapshot. Rimosse Note tecniche dall'editor modello.
- Prodotti: prima bozza v1 anche senza riferimenti tecnici. Specifiche e
  anagrafica completano e approvano lo stesso aggregato. I metadati in attesa
  non sostituiscono quelli effettivi dopo l'approvazione della prima versione.
  Verifica del token nativo e della bozza, anche tra i due pannelli. La linea
  resta fissa, colore e altri dati appartengono alla nuova versione.
- Propagazione: considera anche vecchie versioni ancora utilizzate. Le revisioni
  ereditate sostituiscono solo riferimenti della stessa versione. Preservata la
  testa più recente delle altre diramazioni. Protette le bozze manuali,
  verificata la convergenza di più dipendenze e il rollback completo.
- UI: Storico a quattro colonne in tutti gli editor coinvolti, report dopo il
  commit, scheda Diametro negli stampi. Ricerca articolo/lotto/numero disco nella
  sezione Tracciabilità, separando i dati comuni dal risultato del disco.
- Produzione: nuovi dischi collegati allo stato articolo esatto della riga del
  piano. Cottura: assegnazione numeri nel lotto e verifica omogeneità atomica.
  Misurazioni: ingressi, calcoli, marcatura, mappatura, letture e operatore nella
  stessa transazione. Formattatore condiviso tra editor e lavorazione reale.
  Etichette: GTIN e revisione articolo congelati, con ristampa sui dati originali.
- Mappatura definitiva precisata dall'utente il 2 dicembre: D = diametro medio,
  Dmax = diametro massimo, Hmedia = altezza media, P = peso. Default micrometro
  colonne 1/2/3, peso bilancia.
  Ordine configurabile, mappatura conservata per ogni elaborazione.
- Migrazione conservativa: origini sconosciute non inventate, nessuna deduzione
  del diametro storico dello stampo dalla sua anagrafica corrente. I numeri disco
  storici non registrati restano null, salvo assegnazione al primo salvataggio
  di un disco mai misurato. Lotti precedenti non omogenei conservano le varianti.

## Verifiche

- `/workspace/ton-versioning-integrated-trace-v2.log`: reactor BUILD SUCCESS.
  CatalogServiceTest 32, BulkCatalogServiceTest 10, ProductionServiceTest 11,
  FiringServiceTest 9, CatalogDetailsUiTest 1, MeasurementJobsUiTest 1,
  MeasurementJobsServiceTest 11, LabelServiceTest 2. Totale 77 controlli.
  Screenshot della ricerca: `orodent-ton/target/disc-traceability.png`.
- Verificati anche TonSchemaTest 17, TechnicalApprovalsTest 14, servizi polveri,
  composizioni/modelli/stampi, programmi e marcature nei log precedenti. Il test
  di aggiornamento V36→corrente conserva il JSON dello storico approvato.
- `/workspace/ton-versioning-final-validation.log`: 40 controlli su migrazioni
  e schema superati, produzione 12 e marcature 4 superati; editor catalogo,
  composizioni, documenti, programmi, strumenti e cotture verificati con JavaFX.
- `/workspace/ton-versioning-remaining-validation.log`: catalogo 34 e produzione
  UI superati. Costi: tutti i 65 controlli superati dopo l'adeguamento delle
  fixture alle nuove colonne dello schema.
- Il controllo UI del CRM inizialmente andato in timeout è passato nel successivo
  ambiente grafico isolato, senza modifiche al CRM. Anche il confronto sulla base
  iniziale è passato: non è stata attribuita una regressione al codice CRM.
- Verificato che cambiare nome e note dello stampo non invalidi il diametro
  selezionato. Il confronto tecnico usa l'ID della versione del diametro, non la
  revisione anagrafica dello stampo.
- Prodotti: verificati anche archiviazione delle vecchie anagrafiche incomplete e
  mantenimento dei metadati effettivi dopo il ritiro di una versione. Una nuova
  bozza non diventa effettiva soltanto perché manca una versione predefinita.
- Produzione: verificato il rifiuto delle schermate con specifiche superate, la
  conferma dopo aggiornamento e il mantenimento dei riferimenti originali dei
  piani già confermati. Codici articolo fino a 80 caratteri conservati nei dischi.
- I dati comuni di lotto conservano riferimenti immutabili, espansi in lettura,
  evitando di duplicare le immagini dei modelli documento in ciascun lotto.
- `/workspace/ton-versioning-final-flows-v2.log`: stampi UI e servizio 5,
  CRM UI 3, registro 4 e misurazioni 26 controlli superati, inclusi i 12 casi
  di salvataggio, elaborazione, correzione e conservazione delle marcature.
- Il test di avvio è stato aggiornato allo Storico comune e alle specifiche del
  prodotto. Gli editor dettagliati restano coperti dai test UI del modulo TON.
  La prova dell'applicazione usa il database condiviso in rete, approva le
  specifiche, verifica il riepilogo e la catena stampo → modello → prodotto →
  articolo, quindi legge i dati da Costi e Statistiche.
- `/workspace/ton-versioning-app-final-v5.log`: reactor BUILD SUCCESS. Avvio
  dell'applicazione superato; launcher 32 controlli, con un controllo nativo
  Windows escluso sul sistema Linux. Verificati anche avvio con ripristino del
  database, catalogo moduli e Home Registro nei log precedenti.
- Nessun test con strumenti fisici, invio a Claricom o release eseguiti.
  Workflow GitHub Actions mantenuti manuali e mai avviati.

Guida funzionale: [ton-versioni-e-tracciabilita.md](ton-versioni-e-tracciabilita.md).

## Confini dei controlli tecnici e della modifica dei lotti

`TechnicalRules` raccoglie i controlli comuni su ricette e strati, usati sia dalle
approvazioni tecniche sia dalle specifiche di produzione. Le condizioni proprie
per bozza, approvazione e selezione storica restano esplicite nei rispettivi flussi.

`LotConfiguration` verifica la selezione e coordina la sostituzione. Le query e
la persistenza sono in `LotConfigurationRepository`, la compatibilità storica in
`LotConfigurationPolicy`, il ricalcolo in `LotMeasurementRecalculator` e la coda
in `LotClaricomQueue`. Queste classi interne condividono la connessione ricevuta:
nessuna apre o conclude una transazione. Il chiamante mantiene un'unica transazione
per configurazione, elaborazioni e coda Claricom; un errore in qualunque fase
annulla l'intera operazione. La scrittura del file XLS resta affidata al flusso
Claricom già esistente.

## Preparazione della scheda di tracciabilità

`TraceabilityService.detail` prepara anche una `LotSheet` immutabile sul worker.
`LotSheetMapper` interpreta gli snapshot e i formati storici senza consultare il
catalogo corrente; `LotFactsView` visualizza riepilogo, riferimenti e dettagli già
pronti, creando i controlli delle sezioni solo quando vengono aperte. Il JSON
originale completo rimane consultabile nei dettagli tecnici.
