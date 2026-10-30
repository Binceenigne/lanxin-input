import {test} from 'node:test'
import assert from 'node:assert/strict'
import {appThemeFromPalette,resolveAppTheme} from '../src/app-theme.ts'
const palette={id:'custom_ocean',title:'海风',dark:true,colors:{canvas:'#102235',candidate:'#163047',label:'#F0F6FA',muted:'#A8C5D8',accent:'#8AD1E8',accent2:'#94B8E3',fill:'#1E3B51',border:'#47647B'}}
test('custom eight-color palette reaches app surfaces and actions',()=>{
 const theme=resolveAppTheme({appTheme:'system',colorMode:'custom',theme:palette.id},[palette],false)
 for(const [token,slot] of Object.entries({bg:'canvas',surface:'fill',soft:'candidate',text:'label',muted:'muted',accent:'accent',line:'border'}))assert.equal(theme[token],palette.colors[slot],token)
 assert.equal(theme.id,palette.id);assert.equal(theme.mode,'dark')
 assert.notEqual(theme.tint,appThemeFromPalette({...palette,colors:{...palette.colors,accent2:'#FF0000'}}).tint)
})
test('custom system palettes and explicit app mode keep their independent selection',()=>{
 const prefs={appTheme:'system',colorMode:'system',themeLight:'porcelain',themeDark:palette.id}
 assert.equal(resolveAppTheme(prefs,[palette],true).id,palette.id)
 assert.equal(resolveAppTheme(prefs,[palette],false).id,'porcelain')
 assert.equal(resolveAppTheme({...prefs,appTheme:'light'},[palette],true).id,'porcelain')
})
test('low-contrast palettes still change the app without hiding settings text',()=>{
 const dark={...palette,colors:Object.fromEntries(Object.keys(palette.colors).map(key=>[key,'#000000']))}
 const theme=appThemeFromPalette(dark)
 assert.equal(theme.id,palette.id);assert.equal(theme.bg,'#000000');assert.equal(theme.surface,'#000000')
 assert.notEqual(theme.text,'#000000');assert.notEqual(theme.muted,'#000000');assert.notEqual(theme.accent,'#000000')
})
