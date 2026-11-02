import {test} from 'node:test'
import assert from 'node:assert/strict'
import {currentGeneratedTheme,normalizedThemeIntention,validThemeColors} from '../src/theme-flow.ts'
import {functionKeyFill} from '../src/data/keyboardTheme.js'
const colors=()=>({canvas:'#123456',candidate:'#234567',label:'#345678',muted:'#456789',accent:'#567890',accent2:'#678901',fill:'#789012',border:'#890123'})

test('schematic space follows the native function cap and keeps accent2 separate',()=>{
 const palette={...colors(),canvas:'#000000',fill:'#FFFFFF',accent2:'#000000'}
 for(const texture of ['jelly','material','glass','lan','flat'])assert.equal(functionKeyFill(palette,texture),'#D8D8D8')
 assert.equal(functionKeyFill(palette,'trigger'),'#454545')
 assert.equal(functionKeyFill(palette,'trigger','#123ABC'),'#123ABC')
 assert.notEqual(functionKeyFill(palette,'material'),palette.accent2)
})

test('a previous or malformed generated palette cannot unlock a new result',()=>{
 const result={name:'深海',dark:true,colors:colors()}
 assert.equal(currentGeneratedTheme(result,7,7),false)
 assert.equal(currentGeneratedTheme(result,6,7),false)
 assert.equal(currentGeneratedTheme(result,8,7),true)
 assert.equal(currentGeneratedTheme({...result,name:''},8,7),false)
 assert.equal(currentGeneratedTheme({...result,dark:'true'},8,7),false)
 assert.equal(currentGeneratedTheme({...result,colors:{...colors(),accent:'url(https://invalid)'}},8,7),false)
})

test('palette preview requires all eight real hex colors',()=>{
 assert.equal(validThemeColors(colors()),true)
 assert.equal(validThemeColors({...colors(),fill:'#abc'}),false)
 const missing=colors();delete missing.border
 assert.equal(validThemeColors(missing),false)
 for(const invalid of [null,[],false,'#123456'])assert.equal(validThemeColors(invalid),false)
})

test('multiline intention text obeys the native one-line request contract',()=>{
 assert.equal(normalizedThemeIntention('  雨后森林\n温暖光线\t 清透  '),'雨后森林 温暖光线 清透')
 assert.equal(normalizedThemeIntention('\u0000\r\n\t'),'')
})
