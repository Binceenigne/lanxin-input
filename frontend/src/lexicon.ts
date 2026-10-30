export interface PersonalWord {id:string;word:string;code:string;language:string;frequency:number}
export function personalWordDraft():PersonalWord {return {id:'',word:'',code:'',language:'zh',frequency:1}}
export function filterPersonalWords(entries:readonly PersonalWord[],query:string,language:string):PersonalWord[] {
  const search=query.trim().toLocaleLowerCase()
  return entries.filter(entry=>(language==='all'||entry.language===language)&&`${entry.word} ${entry.code}`.toLocaleLowerCase().includes(search))
    .sort((a,b)=>b.frequency-a.frequency||a.word.localeCompare(b.word))
}
/** Match native limits before dispatch; the native store remains authoritative. */
export function checkedPersonalWord(input:PersonalWord,entries:readonly PersonalWord[]):PersonalWord {
  const entry={...input,word:input.word.trim(),code:input.code.trim().toLowerCase()}
  if(!entry.word||Array.from(entry.word).length>100||/[\u0000-\u001f\u007f-\u009f]/u.test(entry.word))throw Error('词语需为 1–100 个字，不能包含换行或控制字符。')
  if(!['zh','en'].includes(entry.language))throw Error('请选择中文或英文。')
  if(!/^[a-z0-9' -]{0,200}$/.test(entry.code)||entry.language==='zh'&&!entry.code)throw Error('中文词语需填写编码；仅支持字母、数字、空格、单引号和连字符。')
  if(!Number.isInteger(entry.frequency)||entry.frequency<1||entry.frequency>9999)throw Error('词频权重需为 1–9999 的整数。')
  if(!entry.id&&entries.length>=300)throw Error('已达到 300 条上限，请先移除部分词语。')
  if(entries.some(item=>item.id!==entry.id&&item.language===entry.language&&item.word.toLowerCase()===entry.word.toLowerCase()&&item.code.trim().toLowerCase()===entry.code))throw Error('相同的词语和编码已经存在，可直接编辑原词条。')
  return entry
}
