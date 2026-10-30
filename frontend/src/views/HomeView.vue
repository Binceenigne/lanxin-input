<script setup>
import orchid from "../brand.svg";
import { computed, ref } from "vue";
import { state, navigate, openSettings, restartOnboarding } from "../workspace";
import UiIcon from "../components/UiIcon.vue";
import FeatureHelp from "../components/FeatureHelp.vue";
import { useSnapPanels } from "../composables/useSnapPanels.js";

const active = ref(0);
const { viewport, select, onScroll } = useSnapPanels(active, 2);
const modelLabel = computed(
  () =>
    ({
      idle: "尚未准备",
      checking: "正在检查本机资源",
      preparing: "正在准备本机资源",
      error: "准备遇到问题",
      paused: "已暂停",
      ready: "已就绪",
      downloading: state.modelProgress>=0?`下载中 ${Math.round(state.modelProgress)}%`:"正在下载",
    })[state.modelStatus],
);
const features = [
  {
    id: "spelling",
    icon: "sparkles",
    title: "帮你选字",
    text: "拼写建议，让音节找到合适的表达。",
  },
  {
    id: "prediction",
    icon: "text",
    title: "预测下一小段",
    text: "选词上屏后，给下一句话一点提示。",
  },
  {
    id: "completion",
    icon: "pen",
    title: "顺着你的话续写",
    text: "灰字先预览，接受后再写入。",
  },
  {
    id: "assistant",
    icon: "wand",
    title: "主动处理文字",
    text: "回复、写作、润色与翻译。",
  },
];
function setupIme() {
  restartOnboarding();
  state.onboardingStep = 1;
}
</script>

<template>
  <div class="home-dashboard">
    <div class="home-section-heading">
      <div>
        <span class="eyebrow">MAKE ROOM FOR YOUR WORDS</span>
        <h1>顺手，就很好。</h1>
      </div>
      <span class="home-page-count">0{{ active + 1 }}<i>/ 02</i></span>
    </div>
    <nav class="workspace-tabs home-tabs" aria-label="首页内容">
      <button
        :class="{ active: active === 0 }"
        :aria-pressed="active === 0"
        @click="select(0)"
      >
        开始使用
      </button>
      <button
        :class="{ active: active === 1 }"
        :aria-pressed="active === 1"
        @click="select(1)"
      >
        了解 AI
      </button>
      <span>左右滑动切换<UiIcon name="resize" :size="13" /></span>
    </nav>
    <div
      ref="viewport"
      class="snap-viewport home-snap"
      @scroll.passive="onScroll"
    >
      <section
        class="snap-panel home-start"
        :inert="active !== 0"
        aria-label="开始使用蓝心"
      >
        <div class="home-content-scroll">
          <div class="home-focus-card">
            <div class="home-focus-copy">
              <span class="home-ready"
                ><i></i
                >{{
                  state.imeSelected ? "蓝心已选择" : "从你的输入习惯开始"
                }}</span
              >
              <h2>你的键盘，<br />你的表达。</h2>
              <p>选一个喜欢的颜色，<br />调到刚好顺手的尺度。</p>
              <button class="button primary" @click="navigate('appearance')">
                调整我的键盘<UiIcon name="arrow-right" :size="18" />
              </button>
            </div>
            <div class="home-orchid">
              <span aria-hidden="true">心</span
              ><img :src="orchid" alt="蓝色兰花与手势" />
            </div>
            <span class="home-focus-foot">LANXIN / THE ART OF EXPRESSION</span>
          </div>
          <div class="home-state-list">
            <button @click="setupIme">
              <UiIcon name="keyboard" :size="19" /><span>输入法状态</span
              ><strong>{{
                state.imeSelected ? "已选择" : "继续启用"
              }}</strong
              ><UiIcon name="chevron-right" :size="15" />
            </button>
            <button @click="openSettings('models')">
              <UiIcon name="cpu" :size="19" /><span>本地模型</span
              ><strong>{{ modelLabel }}</strong
              ><UiIcon name="chevron-right" :size="15" />
            </button>
            <button @click="openSettings('ai')">
              <UiIcon name="sparkles" :size="19" /><span>AI 能力</span
              ><strong>{{
                state.cloudEnabled ? "按应用授权使用" : "默认关闭"
              }}</strong
              ><UiIcon name="chevron-right" :size="15" />
            </button>
          </div>
          <div class="home-quiet-note">
            <UiIcon name="shield" :size="15" />基础输入与云端 AI，分别由你决定。
          </div>
        </div>
      </section>
      <section
        class="snap-panel home-learn"
        :inert="active !== 1"
        aria-label="了解 AI 功能"
      >
        <div class="home-content-scroll">
          <header class="home-learn-heading">
            <span class="eyebrow">A LITTLE HELP, WHEN YOU NEED IT</span>
            <h2>需要时，搭把手。</h2>
            <p>点问号，看一遍它如何工作。</p>
          </header>
          <div class="home-feature-list">
            <article v-for="feature in features" :key="feature.id">
              <UiIcon :name="feature.icon" :size="23" />
              <div>
                <h3>{{ feature.title }}</h3>
                <p>{{ feature.text }}</p>
              </div>
              <FeatureHelp :kind="feature.id" />
            </article>
          </div>
          <button
            class="button primary home-ai-action"
            @click="openSettings('ai')"
          >
            选择需要的 AI 能力<UiIcon name="arrow-right" :size="18" />
          </button>
          <p class="home-quiet-note">云端能力默认关闭，在设置中按需开启。</p>
        </div>
      </section>
    </div>
  </div>
</template>
