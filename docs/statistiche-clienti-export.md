# Esportazione delle statistiche cliente

In **Statistiche → Analisi clienti** sono disponibili due esportazioni.

**Esporta CSV**, sopra l'elenco a sinistra, conserva le righe filtrate e il loro
ordine. La ricerca e la modalità **Tutti / Da ricontattare** vengono rispettate.
Per Tutti sono presenti codice, ragione sociale, fatturato, quantità e PriceList.
Per Da ricontattare sono presenti anche le informazioni mostrate in quella lista,
con la frequenza scelta e il ritardo. Il formato è CSV UTF-8 per Excel italiano,
con separatore punto e virgola e virgola decimale.

**Esporta scheda Excel**, accanto al nome del cliente a destra, crea un file
`.xlsx` con tutte le sezioni, anche se non sono aperte:

| Foglio | Contenuto |
| --- | --- |
| Riepilogo | Identificazione cliente, anno, indicatori, stato del trend, contesto e metodo delle proiezioni |
| Trend recente | Periodi confrontati, valori attuali e precedenti, variazioni, disponibilità e limiti dello storico |
| Ordini mensili | Dati del grafico del trend e media mobile di tre mesi |
| Storico annuale | Fatturato, quantità, documenti, valori medi e proiezione dell'anno selezionato |
| Andamento mensile | Dati registrati per il numero di anni di confronto scelto nella scheda |
| Proiezioni mensili | Valori registrati, residui previsti e totali stimati, separati per metrica |
| Prodotti | Codici, descrizioni, fatturato e quantità dell'anno selezionato |

Il file Excel contiene i dati dei grafici, senza immagini dei grafici. Numeri,
percentuali e date sono valori utilizzabili nei calcoli e nei filtri di Excel.
I codici restano testo. Le celle vuote indicano dati o confronti non disponibili;
zero rimane un valore numerico. Le proiezioni sono esplicitamente indicate come stime.

L'esportazione usa i dati caricati nella scheda. Durante il caricamento di un nuovo
cliente, anno o confronto mensile il relativo pulsante viene disabilitato, per
impedire l'esportazione di dati del contesto precedente. Il salvataggio avviene
in background; il percorso e l'esito sono mostrati nella pagina. Un errore di
scrittura lascia intatto un eventuale file precedente.
