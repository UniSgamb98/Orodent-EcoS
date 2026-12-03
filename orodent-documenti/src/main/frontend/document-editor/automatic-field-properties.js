import { gs1FieldIds, validateGs1Field } from './gs1-field-bindings.js';
import { dateFieldProperties } from './date-field-properties.js';
import { labelFields } from './label-elements.js';
import { escape } from './laboratory-blocks.js';

// Add a field-specific editor here, keyed by article, lot, diameter, etc.
// Each editor supplies render(context) and bind(context), after the shared sections.
const fieldEditors = { productionDate: dateFieldProperties, expiryDate: dateFieldProperties };
export function automaticFieldProperties(context) {
  const key = context.node.attrs.key;
  return (
    '<p class="field-name">' +
    escape(labelFields[key]) +
    '</p><p>Valore dal lavoro. Non modificabile come testo.</p>' +
    (fieldEditors[key]?.render(context) ?? '') +
    (Object.hasOwn(gs1FieldIds, key) ? `<label class="check"><input id="field-gs1" type="checkbox" ${context.node.attrs.gs1 ? 'checked' : ''}>Usa nel GS1 DataMatrix</label><p>AI ${gs1FieldIds[key]} · Il codice usa il valore e il formato di questo campo. La spunta sostituisce un eventuale altro campo dello stesso tipo.</p>` : '')
  );
}
export function bindAutomaticFieldProperties(context) {
  fieldEditors[context.node.attrs.key]?.bind(context);
  context.change('field-gs1', input => {
    const { editor, o } = context;
    if (!editor.isEditable) return;
    const selection = editor.state.selection;
    const at = ['labelField', 'labelValue'].includes(selection.node?.type.name)
      ? selection.from : o.pos + 1;
    const current = editor.state.doc.nodeAt(at);
    if (!['labelField', 'labelValue'].includes(current?.type.name))
      throw Error('Seleziona il dato automatico da collegare.');
    validateGs1Field({ ...current.attrs, gs1: input.checked });
    let tr = editor.state.tr;
    editor.state.doc.descendants((node, pos) => {
      if (['labelField', 'labelValue'].includes(node.type.name) &&
          (pos === at || (input.checked && node.attrs.key === current.attrs.key && node.attrs.gs1)))
        tr = tr.setNodeMarkup(pos, undefined, { ...node.attrs, gs1: pos === at && input.checked });
      if (input.checked && node.type.name === 'gs1Matrix')
        tr = tr.setNodeMarkup(pos, undefined, { ...node.attrs, useFields: true });
    });
    editor.view.dispatch(tr);
  });
}
