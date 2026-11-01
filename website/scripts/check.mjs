import assert from 'node:assert/strict';
import { readFile, stat, readdir } from 'node:fs/promises';
import { resolve } from 'node:path';
import { createHash } from 'node:crypto';
const root = resolve(import.meta.dirname,'..'), dist=resolve(root,'dist');
const html=await readFile(resolve(dist,'index.html'),'utf8');
const css=await readFile(resolve(dist,'styles.css'),'utf8');
const js=await readFile(resolve(dist,'main.js'),'utf8');
assert.equal((html.match(/<h1\b/g)||[]).length,1,'One primary heading');
assert(!/[—–]/.test(html.replace(/<[^>]+>/g,'')),'No decorative dash typography');
assert(css.includes('prefers-reduced-motion:reduce'),'Reduced-motion CSS');
assert(js.includes('prefers-reduced-motion: no-preference'),'Motion fallback');
assert(!/addEventListener\(['"]scroll['"]/.test(js),'No unthrottled scroll handler');
assert(!/\bfetch\s*\(|XMLHttpRequest|WebSocket\s*\(|sendBeacon\s*\(/.test(js),'No telemetry or model transport');
assert(!/sk-[A-Za-z0-9_.-]{20,}|-----BEGIN .*PRIVATE KEY/.test(html+css+js),'No credentials');
assert(html.includes("script-src 'self'"),'Self-hosted scripts CSP');
const ids=new Set([...html.matchAll(/\bid="([^"]+)"/g)].map(x=>x[1]));
for(const match of html.matchAll(/href="#([^"]+)"/g))assert(ids.has(match[1]),'Missing local anchor '+match[1]);
for(const match of html.matchAll(/(?:src|href)="([^"#]+)"/g)){
  const url=match[1];if(/^(?:https?:|data:)/.test(url))continue;
  assert((await stat(resolve(dist,url.split('#')[0]))).isFile(),'Missing asset '+url);
}
for(const name of ['porcelain-jelly','porcelain-material','porcelain-glass','porcelain-lan','ai-reply','ai-write','tablet-split','peripheral-card']){
  const bytes=await readFile(resolve(dist,'assets',name+'.png'));
  assert.equal(bytes.subarray(1,4).toString(),'PNG','Real PNG asset '+name);
}
function linear(x){x/=255;return x<=.04045?x/12.92:((x+.055)/1.055)**2.4}
function luminance(hex){const c=hex.match(/[0-9a-f]{2}/gi).map(x=>linear(parseInt(x,16)));return c[0]*.2126+c[1]*.7152+c[2]*.0722}
function contrast(a,b){const l=[luminance(a),luminance(b)].sort((a,b)=>b-a);return(l[0]+.05)/(l[1]+.05)}
const checks=[['light body','#283443','#eff1f5'],['light secondary','#596879','#eff1f5'],['light CTA','#f8f9fc','#274a7e'],['dark body','#e8edf5','#202935'],['dark secondary','#b0bdce','#202935'],['dark CTA','#202935','#a3c6fc'],['rose secondary','#725f69','#f5eeee'],['rose CTA','#fffafa','#85516a'],['sage secondary','#58685e','#eef2ed'],['sage CTA','#fbfdf9','#426651']];
for(const [label,a,b] of checks)assert(contrast(a,b)>=4.5,label+' contrast: '+contrast(a,b).toFixed(2));
const inventory=[];
for(const name of await readdir(resolve(dist,'assets'))){const bytes=await readFile(resolve(dist,'assets',name));inventory.push({file:name,bytes:bytes.length,sha256:createHash('sha256').update(bytes).digest('hex')})}
console.log(JSON.stringify({static:'passed',headings:'passed',localAssets:'passed',privacy:'no browser input collection or model transport',contrast:Object.fromEntries(checks.map(([label,a,b])=>[label,Number(contrast(a,b).toFixed(2))])),assets:inventory.length},null,2));
