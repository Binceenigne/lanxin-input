// Local compiled-asset UI fixture. Never bundled into Android; no model or device claims.
import {createServer} from 'node:http'
import {readFile} from 'node:fs/promises'
import {resolve} from 'node:path'
const dir=resolve(import.meta.dirname,'../../app/src/main/assets/settings')
const fixture=String.raw`
const state={prefs:{aiConsent:true,aiApps:'me.djyx.modularime'},version:'界面夹具 · 非设备',onboarded:true,enabled:true,selected:true,darkSystem:false,microphoneGranted:false,reduceMotion:true,apiKeyConfigured:true,resources:{phase:'ready',rime:true,speech:true,allReady:true},ink:{'zh-Hans':true,'en-US':true},inkDownloading:[],inkErrors:{},requiredInk:[],themes:[],actions:{},backgroundConfigured:false,soundConfigured:false,editorPackage:'',agent:{busy:false,revision:0,error:'',turns:[]},quickExpansion:{busy:false,revision:0,error:'',turns:[]}};
const commands=[];function publish(){window.onNativeState?.(structuredClone(state))}
const palette={canvas:'#233B4F',candidate:'#2C475D',label:'#F1E9D9',muted:'#B7C9D0',fill:'#35576D',border:'#537787',accent:'#FFAA6C',accent2:'#8BD0C6'};
function cards(){return [{id:'record',kind:'record',title:'设置调整',summary:'合成夹具：按键触感已调整',before:80,after:40,undoId:'fixture',page:'appearance'},{id:'theme',kind:'theme',title:'海岸暮色',name:'海岸暮色',dark:true,colors:palette},{id:'model-main',kind:'model',title:'主模型',business:'main',base:'',model:''},{id:'model-speech',kind:'model',title:'语音模型',business:'speech',base:'',model:''},{id:'words',kind:'words',title:'方向性拓词',summary:'合成夹具，只验证显示，不写词库',words:['前后端联调','接口契约','增量部署']}];}
window.Jiayu={postMessage(raw){const data=JSON.parse(raw);commands.push({...data,...('key'in data?{key:'[redacted]'}:{})});document.querySelector('#agent-qa-commands').textContent=commands.slice(-1).map(x=>x.action).join();
 if(data.action==='set')state.prefs[data.key]=data.value;
 if(['agentSend','quickExpandSend'].includes(data.action)){const s=data.action.startsWith('quick')?state.quickExpansion:state.agent;s.turns.push({id:String(s.revision),prompt:data.prompt,text:'这是界面回放夹具，仅验证排版与交互。实际回答由已配置服务提供。',thinking:'这是合成思考轨迹，仅用于布局回归。',status:'done',traces:[{id:'trace',name:'web_search',status:'done',summary:'合成工具轨迹'}],cards:cards()});s.revision++;}
 if(['agentNew','quickExpandNew'].includes(data.action)){const s=data.action.startsWith('quick')?state.quickExpansion:state.agent;s.turns=[];s.revision++;}
 if(data.action==='saveAndTestApi')state.apiTest={busy:false,status:'界面夹具已收到检测动作，未连接服务',success:false,revision:1};
 if(data.action==='saveAndTestSpeechApi')state.cloudSpeechTest={busy:false,status:'界面夹具已收到检测动作，未连接语音服务',success:false,revision:1};
 publish();}};window.addEventListener('load',publish);
`
createServer(async(req,res)=>{try{
 const path=new URL(req.url,'http://127.0.0.1').pathname
 if(path==='/agent-qa.js'){res.setHeader('Content-Type','application/javascript');res.end(fixture);return}
 const name=path==='/'?'index.html':path.slice(1);if(!['index.html','app.js','app.css'].includes(name)){res.writeHead(404);res.end();return}
 let content=await readFile(resolve(dir,name));res.setHeader('Content-Type',name.endsWith('html')?'text/html; charset=utf-8':name.endsWith('css')?'text/css':'application/javascript')
 if(name==='index.html')content=content.toString().replace('<body>','<body><span style="position:fixed;top:0;right:8px;z-index:100;font:8px system-ui;color:#6d7480;pointer-events:none">仅界面夹具 · 非设备 · <span id="agent-qa-commands"></span></span><script src="./agent-qa.js"></script>')
 res.end(content)
}catch{res.writeHead(500);res.end('UI fixture failed')}}).listen(4177,'127.0.0.1',()=>console.log('UI fixture only: http://127.0.0.1:4177/'))
