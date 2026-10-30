import { allowedApps, isPackage } from './ai.ts'

export interface InstalledApp { packageName:string; label:string; icon?:string }
export interface AppChoice extends InstalledApp { icon:string; available:boolean; selected:boolean }
export function localAppIcon(value:unknown):string {
  return typeof value==='string'&&/^https:\/\/appassets\.androidplatform\.net\/app-icons\/[a-f0-9]{64}\.png$/.test(value)?value:''
}
/** Selection never reorders installed rows while a person is checking applications. */
export function appChoices(installed:readonly InstalledApp[],value:unknown,query=''):AppChoice[] {
  const selected=new Set(allowedApps(value)),apps=new Map<string,AppChoice>()
  for(const app of installed){
    if(!isPackage(app.packageName)||apps.has(app.packageName))continue
    apps.set(app.packageName,{packageName:app.packageName,label:app.label.trim()||app.packageName,
      icon:localAppIcon(app.icon),available:true,selected:selected.has(app.packageName)})
  }
  for(const packageName of selected)if(!apps.has(packageName))apps.set(packageName,{packageName,label:packageName,icon:'',available:false,selected:true})
  const search=query.trim().toLocaleLowerCase()
  return [...apps.values()].filter(app=>!search||`${app.label} ${app.packageName}`.toLocaleLowerCase().includes(search))
    .sort((a,b)=>Number(b.available)-Number(a.available)||a.label.localeCompare(b.label)||a.packageName.localeCompare(b.packageName))
}
/** New grants come only from the locally supplied list. Missing saved apps remain revocable. */
export function selectApp(value:unknown,packageName:string,enabled:boolean,installed:readonly InstalledApp[]):string {
  if(!isPackage(packageName)||enabled&&!installed.some(app=>app.packageName===packageName))throw Error('请选择本机列表中的应用')
  const selected=allowedApps(value)
  return (enabled?[...new Set([...selected,packageName])]:selected.filter(app=>app!==packageName)).join('\n')
}
