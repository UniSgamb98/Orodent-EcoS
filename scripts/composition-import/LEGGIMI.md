# Importazione delle composizioni da ricette JSON

Richiede una versione EcoS che contenga `CompositionImportTool` e lo schema V41
(conservazione di ppm/tinte e scelta della regola del grigio per strato).
Aggiornare prima l'HOST e avviare EcoS. Lo script non crea database e non esegue
migrazioni; il collegamento è quello client al server già aperto da EcoS.

La cartella contiene già `Era-recipes.json`: le dieci ricette Era confermate,
con cinque strati ciascuna. `Riepilogo-Era.csv` permette di consultare i valori
originali in Excel; `Verifica-preparazione.txt` riassume i controlli locali.
I dati delle ricette sono inclusi nel progetto su richiesta dell'utente.

## Prova dalla versione di sviluppo in IntelliJ

Dopo il pull, i file sono già estratti nella cartella `scripts/composition-import`.
Avviare EcoS con la configurazione **Orodent-EcoS - Sviluppo** e mantenerlo aperto.
Il profilo di sviluppo usa la porta **1529**, distinta dalla porta 1528 della
distribuzione. Il database deve contenere i prodotti Era e le polveri utilizzate.

Se le librerie non sono già state compilate, dalla radice del progetto eseguire:

```powershell
.\mvnw.cmd -DskipTests package
```

Nello stesso terminale, sempre dalla radice `Ton-V3`, eseguire l'anteprima:

```powershell
java -cp "orodent-launcher\target\distribution\app\lib\*" com.orodent.ecos.ton.features.compositions.service.CompositionImportTool --port 1529 --file "scripts\composition-import\Era-recipes.json"
```

L'anteprima non scrive sul DB e deve riconoscere dieci ricette e cinquanta strati.
Se i riferimenti sono corretti, creare le bozze con:

```powershell
java -cp "orodent-launcher\target\distribution\app\lib\*" com.orodent.ecos.ton.features.compositions.service.CompositionImportTool --port 1529 --file "scripts\composition-import\Era-recipes.json" --apply
```

In EcoS aprire **Dati tecnici → Composizioni → Aggiorna**.

## Uso con il pacchetto Windows installato

Sul PC HOST aprire PowerShell nella cartella dello strumento:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\Importa-ricette.ps1 -EcosPath 'C:\Orodent-EcoS'
```

Il primo comando mostra soltanto l'anteprima: identità DB, corrispondenze con i
prodotti esistenti, revisioni delle polveri, tutti gli strati, ppm, tinte,
percentuali finali e regola del grigio. La porta predefinita è 1528;
`-DatabasePort` permette di usare quella del config della postazione.
Per collegarsi da un'altra postazione indicare `-DatabaseHost` con l'HOST EcoS.

Per eseguire l'importazione aggiungere `-Apply` allo stesso comando. Vengono
create esclusivamente **bozze** attraverso i servizi applicativi. Se esiste già
una composizione approvata, la bozza sarà una nuova versione. Una bozza diversa
già esistente blocca l'intero lotto senza essere sovrascritta. Le ricette già
presenti e identiche non vengono duplicate. Il salvataggio di tutto il lotto è
una sola transazione: un errore annulla tutte le nuove bozze di quel tentativo.
Non vengono approvate versioni né cambiati i lotti già prodotti.

Dopo il salvataggio: **Dati tecnici → Composizioni → Aggiorna**. Le composizioni
sono associate ai rispettivi prodotti; le versioni di uno stesso prodotto
restano nella stessa scheda, senza righe duplicate nell'elenco.

Il formato JSON 1 contiene `recipes`, ognuna con `line`, `product`,
`powderPrefixToRemove`, `grayTreatment` e `layers`. Per ogni strato: `number`,
`ppm` e tre elenchi `white`, `gray`, `tints`, con `code` e `percent`.
`grayTreatment` vale `subtract_gray_from_ppm` oppure `add_gray_separately`.
I valori numerici sono stringhe decimali. I nomi linea/prodotto devono
corrispondere ai cataloghi EcoS. Sono ammesse soltanto polveri attive con una
versione approvata; il prefisso dichiarato viene rimosso soltanto se la
corrispondenza è univoca. Codici mancanti o ambigui bloccano l'operazione.

Le percentuali finali vengono calcolate a quattro decimali, distribuendo gli
ultimi residui per conservare il totale al 100%; ppm e tinte originali sono
salvati separatamente. Le polveri con quantità zero restano nel JSON sorgente,
mentre nel DB vengono inseriti solo gli ingredienti positivi.
