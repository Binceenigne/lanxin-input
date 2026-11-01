<script setup>
import { ref, watch, nextTick, useId, onBeforeUnmount } from "vue";
import UiIcon from "./UiIcon.vue";
import { modalOpened, modalClosed } from "../modal-stack";
const props = defineProps({ open: Boolean, title: String, sheet:Boolean });
const emit = defineEmits(["close"]);
const dialog = ref();
const titleId = useId();
let previousFocus;
let transition = 0;
watch(
  () => props.open,
  async (value) => {
    const current = ++transition;
    await nextTick();
    if (current !== transition) return;
    if (value && dialog.value && !dialog.value.open) {
      previousFocus = document.activeElement;
      dialog.value.showModal();
      modalOpened(dialog.value);
    } else if (!value && dialog.value?.open) {
      dialog.value.close();
      modalClosed(dialog.value);
      previousFocus?.focus?.({ preventScroll: true });
    }
  },
  { immediate: true },
);
onBeforeUnmount(() => { transition++; if (dialog.value) { modalClosed(dialog.value); dialog.value.close(); } });
</script>
<template>
  <Teleport to="body"
    ><dialog
      ref="dialog"
      class="base-modal"
      :class="{'modal-sheet':sheet}"
      :aria-labelledby="titleId"
      @cancel.prevent="emit('close')"
    >
      <header class="modal-header">
        <h2 :id="titleId">{{ title }}</h2>
        <button
          class="icon-button"
          type="button"
          aria-label="关闭弹窗"
          @click="emit('close')"
        >
          <UiIcon name="x" />
        </button>
      </header>
      <div class="modal-guidance" data-demo-caption-host></div>
      <div class="modal-body"><slot /></div>
      <footer v-if="$slots.footer" class="modal-footer">
        <slot name="footer" />
      </footer></dialog
  ></Teleport>
</template>
