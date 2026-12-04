import { NodeSelection } from '@tiptap/pm/state';
import { librarySymbol, symbolRatio, normalizeSymbolObject } from './symbol-layout.js';
import { pagePixels, clampGeometry, validateObject } from './canvas-model.js';
import { escape } from './laboratory-blocks.js';

export function validateMedicalImage(attrs) {
  const key = attrs.symbolKey === undefined ? '' : attrs.symbolKey,
    number = attrs.ceNumber === undefined ? '' : attrs.ceNumber;
  if (!['', 'md', 'ce'].includes(key) || typeof number !== 'string' || (number && !/^\d{4}$/.test(number)))
    throw Error('Numero CE: inserisci quattro cifre, ad esempio 0051, oppure lascia vuoto.');
  const actual = librarySymbol(attrs.src)?.symbol.key;
  if ((key && key !== actual) || (number && (key !== 'ce' || actual !== 'ce')))
    throw Error('Le proprietà del simbolo non corrispondono all’immagine.');
}
export function ceRatio(number) {
  const mark = symbolRatio({ key: 'ce' });
  return number ? mark + 0.9 : mark;
}
export function medicalImage(attrs, html) {
  validateMedicalImage(attrs);
  if (attrs.symbolKey === 'md')
    return ['img', { ...html, 'data-symbol-key': 'md', style: `${html.style ?? ''};object-fit:fill!important;` }];
  if (!attrs.ceNumber) return null;
  const ratio = ceRatio(attrs.ceNumber), markWidth = (symbolRatio({key:'ce'}) / ratio) * 100;
  return ['div', {
    class: 'ce-numbered-symbol', 'data-ce-number': attrs.ceNumber,
    'data-ce-image-width': attrs.width, 'data-symbol-key': 'ce',
    style: `display:block;position:relative;width:100%;height:var(--object-height,20mm);`,
  }, ['img', {...html, style: `position:absolute;left:0;top:0;width:${markWidth}%!important;height:100%!important;object-fit:contain;object-position:left bottom;margin:0;`}],
  ['span', {class:'ce-number', style:'position:absolute;right:0;bottom:0;margin:0;padding:0;white-space:nowrap;color:#000;font-family:Arial,sans-serif;font-size:calc(var(--object-height,20mm) * .34);font-weight:400;font-style:normal;line-height:1;text-decoration:none;'}, attrs.ceNumber]];
}
export function medicalSymbolProperties({node}) {
  if (librarySymbol(node.attrs.src)?.symbol.key !== 'ce') return '';
  return `<label>Numero organismo notificato · CE<input id="ce-number" inputmode="numeric" maxlength="4" placeholder="Es. 0051" value="${escape(node.attrs.ceNumber ?? '')}"></label><p>Quattro cifre, zeri iniziali compresi. Il numero segue il marchio in basso a destra e si ridimensiona insieme al simbolo.</p>`;
}
export function bindMedicalSymbolProperties({editor, o, model, change}) {
  change('ce-number', input => {
    const number = input.value.trim();
    if (number && !/^\d{4}$/.test(number)) throw Error('Numero CE: inserisci esattamente quattro cifre.');
    const current = editor.state.doc.nodeAt(o.pos);
    if (current?.attrs.id !== o.node.attrs.id || !editor.isEditable) return;
    const tight = normalizeSymbolObject(current.toJSON(), model.page()) ?? current.toJSON();
    const image = tight.content[0];
    const attrs = {...image.attrs, symbolKey:'ce', ceNumber:number};
    validateMedicalImage(attrs);
    const size = pagePixels(model.page()), width = tight.attrs.height * ceRatio(number);
    if (width > size.width) throw Error('Il simbolo CE con il numero supera la pagina: riduci prima l’altezza.');
    const geometry = clampGeometry({...tight.attrs, width, keepRatio:true}, size);
    validateObject(geometry, model.page());
    const tr = editor.state.tr.setNodeMarkup(o.pos, undefined, geometry)
      .setNodeMarkup(o.pos + 1, undefined, attrs);
    editor.view.dispatch(tr.setSelection(NodeSelection.create(tr.doc, o.pos)));
  });
}
