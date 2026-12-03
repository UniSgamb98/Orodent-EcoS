import test from 'node:test';
import assert from 'node:assert/strict';
import bwipjs from 'bwip-js';
import zxing from '@zxing/library';
import Decoder from '@zxing/library/cjs/core/datamatrix/decoder/Decoder.js';
import { gs1Fields, validateGs1Field, clearGs1Fields } from './gs1-field-bindings.js';
import { gs1Text, matrixOptions, setLabelData, validateMatrix } from './label-elements.js';

const field = (key, dateFormat = '', gs1 = true) => ({type:'labelValue', attrs:{key,dateFormat,gs1}});
const document = (...content) => ({type:'doc',content});
const data = {gtin:'08054154272228',lot:'260922',productionDate:'05/12/2026',expiryDate:'05/12/2031',productionDateGs1:'261205',expiryDateGs1:'311205'};
const matrix = {gtin:'{{gtin}}',lot:'{{lot}}',productionDate:'{{productionDateGs1}}',expiryDate:'{{expiryDateGs1}}',size:20,tight:true,useFields:true};
function decode(doc) {
  const [raw] = bwipjs.raw(matrixOptions(matrix,doc));
  const bits = new zxing.BitMatrix(raw.pixx,raw.pixy);
  for(let y=0;y<raw.pixy;y++)for(let x=0;x<raw.pixx;x++)if(raw.pixs[y*raw.pixx+x])bits.set(x,y);
  return new Decoder.default().decode(bits).getText();
}
test('only the checked occurrences supply formats; an independent reader sees day 00 and the lot separator', () => {
  setLabelData(data);
  const doc = document(field('productionDate','mm/yy',false),field('expiryDate','mm/yy',false),
    field('gtin'),field('lot'),field('productionDate','yymm00'),field('expiryDate','yymm00'));
  assert.equal(decode(doc),'\x1d010805415427222810260922\x1d1126120017311200');
  doc.content[4].attrs.dateFormat='yymmdd';
  assert.equal(decode(doc),'\x1d010805415427222810260922\x1d1126120517311200');
  assert.equal(data.productionDate,'05/12/2026');
  assert.equal(gs1Text({...matrix,useFields:false}),'(01)08054154272228(10)260922(11)261205(17)311205');
});
test('mixed-text captions are excluded; only the automatic field value goes into the code', () => {
  setLabelData(data);
  const doc=document(field('gtin'),{type:'paragraph',content:[{type:'text',text:'(11) '},
    {type:'labelField',attrs:{key:'productionDate',dateFormat:'yymm00',gs1:true}}]});
  assert.equal(decode(doc),'\x1d010805415427222811261200');
});
test('missing GTIN, ambiguous sources and incompatible formats fail instead of guessing', () => {
  setLabelData(data);
  assert.throws(()=>matrixOptions(matrix,document(field('lot'))),/GTIN/);
  assert.throws(()=>gs1Fields(document(field('gtin'),field('gtin'))),/solo campo/);
  for(const dateFormat of ['mm/yy','dd/mm/yyyy','yyyyMMdd'])
    assert.throws(()=>validateGs1Field({key:'productionDate',dateFormat,gs1:true}),/sei cifre/);
  assert.throws(()=>validateGs1Field({key:'article',gs1:true}),/solo per/);
  assert.throws(()=>validateGs1Field({key:'lot',gs1:'true'}),/booleano/);
  assert.throws(()=>matrixOptions(matrix,document(field('gtin'),field('productionDate','yy0000'))),/data non valida/);
  assert.throws(()=>validateMatrix({...matrix,useFields:'true'}),/collegamento/);
});
test('copying a checked occurrence keeps its format without creating a second GS1 source',()=>{
  const original=field('productionDate','yymm00');
  const copy=clearGs1Fields(original);
  assert.equal(original.attrs.gs1,true);
  assert.equal(copy.attrs.gs1,false);
  assert.equal(copy.attrs.dateFormat,'yymm00');
  assert.deepEqual(Object.keys(gs1Fields(document(original,copy))),['productionDate']);
});
