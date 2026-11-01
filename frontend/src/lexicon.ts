export interface PersonalWord {id:string;word:string;code:string;language:string;frequency:number;source?:string;readingPending?:boolean}
export interface PersonalWordPage {items:PersonalWord[];total:number;offset:number;limit:number;hasMore:boolean}
export interface ExternalDictionary {id:string;name:string;format:string;count:number;bytes:number;importedAt:number;duplicates:number;sha256:string;ready:boolean;error:string}
export interface ExternalDictionaryPreview {source:ExternalDictionary;items:{word:string;code:string;frequency:number}[];total:number;offset:number;limit:number;hasMore:boolean}
export function personalWordDraft():PersonalWord {return {id:'',word:'',code:'',language:'zh',frequency:1}}
export function filterPersonalWords(entries:readonly PersonalWord[],query:string,language:string):PersonalWord[] {
  const search=query.trim().toLocaleLowerCase()
  return entries.filter(entry=>(language==='all'||entry.language===language)&&`${entry.word} ${entry.code}`.toLocaleLowerCase().includes(search))
    .sort((a,b)=>b.frequency-a.frequency||a.word.localeCompare(b.word))
}
/** Match native limits before dispatch; the native store remains authoritative. */
export function checkedPersonalWord(input:PersonalWord,entries:readonly PersonalWord[]):PersonalWord {
  const entry={id:input.id,word:input.word.trim(),code:input.code.trim().toLowerCase(),language:input.language,frequency:input.frequency}
  if(!entry.word||Array.from(entry.word).length>10000||/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f-\u009f\ud800-\udfff]/u.test(entry.word))throw Error('词条需为 1–10000 个字，不能包含无效控制字符。')
  if(!['zh','en'].includes(entry.language))throw Error('请选择中文或英文。')
  if(!/^[a-z0-9' -]{0,200}$/.test(entry.code))throw Error('编码仅支持字母、数字、空格、单引号和连字符。')
  if(!Number.isInteger(entry.frequency)||entry.frequency<1||entry.frequency>9999)throw Error('词频权重需为 1–9999 的整数。')
  if(!entry.id&&entries.length>=50000)throw Error('已达到个人词库容量，请先移除部分词语。')
  if(entries.some(item=>item.id!==entry.id&&item.language===entry.language&&item.word.toLowerCase()===entry.word.toLowerCase()&&item.code.trim().toLowerCase()===entry.code))throw Error('相同的词语和编码已经存在，可直接编辑原词条。')
  return entry
}
