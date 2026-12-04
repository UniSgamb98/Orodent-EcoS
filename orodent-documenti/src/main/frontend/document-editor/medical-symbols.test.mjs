import test from 'node:test';
import assert from 'node:assert/strict';
import symbols from './symbols.json' with {type:'json'};
import {validateMedicalImage,medicalImage,ceRatio} from './medical-symbols.js';
import {normalizeSymbolObject} from './symbol-layout.js';
import {objectName} from './object-properties-profile.js';
const ce=symbols.find(s=>s.key==='ce'), md=symbols.find(s=>s.key==='md');
test('CE number keeps four digits and leading zeroes, combined with the unchanged mark',()=>{
 const attrs={src:ce.src,width:'100%',symbolKey:'ce',ceNumber:'0051'};
 validateMedicalImage(attrs);
 const spec=medicalImage(attrs,{src:ce.src});
 assert.equal(spec[1]['data-ce-number'],'0051');
 assert.equal(spec[2][1].src,ce.src);
 assert.equal(spec[3][2],'0051');
 assert.ok(spec[3][1].style.includes('bottom:0'));
 assert.ok(ceRatio('0051')>ceRatio(''));
 assert.equal(medicalImage({...attrs,ceNumber:''},{src:ce.src}),null);
});
test('CE input rejects malformed numbers and applying a number to another image',()=>{
 for(const ceNumber of ['051','00051','abcd','12 3',51,null])
   assert.throws(()=>validateMedicalImage({src:ce.src,symbolKey:'ce',ceNumber}));
 assert.throws(()=>validateMedicalImage({src:md.src,symbolKey:'ce',ceNumber:'0051'}));
 assert.throws(()=>validateMedicalImage({src:ce.src,symbolKey:'md'}));
});
test('CE composite dimensions are not normalized back to the bare image',()=>{
 const object={type:'canvasObject',attrs:{kind:'image',width:70,height:30,x:1,y:2},content:[{type:'image',attrs:{src:ce.src,symbolKey:'ce',ceNumber:'0051'}}]};
 assert.equal(normalizeSymbolObject(object),null);
});
test('automatic block names follow their kind and custom titles',()=>{
 assert.equal(objectName({attrs:{kind:'block'},firstChild:{attrs:{kind:'identity',title:''}}}),'Dati della produzione');
 assert.equal(objectName({attrs:{kind:'block'},firstChild:{attrs:{kind:'press',title:'La mia pressa'}}}),'La mia pressa');
});
