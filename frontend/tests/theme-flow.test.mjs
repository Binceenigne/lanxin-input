import {test} from 'node:test'
import assert from 'node:assert/strict'
import {currentGeneratedTheme,normalizedThemeIntention,validThemeColors} from '../src/theme-flow.ts'
const colors=()=>({canvas:'#123456',candidate:'#234567',label:'#345678',muted:'#456789',accent:'#567890',accent2:'#678901',fill:'#789012',border:'#890123'})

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
