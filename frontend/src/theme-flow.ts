import { keyboardColorSlots } from './data/keyboardTheme.js'
export function normalizedThemeIntention(value:string){return value.replace(/[\u0000-\u001f\u007f]/g,' ').trim().replace(/\s+/g,' ')}
export function validThemeColors(value:unknown):value is Record<string,string>{
 if(!value||typeof value!=='object'||Array.isArray(value))return false
 const colors=value as Record<string,unknown>
 return keyboardColorSlots.every(slot=>typeof colors[slot.key]==='string'&&/^#[0-9a-f]{6}$/i.test(String(colors[slot.key])))
}
export function currentGeneratedTheme(value:unknown,revision:number,startedAt:number):value is {name:string;dark:boolean;colors:Record<string,string>}{
 if(revision<=startedAt||!value||typeof value!=='object')return false
 const result=value as Record<string,unknown>
 return typeof result.name==='string'&&!!result.name.trim()&&result.name.length<=40&&typeof result.dark==='boolean'&&validThemeColors(result.colors)
}
