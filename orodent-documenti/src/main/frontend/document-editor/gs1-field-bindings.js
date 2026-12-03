import { formatDate } from './date-format.js';

export const gs1FieldIds = Object.freeze({
  gtin: '01', lot: '10', productionDate: '11', expiryDate: '17',
});
export function validateGs1Field(attrs) {
  if (attrs.gs1 !== undefined && typeof attrs.gs1 !== 'boolean')
    throw Error('La spunta GS1 deve essere un valore booleano.');
  if (!attrs.gs1) return;
  if (!Object.hasOwn(gs1FieldIds, attrs.key))
    throw Error('Il collegamento GS1 è disponibile solo per GTIN, lotto, produzione e scadenza.');
  if (
    ['productionDate', 'expiryDate'].includes(attrs.key) &&
    !/^\d{6}$/.test(formatDate('22/09/2026', attrs.dateFormat))
  )
    throw Error('Per usare questa data nel GS1 scegli un formato di sei cifre, ad esempio yymmdd o yymm00.');
}
export function gs1Fields(doc) {
  const fields = {};
  function visit(node) {
    const type = typeof node.type === 'string' ? node.type : node.type.name;
    if (!['labelField', 'labelValue'].includes(type)) return;
    validateGs1Field(node.attrs);
    if (!node.attrs.gs1) return;
    if (fields[node.attrs.key])
      throw Error(
        'Più campi contrassegnati per lo stesso dato GS1: AI ' +
        gs1FieldIds[node.attrs.key] + '. Seleziona un solo campo.',
      );
    fields[node.attrs.key] = node.attrs;
  }
  if (doc?.descendants) doc.descendants(visit);
  else {
    function walk(node) {
      if (!node) return;
      visit(node);
      (node.content ?? []).forEach(walk);
    }
    walk(doc);
  }
  return fields;
}
// toJSON() can share attribute objects with the immutable ProseMirror document.
// Duplicates keep their appearance without changing the source or claiming its GS1 role.
export function clearGs1Fields(node) {
  const copy = { ...node };
  if (['labelField', 'labelValue'].includes(node.type) && node.attrs?.gs1)
    copy.attrs = { ...node.attrs, gs1: false };
  if (node.content) copy.content = node.content.map(clearGs1Fields);
  return copy;
}
