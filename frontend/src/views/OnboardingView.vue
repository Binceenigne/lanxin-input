<script setup lang="ts">
import { computed, ref } from 'vue'
import orchid from '../brand.svg'
import { state as ui, navigate } from '../workspace'
import { basicInputReady, native, prefs, send, state } from '../state'
import UiIcon from '../components/UiIcon.vue'
import BaseModal from '../components/BaseModal.vue'
import ResourceOverview from '../components/ResourceOverview.vue'
import ThemePicker from '../components/ThemePicker.vue'
import AiSettings from '../components/AiSettings.vue'
import Control from '../components/SettingControl.vue'
import '../onboarding.css'
const phase=ref('intro'),privacyOpen=ref(false),consent=ref(false),furthest=ref(ui.onboardingStep)
const steps=['初见蓝心','启用输入法','连接 AI','选择配色']
const chapter=computed(()=>[
 phase.value==='intro'?['让表达，','自然发生。','落笔有意，字字知心。遇见更懂你的蓝心。']:['一点准备，','更多可能。','词库优先准备，其余模型在后台继续。'],
 ['从此，','指尖有蓝心。','先启用，再选择。两步，让蓝心来到指尖。'],
 ['懂你的话，','也懂你的想法。','云端 AI 默认关闭，可以稍后配置。'],
 ['把喜欢的颜色，','留在指尖。','四浅四深，都有你的风格。'],
][ui.onboardingStep])
function go(index:number){ui.onboardingStep=index;furthest.value=Math.max(furthest.value,index)}
function next(){
 if(ui.onboardingStep===0){if(phase.value==='intro')privacyOpen.value=true;else{send('prepare');go(1)};return}
 if(ui.onboardingStep===1){if(!state.value?.enabled){send('enable');return}if(!state.value?.selected){send('select');return}}
 if(ui.onboardingStep<3){go(ui.onboardingStep+1);return}
 if(state.value?.onboarded){ui.onboardingOpen=false;navigate('home')}else send('finishOnboarding')
}
const label=computed(()=>ui.onboardingStep===0?(phase.value==='intro'?'开启新的输入体验':'同意下载并继续'):ui.onboardingStep===1?(!state.value?.enabled?'前往启用':!state.value?.selected?'选择蓝心输入法':'下一步'):ui.onboardingStep===2?'继续，稍后也可设置 AI':'开始使用蓝心')
</script>
<template>
  <div class="onboarding onboarding-flow"><header class="ob-header ob-frame"><button class="brand" @click="go(0);phase='intro'"><img :src="orchid" alt="蓝心兰花图标"><span>蓝心<span class="brand-sub">LANXIN</span></span></button><button v-if="state?.onboarded || !native" class="icon-button" aria-label="关闭引导" @click="ui.onboardingOpen=false"><UiIcon name="x"/></button></header>
  <nav class="ob-progress ob-frame" aria-label="引导步骤"><button v-for="(step,i) in steps" :key="step" class="ob-step" :class="{active:ui.onboardingStep===i,completed:ui.onboardingStep>i}" :disabled="i>furthest" :aria-current="ui.onboardingStep===i?'step':undefined" @click="go(i)"><span class="ob-step-number"><UiIcon v-if="i<ui.onboardingStep" name="check" :size="13"/><template v-else>0{{ i+1 }}</template></span><span class="ob-step-label">{{ step }}</span><span class="ob-step-rule"></span></button></nav>
  <div class="ob-title-band ob-frame"><span class="ob-eyebrow">{{ ['A LITTLE UNDERSTANDING. A LOT OF POSSIBILITY.','01 / MAKE IT YOURS','02 / A LITTLE MORE POSSIBILITY','03 / YOUR OWN SHADE'][ui.onboardingStep] }}</span><h1 class="ob-title"><span>{{ chapter[0] }}</span><span class="ob-title-accent">{{ chapter[1] }}</span></h1><p class="ob-description">{{ chapter[2] }}</p></div><nav class="ob-node-nav ob-frame"><span class="ob-section-caption"><UiIcon :name="ui.onboardingStep===3?'palette':ui.onboardingStep===1?'keyboard':'shield'" :size="15"/>{{ steps[ui.onboardingStep] }}</span><span class="ob-node-nav-line"></span><span class="ob-page-count">0{{ ui.onboardingStep+1 }} / 04</span></nav>
  <main id="main-content" class="ob-scroll ob-frame" tabindex="-1"><section v-if="ui.onboardingStep===0&&phase==='intro'" class="ob-page ob-welcome"><div class="ob-art"><span class="ob-art-number">LANXIN / 01</span><span class="ob-art-caption">为每一种表达，留一方天地。</span><span class="ob-art-word" aria-hidden="true">心</span><span class="ob-art-orbit"></span><img :src="orchid" class="ob-orchid" alt="蓝色手势捧着兰花"><div class="ob-art-bottom"><span>THE ART OF EXPRESSION</span><span>蓝心输入法</span></div></div><div class="ob-capabilities"><span><UiIcon name="keyboard" :size="17"/>自在输入</span><span><UiIcon name="sparkles" :size="17"/>恰到好处的 AI</span><span><UiIcon name="shield" :size="17"/>由你掌握</span></div></section>
  <section v-else-if="ui.onboardingStep===0" class="ob-page ob-download-page"><ResourceOverview onboarding/></section>
  <section v-else-if="ui.onboardingStep===1" class="ob-page ob-nodes-page"><article class="ob-system-card" :class="{done:state?.enabled}"><div class="ob-card-topline"><span class="ob-card-ordinal">01 / ENABLE</span><span v-if="state?.enabled" class="tag">已启用</span></div><div class="ob-system-heading"><span class="ob-system-icon"><UiIcon name="keyboard" :size="38"/></span><div><h2>启用蓝心输入法</h2><p>将蓝心添加到系统的可用输入法列表。</p></div></div><button class="button secondary" :disabled="!native" @click="send('enable')">{{ state?.enabled?'查看系统设置':'前往启用' }}<UiIcon name="arrow-up-right" :size="17"/></button></article><article class="ob-system-card" :class="{done:state?.selected}"><div class="ob-card-topline"><span class="ob-card-ordinal">02 / SELECT</span><span v-if="state?.selected" class="tag">已选择</span></div><div class="ob-system-heading"><span class="ob-system-icon"><UiIcon name="hand" :size="38"/></span><div><h2>选择蓝心输入法</h2><p>把当前使用的输入法切换为蓝心。</p></div></div><button class="button secondary" :disabled="!native || !state?.enabled" @click="send('select')">{{ state?.selected?'查看选择状态':'切换输入法' }}<UiIcon name="arrow-up-right" :size="17"/></button></article><p class="ob-node-note"><UiIcon name="shield" :size="16"/>状态来自 Android；启用输入法不会自动开启云端 AI。</p></section>
  <section v-else-if="ui.onboardingStep===2" class="ob-page"><div class="notice"><UiIcon name="shield" :size="19"/><p>AI 是可选项。配置密钥不会自动授予网络或应用权限；可直接继续下一步。</p></div><div class="native-ai-settings" data-ai-scope="service"><AiSettings feature="service"/></div><div class="card settings-list"><Control name="aiProofread" label="拼写联想" detail="拼音与手写停顿后提供可点选建议。"/><Control name="aiInline" label="短语预测" detail="只在真正上屏后给出下一小段建议。"/><Control name="aiInputMode" label="灰色补全" detail="输入框中预览，按所选预览方式采用。"/></div><div class="card settings-list"><Control name="aiKeywords" label="全局领域关键词（可选）" kind="area" :max-length="512" placeholder="专业领域、产品名、常用术语" detail="填写本身不会联网。"/></div></section>
  <section v-else class="ob-page"><ThemePicker/><div class="card settings-list"><Control name="colorMode" label="明暗切换" kind="choice" :options="[['custom','固定所选配色'],['system','跟随系统']]"/></div><p v-if="!basicInputReady" class="notice">词库还在准备，请等待真实校验完成后开始使用。其他模型可继续后台下载。</p></section></main>
  <footer class="ob-footer ob-frame"><button v-if="ui.onboardingStep>0 || phase!=='intro'" class="button secondary" @click="ui.onboardingStep>0?go(ui.onboardingStep-1):phase='intro'"><UiIcon name="arrow-left" :size="17"/>上一步</button><span class="ob-footer-note">默认离线 · 云端按需授权</span><button class="button primary" :disabled="!native || (ui.onboardingStep===3&&(!basicInputReady || !state?.selected || !state?.enabled))" @click="next">{{ label }}<UiIcon name="arrow-right" :size="17"/></button></footer>
  <BaseModal :open="privacyOpen" title="先了解，再开始。" @close="privacyOpen=false"><p>基础输入在本机进行。下载需要连接已注明来源的词库和模型服务，锁定文件会校验 SHA-256。模型保存在应用私有目录，下载中可继续设置。</p><p>云端 AI 默认关闭，仍需你单独授权应用。密码、验证码、私密和禁止学习字段不发送；没有输入、按键或音频日志。</p><label class="privacy-consent"><input v-model="consent" type="checkbox">我已了解本机资源下载与隐私边界</label><template #footer><button class="button primary" :disabled="!consent" @click="privacyOpen=false;phase='download'">同意并继续<UiIcon name="arrow-right" :size="17"/></button></template></BaseModal>
  </div>
</template>
