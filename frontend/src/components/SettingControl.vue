<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { announce, native, prefs, setPref, type PrefValue } from '../state'
import { normalizedModelId } from '../ai'
import HelpTip from './HelpTip.vue'
import FeatureHelp from './FeatureHelp.vue'
import { settingDemo } from '../demos'
import BaseModal from './BaseModal.vue'
import { bottomTouchpadConflict } from '../touchpad'

const props = withDefaults(defineProps<{
  name: string; label: string; detail?: string; kind?: 'toggle' | 'range' | 'choice' | 'text' | 'area' | 'select'
  min?: number; max?: number; maxLength?: number; unit?: string; options?: [string, string][]; placeholder?: string; disabled?: boolean
}>(), { kind: 'toggle', detail: '', unit: '', maxLength: 8192, options: () => [] })
const id = computed(() => `pref-${props.name}`)
const help:Record<string,string>={aiPreviewMode:'组合文本是宿主输入框里的临时内容，直接发送时可能包含灰色建议。独立预览只在输入法窗口绘制，点铅笔采用才写入。两种模式均受输入状态版本校验。',aiInputMode:'输入补全顺着已有文字生成灰色续写。点铅笔采用，长按刷新，退格舍弃；与拼写区的建议分别显示。',aiProofread:'拼写建议优先参考当前未确认的音节或笔画。它在右上角展示，不替换本地候选栏；继续输入会取消旧结果。',aiInline:'智能联想只在真实输入或选词上屏后触发。它不会因聚焦输入框、显示灰字或采用输入补全而触发。',aiThinking:'较高的思考强度可能增加等待时间。这里影响主动写作；结果仍受当前应用权限与输入版本校验。',aiKeywords:'你明确填写的专业领域、产品名和术语，用于帮助 AI 选择用词。填写本身不会联网，也不会自动写入输入框。',aiKeywordReview:'开启后仅在打开此设置页且距上次请求满七天时，整理你已保存的常用语与英文词频。没有后台输入或按键日志，建议必须由你采用。',bottomMode:'系统导航保留 Android 底部区域。自定义工具栏在系统导航上方添加蓝心工具，不会替换系统导航键。',vibrationPolicy:'跟随勿扰遵守系统的打扰设置；始终振动仍受设备电机、系统许可与振动开关限制。',doubleSwipeDeleteAll:'两次快速左滑退格会尝试清除当前输入框可回读的文字。默认关闭，仅在普通文字字段可用；宿主不允许回读时不会假装删除整段。',globalHandwriting:'在字母区快速连贯书写可以临时进入本机手写。模型未准备好时不会返回示例识别文字。',flickDp:'从按下位置向上移动超过这个距离后，采用按键上方的副字符。阈值过小时更容易在普通点按中误触。',backgroundPaletteEnabled:'只使用照片的平均色和你输入的意象生成颜色，照片本身不上传。需要单独配置并授权云端服务。'}
const helpDetail=computed(()=>help[props.name]??'')
const demo=computed(()=>settingDemo(props.name))
const draft = ref<PrefValue>('')
const pendingValue=ref<PrefValue|null>(null)
const textDraft = computed({ get: () => String(draft.value), set: value => { draft.value = value } })
watch(() => prefs[props.name], value => { draft.value = value ?? '' }, { immediate: true })
function commit(value: PrefValue = draft.value) {
 if(props.name==='model'){try{value=String(value).trim()?normalizedModelId(value):''}catch(error){announce(error instanceof Error?error.message:'模型 ID 无效');return}}
 if(props.name==='bottomMode'&&prefs.spaceTouchpad&&prefs.touchpadLocation==='bottom'&&bottomTouchpadConflict(prefs.bottomActions)){pendingValue.value=value;return}
 setPref(props.name,value)
}
function confirmMode(){if(pendingValue.value===null)return;setPref(props.name,pendingValue.value,true);pendingValue.value=null}
</script>

<template>
  <div v-if="kind === 'toggle'" class="setting-row">
    <label :for="id" class="row-copy"><span class="setting-label">{{ label }}<FeatureHelp v-if="demo" :kind="demo" :label="`了解${label}`" :detail="helpDetail"/><HelpTip v-else-if="helpDetail" :title="label" :detail="helpDetail"/></span><span v-if="detail" :id="`${id}-detail`" class="setting-detail">{{ detail }}</span></label>
    <label class="switch"><input :id="id" type="checkbox" :checked="!!draft" :disabled="!native || disabled" :aria-describedby="detail ? `${id}-detail` : undefined" @change="commit(($event.target as HTMLInputElement).checked)"><span aria-hidden="true"></span></label>
  </div>
  <div v-else class="setting-field">
    <div class="field-heading"><label :id="`${id}-label`" :for="kind === 'choice' ? undefined : id">{{ label }}<FeatureHelp v-if="demo" :kind="demo" :label="`了解${label}`" :detail="helpDetail"/><HelpTip v-else-if="helpDetail" :title="label" :detail="helpDetail"/></label><output v-if="kind === 'range'" :for="id">{{ draft }}<span>{{ unit }}</span></output></div>
    <p v-if="detail" :id="`${id}-detail`" class="setting-detail">{{ detail }}</p>
    <input v-if="kind === 'range'" :id="id" v-model.number="draft" type="range" :min="min" :max="max" :disabled="!native || disabled" :aria-describedby="detail ? `${id}-detail` : undefined" @input="commit()">
    <div v-else-if="kind === 'choice'" class="choice-group" role="group" :aria-labelledby="`${id}-label`">
      <button v-for="[value, text] of options" :key="value" :aria-pressed="draft === value" :class="{ chosen: draft === value }" :disabled="!native || disabled" @click="commit(value)">{{ text }}</button>
    </div>
    <select v-else-if="kind === 'select'" :id="id" v-model="draft" :disabled="!native || disabled" @change="commit()"><option v-for="[value, text] of options" :key="value" :value="value">{{ text }}</option></select>
    <textarea v-else-if="kind === 'area'" :id="id" v-model="textDraft" :disabled="!native || disabled" :placeholder="placeholder" rows="3" :maxlength="maxLength" spellcheck="false" :aria-describedby="detail ? `${id}-detail` : undefined" @change="commit()"></textarea>
    <input v-else :id="id" v-model="textDraft" :disabled="!native || disabled" :placeholder="placeholder" :maxlength="maxLength" spellcheck="false" autocomplete="off" :aria-describedby="detail ? `${id}-detail` : undefined" @change="commit()">
  </div>
  <BaseModal :open="pendingValue!==null" title="保存底栏模式并关闭触摸板？" @close="pendingValue=null"><p>当前中间工具与底栏触摸板占用同一区域。继续会保存所选模式并关闭光标触摸板，完整保留工具排列。</p><template #footer><button class="button secondary" @click="pendingValue=null">取消</button><button class="button primary" :disabled="!native" @click="confirmMode">关闭触摸板并保存</button></template></BaseModal>
</template>
