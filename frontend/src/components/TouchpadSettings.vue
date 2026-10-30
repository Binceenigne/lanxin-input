<script setup lang="ts">
import { computed, ref } from 'vue'
import { native, prefs, setPref } from '../state'
import { bottomTouchpadConflict } from '../touchpad'
import BaseModal from './BaseModal.vue'
import UiIcon from './UiIcon.vue'
import Control from './SettingControl.vue'
import FeatureHelp from './FeatureHelp.vue'
const confirm=ref(false),bottom=computed(()=>prefs.touchpadLocation==='bottom')
function applyBottom(){setPref('touchpadLocation','bottom',true);confirm.value=false}
function choose(value:string){if(value==='bottom'){if(bottomTouchpadConflict(prefs.bottomActions))confirm.value=true;else applyBottom()}else setPref('touchpadLocation','space')}
function toggle(enabled:boolean){if(enabled&&bottom.value)choose('bottom');else setPref('spaceTouchpad',enabled)}
</script>
<template><section class="card touchpad-settings"><div class="setting-row"><div class="row-copy"><span class="setting-label">光标触摸板<FeatureHelp kind="gestures"/></span><span class="setting-detail">滑动跟随光标，持续移动可单独开启。</span></div><label class="switch"><input type="checkbox" :checked="!!prefs.spaceTouchpad" :disabled="!native" aria-label="启用光标触摸板" @change="toggle(($event.target as HTMLInputElement).checked)"><span></span></label></div><div class="setting-field"><p class="setting-label">触摸板位置<FeatureHelp :kind="bottom?'bottom_select':'space_select'"/></p><div class="choice-group" role="group" aria-label="触摸板位置"><button :class="{chosen:!bottom}" :aria-pressed="!bottom" :disabled="!native" @click="choose('space')">空格键</button><button :class="{chosen:bottom}" :aria-pressed="bottom" :disabled="!native" @click="choose('bottom')">自定义底栏中央</button></div><p class="setting-detail">{{ bottom?'底栏中央作为触摸板。按住不动片刻后拖动选择文字；仅保留两端工具。':'在空格上滑动移动光标；底栏可保留完整工具布局。' }}</p></div><Control name="touchpadEdgeRepeat" label="外圈持续移动" :disabled="!prefs.spaceTouchpad" detail="默认关闭。开启后推入外圈持续移动，回到内圈停止。"/><BaseModal :open="confirm" title="为底栏触摸板留出中央空间？" @close="confirm=false"><p>当前底栏有中间工具。继续后会保留最左与最右的工具，移除中间项，并切换为自定义底栏。之后可以重新添加工具；添加中间工具时会提示关闭触摸板。</p><template #footer><button class="button secondary" @click="confirm=false">取消</button><button class="button primary" :disabled="!native" @click="applyBottom">保留两端并启用<UiIcon name="check" :size="16"/></button></template></BaseModal></section></template>
