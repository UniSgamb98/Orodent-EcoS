import { pagePixels } from './canvas-model.js';
import symbols from './symbols.json' with { type: 'json' };

const sources = new Map();
for (const symbol of symbols) {
  sources.set(symbol.src, {
    symbol,
    width: symbol.width,
    height: symbol.height,
    bounds: { x: 0, y: 0, width: symbol.width, height: symbol.height },
  });
  if (symbol.legacy) sources.set(symbol.legacy.src, { symbol, ...symbol.legacy });
}
export const librarySymbol = (src) => sources.get(src);
export function symbolRatio(symbol) {
  const reference = symbols.find(s => s.key === (symbol.key === 'md' ? 'cataloguenumber' : symbol.key));
  return reference.width / reference.height;
}
// Shared visible height keeps wide symbols such as REF, MD and LOT aligned.
export function symbolSize(symbol, height) {
  return { width: symbolRatio(symbol) * height, height };
}
export function normalizeSymbolObject(object, page) {
  if (
    object.type !== 'canvasObject' ||
    object.attrs?.kind !== 'image' ||
    object.content?.length !== 1
  )
    return null;
  const image = object.content[0],
    source = sources.get(image.attrs?.src);
  if (image.type !== 'image' || !source) return null;
  if (image.attrs.ceNumber || image.attrs.symbolKey === 'md') return null;
  const a = object.attrs,
    b = source.bounds,
    scale = Math.min(a.width / source.width, a.height / source.height);
  const attrs = {
    ...a,
    x: a.x + (a.width - source.width * scale) / 2 + b.x * scale,
    y: a.y + (a.height - source.height * scale) / 2 + b.y * scale,
    width: b.width * scale,
    height: b.height * scale,
  };
  if (attrs.width < 8 || attrs.height < 8) return null;
  if (source.symbol.key === 'md') {
    attrs.width = attrs.height * symbolRatio(source.symbol);
    if (page) {
      const limit = pagePixels(page).width;
      if (attrs.width > limit) {
        attrs.width = limit;
        attrs.height = limit / symbolRatio(source.symbol);
      }
      attrs.x = Math.max(0, Math.min(attrs.x, limit - attrs.width));
    }
    return {
      ...object, attrs: {...attrs, keepRatio:true},
      content:[{...image, attrs:{...image.attrs, src:source.symbol.src, symbolKey:'md'}}],
    };
  }
  // Preserve historical artwork rather than enlarging it to meet the existing 8px minimum.
  if (attrs.width < 8 || attrs.height < 8) return null;
  if (
    image.attrs.src === source.symbol.src &&
    ['x', 'y', 'width', 'height'].every((k) => Math.abs(attrs[k] - a[k]) < 1e-7)
  )
    return null;
  return {
    ...object,
    attrs,
    content: [{ ...image, attrs: { ...image.attrs, src: source.symbol.src } }],
  };
}
export function normalizeSymbolObjects(doc, page) {
  let changed = false;
  const content = (doc.content ?? []).map((object) => {
    const normalized = normalizeSymbolObject(object, page);
    if (normalized) {
      changed = true;
      return normalized;
    }
    return object;
  });
  return changed ? { ...doc, content } : null;
}
