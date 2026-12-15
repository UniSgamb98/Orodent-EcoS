# Prestazioni: verifica locale del 14 dicembre 2026

Due esecuzioni del percorso `PerformanceRunTest`, su database sintetici separati:
50.000 e 200.000 vendite, 1.000 clienti, 100 codici prodotto, tre anni, seed 42.
Linux amd64, Temurin 21.0.8, due processori disponibili, heap di 512 MiB per JVM.
Cinque campioni ripetuti per servizio dopo prima chiamata e riscaldamento;
tre cicli di apertura/chiusura UI. Nessun accesso al database dell'ufficio.

## Risultati

Mediane dei servizi, in millisecondi; includono query, lettura risultati e calcoli Java.

| Operazione | 50.000 vendite | 200.000 vendite |
| --- | ---: | ---: |
| Dashboard | 2.198 | 12.260 |
| Elenco clienti | 493 | 2.296 |
| Dettaglio cliente | 50 | 159 |
| Analisi prodotti | 2.427 | 13.497 |
| Sconti | 315 | 1.315 |
| Resi | 79 | 299 |
| Archivio | 280 | 1.015 |

Entrambe le esecuzioni completano i controlli funzionali della prova. Questo
**non significa che tutte le aperture siano veloci**: dashboard e analisi prodotti
crescono oltre il rapporto 4:1 dei dati e sono le priorità misurate.

La prima apertura UI della dashboard richiede rispettivamente 7,5 e 20,3 secondi;
l'analisi prodotti 4,2 e 13,5 secondi. Il ritorno alla Home ha mediana 86 e 68 ms.
Durante l'importazione di 5.000 righe CSV è osservata la sovrapposizione con la
navigazione in TON (701 e 512 ms). Dopo la chiusura risultano zero worker EcoS
attivi in entrambi i casi. La breve serie di heap non prova assenza di perdite
nel lungo periodo: dopo i tre cicli passa da circa 64–66 a 80 MiB.

## Punti individuati

`ProductAnalysisRepositoryImpl` raggruppa le vendite per prodotto, data, cliente,
documento e tipo e le ordina prima di costruire il dettaglio in Java.
Nei dati sintetici ogni vendita ha un documento distinto, quindi l'aggregazione
riduce poco le righe. A 50.000 vendite questa query accumula 10,1 secondi nei
cinque campioni, contro 12,1 secondi totali del servizio: è un costo SQL concreto.
La dashboard esegue più aggregazioni e conteggi distinti sullo storico.

La prova iniziale non introduceva indici, cache o modifiche alle aggregazioni.
Indicava queste due letture come priorità per un intervento verificabile.
Il confronto con l'implementazione successiva è riportato sotto; resta utile
una conferma su un archivio reale anonimizzato.

## Riproduzione ed evidenze

Dalla radice del repository, con JDK 21 e un display JavaFX disponibile:

```bash
JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=2" bash mvnw \
  -Pperformance,performance-ui -pl orodent-performance -am \
  -Dtest=PerformanceRunTest -Dsurefire.failIfNoSpecifiedTests=false \
  -Dperformance.sales=50000 -Dperformance.cycles=3 verify
```

Ripetere con `-Dperformance.sales=200000`. Nelle esecuzioni documentate sono stati
usati anche `-o` e le impostazioni Maven locali dell'ambiente Cloud.
Il confronto comprende una sola esecuzione per dimensione: non quantifica
la variabilità fra macchine, driver e più esecuzioni indipendenti.

- [Rapporto completo 50.000 vendite](performance/2026-12-14/50000.md)
- [Rapporto completo 200.000 vendite](performance/2026-12-14/200000.md)
- [Aggregati SQL 50.000](performance/2026-12-14/50000-sql.csv)
- [Aggregati SQL 200.000](performance/2026-12-14/200000-sql.csv)

Directory originali sotto `orodent-performance/target/performance/`:
`run-20261214-144545-15534771397293547604` e
`run-20261214-144819-5420221255397956248`.
La strumentazione SQL misura `execute*`, escludendo fetch e calcoli Java;
non confrontare direttamente un singolo tempo SQL con l'intera apertura UI.

I cataloghi tecnici TON sono vuoti in questo dataset. La prova non misura un
archivio produttivo realistico, la condivisione Derby fra postazioni, Claricom
fisico o la stampa su hardware reale. Il percorso produttivo completo rimane
alla verifica manuale dell'utente, come concordato.

## Confronto dopo le ottimizzazioni statistiche

Stesso generatore, seed, dimensioni, JDK, heap, limite di due processori e tre
cicli UI della prova iniziale. Nuovi processi e nuovi database per ogni carico.
Le mediane seguenti sono dei cinque campioni ripetuti, in millisecondi.

| Operazione | Vendite | Prima | Dopo | Riduzione |
| --- | ---: | ---: | ---: | ---: |
| Dashboard | 50,000 | 2198.132 | 1999.670 | 9.0% |
| Elenco prodotti | 50,000 | 2426.739 | 466.237 | 80.8% |
| Dashboard | 200,000 | 12260.029 | 10295.394 | 16.0% |
| Elenco prodotti | 200,000 | 13497.452 | 2045.710 | 84.8% |

La dashboard migliora, ma a 200.000 vendite richiede ancora circa 10 secondi:
le classifiche e gli altri raggruppamenti rimangono costosi. Il risultato non
va interpretato come una risoluzione di tutte le attese della schermata.

L'analisi prodotti differisce ora fra elenco e dettaglio: il costo dello storico
completo viene sostenuto quando si seleziona un gruppo. È stata aggiunta una
misura esplicita di questo passaggio, che prima non aveva una baseline separata.

| Carico | Dettaglio gruppo: mediana servizio | Apertura UI elenco | Ulteriore attesa UI dettaglio |
| --- | ---: | ---: | ---: |
| 50.000 | 876 ms | 2.047 ms | 1.635 ms |
| 200.000 | 4.479 ms | 4.892 ms | 4.672 ms |

Le colonne UI sono una sola osservazione per carico e comprendono rendering e
strumentazione. L'attesa UI del dettaglio parte quando l'elenco è pronto: può
sovrapporsi a lavoro già avviato e non equivale al tempo totale del servizio.
Il guadagno dell'elenco non è quindi il guadagno dell'intera scheda con dettaglio.
L'operazione headless `products.detail` è stata aggiunta dopo `products.overview`;
le misure confrontate di dashboard ed elenco restano precedenti a questa nuova
operazione. I tempi delle operazioni successive possono risentire dei diversi
stati delle cache. Una sola esecuzione per carico non quantifica la variabilità
fra più prove indipendenti o macchine diverse.

Entrambi i nuovi percorsi UI completano l'importazione durante la navigazione,
mostrano il dettaglio richiesto e terminano con zero worker EcoS. I limiti dei
cataloghi tecnici vuoti, del database locale sintetico e delle prove di memoria
rimangono quelli della verifica iniziale.

La parità numerica è verificata separatamente con Derby e fixture che includono
righe duplicate, documenti condivisi fra più formati e clienti, resi e note di
credito, valori nulli nei riepiloghi, anni bisestili, date future e codici venduti
solo negli anni precedenti. Riepiloghi e dettagli differiti sono confrontati con
le query e il calcolo sullo storico completo.

- [Rapporto dopo, 50.000 vendite](performance/2026-12-14/50000-after.md)
- [Rapporto dopo, 200.000 vendite](performance/2026-12-14/200000-after.md)
- [SQL dopo, 50.000 vendite](performance/2026-12-14/50000-after-sql.csv)
- [SQL dopo, 200.000 vendite](performance/2026-12-14/200000-after-sql.csv)

Directory nuove sotto `orodent-performance/target/performance/`:
`run-20261214-160025-12187112998413892966` e
`run-20261214-155437-402203599872656486`.
