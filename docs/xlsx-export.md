# Esportazione Excel condivisa

`orodent-core` contiene `com.orodent.ecos.core.xlsx.XlsxWorkbook`, già usato
nelle statistiche clienti: fogli e colonne dichiarativi, celle numeriche,
`BigDecimal`, `LocalDate`, booleani e testi letterali. `null` produce una cella
vuota. Non si aggiungono formule ai testi, anche se cominciano con `=`.
Intestazioni bloccate, filtri e formati numerici sono inclusi. Il salvataggio
scrive prima un file temporaneo e sostituisce la destinazione solo a scrittura
completata. Non servono nuove dipendenze per produrre `.xlsx`.

`orodent-module-api` espone `com.orodent.ecos.module.xlsx.XlsxExportDialog`:
scelta del file `.xlsx`, conferma di sostituzione, stato del salvataggio ed errori.
La finestra rimane aperta durante la scrittura; non interrompe un file in corso.
È usata sia dalle statistiche clienti sia da Consumi e fabbisogni.

Per una nuova schermata:

1. Sul thread JavaFX catturare una fotografia immutabile dei dati già caricati,
   inclusi parametri e selezioni. Non leggere i controlli JavaFX dal worker.
2. Nel modulo della schermata costruire `XlsxWorkbook` da quella fotografia.
   Conservare numeri e date come oggetti, senza convertirli in stringhe formattate.
3. Chiamare `XlsxExportDialog.show(owner, titolo, nomeFile, () -> workbook(data), workers)`.
   La costruzione dei fogli e il salvataggio vengono eseguiti sul worker condiviso.
   In alternativa passare una funzione `Path -> CompletableFuture<Path>` se il
   servizio dispone già di un'esportazione asincrona.

Il componente prende in prestito l'executor, senza chiuderlo. L'esportazione usa
la fotografia acquisita prima della scelta del file; non rilegge il database.
Il mapping specifico resta nel modulo funzionale (`CustomerExports` e
`ConsumptionExcel`), senza introdurre riferimenti tra moduli applicativi.

Il writer controlla nomi dei fogli, colonne, limiti di righe/celle e valori
numerici non finiti. Ogni foglio può contenere fino a 1.048.575 righe di dati
più l'intestazione. Errori di costruzione o di scrittura vengono mostrati
nella finestra comune, preservando un eventuale file precedente.
