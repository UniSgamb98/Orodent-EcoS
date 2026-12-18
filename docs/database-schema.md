# Schemi del database OrodentEcoS

EcoS usa un solo database Derby, organizzato per dominio dei dati.

Versione corrente: **V41**; minimo per la migrazione: **V1**. La fonte di verità è
[`database/version.properties`](../orodent-database/src/main/resources/database/version.properties).
Le migrazioni SQL sono cumulative e rimangono immutabili dopo la pubblicazione.

| Schema | Dati principali | Responsabilità |
| --- | --- | --- |
| `ECOS` | Storico delle migrazioni, identità dell'archivio e audit condiviso | Servizi comuni dell'ecosistema |
| `ANAGRAFICHE` | Clienti, fornitori e alias | Anagrafiche condivise |
| `VENDITE` | Dettaglio delle vendite e rettifiche | Dati commerciali condivisi |
| `COSTI` | Prezzi e lotti delle polveri, trasformazioni, scorte e scenari | Fotografie economiche e simulazioni |
| `TON` | Cataloghi e versioni tecniche, configurazioni prodotto, produzioni, cotture, dischi, misure, documenti e coda Claricom | Dominio produttivo |
| `CRM` | Operatori, clienti e contatti CRM, interazioni, cataloghi, preferiti e viste salvate | Gestione commerciale e calendario |

Le sezioni delle singole migrazioni qui sotto descrivono il passaggio storico
indicato nel titolo. La [proposta iniziale TON](ton-schema-proposta.md) documenta
il disegno V4–V6: nomi e conteggi di quel documento non sono l'inventario corrente.
Per colonne e vincoli attuali consultare gli
[script versionati](../orodent-database/src/main/resources/database/migrations)
e `DatabaseSchema`, che registra e verifica l'intera sequenza.

Statistiche legge clienti e vendite dagli schemi condivisi; TON gestisce il proprio
catalogo tecnico in `TON.PRODOTTI`. Lo schema `STATISTICHE` sarà creato soltanto
quando il modulo avrà dati propri da salvare.
I nomi degli schemi descrivono l'ambito dei dati; gli utenti JDBC e i permessi
restano un tema distinto. Non vengono creati utenti differenti per modulo.

I repository condivisi usano nomi qualificati, per esempio `ANAGRAFICHE.CLIENTI`.
Il CRM imposta esplicitamente lo schema `CRM` sulla connessione della propria transazione.
Connessioni, transazioni e importazioni restano gestite dai servizi condivisi.

## Migrazione dalla versione 1 alla 2

La migrazione viene eseguita soltanto dall'HOST, prima di pubblicare il servizio
discovery. Prima delle scritture, un database legacy esistente viene salvato con
il backup consistente di Derby in `database.home/backups`. Un errore di backup
interrompe l'avvio senza applicare la migrazione; un database nuovo o già corrente
non richiede questa copia. Vedere [backup e ripristino](database-backup.md).
Tutte le operazioni seguenti sono nella stessa transazione:

1. Verifica della struttura e dello storico precedenti. I database senza storico
   vengono registrati come versione 1 usando lo script originale, immutato.
2. Creazione degli schemi e delle tabelle di destinazione con indici e vincoli.
3. Copia di tutte le colonne, compresi identificativi e timestamp. La sequenza
   delle vendite riparte dal prossimo valore precedente, anche se le ultime
   righe generate erano state cancellate.
4. Verifica del numero di righe, copia dello storico e registrazione della versione 2.
5. Rimozione delle tabelle fisiche in `APP`. I vecchi nomi restano come sinonimi
   delle tabelle nuove: non contengono copie dei dati e impediscono ai vecchi
   bootstrap di ricreare tabelle vuote parallele.

Lo storico ufficiale è `ECOS.ECOS_SCHEMA_HISTORY`, con una riga per migrazione.
Lo script `database/schema.sql` rimane la versione 1; la nuova struttura è in
`database/migrations/V2__domain_schemas.sql`. Dopo la pubblicazione questi script
non vanno modificati: un ulteriore cambiamento richiede una nuova migrazione.

Un errore di copia, un vincolo, una dipendenza dalle vecchie tabelle o uno storico
incompatibile annullano la transazione. Le tabelle e i dati precedenti restano
disponibili. Tabelle di destinazione già presenti senza uno storico valido non
vengono unite o sovrascritte automaticamente. Una seconda inizializzazione non
ricopia i dati né aggiunge altre righe allo storico.

Il CLIENT verifica soltanto lo schema corrente e lo storico; non migra il database remoto.
Se scopre un HOST precedente, interrompe l'avvio con un messaggio che chiede di
aggiornare l'HOST, senza creare un altro database locale.

## Migrazione dalla versione 2 alla 3

`V3__ton_products.sql` aggiunge lo schema `TON` e il catalogo `TON.PRODOTTI`.
I clienti e le vendite rimangono nelle stesse tabelle: non vengono ricopiati.
Il runner verifica lo storico V1/V2 e la struttura, esegue un backup consistente
prima delle scritture e applica soltanto la migrazione pendente. Storico e DDL
vengono confermati nella stessa transazione. L'UUID del database rimane invariato.

Un archivio V1 passa attraverso V2 e V3 nella stessa transazione, preceduta da
un solo backup. Un archivio nuovo non richiede backup. Un normale riavvio sullo
schema 3 non aggiunge righe allo storico e non crea altre copie. Script V1 e V2
rimangono immutati; tabelle TON preesistenti senza migrazione registrata non
vengono adottate o cancellate automaticamente.

La verifica CLIENT è in sola lettura e richiede lo schema corrente. Il recupero della
connessione può soltanto aprire un archivio già compatibile: non esegue migrazioni durante
un subentro. Per l'aggiornamento, chiudere le istanze e riavviare prima l'HOST
aggiornato, poi i CLIENT. Vedere [il primo catalogo TON](ton.md).

## Migrazione dalla versione 3 alla 4

`V4__ton_domain.sql` crea 24 tabelle TON oltre al catalogo V3. Comprende schede
tecniche versionate, composizioni per strato, modelli e configurazioni articolo,
produzioni, forni/cicli/carichi/lotti e documenti. Non inserisce dati dimostrativi
e non importa il database TON-V2. La struttura precede l'implementazione dei nuovi
flussi utente: [campi, collegamenti e limiti applicativi](ton-schema-proposta.md).

Il runner salva un backup V3 prima del DDL, conserva prodotti e relative sequenze,
clienti/vendite, storico V1/V2/V3 e UUID, poi applica V4 in una sola transazione.
Un errore anche nell'ultima tabella annulla tutte le creazioni V4. Le tabelle
preesistenti senza lo storico corrispondente non vengono adottate o cancellate.
V1 e V2 possono raggiungere direttamente V4 passando per le migrazioni mancanti,
con un solo backup preventivo. V1/V2/V3 restano immutabili.

HOST e CLIENT controllano in lettura la struttura V4, inclusi colonne, tipi,
nullabilità, default richiesti e presenza dei vincoli nominati. Un V3 senza V4
viene rifiutato dal CLIENT con l'indicazione di aggiornare l'HOST. La verifica
non ricrea colonne o vincoli rimossi manualmente. Il failover non applica DDL.

La migrazione non cambia EXE, Java, protocollo o configurazione: arriva con la
normale release firmata. Chiudere le istanze e riavviare prima l'HOST aggiornato,
poi i CLIENT. Un riavvio su V4 non aggiunge backup o righe allo storico.

## Migrazione dalla versione 4 alla 5

`V5__ton_powder_colors.sql` aggiunge `TON.POLVERI.colore`, con i valori ammessi
`BIANCA`, `GIALLA`, `ROSA` e `GRIGIA`. I record esistenti rimangono con colore
NULL: il vecchio numero di visualizzazione non permette di dedurlo con certezza.
L'interfaccia li mostra come **Da specificare** e richiede la scelta al prossimo
salvataggio dell'anagrafica. L'ordine del catalogo è bianche, gialle, rosa,
grigie, poi codice; i record senza colore compaiono in fondo.

La vecchia colonna `ordine_visualizzazione` rimane come dato legacy, senza essere
usata dall'applicazione. Identificativi, versioni tecniche, ossidi e riferimenti
delle ricette restano invariati. Il runner applica il DDL e registra V5 nella
stessa transazione, dopo il backup dell'HOST. Il CLIENT non migra un HOST V4;
il controllo dello schema V5 verifica anche colonna e vincolo del colore.
V1–V4 rimangono immutabili. La normale release firmata dei componenti distribuisce
questo aggiornamento; riavviare prima l'HOST aggiornato, poi i CLIENT.

## Migrazione dalla versione 5 alla 6

V6 aggiunge la linea canonica e il colore commerciale al prodotto, i campi delle
anagrafiche e le tabelle TON.LINEE_REVISIONI, TON.PRODOTTI_REVISIONI e
TON.ARTICOLI_REVISIONI. Ogni catalogo mantiene snapshot tipizzati completi;
le configurazioni possono riferirsi alle revisioni anagrafiche esatte usate
nell'approvazione. Il numero di tabelle TON passa a 28.

Gli ID e i dati precedenti restano conservati. Un'unica associazione legacy
linea/prodotto viene riportata nel riferimento canonico; con zero o più linee
il prodotto resta da completare. I colori commerciali non sono dedotti dal nome.
LINEE_PRODOTTI rimane conservata come dato legacy: le nuove operazioni usano
PRODOTTI.linea_id, con unicità della combinazione linea/colore.

Lo storico iniziale registra soltanto lo stato disponibile alla migrazione,
con il numero di revisione precedente e origine MIGRAZIONE. Le configurazioni
precedenti conservano i loro contenuti ma non ricevono retroattivamente snapshot
anagrafici non ricostruibili. Per nuovi impieghi si copiano e si approvano dopo
aver completato le anagrafiche. Vedere [uso dei cataloghi](ton-cataloghi.md).

V1–V5 non vengono modificate. Il backup precede il DDL; aggiunte, copia iniziale
e registrazione V6 sono atomiche. La verifica CLIENT controlla anche i nuovi
campi, le tre tabelle di storico e i relativi vincoli, senza applicare migrazioni.

## Distribuzione e migrazioni automatiche

La migrazione **V35** aggiunge il riferimento facoltativo
`TON.CONFIGURAZIONI_PRODOTTO.marcatura_versione_id` a una revisione immutabile di
`TON.MARCATURA_VERSIONI`, con chiave esterna e indice per la ricerca degli utilizzi.
Le specifiche già presenti mantengono un valore NULL; non vengono riassegnate
automaticamente a una marcatura. Il normale backup dell'HOST precede la migrazione.

Il contatore delle migrazioni è indipendente dalla compatibilità del launcher.
`database/version.properties`, nel JAR `orodent-database`, dichiara le versioni
interna corrente e minima supportata. L'applicazione legge da lì la versione
corrente; il publisher legge lo stesso file dai componenti che firma.

Il catalogo mantiene `database.schema=1`: il nome è storico e rappresenta il
contratto accettato dai launcher installati, non il contatore delle migrazioni.
Due campi aggiuntivi firmati dichiarano `database.migration.minimum=1` e
`database.migration.target=41` nella versione corrente; i valori sono letti dal
file `database/version.properties` incluso nei componenti. Il vecchio launcher ignora i campi aggiuntivi e
continua a verificare firma, checksum, runtime e protocollo prima di attivare
l'intero insieme dei nuovi JAR. Il nuovo launcher verifica anche la validità
dell'intervallo dichiarato, senza vincolarlo a un singolo contatore DB.

La verifica del database effettivo avviene nell'applicazione: l'HOST applica le
migrazioni supportate e il CLIENT verifica la compatibilità dell'HOST. I valori del
catalogo non autorizzano la modifica di un database incompatibile e non sostituiscono
lo storico. I cataloghi precedenti, senza i campi aggiuntivi, restano leggibili.

Per questo passaggio non occorre sostituire EXE, launcher o Java: pubblicare una
normale release firmata dei componenti. Ogni postazione la riceve al successivo
avvio del launcher, se gli aggiornamenti sono abilitati e la chiave è quella fidata.

Per il passaggio in produzione:

1. Chiudere le istanze prima della migrazione e conservare una copia della directory
   `OrodentEcoS` con il database fermo.
2. Pubblicare la release firmata mantenendo runtime, protocollo e contratto attuali.
3. Riavviare per prima la postazione che ospita il DB. Il launcher scarica i nuovi
   JAR e l'HOST migra automaticamente il database nello stesso percorso.
4. Riavviare le postazioni CLIENT: anche queste scaricano i nuovi JAR. Conservare
   separati i profili sviluppo e produzione, come in [database-discovery.md](database-discovery.md).

Un CLIENT riavviato prima dell'HOST aggiornato segnala che l'HOST va aggiornato;
non viene creato un database alternativo. Gli aggiornamenti avvengono all'avvio:
non vengono chiusi o sostituiti automaticamente processi già in esecuzione.
Una distribuzione completa rimane necessaria per modificare parti che l'updater
non sostituisce, come Java o il launcher, o per cambiare il contratto richiesto.

I sinonimi legacy sono una protezione durante il passaggio, non il supporto
all'uso contemporaneo di versioni diverse. Dopo la migrazione non riavviare vecchie
distribuzioni sullo stesso database. Tornare allo schema 1 richiede il ripristino
della copia precedente con tutte le istanze ferme; il launcher non esegue downgrade
del database. Il fallback a una release disponibile offline non annulla una migrazione:
un'app incompatibile deve rifiutare il DB. Nessuna migrazione importa i dati della
vecchia app Statistiche.

## Migrazione dalla versione 6 alla 7

`V7__costs_powder_prices.sql` aggiunge soltanto lo schema `COSTI` e due tabelle.
Le polveri continuano a essere identificate da `TON.POLVERI`, senza copie delle
anagrafiche o delle revisioni tecniche. I prezzi non introducono movimenti di
magazzino e nessun dato TON, cliente o vendita viene riscritto.

Il percorso HOST applica il backup consistente prima della migrazione, quindi
registra DDL e checksum nella stessa transazione. I CLIENT verificano V7 in sola
lettura. La normale release dei componenti può includere il nuovo modulo e la
migrazione; non serve una nuova installazione del launcher.

Ogni salvataggio di **Polveri e prezzi** aggiunge una revisione economica e le sue
righe di lotto. L'unicità di polvere/versione protegge dalle scritture concorrenti;
le revisioni precedenti restano conservate per i futuri scenari. La data di
riferimento è quella dichiarata per la singola polvere, distinta dalla data tecnica
di salvataggio. [Uso e promemoria CSV](costi-e-consumi.md).

## Migrazione dalla versione 7 alla 8

`V8__costs_product_parameters.sql` aggiunge soltanto due tabelle in `COSTI`:

| Tabella | Contenuto |
| --- | --- |
| `PRODOTTI_PARAMETRI` | Prodotto TON, numero revisione univoco per prodotto, trasformazione comune EUR/articolo facoltativa, timestamp |
| `ARTICOLI_TRASFORMAZIONE` | Eccezioni di trasformazione per articolo della singola revisione economica |

Ogni salvataggio aggiunge una revisione e le sue eccezioni nella stessa transazione.
Una coppia prodotto/revisione univoca impedisce sovrascritture concorrenti. Le
revisioni precedenti rimangono conservate. I prezzi delle polveri e i dati tecnici
TON non sono modificati. I risultati del calcolo sono derivati dalla fotografia
caricata e dai parametri; non sono movimenti di magazzino né produzioni emesse.

L'HOST esegue il backup prima del passaggio; i CLIENT verificano tabelle, tipi e
precisioni in sola lettura. Il passaggio è incluso nella normale release firmata
dei componenti, senza sostituire il launcher o il runtime.
[Calcolo e uso di Costi prodotti](costi-e-consumi.md#costi-prodotti).

## Migrazione dalla versione 8 alla 9

La V9 aggiunge soltanto `COSTI.SCORTA_MINIMA`: polvere TON, revisione, unità
KG/GIORNI, valore decimale non negativo e timestamp. La coppia polvere/revisione
è univoca. Il salvataggio blocca l'anagrafica senza cambiarne i valori e aggiunge
una nuova politica nella stessa transazione, proteggendo le scritture concorrenti.
Non si introducono movimenti di magazzino o dati di consumo inventati.
Backup e migrazione sono eseguiti dall'HOST; i CLIENT verificano il contratto in
sola lettura. [Uso e ipotesi di calcolo](consumi-e-fabbisogni.md).


## Migrazione dalla versione 13 alla 14

`V14__crm_operators.sql` registra il catalogo revisionato `OPERATORI` e ritira
l'utente provvisorio con UUID `00000000-0000-0000-0000-000000000001`, nome
`Operatore ufficio` e username `utente`. Viene eliminato solo se non ha clienti,
note, interazioni, preferiti o ricerche salvate; altrimenti viene disattivato.
Gli account rinominati non vengono toccati. V13 resta immutata.

L'HOST esegue il normale backup prima della migrazione. Un database nuovo termina
senza account predefiniti: il login consente la creazione del primo operatore.
Rinomine e attivazioni usano gli UUID esistenti e la revisione del catalogo per
rilevare le modifiche concorrenti. Aggiornare prima l'HOST e poi i CLIENT.

## Migrazione dalla versione 14 alla 15

`V15__ton_production_plans.sql` aggiunge tre tabelle TON per preparare il lavoro:
`PIANI_PRODUZIONE`, `PIANO_PRODUZIONE_RIGHE` e `PIANI_DOCUMENTI`. Conservano prodotto,
formati richiesti e specifiche approvate, stato bozza/preparata, versione per i
conflitti fra postazioni, fotografia dei calcoli e modello editoriale selezionato.
Il foglio operativo emesso è conservato come HTML autosufficiente e immutabile.

Le quantità sono **richieste**, distinte da `PRODUZIONE_RIGHE.quantita_prodotta`.
La migrazione non interpreta vecchie produzioni come piani, non modifica scorte,
lotti o cotture e non aggiunge dati dimostrativi. Un piano preparato si riapre dalla
fotografia conservata, anche se in seguito vengono ritirate le specifiche.
La procedura HOST/CLIENT e il backup prima delle migrazioni restano quelli
condivisi. Vedere la [guida alla produzione](ton-produzione.md).


## Migrazione dalla versione 15 alla 16

`V16__ton_composition_chroma.sql` aggiunge `TON.COMPOSIZIONE_CROMA` e
`TON.COMPOSIZIONE_CROMA_POLVERI`. Conservano per ogni strato il croma obiettivo,
le revisioni precise delle polveri, il gruppo di colore e le quote inserite:
rapporto fra rosa/gialle oppure percentuale effettiva per bianche/grigie.
Il croma usa `DECIMAL(7,3)` entro 0–2000; le quote usano quattro decimali.

Le ricette esistenti restano manuali. Gli ingredienti fisici continuano a usare
le percentuali positive già previste: un candidato configurato allo 0% rimane
nei soli parametri e non partecipa a pesate, costi o consumi. Parametri e
percentuali sono salvati nella stessa transazione e copiati nella nuova versione.
Non vengono modificate produzioni, scorte o approvazioni esistenti. Backup HOST,
verifica CLIENT e aggiornamento seguono la procedura condivisa.
Vedere [calcolo del croma](ton-composizioni-croma.md).


## Migrazione dalla versione 16 alla 17

`V17__ton_derived_composition_chroma.sql` rimuove soltanto
`TON.COMPOSIZIONE_CROMA_POLVERI` e `TON.COMPOSIZIONE_CROMA`.
Ppm e tinta sono ricostruiti a video dalle percentuali fisiche e non richiedono
persistenza separata. `COMPOSIZIONE_INGREDIENTI`, strati, revisioni approvate,
produzioni e scorte restano conservati esattamente. Le migrazioni precedenti
rimangono immutabili. Backup e applicazione avvengono sull’HOST prima della
verifica in sola lettura dei CLIENT.


## Migrazione dalla versione 17 alla 18

`V18__ton_equipment_catalogues.sql` aggiunge `TON.PRESSE` e `TON.STAMPI`.
Ogni riga ha codice univoco, nome, misura positiva `DECIMAL(10,3)` in mm,
note, stato attivo, revisione per i conflitti e timestamp. Per le presse la misura
è l’alesaggio del pistone idraulico; per gli stampi è il diametro di pressatura.

La tabella `TON.FORNI` viene riutilizzata senza modificarne dati o struttura:
gli ID e i riferimenti dei cicli di cottura restano identici. I due nuovi cataloghi
sono inizialmente vuoti; non si generano presse o stampi dai modelli disco e non
si modificano le specifiche di produzione. Il controllo CLIENT verifica presenza,
tipi e precisione delle misure. Backup e migrazione seguono la procedura HOST.
Vedere [Attrezzature e Fornitori](ton-macchinari.md).

## Migrazione dalla versione 18 alla 19

`V19__ton_model_moulds.sql` aggiunge `TON.MODELLO_STAMPO_RIF` e
`TON.MODELLO_STAMPI_AMMESSI`. Per ciascuna versione del modello conservano i
riferimenti agli stampi e una fotografia di revisione, codice, nome e diametro.
Il riferimento è unico e implicitamente ammesso; gli altri stampi sono scelti
manualmente. La selezione viene salvata nella stessa transazione del modello.

`MODELLI_DISCO.diametro_pressatura_mm` passa da `DECIMAL(6,2)` a `DECIMAL(10,3)`
per conservare esattamente i tre decimali delle misure degli stampi. Derby richiede
una colonna temporanea: si copiano i valori, si sostituisce la colonna e si
ripristina il vincolo sulle misure, nella stessa transazione. Nome della colonna,
valori esistenti, ID, stato e revisione dei modelli restano conservati.

Le due nuove tabelle sono inizialmente vuote: non viene dedotto lo stampo dal
diametro dei vecchi modelli. Le produzioni e specifiche storiche continuano a
leggere il loro modello preciso. L’HOST esegue il backup prima della migrazione;
i CLIENT verificano il nuovo schema in sola lettura. Vedere
[stampi dei modelli disco](ton-modelli-disco.md#stampi-e-scostamenti-teorici).


## Migrazione dalla versione 19 alla 20

`V20__ton_model_diameters.sql` aggiunge `TON.MODELLO_DIAMETRI` e
`TON.MODELLO_DIAM_STAMPI`. La prima contiene, per versione del modello e diametro
nominale articolo (`DECIMAL(6,2)`), g/mm (`DECIMAL(12,5)`) e fotografia dello stampo
di riferimento. La seconda contiene gli stampi aggiuntivi ammessi manualmente
per quel gruppo, con FK composta sul modello e sul diametro articolo.
Le fotografie conservano ID, revisione, codice, nome e misura fisica degli stampi.
Il salvataggio di parametri e figli è nella stessa transazione.

La migrazione lascia intatti tutti i modelli e le associazioni V19: il diametro
fisico dello stampo non permette di dedurre il nominale dell’articolo. Le nuove
tabelle partono vuote; nessun modello precedente viene riscritto. Produzioni,
specifiche e scenari storici restano leggibili con i coefficienti originali.
Le nuove versioni richiedono gruppi espliciti, senza diametri duplicati.
I calcoli V20 scelgono il gruppo esatto e segnalano i diametri mancanti.
Backup HOST e verifica CLIENT seguono la procedura condivisa. Vedere
[gruppi dei modelli disco](ton-modelli-disco.md#gruppi-per-diametro-articolo).

## Specifiche di produzione del prodotto — V21

`V21__ton_product_specifications.sql` aggiunge `TON.CONFIGURAZIONI_PRODOTTO`,
`TON.CONFIGURAZIONI_MIGRATE` e `TON.PIANO_PRODOTTO_RIGHE`. Il prodotto conserva
la predefinita e l'eventuale stato di verifica; entrambi fanno parte delle sue
revisioni anagrafiche. Le FK composte impediscono di scegliere specifiche o
articoli di un altro prodotto. Le nuove righe dei piani conservano anche la
revisione dell'articolo con diametro e altezza.

`ProductSpecificationMigration` riunisce solo configurazioni equivalenti,
conservando la mappa di ogni riferimento originale. Una divergenza o una
predefinita senza snapshot completi lascia la scelta all'utente. La migrazione
registra nuove revisioni dei prodotti senza alterare le precedenti. Le tabelle
legacy delle configurazioni articolo, delle produzioni fisiche e delle righe
dei piani anteriori restano valide per consultare lo storico. JSON e documenti
dei piani preparati rimangono intatti. Tutta la V21 è atomica e usa il backup
preventivo dell'HOST; il CLIENT richiede l'aggiornamento dell'HOST.

## Migrazione dalla versione 21 alla 22

`V22__supplier_catalogue.sql` aggiunge l’anagrafica condivisa dei fornitori e i
collegamenti da polveri e ordini. Il recupero dei nomi esistenti avviene nella
stessa transazione della migrazione. Vedere [Fornitori](ton-fornitori.md).

## Migrazione dalla versione 22 alla 23

`V23__ton_availability.sql` conserva le fotografie CSV di disponibilità e ordini
da evadere degli articoli in `TON.DISPONIBILITA_IMPORT` e
`TON.DISPONIBILITA_VALORI`. `TON.DISPONIBILITA_FONTI` punta separatamente alla
fotografia corrente delle due fonti, con controllo di concorrenza. Non contiene
quantità iniziali o movimentazioni automatiche. I dati di vendita restano nello
schema condiviso `VENDITE`. Vedere [Disponibilità prodotti](ton-disponibilita.md).

## Evoluzione corrente V10–V41

| Migrazioni | Funzione |
| --- | --- |
| V10–V12 | Totali di magazzino, ordini attesi, scenari economici e fornitore delle polveri |
| V13 | Schema CRM con operatori, contatti e attività commerciale |
| V14 | Gestione degli operatori CRM |
| V15–V17 | Piani produttivi conservati e croma delle ricette per strato |
| V18–V20 | Presse, stampi e configurazioni dei modelli per diametro |
| V21–V23 | Specifiche del prodotto, fornitori condivisi e disponibilità articolo |
| V24–V25 | Registro delle attività CRM e disponibilità per magazzino |
| V26–V28 | Regole di cubatura, formule versionate e modelli di marcatura |
| V29–V30 | Dischi prodotti, carichi rintracciabili e conferma atomica dell'output |
| V31–V32 | Programmi di cottura versionati e scelta esatta per carico |
| V33–V35 | Revisioni delle misure, etichette con GTIN e marcatura associata alla specifica |
| V36 | Storico tecnico, revisioni ereditate e versionamento del diametro stampo |
| V37 | Unica versione del prodotto per anagrafica e specifiche di produzione |
| V38 | Stati articolo conservati, ricerca articolo/lotto e marcature per disco |
| V39 | Coda persistente Claricom e conferma dei dischi marcati |
| V40 | Croma e tinte inseriti conservati separatamente dalle percentuali arrotondate |
| V41 | Scelta per strato del contributo delle polveri grigie ai ppm |

L'HOST applica soltanto le migrazioni mancanti dopo il backup; il CLIENT esegue
la verifica di compatibilità. Gli interventi di riorganizzazione del codice e i
controlli architetturali non aggiungono migrazioni o modifiche ai dati.
