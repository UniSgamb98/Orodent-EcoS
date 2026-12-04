import { medicalSymbolProperties, bindMedicalSymbolProperties } from './medical-symbols.js';
import { gs1Fields } from './gs1-field-bindings.js';
import { validateMatrix } from './label-elements.js';
import { escape } from './laboratory-blocks.js';
import { blockProperties, bindBlockProperties } from './block-properties.js';
import {
  automaticFieldProperties,
  bindAutomaticFieldProperties,
} from './automatic-field-properties.js';
const $ = (id) => document.getElementById(id);
export function createSpecificProperties() {
  let blockTab = 'content';
  const handlers = {
    field: { render: automaticFieldProperties, bind: bindAutomaticFieldProperties },
    image: {
      render: (context) =>
        medicalSymbolProperties(context) + '<label>Descrizione immagine<input id="image-alt" value="' +
        escape(context.node.attrs.alt ?? '') +
        '"></label><button id="replace-image">Sostituisci immagine dal PC</button>',
      bind: (context) => {
        const {editor, change, requestImageReplacement} = context;
        bindMedicalSymbolProperties(context);
        change('image-alt', (input) =>
          editor.commands.updateAttributes('image', { alt: input.value }),
        );
        $('replace-image').disabled = !editor.isEditable;
        $('replace-image').onclick = requestImageReplacement;
      },
    },
    matrix: {
      render: ({ node }) =>
        '<h3>Dati GS1</h3><label class="check"><input id="gs1-use-fields" type="checkbox" ' + (node.attrs.useFields ? 'checked' : '') + '>Usa i campi contrassegnati</label>' +
        (node.attrs.useFields ? '<p>Valori e formati dai campi con la spunta “Usa nel GS1 DataMatrix”. GTIN obbligatorio; gli altri dati non contrassegnati vengono omessi.</p>' : '') +
        [
          ['gtin', 'GTIN · AI 01'],
          ['lot', 'Lotto · AI 10'],
          ['productionDate', 'Produzione · AI 11'],
          ['expiryDate', 'Scadenza · AI 17'],
        ]
          .map(
            ([key, label]) =>
              `<label>${label}<input id="gs1-${key}" value="${escape(node.attrs[key])}"></label>`,
          )
          .join('') +
        '<p>Usa {{gtin}}, {{lot}}, {{productionDateGs1}}, {{expiryDateGs1}}. Le date sono facoltative. FNC1 e separatori sono automatici.</p>',
      bind: ({ editor, node, change }) => {
        change('gs1-use-fields', input => editor.commands.updateAttributes('gs1Matrix', {useFields: input.checked}));
        for (const key of ['gtin', 'lot', 'productionDate', 'expiryDate'])
          change('gs1-' + key, (input) => {
            const attrs = { ...node.attrs, [key]: input.value };
            validateMatrix(attrs);
            editor.commands.updateAttributes('gs1Matrix', attrs);
          });
        if (node.attrs.useFields) {
          const fields = gs1Fields(editor.state.doc);
          for (const key of ['gtin', 'lot', 'productionDate', 'expiryDate']) {
            $('gs1-' + key).disabled = true;
            $('gs1-' + key).value = fields[key] ? 'Dal campo contrassegnato' : 'Non contrassegnato';
          }
        }
      },
    },
    block: {
      render: ({ node }) => blockProperties(node.attrs, blockTab),
      bind: ({ root, editor, node, refresh, notify }) =>
        bindBlockProperties(
          root,
          editor,
          node.attrs,
          (tab) => {
            blockTab = tab;
          },
          refresh,
          notify,
        ),
    },
    table: {
      render: () =>
        '<p>Fai clic in una cella per modificare la tabella.</p><div class="object-actions">' +
        [
          ['addRowAfter', '＋ Riga'],
          ['addColumnAfter', '＋ Colonna'],
          ['deleteRow', '− Riga'],
          ['deleteColumn', '− Colonna'],
          ['mergeCells', 'Unisci celle'],
          ['splitCell', 'Dividi cella'],
        ]
          .map(([c, label]) => `<button data-table-command="${c}">${label}</button>`)
          .join('') +
        '</div>',
      bind: ({ root, editor, safe, run }) =>
        root.querySelectorAll('[data-table-command]').forEach((b) => {
          b.disabled = !editor.isEditable || !editor.isActive('table');
          b.onmousedown = (e) => e.preventDefault();
          b.onclick = () => safe(() => run(b.dataset.tableCommand));
        }),
    },
  };
  return (context) => {
    const handler = handlers[['labelField', 'labelValue'].includes(context.node.type.name) ? 'field' : context.o.node.attrs.kind];
    context.root.innerHTML = handler?.render(context) ?? '';
    handler?.bind(context);
  };
}
