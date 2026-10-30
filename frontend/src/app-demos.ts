export const appDemoFeatures=['domain_keywords','theme_generate'] as const
export type AppDemoFeature=typeof appDemoFeatures[number]
export function isAppDemo(value:unknown):value is AppDemoFeature{return appDemoFeatures.includes(value as AppDemoFeature)}
export const keywordExample={words:['产品设计','Rime','SenseVoice'],suggestion:'产品设计，Rime 输入方案，离线语音',edited:'产品设计，Rime 输入方案，离线语音，专业术语'}
export const themeExample={intention:'海边黄昏，柔和的云与安静的蓝',name:'海风 · 预设',colors:{canvas:'#EAF1F5',candidate:'#DDE8EF',label:'#2E4758',muted:'#758B9A',accent:'#527A94',accent2:'#91B0BF',fill:'#F5F8FA',border:'#C7D8E2'}}
export const appDemoSteps:Record<AppDemoFeature,readonly {target:string;status:string;action:'click'|'input';value?:string;global?:boolean}[]>={
 domain_keywords:[
  {target:'source',status:'查看明确标示的示例词条',action:'click'},
  {target:'suggest',status:'展示固定预设建议；这不是服务返回',action:'click'},
  {target:'adopt',status:'点按采用到本演示的关键词框',action:'click'},
  {target:'keywords',status:'继续编辑本演示的关键词',action:'input',value:keywordExample.edited},
 ],
 theme_generate:[
  {target:'intention',status:'填写本演示的意象',action:'input',value:themeExample.intention},
  {target:'generate',status:'展示固定预设配色；没有发出请求',action:'click'},
  {target:'refine',status:'展开预设配色的微调控件',action:'click'},
  {target:'accent',status:'打开本演示的自家颜色选择器',action:'click'},
  {target:'data-color-hex',status:'填写预设强调色 HEX',action:'input',value:'#426B88',global:true},
  {target:'data-color-apply',status:'应用颜色到本演示配色',action:'click',global:true},
  {target:'name',status:'为预设配色填写名字',action:'input',value:themeExample.name},
  {target:'apply',status:'应用到本演示预览，不保存主题',action:'click'},
 ],
}
