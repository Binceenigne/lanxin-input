<script setup lang="ts">
import { computed, ref } from 'vue'
import { native, prefs, setPref } from '../state'
import { bottomTouchpadConflict } from '../touchpad'
import BaseModal from './BaseModal.vue'
import UiIcon from './UiIcon.vue'
import Control from './SettingControl.vue'
import FeatureHelp from './FeatureHelp.vue'
const confirm=ref(false),bottom=computed(()=>prefs.touchpadLocation==='bottom'),mode=computed(()=>prefs.touchpadMode==='joystick'?'joystick':'follow')
function applyBottom(){setPref('touchpadLocation','bottom',true);confirm.value=false}
function choose(value:string){if(value==='bottom'){if(bottomTouchpadConflict(prefs.bottomActions))confirm.value=true;else applyBottom()}else setPref('touchpadLocation','space')}
function toggle(enabled:boolean){if(enabled&&bottom.value)choose('bottom');else setPref('spaceTouchpad',enabled)}
</script>
<template>
 <section class="card touchpad-settings">
  <div class="setting-row"><div class="row-copy"><span class="setting-label">光标触摸板</span><span class="setting-detail">选择跟随手指，或以摇杆控制光标。</span></div><FeatureHelp kind="gestures"/><label class="switch"><input type="checkbox" :checked="!!prefs.spaceTouchpad" :disabled="!native" aria-label="启用光标触摸板" @change="toggle(($event.target as HTMLInputElement).checked)"><span></span></label></div>
  <Control name="touchpadMode" label="移动模式" kind="choice" :options="[['follow','跟随'],['joystick','摇杆']]" :detail="mode==='follow'?'手指移动时光标跟随；可单独开启外圈持续移动。':'偏离按下位置持续移动，越远越快，回到中心暂停。'"/>
  <Control v-if="mode==='joystick'" name="touchpadJoystickSpeed" label="摇杆速度" kind="range" :min="50" :max="200" unit="%" :disabled="!prefs.spaceTouchpad" detail="默认 100%。小幅偏移细调，推到最远处达到所设速度。"/>
  <div class="setting-field"><p class="setting-label">触摸板位置</p><div class="choice-group" role="group" aria-label="触摸板位置"><button :class="{chosen:!bottom}" :aria-pressed="!bottom" :disabled="!native" @click="choose('space')">空格键</button><button :class="{chosen:bottom}" :aria-pressed="bottom" :disabled="!native" @click="choose('bottom')">自定义底栏中央</button></div><p class="setting-detail">{{ bottom?'底栏中央作为触摸板。按住不动 0.4 秒后拖动选择文字；仅保留两端工具。':'在空格上滑动移动光标；底栏可保留完整工具布局。' }}</p></div>
  <Control v-if="mode==='follow'" name="touchpadEdgeRepeat" label="外圈持续移动" :disabled="!prefs.spaceTouchpad" detail="默认关闭。开启后推入外圈持续移动，回到内圈停止。"/>
  <BaseModal :open="confirm" title="为底栏触摸板留出中央空间？" @close="confirm=false"><p>当前底栏有中间工具。继续后会保留最左与最右的工具，移除中间项，并切换为自定义底栏。之后可以重新添加工具；添加中间工具时会提示关闭触摸板。</p><template #footer><button class="button secondary" @click="confirm=false">取消</button><button class="button primary" :disabled="!native" @click="applyBottom">保留两端并启用<UiIcon name="check" :size="16"/></button></template></BaseModal>
 </section>
</template>
