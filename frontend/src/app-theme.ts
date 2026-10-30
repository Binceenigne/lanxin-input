import { themes } from './data/palettes.ts'
import { textOnColor } from './data/keyboardTheme.js'
import { validThemeColors } from './theme-flow.ts'
type NativePalette={id:string;title:string;dark?:boolean;colors:Record<string,string>}
function luminance(hex:string){
 const [r,g,b]=[1,3,5].map(start=>{const c=parseInt(hex.slice(start,start+2),16)/255;return c<=.04045?c/12.92:((c+.055)/1.055)**2.4})
 return r*.2126+g*.7152+b*.0722
}
function contrast(a:string,b:string){const x=luminance(a),y=luminance(b);return (Math.max(x,y)+.05)/(Math.min(x,y)+.05)}
function mix(a:string,b:string,weight:number){return '#'+[1,3,5].map(start=>Math.round(parseInt(a.slice(start,start+2),16)*(1-weight)+parseInt(b.slice(start,start+2),16)*weight).toString(16).padStart(2,'0')).join('').toUpperCase()}
function readable(value:string,backgrounds:string[],minimum:number){
 if(backgrounds.every(background=>contrast(value,background)>=minimum))return value
 const target=textOnColor(backgrounds[0])
 for(let step=1;step<=20;step++){const candidate=mix(value,target,step/20);if(backgrounds.every(background=>contrast(candidate,background)>=minimum))return candidate}
 return target
}
/** Keep the selected palette's surfaces and hues, with readable settings text. */
export function appThemeFromPalette(palette:NativePalette){
 const c=palette.colors,base=themes.find(theme=>theme.id===(palette.dark?'ink':'porcelain'))??themes[0]
 if(!validThemeColors(c))return base
 const backgrounds=[c.canvas,c.fill,c.candidate]
 const accent=readable(c.accent,backgrounds,3)
 return {...base,id:palette.id,name:palette.title,mode:palette.dark?'dark':'light',bg:c.canvas,surface:c.fill,soft:c.candidate,
  text:readable(c.label,backgrounds,4.5),muted:readable(c.muted,backgrounds,4.5),line:c.border,accent,tint:mix(c.canvas,c.accent2,.18),onAccent:textOnColor(accent),swatches:[accent,c.canvas,c.fill]}
}
export function resolveAppTheme(prefs:Record<string,unknown>,palettes:NativePalette[],systemDark:boolean){
 const id=prefs.colorMode==='system'?(systemDark?prefs.themeDark:prefs.themeLight):prefs.colorMode==='dark'?prefs.themeDark:prefs.colorMode==='light'?prefs.themeLight:prefs.theme
 const custom=palettes.find(theme=>theme.id===id&&theme.id.startsWith('custom_'))
 const forced=prefs.appTheme==='light'||prefs.appTheme==='dark'
 if(custom&&(!forced||custom.dark===(prefs.appTheme==='dark')))return appThemeFromPalette(custom)
 if(forced)return themes.find(theme=>theme.id===(prefs.appTheme==='dark'?'ink':'porcelain'))??themes[0]
 return themes.find(theme=>theme.id===id)??themes.find(theme=>theme.id===(systemDark?'ink':'porcelain'))??themes[0]
}
