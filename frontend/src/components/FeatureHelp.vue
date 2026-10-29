<script setup>
import { computed, onBeforeUnmount, onMounted, ref, useId, watch } from "vue";
import { PhQuestion } from "@phosphor-icons/vue";
import { state } from "../workspace";
import BaseModal from "./BaseModal.vue";
import UiIcon from "./UiIcon.vue";
import "../feature-help.css";

const props = defineProps({
  kind: {
    type: String,
    default: "completion",
    validator: (value) =>
      ["spelling", "prediction", "completion", "assistant"].includes(value),
  },
  label: { type: String, default: "" },
});
const help = {
  spelling: {
    title: "拼写联想，怎么用？",
    subtitle: "拼音或手写停顿后，帮你选到更合适的词。",
    figure: "拼写停顿后右上角出现带星建议，点击后才写入；本地候选栏始终独立。",
    steps: [
      "先输入拼音或手写，停顿后右上角出现带星建议。",
      "点建议才采用；继续输入会取消旧建议。",
      "优先参考原始音节；与本地候选重复时隐藏。",
    ],
    note: "这里演示的是 AI 建议的位置与采用方式，不会改写本地候选词。",
  },
  prediction: {
    title: "短语预测，怎么用？",
    subtitle: "选词真正上屏后，接住你下一句话。",
    figure: "先点击本地候选把去字上屏，等待后右上角出现公园散步，点击才采用。",
    steps: [
      "输入或选词上屏，例如「今天想去」。",
      "等待片刻，右上角出现「公园散步」；点按采用。",
      "聚焦输入框、显示或接受灰字，都不会触发短语预测。",
    ],
    note: "预测保持在右上角，不占用本地候选栏。",
  },
  completion: {
    title: "灰色补全，怎么用？",
    subtitle: "顺着已有文字续写，决定权仍在你手里。",
    figure: "已有文字后出现灰色续写，点铅笔接受；下一次出现建议时按退格舍弃。",
    steps: [
      "聚焦已有文字的输入框，或输入停顿后，出现灰字。",
      "点铅笔键接受，长按换一条；按退格直接舍弃。",
      "可选独立预览：接受前不进入应用文本；默认组合文本模式见设置中的提示。",
    ],
    note: "空白输入框不会生成补全。兼容组合文本模式可能被应用连同未接受的建议一起发送。",
  },
  assistant: {
    title: "主动助手，怎么用？",
    subtitle: "回复、写作、润色、翻译，由你主动发起。",
    figure:
      "四个场景示意：截屏生成回复；独立指令写作；选文润色；跟随键盘语言翻译。",
    steps: [
      "回复：截屏后预览回复卡片，点选写入，最后由你发送。",
      "写作：在独立指令区输入要求；1 条直接流式写入，2～3 条点选写入。",
      "润色 / 翻译：先选文，无选区时取光标前最近一段；先预览，再替换。",
    ],
    note: "生成和截图可随时停止。翻译目标跟随中 / 英文键盘；长按「更多」约半秒执行当前应用的默认场景。",
  },
};
const content = computed(() => help[props.kind] || help.completion);
const open = ref(false);
const paused = ref(false);
const replayKey = ref(0);
const media =
  typeof window !== "undefined"
    ? window.matchMedia("(prefers-reduced-motion: reduce)")
    : null;
const systemReduced = ref(media?.matches || false);
const reduced = computed(() => state.reducedMotion || systemReduced.value);
const figureId = useId();
const onMotionChange = (event) => {
  systemReduced.value = event.matches;
};
onMounted(() => media?.addEventListener("change", onMotionChange));
onBeforeUnmount(() => media?.removeEventListener("change", onMotionChange));
function show() {
  paused.value = false;
  replayKey.value++;
  open.value = true;
}
function replay() {
  if (reduced.value) return;
  paused.value = false;
  replayKey.value++;
}
watch(
  () => props.kind,
  () => {
    open.value = false;
    paused.value = false;
  },
);
</script>

<template>
  <span class="feature-help">
    <button
      type="button"
      class="feature-help-trigger"
      :aria-label="label || content.title"
      :title="label || content.title"
      aria-haspopup="dialog"
      :aria-expanded="open"
      @click.stop="show"
    >
      <PhQuestion :size="19" weight="regular" aria-hidden="true" />
    </button>
    <BaseModal :open="open" :title="content.title" @close="open = false">
      <div v-if="open" class="feature-help-content">
        <p class="feature-help-subtitle">{{ content.subtitle }}</p>
        <figure class="feature-help-figure" :aria-labelledby="figureId">
          <svg
            :key="replayKey"
            class="feature-help-motion"
            :class="[
              `help-${kind}`,
              { 'is-paused': paused, 'is-reduced': reduced },
            ]"
            viewBox="0 0 352 268"
            role="img"
            :aria-label="content.figure"
          >
            <rect class="fh-canvas" x=".5" y=".5" width="351" height="267" />
            <rect class="fh-input" x="14" y="16" width="324" height="76" />
            <text class="fh-caption" x="26" y="34">应用输入框</text>

            <template v-if="kind === 'spelling'">
              <g class="fh-spelling-cursor">
                <path class="fh-cursor" d="M27 49v20" />
                <text class="fh-placeholder" x="37" y="64">把想法写在这里</text>
              </g>
              <text class="fh-body fh-spelling-accepted" x="26" y="64">
                前后端联调
              </text>
              <text class="fh-pinyin fh-spelling-pinyin" x="25" y="129">
                qian hou duan lian tiao
              </text>
              <g class="fh-suggestion fh-spelling-suggestion">
                <rect x="189" y="109" width="149" height="32" />
                <path
                  d="m204 117 2.5 5.5 5.5 2.5-5.5 2.5-2.5 5.5-2.5-5.5-5.5-2.5 5.5-2.5z"
                />
                <text x="218" y="130">前后端联调</text>
              </g>
              <g class="fh-candidate-bar">
                <path d="M14 150h324M14 185h324" />
                <text class="fh-caption" x="25" y="172">前后端</text>
                <text class="fh-caption" x="105" y="172">前后</text>
                <text class="fh-caption" x="170" y="172">前端</text>
                <text class="fh-caption" x="234" y="172">联调</text>
                <path d="m318 161 5 6-5 6" />
              </g>
              <g class="fh-mini-keys">
                <rect
                  v-for="i in 8"
                  :key="i"
                  :x="14 + (i - 1) * 41"
                  y="197"
                  width="35"
                  height="27"
                />
                <text x="26" y="215">q</text>
                <text x="67" y="215">w</text>
                <text x="108" y="215">e</text>
                <text x="149" y="215">r</text>
                <text x="190" y="215">t</text>
                <text x="231" y="215">y</text>
                <text x="272" y="215">u</text>
                <text x="313" y="215">i</text>
              </g>
              <g class="fh-tap fh-spelling-tap">
                <circle cx="278" cy="135" r="14" />
                <circle cx="278" cy="135" r="4" />
              </g>
              <text class="fh-bottom" x="176" y="249" text-anchor="middle">
                停顿出建议 · 点按才采用
              </text>
            </template>

            <template v-else-if="kind === 'prediction'">
              <text class="fh-body" x="26" y="56">今天想</text>
              <text class="fh-body fh-prediction-committed" x="68" y="56">
                去
              </text>
              <text class="fh-body fh-prediction-accepted" x="26" y="78">
                公园散步
              </text>
              <text class="fh-pinyin fh-prediction-pinyin" x="25" y="130">
                qu
              </text>
              <g class="fh-suggestion fh-prediction-suggestion">
                <rect x="197" y="109" width="141" height="32" />
                <path
                  d="m211 118 2.2 4.8 4.8 2.2-4.8 2.2-2.2 4.8-2.2-4.8-4.8-2.2 4.8-2.2z"
                />
                <text x="225" y="130">公园散步</text>
              </g>
              <g class="fh-candidate-bar">
                <path d="M14 150h324M14 185h324" />
                <rect
                  class="fh-prediction-choice"
                  x="18"
                  y="154"
                  width="45"
                  height="27"
                />
                <text class="fh-caption" x="34" y="172">去</text>
                <text class="fh-caption" x="96" y="172">取</text>
                <text class="fh-caption" x="158" y="172">区</text>
                <text class="fh-caption" x="220" y="172">趣</text>
                <path d="m318 161 5 6-5 6" />
              </g>
              <g class="fh-mini-keys">
                <rect
                  v-for="i in 8"
                  :key="i"
                  :x="14 + (i - 1) * 41"
                  y="197"
                  width="35"
                  height="27"
                />
                <text x="26" y="215">q</text>
                <text x="67" y="215">w</text>
                <text x="108" y="215">e</text>
                <text x="149" y="215">r</text>
                <text x="190" y="215">t</text>
                <text x="231" y="215">y</text>
                <text x="272" y="215">u</text>
                <text x="313" y="215">i</text>
              </g>
              <g class="fh-tap fh-prediction-first-tap">
                <circle cx="43" cy="174" r="14" />
                <circle cx="43" cy="174" r="4" />
              </g>
              <g class="fh-tap fh-prediction-second-tap">
                <circle cx="279" cy="134" r="14" />
                <circle cx="279" cy="134" r="4" />
              </g>
              <text class="fh-bottom" x="176" y="249" text-anchor="middle">
                先上屏 · 再预测 · 点按采用
              </text>
            </template>

            <template v-else-if="kind === 'completion'">
              <text class="fh-body" x="26" y="55">今天想去</text>
              <text class="fh-ghost fh-completion-ghost" x="26" y="78">
                湖边走走，看看风景。
              </text>
              <text class="fh-body fh-completion-accepted" x="26" y="78">
                湖边走走，看看风景。
              </text>
              <text class="fh-caption" x="25" y="126">AI 输入</text>
              <text class="fh-accent-text" x="326" y="126" text-anchor="end">
                独立预览
              </text>
              <g class="fh-candidate-bar">
                <path d="M14 143h324M14 177h324" />
                <text class="fh-caption" x="25" y="165">今天</text>
                <text class="fh-caption" x="93" y="165">想去</text>
                <text class="fh-caption" x="161" y="165">公园</text>
                <text class="fh-caption" x="229" y="165">散步</text>
                <path d="m318 154 5 6-5 6" />
              </g>
              <g class="fh-function-key">
                <rect
                  class="fh-backspace-key"
                  x="14"
                  y="189"
                  width="88"
                  height="39"
                />
                <path d="m39 199-10 9 10 9h26v-18zM44 204l9 9m0-9-9 9" />
              </g>
              <g class="fh-mini-keys">
                <rect x="111" y="189" width="118" height="39" />
                <text x="158" y="213">空格</text>
              </g>
              <g class="fh-function-key">
                <rect
                  class="fh-pencil-key"
                  x="238"
                  y="189"
                  width="100"
                  height="39"
                />
                <path d="m277 212 3-8 12-12 5 5-12 12-8 3zm4-10 5 5m4-13 5 5" />
              </g>
              <g class="fh-tap fh-completion-accept-tap">
                <circle cx="291" cy="216" r="14" />
                <circle cx="291" cy="216" r="4" />
              </g>
              <g class="fh-tap fh-completion-discard-tap">
                <circle cx="55" cy="216" r="14" />
                <circle cx="55" cy="216" r="4" />
              </g>
              <text
                class="fh-bottom fh-completion-step-a"
                x="176"
                y="249"
                text-anchor="middle"
              >
                灰字只是预览，尚未写入应用
              </text>
              <text
                class="fh-bottom fh-completion-step-b"
                x="176"
                y="249"
                text-anchor="middle"
              >
                点铅笔接受 · 长按可刷新
              </text>
              <text
                class="fh-bottom fh-completion-step-c"
                x="176"
                y="249"
                text-anchor="middle"
              >
                按退格舍弃，保留原有文字
              </text>
            </template>

            <template v-else>
              <text class="fh-body" x="26" y="58">
                结果写入此处，最后由你发送
              </text>
              <g class="fh-assistant-tabs">
                <rect x="14" y="106" width="324" height="32" />
                <rect
                  class="fh-assistant-tab-indicator"
                  x="14"
                  y="106"
                  width="81"
                  height="32"
                />
                <text x="54.5" y="127" text-anchor="middle">回复</text>
                <text x="135.5" y="127" text-anchor="middle">写作</text>
                <text x="216.5" y="127" text-anchor="middle">润色</text>
                <text x="297.5" y="127" text-anchor="middle">翻译</text>
              </g>
              <rect
                class="fh-assistant-panel"
                x="14"
                y="146"
                width="324"
                height="90"
              />
              <g class="fh-assistant-scene fh-assistant-reply">
                <text class="fh-accent-text" x="26" y="166">
                  截屏回复 → 预览卡片
                </text>
                <rect
                  class="fh-reply-card"
                  x="24"
                  y="177"
                  width="304"
                  height="34"
                />
                <text class="fh-body" x="34" y="199">
                  好呀，周末一起去公园走走吧。
                </text>
                <text class="fh-caption" x="26" y="225">
                  点选写入，最后由你发送
                </text>
              </g>
              <g class="fh-assistant-scene fh-assistant-writing">
                <text class="fh-accent-text" x="26" y="166">
                  独立指令：写一段周末随笔
                </text>
                <text class="fh-body" x="26" y="193">
                  风吹过窗边，把忙碌留给昨天……
                </text>
                <text class="fh-caption" x="26" y="225">
                  1 条自动写入 · 2～3 条点选
                </text>
              </g>
              <g class="fh-assistant-scene fh-assistant-polish">
                <text class="fh-accent-text" x="26" y="166">
                  选中文字 → 润色预览
                </text>
                <text class="fh-body" x="26" y="193">
                  愿每一次表达，都恰好抵达心意。
                </text>
                <text class="fh-caption" x="26" y="225">
                  保留原意，预览后点选替换
                </text>
              </g>
              <g class="fh-assistant-scene fh-assistant-translate">
                <text class="fh-accent-text" x="26" y="166">
                  选中文字 → 翻译预览
                </text>
                <text class="fh-body" x="26" y="193">
                  Let your words come naturally.
                </text>
                <text class="fh-caption" x="26" y="225">
                  目标跟随中 / 英文键盘，点选替换
                </text>
              </g>
              <text class="fh-bottom" x="176" y="255" text-anchor="middle">
                每次主动执行 · 生成可随时停止
              </text>
            </template>
          </svg>
          <figcaption :id="figureId">
            交互位置示意 · 不读取或发送任何输入
          </figcaption>
        </figure>
        <div class="feature-help-controls">
          <span v-if="reduced" class="feature-help-motion-state"
            >已遵循减少动态效果，显示静态示意</span
          >
          <template v-else
            ><button
              type="button"
              @click="paused = !paused"
              :aria-pressed="paused"
            >
              <UiIcon :name="paused ? 'play' : 'pause'" :size="16" />{{
                paused ? "继续" : "暂停"
              }}</button
            ><button type="button" @click="replay">
              <UiIcon name="refresh" :size="16" />重播</button
            ><span class="feature-help-motion-state" aria-live="polite">{{
              paused ? "已暂停" : "循环示意"
            }}</span></template
          >
        </div>
        <ol class="feature-help-steps">
          <li v-for="(step, index) in content.steps" :key="step">
            <span>{{ String(index + 1).padStart(2, "0") }}</span>
            <p>{{ step }}</p>
          </li>
        </ol>
        <p class="feature-help-note">{{ content.note }}</p>
      </div>
      <template #footer
        ><button type="button" class="button primary" @click="open = false">
          明白了<UiIcon name="check" :size="17" /></button
      ></template>
    </BaseModal>
  </span>
</template>
