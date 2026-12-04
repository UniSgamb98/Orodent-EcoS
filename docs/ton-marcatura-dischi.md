# Marcatura dischi

Aprire **TON → Documenti → Marcatura dischi**. L'elenco comune TON permette di
cercare codice o nome, mostrare anche gli archiviati e creare un **Nuovo modello**.
Doppio clic o Invio apre il modello. L'editor ha quattro schede:

- **Dati generali**: codice stabile, nome, descrizione e stato attivo.
- **Marcatura**: scritta, campi, decimali e anteprima con dati di esempio.
- **Utilizzi**: prodotti e versioni di specifica collegati alla revisione di
  marcatura selezionata, con stato e indicazione della predefinita. Doppio clic
  o Invio apre il prodotto.
- **Storico**: Versione, Revisione, Origine e Data, con consultazione tramite
  doppio clic o Invio.

## Campi e formati

La scritta combina testo fisso e campi tra parentesi graffe, ad esempio:

```text
{codice_articolo} {descrizione_articolo} Ø{diametro_nominale}x{altezza_nominale}
LOT {lotto} Disco {numero_batch} R {fattoreRitiro}
```

I campi disponibili sono:

- `codice_articolo`, `descrizione_articolo`, `codice_prodotto` e `lotto`.
- `numero_batch`: numero stabile del disco per articolo e lotto, distinto
  dall'ID interno del database.
- `diametro_nominale` e `altezza_nominale`: dimensioni nominali in mm
  specificate nell'articolo, distinte dalle letture degli strumenti.
- `D` (diametro medio misurato in mm), `Dmax` (diametro massimo misurato in mm),
  `Hmedia` (altezza media misurata in mm)
  e `P` (peso misurato in g).

La regola di cubatura è facoltativa: scegliendo una **versione approvata**,
diventano disponibili anche tutti i suoi risultati con i nomi delle formule.
**Inserisci campo** inserisce il campo selezionato alla posizione del cursore.
I nomi distinguono maiuscole e minuscole. Le parentesi graffe sono riservate ai
campi; i nomi sconosciuti o incompleti vengono segnalati.

Ogni campo numerico ha un numero di decimali da **0 a 8**, inizialmente 3.
Il separatore decimale può essere punto o virgola. L'arrotondamento usa la
regola aritmetica HALF_UP e riguarda solo la scritta; non modifica i risultati
dei calcoli. Gli zeri finali sono mantenuti secondo il formato scelto.

L'anteprima calcola i risultati della regola usando D, Dmax, Hmedia e P di esempio.
Puoi modificare anche descrizione, numero batch, dimensioni nominali, codice
articolo, codice prodotto e lotto di esempio. Le formule continuano a usare
le sole letture D, Dmax, Hmedia e P; le dimensioni nominali non le sostituiscono.
Cambiare testo, regola, decimali o valori aggiorna l'anteprima. In presenza di
errori la scritta precedente viene cancellata. I dati di esempio non vengono
salvati e non sono misurazioni reali.

## Versioni e conservazione dei dati

**Salva bozza** aggiorna la stessa bozza senza creare una revisione a ogni
salvataggio. **Salva e approva** controlla testo, campi e formati e attiva la
versione. **Crea nuova versione** copia il contenuto in una nuova bozza `vN+1`;
può esserci una sola bozza corrente per codice. Il nome condiviso della famiglia
resta modificabile anche dopo l'approvazione.

L'approvazione di una regola genera una revisione delle marcature che la usano.
L'approvazione della marcatura aggiorna automaticamente le revisioni dei prodotti
e degli articoli interessati, preservando i riferimenti delle produzioni già
confermate. Il riepilogo delle revisioni generate compare dopo il salvataggio.

La lavorazione conserva letture, ingressi, risultati e testo finale per ogni
disco nella stessa transazione. La ricerca articolo/lotto mostra le regole;
aggiungendo il numero disco si consulta il testo conservato, senza ricalcolarlo.
Le marcature salvate possono essere inviate al file letto da Claricom;
vedi [Misurazioni](misurazioni.md#integrazione-claricom). Vedi
[Versioni e tracciabilità](ton-versioni-e-tracciabilita.md).
