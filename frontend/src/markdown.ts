export type Inline = {type:'text'|'code'|'strong'|'em'|'del'|'link';text:string;url?:string}
export type Block = {type:'p'|'heading'|'quote'|'code'|'ul'|'ol'|'table'|'hr';text?:string;level?:number;language?:string;rows?:string[][];items?:string[]}
export function inlineMarkdown(text:string):Inline[]{
 const out:Inline[]=[],pattern=/(\*\*|__)(.+?)\1|~~(.+?)~~|`([^`]+)`|\[([^\]\n]+)\]\((https?:\/\/[^\s)]+)\)|(?<!\*)\*([^*\n]+)\*(?!\*)/g
 let at=0
 for(const m of text.matchAll(pattern)){
  const index=m.index!;if(index>at)out.push({type:'text',text:text.slice(at,index)})
  if(m[2])out.push({type:'strong',text:m[2]})
  else if(m[3])out.push({type:'del',text:m[3]})
  else if(m[4])out.push({type:'code',text:m[4]})
  else if(m[5]){try{const u=new URL(m[6]!);out.push(u.username||u.password?{type:'text',text:m[0]}:{type:'link',text:m[5],url:u.href})}catch{out.push({type:'text',text:m[0]})}}
  else out.push({type:'em',text:m[7]!})
  at=index+m[0].length
 };if(at<text.length)out.push({type:'text',text:text.slice(at)});return out
}
export function markdownBlocks(raw:string):Block[]{
 const lines=raw.replace(/\r\n/g,'\n').split('\n'),out:Block[]=[]
 for(let i=0;i<lines.length;i++){
  const line=lines[i]!,fence=line.match(/^\s*```([\w+-]*)/),heading=line.match(/^(#{1,6})\s+(.+)/)
  if(fence){const code:string[]=[];while(++i<lines.length&&!/^\s*```/.test(lines[i]!))code.push(lines[i]!);out.push({type:'code',text:code.join('\n'),language:fence[1]});continue}
  if(!line.trim())continue
  if(heading){out.push({type:'heading',text:heading[2],level:heading[1]!.length});continue}
  if(/^\s*([-*_])(?:\s*\1){2,}\s*$/.test(line)){out.push({type:'hr'});continue}
  if(/^\s*>\s?/.test(line)){out.push({type:'quote',text:line.replace(/^\s*>\s?/,'')});continue}
  const ordered=/^\s*\d+[.)]\s+/.test(line),bullet=/^\s*[-*+]\s+/.test(line)
  if(ordered||bullet){const pattern=ordered?/^\s*\d+[.)]\s+/:/^\s*[-*+]\s+/,items=[line.replace(pattern,'')];while(i+1<lines.length&&pattern.test(lines[i+1]!))items.push(lines[++i]!.replace(pattern,''));out.push({type:ordered?'ol':'ul',items});continue}
  if(line.includes('|')&&i+1<lines.length&&/^\s*\|?\s*:?-+:?\s*\|/.test(lines[i+1]!)){
   const row=(s:string)=>s.trim().replace(/^\||\|$/g,'').split('|').map(s=>s.trim()),rows=[row(line)];i++
   while(i+1<lines.length&&lines[i+1]!.includes('|'))rows.push(row(lines[++i]!));out.push({type:'table',rows});continue
  }
  const last=out.at(-1);if(last?.type==='p')last.text+='\n'+line;else out.push({type:'p',text:line})
 };return out
}
